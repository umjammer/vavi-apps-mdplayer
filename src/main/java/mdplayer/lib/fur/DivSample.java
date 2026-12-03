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

import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import static java.lang.System.getLogger;


/**
 * A sample (port of sample.h/sample.cpp, the playback part).
 * <p>
 * Every depth is kept in its own buffer like furnace does: {@link #data16} for 16 bit,
 * {@link #data}[depth] for the others. {@link #render} decodes the stored depth to 16 bit and
 * then encodes the formats the song's chips asked for.
 */
public class DivSample {

    private static final Logger logger = getLogger(DivSample.class.getName());

    public static final int DEPTH_1BIT = 0;
    public static final int DEPTH_1BIT_DPCM = 1;
    public static final int DEPTH_YMZ_ADPCM = 3;
    public static final int DEPTH_QSOUND_ADPCM = 4;
    public static final int DEPTH_ADPCM_A = 5;
    public static final int DEPTH_ADPCM_B = 6;
    public static final int DEPTH_ADPCM_K = 7;
    public static final int DEPTH_8BIT = 8;
    public static final int DEPTH_BRR = 9;
    public static final int DEPTH_VOX = 10;
    public static final int DEPTH_MULAW = 11;
    public static final int DEPTH_C219 = 12;
    public static final int DEPTH_IMA_ADPCM = 13;
    public static final int DEPTH_12BIT = 14;
    public static final int DEPTH_4BIT = 15;
    public static final int DEPTH_16BIT = 16;
    public static final int DEPTH_MAX = 17;

    public static final int LOOP_FORWARD = 0;
    public static final int LOOP_BACKWARD = 1;
    public static final int LOOP_PINGPONG = 2;

    public static final int MAX_SAMPLE_TYPE = 4;

    public String name = "";
    public int centerRate = 8372, loopStart = -1, loopEnd = -1;
    public int legacyRate = 32000;
    public int depth = DEPTH_16BIT;
    public boolean loop, brrEmphasis = true, brrNoFilter, dither;
    public int loopMode = LOOP_FORWARD;
    public final boolean[][] renderOn = new boolean[MAX_SAMPLE_TYPE][DivSong.MAX_CHIPS];

    /** 16 bit samples */
    public short[] data16;
    /** the other depths, data[DEPTH_8BIT] is signed 8 bit */
    public final byte[][] data = new byte[DEPTH_MAX][];
    /** byte length of each depth */
    public final int[] length = new int[DEPTH_MAX];
    /** sample count */
    public int samples;

    public DivSample() {
        for (boolean[] r : renderOn) java.util.Arrays.fill(r, true);
    }

    /** signed 8 bit data */
    public byte[] data8() {
        return data[DEPTH_8BIT];
    }

    public int length8() {
        return length[DEPTH_8BIT];
    }

    /** the data of a depth as bytes, 16 bit little endian (furnace's getCurBuf on that depth) */
    public byte[] getBuf(int depth) {
        if (depth == DEPTH_16BIT) {
            if (data16 == null) return new byte[0];
            byte[] b = new byte[data16.length * 2];
            for (int i = 0; i < data16.length; i++) {
                b[i * 2] = (byte) data16[i];
                b[i * 2 + 1] = (byte) (data16[i] >> 8);
            }
            return b;
        }
        byte[] b = depth >= 0 && depth < DEPTH_MAX ? data[depth] : null;
        return b == null ? new byte[0] : b;
    }

    public byte[] getCurBuf() {
        return getBuf(depth);
    }

    public int getCurBufLen() {
        return depth >= 0 && depth < DEPTH_MAX ? length[depth] : 0;
    }

