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

import mdplayer.lib.fur.DivCmd;
import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.vgm.VgmExt;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * ESS ES1xxx series, ESFM in its native mode (port of platform/esfm.cpp, register dump only).
 * <p>
 * Registers: 32 a channel, 8 an operator, then the key ons from {@link #KEY_ON_REGS_START}.
 * Furnace feeds the chip one write a sample, and the hard reset waits by writing 0x25f until
 * 128 writes have gone, so the dump keeps those writes.
 */
public class PlatformESFM extends DivDispatch {

    private static final int CHIP_FREQBASE = 32768 * 288;

    private static final int ADDR_AM_VIB_SUS_KSR_MULT = 0x00;
    private static final int ADDR_KSL_TL = 0x01;
    private static final int ADDR_AR_DR = 0x02;
    private static final int ADDR_SL_RR = 0x03;
    private static final int ADDR_FREQL = 0x04;
    private static final int ADDR_FREQH_BLOCK_DELAY = 0x05;
    private static final int ADDR_DAM_DVB_LEFT_RIGHT_MODIN = 0x06;
    private static final int ADDR_OUTLVL_NOISE_WS = 0x07;

    private static final int KEY_ON_REGS_START = 18 * 8 * 4;

    private static final int REG_POOL_SIZE = 0x800;

    static class OpState {
        int baseNoteOverride, arpOff, pitch2;
        boolean fixedArp, hasOpArp, hasOpPitch;
    }

    static class Channel extends SharedChannel {
        final DivInstrument.FM fm = new DivInstrument.FM();
        final DivInstrument.ESFM esfm = new DivInstrument.ESFM();
        final int[] freqL = new int[4], freqH = new int[4];
        boolean hardReset;
        int globalPan = 3;
        final OpState[] opsState = {new OpState(), new OpState(), new OpState(), new OpState()};

        Channel(boolean linear) {
            super(0, linear);
        }

        void clearOpsState() {
            for (int o = 0; o < 4; o++) opsState[o] = new OpState();
        }

        void handleArpFmOp(int offset, int o) {
            DivMacroInt.IntOp m = std.op[o];
            if (m.ssg.had) {
                opsState[o].hasOpArp = true;
                int v = m.ssg.val;
                if (v < 0) {
                    if ((v & 0x40000000) == 0) {
                        opsState[o].baseNoteOverride = (v | 0x40000000) + offset;
                        opsState[o].fixedArp = true;
                    } else {
                        opsState[o].arpOff = v;
                        opsState[o].fixedArp = false;
                    }
                } else {
                    if ((v & 0x40000000) != 0) {
                        opsState[o].baseNoteOverride = (v & ~0x40000000) + offset;
                        opsState[o].fixedArp = true;
                    } else {
                        opsState[o].arpOff = v;
                        opsState[o].fixedArp = false;
                    }
                }
                freqChanged = true;
            } else {
                opsState[o].hasOpArp = false;
            }
        }

        void handlePitchFmOp(int o) {
            DivMacroInt.IntOp m = std.op[o];
            if (m.dt.had) {
                opsState[o].hasOpPitch = true;
                if (m.dt.mode != 0) {
                    opsState[o].pitch2 += m.dt.val;
                    opsState[o].pitch2 = Math.clamp(opsState[o].pitch2, -131071, 131071);
                } else {
                    opsState[o].pitch2 = m.dt.val;
                }
                freqChanged = true;
            } else {
                opsState[o].hasOpPitch = false;
            }
        }

        int esfmCalcOpFreq(int myArp, boolean myFixedArp, int pitchMult, int myPitch2) {
            if (rawFreq) return baseFreq;
            if (pitchTable == null) return 0;
            if (!pitchTable.linearity) {
                return pitchTable.get(baseFreq, pitch * pitchMult, myPitch2);
            }
            if (myFixedArp) {
                return pitchTable.get(myArp << 7, pitch, myPitch2);
            }
            return pitchTable.get(baseFreq + (myArp << 7), pitch, myPitch2);
        }
    }

    private final Channel[] chan = new Channel[18];
    private final boolean[] isMuted = new boolean[18];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private int revision;

    private final int[] oldWrites = new int[REG_POOL_SIZE];
    private final int[] pendingWrites = new int[REG_POOL_SIZE];

    private void rWriteP(int a, int v) {
        if (!skipRegisterWrites && a < REG_POOL_SIZE) pendingWrites[a] = v;
    }

    private void immWrite(int a, int v) {
        rWrite(a, v & 0xff);
    }

    private static int bsr32(int v) {
        return v == 0 ? -1 : 32 - Integer.numberOfLeadingZeros(v);
    }

    /** KVS_ES: whether the channel volume scales operator {@code o} */
    private boolean kvs(int c, int o) {
        if (c < 0 || c >= 18 || o < 0 || o >= 4) return false;
        Channel ch = chan[c];
        if (ch.fm.op[o].kvs == 1) return true;
        if (ch.fm.op[o].kvs == 2) {
            DivInstrument.ESFM.Operator e = ch.esfm.op[o];
            if (e.outLvl == 7) return true;
            else if (e.outLvl > 0) {
                if (o == 3) return true;
                else if ((e.outLvl - ch.esfm.op[o + 1].modIn) >= 2) return true;
                else if (ch.esfm.op[o + 1].modIn == 0) return true;
            }
        }
        return false;
    }

    private static int base(int ch, int o) {
        return ch * 32 + o * 8;
    }

    private void writeMult(int ch, int o) {
        DivInstrument.FM.Operator op = chan[ch].fm.op[o];
        rWriteP(base(ch, o) + ADDR_AM_VIB_SUS_KSR_MULT, ((op.am & 1) << 7) | ((op.vib & 1) << 6) | ((op.sus & 1) << 5) | ((op.ksr & 1) << 4) | (op.mult & 0xf));
    }

    private void writeTL(int ch, int o) {
        DivInstrument.FM.Operator op = chan[ch].fm.op[o];
        if (kvs(ch, o)) {
            rWriteP(base(ch, o) + ADDR_KSL_TL, (63 - volScaleLogBroken(63 - op.tl, chan[ch].outVol & 0x3f, 63)) | (op.ksl << 6));
        } else {
            rWriteP(base(ch, o) + ADDR_KSL_TL, (op.tl & 0x3f) | (op.ksl << 6));
        }
    }

    /** the output level, the noise (last operator) and the wave */
    private void writeOutLvl(int ch, int o, int noise) {
        DivInstrument.FM.Operator op = chan[ch].fm.op[o];
        DivInstrument.ESFM.Operator opE = chan[ch].esfm.op[o];
        rWriteP(base(ch, o) + ADDR_OUTLVL_NOISE_WS, (op.ws & 7) | (noise << 3) | (isMuted[ch] ? 0 : ((opE.outLvl & 7) << 5)));
    }

    private void writeOutLvl(int ch, int o) {
        writeOutLvl(ch, o, o == 3 ? chan[ch].esfm.noise & 3 : 0);
    }

    private void writePan(int ch, int o) {
        Channel c = chan[ch];
        DivInstrument.FM.Operator op = c.fm.op[o];
        DivInstrument.ESFM.Operator opE = c.esfm.op[o];
        rWriteP(base(ch, o) + ADDR_DAM_DVB_LEFT_RIGHT_MODIN, ((opE.modIn & 7) << 1) | (((opE.left & c.globalPan) & 1) << 4)
                | (((opE.right & (c.globalPan >> 1)) & 1) << 5) | ((op.dvb & 1) << 6) | (op.dam << 7));
    }

    private void writeDelay(int ch, int o) {
        rWriteP(base(ch, o) + ADDR_FREQH_BLOCK_DELAY, chan[ch].freqH[o] | (chan[ch].esfm.op[o].delay << 5));
    }

    private void keyOnReg(int i, int v) {
        if (i < 16) {
            immWrite(KEY_ON_REGS_START + i, v);
        } else {
            // the split key on registers of channels 16 and 17
            immWrite(KEY_ON_REGS_START + 16 + (i - 16) * 2, v);
            immWrite(KEY_ON_REGS_START + 16 + 1 + (i - 16) * 2, v);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 18; i++) {
            Channel c = chan[i];
            c.std.next();

            if (c.std.vol.had) {
                c.outVol = volScaleLogBroken(c.vol, Math.min(63, c.std.vol.val), 63);
                for (int o = 0; o < 4; o++) {
                    writeOutLvl(i, o);
                    if (!isMuted[i]) writeTL(i, o);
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

            if (c.std.panL.had) {
                c.globalPan = ((c.std.panL.val & 1) << 1) | ((c.std.panL.val & 2) >> 1);
                for (int o = 0; o < 4; o++) writePan(i, o);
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

            if (c.std.duty.had) {
                c.esfm.noise = c.std.duty.val;
                writeOutLvl(i, 3, c.esfm.noise & 3);
            }

            for (int o = 0; o < 4; o++) {
                DivInstrument.FM.Operator op = c.fm.op[o];
                DivInstrument.ESFM.Operator opE = c.esfm.op[o];
                DivMacroInt.IntOp m = c.std.op[o];

                if (m.am.had) {
                    op.am = m.am.val;
                    writeMult(i, o);
                }
                if (m.vib.had) {
                    op.vib = m.vib.val;
                    writeMult(i, o);
                }
                if (m.sus.had) {
                    op.sus = m.sus.val;
                    writeMult(i, o);
                }
                if (m.ksr.had) {
                    op.ksr = m.ksr.val;
                    writeMult(i, o);
                }
                if (m.mult.had) {
                    op.mult = m.mult.val;
                    writeMult(i, o);
                }

                if (m.ar.had) {
                    op.ar = m.ar.val;
                    rWriteP(base(i, o) + ADDR_AR_DR, (op.ar << 4) | (op.dr & 0xf));
                }
                if (m.dr.had) {
                    op.dr = m.dr.val;
                    rWriteP(base(i, o) + ADDR_AR_DR, (op.ar << 4) | (op.dr & 0xf));
                }
                if (m.sl.had) {
                    op.sl = m.sl.val;
                    rWriteP(base(i, o) + ADDR_SL_RR, (op.sl << 4) | (op.rr & 0xf));
                }
                if (m.rr.had) {
                    op.rr = m.rr.val;
                    rWriteP(base(i, o) + ADDR_SL_RR, (op.sl << 4) | (op.rr & 0xf));
                }

                if (m.tl.had || m.ksl.had) {
                    if (m.tl.had) {
                        op.tl = m.tl.val & 63;
                    }
                    if (m.ksl.had) {
                        op.ksl = m.ksl.val;
                    }
                    writeTL(i, o);
                }

                if (m.dam.had) {
                    op.dam = m.dam.val;
                    writePan(i, o);
                }
                if (m.dvb.had) {
                    op.dvb = m.dvb.val;
                    writePan(i, o);
                }
                if (m.rs.had) { // operator panning
                    opE.left = (m.rs.val & 2) != 0 ? 1 : 0;
                    opE.right = (m.rs.val & 1) != 0 ? 1 : 0;
                    writePan(i, o);
                }
                if (m.d2r.had) { // modIn
                    opE.modIn = m.d2r.val;
                    writePan(i, o);
                }

                if (m.egt.had || m.ws.had) {
                    if (m.egt.had) { // outLvl
                        opE.outLvl = m.egt.val;
                    }
                    if (m.ws.had) {
                        op.ws = m.ws.val;
                    }
                    writeOutLvl(i, o);
                }

                // detune/fixed pitch
                if (opE.fixed != 0) {
                    if (m.ssg.had) {
                        opE.ct = (byte) ((opE.ct & ~(7 << 2)) | ((m.ssg.val & 7) << 2));
                        c.freqChanged = true;
                    }
                    if (m.dt.had) {
                        opE.dt = (byte) (m.dt.val & 0xff);
                        opE.ct = (byte) ((opE.ct & ~3) | ((m.dt.val >> 8) & 3));
                        c.freqChanged = true;
                    }
                } else {
                    c.handleArpFmOp(60, o);
                    c.handlePitchFmOp(o);
                }

                if (m.dt2.had) {
                    opE.delay = m.dt2.val;
                    writeDelay(i, o);
                }
            }
        }

        for (int i = 0; i < REG_POOL_SIZE; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }

        int hardResetElapsed = 0;
        boolean mustHardReset = false;

        for (int i = 0; i < 18; i++) {
            Channel c = chan[i];
            if (c.keyOn || c.keyOff) {
                keyOnReg(i, 0);
                c.keyOff = false;
            }
            if (c.hardReset && c.keyOn) {
                mustHardReset = true;
                for (int o = 0; o < 4; o++) {
                    immWrite(base(i, o) + ADDR_SL_RR, 0x0f);
                    hardResetElapsed++;
                }
            }
        }

        for (int i = 0; i < 18; i++) {
            Channel c = chan[i];
            if (c.freqChanged) {
                int mul = 2;
                int fixedBlock = c.fm.block;
                if (parent.song.compatFlags.linearPitch == 0) {
                    mul = octave(c.baseFreq, fixedBlock) * 2;
                }
                c.freq = c.calcFreq(mul);
                if (!c.rawFreq) {
                    c.freq = Math.clamp(c.freq, 0, 131071);
                }

                for (int o = 0; o < 4; o++) {
                    DivInstrument.ESFM.Operator opE = c.esfm.op[o];
                    if (c.rawFreq) {
                        c.freqL[o] = c.freq & 0xff;
                        c.freqH[o] = (c.freq >> 8) & 0xff;
                    } else {
                        int ct = opE.ct;
                        int dt = opE.dt;
                        if (opE.fixed != 0) {
                            c.freqL[o] = opE.dt & 0xff;
                            c.freqH[o] = opE.ct & 0x1f;
                        } else {
                            int arp = c.fixedArp ? c.baseNoteOverride + ct : c.arpOff + ct;
                            int pitch2 = c.pitch2 + dt;
                            boolean fixedArp = c.fixedArp;
                            OpState s = c.opsState[o];
                            if (s.hasOpArp) {
                                arp = s.fixedArp ? s.baseNoteOverride + ct : s.arpOff + ct;
                                fixedArp = s.fixedArp;
                            }
                            if (s.hasOpPitch) {
                                pitch2 = s.pitch2 + dt;
                            }
                            int opFreq = c.esfmCalcOpFreq(arp, fixedArp, mul, pitch2);
                            opFreq = Math.clamp(opFreq, 0, 131071);
                            int freqt = toFreq(opFreq, fixedBlock);
                            c.freqL[o] = freqt & 0xff;
                            c.freqH[o] = (freqt >> 8) & 0xff;
                        }
                    }
                    immWrite(base(i, o) + ADDR_FREQL, c.freqL[o]);
                    immWrite(base(i, o) + ADDR_FREQH_BLOCK_DELAY, c.freqH[o] | (opE.delay << 5));
                    hardResetElapsed += 2;
                }
                c.freqChanged = false;
            }
            if (c.keyOn && !c.hardReset) {
                keyOnReg(i, 1);
                c.keyOn = false;
            }
        }

        if (mustHardReset) {
            for (int i = hardResetElapsed; i < 128; i++) {
                immWrite(0x25f, i & 0xff);
            }
            for (int i = 0; i < 18; i++) {
                Channel c = chan[i];
                if (c.hardReset && c.keyOn) {
                    for (int o = 0; o < 4; o++) {
                        DivInstrument.FM.Operator op = c.fm.op[o];
                        immWrite(base(i, o) + ADDR_SL_RR, (op.sl << 4) | (op.rr & 0xf));
                    }
                    keyOnReg(i, 1);
                    c.keyOn = false;
                }
            }
        }
    }

    private static int octave(int freq, int fixedBlock) {
        if (fixedBlock > 0) {
            return 1 << (fixedBlock - 1);
        }
        if (freq > 0x3ff) {
            return 1 << (bsr32(freq) - 10);
        }
        return 1;
    }

    private static int toFreq(int freq, int fixedBlock) {
        int block = 0;
        if (fixedBlock > 0) {
            block = fixedBlock - 1;
            freq >>= block;
            if (freq > 0x3ff) freq = 0x3ff;
        } else if (freq > 0x3ff) {
            block = bsr32(freq) - 10;
            freq >>= block;
        }
        return (block << 10) | (freq & 0x3ff);
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        for (int o = 0; o < 4; o++) {
            writeOutLvl(ch, o);
            if (!isMuted[ch]) writeTL(ch, o);
        }
    }

    private void commitState(int ch, DivInstrument ins) {
        Channel c = chan[ch];
        if (c.insChanged) {
            c.fm.copyFrom(ins.fm);
            c.esfm.copyFrom(ins.esfm);
            for (int o = 0; o < 4; o++) {
                DivInstrument.FM.Operator op = c.fm.op[o];
                writeOutLvl(ch, o);
                if (!isMuted[ch]) writeTL(ch, o);
                writeMult(ch, o);
                rWriteP(base(ch, o) + ADDR_AR_DR, (op.ar << 4) | (op.dr & 0xf));
                rWriteP(base(ch, o) + ADDR_SL_RR, (op.sl << 4) | (op.rr & 0xf));
                writeDelay(ch, o);
                writePan(ch, o);
            }
        }
    }

    /** applies {@code w} to operator {@code c.value}, or to all four when it is negative */
    private void forOps(DivCommand c, java.util.function.IntConsumer w) {
        if (c.value < 0) {
            for (int o = 0; o < 4; o++) w.accept(o);
        } else if (c.value < 4) {
            w.accept(c.value);
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON -> {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_ESFM);
                ch.macroInit(ins);
                ch.clearOpsState();
                if (!ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                commitState(c.chan, ins);
                ch.insChanged = false;
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.note = c.value;
                    ch.freqChanged = true;
                }
                ch.keyOn = true;
                ch.active = true;
            }
            case NOTE_OFF -> {
                ch.keyOff = true;
                ch.keyOn = false;
            }
            case NOTE_OFF_ENV -> {
                ch.keyOff = true;
                ch.keyOn = false;
                ch.std.release();
            }
            case ENV_RELEASE -> ch.std.release();
            case VOLUME -> {
                ch.vol = c.value;
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                for (int o = 0; o < 4; o++) writeTL(c.chan, o);
            }
            case GET_VOLUME -> {
                return ch.vol;
            }
            case INSTRUMENT -> {
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                }
                ch.ins = c.value;
            }
            case PANNING -> {
                ch.globalPan = (c.value > 0 ? 1 : 0) | ((c.value2 > 0 ? 1 : 0) << 1);
                for (int o = 0; o < 4; o++) writePan(c.chan, o);
            }
            case PITCH -> {
                ch.pitch = c.value;
                ch.freqChanged = true;
            }
            case NOTE_PORTA -> {
                int destFreq = ch.calcBaseFreq(c.value2);
                int newFreq;
                boolean return2 = false;
                int mul = 1;
                int fixedBlock = 0;
                if (parent.song.compatFlags.linearPitch == 0) {
                    fixedBlock = ch.fm.block;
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
            }
            case LEGATO -> {
                if (ch.insChanged) {
                    commitState(c.chan, parent.getIns(ch.ins, DivInstrument.INS_ESFM));
                    ch.insChanged = false;
                }
                ch.baseFreq = ch.calcBaseFreq(c.value);
                ch.note = c.value;
                ch.freqChanged = true;
            }
            case FM_MULT -> {
                if (c.value < 0 || c.value >= 4) break;
                ch.fm.op[c.value].mult = c.value2 & 15;
                writeMult(c.chan, c.value);
            }
            case FM_TL -> {
                if (c.value < 0 || c.value >= 4) break;
                ch.fm.op[c.value].tl = c.value2 & 63;
                writeTL(c.chan, c.value);
            }
            case FM_AR -> forOps(c, o -> {
                DivInstrument.FM.Operator op = ch.fm.op[o];
                op.ar = c.value2 & 15;
                rWriteP(base(c.chan, o) + ADDR_AR_DR, (op.ar << 4) | (op.dr & 0xf));
            });
            case FM_DR -> forOps(c, o -> {
                DivInstrument.FM.Operator op = ch.fm.op[o];
                op.dr = c.value2 & 15;
                rWriteP(base(c.chan, o) + ADDR_AR_DR, (op.ar << 4) | (op.dr & 0xf));
            });
            case FM_SL -> forOps(c, o -> {
                DivInstrument.FM.Operator op = ch.fm.op[o];
                op.sl = c.value2 & 15;
                rWriteP(base(c.chan, o) + ADDR_SL_RR, (op.sl << 4) | (op.rr & 0xf));
            });
            case FM_RR -> forOps(c, o -> {
                DivInstrument.FM.Operator op = ch.fm.op[o];
                op.rr = c.value2 & 15;
                rWriteP(base(c.chan, o) + ADDR_SL_RR, (op.sl << 4) | (op.rr & 0xf));
            });
            case FM_AM -> forOps(c, o -> {
                ch.fm.op[o].am = c.value2 & 1;
                writeMult(c.chan, o);
            });
            case FM_VIB -> forOps(c, o -> {
                ch.fm.op[o].vib = c.value2 & 1;
                writeMult(c.chan, o);
            });
            case FM_SUS -> forOps(c, o -> {
                ch.fm.op[o].sus = c.value2 & 1;
                writeMult(c.chan, o);
            });
            case FM_KSR -> forOps(c, o -> {
                ch.fm.op[o].ksr = c.value2 & 1;
                writeMult(c.chan, o);
            });
            case FM_WS -> forOps(c, o -> {
                ch.fm.op[o].ws = c.value2 & 7;
                writeOutLvl(c.chan, o);
            });
            case FM_RS -> forOps(c, o -> { // KSL
                ch.fm.op[o].ksl = c.value2 & 3;
                writeTL(c.chan, o);
            });
            case FM_AM_DEPTH -> {
                if (c.value < 0 || c.value >= 4) break;
                ch.fm.op[c.value].dam = c.value2 & 1;
                writePan(c.chan, c.value);
            }
            case FM_PM_DEPTH -> {
                if (c.value < 0 || c.value >= 4) break;
                ch.fm.op[c.value].dvb = c.value2 & 1;
                writePan(c.chan, c.value);
            }
            case FM_FIXFREQ -> {
                int o = c.value & 3;
                boolean isFNum = (c.value & 4) != 0;
                DivInstrument.ESFM.Operator opE = ch.esfm.op[o];
                if (opE.fixed == 0) break;
                if (isFNum) {
                    opE.dt = (byte) (c.value2 & 0xff);
                    opE.ct = (byte) ((opE.ct & ~3) | ((c.value2 >> 8) & 3));
                } else {
                    opE.ct = (byte) ((opE.ct & ~(7 << 2)) | ((c.value2 & 7) << 2));
                }
                ch.freqChanged = true;
            }
            case ESFM_OP_PANNING -> {
                if (c.value < 0 || c.value >= 4) break;
                DivInstrument.ESFM.Operator opE = ch.esfm.op[c.value];
                opE.left = (c.value2 & 0xf0) != 0 ? 1 : 0;
                opE.right = (c.value2 & 0x0f) != 0 ? 1 : 0;
                writePan(c.chan, c.value);
            }
            case ESFM_OUTLVL -> forOps(c, o -> {
                ch.esfm.op[o].outLvl = c.value2 & 7;
                writeOutLvl(c.chan, o);
            });
            case ESFM_MODIN -> forOps(c, o -> {
                ch.esfm.op[o].modIn = c.value2 & 7;
                writePan(c.chan, o);
            });
            case ESFM_ENV_DELAY -> forOps(c, o -> {
                ch.esfm.op[o].delay = c.value2 & 7;
                writeDelay(c.chan, o);
            });
            case STD_NOISE_MODE -> {
                // furnace changes a copy of the state here: the noise is not kept
                writeOutLvl(c.chan, 3, c.value & 3);
            }
            case FM_DT -> {
                if (c.value < 0 || c.value >= 4) break;
                DivInstrument.ESFM.Operator opE = ch.esfm.op[c.value];
                if (opE.fixed != 0) break;
                opE.dt = (byte) (c.value2 - 0x80);
                ch.freqChanged = true;
            }
            case FM_HARD_RESET -> ch.hardReset = c.value != 0;
            case TEST_REG -> rWriteP(c.value, c.value2);
            case MACRO_OFF -> ch.std.mask(c.value, true);
            case MACRO_ON -> ch.std.mask(c.value, false);
            case MACRO_RESTART -> ch.std.restart(c.value);
            case GET_VOLMAX -> {
                return 63;
            }
            case PRE_PORTA -> {
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat()) {
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                }
                ch.inPorta = c.value != 0;
            }
            default -> {}
        }
        return 1;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 18; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
        }
        Arrays.fill(oldWrites, -1);
    }

    @Override
    public void toggleRegisterDump(boolean enable) {
        super.toggleRegisterDump(enable);
        if (enable && revision != 0) {
            addWrite(VgmExt.ESFM_REVISION, revision);
        }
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
        return ((chan[ch].globalPan & 1) << 8) | ((chan[ch].globalPan & 2) >> 1);
    }

    @Override
    public void reset() {
        Arrays.fill(oldWrites, -1);
        Arrays.fill(pendingWrites, -1);

        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 18; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].vol = 0x3f;
            chan[i].outVol = 0x3f;
        }
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return false;
    }

    @Override
    public boolean keyOffAffectsPorta(int ch) {
        return false;
    }

    @Override
    public boolean getLegacyAlwaysSetVolume() {
        return false;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 18; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 18; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0x1ffff, false, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x1fff;
    }

    @Override
    public int mapVelocity(int ch, float vel) {
        int volMax = Math.max(1, dispatch(new DivCommand(DivCmd.GET_VOLMAX, Math.max(ch, 0))));
        double attenDb = 20 * Math.log10(vel); // 20dB/decade for a linear mapping
        double attenUnits = attenDb / 0.75; // 0.75dB/unit
        return (int) Math.max(0, volMax + attenUnits);
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = (int) (COLOR_NTSC * 4.0);
        rate = chipClock / 288;
        notifyPitchTable(-1);
        revision = flags.getInt("revision", 0);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 18; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 18;
    }
}
