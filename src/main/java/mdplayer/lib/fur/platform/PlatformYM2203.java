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

import java.util.List;

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * YM2203 (port of platform/ym2203.cpp, register dump only).
 * <p>
 * the SSG part is a {@link PlatformAY8910} in ext mode whose dump is merged into this one.
 */
public class PlatformYM2203 extends PlatformOPN {

    /** FM channel register offsets and key-on numbers */
    protected final int[] chanOffs, konOffs;
    /** FM channel count, the ext channel index */
    protected final int fmCount, extCh;
    /** OPNA/OPNB: LR/AMS/FMS register, LFO, 9 bit address */
    protected final boolean stereo;

    protected final OPNChannelStereo[] chan;
    protected final boolean[] isMuted;
    protected PlatformAY8910 ay;
    protected int prescale = 0x2d;
    protected int isCSM;

    public PlatformYM2203() {
        this(2, 3, 6, 6, 6, 4720270.0, 36, 16, 6, new int[] {0x00, 0x01, 0x02}, new int[] {0, 1, 2}, false);
    }

    protected PlatformYM2203(int ext, int psg, int adpcmA, int adpcmB, int chanCount, double f, int d, int a, int cc,
                             int[] chanOffs, int[] konOffs, boolean stereo) {
        super(ext, psg, adpcmA, adpcmB, chanCount, f, d, a, false, cc);
        this.chanOffs = chanOffs;
        this.konOffs = konOffs;
        this.fmCount = chanOffs.length;
        this.extCh = ext;
        this.stereo = stereo;
        chan = new OPNChannelStereo[chanCount + 1];
        isMuted = new boolean[chanCount + 1];
    }

    /**
     * setCSM of the ext ports: the CSM channel comes after the FM channels and moves the others up
     * by one. Without it, the CSM channel is one past the last, where no note reaches it.
     */
    public void setCSM(boolean csm) {
        int d = (csm ? 1 : 0) - isCSM;
        isCSM = csm ? 1 : 0;
        psgChanOffs += d;
        adpcmAChanOffs += d;
        adpcmBChanOffs += d;
        chanNum += d;
        csmChan = csm ? fmCount : chanNum;
    }

    protected boolean isPsg(int ch) {
        return ch >= psgChanOffs && ch < adpcmAChanOffs;
    }

    protected void writeLRAF(int i) {
        if (!stereo) return;
        OPNChannelStereo c = chan[i];
        rWrite(chanOffs[i] + ADDR_LRAF, (isMuted[i] ? 0 : (c.pan << 6)) | (c.state.fms & 7) | ((c.state.ams & 3) << 4));
    }

    /** the ADPCM part of tick, between the FM key-ons and the SSG; returns the writes done */
    protected int tickAdpcm() {
        return 0;
    }

    /** the registers reset writes */
    protected void resetRegs() {
        if (dumpWrites) {
            softReset();
        }
        immWrite(0x2d, 0xff);
        immWrite(prescale, 0xff);
    }

    /** the SSG writes of this tick go to the dump right away */
    protected void mergeAyWrites() {
        List<RegWrite> ws = ay.getRegisterWrites();
        for (RegWrite w : ws) {
            if ((w.addr() & ~15) != 0) continue;
            immWrite(w.addr() & 15, w.val());
        }
        ws.clear();
    }

    protected void writeTL(int i, int j) {
        int baseAddr = chanOffs[i] | OP_OFFS[j];
        DivInstrument.FM.Operator op = chan[i].state.op[j];
        if (isMuted[i] || !op.enable) {
            rWrite(baseAddr + ADDR_TL, 127);
        } else {
            if (kvs(chan[i].state, j)) {
                rWrite(baseAddr + ADDR_TL, 127 - volScaleLogBroken(127 - op.tl, chan[i].outVol & 0x7f, 127));
            } else {
                rWrite(baseAddr + ADDR_TL, op.tl);
            }
        }
    }

    protected void writeFbAlg(int i) {
        rWrite(chanOffs[i] + ADDR_FB_ALG, (chan[i].state.alg & 7) | (chan[i].state.fb << 3));
    }

