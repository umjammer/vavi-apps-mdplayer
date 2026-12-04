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
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.lynx.Mikey;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Atari Lynx, Mikey (port of platform/lynx.cpp). It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformLynx extends DivDispatch {

    private static final int CHIP_FREQBASE = 16000000;

    private static final int[] DUTY_DIVIDERS = {
            1, 2, 4, 3, 6, 7, 7, 4, 8, 15, 6, 14, 15, 12, 14, 5,
            10, 21, 31, 28, 31, 30, 12, 31, 21, 8, 30, 31, 28, 31, 31, 6,
            12, 63, 14, 62, 9, 28, 62, 15, 14, 42, 8, 21, 62, 63, 15, 60,
            63, 20, 42, 63, 28, 12, 63, 62, 62, 63, 21, 24, 15, 62, 60, 7,
            16, 63, 30, 254, 217, 84, 186, 217, 12, 254, 28, 15, 254, 51, 255, 84,
            217, 120, 210, 63, 60, 255, 255, 254, 254, 217, 63, 252, 17, 42, 124, 85,
            30, 254, 24, 217, 210, 21, 255, 252, 28, 217, 10, 186, 63, 124, 254, 255,
            186, 255, 255, 56, 255, 70, 36, 30, 255, 60, 254, 85, 124, 85, 21, 254,
            22, 1533, 2047, 868, 1953, 2046, 420, 651, 1533, 2044, 2046, 2047, 1016, 1785, 105, 126,
            595, 630, 204, 1533, 1302, 2047, 2047, 2044, 2044, 119, 372, 1778, 1953, 120, 682, 1905,
            595, 868, 510, 2047, 2044, 762, 279, 682, 210, 1953, 595, 1524, 1533, 210, 248, 635,
            60, 2047, 2047, 62, 1905, 2044, 2046, 42, 2047, 510, 252, 1905, 1778, 2047, 1533, 1016,
            1953, 1860, 1778, 219, 48, 1905, 2047, 1778, 682, 2047, 465, 1020, 1785, 126, 2044, 434,
            2044, 63, 2047, 2046, 2047, 280, 30, 1953, 210, 682, 868, 89, 2046, 2047, 2047, 1524,
            1302, 1785, 2047, 1860, 2047, 2046, 1016, 372, 2047, 84, 630, 70, 252, 2047, 1533, 682,
            1905, 2046, 372, 1905, 90, 1533, 217, 168, 340, 2047, 2047, 1302, 1533, 28, 186, 2047,
            24, 3255, 126, 1190, 45, 4092, 178, 315, 28, 438, 124, 315, 3570, 255, 1023, 2044,
            819, 1016, 930, 3937, 1260, 1302, 511, 4094, 3810, 819, 195, 2604, 1023, 4094, 84, 1365,
            18, 3810, 56, 1023, 42, 3937, 819, 4092, 124, 4095, 30, 4094, 85, 1524, 3906, 63,
            3906, 1023, 3255, 120, 4095, 3570, 1020, 3937, 2667, 3556, 4094, 195, 2044, 4095, 4095, 762,
            28, 1302, 84, 4095, 3906, 1023, 255, 292, 16, 1085, 42, 3066, 315, 3556, 4094, 4095,
            3066, 4095, 3937, 372, 511, 4094, 620, 1302, 273, 504, 1190, 819, 4092, 4095, 1023, 210,
            124, 1023, 126, 3570, 3937, 252, 438, 4095, 30, 4094, 120, 4095, 4094, 255, 63, 1020,
            4095, 1364, 558, 2667, 420, 4095, 105, 1270, 1190, 3255, 93, 1016, 91, 372, 4092, 3937,
            3255, 44, 3066, 1365, 1736, 510, 91, 4094, 1302, 511, 3937, 420, 105, 3906, 4092, 819,
            252, 585, 255, 210, 3937, 1016, 3570, 1023, 455, 3066, 2044, 1365, 4094, 126, 2667, 4092,
            3810, 93, 63, 1364, 1365, 3906, 120, 28, 1023, 2044, 238, 4095, 3556, 255, 4095, 372,
            511, 1190, 1260, 1023, 3066, 255, 819, 408, 2044, 255, 1302, 4094, 455, 2604, 4094, 585,
            438, 511, 455, 292, 455, 434, 1364, 102, 1085, 204, 3570, 255, 240, 4095, 93, 4094,
            3937, 4094, 84, 63, 4094, 315, 819, 140, 1260, 3937, 4095, 3066, 2667, 680, 4094, 511,
            4095, 2044, 178, 1023, 1020, 819, 21, 3810, 4094, 20, 1023, 3556, 3937, 210, 2040, 273,
            252, 2667, 4095, 3906, 63, 124, 930, 455, 510, 4094, 4092, 511, 3570, 4095, 30, 744,
    };

    /** furnace's MikeyFreqDiv */
    private static final class FreqDiv {
        int clockDivider, backup; // unsigned chars

        FreqDiv(int frequency) {
            int clamped = Math.clamp(frequency, 36, 16383);
            int top = 32 - Integer.numberOfLeadingZeros(clamped);
            if (top > 8) {
                clockDivider = (top - 8) & 0xff;
                int b = (clamped >> (top - 8)) - 1;
                if ((clamped & ((1 << (top - 8)) - 1) & (1 << (top - 9))) != 0) b++;
                backup = b & 0xff;
            } else {
                clockDivider = 0;
                backup = (clamped - 1) & 0xff;
            }
        }
    }

    /** furnace's MikeyDuty */
    private static final class Duty {
        final int intFeedback7, feedback, val;

        Duty(int duty) {
            val = duty;
            intFeedback7 = (((duty & 0x40) << 1) | ((duty & 0x200) >> 4)) & 0xff;
            feedback = ((duty & 0x3f) | ((duty & 0x180) >> 1)) & 0xff;
        }
    }

    static class Channel extends SharedChannel {
        FreqDiv fd = new FreqDiv(0);
        Duty duty = new Duty(0);
        int actualNote, lfsr, sample = -1, samplePos, sampleAccum, sampleFreq;
        int pan = 0xff;
        boolean pcm, setPos, updateLFSR;
        int macroVolMul = 127;

        Channel(boolean linear) {
            super(127, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private boolean tuned;
    private Mikey mikey;
    private final WriteQueue writes = new WriteQueue(512);
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        qWrite(writes, a & 0xff, v & 0xff);
    }

    private void writeVolume(int ch, int v) { w(0x20 + (ch << 3), v); }
    private void writeFeedback(int ch, int v) { w(0x21 + (ch << 3), v); }
    private void writeOutput(int ch, int v) { w(0x22 + (ch << 3), v); }
    private void writeLfsr(int ch, int v) { w(0x23 + (ch << 3), v); }
    private void writeBackup(int ch, int v) { w(0x24 + (ch << 3), v); }
    private void writeControl(int ch, int v) { w(0x25 + (ch << 3), v); }
    private void writeOther(int ch, int v) { w(0x27 + (ch << 3), v); }
    private void writeAtten(int ch, int v) { w(0x40 + ch, v); }

    private void processDAC(int sRate) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            if (c.pcm && c.sample >= 0 && c.sample < parent.song.sample.size()) {
                c.sampleAccum -= c.sampleFreq;
                while (c.sampleAccum < 0) {
                    c.sampleAccum += sRate;
                    DivSample s = parent.getSample(c.sample);
                    if (s != null) {
                        byte[] d8 = s.data8();
                        if (isMuted[i]) {
                            writeOutput(i, 0);
                        } else if (c.samplePos < 0 || c.samplePos >= s.samples || d8 == null || c.samplePos >= d8.length) {
                            writeOutput(i, 0);
                        } else {
                            writeOutput(i, Math.clamp((d8[c.samplePos] * c.outVol) >> 7, -128, 127));
                        }
                        c.samplePos++;
                        if (s.isLoopable() && c.samplePos >= s.loopEnd) {
                            c.samplePos = s.loopStart;
                        } else if (c.samplePos >= s.samples) {
                            c.sample = -1;
                        }
                    }
                    if (c.sample < 0) { // furnace goes on with its null sample: silence
                        while (c.sampleAccum < 0) {
                            c.sampleAccum += sRate;
                            writeOutput(i, 0);
                            c.samplePos++;
                        }
                    }
                }
            }
        }
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            processDAC(rate);
            while (!writes.isEmpty()) {
                mikey.write(writes.addr(), writes.val());
                writes.pop();
            }
            mikey.sampleAudio(buf, h);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                if (c.pcm) {
                    c.outVol = ((c.vol & 127) * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul;
                } else {
                    c.outVol = ((c.vol & 127) * Math.min(127, c.std.vol.val)) >> 7;
                }
                writeVolume(i, isMuted[i] ? 0 : c.outVol & 127);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                    c.freqChanged = true;
                }
            }
            if (c.std.panL.had) {
                c.pan &= 0x0f;
                c.pan |= (c.std.panL.val & 15) << 4;
            }
            if (c.std.panR.had) {
                c.pan &= 0xf0;
                c.pan |= c.std.panR.val & 15;
            }
            if (c.std.panL.had || c.std.panR.had) {
                writeAtten(i, c.pan);
            }
            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -32768, 32767);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.std.ex1.had) {
                c.lfsr = c.std.ex1.val & 0xfff;
                c.freqChanged = true;
                c.updateLFSR = true;
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1) {
                    if (c.pcm && c.sample >= 0 && c.sample < parent.song.sample.size()) {
                        c.sampleAccum = 0;
                        if (c.setPos) {
                            c.setPos = false;
                        } else {
                            c.samplePos = 0;
                        }
                    }
                    c.freqChanged = true;
                    c.updateLFSR = true;
                }
            }
            if (c.freqChanged) {
                if (c.pcm) {
                    c.freq = c.calcFreq();
                    c.sampleFreq = c.freq;
                } else {
                    if (c.updateLFSR) {
                        writeLfsr(i, c.lfsr & 0xff);
                        writeOther(i, (c.lfsr & 0xf00) >> 4);
                        c.updateLFSR = false;
                    }
                    if (c.std.duty.had) {
                        c.duty = new Duty(c.std.duty.val);
                        writeFeedback(i, c.duty.feedback);
                    }
                    c.freq = c.calcFreq();
                    if (c.rawFreq) {
                        c.fd = new FreqDiv(0);
                        c.fd.clockDivider = (c.freq >> 8) & 0xff;
                        c.fd.backup = c.freq & 0xff;
                    } else {
                        c.fd = new FreqDiv(tuned ? c.freq / DUTY_DIVIDERS[c.duty.val & 0x1ff] : c.freq);
                    }
                    writeControl(i, c.fd.clockDivider | 0x18 | c.duty.intFeedback7);
                    writeBackup(i, c.fd.backup);
                }
                c.freqChanged = false;
            } else if (c.std.duty.had) {
                c.duty = new Duty(c.std.duty.val);
                if (!c.pcm) {
                    if (tuned) {
                        c.fd = new FreqDiv(c.freq / DUTY_DIVIDERS[c.duty.val & 0x1ff]);
                    }
                    writeFeedback(i, c.duty.feedback);
                    writeControl(i, c.fd.clockDivider | 0x18 | c.duty.intFeedback7);
                    if (tuned) writeBackup(i, c.fd.backup);
                }
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                boolean prevPCM = ch.pcm;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_MIKEY);
                int value = c.value;
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 127;
                ch.pcm = ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample;
                if (ch.pcm != prevPCM) {
                    if (ch.pcm) {
                        writeFeedback(c.chan, 0);
                        writeControl(c.chan, 0x18);
                        writeBackup(c.chan, 0);
                    } else {
                        ch.sampleNote = NOTE_NULL;
                        ch.sampleNoteDelta = 0;
                        writeFeedback(c.chan, ch.duty.feedback);
                        writeControl(c.chan, ch.fd.clockDivider | 0x18 | ch.duty.intFeedback7);
                        writeBackup(c.chan, ch.fd.backup);
                    }
                }
                if (ch.pcm) {
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                        ch.baseFreq = ch.calcBaseFreq(value);
                        ch.freqChanged = true;
                    } else if (ch.sampleNote != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(ch.sampleNote);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        value = ins.amiga.getFreq(ch.sampleNote);
                        ch.baseFreq = ch.calcBaseFreq(value);
                        ch.freqChanged = true;
                    }
                    ch.sampleAccum = 0;
                    if (ch.setPos) {
                        ch.setPos = false;
                    } else {
                        ch.samplePos = 0;
                    }
                }
                if (value != NOTE_NULL) {
                    if (!ch.pcm) {
                        ch.pitchTable = pitchTable;
                        ch.baseFreq = ch.calcBaseFreq(value);
                        ch.freqChanged = true;
                    }
                    ch.note = value;
                    ch.actualNote = value;
                    ch.updateLFSR = true;
                }
                ch.active = true;
                writeVolume(c.chan, isMuted[c.chan] ? 0 : ch.vol & 127);
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                writeVolume(c.chan, 0);
                writeControl(c.chan, 0);
                ch.macroInit(null);
                if (ch.pcm) ch.pcm = false;
                break;
            case LYNX_LFSR_LOAD:
                ch.freqChanged = true;
                ch.lfsr = c.value;
                ch.updateLFSR = true;
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                ch.ins = c.value;
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) ch.outVol = c.value;
                    if (ch.active && !ch.pcm) writeVolume(c.chan, isMuted[c.chan] ? 0 : ch.vol & 127);
                }
                break;
            case PANNING:
                ch.pan = (c.value & 0xf0) | (c.value2 >> 4);
                writeAtten(c.chan, ch.pan);
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) return ch.vol;
                return ch.outVol;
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
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                ch.actualNote = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_MIKEY));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                ch.samplePos = c.value;
                ch.setPos = true;
                break;
            case GET_VOLMAX:
                return 127;
            case MACRO_OFF:
                ch.std.mask(c.value, true);
                break;
            case MACRO_ON:
                ch.std.mask(c.value, false);
                break;
            case MACRO_RESTART:
                ch.std.restart(c.value);
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        if (chan[ch].active) writeVolume(ch, mute ? 0 : chan[ch].outVol & 127);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            if (chan[i].active) {
                chan[i].insChanged = true;
                chan[i].freqChanged = true;
                if (!chan[i].pcm) writeFeedback(i, chan[i].duty.feedback);
            }
            writeAtten(i, chan[i].pan);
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
    public void reset() {
        mikey = new Mikey(rate);
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        writes.clear();
        w(0x50, 0);
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public boolean keyOffAffectsPorta(int ch) {
        return true;
    }

    @Override
    public boolean getLegacyAlwaysSetVolume() {
        return false;
    }

    @Override
    public void setFlags(DivConfig flags) {
        tuned = flags.getBool("tuned", false);
        chipClock = 16000000;
        checkCustomClock(flags);
        rate = chipClock / 128;
        notifyPitchTable(-1);
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, tuned ? 8 : 64, 0x3ffffff, true, linear);
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffffff, false, linear, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void poke(int addr, int val) {
        w(addr, val);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 4; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 4;
    }
}
