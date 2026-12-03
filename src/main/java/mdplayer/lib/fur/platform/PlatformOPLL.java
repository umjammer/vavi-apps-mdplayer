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
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * YM2413 / VRC7 (port of platform/opll.cpp).
 */
public class PlatformOPLL extends DivDispatch {

    private static final int CHIP_FREQBASE = 1180068;

    private static final int OPLL_C_NUM = 343;

    private static final int[] DRUM_SLOT = {0, 0, 0, 0, 0, 0, 6, 7, 8, 8, 7};

    static class Channel extends SharedChannel {
        final DivInstrument.FM state = new DivInstrument.FM();
        int freqH, freqL;
        int fixedFreq;

        Channel(boolean linear) {
            super(0, linear);
        }
    }

    private final Channel[] chan = new Channel[11];
    private final boolean[] isMuted = new boolean[11];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private int lastCustomMemory;
    private int drumState;
    private final int[] drumVol = new int[5];
    private final boolean[] drumActivated = new boolean[5];
    private int lastFreqSH, lastFreqTT;
    private boolean crapDrums;
    private boolean properDrums, properDrumsSys, noTopHatFreq, fixedAll;
    private boolean vrc7;
    private int patchSet;

    private final int[] oldWrites = new int[256];
    private final int[] pendingWrites = new int[256];

    @Override
    protected void rWrite(int a, int v) {
        if (!skipRegisterWrites) pendingWrites[a] = v;
    }

    private void immWrite(int a, int v) {
        if (!skipRegisterWrites && dumpWrites) addWrite(a, v & 0xff);
    }

    public void setVRC7(boolean vrc) {
        vrc7 = vrc;
    }

    public boolean isVRC7() {
        return vrc7;
    }

    public int getPatchSet() {
        return patchSet;
    }

    public void setProperDrums(boolean pd) {
        properDrums = pd;
        properDrumsSys = pd;
    }

    private int drumVolOf(int x) {
        return drumActivated[x] ? drumVol[x] : 15;
    }

    private void writeDrumVols() {
        rWrite(0x36, drumVolOf(0));
        rWrite(0x37, drumVolOf(1) | (drumVolOf(4) << 4));
        rWrite(0x38, drumVolOf(3) | (drumVolOf(2) << 4));
    }

    private void writeVolPreset(int i) {
        Channel c = chan[i];
        rWrite(0x30 + i, ((15 - volScaleLogBroken(c.outVol, 15 - c.state.op[1].tl, 15)) & 15) | (c.state.opllPreset << 4));
    }

    private void writeOpReg0(int j, DivInstrument.FM.Operator op) {
        rWrite(j, (op.am << 7) | (op.vib << 6) | ((op.ssgEnv & 8) << 2) | (op.ksr << 4) | op.mult);
    }

    private void writeReg3(Channel c) {
        rWrite(0x03, (c.state.op[1].ksl << 6) | ((c.state.fms & 1) << 4) | ((c.state.ams & 1) << 3) | c.state.fb);
    }