    public boolean readSampleData(SafeReader reader, int version) {
        int vol = 0;
        int pitch = 0;
        String magic = reader.readMagic();
        if (!magic.equals("SMPL") && !magic.equals("SMP2")) {
            logger.log(Level.DEBUG, "header is invalid: " + magic);
            return false;
        }
        boolean isNewSample = magic.equals("SMP2");
        reader.readI();

        name = reader.readString();
        samples = reader.readI();
        if (!isNewSample) {
            loopEnd = samples;
        }
        centerRate = reader.readI();
        legacyRate = centerRate;

        if (isNewSample) {
            centerRate = reader.readI();
            depth = reader.readUC();
            if (version >= 123) {
                loopMode = reader.readUC();
            } else {
                loopMode = LOOP_FORWARD;
                reader.readC();
            }
            if (version >= 129) {
                brrEmphasis = reader.readC() != 0;
            } else {
                reader.readC();
            }
            if (version >= 159) {
                int c = reader.readC();
                dither = (c & 1) != 0;
                if (version >= 213) brrNoFilter = (c & 2) != 0;
            } else {
                reader.readC();
            }
            loopStart = reader.readI();
            loopEnd = reader.readI();
            loop = loopStart >= 0 && loopEnd >= 0;

            for (int i = 0; i < MAX_SAMPLE_TYPE; i++) {
                int outMask = reader.readI();
                for (int j = 0; j < DivSong.MAX_CHIPS; j++) {
                    renderOn[i][j] = (outMask & (1 << j)) != 0;
                }
            }
        } else {
            if (version < 58) {
                vol = reader.readS();
                pitch = reader.readS();
            } else {
                reader.readI();
            }
            depth = reader.readUC();
            reader.readC();
            if (version >= 38) {
                centerRate = reader.readUS();
            } else {
                reader.readS();
            }
            if (version >= 19) {
                loopStart = reader.readI();
                loop = loopStart >= 0 && loopEnd >= 0;
            } else {
                reader.readI();
            }
        }

        if (version >= 58) {
            if (init(samples)) {
                if (depth == DEPTH_16BIT) {
                    for (int i = 0; i < length[DEPTH_16BIT] / 2; i++) data16[i] = (short) reader.readS();
                } else {
                    reader.read(data[depth], 0, length[depth]);
                }
            }
        } else {
            // legacy sample
            int len = Math.min(samples, 16777215);
            short[] raw = new short[len];
            for (int i = 0; i < len; i++) raw[i] = (short) reader.readS();
            if (depth != DEPTH_8BIT && depth != DEPTH_16BIT) {
                logger.log(Level.WARNING, "sample depth is wrong! (" + depth + ")");
                depth = DEPTH_16BIT;
            }
            samples = (int) ((double) samples / SAMPLE_PITCHES_SD[pitch]);
            if (init(samples)) {
                int k = 0;
                float mult = vol / 50.0f;
                for (double j = 0; j < len; j += SAMPLE_PITCHES_SD[pitch]) {
                    if (k >= samples) break;
                    if (depth == DEPTH_8BIT) {
                        float next = (raw[(int) j] - 0x80) * mult;
                        data[DEPTH_8BIT][k++] = (byte) Math.min(Math.max(next, -128), 127);
                    } else {
                        float next = raw[(int) j] * mult;
                        data16[k++] = (short) Math.min(Math.max(next, -32768), 32767);
                    }
                }
            }
        }
        return true;
    }

    private static final double[] SAMPLE_PITCHES_SD = {
            0.1666666666, 0.2, 0.25, 0.333333333, 0.5, 1, 2, 3, 4, 5, 6
    };

    public boolean isLoopable() {
        return loop && ((loopStart >= 0 && loopStart < loopEnd) && (loopEnd > loopStart && loopEnd <= samples));
    }

    private static int offsetOf(int offset, int depth) {
        return switch (depth) {
            case DEPTH_1BIT, DEPTH_1BIT_DPCM -> (offset + 7) / 8;
            case DEPTH_YMZ_ADPCM, DEPTH_QSOUND_ADPCM, DEPTH_ADPCM_A, DEPTH_ADPCM_B, DEPTH_ADPCM_K, DEPTH_VOX,
                 DEPTH_IMA_ADPCM, DEPTH_4BIT -> (offset + 1) / 2;
            case DEPTH_BRR -> 9 * ((offset + 15) / 16);
            case DEPTH_12BIT -> ((offset * 3) + 1) / 2;
            case DEPTH_16BIT -> offset * 2;
            default -> offset;
        };
    }

