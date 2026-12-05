/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.fur.platform;

import java.util.Arrays;

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.DivPitchTableManager;
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * YM3526 OPL, YM3812 OPL2, YMF262 OPL3, Y8950 and YMF278B OPL4 (port of platform/opl.cpp, register dump only).
 * <p>
 * one class as in furnace: {@link #setOPLType} picks the chip. YMU759 (type 759) is furnace's pretend MA-2: an
 * OPL3 at 48 kHz whose 17th channel drives the Y8950's ADPCM registers, which the OPL3 has not, so it is silent
 * in furnace too; it goes out as an OPL3.
 */
public class PlatformOPL extends DivDispatch {

    private static final int N = 255;
    private static final int PCM_FREQBASE = 402653184;
    private static final int OPLL_C_NUM = 686;

    // furnace declares these [4][20]: the entries past the initializers are 0, not N
    private static final int[][] SLOTS_OPL2 = pad(new int[][] {
            {0, 1, 2, 6, 7, 8, 12, 13, 14},
            {3, 4, 5, 9, 10, 11, 15, 16, 17},
            {N, N, N, N, N, N, N, N, N},
            {N, N, N, N, N, N, N, N, N}
    });
    private static final int[][] SLOTS_OPL2_DRUMS = pad(new int[][] {
            {0, 1, 2, 6, 7, 8, 12, 16, 14, 17, 13},
            {3, 4, 5, 9, 10, 11, 15, N, N, N, N},
            {N, N, N, N, N, N, N, N, N, N, N},
            {N, N, N, N, N, N, N, N, N, N, N}
    });
    private static final int[] CHAN_MAP_OPL2 = {0, 1, 2, 3, 4, 5, 6, 7, 8, N, N, N, N, N, N, N, N, N, N, N};
    private static final int[] CHAN_MAP_OPL2_DRUMS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 8, 7, N, N, N, N, N, N, N, N, N};
    private static final int[][] SLOTS_OPL3 = pad(new int[][] {
            {0, 6, 1, 7, 2, 8, 18, 24, 19, 25, 20, 26, 30, 31, 32, 12, 13, 14},
            {3, 9, 4, 10, 5, 11, 21, 27, 22, 28, 23, 29, 33, 34, 35, 15, 16, 17},
            {6, N, 7, N, 8, N, 24, N, 25, N, 26, N, N, N, N, N, N, N},
            {9, N, 10, N, 11, N, 27, N, 28, N, 29, N, N, N, N, N, N, N}
    });
    private static final int[][] SLOTS_OPL3_DRUMS = pad(new int[][] {
            {0, 6, 1, 7, 2, 8, 18, 24, 19, 25, 20, 26, 30, 31, 32, 12, 16, 14, 17, 13},
            {3, 9, 4, 10, 5, 11, 21, 27, 22, 28, 23, 29, 33, 34, 35, 15, N, N, N, N},
            {6, N, 7, N, 8, N, 24, N, 25, N, 26, N, N, N, N, N, N, N, N, N},
            {9, N, 10, N, 11, N, 27, N, 28, N, 29, N, N, N, N, N, N, N, N, N}
    });
    private static final int[] CHAN_MAP_OPL3 = {0, 3, 1, 4, 2, 5, 0x100, 0x103, 0x101, 0x104, 0x102, 0x105, 0x106, 0x107, 0x108, 6, 7, 8, N, N};
    private static final int[] CHAN_MAP_OPL3_DRUMS = {0, 3, 1, 4, 2, 5, 0x100, 0x103, 0x101, 0x104, 0x102, 0x105, 0x106, 0x107, 0x108, 6, 7, 8, 8, 7};
    private static final int[] SLOT_MAP = {
            0x00, 0x01, 0x02, 0x03, 0x04, 0x05,
            0x08, 0x09, 0x0a, 0x0b, 0x0c, 0x0d,
            0x10, 0x11, 0x12, 0x13, 0x14, 0x15,
            0x100, 0x101, 0x102, 0x103, 0x104, 0x105,
            0x108, 0x109, 0x10a, 0x10b, 0x10c, 0x10d,
            0x110, 0x111, 0x112, 0x113, 0x114, 0x115,
    };
    private static final boolean[][][] IS_OUTPUT_L = {
            { // 2-op
                    {false, true, false, false},
                    {true, true, false, false},
                    {false, true, false, false},
                    {true, true, false, false},
            },
            { // 4-op
                    {false, false, false, true},
                    {true, false, false, true},
                    {false, true, false, true},
                    {true, false, true, true}
            }
    };
    private static final int[][] ORDERED_OPS_L1 = {{0, 1, 0, 1}, {0, 2, 1, 3}};
    private static final int[] ORDERED_OPS_L = {0, 2, 1, 3};

    private static final int ADDR_AM_VIB_SUS_KSR_MULT = 0x20;
    private static final int ADDR_KSL_TL = 0x40;
    private static final int ADDR_AR_DR = 0x60;
    private static final int ADDR_SL_RR = 0x80;
    private static final int ADDR_WS = 0xe0;
    private static final int ADDR_FREQ = 0xa0;
    private static final int ADDR_FREQH = 0xb0;
    private static final int ADDR_LR_FB_ALG = 0xc0;

    private static final int PCM_ADDR_WAVE_L = 0x208;
    private static final int PCM_ADDR_WAVE_H_FN_L = 0x220;
    private static final int PCM_ADDR_FN_H_PR_OCT = 0x238;
    private static final int PCM_ADDR_TL = 0x250;
    private static final int PCM_ADDR_KEY_DAMP_LFORST_CH_PAN = 0x268;
    private static final int PCM_ADDR_LFO_VIB = 0x280;
    private static final int PCM_ADDR_AR_D1R = 0x298;
    private static final int PCM_ADDR_DL_D2R = 0x2b0;
    private static final int PCM_ADDR_RC_RR = 0x2c8;
    private static final int PCM_ADDR_AM = 0x2e0;
    private static final int PCM_ADDR_MIX_FM = 0x2f8;
    private static final int PCM_ADDR_MIX_PCM = 0x2f9;

    private static int[][] pad(int[][] a) {
        int[][] r = new int[4][20];
        for (int i = 0; i < 4; i++) System.arraycopy(a[i], 0, r[i], 0, a[i].length);
        return r;
    }

    static class Channel extends SharedChannel {
        final DivInstrument.FM state = new DivInstrument.FM();
        int freqH, freqL;
        int sample = -1, fixedFreq = -1;
        boolean fourOp, hardReset, writeCtrl;
        boolean levelDirect = true, damp, pseudoReverb, lfoReset, ch;
        int lfo, vib, am, ar = 15, d1r = 15, d2r, dl, rc = 15, rr = 15;
        int pan = 3;
        int macroVolMul = 64;

        Channel(boolean linear) {
            super(0, linear);
            state.ops = 2;
        }
    }

    private final Channel[] chan = new Channel[44];
    private final boolean[] isMuted = new boolean[44];

    private int oldOpMask;
    private byte[] adpcmBMem;
    private int adpcmBMemLen;
    private byte[] pcmMem;
    private int pcmMemLen;
    private final int[] sampleOffB = new int[32768];
    private final int[] sampleOffPCM = new int[32768];

    private int[][] slotsNonDrums, slotsDrums, slots;
    private int[] chanMap;
    private int chipFreqBase;
    private int chipType, oplType, melodicChans, totalChans, adpcmChan = -1, pcmChanOffs = -1, totalOutputs, ramSize;
    private int fmMixL, fmMixR, pcmMixL, pcmMixR;
    private int fmMixLDef, fmMixRDef, pcmMixLDef, pcmMixRDef;
    private int drumState;
    private boolean properDrums, properDrumsSys, dam, dvb;
    private boolean update4OpMask, pretendYMU, compatPan, compatYPitch;

    private final int[] oldWrites = new int[768];
    private final int[] pendingWrites = new int[768];

    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();

    private void rWriteP(int a, int v) {
        if (!skipRegisterWrites) pendingWrites[a] = v;
    }

    private void immWrite(int a, int v) {
        rWrite(a, v);
    }

    private boolean pcmCheck(int ch) {
        return chipType == 4 && ch >= pcmChanOffs;
    }

    private int pcmReg(int ch) {
        return ch - pcmChanOffs;
    }

    private boolean pcmInRam() {
        return ramSize <= 0x200000;
    }

    private static int bsr32(int v) {
        return v == 0 ? -1 : 32 - Integer.numberOfLeadingZeros(v);
    }

    private int opsOf(int i) {
        return (slots[3][i] != N && chan[i].state.ops == 4 && oplType == 3) ? 4 : 2;
    }

    private DivInstrument.FM.Operator opOf(int i, int ops, int j) {
        return chan[i].state.op[ops == 4 ? ORDERED_OPS_L[j] : j];
    }

    private boolean kvsl(int x, int ops, int y) {
        Channel c = chan[x];
        int kvs = c.state.op[ORDERED_OPS_L1[ops == 4 ? 1 : 0][y]].kvs;
        return (kvs == 2 && IS_OUTPUT_L[ops == 4 ? 1 : 0][c.state.alg & 3][y]) || kvs == 1;
    }

    /** the KSL/TL register of operator j of channel i, as everywhere in opl.cpp */
    private void writeTL(int i, int ops, int j, int baseAddr) {
        DivInstrument.FM.Operator op = opOf(i, ops, j);
        if (isMuted[i]) {
            rWriteP(baseAddr + ADDR_KSL_TL, 63 | (op.ksl << 6));
        } else {
            if (kvsl(i, ops, j) || i > melodicChans) {
                rWriteP(baseAddr + ADDR_KSL_TL, (63 - volScaleLogBroken(63 - op.tl, chan[i].outVol & 0x3f, 63)) | (op.ksl << 6));
            } else {
                rWriteP(baseAddr + ADDR_KSL_TL, op.tl | (op.ksl << 6));
            }
        }
    }

    private void writeAmVib(int baseAddr, DivInstrument.FM.Operator op) {
        rWriteP(baseAddr + ADDR_AM_VIB_SUS_KSR_MULT, (op.am << 7) | (op.vib << 6) | (op.sus << 5) | (op.ksr << 4) | op.mult);
    }

    private void writeFbAlg(int i, int ops) {
        Channel c = chan[i];
        if (isMuted[i] && i <= melodicChans) {
            rWriteP(chanMap[i] + ADDR_LR_FB_ALG, (c.state.alg & 1) | (c.state.fb << 1));
            if (ops == 4) {
                rWriteP(chanMap[i + 1] + ADDR_LR_FB_ALG, ((c.state.alg >> 1) & 1) | (c.state.fb << 1));
            }
        } else {
            rWriteP(chanMap[i] + ADDR_LR_FB_ALG, (c.state.alg & 1) | (c.state.fb << 1) | ((c.pan & 15) << 4));
            if (ops == 4) {
                rWriteP(chanMap[i + 1] + ADDR_LR_FB_ALG, ((c.state.alg >> 1) & 1) | (c.state.fb << 1) | ((c.pan & 15) << 4));
            }
        }
    }

    private void writeBD() {
        immWrite(0xbd, ((dam ? 1 : 0) << 7) | ((dvb ? 1 : 0) << 6) | ((properDrums ? 1 : 0) << 5) | drumState);
    }

    private void writePcmTL(int i) {
        immWrite(PCM_ADDR_TL + pcmReg(i), ((0x7f - chan[i].outVol) << 1) | (chan[i].levelDirect ? 1 : 0));
    }

    /** sets melodicChans/totalChans/chanMap for the drum mode */
    private void layout() {
        if (oplType == 3) {
            chanMap = properDrums ? CHAN_MAP_OPL3_DRUMS : CHAN_MAP_OPL3;
            melodicChans = properDrums ? 15 : 18;
            totalChans = properDrums ? 20 : 18;
            if (chipType == 4) {
                pcmChanOffs = totalChans;
                totalChans += 24;
            }
        } else {
            chanMap = properDrums ? CHAN_MAP_OPL2_DRUMS : CHAN_MAP_OPL2;
            melodicChans = properDrums ? 6 : 9;
            totalChans = properDrums ? 11 : 9;
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < totalChans; i++) {
            Channel c = chan[i];
            if (pcmCheck(i)) { // OPL4 PCM
                c.std.next();
                if (c.std.vol.had) {
                    c.outVol = volScaleLog(c.vol & 0x7f, (0x7f * c.std.vol.val) / c.macroVolMul, 0x7f);
                    writePcmTL(i);
                }
                if (newArpStrat()) {
                    c.handleArp();
                } else if (c.std.arp.had && !c.rawFreq) {
                    if (!c.inPorta) {
                        c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                    }
                    c.freqChanged = true;
                }
                if (c.std.pitch.had) {
                    if (c.std.pitch.mode != 0) {
                        c.pitch2 += c.std.pitch.val;
                        c.pitch2 = Math.clamp(c.pitch2, -131071, 131071);
                    } else {
                        c.pitch2 = c.std.pitch.val;
                    }
                    c.freqChanged = true;
                }
                if (c.std.phaseReset.had) {
                    if (c.std.phaseReset.val == 1 && c.active) {
                        c.keyOn = true;
                        c.writeCtrl = true;
                    }
                }
                if (c.std.panL.had) {
                    c.pan = c.std.panL.val & 0xf;
                    c.freqChanged = true;
                    c.writeCtrl = true;
                }
                if (c.std.ex1.had) {
                    c.lfo = c.std.ex1.val & 0x7;
                    rWriteP(PCM_ADDR_LFO_VIB + pcmReg(i), (c.lfo << 3) | c.vib);
                }
                if (c.std.fms.had) {
                    c.vib = c.std.fms.val & 0x7;
                    rWriteP(PCM_ADDR_LFO_VIB + pcmReg(i), (c.lfo << 3) | c.vib);
                }
                if (c.std.ams.had) {
                    c.am = c.std.ams.val & 0x7;
                    rWriteP(PCM_ADDR_AM + pcmReg(i), c.am);
                }
                if (c.std.ex2.had) {
                    c.ar = c.std.ex2.val & 0xf;
                    rWriteP(PCM_ADDR_AR_D1R + pcmReg(i), (c.ar << 4) | c.d1r);
                }
                if (c.std.ex3.had) {
                    c.d1r = c.std.ex3.val & 0xf;
                    rWriteP(PCM_ADDR_AR_D1R + pcmReg(i), (c.ar << 4) | c.d1r);
                }
                if (c.std.ex4.had) {
                    c.dl = c.std.ex4.val & 0xf;
                    rWriteP(PCM_ADDR_DL_D2R + pcmReg(i), (c.dl << 4) | c.d2r);
                }
                if (c.std.ex5.had) {
                    c.d2r = c.std.ex5.val & 0xf;
                    rWriteP(PCM_ADDR_DL_D2R + pcmReg(i), (c.dl << 4) | c.d2r);
                }
                if (c.std.ex6.had) {
                    c.rc = c.std.ex6.val & 0xf;
                    rWriteP(PCM_ADDR_RC_RR + pcmReg(i), (c.rc << 4) | c.rr);
                }
                if (c.std.ex7.had) {
                    c.rr = c.std.ex7.val & 0xf;
                    rWriteP(PCM_ADDR_RC_RR + pcmReg(i), (c.rc << 4) | c.rr);
                }
            } else {
                int ops = opsOf(i);
                c.std.next();

                if (c.std.vol.had) {
                    c.outVol = volScaleLogBroken(c.vol, Math.min(63, c.std.vol.val), 63);
                    for (int j = 0; j < ops; j++) {
                        int slot = slots[j][i];
                        if (slot == N) continue;
                        writeTL(i, ops, j, SLOT_MAP[slot]);
                    }
                }

                if (newArpStrat()) {
                    c.handleArp();
                } else if (c.std.arp.had && !c.rawFreq) {
                    if (!c.inPorta) {
                        c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                    }
                    c.freqChanged = true;
                }

                if (oplType == 3 && c.std.panL.had) {
                    int v = c.std.panL.val;
                    c.pan = ((v & 1) << 1) | ((v & 2) >> 1) | ((v & 4) << 1) | ((v & 8) >> 1);
                }

                if (c.std.pitch.had) {
                    if (c.std.pitch.mode != 0) {
                        c.pitch2 += c.std.pitch.val;
                        c.pitch2 = Math.clamp(c.pitch2, -131071, 131071);
                    } else {
                        c.pitch2 = c.std.pitch.val;
                    }
                    c.freqChanged = true;
                }

                if (c.std.phaseReset.had) {
                    if (c.std.phaseReset.val == 1 && c.active) {
                        c.keyOn = true;
                    }
                }

                if (c.std.alg.had) {
                    c.state.alg = c.std.alg.val & 0xff;
                }
                if (c.std.fb.had) {
                    c.state.fb = c.std.fb.val & 0xff;
                }

                if (c.std.alg.had || c.std.fb.had || (oplType == 3 && c.std.panL.had)) {
                    writeFbAlg(i, ops);
                }

                for (int j = 0; j < ops; j++) {
                    int slot = slots[j][i];
                    if (slot == N) continue;
                    int baseAddr = SLOT_MAP[slot];
                    DivInstrument.FM.Operator op = opOf(i, ops, j);
                    DivMacroInt.IntOp m = c.std.op[ops == 4 ? ORDERED_OPS_L[j] : j];
                    if (m.am.had) {
                        op.am = m.am.val & 0xff;
                        writeAmVib(baseAddr, op);
                    }
                    if (m.vib.had) {
                        op.vib = m.vib.val & 0xff;
                        writeAmVib(baseAddr, op);
                    }
                    if (m.sus.had) {
                        op.sus = m.sus.val & 0xff;
                        writeAmVib(baseAddr, op);
                    }
                    if (m.ksr.had) {
                        op.ksr = m.ksr.val & 0xff;
                        writeAmVib(baseAddr, op);
                    }
                    if (m.mult.had) {
                        op.mult = m.mult.val & 0xff;
                        writeAmVib(baseAddr, op);
                    }
                    if (m.ar.had) {
                        op.ar = m.ar.val & 0xff;
                        rWriteP(baseAddr + ADDR_AR_DR, (op.ar << 4) | op.dr);
                    }
                    if (m.dr.had) {
                        op.dr = m.dr.val & 0xff;
                        rWriteP(baseAddr + ADDR_AR_DR, (op.ar << 4) | op.dr);
                    }
                    if (m.sl.had) {
                        op.sl = m.sl.val & 0xff;
                        rWriteP(baseAddr + ADDR_SL_RR, (op.sl << 4) | op.rr);
                    }
                    if (m.rr.had) {
                        op.rr = m.rr.val & 0xff;
                        rWriteP(baseAddr + ADDR_SL_RR, (op.sl << 4) | op.rr);
                    }
                    if (oplType > 1) {
                        if (m.ws.had) {
                            op.ws = m.ws.val & 0xff;
                            rWriteP(baseAddr + ADDR_WS, op.ws & (oplType == 3 ? 7 : 3));
                        }
                    }
                    if (m.tl.had) {
                        op.tl = m.tl.val & 63;
                    }
                    if (m.ksl.had) {
                        op.ksl = m.ksl.val & 0xff;
                    }
                    if (m.tl.had || m.ksl.had) {
                        writeTL(i, ops, j, baseAddr);
                    }
                }
            }
        }

        int hardResetElapsed = 0;
        boolean mustHardReset = false;
        boolean[] weWillWriteRRLater = new boolean[64];

        int opMask = (chan[0].fourOp ? 1 : 0) | ((chan[2].fourOp ? 1 : 0) << 1) | ((chan[4].fourOp ? 1 : 0) << 2)
                | ((chan[6].fourOp ? 1 : 0) << 3) | ((chan[8].fourOp ? 1 : 0) << 4) | ((chan[10].fourOp ? 1 : 0) << 5);

        if (update4OpMask) {
            if (oplType == 3) {
                immWrite(0x104, opMask | oldOpMask);
            }
        }

        for (int i = 0; i < melodicChans; i++) {
            Channel c = chan[i];
            int ops = opsOf(i);
            if (c.keyOn || c.keyOff) {
                immWrite(chanMap[i] + ADDR_FREQH, c.freqH & 31);
                c.keyOff = false;
            }
            if (c.hardReset && c.keyOn) {
                mustHardReset = true;
                for (int j = 0; j < ops; j++) {
                    int slot = slots[j][i];
                    if (slot == N) continue;
                    int baseAddr = SLOT_MAP[slot];
                    if (baseAddr >= 0x100) {
                        weWillWriteRRLater[(baseAddr & 0xff) | 32] = true;
                    } else {
                        weWillWriteRRLater[baseAddr & 0xff] = true;
                    }
                    immWrite(baseAddr + ADDR_SL_RR, 0x0f);
                    hardResetElapsed++;
                }
            }
        }

        if (update4OpMask) {
            update4OpMask = false;
            if (oplType == 3) {
                immWrite(0x104, opMask);
            }
            oldOpMask = opMask;
        }

        if (properDrums) {
            boolean updateDrums = false;
            for (int i = melodicChans; i < melodicChans + 5; i++) {
                if (chan[i].keyOn || chan[i].keyOff) {
                    drumState &= ~(1 << (melodicChans + 4 - i));
                    updateDrums = true;
                    chan[i].keyOff = false;
                }
            }
            if (updateDrums) {
                writeBD();
            }
        }

        if (adpcmChan >= 0) {
            Channel a = chan[adpcmChan];
            a.std.next();
            if (a.std.vol.had) {
                a.outVol = (a.vol * Math.min(a.macroVolMul, a.std.vol.val)) / a.macroVolMul;
                immWrite(18, isMuted[adpcmChan] ? 0 : a.outVol);
            }
            if (newArpStrat()) {
                a.handleArp();
            } else if (a.std.arp.had && !a.rawFreq) {
                if (!a.inPorta) {
                    a.baseFreq = a.calcBaseFreq(parent.calcArp(a.note, a.std.arp.val));
                }
                a.freqChanged = true;
            }
            if (a.std.phaseReset.had) {
                if (a.std.phaseReset.val == 1 && a.active) {
                    a.keyOn = true;
                }
            }
            if (a.freqChanged || a.keyOn || a.keyOff) {
                if (a.sample >= 0 && a.sample < parent.song.sample.size()) {
                    a.freq = a.calcFreq();
                } else {
                    a.freq = 0;
                }
                if (a.fixedFreq >= 0) a.freq = a.fixedFreq;
                if (pretendYMU) { // YMU759 only does 4KHz or 8KHz
                    a.freq = a.freq > 7500 ? 10922 : 5461;
                }
                if (!a.rawFreq) {
                    a.freq = Math.clamp(a.freq, 0, 65535);
                }
                immWrite(16, a.freq & 0xff);
                immWrite(17, (a.freq >> 8) & 0xff);
                if (a.keyOn || a.keyOff) {
                    immWrite(7, 0x01); // reset
                    if (a.active && a.keyOn && !a.keyOff) {
                        if (a.sample >= 0 && a.sample < parent.song.sample.size()) {
                            DivSample s = parent.getSample(a.sample);
                            immWrite(7, s.isLoopable() ? 0xb0 : 0xa0); // start/repeat
                        }
                    }
                    a.keyOn = false;
                    a.keyOff = false;
                }
                a.freqChanged = false;
            }
        }

        for (int i = 0; i < 768; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                if (i >= 0x80 && i < 0xa0) {
                    if (weWillWriteRRLater[i - 0x80]) continue;
                } else if (i >= 0x180 && i < 0x1a0) {
                    if (weWillWriteRRLater[32 | (i - 0x180)]) continue;
                }
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }

        boolean updateDrums = false;
        for (int i = 0; i < totalChans; i++) {
            Channel c = chan[i];
            if (pcmCheck(i)) { // OPL4 PCM
                if (c.freqChanged || c.keyOn || c.keyOff) {
                    c.freq = c.calcFreq();
                    if (c.rawFreq) {
                        c.freqL = c.freq & 0xff;
                        c.freqH = (c.freq >> 8) & 0x3f;
                    } else {
                        if (c.freq < 0x400) c.freq = 0x400;
                        c.freqH = 0;
                        if (c.freq > 0x3ffffff) {
                            c.freq = 0x3ffffff;
                            c.freqH = 15;
                        } else if (c.freq >= 0x800) {
                            c.freqH = bsr32(c.freq) - 11;
                        }
                        c.freqL = (c.freq >> c.freqH) & 0x3ff;
                        c.freqH = 8 ^ c.freqH;
                    }
                    int ctrl = (c.active ? 0x80 : 0) | (c.damp ? 0x40 : 0) | (c.lfoReset ? 0x20 : 0) | (c.ch ? 0x10 : 0) | (isMuted[i] ? 8 : (c.pan & 0xf));
                    int waveNum = c.sample;
                    if (waveNum >= 0) {
                        if (pcmInRam()) {
                            waveNum = Math.clamp(waveNum, 0, 0x7f) | 0x180;
                        }
                        if (c.keyOn) {
                            immWrite(PCM_ADDR_KEY_DAMP_LFORST_CH_PAN + pcmReg(i), ctrl & ~0x80); // force keyoff first
                            immWrite(PCM_ADDR_WAVE_H_FN_L + pcmReg(i), ((c.freqL & 0x7f) << 1) | ((waveNum >> 8) & 1));
                            immWrite(PCM_ADDR_WAVE_L + pcmReg(i), waveNum & 0xff);
                            immWrite(PCM_ADDR_LFO_VIB + pcmReg(i), (c.lfo << 3) | c.vib);
                            immWrite(PCM_ADDR_AR_D1R + pcmReg(i), (c.ar << 4) | c.d1r);
                            immWrite(PCM_ADDR_DL_D2R + pcmReg(i), (c.dl << 4) | c.d2r);
                            immWrite(PCM_ADDR_RC_RR + pcmReg(i), (c.rc << 4) | c.rr);
                            immWrite(PCM_ADDR_AM + pcmReg(i), c.am);
                            if (!c.std.vol.had) {
                                c.outVol = c.vol;
                                writePcmTL(i);
                            }
                            c.writeCtrl = true;
                            c.keyOn = false;
                        }
                        if (c.keyOff) {
                            c.writeCtrl = true;
                            c.keyOff = false;
                        }
                        if (c.freqChanged) {
                            immWrite(PCM_ADDR_WAVE_H_FN_L + pcmReg(i), ((c.freqL & 0x7f) << 1) | ((waveNum >> 8) & 1));
                            immWrite(PCM_ADDR_FN_H_PR_OCT + pcmReg(i), ((c.freqH & 0xf) << 4) | (c.pseudoReverb ? 0x08 : 0x00) | ((c.freqL >> 7) & 0x7));
                            c.freqChanged = false;
                        }
                        if (c.writeCtrl) {
                            immWrite(PCM_ADDR_KEY_DAMP_LFORST_CH_PAN + pcmReg(i), ctrl);
                            c.writeCtrl = false;
                        }
                    } else {
                        immWrite(PCM_ADDR_KEY_DAMP_LFORST_CH_PAN + pcmReg(i), ctrl & ~0x80);
                    }
                }
            } else {
                if (c.freqChanged) {
                    int mul = 2;
                    int fixedBlock = c.state.block;
                    if (parent.song.compatFlags.linearPitch == 0) {
                        mul = octave(c.baseFreq, fixedBlock);
                    }
                    c.freq = c.calcFreq(mul);
                    if (c.rawFreq) {
                        c.freqH = (c.freq >> 8) & 0x1f;
                        c.freqL = c.freq & 0xff;
                    } else {
                        c.freq = Math.clamp(c.freq, 0, 131071);
                        if (c.fixedFreq >= 0) c.freq = c.fixedFreq;
                        int freqt = c.fixedFreq >= 0 ? c.fixedFreq : toFreq(c.freq, fixedBlock);
                        c.freqH = freqt >> 8;
                        c.freqL = freqt & 0xff;
                    }
                    immWrite(chanMap[i] + ADDR_FREQ, c.freqL);
                }
                if (i < melodicChans) {
                    if (c.keyOn && !c.hardReset) {
                        immWrite(chanMap[i] + ADDR_FREQH, c.freqH | 0x20);
                        c.keyOn = false;
                    } else if (c.freqChanged) {
                        if (c.keyOn && c.hardReset) {
                            immWrite(chanMap[i] + ADDR_FREQH, c.freqH);
                        } else {
                            immWrite(chanMap[i] + ADDR_FREQH, c.freqH | ((c.active ? 1 : 0) << 5));
                        }
                    }
                } else {
                    if (c.keyOn) {
                        immWrite(chanMap[i] + ADDR_FREQH, c.freqH);
                        if (!isMuted[i]) drumState |= 1 << (melodicChans + 4 - i);
                        updateDrums = true;
                        c.keyOn = false;
                    } else if (c.freqChanged) {
                        immWrite(chanMap[i] + ADDR_FREQH, c.freqH);
                    }
                }
                c.freqChanged = false;
            }
        }

        if (updateDrums) {
            writeBD();
        }

        if (mustHardReset) {
            immWrite(0xfffffffe, 128 - hardResetElapsed);
            for (int i = 0x80; i < 0xa0; i++) {
                if (weWillWriteRRLater[i - 0x80]) {
                    immWrite(i, pendingWrites[i] & 0xff);
                    oldWrites[i] = pendingWrites[i];
                }
            }
            for (int i = 0x180; i < 0x1a0; i++) {
                if (weWillWriteRRLater[32 | (i - 0x180)]) {
                    immWrite(i, pendingWrites[i] & 0xff);
                    oldWrites[i] = pendingWrites[i];
                }
            }
            for (int i = 0; i < melodicChans; i++) {
                Channel c = chan[i];
                if (c.hardReset) {
                    if (c.keyOn) {
                        immWrite(chanMap[i] + ADDR_FREQH, c.freqH | 0x20);
                        c.keyOn = false;
                    } else if (c.freqChanged) {
                        immWrite(chanMap[i] + ADDR_FREQH, c.freqH | ((c.active ? 1 : 0) << 5));
                    }
                }
            }
        }
    }

    private int octave(int freq, int fixedBlock) {
        if (fixedBlock > 0) {
            return 1 << (fixedBlock - 1);
        }
        freq /= OPLL_C_NUM;
        if (freq == 0) return 1;
        return 1 << PlatformOPLL.bsr(freq);
    }

    private int toFreq(int freq, int fixedBlock) {
        int block;
        if (fixedBlock > 0) {
            block = fixedBlock - 1;
        } else {
            block = freq / OPLL_C_NUM;
            if (block > 0) block = PlatformOPLL.bsr(block);
        }
        if (block > 7) block = 7;
        freq >>= block;
        if (freq > 0x3ff) freq = 0x3ff;
        return (block << 10) | freq;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        if (pcmCheck(ch)) {
            chan[ch].freqChanged = true;
            chan[ch].writeCtrl = true;
            return;
        }
        if (ch == adpcmChan) {
            immWrite(18, isMuted[adpcmChan] ? 0 : chan[adpcmChan].outVol);
            return;
        }
        int ops = opsOf(ch);
        if ((ch & 1) != 0 && ch < 12) {
            if (chan[ch - 1].fourOp) return;
        }
        chan[ch].fourOp = ops == 4;
        update4OpMask = true;
        for (int i = 0; i < ops; i++) {
            int slot = slots[i][ch];
            if (slot == N) continue;
            writeTL(ch, ops, i, SLOT_MAP[slot]);
        }
        if (properDrums && ch > melodicChans) {
            return;
        }
        writeFbAlg(ch, ops);
    }

    private void writeOpRegs(int baseAddr, DivInstrument.FM.Operator op) {
        writeAmVib(baseAddr, op);
        rWriteP(baseAddr + ADDR_AR_DR, (op.ar << 4) | op.dr);
        rWriteP(baseAddr + ADDR_SL_RR, (op.sl << 4) | op.rr);
        if (oplType > 1) {
            rWriteP(baseAddr + ADDR_WS, op.ws & (oplType == 3 ? 7 : 3));
        }
    }

    private void commitState(int ch, DivInstrument ins) {
        if (pcmCheck(ch)) {
            return;
        }
        Channel c = chan[ch];
        boolean drumIns = ch > melodicChans && ins.type == DivInstrument.INS_OPL_DRUMS;
        if (c.insChanged) {
            if (drumIns) {
                for (int i = 0; i < 4; i++) {
                    DivInstrument.FM s = chan[melodicChans + i + 1].state;
                    s.alg = ins.fm.alg;
                    s.fb = ins.fm.fb;
                    s.opllPreset = ins.fm.opllPreset;
                    s.fixedDrums = ins.fm.fixedDrums;
                    s.kickFreq = ins.fm.kickFreq;
                    s.snareHatFreq = ins.fm.snareHatFreq;
                    s.tomTopFreq = ins.fm.tomTopFreq;
                    s.op[0].copyFrom(ins.fm.op[i]);
                }
            } else {
                c.state.copyFrom(ins.fm);
            }
        }

        if (c.insChanged) {
            if (drumIns) {
                for (int i = 0; i < 4; i++) {
                    int dch = melodicChans + 1 + i;
                    int slot = slots[0][dch];
                    if (slot == N) continue;
                    int baseAddr = SLOT_MAP[slot];
                    Channel d = chan[dch];
                    DivInstrument.FM.Operator op = d.state.op[0];
                    d.fourOp = false;
                    if (isMuted[dch]) {
                        rWriteP(baseAddr + ADDR_KSL_TL, 63 | (op.ksl << 6));
                    } else {
                        rWriteP(baseAddr + ADDR_KSL_TL, (63 - volScaleLogBroken(63 - op.tl, d.outVol & 0x3f, 63)) | (op.ksl << 6));
                    }
                    writeOpRegs(baseAddr, op);
                    oldWrites[chanMap[dch] + ADDR_LR_FB_ALG] = -1;
                    rWriteP(chanMap[dch] + ADDR_LR_FB_ALG, (d.state.alg & 1) | (d.state.fb << 1) | ((d.pan & 15) << 4));
                }
            } else {
                int ops = opsOf(ch);
                c.fourOp = ops == 4;
                if (c.fourOp) {
                    chan[ch + 1].insChanged = true;
                    chan[ch + 1].macroInit(null);
                }
                update4OpMask = true;
                for (int i = 0; i < ops; i++) {
                    int slot = slots[i][ch];
                    if (slot == N) continue;
                    int baseAddr = SLOT_MAP[slot];
                    writeTL(ch, ops, i, baseAddr);
                    writeOpRegs(baseAddr, opOf(ch, ops, i));
                }
                oldWrites[chanMap[ch] + ADDR_LR_FB_ALG] = -1;
                if (ops == 4) oldWrites[chanMap[ch + 1] + ADDR_LR_FB_ALG] = -1;
                writeFbAlg(ch, ops);
            }
        }
    }

    private interface OpSet {
        void set(DivInstrument.FM.Operator op, int baseAddr, int index, int ops);
    }

    /** the shape of the DIV_CMD_FM_* operator commands: c.value < 0 for all operators */
    private void forOps(DivCommand c, OpSet s) {
        int ops = opsOf(c.chan);
        if (c.value < 0) {
            for (int i = 0; i < ops; i++) {
                int slot = slots[i][c.chan];
                if (slot == N) continue;
                s.set(opOf(c.chan, ops, i), SLOT_MAP[slot], i, ops);
            }
        } else {
            if (c.value >= ops) return;
            DivInstrument.FM.Operator op = opOf(c.chan, ops, c.value);
            int slot = slots[c.value][c.chan];
            if (slot == N) {
                // furnace sets the value before it checks the slot
                s.set(op, -1, c.value, ops);
                return;
            }
            s.set(op, SLOT_MAP[slot], c.value, ops);
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        if (c.chan >= totalChans && c.chan != adpcmChan) return 0;
        if (oplType == 3 && c.chan != adpcmChan && c.chan < 14 && (c.chan & 1) != 0
                && c.cmd != mdplayer.lib.fur.DivCmd.GET_VOLMAX && c.cmd != mdplayer.lib.fur.DivCmd.INSTRUMENT) {
            if (chan[c.chan - 1].fourOp) return 0;
        }
        Channel ch = chan[c.chan];
        boolean fmOnly = !pcmCheck(c.chan) && c.chan != adpcmChan;
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                if (pcmCheck(c.chan)) { // OPL4 PCM
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_MULTIPCM);
                    ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 127;
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    }
                    if (value != NOTE_NULL) {
                        ch.baseFreq = ch.calcBaseFreq(value);
                    }
                    if (ch.sample < 0 || ch.sample >= parent.song.sample.size()) {
                        ch.sample = -1;
                    }
                    if (value != NOTE_NULL) {
                        ch.freqChanged = true;
                        ch.note = value;
                    }
                    if (ch.insChanged) {
                        if (ins.type == DivInstrument.INS_MULTIPCM) {
                            DivInstrument.MultiPCM m = ins.multipcm;
                            ch.lfo = m.lfo;
                            ch.vib = m.vib;
                            ch.am = m.am;
                            ch.ar = m.ar;
                            ch.d1r = m.d1r;
                            ch.dl = m.dl;
                            ch.d2r = m.d2r;
                            ch.rc = m.rc;
                            ch.rr = m.rr;
                            ch.damp = m.damp;
                            ch.pseudoReverb = m.pseudoReverb;
                            ch.levelDirect = m.levelDirect;
                            ch.lfoReset = m.lfoReset;
                        } else {
                            ch.lfo = 0;
                            ch.vib = 0;
                            ch.am = 0;
                            ch.ar = 15;
                            ch.d1r = 15;
                            ch.dl = 0;
                            ch.d2r = 0;
                            ch.rc = 15;
                            ch.rr = 15;
                            ch.damp = false;
                            ch.pseudoReverb = false;
                            ch.levelDirect = true;
                            ch.lfoReset = false;
                        }
                        ch.insChanged = false;
                    }
                    ch.active = true;
                    ch.keyOn = true;
                    ch.macroInit(ins);
                    if (!ch.std.vol.will) {
                        ch.outVol = ch.vol;
                    }
                    break;
                } else if (c.chan == adpcmChan) { // ADPCM
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_FM);
                    ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 255;
                    if (skipRegisterWrites) break;
                    ch.macroInit(ins);
                    ch.fixedFreq = -1;
                    if (!ch.std.vol.will) {
                        ch.outVol = ch.vol;
                        immWrite(18, isMuted[adpcmChan] ? 0 : ch.outVol);
                    }
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        value = ins.amiga.getFreq(value);
                    }
                    if (ch.sample >= 0 && ch.sample < parent.song.sample.size()) {
                        DivSample s = parent.getSample(ch.sample);
                        int off = sampleOffB[ch.sample];
                        immWrite(8, 0);
                        immWrite(9, (off >> 2) & 0xff);
                        immWrite(10, (off >> 10) & 0xff);
                        int end = off + s.length[DivSample.DEPTH_ADPCM_B] - 1;
                        immWrite(11, (end >> 2) & 0xff);
                        immWrite(12, (end >> 10) & 0xff);
                        if (value != NOTE_NULL) {
                            ch.note = value;
                            ch.baseFreq = ch.calcBaseFreq(ch.note);
                            ch.freqChanged = true;
                        }
                        ch.active = true;
                        ch.keyOn = true;
                    } else {
                        immWrite(7, 0x01); // reset
                        immWrite(9, 0);
                        immWrite(10, 0);
                        immWrite(11, 0);
                        immWrite(12, 0);
                    }
                    break;
                }
                DivInstrument ins = parent.getIns(ch.ins, c.chan > melodicChans ? DivInstrument.INS_OPL_DRUMS : DivInstrument.INS_OPL);

                ch.macroInit(ins);
                if (!ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }

                commitState(c.chan, ins);
                ch.insChanged = false;

                if (value != NOTE_NULL) {
                    if (c.chan > melodicChans && ins.type == DivInstrument.INS_OPL_DRUMS && ch.state.fixedDrums) {
                        chan[melodicChans + 1].fixedFreq = chan[melodicChans + 1].state.snareHatFreq;
                        chan[melodicChans + 2].fixedFreq = chan[melodicChans + 2].state.tomTopFreq;
                        chan[melodicChans + 3].fixedFreq = chan[melodicChans + 2].fixedFreq;
                        chan[melodicChans + 4].fixedFreq = chan[melodicChans + 1].fixedFreq;
                        for (int i = 1; i <= 4; i++) chan[melodicChans + i].freqChanged = true;
                    } else {
                        if (c.chan >= melodicChans && (ch.state.opllPreset == 16 || ins.type == DivInstrument.INS_OPL_DRUMS) && ch.state.fixedDrums) { // drums
                            if (c.chan == melodicChans) {
                                ch.fixedFreq = ch.state.kickFreq;
                            } else if (c.chan == melodicChans + 1 || c.chan == melodicChans + 4) {
                                ch.fixedFreq = ch.state.snareHatFreq;
                            } else if (c.chan == melodicChans + 2 || c.chan == melodicChans + 3) {
                                ch.fixedFreq = ch.state.tomTopFreq;
                            } else {
                                ch.baseFreq = ch.calcBaseFreq(value);
                                ch.fixedFreq = -1;
                            }
                        } else {
                            ch.baseFreq = ch.calcBaseFreq(value);
                            ch.fixedFreq = -1;
                        }
                    }
                    ch.note = value;
                    ch.freqChanged = true;
                }
                ch.keyOn = true;
                ch.active = true;
                break;
            }
            case NOTE_OFF:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                if (pcmCheck(c.chan)) {
                    ch.sample = -1;
                    ch.macroInit(null);
                }
                break;
            case NOTE_OFF_ENV:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                ch.std.release();
                break;
            case ENV_RELEASE:
                ch.std.release();
                break;
            case VOLUME: {
                int value = c.value;
                if (pretendYMU && c.chan != adpcmChan) {
                    value = Math.clamp((int) (Math.pow(value / 127.0, 0.5) * 63.0), 0, 63);
                }
                ch.vol = value;
                if (!ch.std.vol.has) {
                    ch.outVol = value;
                }
                if (pcmCheck(c.chan)) {
                    writePcmTL(c.chan);
                    break;
                }
                if (c.chan == adpcmChan) {
                    immWrite(18, isMuted[adpcmChan] ? 0 : ch.outVol);
                    break;
                }
                int ops = opsOf(c.chan);
                for (int i = 0; i < ops; i++) {
                    int slot = slots[i][c.chan];
                    if (slot == N) continue;
                    writeTL(c.chan, ops, i, SLOT_MAP[slot]);
                }
                break;
            }
            case GET_VOLUME:
                if (pretendYMU && c.chan != adpcmChan) {
                    return (int) (Math.pow(ch.vol / 63.0, 2.0) * 127.0);
                }
                return ch.vol;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                }
                ch.ins = c.value;
                break;
            case PANNING: {
                if (pcmCheck(c.chan)) {
                    ch.ch = false;
                    ch.pan = 8 ^ Math.min(DivEngine.convertPanSplitToLinearLR(c.value, c.value2, 15) + 1, 15);
                    ch.freqChanged = true;
                    ch.writeCtrl = true;
                    break;
                }
                if (oplType != 3) break;
                if (c.chan == adpcmChan) break;
                ch.pan &= ~3;
                if (c.value == 0 && c.value2 == 0 && (chipType != 4 && compatPan)) {
                    ch.pan |= 3;
                } else {
                    ch.pan |= (c.value > 0 ? 1 : 0) | ((c.value2 > 0 ? 1 : 0) << 1);
                }
                writeFbAlg(c.chan, opsOf(c.chan));
                break;
            }
            case SURROUND_PANNING: {
                if (pcmCheck(c.chan)) {
                    ch.ch = true;
                    ch.freqChanged = true;
                    ch.writeCtrl = true;
                    break;
                }
                if (oplType != 3) break;
                if (c.chan == adpcmChan) break;
                if (c.value == 2) {
                    ch.pan &= 3;
                    if (c.value2 > 0) ch.pan |= 4;
                } else if (c.value == 3) {
                    if (c.value2 > 0) ch.pan |= 8;
                } else {
                    break;
                }
                writeFbAlg(c.chan, opsOf(c.chan));
                break;
            }
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                if (pcmCheck(c.chan)) {
                    int destFreq = ch.calcBaseFreq(c.value2 + ch.sampleNoteDelta);
                    boolean return2 = false;
                    if (destFreq > ch.baseFreq) {
                        ch.baseFreq += c.value;
                        if (ch.baseFreq >= destFreq) {
                            ch.baseFreq = destFreq;
                            return2 = true;
                        }
                    } else {
                        ch.baseFreq -= c.value;
                        if (ch.baseFreq <= destFreq) {
                            ch.baseFreq = destFreq;
                            return2 = true;
                        }
                    }
                    ch.freqChanged = true;
                    if (return2) {
                        ch.inPorta = false;
                        return 2;
                    }
                    break;
                }
                int destFreq = ch.calcBaseFreq(c.value2);
                int newFreq;
                boolean return2 = false;
                int mul = 1;
                int fixedBlock = 0;
                if (parent.song.compatFlags.linearPitch == 0) {
                    fixedBlock = ch.state.block;
                    mul = octave(ch.baseFreq, fixedBlock);
                }
                if (destFreq > ch.baseFreq) {
                    newFreq = ch.baseFreq + c.value * mul;
                    if (newFreq >= destFreq) {
                        newFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    newFreq = ch.baseFreq - c.value * mul;
                    if (newFreq <= destFreq) {
                        newFreq = destFreq;
                        return2 = true;
                    }
                }
                if (!ch.portaPause && parent.song.compatFlags.linearPitch == 0) {
                    if (mul != octave(newFreq, fixedBlock)) {
                        ch.portaPause = true;
                        break;
                    }
                }
                ch.baseFreq = newFreq;
                ch.portaPause = false;
                ch.freqChanged = true;
                if (return2) {
                    ch.inPorta = false;
                    return 2;
                }
                break;
            }
            case LEGATO:
                if (ch.insChanged) {
                    commitState(c.chan, parent.getIns(ch.ins, DivInstrument.INS_FM));
                    ch.insChanged = false;
                }
                if (pcmCheck(c.chan)) {
                    ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val - 12 : 0));
                } else {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                }
                ch.note = c.value;
                ch.freqChanged = true;
                break;
            case FM_LFO:
                if (!fmOnly) break;
                if ((c.value & 2) != 0) {
                    dvb = (c.value & 1) != 0;
                } else {
                    dam = (c.value & 1) != 0;
                }
                writeBD();
                break;
            case FM_FB:
                if (!fmOnly) break;
                ch.state.fb = c.value & 7;
                writeFbAlg(c.chan, opsOf(c.chan));
                break;
            case FM_MULT: {
                if (!fmOnly) break;
                int ops = opsOf(c.chan);
                if (c.value >= ops) break;
                DivInstrument.FM.Operator op = opOf(c.chan, ops, c.value);
                op.mult = c.value2 & 15;
                int slot = slots[c.value][c.chan];
                if (slot == N) break;
                writeAmVib(SLOT_MAP[slot], op);
                break;
            }
            case FM_TL: {
                if (!fmOnly) break;
                int ops = opsOf(c.chan);
                if (c.value >= ops) break;
                DivInstrument.FM.Operator op = opOf(c.chan, ops, c.value);
                op.tl = c.value2 & 63;
                int slot = slots[c.value][c.chan];
                if (slot == N) break;
                writeTL(c.chan, ops, c.value, SLOT_MAP[slot]);
                break;
            }
            case FM_AR:
                if (!fmOnly) break;
                forOps(c, (op, a, i, ops) -> {
                    op.ar = c.value2 & 15;
                    if (a >= 0) rWriteP(a + ADDR_AR_DR, (op.ar << 4) | op.dr);
                });
                break;
            case FM_DR:
                if (!fmOnly) break;
                forOps(c, (op, a, i, ops) -> {
                    op.dr = c.value2 & 15;
                    if (a >= 0) rWriteP(a + ADDR_AR_DR, (op.ar << 4) | op.dr);
                });
                break;
            case FM_SL:
                if (!fmOnly) break;
                forOps(c, (op, a, i, ops) -> {
                    op.sl = c.value2 & 15;
                    if (a >= 0) rWriteP(a + ADDR_SL_RR, (op.sl << 4) | op.rr);
                });
                break;
            case FM_RR:
                if (!fmOnly) break;
                forOps(c, (op, a, i, ops) -> {
                    op.rr = c.value2 & 15;
                    if (a >= 0) rWriteP(a + ADDR_SL_RR, (op.sl << 4) | op.rr);
                });
                break;
            case FM_AM:
                if (!fmOnly) break;
                forOps(c, (op, a, i, ops) -> {
                    op.am = c.value2 & 1;
                    if (a >= 0) writeAmVib(a, op);
                });
                break;
            case FM_VIB:
                if (!fmOnly) break;
                forOps(c, (op, a, i, ops) -> {
                    op.vib = c.value2 & 1;
                    if (a >= 0) writeAmVib(a, op);
                });
                break;
            case FM_SUS:
                if (!fmOnly) break;
                forOps(c, (op, a, i, ops) -> {
                    op.sus = c.value2 & 1;
                    if (a >= 0) writeAmVib(a, op);
                });
                break;
            case FM_KSR:
                if (!fmOnly) break;
                forOps(c, (op, a, i, ops) -> {
                    op.ksr = c.value2 & 1;
                    if (a >= 0) writeAmVib(a, op);
                });
                break;
            case FM_WS:
                if (!fmOnly) break;
                if (oplType < 2) break;
                forOps(c, (op, a, i, ops) -> {
                    op.ws = c.value2 & 7;
                    if (a >= 0) rWriteP(a + ADDR_WS, op.ws & (oplType == 3 ? 7 : 3));
                });
                break;
            case FM_RS: // furnace sets the KSL with this one
                if (!fmOnly) break;
                if (oplType < 2) break;
                forOps(c, (op, a, i, ops) -> {
                    op.ksl = c.value2 & 3;
                    if (a >= 0) writeTL(c.chan, ops, i, a);
                });
                break;
            case FM_EXTCH:
                if (!properDrumsSys) break;
                properDrums = c.value != 0;
                writeBD();
                slots = properDrums ? slotsDrums : slotsNonDrums;
                layout();
                break;
            case FM_HARD_RESET:
                if (!fmOnly) break;
                ch.hardReset = c.value != 0;
                break;
            case MULTIPCM_MIX_FM:
                if (chipType == 4) {
                    fmMixL = Math.clamp((c.value & 0x70) >> 4, 0, 7);
                    fmMixR = Math.clamp(c.value & 0x7, 0, 7);
                    immWrite(PCM_ADDR_MIX_FM, ((7 - fmMixR) << 3) | (7 - fmMixL));
                }
                break;
            case MULTIPCM_MIX_PCM:
                if (chipType == 4) {
                    pcmMixL = Math.clamp((c.value & 0x70) >> 4, 0, 7);
                    pcmMixR = Math.clamp(c.value & 0x7, 0, 7);
                    immWrite(PCM_ADDR_MIX_PCM, ((7 - pcmMixR) << 3) | (7 - pcmMixL));
                }
                break;
            case MULTIPCM_LFO:
                if (pcmCheck(c.chan)) {
                    ch.lfo = c.value & 7;
                    rWriteP(PCM_ADDR_LFO_VIB + pcmReg(c.chan), (ch.lfo << 3) | ch.vib);
                }
                break;
            case MULTIPCM_VIB:
                if (pcmCheck(c.chan)) {
                    ch.vib = c.value & 7;
                    rWriteP(PCM_ADDR_LFO_VIB + pcmReg(c.chan), (ch.lfo << 3) | ch.vib);
                }
                break;
            case MULTIPCM_AM:
                if (pcmCheck(c.chan)) {
                    ch.am = c.value & 7;
                    rWriteP(PCM_ADDR_AM + pcmReg(c.chan), ch.am);
                }
                break;
            case MULTIPCM_AR:
                if (pcmCheck(c.chan)) {
                    ch.ar = c.value & 0xf;
                    rWriteP(PCM_ADDR_AR_D1R + pcmReg(c.chan), (ch.ar << 4) | ch.d1r);
                }
                break;
            case MULTIPCM_D1R:
                if (pcmCheck(c.chan)) {
                    ch.d1r = c.value & 0xf;
                    rWriteP(PCM_ADDR_AR_D1R + pcmReg(c.chan), (ch.ar << 4) | ch.d1r);
                }
                break;
            case MULTIPCM_DL:
                if (pcmCheck(c.chan)) {
                    ch.dl = c.value & 0xf;
                    rWriteP(PCM_ADDR_DL_D2R + pcmReg(c.chan), (ch.dl << 4) | ch.d2r);
                }
                break;
            case MULTIPCM_D2R:
                if (pcmCheck(c.chan)) {
                    ch.d2r = c.value & 0xf;
                    rWriteP(PCM_ADDR_DL_D2R + pcmReg(c.chan), (ch.dl << 4) | ch.d2r);
                }
                break;
            case MULTIPCM_RC:
                if (pcmCheck(c.chan)) {
                    ch.rc = c.value & 0xf;
                    rWriteP(PCM_ADDR_RC_RR + pcmReg(c.chan), (ch.rc << 4) | ch.rr);
                }
                break;
            case MULTIPCM_RR:
                if (pcmCheck(c.chan)) {
                    ch.rr = c.value & 0xf;
                    rWriteP(PCM_ADDR_RC_RR + pcmReg(c.chan), (ch.rc << 4) | ch.rr);
                }
                break;
            case MULTIPCM_DAMP:
                if (pcmCheck(c.chan)) {
                    ch.damp = (c.value & 1) != 0;
                    ch.freqChanged = true;
                    ch.writeCtrl = true;
                }
                break;
            case MULTIPCM_PSEUDO_REVERB:
                if (pcmCheck(c.chan)) {
                    ch.pseudoReverb = (c.value & 1) != 0;
                    ch.freqChanged = true;
                }
                break;
            case MULTIPCM_LFO_RESET:
                if (pcmCheck(c.chan)) {
                    ch.lfoReset = (c.value & 1) != 0;
                    ch.freqChanged = true;
                    ch.writeCtrl = true;
                }
                break;
            case MULTIPCM_LEVEL_DIRECT:
                if (pcmCheck(c.chan)) {
                    writePcmTL(c.chan);
                }
                break;
            case TEST_REG:
                immWrite(c.value, c.value2);
                break;
            case MACRO_OFF:
                ch.std.mask(c.value, true);
                break;
            case MACRO_ON:
                ch.std.mask(c.value, false);
                break;
            case MACRO_RESTART:
                ch.std.restart(c.value);
                break;
            case GET_VOLMAX:
                if (pcmCheck(c.chan)) return 127;
                if (c.chan == adpcmChan) return 255;
                if (pretendYMU) return 127;
                return 63;
            case PRE_PORTA:
                if (pcmCheck(c.chan) && ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_MULTIPCM));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat()) {
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                }
                ch.inPorta = c.value != 0;
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void forceIns() {
        layout();
        int oplChans = chipType == 4 ? pcmChanOffs : totalChans;
        for (int i = 0; i < oplChans; i++) {
            int ops = opsOf(i);
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].fourOp = ops == 4;
            writeFbAlg(i, ops);
        }
        Arrays.fill(oldWrites, -1);
        writeBD();
        update4OpMask = true;
    }

    @Override
    public SharedChannel getChanState(int ch) {
        return chan[ch];
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        return chan[ch].std;
    }

    private void softReset() {
        if (oplType < 3) {
            for (int i = 0; i < 6; i++) {
                immWrite(0x80 + i, 0x0f);
                immWrite(0x88 + i, 0x0f);
                immWrite(0x90 + i, 0x0f);
            }
            for (int i = 0; i < 9; i++) {
                immWrite(0xa0 + i, 0);
                immWrite(0xb0 + i, 0);
            }
        } else {
            for (int i = 0; i < 6; i++) {
                immWrite(0x80 + i, 0x0f);
                immWrite(0x88 + i, 0x0f);
                immWrite(0x90 + i, 0x0f);
                immWrite(0x180 + i, 0x0f);
                immWrite(0x188 + i, 0x0f);
                immWrite(0x190 + i, 0x0f);
            }
            for (int i = 0; i < 9; i++) {
                immWrite(0xa0 + i, 0);
                immWrite(0xb0 + i, 0);
                immWrite(0x1a0 + i, 0);
                immWrite(0x1b0 + i, 0);
            }
            immWrite(0x104, 0x00);
        }
        if (chipType == 4) {
            for (int i = 0; i < 24; i++) {
                immWrite(0x280 + i, 0x00);
                immWrite(0x298 + i, 0x00);
                immWrite(0x2b0 + i, 0x00);
                immWrite(0x2c8 + i, 0x00);
                immWrite(0x2e0 + i, 0x00);
                immWrite(0x220 + i, 0);
                immWrite(0x238 + i, 0);
                immWrite(0x268 + i, 8);
            }
        }
    }

    @Override
    public void reset() {
        oldOpMask = 0;
        properDrums = properDrumsSys;
        slots = properDrums ? slotsDrums : slotsNonDrums;
        layout();

        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < totalChans; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = pcmCheck(i) ? samplePitchTable.get(-1) : pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].vol = pcmCheck(i) ? 0x7f : 0x3f;
            chan[i].outVol = pcmCheck(i) ? 0x7f : 0x3f;
            chan[i].pan = pcmCheck(i) ? 0 : 3;
        }

        if (adpcmChan >= 0) {
            chan[adpcmChan] = new Channel(linear);
            chan[adpcmChan].pitchTable = samplePitchTable.get(-1);
            chan[adpcmChan].std.setEngine(parent);
            chan[adpcmChan].vol = 0xff;
            chan[adpcmChan].outVol = 0xff;
            immWrite(18, isMuted[adpcmChan] ? 0 : 0xff);
            immWrite(20, 0xff);
            immWrite(19, 0xff);
        }

        Arrays.fill(oldWrites, -1);
        Arrays.fill(pendingWrites, -1);

        drumState = 0;

        if (oplType == 2) { // enable OPL2 waveforms
            immWrite(0x01, 0x20);
        }

        if (oplType == 3) { // enable OPL3 features
            if (chipType == 4) {
                immWrite(0x105, 3);
                immWrite(0x202, pcmInRam() ? 0x10 : 0x00);
                fmMixL = fmMixLDef;
                fmMixR = fmMixRDef;
                pcmMixL = pcmMixLDef;
                pcmMixR = pcmMixRDef;
                immWrite(PCM_ADDR_MIX_FM, ((7 - fmMixR) << 3) | (7 - fmMixL));
                immWrite(PCM_ADDR_MIX_PCM, ((7 - pcmMixR) << 3) | (7 - pcmMixL));
            } else {
                immWrite(0x105, 1);
            }
        }

        if (dumpWrites) {
            softReset();
        }

        update4OpMask = true;
        dam = false;
        dvb = false;

        writeBD();
    }

    @Override
    public int getOutputCount() {
        return totalOutputs;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return false;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < totalChans; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < totalChans; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, chipFreqBase, 0x1ffff, false, linear);
        if (chipType == 4) { // OPL4 PCM
            samplePitchTable.update(chan, parent.song.tuning, chipClock, PCM_FREQBASE, 0x3ffffff, false, linear, sample);
        } else { // Y8950
            samplePitchTable.update(chan, parent.song.tuning, (double) chipClock / (compatYPitch ? 144 : 72), 65535.0, 0xffff, false, linear, sample);
        }
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x1fff;
    }

    @Override
    public int getPortaFloor(int ch) {
        return ch > 5 ? 72 : 60;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    /**
     * @param type 1: OPL, 2: OPL2, 8950: Y8950, 3: OPL3, 4: OPL4, 759: YMU759
     */
    public void setOPLType(int type, boolean drums) {
        pretendYMU = false;
        adpcmChan = -1;
        switch (type) {
            case 1, 2, 8950 -> {
                slotsNonDrums = SLOTS_OPL2;
                slotsDrums = SLOTS_OPL2_DRUMS;
                chipFreqBase = 32768 * 72;
                if (type == 8950) {
                    adpcmChan = drums ? 11 : 9;
                }
                totalOutputs = 1;
            }
            case 3, 4, 759 -> {
                if (type == 759) {
                    pretendYMU = true;
                    adpcmChan = 16;
                }
                slotsNonDrums = SLOTS_OPL3;
                slotsDrums = SLOTS_OPL3_DRUMS;
                chipFreqBase = 32768 * 288;
                if (type == 4) {
                    chipFreqBase = 32768 * 684;
                }
                totalOutputs = type == 4 ? 6 : 4;
            }
            default -> throw new IllegalArgumentException("OPL type " + type);
        }
        slots = drums ? slotsDrums : slotsNonDrums;
        chipType = type;
        if (type == 4 || type == 759) {
            oplType = 3;
        } else if (type == 8950) {
            oplType = 1;
        } else {
            oplType = type;
        }
        properDrumsSys = drums;
        properDrums = drums;
        layout();
    }

    @Override
    public void setFlags(DivConfig flags) {
        compatPan = false;
        switch (chipType) {
            case 3 -> {
                chipClock = switch (flags.getInt("clockSel", 0)) {
                    case 0x01 -> (int) (COLOR_PAL * 16.0 / 5.0);
                    case 0x02 -> 14000000;
                    case 0x03 -> 16000000;
                    case 0x04 -> 15000000;
                    case 0x05 -> 33868800;
                    default -> (int) (COLOR_NTSC * 4.0);
                };
                checkCustomClock(flags);
                if (flags.getInt("chipType", 0) == 1) { // YMF289B
                    chipFreqBase = 32768 * 684;
                    rate = chipClock / 768;
                    totalOutputs = 2;
                } else { // YMF262
                    chipFreqBase = 32768 * 288;
                    rate = chipClock / 288;
                    totalOutputs = 4;
                }
            }
            case 4 -> {
                chipClock = switch (flags.getInt("clockSel", 0)) {
                    case 0x01 -> (int) (COLOR_NTSC * 8.0);
                    case 0x02 -> (int) (COLOR_PAL * 32.0 / 5.0);
                    default -> 33868800;
                };
                ramSize = switch (flags.getInt("ramSize", 0)) {
                    case 0x01 -> 0x200000;
                    case 0x02 -> 0x100000;
                    case 0x03 -> 0xa0000;
                    case 0x04 -> 0x80000;
                    case 0x05 -> 0x40000;
                    case 0x06 -> 0x20000;
                    default -> 0x400000;
                };
                checkCustomClock(flags);
                rate = chipClock / 768;
                immWrite(0x202, pcmInRam() ? 0x10 : 0x00);
            }
            case 759 -> {
                rate = 48000;
                chipClock = rate * 288;
                totalOutputs = 4;
            }
            default -> { // 1, 2, 8950
                chipClock = switch (flags.getInt("clockSel", 0)) {
                    case 0x01 -> (int) (COLOR_PAL * 4.0 / 5.0);
                    case 0x02 -> 4000000;
                    case 0x03 -> 3000000;
                    case 0x04 -> 38400 * 13 * 8;
                    case 0x05 -> 3500000;
                    default -> (int) COLOR_NTSC;
                };
                checkCustomClock(flags);
                rate = chipClock / 72;
            }
        }
        compatPan = flags.getBool("compatPan", false);
        compatYPitch = flags.getBool("compatYPitch", false);

        fmMixLDef = Math.clamp(flags.getInt("fmMixL", 4), 0, 7);
        fmMixRDef = Math.clamp(flags.getInt("fmMixR", 4), 0, 7);
        pcmMixLDef = Math.clamp(flags.getInt("pcmMixL", 7), 0, 7);
        pcmMixRDef = Math.clamp(flags.getInt("pcmMixR", 7), 0, 7);

        notifyPitchTable(-1);
    }

    private int getMaxSamples(int index) {
        return (index == 0 && pcmChanOffs >= 0) ? (pcmInRam() ? 128 : 512) : (index == 0 && adpcmChan >= 0) ? 32768 : 0;
    }

    @Override
    public byte[] getSampleMem(int index) {
        return (index == 0 && pcmChanOffs >= 0) ? pcmMem : (index == 0 && adpcmChan >= 0) ? adpcmBMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return (index == 0 && pcmChanOffs >= 0) ? (pcmInRam() ? 0x200000 + ramSize : ramSize) : (index == 0 && adpcmChan >= 0) ? 262144 : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return (index == 0 && pcmChanOffs >= 0) ? pcmMemLen : (index == 0 && adpcmChan >= 0) ? adpcmBMemLen : 0;
    }

    @Override
    public int getSampleMemOffset(int index) {
        return (index == 0 && pcmChanOffs >= 0 && ramSize <= 0x200000) ? 0x200000 : 0;
    }

    private void renderInstruments() {
        if (pcmChanOffs < 0) return;
        int sampleCount = Math.min(parent.song.sample.size(), getMaxSamples(0));
        for (int i = 0; i < sampleCount; i++) {
            DivSample s = parent.song.sample.get(i);
            int insAddr = (i * 12) + (pcmInRam() ? 0x200000 : 0);
            int bitDepth;
            int endPos = Math.clamp(s.isLoopable() ? s.loopEnd : (s.samples + 1), 1, 0x10000);
            int loop = s.isLoopable() ? Math.clamp(s.loopStart, 0, endPos - 2) : (endPos - 2);
            switch (s.depth) {
                case DivSample.DEPTH_12BIT -> {
                    bitDepth = 1;
                    if (!s.isLoopable()) {
                        endPos++;
                        loop++;
                    }
                }
                case DivSample.DEPTH_16BIT -> bitDepth = 2;
                default -> bitDepth = 0;
            }
            int off = sampleOffPCM[i];
            pcmMem[insAddr] = (byte) ((bitDepth << 6) | ((off >> 16) & 0x3f));
            pcmMem[1 + insAddr] = (byte) (off >> 8);
            pcmMem[2 + insAddr] = (byte) off;
            pcmMem[3 + insAddr] = (byte) (loop >> 8);
            pcmMem[4 + insAddr] = (byte) loop;
            pcmMem[5 + insAddr] = (byte) ((~(endPos - 1)) >> 8);
            pcmMem[6 + insAddr] = (byte) ~(endPos - 1);
            pcmMem[7 + insAddr] = 0; // LFO, VIB
            pcmMem[8 + insAddr] = (byte) 0xff; // AR, D1R
            pcmMem[9 + insAddr] = 0; // DL, D2R
            pcmMem[10 + insAddr] = (byte) 0xff; // RC, RR
            pcmMem[11 + insAddr] = 0; // AM
        }
    }

    @Override
    public void renderSamples(int sysID) {
        if (adpcmChan < 0 && pcmChanOffs < 0) return;
        if (adpcmChan >= 0) adpcmBMem = new byte[262144];
        if (pcmChanOffs >= 0) pcmMem = new byte[4194304];
        Arrays.fill(sampleOffPCM, 0);
        Arrays.fill(sampleOffB, 0);

        if (pcmChanOffs >= 0) { // OPL4 PCM
            int memPos = pcmInRam() ? 0x200600 : 0x1800;
            int sampleCount = Math.min(parent.song.sample.size(), getMaxSamples(0));
            for (int i = 0; i < sampleCount; i++) {
                DivSample s = parent.song.sample.get(i);
                if (!s.renderOn[0][sysID]) {
                    sampleOffPCM[i] = 0;
                    continue;
                }
                int length;
                int sampleLength;
                byte[] src;
                switch (s.depth) {
                    case DivSample.DEPTH_12BIT -> {
                        src = s.getBuf(DivSample.DEPTH_12BIT);
                        sampleLength = s.getLoopEndPosition(DivSample.DEPTH_12BIT);
                        length = Math.min(98303, sampleLength + 3);
                    }
                    case DivSample.DEPTH_16BIT -> {
                        src = s.getBuf(DivSample.DEPTH_16BIT);
                        sampleLength = s.getLoopEndPosition(DivSample.DEPTH_16BIT);
                        length = Math.min(131070, sampleLength + 2);
                    }
                    default -> {
                        src = s.getBuf(DivSample.DEPTH_8BIT);
                        sampleLength = s.getLoopEndPosition(DivSample.DEPTH_8BIT);
                        length = Math.min(65535, sampleLength + 1);
                    }
                }
                if (sampleLength < 1) length = 0;
                int actualLength = Math.min(getSampleMemCapacity(0) - memPos, length);
                if (actualLength > 0) {
                    if (s.depth == DivSample.DEPTH_16BIT) {
                        for (int k = 0, j = 0; k < actualLength; k++, j++) {
                            if (j >= sampleLength) j = sampleLength - 2;
                            int sj = j ^ 1;
                            pcmMem[memPos + k] = sj < src.length ? src[sj] : 0;
                        }
                    } else {
                        for (int k = 0, j = 0; k < actualLength; k++, j++) {
                            if (j >= sampleLength && s.depth != DivSample.DEPTH_12BIT) j = sampleLength - 1;
                            pcmMem[memPos + k] = j < src.length ? src[j] : 0;
                        }
                    }
                    sampleOffPCM[i] = memPos;
                    memPos += length;
                }
                if (actualLength < length) {
                    break;
                }
            }
            pcmMemLen = memPos + 256;
            renderInstruments();
        } else { // ADPCM
            int memPos = 0;
            for (int i = 0; i < parent.song.sample.size(); i++) {
                DivSample s = parent.song.sample.get(i);
                if (!s.renderOn[0][sysID]) {
                    sampleOffB[i] = 0;
                    continue;
                }
                int paddedLen = Math.min((s.length[DivSample.DEPTH_ADPCM_B] + 31) & ~0x1f, 262144);
                if ((memPos & 0x1c0000) != ((memPos + paddedLen) & 0x1c0000)) {
                    memPos = (memPos + 0x3ffff) & 0x1c0000;
                }
                if (memPos >= 262144) {
                    break;
                }
                byte[] data = s.data[DivSample.DEPTH_ADPCM_B];
                int n = Math.min(paddedLen, 262144 - memPos);
                if (data != null) System.arraycopy(data, 0, adpcmBMem, memPos, Math.min(n, data.length));
                sampleOffB[i] = memPos;
                memPos += paddedLen;
            }
            adpcmBMemLen = memPos + 256;
        }
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 44; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return totalChans;
    }
}
