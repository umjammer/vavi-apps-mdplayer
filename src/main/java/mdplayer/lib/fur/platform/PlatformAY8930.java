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
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.DivPitchTableManager;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Microchip AY8930 (port of platform/ay8930.cpp, register dump only).
 * <p>
 * registers 0x10-0x1f live in bank B, selected by bit 4 of the mode register 0x0d.
 * as in {@link PlatformAY8910}, the DAC (sample) mode is not streamed: the VGM has no AY stream.
 */
public class PlatformAY8930 extends DivDispatch {

    private static final int[] REG_PERIOD_L = {0x0b, 0x10, 0x12};
    private static final int[] REG_PERIOD_H = {0x0c, 0x11, 0x13};
    private static final int[] REG_MODE = {0x0d, 0x14, 0x15};

    static class Channel extends SharedChannel {
        int envMode, envPeriod, envSlideLow, envSlide;
        final PlatformAY8910.PSGMode curPSGMode = new PlatformAY8910.PSGMode(0);
        final PlatformAY8910.PSGMode nextPSGMode = new PlatformAY8910.PSGMode(1);
        int dacSample = -1;
        boolean dacSetPos;
        int autoEnvNum, autoEnvDen, duty = 4, autoNoiseMode, autoNoiseOff;
        int fixedFreq;

        Channel(boolean linear) {
            super(31, linear);
        }
    }

    private final Channel[] chan = new Channel[3];
    private final boolean[] isMuted = new boolean[3];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final int[] oldWrites = new int[32];
    private final int[] pendingWrites = new int[32];
    private int ayNoiseAnd, ayNoiseOr;
    private boolean bank, stereo, clockSel, ioPortA, ioPortB;
    private int portAVal, portBVal;

    private int chipDivider() {
        return clockSel ? 8 : 4;
    }

    private void rWriteP(int a, int v) {
        if (!skipRegisterWrites) pendingWrites[a] = v;
    }

    private void immWrite2(int a, int v) {
        rWrite(a, v);
    }

    private void immWrite(int a, int v) {
        if ((bank ? 1 : 0) != (a >> 4)) {
            bank = (a >> 4) != 0;
            immWrite2(0x0d, 0xa0 | ((bank ? 1 : 0) << 4) | chan[0].envMode);
        }
        if (a == 0x0d) {
            immWrite2(0x0d, 0xa0 | ((bank ? 1 : 0) << 4) | (v & 15));
        } else {
            immWrite2(a & 15, v);
        }
    }

    private void updateOutSel(boolean immediate) {
        int v = ~((chan[0].curPSGMode.getTone())
                | (chan[1].curPSGMode.getTone() << 1)
                | (chan[2].curPSGMode.getTone() << 2)
                | (chan[0].curPSGMode.getNoise() << 2)
                | (chan[1].curPSGMode.getNoise() << 3)
                | (chan[2].curPSGMode.getNoise() << 4)
                | ((ioPortA ? 0 : 1) << 6)
                | ((ioPortB ? 0 : 1) << 7)) & 0xff;
        if (immediate) {
            immWrite(0x07, v);
        } else {
            rWriteP(0x07, v);
        }
    }

    private void writeVol(int i, int vol) {
        Channel c = chan[i];
        if (isMuted[i]) {
            rWriteP(0x08 + i, 0);
        } else {
            rWriteP(0x08 + i, (vol & 31) | (c.nextPSGMode.getEnvelope() << 3));
        }
    }

