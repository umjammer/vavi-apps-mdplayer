/*
 * snes_spc 0.9.0 SPC_DSP (cycle accurate), as furnace carries it (platform/sound/snes), ported.
 * Copyright (C) 2007 Shay Green, LGPL 2.1 or later; furnace additions by tildearrow.
 */

package mdplayer.lib.snes;

/**
 * The S-DSP furnace plays SNES with: blargg's cycle accurate one, 32 clocks a sample, with furnace's
 * switch for the gaussian interpolation and its per voice outputs. Reads and writes its 64 KiB of ram
 * in place, echo buffer included.
 */
public class SpcDsp {

    public static final int VOICE_COUNT = 8, REGISTER_COUNT = 128;

    private static final int R_MVOLL = 0x0C, R_EVOLL = 0x2C, R_KON = 0x4C, R_KOFF = 0x5C, R_FLG = 0x6C,
            R_ENDX = 0x7C, R_EFB = 0x0D, R_PMON = 0x2D, R_NON = 0x3D, R_EON = 0x4D, R_DIR = 0x5D,
            R_ESA = 0x6D, R_EDL = 0x7D, R_FIR = 0x0F;
    private static final int V_VOLL = 0, V_PITCHL = 2, V_PITCHH = 3, V_SRCN = 4, V_ADSR0 = 5, V_ADSR1 = 6,
            V_GAIN = 7, V_ENVX = 8, V_OUTX = 9;

    private static final int ECHO_HIST_SIZE = 8, BRR_BUF_SIZE = 12, BRR_BLOCK_SIZE = 9;
    private static final int ENV_RELEASE = 0, ENV_ATTACK = 1, ENV_DECAY = 2, ENV_SUSTAIN = 3;

    private static final short[] GAUSS = {
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2,
            2, 2, 3, 3, 3, 3, 3, 4, 4, 4, 4, 4, 5, 5, 5, 5,
            6, 6, 6, 6, 7, 7, 7, 8, 8, 8, 9, 9, 9, 10, 10, 10,
            11, 11, 11, 12, 12, 13, 13, 14, 14, 15, 15, 15, 16, 16, 17, 17,
            18, 19, 19, 20, 20, 21, 21, 22, 23, 23, 24, 24, 25, 26, 27, 27,
            28, 29, 29, 30, 31, 32, 32, 33, 34, 35, 36, 36, 37, 38, 39, 40,
            41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53, 54, 55, 56,
            58, 59, 60, 61, 62, 64, 65, 66, 67, 69, 70, 71, 73, 74, 76, 77,
            78, 80, 81, 83, 84, 86, 87, 89, 90, 92, 94, 95, 97, 99, 100, 102,
            104, 106, 107, 109, 111, 113, 115, 117, 118, 120, 122, 124, 126, 128, 130, 132,
            134, 137, 139, 141, 143, 145, 147, 150, 152, 154, 156, 159, 161, 163, 166, 168,
            171, 173, 175, 178, 180, 183, 186, 188, 191, 193, 196, 199, 201, 204, 207, 210,
            212, 215, 218, 221, 224, 227, 230, 233, 236, 239, 242, 245, 248, 251, 254, 257,
            260, 263, 267, 270, 273, 276, 280, 283, 286, 290, 293, 297, 300, 304, 307, 311,
            314, 318, 321, 325, 328, 332, 336, 339, 343, 347, 351, 354, 358, 362, 366, 370,
            374, 378, 381, 385, 389, 393, 397, 401, 405, 410, 414, 418, 422, 426, 430, 434,
            439, 443, 447, 451, 456, 460, 464, 469, 473, 477, 482, 486, 491, 495, 499, 504,
            508, 513, 517, 522, 527, 531, 536, 540, 545, 550, 554, 559, 563, 568, 573, 577,
            582, 587, 592, 596, 601, 606, 611, 615, 620, 625, 630, 635, 640, 644, 649, 654,
            659, 664, 669, 674, 678, 683, 688, 693, 698, 703, 708, 713, 718, 723, 728, 732,
            737, 742, 747, 752, 757, 762, 767, 772, 777, 782, 787, 792, 797, 802, 806, 811,
            816, 821, 826, 831, 836, 841, 846, 851, 855, 860, 865, 870, 875, 880, 884, 889,
            894, 899, 904, 908, 913, 918, 923, 927, 932, 937, 941, 946, 951, 955, 960, 965,
            969, 974, 978, 983, 988, 992, 997, 1001, 1005, 1010, 1014, 1019, 1023, 1027, 1032, 1036,
            1040, 1045, 1049, 1053, 1057, 1061, 1066, 1070, 1074, 1078, 1082, 1086, 1090, 1094, 1098, 1102,
            1106, 1109, 1113, 1117, 1121, 1125, 1128, 1132, 1136, 1139, 1143, 1146, 1150, 1153, 1157, 1160,
            1164, 1167, 1170, 1174, 1177, 1180, 1183, 1186, 1190, 1193, 1196, 1199, 1202, 1205, 1207, 1210,
            1213, 1216, 1219, 1221, 1224, 1227, 1229, 1232, 1234, 1237, 1239, 1241, 1244, 1246, 1248, 1251,
            1253, 1255, 1257, 1259, 1261, 1263, 1265, 1267, 1269, 1270, 1272, 1274, 1275, 1277, 1279, 1280,
            1282, 1283, 1284, 1286, 1287, 1288, 1290, 1291, 1292, 1293, 1294, 1295, 1296, 1297, 1297, 1298,
            1299, 1300, 1300, 1301, 1302, 1302, 1303, 1303, 1303, 1304, 1304, 1304, 1304, 1304, 1305, 1305,
    };

