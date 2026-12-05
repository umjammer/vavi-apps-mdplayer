/*
 * License: Zlib
 * see https://gitlab.com/cam900/vgsound_emu/-/blob/main/LICENSE for more details
 * Copyright holder(s): cam900
 * Ensoniq ES5504/ES5505/ES5506 emulation core
 *
 * ALTERED: furnace's vgsound_emu-modified es5506, its tick_perf path only, ported to java for
 * mdplayer.
 */

package mdplayer.lib.es5506;

/**
 * Ensoniq ES5506 (OTTO), the way furnace runs it: one {@link #tickPerf()} a sample of all the
 * active voices.
 */
public class Es5506 {

    /** the sample memory, 16 bit words */
    public interface Memory {
        short readSample(int bank, int address);
    }

    private static int bit(int in, int pos) {
        return (in >>> pos) & 1;
    }

    private static int bits(int in, int pos, int len) {
        return (in >>> pos) & ((1 << len) - 1);
    }

    private static int signExt(int in, int len) {
        int s = 32 - len;
        return (in << s) >> s;
    }

    private static int clamp(int x, int min, int max) {
        return Math.min(Math.max(x, min), max);
    }

    private static int clamp20(int in) {
        return clamp(in, -0x80000, 0x7ffff);
    }

    private static final int INTEGER = 21, FRACTION = 11;

    static final class Voice {
        // control
        int ca, bs;
        boolean cmpd;
        // alu cr
        boolean stop0, stop1, lpe, ble, irqe, dir, irq, lei;
        int fc, start, end, accum, lastAccum;
        final int[] sample = new int[2];
        // filter
        int lp, k2, k1;
        final int[][] o = new int[5][2];
        // es5506
        int lvol, rvol, lvramp, rvramp;
        short ecount;
        boolean k2slow, k1slow;
        int k2ramp, k1ramp;
        int filtcount;
        int chL, chR;
        boolean mute;
        final int[] output = new int[2];

        void reset() {
            ca = bs = 0;
            cmpd = false;
            stop0 = stop1 = lpe = ble = irqe = dir = irq = lei = false;
            fc = start = end = accum = lastAccum = 0;
            sample[0] = sample[1] = 0;
            lp = k2 = k1 = 0;
            for (int[] x : o) x[0] = x[1] = 0;
            lvol = rvol = lvramp = rvramp = 0;
            ecount = 0;
            k2slow = k1slow = false;
            k2ramp = k1ramp = 0;
            filtcount = 0;
            chL = chR = 0;
            mute = false;
            output[0] = output[1] = 0;
        }

        int stop() { return (stop0 ? 1 : 0) | (stop1 ? 2 : 0); }

        int loop() { return (lpe ? 1 : 0) | (ble ? 2 : 0); }

        void setStop(int s) { stop0 = (s & 1) != 0; stop1 = (s & 2) != 0; }

        void setLoop(int l) { lpe = (l & 1) != 0; ble = (l & 2) != 0; }

        boolean busy() { return !(stop0 || stop1); }

        /** @return the loop end was crossed */
        boolean aluTick() {
            lastAccum = accum;
            if (dir) accum -= fc;
            else accum += fc;
            return !lei && ((dir && Integer.compareUnsigned(accum, start) < 0) || (!dir && Integer.compareUnsigned(accum, end) > 0));
        }

        void loopExec() {
            if (dir) {
                if (lpe) {
                    if (ble) {
                        dir = false;
                        accum = start + (start - accum);
                    } else {
                        accum = end - (start - accum);
                    }
                } else if (ble) { // transwave
                    setLoop(0);
                    lei = true;
                    accum = end - (start - accum);
                } else {
                    stop0 = true;
                }
            } else {
                if (lpe) {
                    if (ble) {
                        dir = true;
                        accum = end - (end - accum);
                    } else {
                        accum = (accum - end) + start;
                    }
                } else if (ble) {
                    setLoop(0);
                    lei = true;
                    accum = (accum - end) + start;
                } else {
                    stop0 = true;
                }
            }
        }

        int interpolation(int shift) {
            int prev = sample[0] << shift;
            int curr = sample[1] << shift;
            return prev + ((((accum >> 2) & 511) * (curr - prev)) >> 9);
        }

        int accumInteger() {
            return (accum >>> FRACTION) & ((1 << INTEGER) - 1);
        }