    private void writeCustomPatch(Channel c) {
        DivInstrument.FM.Operator mod = c.state.op[0];
        DivInstrument.FM.Operator car = c.state.op[1];
        writeOpReg0(0, mod);
        writeOpReg0(1, car);
        rWrite(0x02, (mod.ksl << 6) | (mod.tl & 63));
        writeReg3(c);
        rWrite(0x04, (mod.ar << 4) | mod.dr);
        rWrite(0x05, (car.ar << 4) | car.dr);
        rWrite(0x06, (mod.sl << 4) | mod.rr);
        rWrite(0x07, (car.sl << 4) | car.rr);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 11; i++) {
            Channel c = chan[i];
            c.std.next();

            if (c.std.vol.had) {
                c.outVol = volScaleLogBroken(c.vol, Math.min(15, c.std.vol.val), 15);
                if (i >= 6 && properDrums) {
                    drumVol[i - 6] = 15 - c.outVol;
                    writeDrumVols();
                } else if (i < 6 || !crapDrums) {
                    if (i < 9) writeVolPreset(i);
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

            if (c.std.wave.had && c.state.opllPreset != 16) {
                c.state.opllPreset = c.std.wave.val & 0xff;
                if (i < 9) writeVolPreset(i);
            }

            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -65535, 65535);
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
                if (c.state.opllPreset == 0) {
                    c.freqChanged = true;
                }
            }
            if (c.std.fb.had) {
                c.state.fb = c.std.fb.val & 0xff;
                if (c.state.opllPreset == 0) writeReg3(c);
            }
            if (c.std.fms.had) {
                c.state.fms = c.std.fms.val & 0xff;
                if (c.state.opllPreset == 0) writeReg3(c);
            }
            if (c.std.ams.had) {
                c.state.ams = c.std.ams.val & 0xff;
                if (c.state.opllPreset == 0) writeReg3(c);
            }

            for (int j = 0; j < 2; j++) {
                DivInstrument.FM.Operator op = c.state.op[j];
                DivMacroInt.IntOp m = c.std.op[j];
                boolean custom = c.state.opllPreset == 0;

                if (m.am.had) {
                    op.am = m.am.val & 0xff;
                    if (custom) writeOpReg0(j, op);
                }
                if (m.ar.had) {
                    op.ar = m.ar.val & 0xff;
                    if (custom) rWrite(0x04 + j, (op.ar << 4) | op.dr);
                }
                if (m.dr.had) {
                    op.dr = m.dr.val & 0xff;
                    if (custom) rWrite(0x04 + j, (op.ar << 4) | op.dr);
                }
                if (m.mult.had) {
                    op.mult = m.mult.val & 0xff;
                    if (custom) writeOpReg0(j, op);
                }
                if (m.rr.had) {
                    op.rr = m.rr.val & 0xff;
                    if (custom) rWrite(0x06 + j, (op.sl << 4) | op.rr);
                }
                if (m.sl.had) {
                    op.sl = m.sl.val & 0xff;
                    if (custom) rWrite(0x06 + j, (op.sl << 4) | op.rr);
                }
                if (m.tl.had) {
                    op.tl = m.tl.val & ((j == 1) ? 15 : 63);
                    if (j == 1) {
                        if (i < 9) writeVolPreset(i);
                    } else {
                        if (custom) rWrite(0x02, (c.state.op[0].ksl << 6) | (op.tl & 63));
                    }
                }
                if (m.egt.had) {
                    op.ssgEnv = (m.egt.val & 1) != 0 ? 8 : 0;
                    if (custom) writeOpReg0(j, op);
                }
                if (m.ksl.had) {
                    op.ksl = m.ksl.val & 0xff;
                    if (custom) {
                        if (j == 1) {
                            rWrite(0x02, (c.state.op[0].ksl << 6) | (c.state.op[0].tl & 63));
                        } else {
                            writeReg3(c);
                        }
                    }
                }
                if (m.ksr.had) {
                    op.ksr = m.ksr.val & 0xff;
                    if (custom) writeOpReg0(j, op);
                }
                if (m.vib.had) {
                    op.vib = m.vib.val & 0xff;
                    if (custom) writeOpReg0(j, op);
                }
            }

            if (c.keyOn || c.keyOff) {
                if (i >= 6 && properDrums) {
                    drumState &= ~(0x10 >> (i - 6));
                    immWrite(0x0e, 0x20 | drumState);
                } else if (i >= 6 && crapDrums) {
                    drumState &= ~(0x10 >> (c.note % 12));
                    immWrite(0x0e, 0x20 | drumState);
                } else {
                    if (i < 9) {
                        immWrite(0x20 + i, c.freqH | (c.state.alg != 0 ? 0x20 : 0));
                    }
                }
                c.keyOff = false;
            }
        }

        for (int i = 0; i < 256; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }

        for (int i = 0; i < 11; i++) {
            Channel c = chan[i];
            if (c.freqChanged) {
                int mul = 2;
                int fixedBlock = c.state.block;
                if (parent.song.compatFlags.linearPitch == 0) {
                    mul = octave(c.baseFreq, fixedBlock) * 2;
                }
                c.freq = c.calcFreq(mul);
                if (c.fixedFreq > 0 && properDrums) c.freq = c.fixedFreq;
                if (!c.rawFreq) {
                    if (c.freq < 0) c.freq = 0;
                    if (c.freq > 65535) c.freq = 65535;
                }
                int freqt = c.rawFreq ? c.freq : toFreq(c.freq, fixedBlock);
                if (!c.rawFreq) {
                    if (freqt > 4095) freqt = 4095;
                }
                c.freqL = freqt & 0xff;
                if (i >= 6 && properDrums && (i < 9 || !noTopHatFreq)) {
                    immWrite(0x10 + DRUM_SLOT[i], freqt & 0xff);
                    immWrite(0x20 + DRUM_SLOT[i], freqt >> 8);
                    switch (i) {
                        case 7 -> lastFreqSH = 0;
                        case 8 -> lastFreqTT = 0;
                        case 9 -> lastFreqTT = 1;
                        default -> {}
                    }
                } else if (i < 6 || !crapDrums) {
                    if (i < 9) {
                        immWrite(0x10 + i, freqt & 0xff);
                    }
                }
                c.freqH = (freqt >> 8) & 15;
            }
            if (c.keyOn && i >= 6 && properDrums) {
                if (!isMuted[i]) {
                    drumState |= (0x10 >> (i - 6));
                    immWrite(0x0e, 0x20 | drumState);
                }
                c.keyOn = false;
            } else if (c.keyOn && i >= 6 && crapDrums) {
                drumState |= (0x10 >> (c.note % 12));
                immWrite(0x0e, 0x20 | drumState);
                c.keyOn = false;
            } else if ((c.keyOn || c.freqChanged) && i < 9) {
                if (!(i >= 6 && properDrums)) {
                    immWrite(0x20 + i, c.freqH | ((c.active ? 1 : 0) << 4) | (c.state.alg != 0 ? 0x20 : 0));
                }
                c.keyOn = false;
            }
            c.freqChanged = false;
        }
    }

    private static int octave(int freq, int fixedBlock) {
        if (fixedBlock > 0) {
            return 1 << (fixedBlock - 1);
        }
        freq /= OPLL_C_NUM;
        if (freq == 0) return 1;
        return 1 << bsr(freq);
    }

    /** furnace's bsr: the position of the highest set bit, counted from 1, of a 16 bit value */
    static int bsr(int v) {
        v &= 0xffff;
        return v == 0 ? -1 : 32 - Integer.numberOfLeadingZeros(v);
    }

    private static int toFreq(int freq, int fixedBlock) {
        int block;
        if (fixedBlock > 0) {
            block = fixedBlock - 1;
        } else {
            block = freq / OPLL_C_NUM;
            if (block > 0) block = bsr(block);
        }
        if (block > 7) block = 7;
        freq >>= block;
        if (freq > 0x1ff) freq = 0x1ff;
        return (block << 9) | freq;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
    }

    private void commitState(int ch, DivInstrument ins) {
        Channel c = chan[ch];
        if (c.insChanged) {
            c.state.copyFrom(ins.fm);
        }
        if (c.insChanged) {
            if (c.state.opllPreset == 0) {
                writeCustomPatch(c);
                lastCustomMemory = ch;
            }
            if (c.state.opllPreset == 16) {
                if (ch >= 6) {
                    if (!properDrumsSys) {
                        crapDrums = true;
                        writeCrapDrumFreqs();
                    }
                }
            } else {
                if (ch >= 6) {
                    if (crapDrums) {
                        crapDrums = false;
                        immWrite(0x0e, 0);
                        drumState = 0;
                    }
                }
                if (ch < 9) writeVolPreset(ch);
            }
        }
    }

    private void writeCrapDrumFreqs() {
        immWrite(0x16, 0x20);
        immWrite(0x26, 0x05);
        immWrite(0x16, 0x20);
        immWrite(0x26, 0x05);
        immWrite(0x17, 0x50);
        immWrite(0x27, 0x05);
        immWrite(0x17, 0x50);
        immWrite(0x27, 0x05);
        immWrite(0x18, 0xC0);
        immWrite(0x28, 0x01);
    }

    private void switchMode(boolean mode) {
        if (mode == properDrums) return;
        if (mode) {
            for (int i = 0; i < 5; i++) {
                drumActivated[i] = chan[6 + i].keyOn;
            }
            immWrite(0x26, 0);
            immWrite(0x27, 0);
            immWrite(0x28, 0);
            immWrite(0x16, 0);
            immWrite(0x17, 0);
            immWrite(0x18, 0);
            immWrite(0x0e, 0x20);
            writeDrumVols();
            oldWrites[0x36] = -1;
            oldWrites[0x37] = -1;
            oldWrites[0x38] = -1;
        } else {
            immWrite(0x0e, 0x20);
            immWrite(0x0e, 0x00);
            for (int i = 6; i < 9; i++) {
                if (chan[i].active) {
                    chan[i].freqChanged = true;
                    chan[i].keyOff = false;
                    chan[i].keyOn = true;
                    oldWrites[0x30 + i] = -1;
                }
                chan[i].insChanged = true;
            }
        }
        properDrums = mode;
        drumState = 0;
    }

    private static int fixed(int f) {
        return (f & 511) << (f >> 9);
    }

    /** an operator command on the modulator (0), the carrier (else) or both (negative) */
    private interface OpSet {
        void set(DivInstrument.FM.Operator op);
    }

    private void bothOps(DivCommand c, OpSet s) {
        DivInstrument.FM.Operator mod = chan[c.chan].state.op[0];
        DivInstrument.FM.Operator car = chan[c.chan].state.op[1];
        if (c.value < 0) {
            s.set(mod);
            s.set(car);
        } else if (c.value == 0) {
            s.set(mod);
        } else {
            s.set(car);
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        boolean noDrumChan = c.chan >= 9 && !properDrums;
        switch (c.cmd) {
            case NOTE_ON: {
                if (noDrumChan) return 0;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_OPLL);
                if (ch.insChanged) {
                    ch.state.copyFrom(ins.fm);
                }
                ch.macroInit(ins);
                if (!ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }

                if (c.chan >= 6 && properDrums) {
                    ch.insChanged = false;
                    drumActivated[c.chan - 6] = true;
                    if (c.value != NOTE_NULL) {
                        if (ch.state.opllPreset == 16 && ch.state.fixedDrums) {
                            if (fixedAll) {
                                chan[6].fixedFreq = fixed(ch.state.kickFreq);
                                chan[7].fixedFreq = fixed(ch.state.snareHatFreq);
                                chan[8].fixedFreq = fixed(ch.state.tomTopFreq);
                                chan[9].fixedFreq = fixed(ch.state.tomTopFreq);
                                chan[10].fixedFreq = fixed(ch.state.snareHatFreq);
                                chan[7].freqChanged = true;
                                chan[8].freqChanged = true;
                                chan[9].freqChanged = true;
                            } else {
                                switch (c.chan) {
                                    case 6 -> ch.fixedFreq = fixed(ch.state.kickFreq);
                                    case 7, 10 -> ch.fixedFreq = fixed(ch.state.snareHatFreq);
                                    case 8, 9 -> ch.fixedFreq = fixed(ch.state.tomTopFreq);
                                    default -> {}
                                }
                            }
                        } else {
                            ch.baseFreq = ch.calcBaseFreq(c.value);
                        }
                        ch.note = c.value;
                        ch.freqChanged = true;
                    }
                    ch.keyOn = true;
                    ch.active = true;
                    writeDrumVols();
                    break;
                }

                commitState(c.chan, ins);
                ch.insChanged = false;

                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.note = c.value;

                    if (c.chan >= 6 && crapDrums) {
                        int v = 15 - (ch.outVol * (15 - ch.state.op[1].tl)) / 15;
                        switch (ch.note % 12) {
                            case 0 -> drumVol[0] = v;
                            case 1 -> drumVol[1] = v;
                            case 2 -> drumVol[2] = v;
                            case 3 -> drumVol[3] = v;
                            default -> drumVol[4] = v;
                        }
                        writeDrumVols();
                    }
                    ch.freqChanged = true;
                }
                ch.keyOn = true;
                ch.active = true;
                break;
            }
            case NOTE_OFF:
                if (noDrumChan) return 0;
                ch.keyOff = true;
                ch.keyOn = false;
                ch.freqChanged = true;
                ch.active = false;
                break;
            case NOTE_OFF_ENV:
                if (noDrumChan) return 0;
                ch.keyOff = true;
                ch.keyOn = false;
                ch.freqChanged = true;
                ch.active = false;
                ch.std.release();
                break;
            case ENV_RELEASE:
                if (noDrumChan) return 0;
                ch.std.release();
                break;
            case VOLUME:
                if (noDrumChan) return 0;
                ch.vol = c.value;
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                if (c.chan >= 6 && properDrums) {
                    drumVol[c.chan - 6] = 15 - ch.outVol;
                    writeDrumVols();
                    break;
                } else if (c.chan < 6 || !crapDrums) {
                    if (c.chan < 9) writeVolPreset(c.chan);
                }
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
                if (noDrumChan) return 0;
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                if (noDrumChan) return 0;
                int destFreq = ch.calcBaseFreq(c.value2);
                int newFreq;
                boolean return2 = false;
                int mul = 1;
                if (parent.song.compatFlags.linearPitch == 0) {
                    mul = octave(ch.baseFreq, ch.state.block);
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
                if (noDrumChan) return 0;
                if (c.chan < 6 || (!crapDrums && !properDrums)) {
                    if (ch.insChanged) {
                        DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_OPLL);
                        commitState(c.chan, ins);
                        ch.insChanged = false;
                    }
                }
                ch.baseFreq = ch.calcBaseFreq(c.value);
                ch.note = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                if (c.chan >= 6 && (crapDrums || properDrums)) break;
                if (c.chan >= 9) break;
                ch.state.opllPreset = c.value & 15;
                writeVolPreset(c.chan);
                break;
            case FM_FB:
                if (noDrumChan) return 0;
                ch.state.fb = c.value & 7;
                writeReg3(ch);
                break;
            case FM_MULT:
                if (noDrumChan) return 0;
                if (c.value == 0) {
                    ch.state.op[0].mult = c.value2 & 15;
                    writeOpReg0(0, ch.state.op[0]);
                } else {
                    ch.state.op[1].mult = c.value2 & 15;
                    writeOpReg0(1, ch.state.op[1]);
                }
                break;
            case FM_TL:
                if (noDrumChan) return 0;
                if (c.value == 0) {
                    DivInstrument.FM.Operator mod = ch.state.op[0];
                    mod.tl = c.value2 & 63;
                    rWrite(0x02, (mod.ksl << 6) | (mod.tl & 63));
                } else {
                    ch.state.op[1].tl = c.value2 & 15;
                    if (c.chan < 9) writeVolPreset(c.chan);
                }
                break;
            case FM_AR:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.ar = c.value2 & 15);
                rWrite(0x04, (ch.state.op[0].ar << 4) | ch.state.op[0].dr);
                rWrite(0x05, (ch.state.op[1].ar << 4) | ch.state.op[1].dr);
                break;
            case FM_DR:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.dr = c.value2 & 15);
                rWrite(0x04, (ch.state.op[0].ar << 4) | ch.state.op[0].dr);
                rWrite(0x05, (ch.state.op[1].ar << 4) | ch.state.op[1].dr);
                break;
            case FM_SL:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.sl = c.value2 & 15);
                rWrite(0x06, (ch.state.op[0].sl << 4) | ch.state.op[0].rr);
                rWrite(0x07, (ch.state.op[1].sl << 4) | ch.state.op[1].rr);
                break;
            case FM_RR:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.rr = c.value2 & 15);
                rWrite(0x06, (ch.state.op[0].sl << 4) | ch.state.op[0].rr);
                rWrite(0x07, (ch.state.op[1].sl << 4) | ch.state.op[1].rr);
                break;
            case FM_AM:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.am = c.value2 & 1);
                writeOpReg0(0, ch.state.op[0]);
                writeOpReg0(1, ch.state.op[1]);
                break;
            case FM_VIB:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.vib = c.value2 & 1);
                writeOpReg0(0, ch.state.op[0]);
                writeOpReg0(1, ch.state.op[1]);
                break;
            case FM_KSR:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.ksr = c.value2 & 1);
                writeOpReg0(0, ch.state.op[0]);
                writeOpReg0(1, ch.state.op[1]);
                break;
            case FM_SUS:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.ssgEnv = c.value2 != 0 ? 8 : 0);
                writeOpReg0(0, ch.state.op[0]);
                writeOpReg0(1, ch.state.op[1]);
                break;
            case FM_RS:
                if (noDrumChan) return 0;
                bothOps(c, op -> op.ksl = c.value2 & 3);
                rWrite(0x02, (ch.state.op[0].ksl << 6) | (ch.state.op[0].tl & 63));
                writeReg3(ch);
                break;
            case FM_EXTCH:
                if (!properDrumsSys) break;
                if ((properDrums ? 1 : 0) == c.value) break;
                switchMode(c.value != 0);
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
                return 15;
            case PRE_PORTA:
                if (noDrumChan) return 0;
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 9; i++) {
            if (i >= 6 && properDrums) continue;
            Channel c = chan[i];
            if (c.state.opllPreset == 0 && i == lastCustomMemory) {
                writeCustomPatch(c);
            }
            writeVolPreset(i);
            if (c.active) {
                c.keyOn = true;
                c.freqChanged = true;
                c.insChanged = true;
            }
        }
        if (crapDrums) {
            writeCrapDrumFreqs();
        }
        if (properDrums) {
            writeDrumVols();
            if (lastFreqSH == 0) {
                chan[7].freqChanged = true;
            } else if (lastFreqSH == 1) {
                chan[10].freqChanged = true;
            }
            if (lastFreqTT == 0) {
                chan[8].freqChanged = true;
            } else if (lastFreqTT == 1) {
                chan[9].freqChanged = true;
            }
            chan[6].freqChanged = true;
        }
        drumState = 0;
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
    public int mapVelocity(int ch, float vel) {
        if (vel == 0) return 0;
        if (vel >= 1.0) return 15;
        return (int) Math.clamp(Math.round(16.0 - (14.0 - (Math.log(vel * 127.0) / Math.log(2)) * 2.0)), 0, 15);
    }

    @Override
    public float getGain(int ch, int vol) {
        if (vol == 0) return 0;
        return (float) (1.0 / Math.pow(10.0, (15 - vol) * 3.0 / 20.0));
    }

    private void softReset() {
        for (int i = 0; i < 9; i++) {
            immWrite(0x20 + i, 0);
            immWrite(0x30 + i, 0);
            immWrite(0x10 + i, 0);
        }
    }

    @Override
    public void reset() {
        if (dumpWrites) {
            softReset();
        }
        for (int i = 0; i < 11; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].vol = 15;
            chan[i].outVol = 15;
        }
        Arrays.fill(oldWrites, -1);
        Arrays.fill(pendingWrites, -1);

        drumState = 0;
        lastCustomMemory = -1;
        for (int i = 0; i < 5; i++) {
            drumVol[i] = 0;
            drumActivated[i] = true;
        }
        crapDrums = false;
        properDrums = properDrumsSys;
        lastFreqSH = -1;
        lastFreqTT = -1;

        if (properDrums) {
            immWrite(0x0e, 0x20);
        }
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
        for (int i = 0; i < 11; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 11; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffff, false, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfff;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    @Override
    public int getPortaFloor(int ch) {
        return ch > 5 ? 72 : 60;
    }

    @Override
    public float getPostAmp() {
        return 1.5f;
    }

    @Override
    public void setFlags(DivConfig flags) {
        int clockSel = flags.getInt("clockSel", 0);
        if (clockSel == 3) {
            chipClock = (int) (COLOR_NTSC / 2.0);
        } else if (clockSel == 2) {
            chipClock = 4000000;
        } else if (clockSel == 1) {
            chipClock = (int) (COLOR_PAL * 4.0 / 5.0);
        } else {
            chipClock = (int) COLOR_NTSC;
        }
        checkCustomClock(flags);
        patchSet = flags.getInt("patchSet", 0);
        rate = chipClock / 36;
        noTopHatFreq = flags.getBool("noTopHatFreq", false);
        fixedAll = flags.getBool("fixedAll", true);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        patchSet = 0;
        for (int i = 0; i < 11; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 11;
    }
}