    private static final int SIMPLE_COUNTER_RANGE = 2048 * 5 * 3; // 30720

    private static final int[] COUNTER_RATES = {
            SIMPLE_COUNTER_RANGE + 1, // never fires
            2048, 1536,
            1280, 1024, 768,
            640, 512, 384,
            320, 256, 192,
            160, 128, 96,
            80, 64, 48,
            40, 32, 24,
            20, 16, 12,
            10, 8, 6,
            5, 4, 3,
            2,
            1
    };

    private static final int[] COUNTER_OFFSETS = {
            1, 0, 1040,
            536, 0, 1040,
            536, 0, 1040,
            536, 0, 1040,
            536, 0, 1040,
            536, 0, 1040,
            536, 0, 1040,
            536, 0, 1040,
            536, 0, 1040,
            536, 0, 1040,
            0,
            0
    };

    private static final class Voice {
        final int[] buf = new int[BRR_BUF_SIZE * 2];
        int bufPos, interpPos, brrAddr, brrOffset;
        /** offset of the voice's registers in regs */
        int regs;
        int vbit, konDelay, envMode, env, hiddenEnv, tEnvxOut;
        final short[] out = new short[2];
        boolean interpolate = true;
    }

    // state_t
    public final byte[] regs = new byte[REGISTER_COUNT];
    private final int[][] echoHist = new int[ECHO_HIST_SIZE * 2][2];
    private int echoHistPos;
    private int everyOtherSample, kon, noise, counter, echoOffset, echoLength, phase;
    private boolean konCheck;
    private int newKon, endxBuf, envxBuf, outxBuf;
    private int tPmon, tNon, tEon, tDir, tKoff;
    private int tBrrNextAddr, tAdsr0, tBrrHeader, tBrrByte, tSrcn, tEsa, tEchoEnabled;
    private int tDirAddr, tPitch, tOutput, tLooped, tEchoPtr;
    private final int[] tMainOut = new int[2], tEchoOut = new int[2], tEchoIn = new int[2];
    private final Voice[] voices = new Voice[VOICE_COUNT];
    private byte[] ram;
    private int muteMask;