        private void lpExec(int coeff, int in, int out) {
            o[out][1] = o[out][0];
            o[out][0] = ((coeff * (o[in][0] - o[out][0])) / 4096) + o[out][0];
        }

        private void hpExec(int coeff, int in, int out) {
            o[out][1] = o[out][0];
            o[out][0] = o[in][0] - o[in][1] + ((coeff * o[out][0]) / 8192) + (o[out][0] / 2);
        }

        void filterTick(int in) {
            o[0][0] = in;
            int ck1 = bits(k1, 4, 12);
            int ck2 = bits(k2, 4, 12);
            lpExec(ck1, 0, 1);
            lpExec(ck1, 1, 2);
            switch (lp) {
                case 1 -> { lpExec(ck1, 2, 3); hpExec(ck2, 3, 4); }
                case 2 -> { lpExec(ck2, 2, 3); lpExec(ck2, 3, 4); }
                case 3 -> { lpExec(ck1, 2, 3); lpExec(ck2, 3, 4); }
                default -> { hpExec(ck2, 2, 3); hpExec(ck2, 3, 4); }
            }
        }

        static short decompress(int sample) {
            int exponent = bits(sample, 5, 3);
            int mantissa = bits(sample, 0, 5);
            return exponent > 0
                    ? (short) (((bit(mantissa, 4) != 0 ? 0x10 : ~0x1f) | bits(mantissa, 0, 4)) << (4 + (exponent - 1)))
                    : (short) (((bit(mantissa, 4) != 0 ? ~0xf : 0) | bits(mantissa, 0, 4)) << 4);
        }

        static int volumeCalc(int volume, int in) {
            return (in * (0x100 | ((volume >> 4) & 255))) >> (20 - ((volume >> 12) & 15));
        }

        void fetch(Memory mem) {
            sample[0] = mem.readSample(bs, accumInteger() & ((1 << INTEGER) - 1));
            if (cmpd) sample[0] = decompress((sample[0] >> 8) & 255);
            sample[1] = mem.readSample(bs, (accumInteger() + 1) & ((1 << INTEGER) - 1));
            if (cmpd) sample[1] = decompress((sample[1] >> 8) & 255);
        }

        void tick(Memory mem) {
            if (busy()) {
                if ((lastAccum & ~FRACTION) != (accum & ~FRACTION)) fetch(mem); // sic, as vgsound_emu
                filterTick(interpolation(1));
                output[0] = mute ? 0 : volumeCalc(lvol, o[4][0] >> 1);
                output[1] = mute ? 0 : volumeCalc(rvol, o[4][0] >> 1);
                chL = clamp20(output[0]);
                chR = clamp20(output[1]);
                if (aluTick()) loopExec();
            } else {
                filterTick(interpolation(1));
                output[0] = output[1] = 0;
                chL = chR = 0;
            }
            if (ecount != 0) {
                if (bits(lvramp, 0, 8) != 0) lvol = clamp(lvol + signExt(bits(lvramp, 0, 8), 8), 0, 0xffff);
                if (bits(rvramp, 0, 8) != 0) rvol = clamp(rvol + signExt(bits(rvramp, 0, 8), 8), 0, 0xffff);
                if (k1ramp != 0 && (!k1slow || bits(filtcount, 0, 3) == 0))
                    k1 = clamp(k1 + signExt(k1ramp, 8), 0, 0xffff);
                if (k2ramp != 0 && (!k2slow || bits(filtcount, 0, 3) == 0))
                    k2 = clamp(k2 + signExt(k2ramp, 8), 0, 0xffff);
                ecount--;
            }
            filtcount = bits(filtcount + 1, 0, 3);
        }

        int cr() {
            return 0xffff0000 | stop() | (lei ? 0x0004 : 0) | (loop() << 3) | (irqe ? 0x0020 : 0) | (dir ? 0x0040 : 0)
                    | (irq ? 0x0080 : 0) | (bits(lp, 0, 2) << 8) | (ca << 10) | (cmpd ? 0x2000 : 0) | (bs << 14);
        }

        void crW(int data) {
            setStop(bits(data, 0, 2));
            lei = bit(data, 2) != 0;
            setLoop(bits(data, 3, 2));
            irqe = bit(data, 5) != 0;
            dir = bit(data, 6) != 0;
            irq = bit(data, 7) != 0;
            lp = bits(data, 8, 2);
            ca = Math.min(5, bits(data, 10, 3));
            cmpd = bit(data, 13) != 0;
            bs = bits(data, 14, 2);
        }
    }

