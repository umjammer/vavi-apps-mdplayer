/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.fur;

import static mdplayer.lib.fur.DivSample.*;


/**
 * The compressed sample formats (ADPCM-A/B, YMZ, QSound, BRR, VOX, IMA).
 * <p>
 * ADPCM-A/B, YMZ, QSound and VOX are ports of superctr's adpcm codecs (extern/adpcm in furnace).
 * BRR and IMA are not here: no VGM-exportable chip uses them.
 */
final class SampleCodecs {

    private SampleCodecs() {}

    /**
     * decodes {@code src} of {@code depth} into {@link DivSample#data16}
     * @return false when not supported
     */
    static boolean decode(DivSample s, int depth, byte[] src) {
        short[] out = s.data16;
        int len = s.samples;
        switch (depth) {
            case DEPTH_YMZ_ADPCM -> ymzDecode(src, out, len);
            case DEPTH_QSOUND_ADPCM -> bsDecode(src, out, len);
            case DEPTH_ADPCM_A -> ymaDecode(src, out, len);
            case DEPTH_ADPCM_B -> ymbDecode(src, out, len);
            case DEPTH_VOX -> okiDecode(src, out, len);
            case DEPTH_BRR -> brrDecode(src, out, s.length[DEPTH_BRR], s.brrEmphasis);
            default -> {
                return false;
            }
        }
        return true;
    }

    /**
     * brrUtils.c brrDecode(): SNES BRR blocks (9 bytes, 16 samples) into 16 bit, until the block with the end
     * bit; the samples, doubled, are 15 bit wrapped. with emphasis, the S-DSP's gaussian filter is undone.
     * C writes whole blocks past {@code out}'s end when the sample count is not a multiple of 16: they are
     * dropped here.
     */
    private static void brrDecode(byte[] buf, short[] out, int len, boolean emphasis) {
        if (len == 0) return;
        short[] dec = new short[(len / 9 + 1) * 16];
        int total = 0;
        int last1 = 0, last2 = 0;
        len -= 8; // don't read out of bounds
        int b = 0;
        for (int i = 0; i < len; i += 9) {
            int control = buf[b] & 0xff;
            for (int j = 1; j < 9; j++) {
                int v = buf[b + j] & 0xff;
                for (int h = 0; h < 2; h++) {
                    int next = h == 0 ? v >> 4 : v & 15;
                    if ((next & 8) != 0) next |= 0xfffffff0;
                    if (control >= 0xd0) { // invalid shift
                        next = next < 0 ? 0xfffff800 : 0;
                    } else {
                        next <<= control >> 4; // range
                        next >>= 1;
                    }
                    switch (control & 0xc) { // filter
                        case 4 -> next += last1 + ((-last1) >> 4);
                        case 8 -> next += last1 * 2 + ((-last1 * 3) >> 5) - last2 + (last2 >> 4);
                        case 12 -> next += last1 * 2 + ((-last1 * 13) >> 6) - last2 + ((last2 * 3) >> 4);
                        default -> {
                        }
                    }
                    if (next > 32767) next = 32767;
                    if (next < -32768) next = -32768;
                    next &= 0x7fff;
                    if ((next & 0x4000) != 0) next |= 0xffff8000;
                    last2 = last1;
                    last1 = next;
                    dec[total + (j - 1) * 2 + h] = (short) (next << 1);
                }
            }
            total += 16; // end bit
            if ((control & 1) != 0) break;
            b += 9;
        }
        if (emphasis) {
            short x0, x1 = 0, x2 = 0;
            for (int i = 0; i <= total; i++) {
                x0 = x1;
                x1 = x2;
                x2 = i >= total ? 0 : dec[i];
                if (i == 0) continue;
                dec[i - 1] = (short) ((x0 * 370 + x1 * 1305 + x2 * 374) >> 11);
            }
        }
        System.arraycopy(dec, 0, out, 0, Math.min(total, out.length));
    }

