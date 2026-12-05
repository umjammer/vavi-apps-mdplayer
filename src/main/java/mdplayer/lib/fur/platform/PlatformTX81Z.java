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
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * Yamaha YM2414 (OPZ), as in the TX81Z (port of platform/tx81z.cpp, register dump only).
 * <p>
 * the OPZ is an OPM with more registers: some live at an address shared with an OPM register and are
 * told apart by a bit of the data. those are pended at 0x100 (waveform/fine) and 0x120 (EG shift/reverb).
 */
public class PlatformTX81Z extends PlatformFMBase {

    private static final int ADDR_MULT_DT = 0x40;
    private static final int ADDR_TL = 0x60;
    private static final int ADDR_RS_AR = 0x80;
    private static final int ADDR_AM_DR = 0xa0;
    private static final int ADDR_DT2_D2R = 0xc0;
    private static final int ADDR_SL_RR = 0xe0;
    private static final int ADDR_FMS_AMS = 0x38;
    private static final int ADDR_LR_FB_ALG = 0x20;
    /** actually 0x40 but the upper bit of data selects address */
    private static final int ADDR_WS_FINE = 0x100;
    /** actually 0xc0 but bit 5 of data selects address */
    private static final int ADDR_EGS_REV = 0x120;

    private static final int[] OP_OFFS = {0x00, 0x08, 0x10, 0x18};

    private static final int[] NOTE_MAP = {0, 1, 2, 4, 5, 6, 8, 9, 10, 12, 13, 14};

    static class OpState {
        int baseNoteOverride;
        boolean fixedArp;
        int arpOff;
        int pitch2;
        boolean hasOpArp;
        boolean hasOpPitch;
    }

    static class Channel extends FMChannel {
        int chVolL = 1, chVolR = 1;
        int tlRamp;
        final OpState[] opsState = new OpState[4];

        Channel(boolean linear) {
            super(linear);
            clearOpsState();
        }

        void clearOpsState() {
            for (int i = 0; i < 4; i++) opsState[i] = new OpState();
        }

        boolean handleArpFmOp(int offset, int o) {
            DivMacroInt.IntOp m = std.op[o];
            if (m.ssg.had) {
                opsState[o].hasOpArp = true;
                if (m.ssg.val < 0) {
                    if ((m.ssg.val & 0x40000000) == 0) {
                        opsState[o].baseNoteOverride = (m.ssg.val | 0x40000000) + offset;
                        opsState[o].fixedArp = true;
                    } else {
                        opsState[o].arpOff = m.ssg.val;
                        opsState[o].fixedArp = false;
                    }
                } else {
                    if ((m.ssg.val & 0x40000000) != 0) {
                        opsState[o].baseNoteOverride = (m.ssg.val & ~0x40000000) + offset;
                        opsState[o].fixedArp = true;
                    } else {
                        opsState[o].arpOff = m.ssg.val;
                        opsState[o].fixedArp = false;
                    }
                }
                return true;
            } else {
                opsState[o].hasOpArp = false;
                return false;
            }
        }