    private final Memory mem;
    private final Voice[] voice = new Voice[32];
    private int page, active = 31;
    private int readLatch, writeLatch;
    private int wSt, wEnd, lrEnd;
    private boolean lrclkEn, wclkEn, bclkEn, master, dual;
    private final int[] chL = new int[6], chR = new int[6];
    private final int[] outL = new int[8], outR = new int[8];

    public Es5506(Memory mem) {
        this.mem = mem;
        for (int i = 0; i < 32; i++) voice[i] = new Voice();
        reset();
    }

    public void reset() {
        page = 0;
        active = 31;
        for (Voice v : voice) v.reset();
        readLatch = 0xffffffff;
        writeLatch = 0xffffffff;
        wSt = wEnd = lrEnd = 0;
        lrclkEn = wclkEn = bclkEn = true;
        master = dual = false;
        java.util.Arrays.fill(chL, 0);
        java.util.Arrays.fill(chR, 0);
        java.util.Arrays.fill(outL, 0);
        java.util.Arrays.fill(outR, 0);
    }

    public void setMute(int ch, boolean mute) {
        voice[ch & 0x1f].mute = mute;
    }

    public int lout(int ch) {
        return outL[ch & 7];
    }

    public int rout(int ch) {
        return outR[ch & 7];
    }

    public void tickPerf() {
        if (!lrclkEn && !bclkEn && !wclkEn && wSt < wEnd) {
            int outputBits = 20 - (wEnd - wSt);
            if (outputBits < 20) {
                for (int c = 0; c < 6; c++) {
                    outL[c] = clamp20(chL[c] >> outputBits);
                    outR[c] = clamp20(chR[c] >> outputBits);
                }
            }
        } else {
            for (int c = 0; c < 6; c++) outL[c] = outR[c] = 0;
        }
        voiceTick();
    }

    private void voiceTick() {
        for (int i = 0; i < 6; i++) chL[i] = chR[i] = 0;
        int total = clamp(active, 4, 31);
        for (int i = 0; i <= total; i++) {
            Voice v = voice[i];
            v.tick(mem);
            int ca = v.ca & 7;
            if (ca < 6) {
                chL[ca] = clamp20(chL[ca] + v.chL);
                chR[ca] = clamp20(chR[ca] + v.chR);
            }
        }
    }

    public void hostW(int address, int data) {
        int b = bits(address, 0, 2);
        int shift = 24 - (b << 3);
        address = bits(address, 2, 4);
        writeLatch = (writeLatch & ~(0xff << shift)) | ((data & 0xff) << shift);
        if (b != 3) return;
        regsW(page, address, writeLatch);
        writeLatch = 0;
    }

