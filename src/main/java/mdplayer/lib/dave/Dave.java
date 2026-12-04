/*
 * ep128emu -- portable Enterprise 128 emulator
 * Copyright (C) 2003-2016 Istvan Varga <istvanv@users.sourceforge.net>
 * https://github.com/istvan-v/ep128emu/
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.dave;

/**
 * The Enterprise 128's DAVE sound (port of ep128emu's dave.cpp as furnace carries it, sound only: no
 * memory paging, keyboard or interrupt lines).
 */
public class Dave {

    // the counter tables, one array at offsets as the C code lays them out
    private static final byte[] POLY = new byte[15 + 31 + 127 + 511 + 2047 + 32767 + 131071];
    private static final int P4 = 0, P5 = 15, P7 = P5 + 31, P9 = P7 + 127, P11 = P9 + 511, P15 = P11 + 2047, P17 = P15 + 32767;

    static {
        long[] params = {
            0x8, 0x4, 0x10, 0x4, 0x40, 0x20, 0x100, 0x10, 0x400, 0x100, 0x4000, 0x2000, 0x10000, 0x2000
        };
        int off = 0;
        for (int i = 0; i < 14; i += 2) {
            long m0 = params[i], m1 = params[i + 1];
            long sr = 0xffffffffL;
            int n = (int) (m0 << 1) - 1;
            while (--n >= 0) {
                int b0 = (sr & m0) != 0 ? 1 : 0;
                int b1 = (sr & m1) != 0 ? 1 : 0;
                POLY[off + n] = (byte) b0;
                sr = ((sr << 1) | (b0 ^ b1)) & 0xffffffffL;
            }
            off += (int) ((m0 << 1) - 1);
        }
    }

    // the values the C code points at, by index
    private static final int S_P4 = 0, S_P5 = 1, S_P7 = 2, S_PVL = 3, S_CLK62500 = 4, S_CH0 = 5, S_CH1 = 6, S_CH2 = 7,
            PH_CLK1000 = 8, PH_CLK50 = 9, PH_CH0 = 10, PH_CH1 = 11, NONE = -1;
    private final int[] v = new int[12];

    private int clockDiv = 2, clockCnt = 1;
    private int polycntVLTable = P17;
    private int polycnt4Phase, polycnt5Phase, polycnt7Phase, polycntVLPhase, polycntVLMaxphase;
    private static final int CLK_62500_FRQ = 3, CLK_1000_FRQ = 249, CLK_50_FRQ = 19, CLK_1_FRQ = 49;
    private int clk62500Phase, clk1Phase;

    private int chn0Prv, chn0State1, chn0Frqcode, chn0InputPolycnt = NONE, chn0Hp1, chn0Rm2, chn0Run = 1, chn0Left, chn0Right;
    private int chn1Prv, chn1State1, chn1Frqcode, chn1InputPolycnt = NONE, chn1Hp2, chn1Rm3, chn1Run = 1, chn1Left, chn1Right;
    private int chn2Prv, chn2State1, chn2Frqcode, chn2InputPolycnt = NONE, chn2Hp3, chn2Rm0, chn2Run = 1, chn2Left, chn2Right;
    private int chn3State, chn3Prv, chn3State1, chn3State2, chn3ClkSource = S_CLK62500, chn3ClkSourcePrv;
    private int noisePolycntIs7bit, chn3InputPolycnt, chn3Lp2, chn3Hp0, chn3Rm1, chn3Left, chn3Right;
    private int dacModeLeft, dacModeRight;
    private int intSndPhase = PH_CLK1000;
    private int intSndState, int1hzState;
    private int tapeFeedback, tapeInput;
    private int audioOutput;

    public Dave() {
        reset();
    }

    /** one cycle: left in the low 16 bits, right in the high */
    public int runOneCycle() {
        if (--clockCnt > 0) return audioOutput;
        clockCnt = clockDiv;
        return runOneCycle_();
    }