        boolean handlePitchFmOp(int o) {
            DivMacroInt.IntOp m = std.op[o];
            if (m.sus.had) {
                opsState[o].hasOpPitch = true;
                if (m.sus.mode != 0) {
                    opsState[o].pitch2 += m.sus.val;
                    opsState[o].pitch2 = Math.clamp(opsState[o].pitch2, -131071, 131071);
                } else {
                    opsState[o].pitch2 = m.sus.val;
                }
                return true;
            } else {
                opsState[o].hasOpPitch = false;
                return false;
            }
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private int baseFreqOff;
    private int amDepth, pmDepth, amDepth2, pmDepth2;
    private int lfoValue, lfoValue2, lfoShape, lfoShape2, lfoValue3, lfoValue4;
    private boolean brokenPitch;

    private static int hScale(int note) {
        return ((note / 12) << 4) + NOTE_MAP[note % 12];
    }

    /** NOTE_LINEAR */
    private static int noteLinear(int x) {
        return (x & NOTE_RAW_FLAG) != 0 ? x & ~NOTE_RAW_FLAG : x << 7;
    }

    /** OFFSET_LINEAR */
    private double offsetLinear() {
        return baseFreqOff + (Math.log(parent.song.tuning / 440.0) / Math.log(2) - 5) * 12.0 * 128.0;
    }

    private static int toFreq(int freq) {
        int block = 0;
        while (freq > 0xff) {
            freq >>= 1;
            block++;
        }
        if (block > 7) return 0x7ff;
        return ((block & 7) << 8) | (freq & 0xff);
    }

    private void writeTL(int i, int j) {
        int baseAddr = i | OP_OFFS[j];
        DivInstrument.FM.Operator op = chan[i].state.op[j];
        int ksr = op.ksr != 0 ? 128 : 0;
        if (isMuted[i] || !op.enable) {
            rWrite(baseAddr + ADDR_TL, 127 | ksr);
        } else if (kvs(chan[i].state, j)) {
            rWrite(baseAddr + ADDR_TL, (127 - volScaleLogBroken(127 - op.tl, chan[i].outVol & 0x7f, 127)) | ksr);
        } else {
            rWrite(baseAddr + ADDR_TL, op.tl | ksr);
        }
    }

    private void writeLrFbAlg(int i) {
        Channel c = chan[i];
        rWrite(i + ADDR_LR_FB_ALG, (c.state.alg & 7) | (c.state.fb << 3) | (c.chVolR << 7));
    }

    private void writeFmsAms(int i) {
        DivInstrument.FM s = chan[i].state;
        rWrite(i + ADDR_FMS_AMS, ((s.fms & 7) << 4) | (s.ams & 3) | (s.fmsLFO ? 0x80 : 0) | (s.amsLFO ? 0x04 : 0) | (s.tremLFO ? 0x08 : 0));
    }

    private void writeMultDt(int a, DivInstrument.FM.Operator op) {
        rWrite(a + ADDR_MULT_DT, (op.mult & 15) | ((op.egt != 0 ? (op.dt & 7) : DT_TABLE[op.dt & 7]) << 4));
    }

    private void writeRsAr(int a, DivInstrument.FM.Operator op) {
        rWrite(a + ADDR_RS_AR, (op.ar & 31) | (op.egt << 5) | (op.rs << 6));
    }

    private void writeAmDr(int a, DivInstrument.FM.Operator op) {
        rWrite(a + ADDR_AM_DR, (op.dr & 31) | ((op.ssgEnv & 3) << 5) | (op.am << 7));
    }

    private void writeDt2D2r(int a, DivInstrument.FM.Operator op) {
        rWrite(a + ADDR_DT2_D2R, (op.d2r & 31) | (op.dt2 << 6));
    }

    private void writeSlRr(int a, DivInstrument.FM.Operator op) {
        rWrite(a + ADDR_SL_RR, Math.clamp(op.rr, 1, 15) | (op.sl << 4));
    }

    private void writeWsFine(int a, DivInstrument.FM.Operator op) {
        rWrite(a + ADDR_WS_FINE, (op.dvb & 15) | (op.ws << 4));
    }

    private void writeEgsRev(int a, DivInstrument.FM.Operator op) {
        rWrite(a + ADDR_EGS_REV, (op.dam & 7) | (op.ksl << 6));
    }

    private void writeLfoShape() {
        immWrite(0x1b, lfoShape | (lfoShape2 << 2));
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            c.std.next();

            if (c.std.vol.had) {
                c.outVol = volScaleLogBroken(c.vol, Math.min(127, c.std.vol.val), 127);
                for (int j = 0; j < 4; j++) writeTL(i, j);
            }

            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = noteLinear(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }

            if (c.std.duty.had) {
                if (c.std.duty.val > 0) {
                    rWrite(0x0f, 0x80 | (c.std.duty.val - 1));
                } else {
                    rWrite(0x0f, 0);
                }
            }

            if (c.std.wave.had) {
                lfoShape = c.std.wave.val & 3;
                writeLfoShape();
            }

            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val * (brokenPitch ? 2 : 1);
                    c.pitch2 = Math.clamp(c.pitch2, -32768, 32767);
                } else {
                    c.pitch2 = c.std.pitch.val * (brokenPitch ? 2 : 1);
                }
                c.freqChanged = true;
            }