    /** register read without the side effects of a cpu access */
    public int regsR(int page, int address) {
        int r = 0xffffffff;
        if (address >= 13) {
            switch (address) {
                case 13 -> r = r & ~0x3ff;
                case 14 -> r = (r & ~0x9f) | 0x80;
                case 15 -> r = (r & ~0x7f) | bits(this.page, 0, 7);
            }
        } else if (bit(page, 6) != 0) {
            if ((address & 1) == 0) {
                if (address <= 10) r = chL[bits(address, 1, 3)];
            } else if (address <= 11) {
                r = chR[bits(address, 1, 3)];
            }
        } else {
            Voice v = voice[bits(page, 0, 5)];
            if (bit(page, 5) != 0) {
                switch (address) {
                    case 0 -> r = v.cr();
                    case 1 -> r = (r & ~0xfffff800) | (v.start & 0xfffff800);
                    case 2 -> r = (r & ~0xffffff80) | (v.end & 0xffffff80);
                    case 3 -> r = v.accum;
                    case 4 -> r = v.o[4][0];
                    case 5 -> r = v.o[3][0];
                    case 6 -> r = v.o[3][1];
                    case 7 -> r = v.o[2][0];
                    case 8 -> r = v.o[2][1];
                    case 9 -> r = v.o[1][0];
                    case 10 -> r = (r & ~0x7f) | bits(wSt, 0, 7);
                    case 11 -> r = (r & ~0x7f) | bits(wEnd, 0, 7);
                    case 12 -> r = (r & ~0x7f) | bits(lrEnd, 0, 7);
                }
            } else {
                switch (address) {
                    case 0 -> r = v.cr();
                    case 1 -> r = (r & ~0x1ffff) | bits(v.fc, 0, 17);
                    case 2 -> r = (r & ~0xffff) | bits(v.lvol, 0, 16);
                    case 3 -> r = (r & ~0xff00) | (bits(v.lvramp, 0, 8) << 8);
                    case 4 -> r = (r & ~0xffff) | bits(v.rvol, 0, 16);
                    case 5 -> r = (r & ~0xff00) | (bits(v.rvramp, 0, 8) << 8);
                    case 6 -> r = (r & ~0x01ff) | bits(v.ecount, 0, 9);
                    case 7 -> r = (r & ~0xffff) | bits(v.k2, 0, 16);
                    case 8 -> r = (r & ~0xff01) | (bits(v.k2ramp, 0, 8) << 8) | (v.k2slow ? 1 : 0);
                    case 9 -> r = (r & ~0xffff) | bits(v.k1, 0, 16);
                    case 10 -> r = (r & ~0xff01) | (bits(v.k1ramp, 0, 8) << 8) | (v.k1slow ? 1 : 0);
                    case 11 -> r = (r & ~0x1f) | bits(active, 0, 5);
                    case 12 -> r = (r & ~0x1f) | (lrclkEn ? 1 : 0) | (wclkEn ? 2 : 0) | (bclkEn ? 4 : 0) | (master ? 8 : 0) | (dual ? 0x10 : 0);
                }
            }
        }
        return r;
    }

    private void regsW(int page, int address, int data) {
        if (address >= 13) {
            if (address == 15) this.page = bits(data, 0, 7);
            return;
        }
        if (bit(page, 6) != 0) {
            if (address <= 11) {
                int v = clamp20(signExt(bits(data, 0, 23), 23));
                if ((address & 1) == 0) chL[bits(address, 1, 3)] = v;
                else chR[bits(address, 1, 3)] = v;
            }
            return;
        }
        Voice v = voice[bits(page, 0, 5)];
        if (bit(page, 5) != 0) {
            switch (address) {
                case 0 -> v.crW(data);
                case 1 -> v.start = data & 0xfffff800;
                case 2 -> v.end = data & 0xffffff80;
                case 3 -> v.accum = data;
                case 4 -> v.o[4][0] = signExt(bits(data, 0, 18), 18);
                case 5 -> v.o[3][0] = signExt(bits(data, 0, 18), 18);
                case 6 -> v.o[3][1] = signExt(bits(data, 0, 18), 18);
                case 7 -> v.o[2][0] = signExt(bits(data, 0, 18), 18);
                case 8 -> v.o[2][1] = signExt(bits(data, 0, 18), 18);
                case 9 -> v.o[1][0] = signExt(bits(data, 0, 18), 18);
                case 10 -> wSt = bits(data, 0, 7);
                case 11 -> wEnd = bits(data, 0, 7);
                case 12 -> lrEnd = bits(data, 0, 7);
            }
        } else {
            switch (address) {
                case 0 -> v.crW(data);
                case 1 -> v.fc = bits(data, 0, 17);
                case 2 -> v.lvol = bits(data, 0, 16);
                case 3 -> v.lvramp = bits(data, 8, 8);
                case 4 -> v.rvol = bits(data, 0, 16);
                case 5 -> v.rvramp = bits(data, 8, 8);
                case 6 -> v.ecount = (short) bits(data, 0, 9);
                case 7 -> v.k2 = bits(data, 0, 16);
                case 8 -> { v.k2slow = (data & 1) != 0; v.k2ramp = (data >> 8) & 0xff; }
                case 9 -> v.k1 = bits(data, 0, 16);
                case 10 -> { v.k1slow = (data & 1) != 0; v.k1ramp = (data >> 8) & 0xff; }
                case 11 -> active = Math.max(4, bits(data, 0, 5));
                case 12 -> {
                    lrclkEn = (data & 1) != 0;
                    wclkEn = (data & 2) != 0;
                    bclkEn = (data & 4) != 0;
                    master = (data & 8) != 0;
                    dual = (data & 0x10) != 0;
                }
            }
        }
    }
}
