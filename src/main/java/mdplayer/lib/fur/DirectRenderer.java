/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.lib.fur;

import java.util.function.Function;

import mdplayer.lib.fur.platform.Platforms;


/**
 * Plays the systems that have no VGM form the way furnace plays every system: the engine ticks, and
 * between ticks each such dispatch renders its own chip ({@link DivDispatch#acquire}).
 * <p>
 * It is the export run again: the same engine on the same song, ticking as {@link VgmExport} ticks,
 * so its tick {@code n} lasts the same {@link DivEngine#cycles} (44.1 kHz samples) as the VGM's. The
 * VGM tells it which tick it is at (a {@code VgmExt#FUR_DIRECT} write a tick), and the player renders
 * a tick when told, so the two never drift.
 * <p>
 * the mix is furnace's: a system's outputs times its volume, its post amp and the song's master
 * volume, panned by its pan, a mono system to both sides, and high passed as blip_buf does.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class DirectRenderer {

    /** the rate of the engine's ticks and of the output, the VGM's */
    public static final int RATE = 44100;

    private final DivEngine e;
    private final DivSong song;
    /** the dispatches rendered here, by system index (null: not here) */
    private final DivDispatch[] direct;
    /** the direct systems without a chip of their own, by system index (null: none) */
    private final ChipBridge[] bridge;
    /** furnace's wav export renders in buffers of this many samples, and a tick is cut at their ends */
    private static final int EXPORT_BUFSIZE = 2048;
    /** blip_buf's time unit (the 64 bit build: pre_shift 32 + 20) */
    private static final int TIME_BITS = 52;
    /** per direct system: blip_buf's resampling factor and offset (unsigned fixed point), samples left over */
    private final long[] factor, offset;
    private final int[] avail;
    /** output samples so far, for the export buffer ends */
    private long pos;
    /** the output buffers, the high pass state */
    private short[][][] chipBuf;
    /** per direct system and chip output: furnace's blip_buf, the last level fed (temp, prevSample) */
    private final Blip[][] blip;
    private final int[][] temp, prevSample;
    /** per direct system: the first samples are the DC offset, not a step (getDCOffRequired with the high pass) */
    private final boolean[] dcOffCompensation;
    /** per direct system and chip output: the tick's samples out of blip_buf */
    private short[][][] blipOut;
    private int ticks;

    /**
     * @param song a song of its own (the engine changes it as it plays)
     * @param subSong the sub song
     * @param isDirect which systems to render, by system index
     */
    public DirectRenderer(DivSong song, int subSong, boolean[] isDirect) {
        this.song = song;
        e = new DivEngine();
        e.load(song, RATE, Platforms.factory());
        e.changeSong(subSong);
        direct = new DivDispatch[song.systemLen];
        bridge = new ChipBridge[song.systemLen];
        factor = new long[song.systemLen];
        offset = new long[song.systemLen];
        avail = new int[song.systemLen];
        chipBuf = new short[song.systemLen][][];
        blip = new Blip[song.systemLen][];
        temp = new int[song.systemLen][];
        prevSample = new int[song.systemLen][];
        dcOffCompensation = new boolean[song.systemLen];
        blipOut = new short[song.systemLen][][];
        for (int i = 0; i < song.systemLen; i++) {
            if (!isDirect[i]) continue;
            DivDispatch d = e.dispatches[i];
            if (!d.hasAcquire()) {
                bridge[i] = ChipBridge.of(song.system[i], d);
                if (bridge[i] == null) continue;
                d.toggleRegisterDump(true);
            }
            {
                direct[i] = d;
                int rate = bridge[i] != null ? bridge[i].rate : d.rate;
                chipBuf[i] = new short[bridge[i] != null ? 2 : Math.max(1, d.getOutputCount())][1024];
                // blip_set_rates(): the factor rounded up
                double f = (double) (1L << TIME_BITS) * RATE / rate;
                factor[i] = (long) f;
                if (factor[i] < f) factor[i]++;
                offset[i] = factor[i] / 2; // blip_clear()
                int outs = chipBuf[i].length;
                blip[i] = new Blip[outs];
                for (int o = 0; o < outs; o++) {
                    blip[i][o] = new Blip(4096);
                    blip[i][o].setRates(rate, RATE);
                    blip[i][o].setDc(true); // audioHiPass, on by default
                    blip[i][o].clear();
                }
                temp[i] = new int[outs];
                prevSample[i] = new int[outs];
                blipOut[i] = new short[outs][1024];
                dcOffCompensation[i] = d.getDCOffRequired();
            }
        }
        e.play();
    }

    /** the systems a song would play here: those without a VGM form whose dispatch has a chip */
    public static boolean any(boolean[] isDirect) {
        for (boolean b : isDirect) if (b) return true;
        return false;
    }

    /** ticks rendered so far */
    public int ticks() {
        return ticks;
    }

    /**
     * runs one tick and renders its samples.
     *
     * @param mix where to add the tick's samples, as a function of their count giving {left, right}
     *            arrays of that length at least
     * @return the samples of the tick, 0 once the song has stopped
     */
    public int tick(Function<Integer, int[][]> mix) {
        if (!e.isPlaying()) return 0;
        e.nextTick(false, true);
        ticks++;
        int cycles = e.cycles;
        if (cycles <= 0) return 0;
        int[][] out = mix.apply(cycles);
        for (int i = 0; i < direct.length; i++) {
            DivDispatch d = direct[i];
            if (d == null) continue;
            int n = chipSamples(i, cycles);
            int outs = chipBuf[i].length;
            if (blipOut[i][0].length < cycles) blipOut[i] = new short[outs][cycles + 256];
            if (d.hasAcquireDirect() && bridge[i] == null) {
                // the dispatch puts its level changes in blip_buf itself, at its clocks
                // a call per export buffer piece, as furnace's: where a call ends changes where the chip steps
                Blip[] bbs = blip[i];
                int at = 0;
                for (int k = 0; k < pieceCount; k++) {
                    int len = pieces[k];
                    if (len <= 0) continue;
                    int base = at;
                    d.acquireDirect((o, time, delta) -> {
                        if (o < outs) bbs[o].addDelta(base + time, delta);
                    }, len);
                    at += len;
                }
            } else {
                if (chipBuf[i][0].length < n) chipBuf[i] = new short[outs][n + 256];
                if (bridge[i] != null) {
                    bridged(i, d, n, cycles);
                } else {
                    for (short[] b : chipBuf[i]) java.util.Arrays.fill(b, 0, n, (short) 0);
                    if (n > 0) d.acquire(chipBuf[i], n);
                }
                fillBuf(i, n);
            }
            for (int o = 0; o < outs; o++) {
                blip[i][o].endFrame(n);
                int got = blip[i][o].read(blipOut[i][o], 0, cycles);
                if (got < cycles) java.util.Arrays.fill(blipOut[i][o], got, cycles, (short) 0);
            }

            float vol = song.systemVol[i] * d.getPostAmp() * song.masterVol;
            float pan = song.systemPan[i], panFR = song.systemPanFR[i];
            float volL = vol * Math.min(1f, 1f - pan) * Math.min(1f, 1f + panFR);
            float volR = vol * Math.min(1f, 1f + pan) * Math.min(1f, 1f + panFR);
            for (int ch = 0; ch < 2; ch++) {
                short[] src = routed(i, ch, cycles);
                float v = ch == 0 ? volL : volR;
                int[] dst = out[ch];
                for (int k = 0; k < cycles; k++) dst[k] += (int) (src[k] * v);
            }
        }
        pos += cycles;
        return cycles;
    }

    /** DivDispatchContainer::fillBuf(): a chip's samples into blip_buf as level changes */
    private void fillBuf(int i, int n) {
        int outs = chipBuf[i].length;
        if (dcOffCompensation[i] && n > 0) {
            dcOffCompensation[i] = false;
            for (int o = 0; o < outs; o++) prevSample[i][o] = chipBuf[i][o][0];
        }
        for (int o = 0; o < outs; o++) {
            short[] b = chipBuf[i][o];
            Blip bb = blip[i][o];
            for (int j = 0; j < n; j++) {
                if (b[j] == temp[i][o]) continue;
                temp[i][o] = b[j];
                bb.addDelta(j, temp[i][o] - prevSample[i][o]);
                prevSample[i][o] = temp[i][o];
            }
        }
    }

    /**
     * a bridged system's tick: its register writes reach its chip at their delays (the dump's
     * 0xfffffffe entries, in the dispatch's rate), the chip rendering between them
     */
    private void bridged(int i, DivDispatch d, int n, int cycles) {
        ChipBridge b = bridge[i];
        java.util.List<DivDispatch.RegWrite> writes = d.getRegisterWrites();
        int done = 0;
        double delay = 0;
        for (DivDispatch.RegWrite w : writes) {
            if (w.addr() == 0xfffffffe) {
                delay += (double) w.val() * b.rate / Math.max(1, d.rate);
                continue;
            }
            if ((w.addr() & 0xffff0000) == 0xffff0000) continue; // stream and bank commands
            int at = Math.min(n, (int) delay);
            if (at > done) {
                b.acquire(chipBuf[i], done, at - done);
                done = at;
            }
            b.write(w.addr(), w.val());
        }
        writes.clear();
        if (n > done) b.acquire(chipBuf[i], done, n - done);
    }

    /**
     * how many chip samples furnace renders for a tick of {@code cycles} output samples: per piece of the
     * tick within an export buffer, what blip_buf has left over first, then blip_clocks_needed() more,
     * whose output past the piece is left over for the next. a plain rate ratio would put register writes
     * a chip sample off now and then, which phase sensitive chips (a noise LFSR, hard sync) carry on.
     */
    /** the chip samples of each export buffer piece of the last {@link #chipSamples} */
    private int[] pieces = new int[8];
    private int pieceCount;

    private int chipSamples(int i, int cycles) {
        int n = 0;
        pieceCount = 0;
        long p = pos;
        int left = cycles;
        while (left > 0) {
            int c = (int) Math.min(left, EXPORT_BUFSIZE - p % EXPORT_BUFSIZE);
            p += c;
            left -= c;
            if (avail[i] >= c) {
                avail[i] -= c;
                continue;
            }
            c -= avail[i];
            avail[i] = 0;
            // blip_clocks_needed()
            long needed = (long) c << TIME_BITS;
            int total = Long.compareUnsigned(needed, offset[i]) < 0 ? 0 :
                    (int) Long.divideUnsigned(needed - offset[i] + factor[i] - 1, factor[i]);
            // blip_end_frame(), then the piece is read
            long off = total * factor[i] + offset[i];
            avail[i] += (int) (off >>> TIME_BITS) - c;
            offset[i] = off & ((1L << TIME_BITS) - 1);
            n += total;
            if (pieceCount == pieces.length) pieces = java.util.Arrays.copyOf(pieces, pieceCount * 2);
            pieces[pieceCount++] = total;
        }
        return n;
    }

    /** per direct system and stereo side: the chip outputs the patchbay connects there */
    private int[][][] routes;
    private short[][] routeBuf = new short[2][0];

    /**
     * a stereo side of a system's chip output as furnace's patchbay makes it: the song's own, or the auto
     * one (output j to the engine's output j, a mono system to all). engine outputs past the second are
     * not heard in stereo.
     */
    private short[] routed(int sys, int ch, int n) {
        if (routes == null) {
            routes = new int[direct.length][][];
            for (int i = 0; i < direct.length; i++) {
                if (direct[i] == null) continue;
                int outs = chipBuf[i].length;
                java.util.List<Integer>[] l = new java.util.List[] {new java.util.ArrayList<>(), new java.util.ArrayList<>()};
                if (song.patchbayAuto || song.patchbay.isEmpty()) {
                    if (direct[i].getOutputCount() < 2) {
                        l[0].add(0);
                        l[1].add(0);
                    } else {
                        l[0].add(0);
                        l[1].add(1);
                    }
                } else {
                    for (int c : song.patchbay) {
                        if (((c >>> 20) & 0xfff) != i) continue;
                        int src = (c >> 16) & 15, dst = c & 0xffff;
                        if (dst < 2 && src < outs) l[dst].add(src);
                    }
                }
                routes[i] = new int[][] {l[0].stream().mapToInt(Integer::intValue).toArray(), l[1].stream().mapToInt(Integer::intValue).toArray()};
            }
        }
        int[] r = bridge[sys] != null ? new int[] {ch} : routes[sys][ch];
        if (r.length == 1) return blipOut[sys][r[0]];
        if (routeBuf[ch].length < n) routeBuf[ch] = new short[n + 256];
        short[] dst = routeBuf[ch];
        for (int j = 0; j < n; j++) {
            int sum = 0;
            for (int o : r) sum += blipOut[sys][o][j];
            dst[j] = (short) Math.clamp(sum, -32768, 32767);
        }
        return dst;
    }

    public void quit() {
        e.quit();
    }
}
