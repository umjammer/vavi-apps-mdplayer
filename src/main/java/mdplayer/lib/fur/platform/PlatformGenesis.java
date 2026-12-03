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

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * YM2612 / YM3438 / YMF276 (port of platform/genesis.cpp).
 * <p>
 * The DAC of channel 6 is not written sample by sample: a VGM export without "direct stream"
 * plays it as a DAC stream, which the {@code 0xffff00xx} writes start and stop.
 */
public class PlatformGenesis extends PlatformOPN {

    protected static final int[] CHAN_OFFS = {0x00, 0x01, 0x02, 0x100, 0x101, 0x102};

    protected static final int[] KON_OFFS = {0, 1, 2, 4, 5, 6};

    public static class Channel extends FMChannelStereo {
        public boolean dacMode;
        public int dacPeriod;
        public int dacRate;
        public int dacPos;
        public int dacSample = -1;
        public boolean dacDirection;
        public boolean setPos;

        public Channel(boolean linear) {
            super(linear);
        }
    }

    protected final Channel[] chan = new Channel[10];
    protected final boolean[] isMuted = new boolean[10];

    protected boolean extMode, softPCM, noExtMacros, sharedExtBlock, msw;
    protected int chipType;
    protected int interruptSimCycles;

    public PlatformGenesis() {
        super(2, 6, 6, 6, 6, 9437184.0, 72, 32, false, 7);
    }

    protected PlatformGenesis(boolean extSys, int csmChan) {
        super(2, extSys ? 9 : 6, extSys ? 9 : 6, extSys ? 9 : 6, extSys ? 9 : 6, 9437184.0, 72, 32, extSys, csmChan);
    }

    public void setSoftPCM(boolean value) {
        softPCM = value;
    }

    public int getChipType() {
        return chipType;
    }

    /** IS_REALLY_MUTED */
    protected boolean isReallyMuted(int x) {
        return isMuted[x] && (x < 5 || !softPCM || (isMuted[5] && isMuted[6]));
    }