    /** the last sample out (echo_27's), left and right */
    public int outL, outR;

    public SpcDsp() {
        for (int i = 0; i < VOICE_COUNT; i++) voices[i] = new Voice();
    }

    private int reg(int n) {
        return regs[n] & 0xff;
    }

    private int vreg(Voice v, int n) {
        return regs[v.regs + n] & 0xff;
    }

    private static int clamp16(int io) {
        if ((short) io != io) io = (io >> 31) ^ 0x7FFF;
        return io;
    }

    private int ram(int addr) {
        return ram[addr & 0xffff] & 0xff;
    }

    private int getLe16(int addr) {
        return ram(addr) | (ram(addr + 1) << 8);
    }

    // ----- api -----

    /** init(): the ram is the caller's, in place */
    public void init(byte[] ram64k) {
        ram = ram64k;
        muteMask = 0;
        reset();
    }

    public void setupInterpolation(boolean interpolate) {
        for (Voice v : voices) v.interpolate = interpolate;
    }

    public void reset() {
        byte[] initial = new byte[REGISTER_COUNT];
        initial[R_FLG] = (byte) 0xE0;
        load(initial);
    }

    public void load(byte[] r) {
        System.arraycopy(r, 0, regs, 0, REGISTER_COUNT);
        // memset of the rest of the state
        for (int[] h : echoHist) h[0] = h[1] = 0;
        everyOtherSample = kon = noise = counter = echoOffset = echoLength = phase = 0;
        konCheck = false;
        newKon = endxBuf = envxBuf = outxBuf = 0;
        tPmon = tNon = tEon = tDir = tKoff = 0;
        tBrrNextAddr = tAdsr0 = tBrrHeader = tBrrByte = tSrcn = tEsa = tEchoEnabled = 0;
        tDirAddr = tPitch = tOutput = tLooped = tEchoPtr = 0;
        tMainOut[0] = tMainOut[1] = tEchoOut[0] = tEchoOut[1] = tEchoIn[0] = tEchoIn[1] = 0;
        for (int i = VOICE_COUNT; --i >= 0; ) {
            Voice v = voices[i];
            boolean interp = v.interpolate;
            java.util.Arrays.fill(v.buf, 0);
            v.bufPos = v.interpPos = v.brrAddr = 0;
            v.konDelay = v.envMode = v.env = v.hiddenEnv = v.tEnvxOut = 0;
            v.out[0] = v.out[1] = 0;
            v.interpolate = interp; // set by setupInterpolation, after the state the C clears
            v.brrOffset = 1;
            v.vbit = 1 << i;
            v.regs = i * 0x10;
        }
        newKon = reg(R_KON);
        tDir = reg(R_DIR);
        tEsa = reg(R_ESA);
        softResetCommon();
    }

    private void softResetCommon() {
        noise = 0x4000;
        echoHistPos = 0;
        everyOtherSample = 1;
        echoOffset = 0;
        phase = 0;
        counter = 0;
    }

    public void softReset() {
        regs[R_FLG] = (byte) 0xE0;
        softResetCommon();
    }

    public int read(int addr) {
        return regs[addr] & 0xff;
    }

    public void write(int addr, int data) {
        regs[addr] = (byte) data;
        switch (addr & 0x0F) {
            case V_ENVX -> envxBuf = data & 0xff;
            case V_OUTX -> outxBuf = data & 0xff;
            case 0x0C -> {
                if (addr == R_KON) newKon = data & 0xff;
                if (addr == R_ENDX) { // always cleared, regardless of data written
                    endxBuf = 0;
                    regs[R_ENDX] = 0;
                }
            }
            default -> {
            }
        }
    }

    public void muteVoices(int mask) {
        muteMask = mask;
    }

    /** a voice's last output, left and right (furnace's addition) */
    public short voiceOut(int voice, int ch) {
        return voices[voice].out[ch];
    }

    // ----- internals -----