    public int getSampleOffset(int offset, int length, int depth) {
        if (length == 0 || offset == length) {
            return offsetOf(offset, depth);
        } else {
            return isLoopable() ? offsetOf(offset, depth) : offsetOf(length, depth);
        }
    }

    public int getLoopStartPosition(int depth) {
        return getSampleOffset(loopStart, 0, depth);
    }

    public int getLoopStartPosition() {
        return getLoopStartPosition(DEPTH_MAX);
    }

    public int getLoopEndPosition(int depth) {
        return getSampleOffset(loopEnd, samples, depth);
    }

    public int getLoopEndPosition() {
        return getLoopEndPosition(DEPTH_MAX);
    }

    public int getEndPosition(int depth) {
        if (depth >= 0 && depth < DEPTH_MAX && depth != 2) return length[depth];
        return samples;
    }

    public int getEndPosition() {
        return samples;
    }

    public void setSampleCount(int count) {
        samples = count;
        if (!isLoopable() || loopEnd < 0 || loopEnd > samples) loopEnd = samples;
    }

    private boolean initInternal(int d, int count) {
        if (count < 0) return false;
        int len, alloc;
        int fill = 0;
        switch (d) {
            case DEPTH_1BIT -> { len = (count + 7) / 8; alloc = len; }
            case DEPTH_1BIT_DPCM -> { len = 1 + ((((count - 1) / 8) + 15) & ~15); alloc = len; fill = 0xaa; }
            case DEPTH_YMZ_ADPCM -> { len = (count + 1) / 2; alloc = (len + 3) & ~3; }
            case DEPTH_QSOUND_ADPCM, DEPTH_VOX, DEPTH_4BIT -> { len = (count + 1) / 2; alloc = len; }
            case DEPTH_ADPCM_A, DEPTH_ADPCM_B -> { len = (((count + 1) / 2) + 255) & ~0xff; alloc = (len + 255) & ~0xff; fill = 0x80; }
            case DEPTH_ADPCM_K -> { len = (count + 1) / 2; alloc = (len + 255) & ~0xff; }
            case DEPTH_8BIT, DEPTH_MULAW, DEPTH_C219 -> { len = count; alloc = (count + 4095) & ~0xfff; }
            case DEPTH_BRR -> { len = 9 * ((count + 15) / 16); alloc = len + 9; }
            case DEPTH_IMA_ADPCM -> { len = 4 + ((count + 1) / 2); alloc = len; }
            case DEPTH_12BIT -> { len = ((count * 3) + 1) / 2; alloc = len + 8; }
            case DEPTH_16BIT -> {
                length[DEPTH_16BIT] = count * 2;
                data16 = new short[(count + 511) & ~0x1ff];
                return true;
            }
            default -> {
                return false;
            }
        }
        length[d] = len;
        data[d] = new byte[Math.max(alloc, 1)];
        if (fill != 0) java.util.Arrays.fill(data[d], (byte) fill);
        return true;
    }

    public boolean init(int count) {
        if (count < 0 || count > 16777215) return false;
        if (!initInternal(depth, count)) return false;
        setSampleCount(count);
        return true;
    }

    static final short[] C219_TABLE = {
            0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448, 480,
            512, 576, 640, 704, 768, 832, 896, 960, 1024, 1152, 1280, 1408, 1536, 1664, 1792, 1920,
            2048, 2176, 2304, 2432, 2560, 2688, 2816, 2944, 3072, 3200, 3328, 3456, 3584, 3712, 3840, 3968,
            4096, 4352, 4608, 4864, 5120, 5376, 5632, 5888, 6144, 6400, 6656, 6912, 7168, 7424, 7680, 7936,
            8192, 8448, 8704, 8960, 9216, 9472, 9728, 9984, 10240, 10496, 10752, 11008, 11264, 11520, 11776, 12032,
            12288, 12544, 12800, 13056, 13312, 13568, 13824, 14080, 14336, 14592, 14848, 15104, 15360, 15616, 15872, 16128,
            16384, 16640, 16896, 17152, 17408, 17920, 18432, 18944, 19456, 19968, 20480, 20992, 21504, 22016, 22528, 23040,
            23552, 24064, 24576, 25088, 25600, 26112, 26624, 27136, 27648, 28160, 28672, 29184, 29696, 30208, 30720, 31232
    };