    private int runOneCycle_() {
        if (--polycnt4Phase < 0) polycnt4Phase = 14;
        v[S_P4] = POLY[P4 + polycnt4Phase];
        if (--polycnt5Phase < 0) polycnt5Phase = 30;
        v[S_P5] = POLY[P5 + polycnt5Phase];
        if (noisePolycntIs7bit == 0) {
            if (--polycnt7Phase < 0) polycnt7Phase = 126;
            v[S_P7] = POLY[P7 + polycnt7Phase];
            if (v[chn3ClkSource] < chn3ClkSourcePrv) {
                if (--polycntVLPhase < 0) polycntVLPhase = polycntVLMaxphase;
                v[S_PVL] = POLY[polycntVLTable + polycntVLPhase];
                chn3State1 = v[S_PVL];
                if (chn3Lp2 == 0) chn3State2 = v[S_PVL];
            }
            chn3ClkSourcePrv = v[chn3ClkSource];
        } else {
            if (v[chn3ClkSource] < chn3ClkSourcePrv) {
                if (--polycnt7Phase < 0) polycnt7Phase = 126;
                v[S_P7] = POLY[P7 + polycnt7Phase];
                chn3State1 = v[S_P7];
                if (chn3Lp2 == 0) chn3State2 = v[S_P7];
            }
            chn3ClkSourcePrv = v[chn3ClkSource];
            if (--polycntVLPhase < 0) polycntVLPhase = polycntVLMaxphase;
            v[S_PVL] = POLY[polycntVLTable + polycntVLPhase];
        }
        clk62500Phase--;
        v[PH_CLK1000]--;
        v[PH_CH0] -= chn0Run;
        v[PH_CH1] -= chn1Run;
        chn2Phase -= chn2Run;
        if (v[PH_CLK1000] < 0) {
            v[PH_CLK50]--;
            if (v[intSndPhase] < 0) intSndState = (intSndState & 1) ^ 1;
            v[PH_CLK1000] = CLK_1000_FRQ;
            if (v[PH_CLK50] < 0) {
                v[PH_CLK50] = CLK_50_FRQ;
                clk1Phase--;
                if (clk1Phase < 0) {
                    clk1Phase = CLK_1_FRQ;
                    int1hzState = (int1hzState & 1) ^ 1;
                }
            }
        } else if (v[intSndPhase] < 0) {
            intSndState = (intSndState & 1) ^ 1;
        }
        if (clk62500Phase < 0) {
            clk62500Phase = CLK_62500_FRQ;
            v[S_CLK62500] = (v[S_CLK62500] & 1) ^ 1;
        }
        chn3Prv = chn3State;
        if (chn3Lp2 != 0 && v[S_CH2] < chn2Prv) chn3State2 = chn3State1;
        if (chn3Hp0 != 0 && v[S_CH0] < chn0Prv) chn3State2 = 0;
        chn3State = chn3State2;
        if (chn3Rm1 != 0) chn3State ^= v[S_CH1] ^ 1;

        chn2Prv = v[S_CH2];
        if (chn2Phase < 0) {
            chn2Phase = chn2Frqcode;
            chn2State1 = chn2InputPolycnt == NONE ? (chn2State1 & 1) ^ 1 : v[chn2InputPolycnt];
        }
        if (chn2Hp3 != 0 && chn3State < chn3Prv) chn2State1 = 0;
        v[S_CH2] = chn2State1;
        if (chn2Rm0 != 0) v[S_CH2] ^= v[S_CH0] ^ 1;

        chn1Prv = v[S_CH1];
        if (v[PH_CH1] < 0) {
            v[PH_CH1] = chn1Frqcode;
            chn1State1 = chn1InputPolycnt == NONE ? (chn1State1 & 1) ^ 1 : v[chn1InputPolycnt];
        }
        if (chn1Hp2 != 0 && v[S_CH2] < chn2Prv) chn1State1 = 0;
        v[S_CH1] = chn1State1;
        if (chn1Rm3 != 0) v[S_CH1] ^= chn3State ^ 1;

        chn0Prv = v[S_CH0];
        if (v[PH_CH0] < 0) {
            v[PH_CH0] = chn0Frqcode;
            chn0State1 = chn0InputPolycnt == NONE ? (chn0State1 & 1) ^ 1 : v[chn0InputPolycnt];
        }
        if (chn0Hp1 != 0 && v[S_CH1] < chn1Prv) chn0State1 = 0;
        v[S_CH0] = chn0State1;
        if (chn0Rm2 != 0) v[S_CH0] ^= v[S_CH2] ^ 1;

        int c0 = v[S_CH0], c1 = v[S_CH1], c2 = v[S_CH2], c3 = chn3State;
        int lval = (tapeFeedback & tapeInput) == 0 ? 0 : 0x3f;
        int rval = lval;
        if (dacModeLeft != 0) {
            lval += chn0Left << 2;
            if (dacModeRight != 0) {
                rval += chn0Right << 2;
            } else {
                if (c0 != 0) rval += chn0Right;
                if (c1 != 0) rval += chn1Right;
                if (c2 != 0) rval += chn2Right;
                if (c3 != 0) rval += chn3Right;
            }
        } else if (dacModeRight != 0) {
            rval += chn0Right << 2;
            if (c0 != 0) lval += chn0Left;
            if (c1 != 0) lval += chn1Left;
            if (c2 != 0) lval += chn2Left;
            if (c3 != 0) lval += chn3Left;
        } else {
            if (c0 != 0) {
                lval += chn0Left;
                rval += chn0Right;
            }
            if (c1 != 0) {
                lval += chn1Left;
                rval += chn1Right;
            }
            if (c2 != 0) {
                lval += chn2Left;
                rval += chn2Right;
            }
            if (c3 != 0) {
                lval += chn3Left;
                rval += chn3Right;
            }
        }
        audioOutput = (lval + (rval << 16)) << 7;
        return audioOutput;
    }