    /**
     * encodes {@link DivSample#data16} into {@link DivSample#data}[depth], the buffer is already allocated
     * @return false when not supported
     */
    static boolean encode(DivSample s, int depth) {
        short[] in = s.data16;
        byte[] out = s.data[depth];
        int n = s.samples;
        switch (depth) {
            case DEPTH_YMZ_ADPCM -> ymzEncode(in, out, (n + 7) & ~0x7);
            case DEPTH_QSOUND_ADPCM -> bsEncode(in, out, n);
            case DEPTH_ADPCM_A -> ymaEncode(in, out, (n + 511) & ~0x1ff);
            case DEPTH_ADPCM_B -> ymbEncode(in, out, (n + 511) & ~0x1ff);
            case DEPTH_VOX -> okiEncode(in, out, n);
            case DEPTH_BRR -> {
                int count = s.isLoopable() ? Math.min(s.loopEnd, n) : n;
                brrEncode(in, out, count, s.loop ? s.loopStart : -1, s.brrEmphasis, s.brrNoFilter);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // ---- BRR (brrUtils.c)

    private static int brrNext(short[] buf, int j) {
        return buf[j] - (buf[j] >> 3);
    }

    /** one block of 16 samples with a range and a filter; last[0..1] and the error sum are updated */
    private static void brrEncodeBlock(short[] buf, byte[] out, int range, int filter, short[] last, int[] errorSum) {
        int sum = 0;
        for (int j = 0; j < 16; j++) {
            int s = brrNext(buf, j);
            int last1 = last[0], last2 = last[1];
            int pred = switch (filter) {
                case 1 -> s - (((last1 * 2) * 15) >> 4);
                case 2 -> s + (((last2 * 2) * 15) >> 4) - (((last1 * 2) * 61) >> 5);
                case 3 -> s + (((last2 * 2) * 13) >> 4) - (((last1 * 2) * 115) >> 6);
                default -> s;
            };
            pred = Math.clamp(pred, -32768, 32767);

            int preOut = pred >> range;
            if (range != 0) {
                if ((pred & (1 << (range >> 1))) != 0) preOut++;
                if (filter == 0 && range >= 12 && preOut < -7) preOut = -7;
            }
            preOut = Math.clamp(preOut, -8, 7);

            int nibble = preOut & 15;
            if ((j & 1) != 0) {
                out[j >> 1] |= (byte) nibble;
            } else {
                out[j >> 1] = (byte) (nibble << 4);
            }

            int nextDec = nibble;
            if ((nextDec & 8) != 0) nextDec |= 0xfffffff0;
            if (range >= 13) { // invalid shift
                nextDec = nextDec < 0 ? 0xfffff800 : 0;
            } else {
                nextDec <<= range;
                nextDec >>= 1;
            }
            switch (filter) {
                case 1 -> nextDec += last1 + ((-last1) >> 4);
                case 2 -> nextDec += last1 * 2 + ((-last1 * 3) >> 5) - last2 + (last2 >> 4);
                case 3 -> nextDec += last1 * 2 + ((-last1 * 13) >> 6) - last2 + ((last2 * 3) >> 4);
                default -> {}
            }
            nextDec &= 0x7fff;
            if ((nextDec & 0x4000) != 0) nextDec |= 0xffff8000;

            sum += Math.abs(s - (nextDec << 1));

            last[1] = (short) last1;
            last[0] = (short) nextDec;
        }
        errorSum[0] = sum;
    }

    /** furnace's pre-emphasis, so the hardware's gaussian interpolation does not dull the sample */
    private static int[] brrEmphasis(short[] in, int[] x) {
        for (int j = 0; j < 17; j++) {
            x[0] = x[1];
            x[1] = x[2];
            x[2] = in[j];
            if (j == 0) continue;
            int emphOut = ((x[1] << 11) - x[0] * 370 - in[j] * 374) / 1305;
            in[j - 1] = (short) Math.clamp(emphOut, -32768, 32767);
        }
        return x;
    }

    /** @return the bytes written, 9 a block, and one more block for the loop when there is one */
    static int brrEncode(short[] buf, byte[] out, int len, int loopStart, boolean emphasis, boolean noFilter) {
        if (len == 0) return 0;
        int total = 0, filter = 0, range = 0;
        int numFilters = noFilter ? 2 : 4;
        int[] x = new int[3];
        short[] in = new short[17];
        short[][][] last = new short[4][13][2];
        int[][] avgError = new int[4][13];
        byte[][][] possibleOut = new byte[4][13][8];
        int[] err = new int[1];
        int o = 0;

        for (int i = 0; i < len; i += 16) {
            if (i + 17 > len) {
                int p = i;
                for (int j = 0; j < 17; j++) {
                    if (p >= len) {
                        if (loopStart < 0 || loopStart >= len) {
                            in[j] = 0;
                        } else {
                            p = loopStart;
                            in[j] = buf[p++];
                        }
                    } else {
                        in[j] = buf[p++];
                    }
                }
            } else {
                System.arraycopy(buf, i, in, 0, 17);
            }
            if (emphasis) brrEmphasis(in, x);

            for (int j = 0; j < numFilters; j++) {
                for (int k = 0; k < 13; k++) {
                    brrEncodeBlock(in, possibleOut[j][k], k, j, last[j][k], err);
                    avgError[j][k] = err[0];
                }
            }

            int candError = Integer.MAX_VALUE;
            if (i == 0) {
                filter = 0;
                for (int k = 0; k < 13; k++) {
                    if (avgError[0][k] < candError) {
                        candError = avgError[0][k];
                        range = k;
                    }
                }
            } else {
                for (int j = 0; j < numFilters; j++) {
                    for (int k = 0; k < 13; k++) {
                        if (avgError[j][k] < candError) {
                            candError = avgError[j][k];
                            filter = j;
                            range = k;
                        }
                    }
                }
            }

            out[o] = (byte) ((range << 4) | (filter << 2) | ((i + 16 >= len && loopStart < 0) ? 1 : 0));
            System.arraycopy(possibleOut[filter][range], 0, out, o + 1, 8);

            short l1 = last[filter][range][0], l2 = last[filter][range][1];
            for (int j = 0; j < numFilters; j++) {
                for (int k = 0; k < 13; k++) {
                    last[j][k][0] = l1;
                    last[j][k][1] = l2;
                }
            }
            o += 9;
            total += 9;
        }
        // the loop block
        if (loopStart >= 0 && loopStart < len) {
            int p = loopStart;
            for (int i = 0; i < 17; i++) {
                if (p >= len) p = loopStart;
                in[i] = buf[p++];
            }
            if (emphasis) brrEmphasis(in, x);

            for (int j = 0; j < 2; j++) {
                for (int k = 0; k < 13; k++) {
                    brrEncodeBlock(in, possibleOut[j][k], k, j, last[j][k], err);
                    avgError[j][k] = err[0];
                }
            }
            int candError = Integer.MAX_VALUE;
            for (int j = 0; j < 2; j++) {
                for (int k = 0; k < 13; k++) {
                    if (avgError[j][k] < candError) {
                        candError = avgError[j][k];
                        filter = j;
                        range = k;
                    }
                }
            }
            if (o + 9 <= out.length) {
                out[o] = (byte) ((range << 4) | (filter << 2) | 3);
                System.arraycopy(possibleOut[filter][range], 0, out, o + 1, 8);
            }
            total += 9;
        }
        return total;
    }

    // ---- helpers

    /** a sample past the end of data16 reads as silence */
    private static int in(short[] b, int i) {
        return i < b.length ? b[i] : 0;
    }

    /** packs nibbles high first, ignoring what does not fit */
    private static final class NibbleWriter {
        final byte[] out;
        int pos, buf;
        boolean low;

        NibbleWriter(byte[] out) {
            this.out = out;
        }

        void put(int nibble) {
            if (low) {
                if (pos < out.length) out[pos] = (byte) (buf | (nibble & 15));
                pos++;
            } else {
                buf = (nibble & 15) << 4;
            }
            low = !low;
        }
    }

    /** the signed nibble at sample i, high nibble first */
    private static int nibble(byte[] b, int i) {
        int v = (i >> 1) < b.length ? b[i >> 1] : 0;
        return (i & 1) == 0 ? (byte) v >> 4 : (byte) (v << 4) >> 4;
    }

    /** (abs(step)<<16)/(stepSize<<14) as the c code computes it, clamped as unsigned */
    private static int quantize(int step, int stepSize) {
        int q = (Math.abs(step) << 16) / (stepSize << 14);
        if (q < 0 || q > 7) q = 7;
        return q;
    }

    // ---- ADPCM-A (yma_codec.c)

    private static final int[] YMA_STEP_TABLE = {
            16, 17, 19, 21, 23, 25, 28, 31,
            34, 37, 41, 45, 50, 55, 60, 66,
            73, 80, 88, 97, 107, 118, 130, 143,
            157, 173, 190, 209, 230, 253, 279, 307,
            337, 371, 408, 449, 494, 544, 598, 658,
            724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552
    };

    private static final int[] YMA_DELTA_TABLE = {1, 3, 5, 7, 9, 11, 13, 15, -1, -3, -5, -7, -9, -11, -13, -15};
    private static final int[] YMA_ADJUST_TABLE = {-1, -1, -1, -1, 2, 5, 7, 9};

    /** history[0] and stepHist[0] are the state */
    private static int ymaStep(int step, int[] st) {
        int stepSize = YMA_STEP_TABLE[st[1]];
        int delta = (short) (YMA_DELTA_TABLE[step & 15] * stepSize / 8);
        int out = (st[0] + delta) & 0xfff;
        if ((out & 0x800) != 0) out |= ~0xfff;
        st[0] = (short) out;
        st[1] = Math.clamp(st[1] + YMA_ADJUST_TABLE[step & 7], 0, 48);
        return (short) out;
    }

    private static int stepEncode(int input, int[] st, int[] table, boolean oki) {
        int stepSize = table[st[1]];
        int delta = (short) (input - st[0]);
        int sample = delta < 0 ? 8 : 0;
        delta = Math.abs(delta);
        for (int bit = 3; bit-- > 0; ) {
            if (delta >= stepSize) {
                sample |= 1 << bit;
                delta -= stepSize;
            }
            stepSize >>= 1;
        }
        if (oki) okiStep(sample, st); else ymaStep(sample, st);
        return sample;
    }

    private static int roundDown12(short[] in, int i) {
        int sample = in(in, i);
        if (sample < 0x7ff8) sample += 8;
        return (short) sample >> 4;
    }

    static void ymaEncode(short[] in, byte[] out, int len) {
        int[] st = new int[2];
        NibbleWriter w = new NibbleWriter(out);
        for (int i = 0; i < len; i++) {
            w.put(stepEncode(roundDown12(in, i), st, YMA_STEP_TABLE, false));
        }
    }

    static void ymaDecode(byte[] in, short[] out, int len) {
        int[] st = new int[2];
        for (int i = 0; i < len && i < out.length; i++) {
            out[i] = (short) (ymaStep(nibble(in, i), st) << 4);
        }
    }

    // ---- ADPCM-B (ymb_codec.c)

    private static final int[] YMB_STEP_TABLE = {57, 57, 57, 57, 77, 102, 128, 153};

    /** st[0] history, st[1] step size */
    private static int ymbStep(int step, int[] st) {
        int sign = step & 8;
        int delta = step & 7;
        int diff = ((1 + (delta << 1)) * st[1]) >> 3;
        int newval = st[0];
        int nstep = (YMB_STEP_TABLE[delta] * st[1]) >> 6;
        if (sign > 0) newval -= diff; else newval += diff;
        st[1] = Math.clamp(nstep, 127, 24576);
        newval = Math.clamp(newval, -32768, 32767);
        st[0] = newval;
        return newval;
    }

    static void ymbEncode(short[] in, byte[] out, int len) {
        int[] st = {0, 127};
        NibbleWriter w = new NibbleWriter(out);
        for (int i = 0; i < len; i++) {
            int step = (in(in, i) & -8) - st[0];
            int sample = quantize(step, st[1]);
            if (step < 0) sample |= 8;
            w.put(sample);
            ymbStep(sample, st);
        }
    }

    static void ymbDecode(byte[] in, short[] out, int len) {
        int[] st = {0, 127};
        for (int i = 0; i < len && i < out.length; i++) {
            out[i] = (short) ymbStep(nibble(in, i) & 15, st);
        }
    }

    // ---- YMZ ADPCM (ymz_codec.c)

    private static final int[] YMZ_STEP_TABLE = {230, 230, 230, 230, 307, 409, 512, 614};

    private static int ymzStep(int step, int[] st) {
        int sign = step & 8;
        int delta = step & 7;
        int diff = ((1 + (delta << 1)) * st[1]) >> 3;
        int newval = st[0];
        int nstep = (YMZ_STEP_TABLE[delta] * st[1]) >> 8;
        diff = Math.clamp(diff, 0, 32767);
        if (sign > 0) newval -= diff; else newval += diff;
        st[1] = Math.clamp(nstep, 127, 24576);
        newval = Math.clamp(newval, -32768, 32767);
        st[0] = newval;
        return newval;
    }

    static void ymzEncode(short[] in, byte[] out, int len) {
        int[] st = {0, 127};
        NibbleWriter w = new NibbleWriter(out);
        for (int i = 0; i < len; i++) {
            int step = (in(in, i) & -8) - st[0];
            int sample = quantize(step, st[1]);
            if (step < 0) sample |= 8;
            w.put(sample);
            ymzStep(sample, st);
        }
    }

    static void ymzDecode(byte[] in, short[] out, int len) {
        int[] st = {0, 127};
        for (int i = 0; i < len && i < out.length; i++) {
            st[0] = (short) (st[0] * 254 / 256); // high pass
            out[i] = (short) ymzStep(nibble(in, i) & 15, st);
        }
    }

    // ---- QSound ADPCM (bs_codec.c)

    private static final int[] BS_ADPCM_TABLE = {
            154, 154, 128, 102, 77, 58, 58, 58,
            58, 58, 58, 58, 77, 102, 128, 154
    };

    /** step is signed -8..7, st[0] history, st[1] step size */
    private static int bsStep(int step, int[] st) {
        int scale = st[1];
        int delta = ((1 + Math.abs(step << 1)) * scale) >> 1;
        int out = st[0];
        if (step <= 0) delta = -delta;
        out += delta;
        out = Math.clamp(out, -32768, 32767);
        scale = (scale * BS_ADPCM_TABLE[8 + step]) >> 6;
        st[1] = Math.clamp(scale, 1, 2000);
        st[0] = out;
        return out;
    }

    static void bsEncode(short[] in, byte[] out, int len) {
        int[] st = {0, 10};
        int filterHistory = 0;
        int filterState = 0;
        NibbleWriter w = new NibbleWriter(out);
        for (int i = 0; i < len; i++) {
            int x = in(in, i);
            // bs_hpf_step
            filterState = (filterState >> 2) + x - filterHistory;
            filterHistory = x;
            int filtered = Math.clamp((filterState >> 1) + x, -32768, 32767);

            int step = filtered - st[0];
            step = (step / st[1]) >> 1;
            step = Math.clamp(step, -8, 7);
            w.put(step);
            bsStep(step, st);
        }
    }

    static void bsDecode(byte[] in, short[] out, int len) {
        int[] st = {0, 10};
        for (int i = 0; i < len && i < out.length; i++) {
            out[i] = (short) bsStep(nibble(in, i), st);
        }
    }

    // ---- OKI VOX (oki_codec.c)

    private static final int[] OKI_ADJUST_TABLE = {-1, -1, -1, -1, 2, 4, 6, 8};

    private static int okiStep(int step, int[] st) {
        int stepSize = YMA_STEP_TABLE[st[1]];
        int delta = stepSize >> 3;
        if ((step & 1) != 0) delta += stepSize >> 2;
        if ((step & 2) != 0) delta += stepSize >> 1;
        if ((step & 4) != 0) delta += stepSize;
        if ((step & 8) != 0) delta = -delta;
        int out = Math.clamp(st[0] + delta, -2048, 2047);
        st[0] = out;
        st[1] = Math.clamp(st[1] + OKI_ADJUST_TABLE[step & 7], 0, 48);
        return out;
    }

    static void okiEncode(short[] in, byte[] out, int len) {
        int[] st = new int[2];
        NibbleWriter w = new NibbleWriter(out);
        for (int i = 0; i < len; i++) {
            w.put(stepEncode(roundDown12(in, i), st, YMA_STEP_TABLE, true));
        }
    }

    static void okiDecode(byte[] in, short[] out, int len) {
        int[] st = new int[2];
        for (int i = 0; i < len && i < out.length; i++) {
            out[i] = (short) (okiStep(nibble(in, i) & 15, st) << 4);
        }
    }
}