    private static final int[] C219_HIGH_BIT_POS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 16, 24, 24, 48, 48, 48, 48};
    private static final int[] C219_SHIFT_TO_VAL = {5, 5, 5, 5, 5, 5, 5, 5, 5, 6, 7, 7, 8, 8, 8, 8};
    static final int[] ADPCM_K_TABLE = {0, 1, 2, 4, 8, 16, 32, 64, -128, -64, -32, -16, -8, -4, -2, -1};

    private static int bsr(int v) {
        return 32 - Integer.numberOfLeadingZeros(v);
    }

    /**
     * decodes the stored depth into 16 bit, then encodes the depths in formatMask.
     */
    public void render(int formatMask) {
        // step 1: convert to 16-bit if needed
        if (depth != DEPTH_16BIT) {
            byte[] src = data[depth];
            if (!initInternal(DEPTH_16BIT, samples)) return;
            switch (depth) {
                case DEPTH_1BIT -> {
                    for (int i = 0; i < samples; i++)
                        data16[i] = (short) ((((src[i >> 3] & 0xff) >> (i & 7)) & 1) != 0 ? 0x7fff : -0x7fff);
                }
                case DEPTH_1BIT_DPCM -> {
                    int accum = 0;
                    for (int i = 0; i < samples; i++) {
                        accum += (((src[i >> 3] & 0xff) >> (i & 7)) & 1) != 0 ? 1 : -1;
                        if (accum > 63) accum = 63;
                        if (accum < -64) accum = -64;
                        data16[i] = (short) (accum * 512);
                    }
                }
                case DEPTH_ADPCM_K -> {
                    byte s = 0;
                    for (int i = 0; i < samples; i++) {
                        int nibble = src[i >> 1] & 0xff;
                        if ((i & 1) != 0) nibble >>= 4; else nibble &= 15;
                        s += (byte) ADPCM_K_TABLE[nibble];
                        data16[i] = (short) (s << 8);
                    }
                }
                case DEPTH_8BIT -> {
                    for (int i = 0; i < samples; i++) data16[i] = (short) (src[i] << 8);
                }
                case DEPTH_MULAW -> {
                    for (int i = 0; i < samples; i++) {
                        int si = (src[i] & 0xff) ^ 0xff;
                        si = 0x3f800000 + (((si << 24) & 0x80000000) | ((si & 0x7f) << 19));
                        data16[i] = (short) (Float.intBitsToFloat(si) * 128.0f);
                    }
                }
                case DEPTH_C219 -> {
                    for (int i = 0; i < samples; i++) {
                        data16[i] = C219_TABLE[src[i] & 0x7f];
                        if ((src[i] & 0x80) != 0) data16[i] = (short) -data16[i];
                    }
                }
                case DEPTH_12BIT -> {
                    for (int i = 0, j = 0; i < samples; i += 2, j += 3) {
                        data16[i] = (short) (((src[j] & 0xff) << 8) | (((src[j + 1] & 0xff) << 4) & 0xf0));
                        if (i + 1 < samples) data16[i + 1] = (short) (((src[j + 2] & 0xff) << 8) | (src[j + 1] & 0xf0));
                    }
                }
                case DEPTH_4BIT -> {
                    for (int i = 0; i < samples; i++) {
                        int nibble = (i & 1) != 0 ? src[i >> 1] & 0xf : (src[i >> 1] & 0xff) >> 4;
                        data16[i] = (short) (((nibble << 12) | (nibble << 8) | (nibble << 4) | nibble) ^ 0x8000);
                    }
                }
                default -> {
                    if (!SampleCodecs.decode(this, depth, src)) {
                        logger.log(Level.WARNING, "sample depth " + depth + " can't be decoded yet: " + name);
                        return;
                    }
                }
            }
        }

        // step 2: render to other formats
        if (notInFormat(formatMask, DEPTH_1BIT)) {
            if (!initInternal(DEPTH_1BIT, samples)) return;
            byte[] d = data[DEPTH_1BIT];
            for (int i = 0; i < samples; i++) if (data16[i] > 0) d[i >> 3] |= (byte) (1 << (i & 7));
        }
        if (notInFormat(formatMask, DEPTH_1BIT_DPCM)) {
            if (!initInternal(DEPTH_1BIT_DPCM, samples)) return;
            byte[] d = data[DEPTH_1BIT_DPCM];
            int accum = 63;
            for (int i = 0; i < samples && (i >> 3) < length[DEPTH_1BIT_DPCM]; i++) {
                int next = ((data16[i] ^ 0x8000) & 0xffff) >> 9;
                if (next > accum) {
                    d[i >> 3] |= (byte) (1 << (i & 7));
                    accum++;
                } else {
                    d[i >> 3] &= (byte) ~(1 << (i & 7));
                    accum--;
                }
                if (accum < 0) accum = 0;
                if (accum > 127) accum = 127;
            }
        }
        if (notInFormat(formatMask, DEPTH_ADPCM_K)) {
            if (!initInternal(DEPTH_ADPCM_K, samples)) return;
            byte[] d = data[DEPTH_ADPCM_K];
            byte accum = 0;
            int out = 0;
            for (int i = 0; i < samples; i++) {
                byte target = (byte) (data16[i] >> 8);
                short delta = (short) (target - accum);
                int next = 0;
                if (delta != 0) {
                    int b = bsr(delta >= 0 ? delta : -delta);
                    if (delta >= 0) {
                        if (b > 7) b = 7;
                        next = b & 15;
                        if (next > 1) {
                            byte t1 = (byte) (accum + ADPCM_K_TABLE[next]);
                            byte t2 = (byte) (accum + ADPCM_K_TABLE[next - 1]);
                            byte d1 = (byte) ((t1 - target) < 0 ? (target - t1) : (t1 - target));
                            byte d2 = (byte) ((t2 - target) < 0 ? (target - t2) : (t2 - target));
                            if (d2 < d1) next--;
                        }
                    } else {
                        if (b > 8) b = 8;
                        next = (16 - b) & 15;
                        if (next < 15) {
                            byte t1 = (byte) (accum + ADPCM_K_TABLE[next]);
                            byte t2 = (byte) (accum + ADPCM_K_TABLE[next + 1]);
                            byte d1 = (byte) ((t1 - target) < 0 ? (target - t1) : (t1 - target));
                            byte d2 = (byte) ((t2 - target) < 0 ? (target - t2) : (t2 - target));
                            if (d2 < d1) next++;
                        }
                    }
                }
                out = (out & 0xff) >> 4;
                out |= next << 4;
                accum += (byte) ADPCM_K_TABLE[next];
                if ((i & 1) != 0) {
                    d[i >> 1] = (byte) out;
                    out = 0;
                }
            }
        }
        if (notInFormat(formatMask, DEPTH_8BIT)) {
            if (!initInternal(DEPTH_8BIT, samples)) return;
            byte[] d = data[DEPTH_8BIT];
            if (dither) {
                int lfsr = 0x6438;
                byte errorCur = 0;
                for (int i = 0; i < samples; i++) {
                    byte val = (byte) (Math.clamp(data16[i] + 128, -32768, 32767) >> 8);
                    byte errorLast = errorCur;
                    errorCur = (byte) ((val << 8) - data16[i]);
                    d[i] = (byte) Math.clamp(val - ((((errorLast + errorCur) >> 1) + (lfsr & 0xff)) >> 8), -128, 127);
                    lfsr = ((lfsr << 1) | (((lfsr >> 1) ^ (lfsr >> 2) ^ (lfsr >> 4) ^ (lfsr >> 15)) & 1)) & 0xffff;
                }
            } else {
                for (int i = 0; i < samples; i++) d[i] = (byte) (data16[i] >> 8);
            }
        }
        if (notInFormat(formatMask, DEPTH_MULAW)) {
            if (!initInternal(DEPTH_MULAW, samples)) return;
            byte[] d = data[DEPTH_MULAW];
            for (int i = 0; i < samples; i++) {
                float f = Math.abs((float) data16[i]);
                if (f > 32639.0f) f = 32639.0f;
                f /= 128.0f;
                f += 1.0f;
                int si = Float.floatToRawIntBits(f) - 0x3f800000;
                d[i] = (byte) ((((data16[i] < 0) ? 0x80 : 0) | (si & 0x03f80000) >> 19) ^ 0xff);
            }
        }
        if (notInFormat(formatMask, DEPTH_C219)) {
            if (!initInternal(DEPTH_C219, samples)) return;
            byte[] d = data[DEPTH_C219];
            for (int i = 0; i < samples; i++) {
                int s = data16[i];
                int x;
                boolean negate = (s & 0x8000) != 0;
                if (negate) s = (short) (s ^ 0xffff);
                if (s == 0) {
                    x = 0;
                } else if (s > 17152) {
                    x = ((s - 17152) >> 9) + 100;
                } else {
                    int b = bsr(s) - 1;
                    x = ((s - C219_TABLE[C219_HIGH_BIT_POS[b]]) >> C219_SHIFT_TO_VAL[b]) + C219_HIGH_BIT_POS[b];
                }
                if (x > 127) x = 127;
                d[i] = (byte) (x | (negate ? 0x80 : 0));
            }
        }
        if (notInFormat(formatMask, DEPTH_12BIT)) {
            if (!initInternal(DEPTH_12BIT, samples)) return;
            byte[] d = data[DEPTH_12BIT];
            for (int i = 0, j = 0; i < samples; i += 2, j += 3) {
                d[j] = (byte) (data16[i] >> 8);
                d[j + 1] = (byte) (((data16[i] >> 4) & 0xf) | ((i + 1 < samples ? (data16[i + 1] >> 4) & 0xf : 0) << 4));
                d[j + 2] = i + 1 < samples ? (byte) (data16[i + 1] >> 8) : 0;
            }
        }
        if (notInFormat(formatMask, DEPTH_4BIT)) {
            if (!initInternal(DEPTH_4BIT, samples)) return;
            byte[] d = data[DEPTH_4BIT];
            for (int i = 0; i < samples; i += 2) {
                int s = ((data16[i] ^ 0x8000) & 0xffff) >> 12;
                int s4 = s << 4;
                if (i + 1 < samples) s4 |= ((data16[i + 1] ^ 0x8000) & 0xffff) >> 12;
                d[i >> 1] = (byte) s4;
            }
        }
        for (int dd : new int[] {DEPTH_YMZ_ADPCM, DEPTH_QSOUND_ADPCM, DEPTH_ADPCM_A, DEPTH_ADPCM_B, DEPTH_BRR, DEPTH_VOX, DEPTH_IMA_ADPCM}) {
            if (notInFormat(formatMask, dd)) {
                int count = samples;
                if (dd == DEPTH_BRR) {
                    count = isLoopable() ? loopEnd : samples;
                    if (count > samples) count = samples;
                }
                if (!initInternal(dd, count)) return;
                if (!SampleCodecs.encode(this, dd)) {
                    logger.log(Level.DEBUG, "sample depth " + dd + " can't be encoded yet");
                }
            }
        }
    }

    private boolean notInFormat(int formatMask, int d) {
        return depth != d && (formatMask & (1 << d)) != 0;
    }
}