    private void runCounters() {
        if (--counter < 0) counter = SIMPLE_COUNTER_RANGE - 1;
    }

    private int readCounter(int rate) {
        return (int) ((Integer.toUnsignedLong(counter + COUNTER_OFFSETS[rate])) % COUNTER_RATES[rate]);
    }

    private int interpolate(Voice v) {
        if (v.interpolate) {
            int offset = (v.interpPos >> 4) & 0xFF;
            int fwd = 255 - offset, rev = offset;
            int in = (v.interpPos >> 12) + v.bufPos;
            int out;
            out = (GAUSS[fwd] * v.buf[in]) >> 11;
            out += (GAUSS[fwd + 256] * v.buf[in + 1]) >> 11;
            out += (GAUSS[rev + 256] * v.buf[in + 2]) >> 11;
            out = (short) out;
            out += (GAUSS[rev] * v.buf[in + 3]) >> 11;
            out = clamp16(out);
            out &= ~1;
            return out;
        } else {
            return v.buf[(v.interpPos >> 12) + v.bufPos]; // furnace: no interpolation
        }
    }

    private void runEnvelope(Voice v) {
        int env = v.env;
        if (v.envMode == ENV_RELEASE) {
            if ((env -= 0x8) < 0) env = 0;
            v.env = env;
        } else {
            int rate;
            int envData = vreg(v, V_ADSR1);
            if ((tAdsr0 & 0x80) != 0) { // ADSR
                if (v.envMode >= ENV_DECAY) {
                    env--;
                    env -= env >> 8;
                    rate = envData & 0x1F;
                    if (v.envMode == ENV_DECAY) rate = ((tAdsr0 >> 3) & 0x0E) + 0x10;
                } else { // attack
                    rate = (tAdsr0 & 0x0F) * 2 + 1;
                    env += rate < 31 ? 0x20 : 0x400;
                }
            } else { // GAIN
                envData = vreg(v, V_GAIN);
                int mode = envData >> 5;
                if (mode < 4) { // direct
                    env = envData * 0x10;
                    rate = 31;
                } else {
                    rate = envData & 0x1F;
                    if (mode == 4) { // linear decrease
                        env -= 0x20;
                    } else if (mode < 6) { // exponential decrease
                        env--;
                        env -= env >> 8;
                    } else { // linear increase
                        env += 0x20;
                        if (mode > 6 && Integer.compareUnsigned(v.hiddenEnv, 0x600) >= 0) {
                            env += 0x8 - 0x20; // two-slope linear increase
                        }
                    }
                }
            }
            if ((env >> 8) == (envData >> 5) && v.envMode == ENV_DECAY) v.envMode = ENV_SUSTAIN;
            v.hiddenEnv = env;
            if (Integer.compareUnsigned(env, 0x7FF) > 0) {
                env = env < 0 ? 0 : 0x7FF;
                if (v.envMode == ENV_ATTACK) v.envMode = ENV_DECAY;
            }
            if (readCounter(rate) == 0) v.env = env;
        }
    }

    private void decodeBrr(Voice v) {
        int nybbles = tBrrByte * 0x100 + ram(v.brrAddr + v.brrOffset + 1);
        int header = tBrrHeader;
        int pos = v.bufPos;
        if ((v.bufPos += 4) >= BRR_BUF_SIZE) v.bufPos = 0;
        for (int end = pos + 4; pos < end; pos++, nybbles <<= 4) {
            int s = ((short) nybbles) >> 12;
            int shift = header >> 4;
            s = (s << shift) >> 1;
            if (shift >= 0xD) s = (s >> 25) << 11; // invalid range
            int filter = header & 0x0C;
            int p1 = v.buf[pos + BRR_BUF_SIZE - 1];
            int p2 = v.buf[pos + BRR_BUF_SIZE - 2] >> 1;
            if (filter >= 8) {
                s += p1;
                s -= p2;
                if (filter == 8) {
                    s += p2 >> 4;
                    s += (p1 * -3) >> 6;
                } else {
                    s += (p1 * -13) >> 7;
                    s += (p2 * 3) >> 4;
                }
            } else if (filter != 0) {
                s += p1 >> 1;
                s += (-p1) >> 5;
            }
            s = clamp16(s);
            s = (short) (s * 2);
            v.buf[pos + BRR_BUF_SIZE] = v.buf[pos] = s;
        }
    }