    @Override
    public void tick(boolean sysTick) {
        if (!stereo) {
            ay.tick(sysTick);
            mergeAyWrites();
        }

        for (int i = 0; i < fmCount; i++) {
            if (i == extCh && extMode) continue;
            OPNChannelStereo c = chan[i];
            c.std.next();

            if (c.std.vol.had) {
                c.outVol = volScaleLogBroken(c.vol, Math.min(127, c.std.vol.val), 127);
                for (int j = 0; j < 4; j++) writeTL(i, j);
            }

            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = noteFnumBlock(parent.calcArp(c.note, c.std.arp.val), 11, c.state.block);
                }
                c.freqChanged = true;
            }

            if (stereo && c.std.panL.had) {
                c.pan = c.std.panL.val & 3;
                writeLRAF(i);
            }

            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -1048576, 1048575);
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
                writeFbAlg(i);
                if (!parent.song.compatFlags.algMacroBehavior) for (int j = 0; j < 4; j++) writeTL(i, j);
            }
            if (c.std.fb.had) {
                c.state.fb = c.std.fb.val & 0xff;
                writeFbAlg(i);
            }
            if (stereo) {
                if (c.std.fms.had) {
                    c.state.fms = c.std.fms.val;
                    writeLRAF(i);
                }
                if (c.std.ams.had) {
                    c.state.ams = c.std.ams.val;
                    writeLRAF(i);
                }
                if (c.std.ex3.had) {
                    lfoValue = c.std.ex3.val > 7 ? 0 : (8 | (c.std.ex3.val & 7));
                    rWrite(0x22, lfoValue);
                }
            }
            if (c.std.ex4.had && c.active) {
                c.opMask = c.std.ex4.val & 15;
                c.opMaskChanged = true;
            }
            for (int j = 0; j < 4; j++) {
                int baseAddr = chanOffs[i] | OP_OFFS[j];
                DivInstrument.FM.Operator op = c.state.op[j];
                DivMacroInt.IntOp m = c.std.op[j];
                if (m.am.had) {
                    op.am = m.am.val & 0xff;
                    rWrite(baseAddr + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                }
                if (m.ar.had) {
                    op.ar = m.ar.val & 0xff;
                    rWrite(baseAddr + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                }
                if (m.dr.had) {
                    op.dr = m.dr.val & 0xff;
                    rWrite(baseAddr + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                }
                if (m.mult.had) {
                    op.mult = m.mult.val & 0xff;
                    rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                }
                if (m.rr.had) {
                    op.rr = m.rr.val & 0xff;
                    rWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                }
                if (m.sl.had) {
                    op.sl = m.sl.val & 0xff;
                    rWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                }
                if (m.tl.had) {
                    op.tl = m.tl.val & 0xff;
                    writeTL(i, j);
                }
                if (m.rs.had) {
                    op.rs = m.rs.val & 0xff;
                    rWrite(baseAddr + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                }
                if (m.dt.had) {
                    op.dt = m.dt.val & 0xff;
                    rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                }
                if (m.d2r.had) {
                    op.d2r = m.d2r.val & 0xff;
                    rWrite(baseAddr + ADDR_DT2_D2R, op.d2r & 31);
                }
                if (m.ssg.had) {
                    op.ssgEnv = m.ssg.val & 0xff;
                    rWrite(baseAddr + ADDR_SSG, op.ssgEnv & 15);
                }
            }
        }

        for (int i = 16; i < (stereo ? 512 : 256); i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }

        int hardResetElapsed = 0;
        boolean mustHardReset = false;

        for (int i = 0; i < fmCount; i++) {
            if (i == extCh && extMode) continue;
            OPNChannelStereo c = chan[i];
            if (c.keyOn || c.keyOff) {
                immWrite(0x28, konOffs[i]);
                if (c.hardReset && c.keyOn) {
                    mustHardReset = true;
                    for (int j = 0; j < 4; j++) {
                        immWrite((chanOffs[i] | OP_OFFS[j]) + ADDR_SL_RR, 0x0f);
                        hardResetElapsed++;
                    }
                }
                c.keyOff = false;
            }
        }

        for (int i = 0; i < fmCount; i++) {
            if (i == extCh && extMode) continue;
            OPNChannelStereo c = chan[i];
            if (c.freqChanged) {
                if (c.rawFreq) {
                    c.freq = (c.baseFreq + c.pitch2) & 0x3fff;
                } else if (parent.song.compatFlags.linearPitch != 0) {
                    c.freq = parent.calcFreq(c.baseFreq, c.pitch, c.fixedArp ? c.baseNoteOverride : c.arpOff, c.fixedArp, false, 4, c.pitch2, chipClock, fmFreqBase, 11, c.state.block);
                } else {
                    int fNum = parent.calcFreq(c.baseFreq & 0x7ff, c.pitch, c.fixedArp ? c.baseNoteOverride : c.arpOff, c.fixedArp, false, 4, c.pitch2, 1, 1);
                    int block = (c.baseFreq & 0xf800) >> 11;
                    if (fNum < 0) fNum = 0;
                    if (fNum > 2047) {
                        while (block < 7) {
                            fNum >>= 1;
                            block++;
                        }
                        if (fNum > 2047) fNum = 2047;
                    }
                    c.freq = (block << 11) | fNum;
                }
                if (!c.rawFreq) {
                    if (c.freq > 0x3fff) c.freq = 0x3fff;
                }
                immWrite(chanOffs[i] + ADDR_FREQH, c.freq >> 8);
                immWrite(chanOffs[i] + ADDR_FREQ, c.freq & 0xff);
                hardResetElapsed += 2;
                c.freqChanged = false;
            }
            if ((c.keyOn || c.opMaskChanged) && !c.hardReset) {
                immWrite(0x28, (c.opMask << 4) | konOffs[i]);
                hardResetElapsed++;
                c.opMaskChanged = false;
                c.keyOn = false;
            }
        }

        hardResetElapsed += tickAdpcm();

        if (stereo) {
            ay.tick(sysTick);
            List<RegWrite> ws = ay.getRegisterWrites();
            for (RegWrite w : ws) {
                if ((w.addr() & ~15) != 0) continue;
                immWrite(w.addr() & 15, w.val());
                hardResetElapsed++;
            }
            ws.clear();
        }

        if (mustHardReset) {
            // ym2203.cpp scales the delay by 3, the opna/opnb ports do not
            immWrite(0xfffffffe, stereo ? HARD_RESET_CYCLES - hardResetElapsed : (HARD_RESET_CYCLES - hardResetElapsed) * 3);
            for (int i = 0; i < fmCount; i++) {
                if (i == extCh && extMode) continue;
                OPNChannelStereo c = chan[i];
                if ((c.keyOn || c.opMaskChanged) && c.hardReset) {
                    for (int j = 0; j < 4; j++) {
                        DivInstrument.FM.Operator op = c.state.op[j];
                        immWrite((chanOffs[i] | OP_OFFS[j]) + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                    }
                    immWrite(0x28, (c.opMask << 4) | konOffs[i]);
                    c.opMaskChanged = false;
                    c.keyOn = false;
                }
            }
        }
    }

    protected void commitState(int ch, DivInstrument ins) {
        OPNChannelStereo c = chan[ch];
        if (c.insChanged) {
            c.state.copyFrom(ins.fm);
            c.opMask = (c.state.op[0].enable ? 1 : 0)
                    | (c.state.op[2].enable ? 2 : 0)
                    | (c.state.op[1].enable ? 4 : 0)
                    | (c.state.op[3].enable ? 8 : 0);
        }

        for (int i = 0; i < 4; i++) {
            int baseAddr = chanOffs[ch] | OP_OFFS[i];
            DivInstrument.FM.Operator op = c.state.op[i];
            if (isMuted[ch] || !op.enable) {
                if (!stereo || c.insChanged) rWrite(baseAddr + ADDR_TL, 127);
            } else {
                if (kvs(c.state, i)) {
                    if (!c.active || c.insChanged) {
                        rWrite(baseAddr + ADDR_TL, 127 - volScaleLogBroken(127 - op.tl, c.outVol & 0x7f, 127));
                    }
                } else {
                    if (c.insChanged) {
                        rWrite(baseAddr + ADDR_TL, op.tl);
                    }
                }
            }
            if (c.insChanged) {
                rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                rWrite(baseAddr + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                rWrite(baseAddr + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                rWrite(baseAddr + ADDR_DT2_D2R, op.d2r & 31);
                rWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                rWrite(baseAddr + ADDR_SSG, op.ssgEnv & 15);
            }
        }
        if (c.insChanged) {
            writeFbAlg(ch);
            writeLRAF(ch);
        }
    }

    private interface OpSet {
        void set(DivInstrument.FM.Operator op, int baseAddr);
    }

    private void forOps(DivCommand c, OpSet s) {
        if (c.chan >= psgChanOffs) return;
        if (c.value < 0) {
            for (int i = 0; i < 4; i++) {
                s.set(chan[c.chan].state.op[i], chanOffs[c.chan] | OP_OFFS[i]);
            }
        } else if (c.value < 4) {
            int o = ORDERED_OPS[c.value];
            s.set(chan[c.chan].state.op[o], chanOffs[c.chan] | OP_OFFS[o]);
        }
    }

    protected int slide(SharedChannel ch, int destFreq, int step) {
        boolean return2 = false;
        if (destFreq > ch.baseFreq) {
            ch.baseFreq += step;
            if (ch.baseFreq >= destFreq) {
                ch.baseFreq = destFreq;
                return2 = true;
            }
        } else {
            ch.baseFreq -= step;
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
        return 1;
    }

    @Override
    public int dispatch(DivCommand c) {
        if (isPsg(c.chan)) {
            return ay.dispatch(new DivCommand(c.cmd, c.chan - psgChanOffs, c.value, c.value2));
        }
        OPNChannelStereo ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_FM);
                if (c.chan == csmChan && extMode) {
                    ch.macroInit(ins);
                    ch.insChanged = false;
                    if (c.value != NOTE_NULL) {
                        ch.baseFreq = ch.calcBaseFreq(c.value);
                        ch.portaPause = false;
                        ch.note = c.value;
                        ch.freqChanged = true;
                    }
                    ch.keyOn = true;
                    ch.active = true;
                    break;
                }
                ch.macroInit(ins);
                if (c.chan < psgChanOffs) {
                    if (!ch.std.vol.will) {
                        ch.outVol = ch.vol;
                    }
                }

                commitState(c.chan, ins);
                ch.insChanged = false;

                if (c.value != NOTE_NULL) {
                    ch.baseFreq = noteFnumBlock(c.value, 11, ch.state.block);
                    ch.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                    ch.portaPause = false;
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.keyOn = true;
                ch.active = true;
                break;
            }
            case NOTE_OFF:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                if (parent.song.compatFlags.brokenFMOff) ch.macroInit(null);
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
            case VOLUME:
                ch.vol = c.value;
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                for (int i = 0; i < 4; i++) writeTL(c.chan, i);
                break;
            case GET_VOLUME:
                return ch.vol;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                }
                ch.ins = c.value;
                break;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA:
                if (c.chan == csmChan) {
                    return slide(ch, ch.calcBaseFreq(c.value2), c.value);
                }
                if (c.chan > psgChanOffs - 1 || parent.song.compatFlags.linearPitch != 0) {
                    return slide(ch, noteFnumBlock(c.value2, 11, ch.state.block), c.value);
                }
                return pleaseHelpMe(porta(ch), c, ch.state.block);
            case LEGATO:
                if (c.chan == csmChan) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                }
                if (ch.insChanged) {
                    commitState(c.chan, parent.getIns(ch.ins, DivInstrument.INS_FM));
                    ch.insChanged = false;
                }
                ch.baseFreq = noteFnumBlock(c.value, 11, ch.state.block);
                ch.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                ch.freqChanged = true;
                break;
            case FM_EXTCH:
                if (extSys) {
                    if (extMode == (c.value != 0)) break;
                    extMode = c.value != 0;
                    immWrite(0x27, extMode ? 0x40 : 0);
                }
                break;
            case FM_ALG:
                if (c.chan >= fmCount) break;
                ch.state.alg = c.value & 7;
                writeFbAlg(c.chan);
                for (int i = 0; i < 4; i++) writeTL(c.chan, i);
                break;
            case FM_FB:
                if (c.chan >= fmCount) break;
                ch.state.fb = c.value & 7;
                writeFbAlg(c.chan);
                break;
            case FM_MULT: {
                if (c.chan >= fmCount) break;
                int o = ORDERED_OPS[c.value & 3];
                DivInstrument.FM.Operator op = ch.state.op[o];
                op.mult = c.value2 & 15;
                rWrite((chanOffs[c.chan] | OP_OFFS[o]) + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                break;
            }
            case FM_TL: {
                if (c.chan >= fmCount) break;
                int o = ORDERED_OPS[c.value & 3];
                int baseAddr = chanOffs[c.chan] | OP_OFFS[o];
                DivInstrument.FM.Operator op = ch.state.op[o];
                op.tl = c.value2 & 0xff;
                if (isMuted[c.chan] || !op.enable) {
                    rWrite(baseAddr + ADDR_TL, 127);
                } else {
                    // furnace tests KVS with the unordered operator here
                    if (kvs(ch.state, c.value & 3)) {
                        rWrite(baseAddr + ADDR_TL, 127 - volScaleLogBroken(127 - op.tl, ch.outVol & 0x7f, 127));
                    } else {
                        rWrite(baseAddr + ADDR_TL, op.tl);
                    }
                }
                break;
            }
            case FM_AR:
                if (c.chan >= fmCount) break;
                forOps(c, (op, a) -> {
                    op.ar = c.value2 & 31;
                    rWrite(a + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                });
                break;
            case FM_RS:
                forOps(c, (op, a) -> {
                    op.rs = c.value2 & 3;
                    rWrite(a + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                });
                break;
            case FM_AM:
                forOps(c, (op, a) -> {
                    op.am = c.value2 & 1;
                    rWrite(a + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                });
                break;
            case FM_DR:
                forOps(c, (op, a) -> {
                    op.dr = c.value2 & 31;
                    rWrite(a + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                });
                break;
            case FM_SL:
                forOps(c, (op, a) -> {
                    op.sl = c.value2 & 15;
                    rWrite(a + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                });
                break;
            case FM_RR:
                forOps(c, (op, a) -> {
                    op.rr = c.value2 & 15;
                    rWrite(a + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                });
                break;
            case FM_D2R:
                forOps(c, (op, a) -> {
                    op.d2r = c.value2 & 31;
                    rWrite(a + ADDR_DT2_D2R, op.d2r & 31);
                });
                break;
            case FM_DT:
                // furnace takes the all-operator value from c.value
                forOps(c, (op, a) -> {
                    op.dt = (c.value < 0 ? c.value : c.value2) & 7;
                    rWrite(a + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                });
                break;
            case FM_SSG:
                forOps(c, (op, a) -> {
                    op.ssgEnv = 8 ^ (c.value2 & 15);
                    rWrite(a + ADDR_SSG, op.ssgEnv & 15);
                });
                break;
            case FM_OPMASK:
                if (c.chan >= psgChanOffs) break;
                switch (c.value >> 4) {
                    case 1, 2, 3, 4 -> {
                        ch.opMask &= ~(1 << ((c.value >> 4) - 1));
                        if ((c.value & 15) != 0) {
                            ch.opMask |= 1 << ((c.value >> 4) - 1);
                        }
                    }
                    default -> ch.opMask = c.value & 15;
                }
                if (ch.active) {
                    ch.opMaskChanged = true;
                }
                break;
            case FM_HARD_RESET:
                if (c.chan >= psgChanOffs) break;
                ch.hardReset = c.value != 0;
                break;
            case TEST_REG:
                rWrite(c.value, c.value2);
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
                return 127;
            case PRE_PORTA:
                ch.inPorta = c.value != 0;
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        if (isPsg(ch)) {
            ay.muteChannel(ch - psgChanOffs, mute);
            return;
        }
        for (int j = 0; j < 4; j++) writeTL(ch, j);
        writeLRAF(ch);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < fmCount; i++) {
            OPNChannelStereo c = chan[i];
            for (int j = 0; j < 4; j++) {
                int baseAddr = chanOffs[i] | OP_OFFS[j];
                DivInstrument.FM.Operator op = c.state.op[j];
                writeTL(i, j);
                rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                rWrite(baseAddr + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                rWrite(baseAddr + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                rWrite(baseAddr + ADDR_DT2_D2R, op.d2r & 31);
                rWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                rWrite(baseAddr + ADDR_SSG, op.ssgEnv & 15);
            }
            writeFbAlg(i);
            writeLRAF(i);
            if (c.active) {
                c.keyOn = true;
                c.freqChanged = true;
            }
        }
        for (int i = psgChanOffs; i < chanNum; i++) {
            chan[i].insChanged = true;
        }

        ay.forceIns();
        mergeAyWrites();
    }

    @Override
    public SharedChannel getChanState(int ch) {
        return chan[ch];
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        if (isPsg(ch)) return ay.getChanMacroInt(ch - psgChanOffs);
        return chan[ch].std;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    protected void softReset() {
        immWrite(7, 0x3f);
        immWrite(8, 0);
        immWrite(9, 0);
        immWrite(10, 0);

        for (int i = 0; i < 3; i++) {
            immWrite(0x80 + i, 0xff);
            immWrite(0x84 + i, 0xff);
            immWrite(0x88 + i, 0xff);
            immWrite(0x8c + i, 0xff);
        }
        for (int i = 0; i < 3; i++) {
            immWrite(0x28, i);
        }
    }

    @Override
    public void reset() {
        for (int i = 0; i < chan.length; i++) {
            chan[i] = new OPNChannelStereo(parent.song.compatFlags.linearPitch != 0);
            if (i == csmChan) chan[i].pitchTable = csmPitchTable;
            chan[i].std.setEngine(parent);
        }
        for (int i = 0; i < fmCount; i++) {
            chan[i].vol = 0x7f;
            chan[i].outVol = 0x7f;
        }
        for (int i = psgChanOffs; i < adpcmAChanOffs; i++) {
            chan[i].vol = 0x0f;
        }

        for (int i = 0; i < 512; i++) {
            oldWrites[i] = -1;
            pendingWrites[i] = -1;
        }

        extMode = false;
        lfoValue = 8;

        resetRegs();

        ay.reset();
        ay.getRegisterWrites().clear();
    }

    @Override
    public int getOutputCount() {
        return stereo ? 2 : 1;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return ch >= psgChanOffs;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < chan.length; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
        ay.notifyInsChange(ins);
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        ay.notifyInsDeletion(ins);
        for (int i = 0; i < chan.length; i++) {
            if (isPsg(i)) continue;
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        csmPitchTable.init(parent.song.tuning, chipClock, fmDivBase, 0x400, true, parent.song.compatFlags.linearPitch != 0);
        ay.notifyPitchTable(sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        if (ch == csmChan) return 0x3ff;
        if (ch >= psgChanOffs) return 0xfff;
        return 0x3fff;
    }

    @Override
    public void setSkipRegisterWrites(boolean value) {
        super.setSkipRegisterWrites(value);
        ay.setSkipRegisterWrites(value);
    }

    @Override
    public void setFlags(DivConfig flags) {
        switch (flags.getInt("clockSel", 0)) {
            case 0x01 -> chipClock = (int) (COLOR_PAL * 4.0 / 5.0);
            case 0x02 -> chipClock = 4000000;
            case 0x03 -> chipClock = 3000000;
            case 0x04 -> chipClock = 38400 * 13 * 8;
            case 0x05 -> chipClock = 3000000 / 2;
            default -> chipClock = (int) COLOR_NTSC;
        }
        switch (flags.getInt("prescale", 0)) {
            case 0x01 -> { // /3
                prescale = 0x2e;
                fmFreqBase = 4720270.0 / 2.0;
                fmDivBase = 18;
                ayDiv = 8;
            }
            case 0x02 -> { // /2
                prescale = 0x2f;
                fmFreqBase = 4720270.0 / 3.0;
                fmDivBase = 12;
                ayDiv = 4;
            }
            default -> { // /6
                prescale = 0x2d;
                fmFreqBase = 4720270.0;
                fmDivBase = 36;
                ayDiv = 16;
            }
        }
        checkCustomClock(flags);
        noExtMacros = flags.getBool("noExtMacros", false);
        sharedExtBlock = flags.getBool("sharedExtBlock", false);
        fbAllOps = flags.getBool("fbAllOps", false);
        ssgVol = flags.getInt("ssgVol", 128);
        fmVol = flags.getInt("fmVol", 256);
        // ymfm's sample_rate at furnace's OPN_FIDELITY_MIN (its default core): what the hard reset waits count in
        rate = chipClock / 24;
        immWrite(0x2d, 0xff);
        immWrite(prescale, 0xff);
        ay.setExtClockDiv(chipClock, ayDiv);
        ay.setFlags(ayFlags);

        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        ayFlags.set("chipType", 1);
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < chan.length; i++) {
            isMuted[i] = false;
            chan[i] = new OPNChannelStereo(true);
        }
        ay = new PlatformAY8910(true, chipClock, ayDiv);
        ay.init(p, 3, sugRate, ayFlags);
        ay.toggleRegisterDump(true);
        setFlags(flags);

        reset();
        return chan.length;
    }
}