    /** the TL of operator j of channel i, from its volume */
    protected void writeTL(int i, int j) {
        int baseAddr = CHAN_OFFS[i] | OP_OFFS[j];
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

    protected void writeLRAF(int i) {
        rWrite(CHAN_OFFS[i] + ADDR_LRAF, (isReallyMuted(i) ? 0 : (chan[i].pan << 6)) | (chan[i].state.fms & 7) | ((chan[i].state.ams & 3) << 4));
    }

    protected void writeFbAlg(int i) {
        rWrite(CHAN_OFFS[i] + ADDR_FB_ALG, (chan[i].state.alg & 7) | (chan[i].state.fb << 3));
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < (softPCM ? 7 : 6); i++) {
            if (i == 2 && extMode) continue;
            Channel c = chan[i];
            c.std.next();

            if (c.std.vol.had) {
                int inVol = c.std.vol.val;
                if (c.dacMode && inVol > 0) {
                    inVol += 63;
                }
                c.outVol = volScaleLogBroken(c.vol, Math.min(127, inVol), 127);
                if (i < 6) for (int j = 0; j < 4; j++) writeTL(i, j);
            }

            if (i >= 5 && c.dacMode) {
                if (newArpStrat()) {
                    c.handleArp();
                } else if (c.std.arp.had && !c.rawFreq) {
                    if (!c.inPorta) {
                        c.baseFreq = (int) parent.calcBaseFreq(1, 1, parent.calcArp(c.note, c.std.arp.val), false);
                    }
                    c.freqChanged = true;
                }
            } else {
                if (newArpStrat()) {
                    c.handleArp();
                } else if (c.std.arp.had && !c.rawFreq) {
                    if (!c.inPorta) {
                        c.baseFreq = noteFnumBlock(parent.calcArp(c.note, c.std.arp.val), 11, c.state.block);
                    }
                    c.freqChanged = true;
                }
            }

            if (i >= 5 && c.dacMode) {
                if (c.std.panL.had) {
                    chan[5].pan &= 1;
                    chan[5].pan |= c.std.panL.val != 0 ? 2 : 0;
                }
                if (c.std.panR.had) {
                    chan[5].pan &= 2;
                    chan[5].pan |= c.std.panR.val != 0 ? 1 : 0;
                }
                if (c.std.panL.had || c.std.panR.had) {
                    rWrite(CHAN_OFFS[5] + ADDR_LRAF, (isReallyMuted(i) ? 0 : (chan[5].pan << 6)) | (chan[5].state.fms & 7) | ((chan[5].state.ams & 3) << 4));
                }
            } else {
                if (c.std.panL.had) {
                    c.pan = c.std.panL.val & 3;
                    if (i < 6) writeLRAF(i);
                }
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

            if (i >= 5 && c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.dacMode) {
                    c.dacPos = 0;
                }
            }

            if (i >= 6) continue;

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
            if (c.std.fms.had) {
                c.state.fms = c.std.fms.val & 0xff;
                writeLRAF(i);
            }
            if (c.std.ams.had) {
                c.state.ams = c.std.ams.val & 0xff;
                writeLRAF(i);
            }
            if (c.std.ex3.had) {
                lfoValue = (c.std.ex3.val > 7) ? 0 : (8 | (c.std.ex3.val & 7));
                rWrite(0x22, lfoValue);
            }
            if (c.std.ex4.had && c.active) {
                c.opMask = c.std.ex4.val & 15;
                c.opMaskChanged = true;
            }
            for (int j = 0; j < 4; j++) {
                int baseAddr = CHAN_OFFS[i] | OP_OFFS[j];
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

        for (int i = 0; i < 512; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                if (i == 0x2b && pendingWrites[i] != 0 && !parent.song.compatFlags.brokenDACMode) {
                    if (chan[5].keyOn) chan[5].keyOn = false;
                    chan[5].keyOff = true;
                }
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }

        tickFreqs();
    }

    /** the key offs, frequencies and key ons at the end of a tick, with the hard resets */
    protected void tickFreqs() {
        int hardResetElapsed = 0;
        boolean mustHardReset = false;

        for (int i = 0; i < 6; i++) {
            if (i == 2 && extMode) continue;
            if (chan[i].keyOn || chan[i].keyOff) {
                immWrite(0x28, KON_OFFS[i]);
                if (chan[i].hardReset && chan[i].keyOn) {
                    mustHardReset = true;
                    for (int j = 0; j < 4; j++) {
                        int baseAddr = CHAN_OFFS[i] | OP_OFFS[j];
                        immWrite(baseAddr + ADDR_SL_RR, 0x0f);
                        hardResetElapsed++;
                    }
                }
                chan[i].keyOff = false;
            }
        }

        for (int i = 0; i < csmChan && i < chan.length; i++) {
            if (i == 2 && extMode) continue;
            Channel c = chan[i];
            if (c.freqChanged) {
                if (c.rawFreq) {
                    c.freq = (c.baseFreq + c.pitch) & 0x3fff;
                } else if (parent.song.compatFlags.linearPitch != 0) {
                    c.freq = parent.calcFreq(c.baseFreq, c.pitch, c.fixedArp ? c.baseNoteOverride : c.arpOff, c.fixedArp, false, 2, c.pitch2, chipClock, fmFreqBase, 11, c.state.block);
                } else {
                    int fNum = parent.calcFreq(c.baseFreq & 0x7ff, c.pitch, c.fixedArp ? c.baseNoteOverride : c.arpOff, c.fixedArp, false, 2, c.pitch2, chipClock, fmFreqBase, 11, 0);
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
                if (i < 6) {
                    immWrite(CHAN_OFFS[i] + ADDR_FREQH, c.freq >> 8);
                    immWrite(CHAN_OFFS[i] + ADDR_FREQ, c.freq & 0xff);
                    hardResetElapsed += 2;
                }
                if (c.dacMode) {
                    double off = 1.0;
                    if (c.dacSample >= 0 && c.dacSample < parent.song.sample.size()) {
                        DivSample s = parent.getSample(c.dacSample);
                        if (s.centerRate < 1) {
                            off = 1.0;
                        } else {
                            off = s.centerRate / parent.getCenterRate();
                        }
                    }
                    if (c.rawFreq) {
                        c.freq = c.baseFreq;
                        c.dacRate = c.freq;
                    } else {
                        c.freq = parent.calcFreq(c.baseFreq, c.pitch, c.fixedArp ? c.baseNoteOverride : c.arpOff, c.fixedArp, false, 2, c.pitch2, 1, 1);
                        c.dacRate = (int) (c.freq * off);
                    }
                    if (c.dacRate < 1) c.dacRate = 1;
                    if (dumpWrites && !isMuted[i]) addWrite(0xffff0001, c.dacRate);
                }
                c.freqChanged = false;
            }
            if ((c.keyOn || c.opMaskChanged) && !c.hardReset) {
                if (i < 6) {
                    immWrite(0x28, (c.opMask << 4) | KON_OFFS[i]);
                    hardResetElapsed++;
                }
                c.opMaskChanged = false;
                c.keyOn = false;
            }
        }

        if (mustHardReset) {
            immWrite(0xfffffffe, HARD_RESET_CYCLES - hardResetElapsed);
            for (int i = 0; i < csmChan && i < chan.length; i++) {
                if (i == 2 && extMode) continue;
                Channel c = chan[i];
                if ((c.keyOn || c.opMaskChanged) && c.hardReset) {
                    if (i < 6) {
                        for (int j = 0; j < 4; j++) {
                            int baseAddr = CHAN_OFFS[i] | OP_OFFS[j];
                            DivInstrument.FM.Operator op = c.state.op[j];
                            immWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                        }
                        immWrite(0x28, (c.opMask << 4) | KON_OFFS[i]);
                    }
                    c.opMaskChanged = false;
                    c.keyOn = false;
                }
            }
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        if (ch > 6) return;
        if (ch < 6) {
            if (ch == 5) immWrite(0x2a, 0x80);
            for (int j = 0; j < 4; j++) writeTL(ch, j);
        } else {
            ch--;
        }
        writeLRAF(ch);
    }

    protected void commitState(int ch, DivInstrument ins) {
        Channel c = chan[ch];
        if (c.insChanged) {
            c.state.copyFrom(ins.fm);
            c.opMask = (c.state.op[0].enable ? 1 : 0)
                    | (c.state.op[2].enable ? 2 : 0)
                    | (c.state.op[1].enable ? 4 : 0)
                    | (c.state.op[3].enable ? 8 : 0);
        }

        for (int i = 0; i < 4; i++) {
            int baseAddr = CHAN_OFFS[ch] | OP_OFFS[i];
            DivInstrument.FM.Operator op = c.state.op[i];
            if (isMuted[ch] || !op.enable) {
                rWrite(baseAddr + ADDR_TL, 127);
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

    /** an operator command with -1 meaning all four */
    private interface OpSet {
        void set(DivInstrument.FM.Operator op, int baseAddr);
    }

    private void forOps(DivCommand c, OpSet s) {
        if (c.chan >= 6) return;
        if (c.value < 0) {
            for (int i = 0; i < 4; i++) {
                s.set(chan[c.chan].state.op[i], CHAN_OFFS[c.chan] | OP_OFFS[i]);
            }
        } else if (c.value < 4) {
            int o = ORDERED_OPS[c.value];
            s.set(chan[c.chan].state.op[o], CHAN_OFFS[c.chan] | OP_OFFS[o]);
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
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
                if (c.chan >= 5) {
                    if (ins.type == DivInstrument.INS_AMIGA) {
                        ch.dacMode = true;
                        rWrite(0x2b, 1 << 7);
                    } else {
                        ch.dacMode = false;
                        rWrite(0x2b, 0);
                        ch.sampleNote = NOTE_NULL;
                        ch.sampleNoteDelta = 0;
                    }
                }
                if (c.chan >= 5 && ch.dacMode) {
                    int value = c.value;
                    if (value != NOTE_NULL) {
                        ch.dacSample = ins.amiga.getSample(value);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    } else if (ch.sampleNote != NOTE_NULL) {
                        ch.dacSample = ins.amiga.getSample(ch.sampleNote);
                        value = ins.amiga.getFreq(ch.sampleNote);
                    }
                    if (ch.dacSample < 0 || ch.dacSample >= parent.song.sample.size()) {
                        ch.dacSample = -1;
                        if (dumpWrites && !isMuted[c.chan]) addWrite(0xffff0002, 0);
                        break;
                    } else {
                        rWrite(0x2b, 1 << 7);
                        if (dumpWrites && !isMuted[c.chan]) {
                            addWrite(0xffff0000, ch.dacSample);
                            addWrite(0xffff0003, ch.dacDirection ? 1 : 0);
                        }
                    }
                    if (ch.setPos) {
                        ch.setPos = false;
                    } else {
                        ch.dacPos = 0;
                    }
                    ch.dacPeriod = 0;
                    if (value != NOTE_NULL) {
                        ch.baseFreq = (int) parent.calcBaseFreq(1, 1, value, false);
                        ch.portaPause = false;
                        ch.note = value;
                        ch.freqChanged = true;
                    }
                    ch.macroInit(ins);
                    if (!ch.std.vol.will) {
                        ch.outVol = ch.vol;
                    }
                    ch.active = true;
                    break;
                }
                if (c.chan >= 6) break;

                ch.macroInit(ins);
                if (!ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }

                commitState(c.chan, ins);
                ch.insChanged = false;

                if (c.value != NOTE_NULL) {
                    ch.baseFreq = noteFnumBlock(c.value, 11, ch.state.block);
                    ch.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                    ch.portaPause = false;
                    ch.note = c.value;
                    ch.freqChanged = true;
                }
                ch.keyOn = true;
                ch.active = true;
                break;
            }
            case NOTE_OFF:
                if (c.chan >= 5 && c.chan < csmChan) {
                    ch.dacSample = -1;
                    if (dumpWrites && !isMuted[c.chan]) addWrite(0xffff0002, 0);
                    if (parent.song.compatFlags.brokenDACMode) {
                        rWrite(0x2b, 0);
                        if (ch.dacMode) break;
                    }
                }
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                break;
            case NOTE_OFF_ENV:
                if (c.chan >= 5) {
                    ch.dacSample = -1;
                    if (dumpWrites && !isMuted[c.chan]) addWrite(0xffff0002, 0);
                }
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
                if (c.chan >= 6) break;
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
            case PANNING: {
                int cc = Math.min(c.chan, 5);
                if (c.value == 0 && c.value2 == 0) {
                    chan[cc].pan = 3;
                } else {
                    chan[cc].pan = (c.value2 > 0 ? 1 : 0) | ((c.value > 0 ? 1 : 0) << 1);
                }
                writeLRAF(cc);
                break;
            }
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                if (parent.song.compatFlags.linearPitch != 0) {
                    int destFreq = (c.value2 + ch.sampleNoteDelta) << 7;
                    return slide(ch, destFreq, c.value);
                }
                if (c.chan == csmChan) {
                    return slide(ch, ch.calcBaseFreq(c.value2), c.value);
                }
                if (c.chan >= 5 && ch.dacMode) {
                    int destFreq = (int) parent.calcBaseFreq(1, 1, c.value2 + ch.sampleNoteDelta, false);
                    return slide(ch, destFreq, c.value * 16);
                }
                return pleaseHelpMe(porta(ch), c, ch.state.block);
            }
            case SAMPLE_MODE: {
                int cc = Math.max(c.chan, 5);
                chan[cc].dacMode = c.value != 0;
                rWrite(0x2b, c.value << 7);
                break;
            }
            case SAMPLE_DIR: {
                int cc = Math.max(c.chan, 5);
                chan[cc].dacDirection = c.value != 0;
                if (dumpWrites && !isMuted[cc]) addWrite(0xffff0003, chan[cc].dacDirection ? 1 : 0);
                break;
            }
            case SAMPLE_POS: {
                int cc = Math.max(c.chan, 5);
                chan[cc].dacPos = c.value;
                chan[cc].setPos = true;
                if (dumpWrites && !isMuted[cc]) addWrite(0xffff0005, chan[cc].dacPos);
                break;
            }
            case LEGATO:
                if (c.chan == csmChan) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                } else if (c.chan >= 5 && ch.dacMode) {
                    ch.baseFreq = (int) parent.calcBaseFreq(1, 1, c.value + ch.sampleNoteDelta, false);
                } else {
                    if (ch.insChanged) {
                        DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_FM);
                        commitState(c.chan, ins);
                        ch.insChanged = false;
                    }
                    ch.baseFreq = noteFnumBlock(c.value, 11, ch.state.block);
                    ch.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                }
                ch.note = c.value;
                ch.freqChanged = true;
                break;
            case FM_EXTCH:
                if (extSys) {
                    if (extMode == (c.value != 0)) break;
                    extMode = c.value != 0;
                    immWrite(0x27, extMode ? 0x40 : 0);
                }
                break;
            case FM_LFO:
                if (c.chan >= 6) break;
                lfoValue = (c.value & 7) | ((c.value >> 4) << 3);
                rWrite(0x22, lfoValue);
                break;
            case FM_ALG:
                if (c.chan >= 6) break;
                ch.state.alg = c.value & 7;
                writeFbAlg(c.chan);
                for (int i = 0; i < 4; i++) writeTL(c.chan, i);
                break;
            case FM_FB:
                if (c.chan >= 6) break;
                ch.state.fb = c.value & 7;
                writeFbAlg(c.chan);
                break;
            case FM_FMS:
                if (c.chan >= 6) break;
                ch.state.fms = c.value & 7;
                writeLRAF(c.chan);
                break;
            case FM_AMS:
                if (c.chan >= 6) break;
                ch.state.ams = c.value & 3;
                writeLRAF(c.chan);
                break;
            case FM_MULT: {
                if (c.chan >= 6) break;
                int o = ORDERED_OPS[c.value & 3];
                int baseAddr = CHAN_OFFS[c.chan] | OP_OFFS[o];
                DivInstrument.FM.Operator op = ch.state.op[o];
                op.mult = c.value2 & 15;
                rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                break;
            }
            case FM_TL: {
                if (c.chan >= 6) break;
                int o = ORDERED_OPS[c.value & 3];
                int baseAddr = CHAN_OFFS[c.chan] | OP_OFFS[o];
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
                // furnace sets all four from c.value, not c.value2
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
                            ch.opMask |= (1 << ((c.value >> 4) - 1));
                        }
                    }
                    default -> ch.opMask = c.value & 15;
                }
                if (ch.active) {
                    ch.opMaskChanged = true;
                }
                break;
            case FM_HARD_RESET:
                if (c.chan >= 6) break;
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

    /** a plain portamento towards destFreq */
    protected static int slide(SharedChannel ch, int destFreq, int speed) {
        boolean return2 = false;
        if (destFreq > ch.baseFreq) {
            ch.baseFreq += speed;
            if (ch.baseFreq >= destFreq) {
                ch.baseFreq = destFreq;
                return2 = true;
            }
        } else {
            ch.baseFreq -= speed;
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
    public void forceIns() {
        for (int i = 0; i < 6; i++) {
            Channel c = chan[i];
            for (int j = 0; j < 4; j++) {
                int baseAddr = CHAN_OFFS[i] | OP_OFFS[j];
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
                int dr = c.state.op[3].dr, sl = c.state.op[3].sl, d2r = c.state.op[3].d2r;
                int[] ops = switch (c.state.alg & 7) {
                    case 4 -> new int[] {2};
                    case 5, 6 -> new int[] {2, 1};
                    case 7 -> new int[] {2, 1, 3};
                    default -> new int[0];
                };
                for (int x : ops) {
                    if (c.state.op[x].dr < dr) dr = c.state.op[x].dr;
                    if (c.state.op[x].sl < sl) sl = c.state.op[x].sl;
                    if (c.state.op[x].d2r < d2r) d2r = c.state.op[x].d2r;
                }
                boolean sustained = dr < 2 || (sl < 15 && d2r < 2);
                if ((i < 5 || !c.dacMode) && sustained) {
                    c.keyOn = true;
                    c.freqChanged = true;
                }
            }
        }
        immWrite(0x2b, 0x00);
        if (chan[5].dacMode) {
            chan[5].dacSample = -1;
            chan[6].dacSample = -1;
        }
        immWrite(0x22, lfoValue);
        flushFirst = true;
    }

    @Override
    public SharedChannel getChanState(int ch) {
        return chan[ch];
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        return chan[ch].std;
    }

    @Override
    public int getPan(int ch) {
        if (ch > 5) ch = 5;
        return ((chan[ch].pan & 2) << 7) | (chan[ch].pan & 1);
    }

    @Override
    public int mapVelocity(int ch, float vel) {
        if (ch == csmChan) return super.mapVelocity(ch, vel);
        if (ch > 5) return super.mapVelocity(5, vel);
        return super.mapVelocity(ch, vel);
    }

    @Override
    public float getPostAmp() {
        return 2.0f;
    }

    protected void softReset() {
        for (int i = 0; i < 3; i++) {
            immWrite(0x80 + i, 0xff);
            immWrite(0x84 + i, 0xff);
            immWrite(0x88 + i, 0xff);
            immWrite(0x8c + i, 0xff);
        }
        for (int i = 0; i < 3; i++) {
            immWrite(0x28, i);
        }
        for (int i = 0; i < 3; i++) {
            immWrite(0x180 + i, 0xff);
            immWrite(0x184 + i, 0xff);
            immWrite(0x188 + i, 0xff);
            immWrite(0x18c + i, 0xff);
        }
        for (int i = 0; i < 3; i++) {
            immWrite(0x28, 4 + i);
        }
        immWrite(0x2b, 0);
    }

    @Override
    public void reset() {
        if (dumpWrites) {
            softReset();
        }
        for (int i = 0; i < 10; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            if (i == csmChan) chan[i].pitchTable = csmPitchTable;
            chan[i].std.setEngine(parent);
            chan[i].vol = 0x7f;
            chan[i].outVol = 0x7f;
        }
        clearPending();

        lfoValue = 8;
        extMode = false;
        flushFirst = false;

        if (softPCM) {
            chan[5].dacMode = true;
            chan[6].dacMode = true;
        }

        if (dumpWrites) addWrite(0xffff0003, 0);

        immWrite(0x22, lfoValue);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return ch > 5;
    }

    @Override
    public boolean keyOffAffectsPorta(int ch) {
        return ch > 5;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 10; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 10; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        csmPitchTable.init(parent.song.tuning, chipClock, fmDivBase, 0x400, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        if (ch == csmChan) return 0x3ff;
        if (ch >= 5) return 0x3ffff;
        return 0x3fff;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    @Override
    public int getPortaFloor(int ch) {
        return 60;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 1 -> (int) (COLOR_PAL * 12.0 / 7.0);
            case 2 -> 8000000;
            case 3 -> (int) (COLOR_NTSC * 12.0 / 7.0);
            case 4 -> (int) (COLOR_NTSC * 9.0 / 4.0);
            default -> (int) (COLOR_NTSC * 15.0 / 7.0);
        };
        if (flags.has("chipType")) {
            chipType = flags.getInt("chipType", 1);
        } else if (flags.has("ladderEffect")) {
            chipType = flags.getBool("ladderEffect", false) ? 1 : 0;
        } else {
            chipType = 1;
        }
        noExtMacros = flags.getBool("noExtMacros", false);
        sharedExtBlock = flags.getBool("sharedExtBlock", false);
        fbAllOps = flags.getBool("fbAllOps", false);
        msw = flags.getBool("msw", false);
        interruptSimCycles = flags.getInt("interruptSimCycles", 0);
        checkCustomClock(flags);
        rate = chipClock / 36;
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        chipType = 0;
        skipRegisterWrites = false;
        flushFirst = false;
        for (int i = 0; i < 10; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 10;
    }
}