    private void misc27() {
        tPmon = reg(R_PMON) & 0xFE;
    }

    private void misc28() {
        tNon = reg(R_NON);
        tEon = reg(R_EON);
        tDir = reg(R_DIR);
    }

    private void misc29() {
        if ((everyOtherSample ^= 1) != 0) newKon &= ~kon;
    }

    private void misc30() {
        if (everyOtherSample != 0) {
            kon = newKon;
            tKoff = reg(R_KOFF) | muteMask;
        }
        runCounters();
        if (readCounter(reg(R_FLG) & 0x1F) == 0) {
            int feedback = (noise << 13) ^ (noise << 14);
            noise = (feedback & 0x4000) ^ (noise >> 1);
        }
    }

    private void v1(Voice v) {
        tDirAddr = (tDir * 0x100 + tSrcn * 4) & 0xffff;
        tSrcn = vreg(v, V_SRCN);
    }

    private void v2(Voice v) {
        int entry = tDirAddr;
        if (v.konDelay == 0) entry += 2;
        tBrrNextAddr = getLe16(entry);
        tAdsr0 = vreg(v, V_ADSR0);
        tPitch = vreg(v, V_PITCHL);
    }

    private void v3a(Voice v) {
        tPitch += (vreg(v, V_PITCHH) & 0x3F) << 8;
    }

    private void v3b(Voice v) {
        tBrrByte = ram(v.brrAddr + v.brrOffset);
        tBrrHeader = ram(v.brrAddr);
    }

    private void v3c(Voice v) {
        if ((tPmon & v.vbit) != 0) tPitch += ((tOutput >> 5) * tPitch) >> 10;
        if (v.konDelay != 0) {
            if (v.konDelay == 5) {
                v.brrAddr = tBrrNextAddr;
                v.brrOffset = 1;
                v.bufPos = 0;
                tBrrHeader = 0; // header is ignored on this sample
                konCheck = true;
            }
            v.env = 0;
            v.hiddenEnv = 0;
            v.interpPos = 0;
            if ((--v.konDelay & 3) != 0) v.interpPos = 0x4000;
            tPitch = 0;
        }
        {
            int output = interpolate(v);
            if ((tNon & v.vbit) != 0) output = (short) (noise * 2);
            tOutput = ((output * v.env) >> 11) & ~1;
            v.tEnvxOut = (v.env >> 4) & 0xff;
        }
        if ((reg(R_FLG) & 0x80) != 0 || (tBrrHeader & 3) == 1) {
            v.envMode = ENV_RELEASE;
            v.env = 0;
        }
        if (everyOtherSample != 0) {
            if ((tKoff & v.vbit) != 0) v.envMode = ENV_RELEASE;
            if ((kon & v.vbit) != 0) {
                v.konDelay = 5;
                v.envMode = ENV_ATTACK;
            }
        }
        if (v.konDelay == 0) runEnvelope(v);
    }

    private void voiceOutput(Voice v, int ch) {
        int amp = (tOutput * (byte) regs[v.regs + V_VOLL + ch]) >> 7;
        v.out[ch] = (short) amp;
        tMainOut[ch] = clamp16(tMainOut[ch] + amp);
        if ((tEon & v.vbit) != 0) tEchoOut[ch] = clamp16(tEchoOut[ch] + amp);
    }

