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

import java.util.function.IntFunction;

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.fur.platform.PlatformFMBase.FMChannel;
import mdplayer.lib.fur.platform.PlatformOPN.OPNOpChannelStereo;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;
import static mdplayer.lib.fur.platform.PlatformFMBase.HARD_RESET_CYCLES;
import static mdplayer.lib.fur.platform.PlatformFMBase.ORDERED_OPS;
import static mdplayer.lib.fur.platform.PlatformFMBase.DT_TABLE;
import static mdplayer.lib.fur.platform.PlatformOPN.ADDR_AM_DR;
import static mdplayer.lib.fur.platform.PlatformOPN.ADDR_DT2_D2R;
import static mdplayer.lib.fur.platform.PlatformOPN.ADDR_FB_ALG;
import static mdplayer.lib.fur.platform.PlatformOPN.ADDR_MULT_DT;
import static mdplayer.lib.fur.platform.PlatformOPN.ADDR_RS_AR;
import static mdplayer.lib.fur.platform.PlatformOPN.ADDR_SL_RR;
import static mdplayer.lib.fur.platform.PlatformOPN.ADDR_SSG;
import static mdplayer.lib.fur.platform.PlatformOPN.ADDR_TL;
import static mdplayer.lib.fur.platform.PlatformOPN.OP_OFFS;


/**
 * The extended channel 3 of the OPN family: its four operators played as four channels (channel 3
 * mode, {@code 0x27 = 0x40}), and with a CSM channel, sounded by timer A (port of genesisext.cpp,
 * ym2203ext.cpp, ym2608ext.cpp, ym2610ext.cpp and ym2610bext.cpp, which are one file five times).
 * <p>
 * Java has no multiple inheritance: each ext dispatch extends its chip's dispatch and hands the
 * operator channels to this. Its caller maps the song's channels: below {@code extChanOffs} and above
 * {@code extChanOffs + 3} (less three) are the chip's, the four between are the operators.
 */
final class OPNExt {

    private static final int[] OP_CHAN_OFFS_L = {0xa9, 0xaa, 0xa8, 0xa2};
    private static final int[] OP_CHAN_OFFS_H = {0xad, 0xae, 0xac, 0xa6};

    private final PlatformOPN h;
    private final IntFunction<FMChannel> chan;
    private final int extAddr;
    /** the YM2203 has no panning, LFO, FMS or AMS */
    private final boolean stereo;
    /** genesisext.cpp: the block shift is 2, raw notes are kept, an operator's frequency is written once */
    private final boolean genesis;
    /** ym2203ext.cpp counts the hard reset wait in a third of the others' cycles */
    private final int hardResetScale;

    final OPNOpChannelStereo[] opChan = new OPNOpChannelStereo[4];
    final boolean[] isOpMuted = new boolean[4];

    private int hardResetElapsed;
    private boolean mustHardReset;

    /**
     * @param chan the host's channels, which a reset replaces
     * @param extAddr the register offset of the extended channel, {@code chanOffs[extChanOffs]}
     */
    OPNExt(PlatformOPN host, IntFunction<FMChannel> chan, int extAddr, boolean stereo, boolean genesis, int hardResetScale) {
        this.h = host;
        this.chan = chan;
        this.extAddr = extAddr;
        this.stereo = stereo;
        this.genesis = genesis;
        this.hardResetScale = hardResetScale;
        for (int i = 0; i < 4; i++) opChan[i] = new OPNOpChannelStereo(true);
    }

    private FMChannel ext() {
        return chan.apply(h.extChanOffs);
    }

    private SharedChannel csm() {
        return chan.apply(h.csmChan);
    }

    private DivEngine parent() {
        return h.engine();
    }

    /** IS_EXTCH_MUTED */
    boolean muted() {
        return isOpMuted[0] && isOpMuted[1] && isOpMuted[2] && isOpMuted[3];
    }

    private int block(int ch) {
        return h.sharedExtBlock ? ext().state.block : opChan[ch].block;
    }

    private void writeLRAF(int pan) {
        if (!stereo) return;
        FMChannel e = ext();
        h.rWrite(extAddr + 0xb4, (muted() ? 0 : (pan << 6)) | (e.state.fms & 7) | ((e.state.ams & 3) << 4));
    }

    private void writeFbAlg() {
        FMChannel e = ext();
        h.rWrite(extAddr + ADDR_FB_ALG, (e.state.alg & 7) | (e.state.fb << 3));
    }