    private void writeEnvPeriod(int i) {
        immWrite(REG_PERIOD_L[i], chan[i].envPeriod & 0xff);
        immWrite(REG_PERIOD_H[i], (chan[i].envPeriod >> 8) & 0xff);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = Math.min(31, c.std.vol.val) - (31 - (c.vol & 31));
                if (c.outVol < 0) c.outVol = 0;
                if ((c.nextPSGMode.val & 8) == 0) {
                    writeVol(i, c.outVol);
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
            if (c.std.duty.had) {
                rWriteP(0x06, c.std.duty.val);
            }
            if (c.std.wave.had) {
                if ((c.nextPSGMode.val & 8) == 0) {
                    c.nextPSGMode.val = c.std.wave.val & 7;
                    if (c.active) {
                        c.curPSGMode.val = c.nextPSGMode.val;
                    }
                    writeVol(i, c.outVol);
                }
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
                if (c.std.phaseReset.val == 1) {
                    if ((c.nextPSGMode.val & 8) != 0) {
                        if (c.dacSample < 0 || c.dacSample >= parent.song.sample.size()) {
                            if (dumpWrites) {
                                rWriteP(0x08 + i, 0);
                            }
                            c.dacSetPos = false;
                            c.keyOn = true;
                        }
                    }
                    oldWrites[0x08 + i] = -1;
                    oldWrites[REG_MODE[i]] = -1;
                }
            }
            if (c.std.ex1.had) { // duty
                immWrite(0x16 + i, c.std.ex1.val);
            }
            if (c.std.ex2.had) {
                c.envMode = c.std.ex2.val & 0xff;
                rWriteP(REG_MODE[i], c.envMode);
            }
            if (c.std.ex3.had) {
                c.autoEnvNum = c.std.ex3.val & 0xff;
                c.freqChanged = true;
                if (!c.std.alg.will) c.autoEnvDen = 1;
            }
            if (c.std.alg.had) {
                c.autoEnvDen = c.std.alg.val & 0xff;
                c.freqChanged = true;
                if (!c.std.ex3.will) c.autoEnvNum = 1;
            }
            if (c.std.fb.had) {
                ayNoiseAnd = c.std.fb.val & 0xff;
                immWrite(0x19, ayNoiseAnd);
            }
            if (c.std.fms.had) {
                ayNoiseOr = c.std.fms.val & 0xff;
                immWrite(0x1a, ayNoiseOr);
            }
            if (c.std.ex4.had) {
                c.fixedFreq = c.std.ex4.val & 0xffff;
                c.freqChanged = true;
            }
            if (c.std.ex5.had) {
                c.envPeriod = c.std.ex5.val & 0xffff;
                writeEnvPeriod(i);
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq = Math.clamp(c.freq, 0, 65535);
                }
                if (c.keyOn) {
                    if ((c.nextPSGMode.val & 8) == 0) {
                        c.curPSGMode.val = c.nextPSGMode.val;
                    }
                    if (c.insChanged) {
                        if (!c.std.ex1.will) immWrite(0x16 + i, c.duty);
                        c.insChanged = false;
                    }
                }
                if (c.keyOff) {
                    c.curPSGMode.val = 0;
                    rWriteP(0x08 + i, 0);
                }
                if (c.fixedFreq > 0) {
                    rWriteP(i << 1, c.fixedFreq & 0xff);
                    rWriteP(1 + (i << 1), c.fixedFreq >> 8);
                } else {
                    rWriteP(i << 1, c.freq & 0xff);
                    rWriteP(1 + (i << 1), (c.freq >> 8) & 0xff);
                }
                c.keyOn = false;
                c.keyOff = false;
                if (c.freqChanged && c.autoEnvNum > 0 && c.autoEnvDen > 0) {
                    c.envPeriod = ((c.freq * c.autoEnvDen / c.autoEnvNum) >> 4) & 0xffff;
                    writeEnvPeriod(i);
                }
                if (c.freqChanged && c.autoNoiseMode != 0) {
                    int noiseFreq = c.freq;
                    switch (c.autoNoiseMode) {
                        case 1 -> { // noise
                            noiseFreq = Math.clamp(noiseFreq + c.autoNoiseOff, 0, 255);
                            rWriteP(0x06, noiseFreq);
                        }
                        case 2 -> { // noise + OR mask
                            if (noiseFreq < 0) noiseFreq = 0;
                            int noiseDiv = (noiseFreq >> 8) + 1;
                            noiseFreq /= noiseDiv;
                            ayNoiseOr = noiseDiv & 0xff;
                            immWrite(0x1a, ayNoiseOr);
                            noiseFreq = Math.clamp(noiseFreq + c.autoNoiseOff, 0, 255);
                            rWriteP(0x06, noiseFreq);
                        }
                        default -> {}
                    }
                }
                c.freqChanged = false;
            }

            if (c.envSlide != 0) {
                c.envSlideLow = (short) (c.envSlideLow + c.envSlide);
                while (c.envSlideLow > 7) {
                    c.envSlideLow -= 8;
                    if (c.envPeriod < 0xffff) {
                        c.envPeriod++;
                        writeEnvPeriod(i);
                    }
                }
                while (c.envSlideLow < -7) {
                    c.envSlideLow += 8;
                    if (c.envPeriod > 0) {
                        c.envPeriod--;
                        writeEnvPeriod(i);
                    }
                }
            }
        }