            if (c.std.panL.had) {
                c.chVolL = (c.std.panL.val & 2) >> 1;
                c.chVolR = c.std.panL.val & 1;
                c.freqChanged = true;
                writeLrFbAlg(i);
            }

            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.keyOn = true;
                }
            }

            if (c.std.ex1.had) {
                amDepth = c.std.ex1.val & 0xff;
                immWrite(0x19, amDepth);
            }
            if (c.std.ex2.had) {
                pmDepth = c.std.ex2.val & 0xff;
                immWrite(0x19, 0x80 | pmDepth);
            }
            if (c.std.ex3.had) {
                lfoValue = c.std.ex3.val & 0xff;
                immWrite(0x18, lfoValue);
            }
            if (c.std.ex5.had) {
                amDepth2 = c.std.ex5.val & 0xff;
                immWrite(0x17, amDepth2);
            }
            if (c.std.ex6.had) {
                pmDepth2 = c.std.ex6.val & 0xff;
                immWrite(0x17, 0x80 | pmDepth2);
            }
            if (c.std.ex7.had) {
                lfoValue2 = c.std.ex7.val & 0xff;
                immWrite(0x16, lfoValue2);
            }
            if (c.std.ex8.had) {
                lfoShape2 = c.std.ex8.val & 3;
                writeLfoShape();
            }

            if (c.std.alg.had) {
                c.state.alg = c.std.alg.val & 0xff;
                writeLrFbAlg(i);
                if (!parent.song.compatFlags.algMacroBehavior) for (int j = 0; j < 4; j++) writeTL(i, j);
            }
            if (c.std.fb.had) {
                c.state.fb = c.std.fb.val & 0xff;
                writeLrFbAlg(i);
            }
            if (c.std.fms.had) {
                c.state.fms = c.std.fms.val & 0xff;
                writeFmsAms(i);
            }
            if (c.std.ams.had) {
                c.state.ams = c.std.ams.val & 0xff;
                writeFmsAms(i);
            }
            if (c.std.ex4.had && c.active) {
                c.opMask = c.std.ex4.val & 15;
                c.opMaskChanged = true;
            }
            for (int j = 0; j < 4; j++) {
                int baseAddr = i | OP_OFFS[j];
                DivInstrument.FM.Operator op = c.state.op[j];
                DivMacroInt.IntOp m = c.std.op[j];
                if (m.am.had) {
                    op.am = m.am.val & 0xff;
                    writeAmDr(baseAddr, op);
                }
                if (m.ar.had) {
                    op.ar = m.ar.val & 0xff;
                    writeRsAr(baseAddr, op);
                }
                if (m.dr.had) {
                    op.dr = m.dr.val & 0xff;
                    writeAmDr(baseAddr, op);
                }
                if (m.mult.had) {
                    op.mult = m.mult.val & 0xff;
                    writeMultDt(baseAddr, op);
                }
                if (m.rr.had) {
                    op.rr = m.rr.val & 0xff;
                    writeSlRr(baseAddr, op);
                }
                if (m.sl.had) {
                    op.sl = m.sl.val & 0xff;
                    writeSlRr(baseAddr, op);
                }
                if (m.tl.had) {
                    op.tl = m.tl.val & 0xff;
                    writeTL(i, j);
                }
                if (m.rs.had) {
                    op.rs = m.rs.val & 0xff;
                    writeRsAr(baseAddr, op);
                }
                if (m.dt.had) {
                    op.dt = m.dt.val & 0xff;
                    writeMultDt(baseAddr, op);
                }
                if (m.d2r.had) {
                    op.d2r = m.d2r.val & 0xff;
                    writeDt2D2r(baseAddr, op);
                }
                if (m.dt2.had) {
                    op.dt2 = m.dt2.val & 0xff;
                    writeDt2D2r(baseAddr, op);
                }
                // fixed pitch
                if (parent.song.compatFlags.linearPitch != 0) {
                    boolean freqChangeOp = false;
                    if (op.egt != 0) {
                        if (op.sus != 0) {
                            // arp and pitch macros (both evaluated, as furnace does)
                            boolean a = c.handleArpFmOp(60, j);
                            boolean p = c.handlePitchFmOp(j);
                            freqChangeOp = a || p;
                        } else {
                            if (m.ssg.had) { // block and f-num macros
                                op.dt = m.ssg.val & 7;
                                writeMultDt(baseAddr, op);
                            }
                            if (m.sus.had) {
                                op.mult = (m.sus.val & 0xff) >> 4;
                                op.dvb = m.sus.val & 0xf;
                                writeMultDt(baseAddr, op);
                                writeWsFine(baseAddr, op);
                            }
                        }
                    }
                    if (freqChangeOp) {
                        OpState os = c.opsState[j];
                        int arp = c.fixedArp ? c.baseNoteOverride : c.arpOff;
                        int pitch2 = c.pitch2;
                        boolean fixedArp = c.fixedArp;
                        if (os.hasOpArp) {
                            arp = os.fixedArp ? os.baseNoteOverride : os.arpOff;
                            fixedArp = os.fixedArp;
                        }
                        if (os.hasOpPitch) {
                            pitch2 = os.pitch2;
                        }
                        int opFreq = parent.calcFreq(c.baseFreq, c.pitch, arp, fixedArp, false, 2, pitch2, 32.0, COLOR_NTSC / chipClock, 0, 0);
                        opFreq = Math.clamp(opFreq, 0, 65280);
                        int freqt = toFreq(opFreq);
                        op.dt = (freqt >> 8) & 7;
                        op.mult = (freqt & 0xff) >> 4;
                        op.dvb = freqt & 0xf;
                        writeMultDt(baseAddr, op);
                        writeWsFine(baseAddr, op);
                    }
                }
            }
        }

        for (int i = 0; i < 256; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }
        for (int i = 256; i < 288; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(0x40 + (i & 0x1f), 0x80 | (pendingWrites[i] & 0x7f));
                oldWrites[i] = pendingWrites[i];
            }
        }
        for (int i = 288; i < 320; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(0xc0 + (i & 0x1f), 0x20 | (pendingWrites[i] & 0xdf));
                oldWrites[i] = pendingWrites[i];
            }
        }
        for (int i = 320; i < 328; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(0x38 + (i & 7), 0x84 | pendingWrites[i]);
                oldWrites[i] = pendingWrites[i];
            }
        }

        int hardResetElapsed = 0;
        boolean mustHardReset = false;

        for (int i = 0; i < 8; i++) {
            if (chan[i].keyOn || chan[i].keyOff) {
                immWrite(0x08, i);
                if (chan[i].hardReset && chan[i].keyOn) {
                    mustHardReset = true;
                    for (int j = 0; j < 4; j++) {
                        immWrite((i | OP_OFFS[j]) + ADDR_SL_RR, 0x0f);
                        hardResetElapsed++;
                    }
                }
                chan[i].keyOff = false;
            }
        }

        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            int mono = c.chVolL == c.chVolR ? 1 : 0;
            if (c.freqChanged) {
                if (c.rawFreq) {
                    c.freq = c.baseFreq + c.pitch2;
                    immWrite(i + 0x28, c.freq >> 6);
                    immWrite(i + 0x30, ((c.freq & 63) << 2) | mono);
                } else {
                    c.freq = c.baseFreq + c.pitch - 128 + c.pitch2;
                    if (!parent.song.compatFlags.oldArpStrategy) {
                        if (c.fixedArp) {
                            c.freq = (c.baseNoteOverride << 7) + c.pitch - 128 + c.pitch2;
                        } else {
                            c.freq += c.arpOff << 7;
                        }
                    }
                    c.freq = (int) (c.freq + offsetLinear());
                    if (c.freq < 0) c.freq = 0;
                    if (c.freq >= (95 << 7)) c.freq = (95 << 7) - 1;
                    immWrite(i + 0x28, hScale(c.freq >> 7));
                    immWrite(i + 0x30, ((c.freq << 1) & 0xfc) | mono);
                }
                hardResetElapsed += 2;
                c.freqChanged = false;
            }
            if ((c.keyOn || c.opMaskChanged) && !c.hardReset) {
                immWrite(0x08, (c.opMask << 3) | i);
                c.opMaskChanged = false;
                c.keyOn = false;
            }
        }

        if (mustHardReset) {
            immWrite(0xfffffffe, HARD_RESET_CYCLES - hardResetElapsed);
            for (int i = 0; i < 8; i++) {
                Channel c = chan[i];
                if ((c.keyOn || c.opMaskChanged) && c.hardReset) {
                    for (int j = 0; j < 4; j++) {
                        DivInstrument.FM.Operator op = c.state.op[j];
                        immWrite((i | OP_OFFS[j]) + ADDR_SL_RR, Math.clamp(op.rr, 1, 15) | (op.sl << 4));
                    }
                    immWrite(0x08, (c.opMask << 3) | i);
                    c.opMaskChanged = false;
                    c.keyOn = false;
                }
            }
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        for (int i = 0; i < 4; i++) writeTL(ch, i);
    }

    private void commitState(int ch, DivInstrument ins) {
        Channel c = chan[ch];
        if (c.insChanged) {
            c.state.copyFrom(ins.fm);
            c.opMask = (c.state.op[0].enable ? 1 : 0)
                    | (c.state.op[2].enable ? 2 : 0)
                    | (c.state.op[1].enable ? 4 : 0)
                    | (c.state.op[3].enable ? 8 : 0);
        }
        for (int i = 0; i < 4; i++) {
            int baseAddr = ch | OP_OFFS[i];
            DivInstrument.FM.Operator op = c.state.op[i];
            int ksr = op.ksr != 0 ? 128 : 0;
            if (isMuted[ch] || !op.enable) {
                rWrite(baseAddr + ADDR_TL, 127 | ksr);
            } else if (kvs(c.state, i)) {
                if (!c.active || c.insChanged) {
                    rWrite(baseAddr + ADDR_TL, (127 - volScaleLogBroken(127 - op.tl, c.outVol & 0x7f, 127)) | ksr);
                }
            } else {
                if (c.insChanged) {
                    rWrite(baseAddr + ADDR_TL, op.tl | ksr);
                }
            }
            if (c.insChanged) {
                writeMultDt(baseAddr, op);
                writeRsAr(baseAddr, op);
                writeAmDr(baseAddr, op);
                writeDt2D2r(baseAddr, op);
                writeSlRr(baseAddr, op);
                writeWsFine(baseAddr, op);
                writeEgsRev(baseAddr, op);
            }
        }
        if (c.insChanged) {
            writeLrFbAlg(ch);
            writeFmsAms(ch);
        }
    }

    private interface OpSet {
        void set(DivInstrument.FM.Operator op, int baseAddr);
    }

    /** value &lt; 0: all operators, else the one ordered operator (when value &lt; 4, or always if anyIndex) */
    private void forOps(DivCommand c, OpSet s, boolean anyIndex) {
        if (c.value < 0) {
            for (int i = 0; i < 4; i++) {
                s.set(chan[c.chan].state.op[i], c.chan | OP_OFFS[i]);
            }
        } else if (anyIndex || c.value < 4) {
            int o = ORDERED_OPS[c.value & 3];
            s.set(chan[c.chan].state.op[o], c.chan | OP_OFFS[o]);
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_OPZ);
                ch.clearOpsState();
                ch.macroInit(ins);
                if (!ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                commitState(c.chan, ins);
                ch.insChanged = false;
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = noteLinear(c.value);
                    ch.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                    ch.note = c.value;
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
            case PANNING:
                ch.chVolL = c.value > 0 ? 1 : 0;
                ch.chVolR = c.value2 > 0 ? 1 : 0;
                ch.freqChanged = true;
                writeLrFbAlg(c.chan);
                break;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                int destFreq = noteLinear(c.value2);
                int newFreq;
                boolean return2 = false;
                if (destFreq > ch.baseFreq) {
                    newFreq = ch.baseFreq + c.value * (brokenPitch ? 2 : 1);
                    if (newFreq >= destFreq) {
                        newFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    newFreq = ch.baseFreq - c.value * (brokenPitch ? 2 : 1);
                    if (newFreq <= destFreq) {
                        newFreq = destFreq;
                        return2 = true;
                    }
                }
                ch.baseFreq = newFreq;
                ch.freqChanged = true;
                if (return2) {
                    ch.inPorta = false;
                    return 2;
                }
                break;
            }
            case LEGATO:
                if (ch.insChanged) {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_OPZ);
                    commitState(c.chan, ins);
                    ch.insChanged = false;
                }
                ch.baseFreq = noteLinear(c.value);
                ch.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                ch.freqChanged = true;
                break;
            case FM_LFO:
                lfoValue = c.value & 0xff;
                immWrite(0x18, lfoValue);
                break;
            case FM_LFO_WAVE:
                lfoShape = c.value & 3;
                writeLfoShape();
                break;
            case FM_LFO2:
                lfoValue2 = c.value & 0xff;
                immWrite(0x16, lfoValue2);
                break;
            case FM_LFO2_WAVE:
                lfoShape2 = c.value & 3;
                writeLfoShape();
                break;
            case FM_LFO3:
                lfoValue3 = c.value & 0xff;
                immWrite(0x1e, lfoValue3);
                break;
            case FM_LFO4:
                lfoValue4 = c.value & 0xff;
                immWrite(0x1c, lfoValue4);
                break;
            case FM_ALG: {
                ch.state.alg = c.value & 7;
                writeLrFbAlg(c.chan);
                for (int i = 0; i < 4; i++) {
                    int baseAddr = c.chan | OP_OFFS[i];
                    DivInstrument.FM.Operator op = ch.state.op[i];
                    int ksr = op.ksr != 0 ? 128 : 0;
                    // furnace tests KVS with c.value (the algorithm) here, not the operator
                    if (kvs(ch.state, c.value & 3)) {
                        rWrite(baseAddr + ADDR_TL, (127 - volScaleLogBroken(127 - op.tl, ch.outVol & 0x7f, 127)) | ksr);
                    } else {
                        rWrite(baseAddr + ADDR_TL, op.tl | ksr);
                    }
                }
                break;
            }
            case FM_FB:
                ch.state.fb = c.value & 7;
                writeLrFbAlg(c.chan);
                break;
            case FM_FMS:
                ch.state.fms = c.value & 7;
                writeFmsAms(c.chan);
                break;
            case FM_AMS:
                ch.state.ams = c.value & 3;
                writeFmsAms(c.chan);
                break;
            case FM_MULT: {
                int o = ORDERED_OPS[c.value & 3];
                DivInstrument.FM.Operator op = ch.state.op[o];
                if (op.egt == 0) {
                    op.mult = c.value2 & 15;
                    writeMultDt(c.chan | OP_OFFS[o], op);
                }
                break;
            }
            case FM_TL: {
                int o = ORDERED_OPS[c.value & 3];
                int baseAddr = c.chan | OP_OFFS[o];
                DivInstrument.FM.Operator op = ch.state.op[o];
                op.tl = c.value2 & 0xff;
                int ksr = op.ksr != 0 ? 128 : 0;
                if (isMuted[c.chan] || !op.enable) {
                    rWrite(baseAddr + ADDR_TL, 127 | ksr);
                } else if (kvs(ch.state, c.value & 3)) {
                    rWrite(baseAddr + ADDR_TL, (127 - volScaleLogBroken(127 - op.tl, ch.outVol & 0x7f, 127)) | ksr);
                } else {
                    rWrite(baseAddr + ADDR_TL, op.tl | ksr);
                }
                break;
            }
            case FM_AR:
                forOps(c, (op, a) -> {
                    op.ar = c.value2 & 31;
                    writeRsAr(a, op);
                }, true);
                break;
            case FM_RS:
                forOps(c, (op, a) -> {
                    op.rs = c.value2 & 3;
                    writeRsAr(a, op);
                }, false);
                break;
            case FM_AM:
                forOps(c, (op, a) -> {
                    op.am = c.value2 & 1;
                    writeAmDr(a, op);
                }, false);
                break;
            case FM_DR:
                forOps(c, (op, a) -> {
                    op.dr = c.value2 & 31;
                    writeAmDr(a, op);
                }, false);
                break;
            case FM_SL:
                forOps(c, (op, a) -> {
                    op.sl = c.value2 & 15;
                    writeSlRr(a, op);
                }, false);
                break;
            case FM_RR:
                forOps(c, (op, a) -> {
                    op.rr = c.value2 & 15;
                    writeSlRr(a, op);
                }, false);
                break;
            case FM_DT2:
                forOps(c, (op, a) -> {
                    op.dt2 = c.value2 & 3;
                    writeDt2D2r(a, op);
                }, false);
                break;
            case FM_D2R:
                forOps(c, (op, a) -> {
                    op.d2r = c.value2 & 31;
                    writeDt2D2r(a, op);
                }, false);
                break;
            case FM_DT:
                forOps(c, (op, a) -> {
                    if (op.egt == 0) {
                        op.dt = (c.value < 0 ? c.value : c.value2) & 7;
                        writeMultDt(a, op);
                    }
                }, false);
                break;
            case FM_EG_SHIFT:
                forOps(c, (op, a) -> {
                    op.ksl = c.value2 & 3;
                    writeEgsRev(a, op);
                }, false);
                break;
            case FM_REV:
                forOps(c, (op, a) -> {
                    op.dam = c.value2 & 7;
                    writeEgsRev(a, op);
                }, false);
                break;
            case FM_WS:
                forOps(c, (op, a) -> {
                    op.ws = c.value2 & 7;
                    writeWsFine(a, op);
                }, false);
                break;
            case FM_FINE:
                forOps(c, (op, a) -> {
                    if (op.egt == 0) {
                        op.dvb = c.value2 & 15;
                        writeWsFine(a, op);
                    }
                }, false);
                break;
            case FM_FIXFREQ: {
                if (c.value < 0 || c.value > 3) break;
                int o = ORDERED_OPS[c.value];
                int baseAddr = c.chan | OP_OFFS[o];
                DivInstrument.FM.Operator op = ch.state.op[o];
                op.egt = c.value2 > 0 ? 1 : 0;
                writeRsAr(baseAddr, op);
                if (op.egt != 0) {
                    rWrite(baseAddr + ADDR_MULT_DT, ((c.value2 >> 4) & 15) | (((c.value2 >> 8) & 7) << 4));
                    rWrite(baseAddr + ADDR_WS_FINE, (c.value2 & 15) | (op.ws << 4));
                } else {
                    writeMultDt(baseAddr, op);
                    writeWsFine(baseAddr, op);
                }
                break;
            }
            case FM_AM_DEPTH:
                amDepth = c.value & 0xff;
                immWrite(0x19, amDepth);
                break;
            case FM_PM_DEPTH:
                pmDepth = c.value & 0xff;
                immWrite(0x19, 0x80 | pmDepth);
                break;
            case FM_AM2_DEPTH:
                amDepth2 = c.value & 0xff;
                immWrite(0x17, amDepth); // sic: furnace writes the first depth
                break;
            case FM_PM2_DEPTH:
                pmDepth2 = c.value & 0xff;
                immWrite(0x17, 0x80 | pmDepth); // sic
                break;
            case ES5506_ENVELOPE_LVRAMP:
                ch.tlRamp = c.value & 0xff;
                immWrite(c.chan, ch.tlRamp);
                break;
            case FM_OPMASK:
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
                ch.hardReset = c.value != 0;
                break;
            case STD_NOISE_FREQ:
                if (c.chan != 7) break;
                if (c.value != 0) {
                    rWrite(0x0f, 0x80 | Math.min(c.value - 1, 0x1f));
                } else {
                    rWrite(0x0f, 0);
                }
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
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = noteLinear(ch.note);
                ch.inPorta = c.value != 0;
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            for (int j = 0; j < 4; j++) {
                int baseAddr = i | OP_OFFS[j];
                DivInstrument.FM.Operator op = c.state.op[j];
                writeTL(i, j);
                writeMultDt(baseAddr, op);
                writeRsAr(baseAddr, op);
                writeAmDr(baseAddr, op);
                writeDt2D2r(baseAddr, op);
                writeSlRr(baseAddr, op);
                writeWsFine(baseAddr, op);
                writeEgsRev(baseAddr, op);
            }
            writeLrFbAlg(i);
            writeFmsAms(i);
            if (c.active) {
                c.keyOn = true;
                c.freqChanged = true;
            }
            immWrite(i, c.tlRamp);
        }
        immWrite(0x19, amDepth);
        immWrite(0x19, 0x80 | pmDepth);
        immWrite(0x17, amDepth2);
        immWrite(0x17, 0x80 | pmDepth2);
        immWrite(0x18, lfoValue);
        immWrite(0x16, lfoValue2);
        writeLfoShape();
        immWrite(0x1e, lfoValue3);
        immWrite(0x1c, lfoValue4);
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 8; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 8; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x1fff;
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
        return (chan[ch].chVolL << 8) | chan[ch].chVolR;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    @Override
    public void reset() {
        for (int i = 0; i < 8; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].std.setEngine(parent);
            chan[i].vol = 0x7f;
            chan[i].outVol = 0x7f;
        }
        clearPending();
        amDepth = 0x7f;
        pmDepth = 0x7f;
        amDepth2 = 0x7f;
        pmDepth2 = 0x7f;
        lfoValue = 0;
        lfoValue2 = 0;
        lfoShape = 0;
        lfoShape2 = 0;
        lfoValue3 = 0;
        lfoValue4 = 0;
        immWrite(0x15, 0x01); // enter OPZ mode
        immWrite(0x0a, 0x04); // enable mono bit
        immWrite(0x18, 0x00); // LFO Freq Off
        immWrite(0x16, 0x00);
        immWrite(0x19, amDepth);
        immWrite(0x19, 0x80 | pmDepth);
        immWrite(0x17, amDepth2);
        immWrite(0x17, 0x80 | pmDepth2);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 1 -> (int) (COLOR_PAL * 4.0 / 5.0);
            case 2 -> 4000000;
            default -> (int) COLOR_NTSC;
        };
        checkCustomClock(flags);
        baseFreqOff = (int) Math.round(1536.0 * (Math.log(COLOR_NTSC / (double) chipClock) / Math.log(2.0)));
        brokenPitch = flags.getBool("brokenPitch", false);
        rate = chipClock / 64;
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 8; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 8;
    }
}