    private void v4(Voice v) {
        tLooped = 0;
        if (v.interpPos >= 0x4000) {
            decodeBrr(v);
            if ((v.brrOffset += 2) >= BRR_BLOCK_SIZE) {
                v.brrAddr = (v.brrAddr + BRR_BLOCK_SIZE) & 0xFFFF;
                if ((tBrrHeader & 1) != 0) {
                    v.brrAddr = tBrrNextAddr;
                    tLooped = v.vbit;
                }
                v.brrOffset = 1;
            }
        }
        v.interpPos = (v.interpPos & 0x3FFF) + tPitch;
        if (v.interpPos > 0x7FFF) v.interpPos = 0x7FFF;
        voiceOutput(v, 0);
    }

    private void v5(Voice v) {
        voiceOutput(v, 1);
        int eb = reg(R_ENDX) | tLooped;
        if (v.konDelay == 5) eb &= ~v.vbit;
        endxBuf = eb & 0xff;
    }

    private void v6(Voice v) {
        outxBuf = (tOutput >> 8) & 0xff;
    }

    private void v7(Voice v) {
        regs[R_ENDX] = (byte) endxBuf;
        envxBuf = v.tEnvxOut;
    }

    private void v8(Voice v) {
        regs[v.regs + V_OUTX] = (byte) outxBuf;
    }

    private void v9(Voice v) {
        regs[v.regs + V_ENVX] = (byte) envxBuf;
    }

    private void v3(Voice v) {
        v3a(v);
        v3b(v);
        v3c(v);
    }

    private void v7v4v1(int i) {
        v7(voices[i]);
        v1(voices[i + 3]);
        v4(voices[i + 1]);
    }

    private void v8v5v2(int i) {
        v8(voices[i]);
        v5(voices[i + 1]);
        v2(voices[i + 2]);
    }

    private void v9v6v3(int i) {
        v9(voices[i]);
        v6(voices[i + 1]);
        v3(voices[i + 2]);
    }

    // echo

    private int[] echoFir(int i) {
        return echoHist[echoHistPos + i];
    }

    private int calcFir(int i, int ch) {
        return (echoFir(i + 1)[ch] * (byte) regs[R_FIR + i * 0x10]) >> 6;
    }

    private void echoRead(int ch) {
        int p = tEchoPtr + ch * 2;
        int s = (short) getLe16(p);
        echoFir(0)[ch] = echoFir(8)[ch] = s >> 1;
    }

    private void echo22() {
        if (++echoHistPos >= ECHO_HIST_SIZE) echoHistPos = 0;
        tEchoPtr = (tEsa * 0x100 + echoOffset) & 0xFFFF;
        echoRead(0);
        tEchoIn[0] = calcFir(0, 0);
        tEchoIn[1] = calcFir(0, 1);
    }

    private void echo23() {
        int l = calcFir(1, 0) + calcFir(2, 0);
        int r = calcFir(1, 1) + calcFir(2, 1);
        tEchoIn[0] += l;
        tEchoIn[1] += r;
        echoRead(1);
    }

    private void echo24() {
        int l = calcFir(3, 0) + calcFir(4, 0) + calcFir(5, 0);
        int r = calcFir(3, 1) + calcFir(4, 1) + calcFir(5, 1);
        tEchoIn[0] += l;
        tEchoIn[1] += r;
    }

    private void echo25() {
        int l = tEchoIn[0] + calcFir(6, 0);
        int r = tEchoIn[1] + calcFir(6, 1);
        l = (short) l;
        r = (short) r;
        l += (short) calcFir(7, 0);
        r += (short) calcFir(7, 1);
        l = clamp16(l);
        r = clamp16(r);
        tEchoIn[0] = l & ~1;
        tEchoIn[1] = r & ~1;
    }

    private int echoOutput(int ch) {
        int out = (short) ((tMainOut[ch] * (byte) regs[R_MVOLL + ch * 0x10]) >> 7) +
                (short) ((tEchoIn[ch] * (byte) regs[R_EVOLL + ch * 0x10]) >> 7);
        return clamp16(out);
    }

