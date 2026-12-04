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
    private final float[][] hp;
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
        factor = new long[song.systemLen];
        offset = new long[song.systemLen];
        avail = new int[song.systemLen];
        chipBuf = new short[song.systemLen][][];
        hp = new float[song.systemLen][2];
        for (int i = 0; i < song.systemLen; i++) {
            if (isDirect[i] && e.dispatches[i].hasAcquire()) {
                direct[i] = e.dispatches[i];
                chipBuf[i] = new short[Math.max(1, direct[i].getOutputCount())][1024];
                // blip_set_rates(): the factor rounded up
                double f = (double) (1L << TIME_BITS) * RATE / direct[i].rate;
                factor[i] = (long) f;
                if (factor[i] < f) factor[i]++;
                offset[i] = factor[i] / 2; // blip_clear()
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
            if (d.hasAcquireDirect()) {
                // n clocks of level changes, integrated into the tick's output samples
                if (chipBuf[i][0].length < cycles) chipBuf[i] = new short[outs][cycles + 256];
                stepsToSamples(i, d, n, cycles);
                n = cycles;
            } else {
                if (chipBuf[i][0].length < n) {
                    chipBuf[i] = new short[outs][n + 256];
                }
                for (short[] b : chipBuf[i]) java.util.Arrays.fill(b, 0, n, (short) 0);
                if (n > 0) d.acquire(chipBuf[i], n);
            }

            float vol = song.systemVol[i] * d.getPostAmp() * song.masterVol;
            float pan = song.systemPan[i], panFR = song.systemPanFR[i];
            float volL = vol * Math.min(1f, 1f - pan) * Math.min(1f, 1f + panFR);
            float volR = vol * Math.min(1f, 1f + pan) * Math.min(1f, 1f + panFR);
            for (int ch = 0; ch < 2; ch++) {
                short[] src = routed(i, ch, n);
                float v = ch == 0 ? volL : volR;
                int[] dst = out[ch];
                for (int k = 0; k < cycles; k++) {
                    float x;
                    if (n == 0) {
                        x = 0;
                    } else if (n >= cycles) { // average what falls in the output sample
                        int a = (int) ((long) k * n / cycles), b = (int) ((long) (k + 1) * n / cycles);
                        long sum = 0;
                        for (int j = a; j < b; j++) sum += src[j];
                        x = b > a ? (float) sum / (b - a) : src[Math.min(a, n - 1)];
                    } else {
                        x = src[(int) ((long) k * n / cycles)];
                    }
                    // blip_buf's high pass (bass shift 9)
                    hp[i][ch] += (x - hp[i][ch]) / 512f;
                    dst[k] += (int) ((x - hp[i][ch]) * v);
                }
            }
        }
        pos += cycles;
        return cycles;
    }

    /** per direct system and output: the level an {@link DivDispatch#acquireDirect} dispatch is at */
    private long[][] levels;
    /** per output: the deltas taking full effect from an output sample on, and those within it */
    private double[][] stepAt, partAt;

    /**
     * runs {@code n} clocks of an {@link DivDispatch#acquireDirect} dispatch into {@code cycles} output
     * samples of its chip buffer, each the mean of the level over the sample (blip_buf's band limited step,
     * as a box)
     */
    private void stepsToSamples(int i, DivDispatch d, int n, int cycles) {
        int outs = chipBuf[i].length;
        if (levels == null) levels = new long[direct.length][];
        if (levels[i] == null) levels[i] = new long[outs];
        if (stepAt == null || stepAt.length < outs || stepAt[0].length < cycles + 2) {
            stepAt = new double[outs][cycles + 256];
            partAt = new double[outs][cycles + 256];
        }
        for (int o = 0; o < outs; o++) {
            java.util.Arrays.fill(stepAt[o], 0, cycles + 2, 0);
            java.util.Arrays.fill(partAt[o], 0, cycles + 2, 0);
        }
        if (n > 0) {
            d.acquireDirect((out, time, delta) -> {
                if (out >= outs) return;
                double at = (double) time * cycles / n;
                int k = (int) at;
                if (k >= cycles) {
                    stepAt[out][cycles] += delta;
                    return;
                }
                partAt[out][k] += delta * (1 - (at - k)); // the part of sample k after the change
                stepAt[out][k + 1] += delta;
            }, n);
        }
        for (int o = 0; o < outs; o++) {
            double run = levels[i][o];
            short[] b = chipBuf[i][o];
            for (int k = 0; k < cycles; k++) {
                run += stepAt[o][k];
                b[k] = (short) Math.clamp(Math.round(run + partAt[o][k]), -32768, 32767);
            }
            run += stepAt[o][cycles];
            levels[i][o] = Math.round(run);
        }
    }

    /**
     * how many chip samples furnace renders for a tick of {@code cycles} output samples: per piece of the
     * tick within an export buffer, what blip_buf has left over first, then blip_clocks_needed() more,
     * whose output past the piece is left over for the next. a plain rate ratio would put register writes
     * a chip sample off now and then, which phase sensitive chips (a noise LFSR, hard sync) carry on.
     */
    private int chipSamples(int i, int cycles) {
        int n = 0;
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
        int[] r = routes[sys][ch];
        if (r.length == 1) return chipBuf[sys][r[0]];
        if (routeBuf[ch].length < n) routeBuf[ch] = new short[n + 256];
        short[] dst = routeBuf[ch];
        for (int j = 0; j < n; j++) {
            int sum = 0;
            for (int o : r) sum += chipBuf[sys][o][j];
            dst[j] = (short) Math.clamp(sum, -32768, 32767);
        }
        return dst;
    }

    public void quit() {
        e.quit();
    }
}