        updateOutSel(false);

        for (int i = 0; i < 32; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AY8930);
                int value = c.value;
                if (ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample) {
                    ch.nextPSGMode.val |= 8;
                } else {
                    ch.nextPSGMode.val &= ~8;
                }
                if ((ch.nextPSGMode.val & 8) != 0) {
                    if (skipRegisterWrites) break;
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
                        break;
                    } else if (dumpWrites) {
                        rWriteP(0x08 + c.chan, 0);
                    }
                    ch.dacSetPos = false;
                    if (value != NOTE_NULL) {
                        ch.baseFreq = ch.calcBaseFreq(value);
                        ch.freqChanged = true;
                        ch.note = value;
                    }
                    ch.active = true;
                    ch.macroInit(ins);
                    if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                        ch.outVol = ch.vol;
                    }
                    ch.curPSGMode.val &= ~8;
                    ch.curPSGMode.val |= ch.nextPSGMode.val & 8;
                    break;
                }
                if (value != NOTE_NULL) {
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.fixedFreq = 0;
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if ((ch.nextPSGMode.val & 8) == 0) {
                    writeVol(c.chan, ch.vol);
                }
                break;
            }
            case NOTE_OFF:
                ch.dacSample = -1;
                ch.nextPSGMode.val &= ~8;
                ch.keyOff = true;
                ch.active = false;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case VOLUME:
                ch.vol = c.value;
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                if ((ch.nextPSGMode.val & 8) == 0) {
                    if (isMuted[c.chan]) {
                        rWriteP(0x08 + c.chan, 0);
                    } else if (ch.active) {
                        writeVol(c.chan, ch.vol);
                    }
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
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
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
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta);
                ch.freqChanged = true;
                break;
            case STD_NOISE_MODE:
                if (c.value < 0x10) {
                    if ((ch.nextPSGMode.val & 8) == 0) {
                        ch.nextPSGMode.val = (c.value + 1) & 7;
                        if (ch.active) {
                            ch.curPSGMode.val = ch.nextPSGMode.val;
                        }
                        if (isMuted[c.chan]) {
                            rWriteP(0x08 + c.chan, 0);
                        } else if (ch.active) {
                            writeVol(c.chan, ch.outVol);
                        }
                    }
                } else {
                    ch.duty = c.value & 15;
                    immWrite(0x16 + c.chan, ch.duty);
                }
                break;
            case STD_NOISE_FREQ:
                rWriteP(0x06, c.value);
                break;
            case AY_ENVELOPE_SET:
                ch.envMode = (c.value >> 4) & 0xff;
                rWriteP(REG_MODE[c.chan], ch.envMode);
                if ((c.value & 15) != 0) {
                    ch.nextPSGMode.val |= 4;
                } else {
                    ch.nextPSGMode.val &= ~4;
                }
                if ((ch.nextPSGMode.val & 8) == 0 && ch.active) {
                    ch.curPSGMode.val = ch.nextPSGMode.val;
                }
                writeVol(c.chan, ch.vol);
                break;
            case AY_ENVELOPE_LOW:
                ch.envPeriod = (ch.envPeriod & 0xff00) | (c.value & 0xffff);
                writeEnvPeriod(c.chan);
                break;
            case AY_ENVELOPE_HIGH:
                ch.envPeriod = ((ch.envPeriod & 0xff) | (c.value << 8)) & 0xffff;
                writeEnvPeriod(c.chan);
                break;
            case AY_ENVELOPE_SLIDE:
                ch.envSlide = (short) c.value;
                break;
            case AY_NOISE_MASK_AND:
                ayNoiseAnd = c.value & 0xff;
                immWrite(0x19, ayNoiseAnd);
                break;
            case AY_NOISE_MASK_OR:
                ayNoiseOr = c.value & 0xff;
                immWrite(0x1a, ayNoiseOr);
                break;
            case AY_AUTO_ENVELOPE:
                ch.autoEnvNum = (c.value >> 4) & 0xff;
                ch.autoEnvDen = c.value & 15;
                ch.freqChanged = true;
                break;
            case AY_AUTO_PWM:
                ch.autoNoiseMode = (c.value >> 4) & 0xff;
                ch.autoNoiseOff = c.value & 15;
                if (ch.autoNoiseOff >= 8) ch.autoNoiseOff -= 16;
                ch.freqChanged = true;
                break;
            case AY_IO_WRITE:
                if (c.value == 255) {
                    immWrite(0x1f, c.value2);
                    break;
                }
                if (c.value != 0) { // port B
                    ioPortB = true;
                    portBVal = c.value2 & 0xff;
                } else { // port A
                    ioPortA = true;
                    portAVal = c.value2 & 0xff;
                }
                updateOutSel(true);
                immWrite(14 + (c.value != 0 ? 1 : 0), c.value != 0 ? portBVal : portAVal);
                break;
            case SAMPLE_MODE:
                if (c.value > 0) {
                    ch.nextPSGMode.val |= 8;
                } else {
                    ch.nextPSGMode.val &= ~8;
                }
                if (ch.active) {
                    ch.curPSGMode.val &= ~8;
                    ch.curPSGMode.val |= ch.nextPSGMode.val & 8;
                }
                break;
            case SAMPLE_POS:
                ch.dacSetPos = true;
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
                return 31;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_AY8930));
                }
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
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        if (isMuted[ch]) {
            rWriteP(0x08 + ch, 0);
        } else if (chan[ch].active) {
            if ((chan[ch].nextPSGMode.val & 8) != 0) {
                rWriteP(0x08 + ch, 0);
            } else {
                writeVol(ch, chan[ch].outVol);
            }
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 3; i++) {
            chan[i].insChanged = true;
            chan[i].curPSGMode.val &= ~8;
            chan[i].nextPSGMode.val &= ~8;
            writeEnvPeriod(i);
            immWrite(REG_MODE[i], chan[i].envMode);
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
    public int mapVelocity(int ch, float vel) {
        return (int) Math.round(31.0 * Math.pow(vel, 0.22));
    }

    @Override
    public void reset() {
        for (int i = 0; i < 3; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].vol = 31;
        }
        if (dumpWrites) {
            rWriteP(0x0d, 0);
            rWriteP(0x0d, 0xa0);
        }
        for (int i = 0; i < 32; i++) {
            oldWrites[i] = -1;
            pendingWrites[i] = -1;
        }
        ayNoiseAnd = 2;
        ayNoiseOr = 0;
        bank = false;
        ioPortA = false;
        ioPortB = false;
        portAVal = 0;
        portBVal = 0;

        immWrite(0x0d, 0xa0);
        immWrite(0x19, 2); // and mask
        immWrite(0x1a, 0x00); // or mask
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 3; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        samplePitchTable.update(chan, parent.song.tuning, chipClock, chipDivider(), 0xffff, true, linear, sample);
        if (sample == -1) {
            pitchTable.init(parent.song.tuning, chipClock, chipDivider(), 0xffff, true, linear);
        }
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        clockSel = flags.getBool("halfClock", false);
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 1 -> (int) (COLOR_PAL * 2.0 / 5.0);
            case 2 -> 1750000;
            case 3 -> 2000000;
            case 4 -> 1500000;
            case 5 -> 1000000;
            case 6 -> (int) (COLOR_NTSC / 4.0);
            case 7 -> (int) (COLOR_PAL * 3.0 / 8.0);
            case 8 -> (int) (COLOR_PAL * 3.0 / 16.0);
            case 9 -> (int) (COLOR_PAL / 4.0);
            case 10 -> 2097152;
            case 11 -> (int) COLOR_NTSC;
            case 12 -> 3600000;
            case 13 -> 20000000 / 16;
            case 14 -> 1536000;
            default -> (int) (COLOR_NTSC / 2.0);
        };
        checkCustomClock(flags);
        rate = chipClock / 4;
        stereo = flags.getBool("stereo", false);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 3; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 3;
    }
}
