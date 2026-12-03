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
            default -> {
                return false;
            }
        }
        return true;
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
            default -> {
                return false;
            }
        }
        return true;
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
