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
import mdplayer.lib.vgm.VgmExt;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * tildearrow's Sound Unit (port of platform/su.cpp), dumped as {@link VgmExt#SOUND_UNIT}.
 * <p>
 * the registers are the chip's 256 bytes (32 a channel); the sample memory goes out as a data block.
 */
public class PlatformSoundUnit extends DivDispatch {

    private static final int CHIP_DIVIDER = 2;
    private static final int CHIP_FREQBASE = 524288;

    static class Channel extends SharedChannel {
        int cutoff = 16383, baseCutoff = 16380, res, control, hasOffset, sample = -1;
        int pan; // s8
        int duty = 63; // u8
        boolean pcm, phaseReset, filterPhaseReset, switchRoles;
        boolean pcmLoop, timerSync, freqSweep, volSweep, cutSweep, released;
        int freqSweepP, volSweepP, cutSweepP; // u16
        int freqSweepB, volSweepB, cutSweepB; // u8
        int freqSweepV, volSweepV, cutSweepV; // u8
        int syncTimer; // u16
        int wave;
        int hwSeqPos; // u16
        int hwSeqDelay; // s16
        int cutoffSlide, pwSlide; // s16
        int virtualDuty; // s16

        Channel(boolean linear) {
            super(127, linear);
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final DivPitchTable roleSwitchedPitchTable = new DivPitchTable();
    private final DivPitchTableManager roleSwitchedSamplePitchTable = new DivPitchTableManager();
    private boolean sampleMemSize, pdm;
    private int initIlCtrl, initIlSize, initFil1, initEchoVol;
    private int[] sampleOffSU = new int[0];
    private final byte[] sampleMem = new byte[65536];
    private int sampleMemLen;
    private int sysIDCache;

    private void chWrite(int c, int a, int v) {
        rWrite((c << 5) | a, v);
    }

    private void writeControl(int ch) {
        Channel c = chan[ch];
        chWrite(ch, 0x04, (c.wave & 7) | ((c.pcm ? 1 : 0) << 3) | (c.control << 4));
    }

    private void writeControlUpper(int ch) {
        Channel c = chan[ch];
        chWrite(ch, 0x05, (c.phaseReset ? 1 : 0) | ((c.filterPhaseReset ? 1 : 0) << 1) | ((c.pcmLoop ? 1 : 0) << 2)
                | ((c.timerSync ? 1 : 0) << 3) | ((c.freqSweep ? 1 : 0) << 4) | ((c.volSweep ? 1 : 0) << 5) | ((c.cutSweep ? 1 : 0) << 6));
        c.phaseReset = false;
        c.filterPhaseReset = false;
    }

    private void writeCutoff(int i) {
        chWrite(i, 0x06, chan[i].cutoff & 0xff);
        chWrite(i, 0x07, chan[i].cutoff >> 8);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            c.std.next();
            if (sysTick) {
                if (c.pwSlide != 0) {
                    c.virtualDuty = (short) (c.virtualDuty - c.pwSlide);
                    c.virtualDuty = Math.clamp(c.virtualDuty, 0, 0xfff);
                    c.duty = (c.virtualDuty >> 5) & 0xff;
                    chWrite(i, 0x08, c.duty);
                }
                if (c.cutoffSlide != 0) {
                    c.cutoff += c.cutoffSlide * 4;
                    c.cutoff = Math.clamp(c.cutoff, 0, 0x3fff);
                    writeCutoff(i);
                }
            }
            if (c.std.vol.had) {
                DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_SU);
                if (ins.type == DivInstrument.INS_AMIGA) {
                    c.outVol = ((c.vol & 127) * Math.min(64, c.std.vol.val)) >> 6;
                } else {
                    c.outVol = ((c.vol & 127) * Math.min(127, c.std.vol.val)) >> 7;
                }
                chWrite(i, 0x02, c.outVol);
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
                c.duty = c.std.duty.val & 0xff;
                c.virtualDuty = (short) (c.duty << 5);
                chWrite(i, 0x08, c.duty);
            }
            if (c.std.wave.had) {
                c.wave = c.std.wave.val & 7;
                writeControl(i);
            }
            if (c.std.phaseReset.had) {
                c.phaseReset = c.std.phaseReset.val != 0;
                writeControlUpper(i);
            }
            if (c.std.panL.had) {
                c.pan = (byte) c.std.panL.val;
                chWrite(i, 0x03, c.pan);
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
                c.cutoff = ((c.std.ex1.val & 16383) * c.baseCutoff) / 16380;
                writeCutoff(i);
            }
            if (c.std.ex2.had) {
                c.res = c.std.ex2.val;
                chWrite(i, 0x09, c.res);
            }
            if (c.std.ex3.had) {
                c.control = c.std.ex3.val & 15;
                writeControl(i);
            }
            if (c.std.ex4.had) {
                c.syncTimer = c.std.ex4.val & 65535;
                c.timerSync = c.syncTimer > 0;
                if (c.switchRoles) {
                    chWrite(i, 0x00, c.syncTimer & 0xff);
                    chWrite(i, 0x01, c.syncTimer >> 8);
                } else {
                    chWrite(i, 0x1e, c.syncTimer & 0xff);
                    chWrite(i, 0x1f, c.syncTimer >> 8);
                }
                writeControlUpper(i);
            }

            // run hardware sequence
            if (c.active) {
                c.hwSeqDelay = (short) (c.hwSeqDelay - 1);
                if (c.hwSeqDelay <= 0) {
                    c.hwSeqDelay = 0;
                    DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_SU);
                    DivInstrument.SoundUnit su = ins.su;
                    int hwSeqCount = 0;
                    while (c.hwSeqPos < su.hwSeqLen && hwSeqCount < 8) {
                        boolean leave = false;
                        int bound = su.hwSeqBound[c.hwSeqPos] & 0xff;
                        int val = su.hwSeqVal[c.hwSeqPos] & 0xff;
                        int speed = su.hwSeqSpeed[c.hwSeqPos] & 0xffff;
                        switch (su.hwSeqCmd[c.hwSeqPos]) {
                            case DivInstrument.SoundUnit.HWCMD_VOL:
                                c.volSweepP = speed;
                                c.volSweepV = val;
                                c.volSweepB = bound;
                                c.volSweep = val > 0;
                                chWrite(i, 0x14, c.volSweepP & 0xff);
                                chWrite(i, 0x15, c.volSweepP >> 8);
                                chWrite(i, 0x16, c.volSweepV);
                                chWrite(i, 0x17, c.volSweepB);
                                writeControlUpper(i);
                                break;
                            case DivInstrument.SoundUnit.HWCMD_PITCH:
                                c.freqSweepP = speed;
                                c.freqSweepV = val;
                                c.freqSweepB = bound;
                                c.freqSweep = val > 0;
                                chWrite(i, 0x10, c.freqSweepP & 0xff);
                                chWrite(i, 0x11, c.freqSweepP >> 8);
                                chWrite(i, 0x12, c.freqSweepV);
                                chWrite(i, 0x13, c.freqSweepB);
                                writeControlUpper(i);
                                break;
                            case DivInstrument.SoundUnit.HWCMD_CUT:
                                c.cutSweepP = speed;
                                c.cutSweepV = val;
                                c.cutSweepB = bound;
                                c.cutSweep = val > 0;
                                chWrite(i, 0x18, c.cutSweepP & 0xff);
                                chWrite(i, 0x19, c.cutSweepP >> 8);
                                chWrite(i, 0x1a, c.cutSweepV);
                                chWrite(i, 0x1b, c.cutSweepB);
                                writeControlUpper(i);
                                break;
                            case DivInstrument.SoundUnit.HWCMD_WAIT:
                                c.hwSeqDelay = (short) ((val + 1) * parent.tickMult);
                                leave = true;
                                break;
                            case DivInstrument.SoundUnit.HWCMD_WAIT_REL:
                                if (!c.released) {
                                    c.hwSeqPos = (c.hwSeqPos - 1) & 0xffff;
                                    leave = true;
                                }
                                break;
                            case DivInstrument.SoundUnit.HWCMD_LOOP:
                                c.hwSeqPos = (val - 1) & 0xffff;
                                break;
                            case DivInstrument.SoundUnit.HWCMD_LOOP_REL:
                                if (!c.released) {
                                    c.hwSeqPos = (val - 1) & 0xffff;
                                }
                                break;
                        }
                        c.hwSeqPos = (c.hwSeqPos + 1) & 0xffff;
                        if (leave) break;
                        hwSeqCount++;
                    }
                }
            }

            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq < 0) c.freq = 0;
                    if (c.freq > 65535) c.freq = 65535;
                }
                if (c.switchRoles) {
                    chWrite(i, 0x1e, c.freq & 0xff);
                    chWrite(i, 0x1f, c.freq >> 8);
                } else {
                    chWrite(i, 0x00, c.freq & 0xff);
                    chWrite(i, 0x01, c.freq >> 8);
                }
                if (c.keyOn) {
                    if (c.pcm) {
                        int sNum = c.sample;
                        DivSample sample = parent.getSample(sNum);
                        if (sNum >= 0 && sNum < parent.song.sample.size()) {
                            int sampleEnd = sampleOffSU[sNum] + sample.getLoopEndPosition();
                            int off = sampleOffSU[sNum] + c.hasOffset;
                            c.hasOffset = 0;
                            if (sampleEnd >= getSampleMemCapacity(0)) sampleEnd = getSampleMemCapacity(0) - 1;
                            chWrite(i, 0x0a, off & 0xff);
                            chWrite(i, 0x0b, off >> 8);
                            chWrite(i, 0x0c, sampleEnd & 0xff);
                            chWrite(i, 0x0d, sampleEnd >> 8);
                            if (sample.isLoopable()) {
                                int sampleLoop = sampleOffSU[sNum] + sample.getLoopStartPosition();
                                if (sampleLoop >= getSampleMemCapacity(0)) sampleLoop = getSampleMemCapacity(0) - 1;
                                chWrite(i, 0x0e, sampleLoop & 0xff);
                                chWrite(i, 0x0f, sampleLoop >> 8);
                                c.pcmLoop = true;
                            } else {
                                c.pcmLoop = false;
                            }
                            writeControl(i);
                            writeControlUpper(i);
                        }
                    }
                }
                if (c.keyOff) {
                    chWrite(i, 0x02, 0);
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SU);
                boolean isPcm = ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample;
                ch.switchRoles = ins.su.switchRoles;
                if (ch.pcm && !isPcm) {
                    ch.pcm = false;
                    writeControl(c.chan);
                    writeControlUpper(c.chan);
                }
                ch.pcm = isPcm;
                if (ch.pcm) {
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = ch.switchRoles ? roleSwitchedSamplePitchTable.get(ch.sample) : samplePitchTable.get(ch.sample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    }
                } else {
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                    ch.pitchTable = ch.switchRoles ? roleSwitchedPitchTable : pitchTable;
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.released = false;
                ch.hwSeqPos = 0;
                ch.hwSeqDelay = 0;
                chWrite(c.chan, 0x02, ch.vol);
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.hwSeqPos = 0;
                ch.hwSeqDelay = 0;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                ch.released = true;
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.ins = c.value;
                    ch.insChanged = true;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        if (ch.active) chWrite(c.chan, 0x02, ch.outVol);
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) {
                    return ch.vol;
                }
                return ch.outVol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                ch.wave = c.value & 7;
                writeControl(c.chan);
                break;
            case STD_NOISE_MODE:
                ch.duty = c.value & 127;
                ch.virtualDuty = (short) (ch.duty << 5);
                chWrite(c.chan, 0x08, ch.duty);
                break;
            case C64_RESONANCE:
                ch.res = c.value;
                chWrite(c.chan, 0x09, ch.res);
                break;
            case C64_FILTER_MODE:
                ch.control = c.value & 15;
                break;
            case SU_SWEEP_PERIOD_LOW:
                switch (c.value) {
                    case 0 -> {
                        ch.freqSweepP = (ch.freqSweepP & 0xff00) | (c.value2 & 0xffff);
                        chWrite(c.chan, 0x10, ch.freqSweepP & 0xff);
                    }
                    case 1 -> {
                        ch.volSweepP = (ch.volSweepP & 0xff00) | (c.value2 & 0xffff);
                        chWrite(c.chan, 0x14, ch.volSweepP & 0xff);
                    }
                    case 2 -> {
                        ch.cutSweepP = (ch.cutSweepP & 0xff00) | (c.value2 & 0xffff);
                        chWrite(c.chan, 0x18, ch.cutSweepP & 0xff);
                    }
                }
                break;
            case SU_SWEEP_PERIOD_HIGH:
                switch (c.value) {
                    case 0 -> {
                        ch.freqSweepP = ((ch.freqSweepP & 0xff) | (c.value2 << 8)) & 0xffff;
                        chWrite(c.chan, 0x11, ch.freqSweepP >> 8);
                    }
                    case 1 -> {
                        ch.volSweepP = ((ch.volSweepP & 0xff) | (c.value2 << 8)) & 0xffff;
                        chWrite(c.chan, 0x15, ch.volSweepP >> 8);
                    }
                    case 2 -> {
                        ch.cutSweepP = ((ch.cutSweepP & 0xff) | (c.value2 << 8)) & 0xffff;
                        chWrite(c.chan, 0x19, ch.cutSweepP >> 8);
                    }
                }
                break;
            case SU_SWEEP_BOUND:
                switch (c.value) {
                    case 0 -> {
                        ch.freqSweepB = c.value2 & 0xff;
                        chWrite(c.chan, 0x13, ch.freqSweepB);
                    }
                    case 1 -> {
                        ch.volSweepB = c.value2 & 0xff;
                        chWrite(c.chan, 0x17, ch.volSweepB);
                    }
                    case 2 -> {
                        ch.cutSweepB = c.value2 & 0xff;
                        chWrite(c.chan, 0x1b, ch.cutSweepB);
                    }
                }
                break;
            case SU_SWEEP_ENABLE:
                switch (c.value) {
                    case 0 -> {
                        ch.freqSweepV = c.value2 & 0xff;
                        ch.freqSweep = c.value2 > 0;
                        chWrite(c.chan, 0x12, ch.freqSweepV);
                    }
                    case 1 -> {
                        ch.volSweepV = c.value2 & 0xff;
                        ch.volSweep = c.value2 > 0;
                        chWrite(c.chan, 0x16, ch.volSweepV);
                    }
                    case 2 -> {
                        ch.cutSweepV = c.value2 & 0xff;
                        ch.cutSweep = c.value2 > 0;
                        chWrite(c.chan, 0x1a, ch.cutSweepV);
                    }
                }
                writeControlUpper(c.chan);
                break;
            case SU_SYNC_PERIOD_LOW:
                ch.syncTimer = ((ch.syncTimer & 0xff00) | c.value) & 0xffff;
                ch.timerSync = ch.syncTimer > 0;
                chWrite(c.chan, 0x1e, ch.syncTimer & 0xff);
                chWrite(c.chan, 0x1f, ch.syncTimer >> 8);
                writeControlUpper(c.chan);
                break;
            case SU_SYNC_PERIOD_HIGH:
                ch.syncTimer = ((ch.syncTimer & 0xff) | (c.value << 8)) & 0xffff;
                ch.timerSync = ch.syncTimer > 0;
                chWrite(c.chan, 0x1e, ch.syncTimer & 0xff);
                chWrite(c.chan, 0x1f, ch.syncTimer >> 8);
                writeControlUpper(c.chan);
                break;
            case C64_FINE_CUTOFF:
                ch.baseCutoff = c.value * 4;
                if (!ch.std.ex1.has) {
                    ch.cutoff = ch.baseCutoff;
                    writeCutoff(c.chan);
                }
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2 + ch.sampleNoteDelta);
                boolean return2 = false;
                boolean linear = parent.song.compatFlags.linearPitch != 0;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += c.value * (linear ? 1 : (1 + (ch.baseFreq >> 9)));
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= c.value * (linear ? 1 : (1 + (ch.baseFreq >> 9)));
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
            case PANNING:
                ch.pan = (byte) (DivEngine.convertPanSplitToLinearLR(c.value, c.value2, 254) - 127);
                chWrite(c.chan, 0x03, ch.pan);
                break;
            case SAMPLE_POS:
                ch.hasOffset = c.value;
                ch.keyOn = true;
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SU));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case C64_PW_SLIDE:
                ch.pwSlide = (short) (c.value * c.value2);
                break;
            case C64_CUTOFF_SLIDE:
                ch.cutoffSlide = (short) (c.value * c.value2);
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
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 8; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chWrite(i, 0x03, chan[i].pan);
            writeControl(i);
            writeControlUpper(i);
            chWrite(i, 0x08, chan[i].duty);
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
        return DivEngine.convertPanLinearToSplit(chan[ch].pan + 127, 8, 255);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    /** the chip's own: the memory size and PDM, and a reset of its registers */
    private int config() {
        return (sampleMemSize ? 1 : 0) | (pdm ? 2 : 0);
    }

    @Override
    public void reset() {
        for (int i = 0; i < 8; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].cutoffSlide = 0;
            chan[i].pwSlide = 0;
            chan[i].virtualDuty = 0x800; // for some reason duty by default is 50%
        }
        // su->Reset()
        addWrite(VgmExt.SU_CONFIG, config());
        for (int i = 0; i < 8; i++) {
            chWrite(i, 0x08, 0x3f);
        }
        // set initial IL status
        rWrite(0x9c, initEchoVol);
        rWrite(0x9d, initIlCtrl);
        rWrite(0xbc, initIlSize);
        rWrite(0xbd, initFil1);
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 8; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffff, false, linear);
        roleSwitchedPitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0xffff, true, linear);
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE * 0.25, 0xffff, false, linear, sample);
        roleSwitchedSamplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_DIVIDER * 0.25, 0xffff, true, linear, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? sampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? (sampleMemSize ? 65536 : 8192) - ((initIlSize & 64) != 0 ? ((1 + (initIlSize & 63)) << 7) : 0) : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        Arrays.fill(sampleMem, (byte) 0);
        int n = parent.song.sample.size();
        sampleOffSU = new int[n];
        int memPos = 0;
        int capacity = getSampleMemCapacity(0);
        for (int i = 0; i < n; i++) {
            DivSample s = parent.song.sample.get(i);
            byte[] data8 = s.data8();
            if (data8 == null) continue;
            if (!s.renderOn[0][sysID]) {
                sampleOffSU[i] = 0;
                continue;
            }
            int paddedLen = s.length8();
            if (memPos >= capacity) {
                break;
            }
            if (memPos + paddedLen >= capacity) {
                System.arraycopy(data8, 0, sampleMem, memPos, Math.min(capacity - memPos, data8.length));
            } else {
                System.arraycopy(data8, 0, sampleMem, memPos, Math.min(paddedLen, data8.length));
            }
            sampleOffSU[i] = memPos;
            memPos += paddedLen;
        }
        sampleMemLen = Math.min(memPos, capacity);
        sysIDCache = sysID;
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = 1190000;
        } else {
            chipClock = 1236000;
        }
        checkCustomClock(flags);
        rate = chipClock / 4;
        boolean echoOn = flags.getBool("echo", false);
        initIlCtrl = 3 | (echoOn ? 4 : 0);
        initIlSize = (flags.getInt("echoDelay", 0) & 63) | (echoOn ? 0x40 : 0) | (flags.getBool("swapEcho", false) ? 0x80 : 0);
        initFil1 = (flags.getInt("echoFeedback", 0) | (flags.getInt("echoResolution", 0) << 4)) & 0xff;
        initEchoVol = flags.getInt("echoVol", 0) & 0xff;
        sampleMemSize = flags.getInt("sampleMemSize", 0) != 0;
        pdm = flags.getBool("pdm", false);
        renderSamples(sysIDCache);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        roleSwitchedSamplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 8; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        sysIDCache = 0;
        setFlags(flags);
        reset();
        return 8;
    }
}