    /** the TL of operator {@code op} (in register order), from operator channel {@code ch}'s volume */
    private void writeTL(int ch, int op) {
        int baseAddr = extAddr | OP_OFFS[op];
        DivInstrument.FM.Operator o = ext().state.op[op];
        if (isOpMuted[ch] || !o.enable) {
            h.rWrite(baseAddr + ADDR_TL, 127);
        } else {
            h.rWrite(baseAddr + ADDR_TL, 127 - h.scaleTL(127 - o.tl, opChan[ch].outVol & 0x7f));
        }
    }

    private void commitStateExt(int ch, DivInstrument ins) {
        int ordch = ORDERED_OPS[ch];
        FMChannel e = ext();
        OPNOpChannelStereo oc = opChan[ch];

        if (oc.insChanged) {
            e.state.alg = ins.fm.alg;
            if (ch == 0 || h.fbAllOps) {
                e.state.fb = ins.fm.fb;
            }
            if (stereo) {
                e.state.fms = ins.fm.fms;
                e.state.ams = ins.fm.ams;
            }
            oc.block = ins.fm.block;
            e.state.block = ins.fm.block;
            e.state.op[ordch].copyFrom(ins.fm.op[ordch]);
        }

        int baseAddr = extAddr | OP_OFFS[ordch];
        DivInstrument.FM.Operator op = e.state.op[ordch];
        if (isOpMuted[ch] || !op.enable) {
            h.rWrite(baseAddr + ADDR_TL, 127);
        } else if (oc.insChanged) {
            h.rWrite(baseAddr + ADDR_TL, 127 - h.scaleTL(127 - op.tl, oc.outVol & 0x7f));
        }
        if (oc.insChanged) {
            h.rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
            h.rWrite(baseAddr + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
            h.rWrite(baseAddr + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
            h.rWrite(baseAddr + ADDR_DT2_D2R, op.d2r & 31);
            h.rWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
            h.rWrite(baseAddr + ADDR_SSG, op.ssgEnv & 15);
            oc.mask = op.enable;
            writeFbAlg();
            writeLRAF(oc.pan);
        }
    }

    /** an operator command, {@code -1} meaning all four (which, for these, are in register order) */
    private interface OpSet {
        void set(DivInstrument.FM.Operator op, int baseAddr);
    }

    private void forOps(DivCommand c, OpSet s) {
        FMChannel e = ext();
        if (c.value < 0) {
            for (int i = 0; i < 4; i++) {
                s.set(e.state.op[i], extAddr | OP_OFFS[i]);
            }
        } else if (c.value < 4) {
            int o = ORDERED_OPS[c.value];
            s.set(e.state.op[o], extAddr | OP_OFFS[o]);
        }
    }

    /** a command to operator channel {@code ch} while in ext mode */
    int dispatch(DivCommand c, int ch) {
        int ordch = ORDERED_OPS[ch];
        FMChannel e = ext();
        OPNOpChannelStereo oc = opChan[ch];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent().getIns(oc.ins, DivInstrument.INS_FM);
                oc.macroInit(h.noExtMacros ? null : ins);
                if (!oc.std.vol.will) {
                    oc.outVol = oc.vol;
                }
                commitStateExt(ch, ins);
                oc.insChanged = false;

                if (c.value != NOTE_NULL) {
                    oc.baseFreq = h.noteFnumBlock(c.value, 11, block(ch));
                    if (genesis) oc.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                    oc.portaPause = false;
                    oc.note = c.value;
                    oc.freqChanged = true;
                }
                oc.keyOn = true;
                oc.active = true;
                break;
            }
            case NOTE_OFF:
                oc.keyOff = true;
                oc.keyOn = false;
                oc.active = false;
                break;
            case NOTE_OFF_ENV:
                if (h.noExtMacros) break;
                oc.keyOff = true;
                oc.keyOn = false;
                oc.active = false;
                oc.std.release();
                break;
            case ENV_RELEASE:
                if (h.noExtMacros) break;
                oc.std.release();
                break;
            case VOLUME:
                oc.vol = c.value;
                if (!oc.std.vol.has) {
                    oc.outVol = c.value;
                }
                writeTL(ch, ordch);
                break;
            case GET_VOLUME:
                return oc.vol;
            case INSTRUMENT:
                if (oc.ins != c.value || c.value2 == 1) {
                    oc.insChanged = true;
                }
                oc.ins = c.value;
                e.ins = oc.ins;
                break;
            case PANNING:
                if (!stereo) break;
                if (c.value == 0 && c.value2 == 0) {
                    oc.pan = 3;
                } else {
                    oc.pan = (c.value2 > 0 ? 1 : 0) | ((c.value > 0 ? 1 : 0) << 1);
                }
                if (parent().song.compatFlags.sharedExtStat) {
                    for (int i = 0; i < 4; i++) {
                        if (ch == i) continue;
                        opChan[i].pan = oc.pan;
                    }
                }
                writeLRAF(oc.pan);
                h.lastExtChPan = oc.pan;
                break;
            case PITCH:
                oc.pitch = c.value;
                oc.freqChanged = true;
                break;
            case NOTE_PORTA: {
                if (parent().song.compatFlags.linearPitch != 0) {
                    int destFreq = c.value2 << 7;
                    boolean return2 = false;
                    if (destFreq > oc.baseFreq) {
                        oc.baseFreq += c.value;
                        if (oc.baseFreq >= destFreq) {
                            oc.baseFreq = destFreq;
                            return2 = true;
                        }
                    } else {
                        oc.baseFreq -= c.value;
                        if (oc.baseFreq <= destFreq) {
                            oc.baseFreq = destFreq;
                            return2 = true;
                        }
                    }
                    oc.freqChanged = true;
                    if (return2) return 2;
                    break;
                }
                return h.pleaseHelpMe(PlatformOPN.porta(oc), c, block(ch));
            }
            case LEGATO:
                if (oc.insChanged) {
                    DivInstrument ins = parent().getIns(oc.ins, DivInstrument.INS_FM);
                    commitStateExt(ch, ins);
                    oc.insChanged = false;
                }
                oc.baseFreq = h.noteFnumBlock(c.value, 11, block(ch));
                if (genesis) oc.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                oc.freqChanged = true;
                break;
            case FM_EXTCH:
                if (h.extMode == (c.value != 0)) break;
                h.extMode = c.value != 0;
                h.immWrite(0x27, h.extMode ? 0x40 : 0);
                if (!h.extMode) {
                    for (int i = 0; i < 4; i++) {
                        opChan[i].insChanged = true;
                    }
                    e.insChanged = true;
                }
                break;
            case FM_LFO:
                if (!stereo) break;
                h.lfoValue = (c.value & 7) | ((c.value >> 4) << 3);
                h.rWrite(0x22, h.lfoValue);
                break;
            case FM_ALG:
                e.state.alg = c.value & 7;
                writeFbAlg();
                break;
            case FM_FB:
                e.state.fb = c.value & 7;
                writeFbAlg();
                break;
            case FM_FMS:
                if (!stereo) break;
                e.state.fms = c.value & 7;
                writeLRAF(oc.pan);
                break;
            case FM_AMS:
                if (!stereo) break;
                e.state.ams = c.value & 3;
                writeLRAF(oc.pan);
                break;
            case FM_MULT: {
                if (c.value < 0 || c.value > 3) break;
                int o = ORDERED_OPS[c.value];
                DivInstrument.FM.Operator op = e.state.op[o];
                op.mult = c.value2 & 15;
                h.rWrite((extAddr | OP_OFFS[o]) + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                break;
            }
            case FM_TL: {
                if (c.value < 0 || c.value > 3) break;
                int o = ORDERED_OPS[c.value];
                int baseAddr = extAddr | OP_OFFS[o];
                DivInstrument.FM.Operator op = e.state.op[o];
                op.tl = c.value2;
                if (isOpMuted[ch] || !op.enable) {
                    h.rWrite(baseAddr + ADDR_TL, 127);
                } else if (PlatformFMBase.kvs(e.state, c.value)) {
                    h.rWrite(baseAddr + ADDR_TL, 127 - h.scaleTL(127 - op.tl, oc.outVol & 0x7f));
                } else {
                    h.rWrite(baseAddr + ADDR_TL, op.tl);
                }
                break;
            }
            case FM_AR:
                forOps(c, (op, a) -> {
                    op.ar = c.value2 & 31;
                    h.rWrite(a + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                });
                break;
            case FM_RS:
                forOps(c, (op, a) -> {
                    op.rs = c.value2 & 3;
                    h.rWrite(a + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                });
                break;
            case FM_AM:
                forOps(c, (op, a) -> {
                    op.am = c.value2 & 1;
                    h.rWrite(a + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                });
                break;
            case FM_DR:
                forOps(c, (op, a) -> {
                    op.dr = c.value2 & 31;
                    h.rWrite(a + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                });
                break;
            case FM_SL:
                forOps(c, (op, a) -> {
                    op.sl = c.value2 & 15;
                    h.rWrite(a + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                });
                break;
            case FM_RR:
                forOps(c, (op, a) -> {
                    op.rr = c.value2 & 15;
                    h.rWrite(a + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                });
                break;
            case FM_D2R:
                forOps(c, (op, a) -> {
                    op.d2r = c.value2 & 31;
                    h.rWrite(a + ADDR_DT2_D2R, op.d2r & 31);
                });
                break;
            case FM_DT:
                // furnace takes all four operators' detune from c.value, which is negative then
                forOps(c, (op, a) -> {
                    op.dt = (c.value < 0 ? c.value : c.value2) & 7;
                    h.rWrite(a + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                });
                break;
            case FM_SSG:
                forOps(c, (op, a) -> {
                    op.ssgEnv = 8 ^ (c.value2 & 15);
                    h.rWrite(a + ADDR_SSG, op.ssgEnv & 15);
                });
                break;
            case FM_HARD_RESET:
                oc.hardReset = c.value != 0;
                break;
            case TEST_REG:
                h.rWrite(c.value, c.value2);
                break;
            case GET_VOLMAX:
                return 127;
            case MACRO_OFF:
                oc.std.mask(c.value, true);
                break;
            case MACRO_ON:
                oc.std.mask(c.value, false);
                break;
            default:
                break;
        }
        return 1;
    }

    /** the part of tick before the chip's: the operators' macros and key offs */
    void tickBefore() {
        hardResetElapsed = 0;
        mustHardReset = false;
        FMChannel e = ext();

        if (h.extMode && !h.noExtMacros) for (int i = 0; i < 4; i++) {
            OPNOpChannelStereo oc = opChan[i];
            oc.std.next();
            if (oc.std.phaseReset.had) {
                if (oc.std.phaseReset.val == 1 && oc.active) {
                    oc.keyOn = true;
                }
            }
        }

        if (h.extMode) {
            boolean writeSomething = false;
            int writeMask = 2;
            for (int i = 0; i < 4; i++) {
                OPNOpChannelStereo oc = opChan[i];
                writeMask |= (oc.mask && oc.active ? 1 : 0) << (4 + i);
                if (oc.keyOn || oc.keyOff) {
                    writeSomething = true;
                    writeMask &= ~(1 << (4 + i));
                    oc.keyOff = false;
                }
                if (oc.hardReset && oc.keyOn) {
                    mustHardReset = true;
                    h.immWrite((extAddr | OP_OFFS[i]) + ADDR_SL_RR, 0x0f);
                    hardResetElapsed++;
                }
            }
            if (writeSomething) {
                if (csm().active) { // CSM
                    writeMask ^= 0xf0;
                }
                h.immWrite(0x28, writeMask);
            }
        }

        if (h.extMode && !h.noExtMacros) for (int i = 0; i < 4; i++) {
            OPNOpChannelStereo oc = opChan[i];
            if (oc.std.vol.had) {
                oc.outVol = h.scaleTL(oc.vol, Math.min(127, oc.std.vol.val));
                writeTL(i, ORDERED_OPS[i]);
            }

            if (h.arpStrat()) {
                oc.handleArp();
            } else if (oc.std.arp.had && !oc.rawFreq) {
                if (!oc.inPorta) {
                    oc.baseFreq = h.noteFnumBlock(parent().calcArp(oc.note, oc.std.arp.val), 11, block(i));
                }
                oc.freqChanged = true;
            }

            if (oc.std.pitch.had) {
                if (oc.std.pitch.mode != 0) {
                    oc.pitch2 += oc.std.pitch.val;
                    oc.pitch2 = Math.clamp(oc.pitch2, -1048576, 1048575);
                } else {
                    oc.pitch2 = oc.std.pitch.val;
                }
                oc.freqChanged = true;
            }

            // channel macros
            if (oc.std.alg.had) {
                e.state.alg = oc.std.alg.val & 0xff;
                writeFbAlg();
                // furnace's operators here are in register order, the volumes in channel order
                if (!parent().song.compatFlags.algMacroBehavior) for (int j = 0; j < 4; j++) writeTL(j, j);
            }
            if (i == 0 || h.fbAllOps) {
                if (oc.std.fb.had) {
                    e.state.fb = oc.std.fb.val & 0xff;
                    writeFbAlg();
                }
            }
            if (stereo) {
                if (oc.std.fms.had) {
                    e.state.fms = oc.std.fms.val;
                    writeLRAF(oc.pan);
                }
                if (oc.std.ams.had) {
                    e.state.ams = oc.std.ams.val;
                    writeLRAF(oc.pan);
                }
                if (oc.std.ex3.had) {
                    h.lfoValue = oc.std.ex3.val > 7 ? 0 : (8 | (oc.std.ex3.val & 7));
                    h.rWrite(0x22, h.lfoValue);
                }
                if (oc.std.panL.had) {
                    oc.pan = oc.std.panL.val & 3;
                    if (parent().song.compatFlags.sharedExtStat) {
                        for (int j = 0; j < 4; j++) {
                            if (i == j) continue;
                            opChan[j].pan = oc.pan;
                        }
                    }
                    writeLRAF(oc.pan);
                }
            }

            // param macros
            int o = ORDERED_OPS[i];
            int baseAddr = extAddr | OP_OFFS[o];
            DivInstrument.FM.Operator op = e.state.op[o];
            DivMacroInt.IntOp m = oc.std.op[o];
            if (m.am.had) {
                op.am = m.am.val & 0xff;
                h.rWrite(baseAddr + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
            }
            if (m.ar.had) {
                op.ar = m.ar.val & 0xff;
                h.rWrite(baseAddr + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
            }
            if (m.dr.had) {
                op.dr = m.dr.val & 0xff;
                h.rWrite(baseAddr + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
            }
            if (m.mult.had) {
                op.mult = m.mult.val & 0xff;
                h.rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
            }
            if (m.rr.had) {
                op.rr = m.rr.val & 0xff;
                h.rWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
            }
            if (m.sl.had) {
                op.sl = m.sl.val & 0xff;
                h.rWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
            }
            if (m.tl.had) {
                op.tl = m.tl.val & 0xff;
                if (isOpMuted[i]) {
                    h.rWrite(baseAddr + ADDR_TL, 127);
                } else {
                    h.rWrite(baseAddr + ADDR_TL, 127 - h.scaleTL(127 - op.tl, oc.outVol & 0x7f));
                }
            }
            if (m.rs.had) {
                op.rs = m.rs.val & 0xff;
                h.rWrite(baseAddr + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
            }
            if (m.dt.had) {
                op.dt = m.dt.val & 0xff;
                h.rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
            }
            if (m.d2r.had) {
                op.d2r = m.d2r.val & 0xff;
                h.rWrite(baseAddr + ADDR_DT2_D2R, op.d2r & 31);
            }
            if (m.ssg.had) {
                op.ssgEnv = m.ssg.val & 0xff;
                h.rWrite(baseAddr + ADDR_SSG, op.ssgEnv & 15);
            }
        }
    }

    /** the part of tick after the chip's: the operators' frequencies and key ons, and the CSM timer */
    void tickAfter() {
        DivEngine parent = parent();
        FMChannel e = ext();
        SharedChannel csm = csm();
        int shift = genesis ? 2 : 4;

        boolean writeNoteOn = false;
        int writeMask = 2;
        int hardResetMask = 0;
        if (h.extMode) for (int i = 0; i < 4; i++) {
            OPNOpChannelStereo oc = opChan[i];
            if (oc.freqChanged) {
                int arp = oc.fixedArp ? oc.baseNoteOverride : oc.arpOff;
                if (oc.rawFreq) {
                    oc.freq = (oc.baseFreq + oc.pitch2) & 0x3fff;
                } else if (parent.song.compatFlags.linearPitch != 0) {
                    oc.freq = parent.calcFreq(oc.baseFreq, oc.pitch, arp, oc.fixedArp, false, shift, oc.pitch2, h.clock(), h.fmFreqBase, 11, block(i));
                } else {
                    int fNum = parent.calcFreq(oc.baseFreq & 0x7ff, oc.pitch, arp, oc.fixedArp, false, shift, oc.pitch2, 1, 1);
                    int blk = (oc.baseFreq & 0xf800) >> 11;
                    if (fNum < 0) fNum = 0;
                    if (fNum > 2047) {
                        while (blk < 7) {
                            fNum >>= 1;
                            blk++;
                        }
                        if (fNum > 2047) fNum = 2047;
                    }
                    oc.freq = (blk << 11) | fNum;
                }
                if (!oc.rawFreq) {
                    if (oc.freq > 0x3fff) oc.freq = 0x3fff;
                }
                h.immWrite(OP_CHAN_OFFS_H[i], oc.freq >> 8);
                h.immWrite(OP_CHAN_OFFS_L[i], oc.freq & 0xff);
                // the other ports write an operator's frequency on every tick from its first note on
                if (genesis) oc.freqChanged = false;
            }
            writeMask |= (oc.mask && oc.active ? 1 : 0) << (4 + i);
            if (oc.keyOn) {
                writeNoteOn = true;
                if (oc.mask) {
                    writeMask |= 1 << (4 + i);
                    if (oc.hardReset) {
                        hardResetMask |= 1 << (4 + i);
                    }
                }
                if (!oc.hardReset) {
                    oc.keyOn = false;
                }
            }
        }

        if (h.extMode) {
            if (csm.freqChanged) {
                int wf;
                csm.freq = csm.calcFreq();
                if (csm.rawFreq) {
                    wf = csm.freq & 0x3ff;
                } else {
                    if (csm.freq < 1) csm.freq = 1;
                    if (csm.freq > 1024) csm.freq = 1024;
                    wf = 0x400 - csm.freq;
                }
                h.immWrite(0x24, wf >> 2);
                h.immWrite(0x25, wf & 3);
                csm.freqChanged = false;
            }

            if (csm.keyOff || csm.keyOn) {
                writeNoteOn = true;
                for (int i = 0; i < 4; i++) {
                    writeMask |= (opChan[i].active ? 1 : 0) << (4 + i);
                }
            }
        }

        if (writeNoteOn) {
            if (csm.active) { // CSM
                writeMask ^= 0xf0;
            }
            writeMask ^= hardResetMask;
            h.immWrite(0x28, writeMask);
            writeMask ^= hardResetMask;

            if (mustHardReset) {
                h.immWrite(0xfffffffe, (HARD_RESET_CYCLES - hardResetElapsed) * hardResetScale);
                for (int i = 0; i < 4; i++) {
                    if (opChan[i].keyOn && opChan[i].hardReset) {
                        // restore SL/RR
                        DivInstrument.FM.Operator op = e.state.op[i];
                        h.immWrite((extAddr | OP_OFFS[i]) + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                        opChan[i].keyOn = false;
                    }
                }
                h.immWrite(0x28, writeMask);
            }
        }

        if (h.extMode) {
            if (csm.keyOn) {
                h.immWrite(0x27, 0x81);
                csm.keyOn = false;
            }
            if (csm.keyOff) {
                h.immWrite(0x27, 0x40);
                csm.keyOff = false;
            }
        }
    }

    /** operator channel {@code ch} muted, after the chip has muted the extended channel or not */
    void mute(int ch) {
        if (!h.extMode) return;
        for (int i = 0; i < 4; i++) writeTL(i, ORDERED_OPS[i]);
        writeLRAF(opChan[ch].pan);
    }

    /** the operators' part of forceIns, after the chip's */
    void forceIns() {
        if (h.extMode) {
            for (int j = 0; j < 4; j++) writeTL(ORDERED_OPS[j], j);
            writeLRAF(h.lastExtChPan);
        }
        for (int i = 0; i < 4; i++) {
            opChan[i].insChanged = true;
            if (opChan[i].active) {
                opChan[i].keyOn = true;
                opChan[i].freqChanged = true;
            }
        }
        SharedChannel csm = csm();
        if (h.extMode && csm.active) { // CSM
            csm.insChanged = true;
            csm.freqChanged = true;
            csm.keyOn = true;
        }
        if (!h.extMode) {
            h.immWrite(0x27, 0x00);
        }
    }

    /** after the chip's reset */
    void reset() {
        DivEngine parent = parent();
        for (int i = 0; i < 4; i++) {
            opChan[i] = new OPNOpChannelStereo(parent.song.compatFlags.linearPitch != 0);
            opChan[i].std.setEngine(parent);
            opChan[i].vol = 127;
            opChan[i].outVol = 127;
        }
        h.lastExtChPan = 3;
        // channel 3 mode
        h.immWrite(0x27, 0x40);
        h.extMode = true;
    }

    void notifyInsChange(int ins) {
        for (int i = 0; i < 4; i++) {
            if (opChan[i].ins == ins) {
                opChan[i].insChanged = true;
            }
        }
    }

    void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) {
            opChan[i].std.notifyInsDeletion(ins);
        }
    }

    /** getPan of an operator channel */
    int getPan() {
        return ((h.lastExtChPan & 2) << 7) | (h.lastExtChPan & 1);
    }
}