    private void echo26() {
        tMainOut[0] = echoOutput(0);
        int l = tEchoOut[0] + (short) ((tEchoIn[0] * (byte) regs[R_EFB]) >> 7);
        int r = tEchoOut[1] + (short) ((tEchoIn[1] * (byte) regs[R_EFB]) >> 7);
        l = clamp16(l);
        r = clamp16(r);
        tEchoOut[0] = l & ~1;
        tEchoOut[1] = r & ~1;
    }

    private void echo27() {
        int l = tMainOut[0];
        int r = echoOutput(1);
        tMainOut[0] = 0;
        tMainOut[1] = 0;
        if ((reg(R_FLG) & 0x40) != 0) {
            l = 0;
            r = 0;
        }
        outL = l;
        outR = r;
    }

    private void echo28() {
        tEchoEnabled = reg(R_FLG);
    }

    private void echoWrite(int ch) {
        if ((tEchoEnabled & 0x20) == 0) {
            int p = tEchoPtr + ch * 2;
            ram[p & 0xffff] = (byte) tEchoOut[ch];
            ram[(p + 1) & 0xffff] = (byte) (tEchoOut[ch] >> 8);
        }
        tEchoOut[ch] = 0;
    }

    private void echo29() {
        tEsa = reg(R_ESA);
        if (echoOffset == 0) echoLength = (reg(R_EDL) & 0x0F) * 0x800;
        echoOffset += 4;
        if (echoOffset >= echoLength) echoOffset = 0;
        echoWrite(0);
        tEchoEnabled = reg(R_FLG);
    }

    private void echo30() {
        echoWrite(1);
    }

    /** GEN_DSP_TIMING: one clock of the 32 a sample */
    private void clock(int p) {
        Voice[] vs = voices;
        switch (p) {
            case 0 -> { v5(vs[0]); v2(vs[1]); }
            case 1 -> { v6(vs[0]); v3(vs[1]); }
            case 2 -> v7v4v1(0);
            case 3 -> v8v5v2(0);
            case 4 -> v9v6v3(0);
            case 5 -> v7v4v1(1);
            case 6 -> v8v5v2(1);
            case 7 -> v9v6v3(1);
            case 8 -> v7v4v1(2);
            case 9 -> v8v5v2(2);
            case 10 -> v9v6v3(2);
            case 11 -> v7v4v1(3);
            case 12 -> v8v5v2(3);
            case 13 -> v9v6v3(3);
            case 14 -> v7v4v1(4);
            case 15 -> v8v5v2(4);
            case 16 -> v9v6v3(4);
            case 17 -> { v1(vs[0]); v7(vs[5]); v4(vs[6]); }
            case 18 -> v8v5v2(5);
            case 19 -> v9v6v3(5);
            case 20 -> { v1(vs[1]); v7(vs[6]); v4(vs[7]); }
            case 21 -> { v8(vs[6]); v5(vs[7]); v2(vs[0]); }
            case 22 -> { v3a(vs[0]); v9(vs[6]); v6(vs[7]); echo22(); }
            case 23 -> { v7(vs[7]); echo23(); }
            case 24 -> { v8(vs[7]); echo24(); }
            case 25 -> { v3b(vs[0]); v9(vs[7]); echo25(); }
            case 26 -> echo26();
            case 27 -> { misc27(); echo27(); }
            case 28 -> { misc28(); echo28(); }
            case 29 -> { misc29(); echo29(); }
            case 30 -> { misc30(); v3c(vs[0]); echo30(); }
            case 31 -> { v4(vs[0]); v1(vs[2]); }
            default -> {
            }
        }
    }

    /** runs {@code clocks} DSP clocks (32 a sample) */
    public void run(int clocks) {
        int p = phase;
        phase = (p + clocks) & 31;
        for (int i = 0; i < clocks; i++) {
            clock(p);
            p = (p + 1) & 31;
        }
    }
}