    private int chn2Phase;

    private int findPolycntForToneChannel(int n) {
        return switch (n) {
            case 0x10 -> S_P4;
            case 0x20 -> S_P5;
            case 0x30 -> noisePolycntIs7bit == 0 ? S_P7 : S_PVL;
            default -> NONE;
        };
    }

    public void writePort(int addr, int value) {
        value &= 0xff;
        switch (addr & 0x1f) {
            case 0x00 -> chn0Frqcode = (chn0Frqcode & 0x0f00) | value;
            case 0x01 -> {
                chn0Frqcode = (chn0Frqcode & 0x00ff) | ((value & 0x0f) << 8);
                chn0InputPolycnt = findPolycntForToneChannel(value & 0x30);
                chn0Hp1 = (value & 0x40) != 0 ? 1 : 0;
                chn0Rm2 = (value & 0x80) != 0 ? 1 : 0;
            }
            case 0x02 -> chn1Frqcode = (chn1Frqcode & 0x0f00) | value;
            case 0x03 -> {
                chn1Frqcode = (chn1Frqcode & 0x00ff) | ((value & 0x0f) << 8);
                chn1InputPolycnt = findPolycntForToneChannel(value & 0x30);
                chn1Hp2 = (value & 0x40) != 0 ? 1 : 0;
                chn1Rm3 = (value & 0x80) != 0 ? 1 : 0;
            }
            case 0x04 -> chn2Frqcode = (chn2Frqcode & 0x0f00) | value;
            case 0x05 -> {
                chn2Frqcode = (chn2Frqcode & 0x00ff) | ((value & 0x0f) << 8);
                chn2InputPolycnt = findPolycntForToneChannel(value & 0x30);
                chn2Hp3 = (value & 0x40) != 0 ? 1 : 0;
                chn2Rm0 = (value & 0x80) != 0 ? 1 : 0;
            }
            case 0x06 -> {
                chn3ClkSource = switch (value & 3) {
                    case 0 -> S_CLK62500;
                    case 1 -> S_CH0;
                    case 2 -> S_CH1;
                    default -> S_CH2;
                };
                switch (value & 0x0c) {
                    case 0x00 -> {
                        polycntVLTable = P17;
                        polycntVLMaxphase = 131070;
                    }
                    case 0x04 -> {
                        polycntVLTable = P15;
                        polycntVLMaxphase = 32766;
                    }
                    case 0x08 -> {
                        polycntVLTable = P11;
                        polycntVLMaxphase = 2046;
                    }
                    default -> {
                        polycntVLTable = P9;
                        polycntVLMaxphase = 510;
                    }
                }
                polycntVLPhase = polycntVLPhase % (polycntVLMaxphase + 1);
                if ((value & 0x10) != 0) {
                    noisePolycntIs7bit = 1;
                    chn3InputPolycnt = S_P7;
                    if (chn0InputPolycnt == S_P7) chn0InputPolycnt = S_PVL;
                    if (chn1InputPolycnt == S_P7) chn1InputPolycnt = S_PVL;
                    if (chn2InputPolycnt == S_P7) chn2InputPolycnt = S_PVL;
                } else {
                    noisePolycntIs7bit = 0;
                    chn3InputPolycnt = S_PVL;
                    if (chn0InputPolycnt == S_PVL) chn0InputPolycnt = S_P7;
                    if (chn1InputPolycnt == S_PVL) chn1InputPolycnt = S_P7;
                    if (chn2InputPolycnt == S_PVL) chn2InputPolycnt = S_P7;
                }
                chn3Lp2 = (value & 0x20) != 0 ? 1 : 0;
                chn3Hp0 = (value & 0x40) != 0 ? 1 : 0;
                chn3Rm1 = (value & 0x80) != 0 ? 1 : 0;
            }
            case 0x07 -> {
                if ((value & 1) != 0) {
                    chn0Run = 0;
                    chn0State1 = 0;
                } else if (chn0Run == 0) {
                    v[PH_CH0] = chn0Frqcode;
                    chn0Run = 1;
                }
                if ((value & 2) != 0) {
                    chn1Run = 0;
                    chn1State1 = 0;
                } else if (chn1Run == 0) {
                    v[PH_CH1] = chn1Frqcode;
                    chn1Run = 1;
                }
                if ((value & 4) != 0) {
                    chn2Run = 0;
                    chn2State1 = 0;
                } else if (chn2Run == 0) {
                    chn2Phase = chn2Frqcode;
                    chn2Run = 1;
                }
                dacModeLeft = (value & 0x08) != 0 ? 1 : 0;
                dacModeRight = (value & 0x10) != 0 ? 1 : 0;
                intSndPhase = switch (value & 0x60) {
                    case 0x00 -> PH_CLK1000;
                    case 0x20 -> PH_CLK50;
                    case 0x40 -> PH_CH0;
                    default -> PH_CH1;
                };
            }
            case 0x08 -> chn0Left = value & 0x3f;
            case 0x09 -> chn1Left = value & 0x3f;
            case 0x0a -> chn2Left = value & 0x3f;
            case 0x0b -> chn3Left = value & 0x3f;
            case 0x0c -> chn0Right = value & 0x3f;
            case 0x0d -> chn1Right = value & 0x3f;
            case 0x0e -> chn2Right = value & 0x3f;
            case 0x0f -> chn3Right = value & 0x3f;
            case 0x15 -> tapeFeedback = (value & 0x20) == 0 ? 1 : 0;
            case 0x1f -> clockDiv = (value & 0x02) == 0 ? 2 : 3;
            default -> {}
        }
    }

    public void reset() {
        polycnt4Phase = polycnt5Phase = polycnt7Phase = polycntVLPhase = 0;
        v[PH_CH0] = v[PH_CH1] = 0;
        chn2Phase = 0;
        clk62500Phase = 0;
        v[PH_CLK1000] = v[PH_CLK50] = 0;
        clk1Phase = 0;
        for (int i = 0; i < 0x20; i++) writePort(i, 0);
        writePort(0x14, 0xaa);
    }
}
