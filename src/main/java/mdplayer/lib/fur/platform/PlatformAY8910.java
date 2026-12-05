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
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * AY-3-8910 / YM2149 / Sunsoft 5B / AY8914 (port of platform/ay.cpp).
 * <p>
 * Plays on furnace's own core ({@link mdplayer.lib.ay.Ay8910}) through {@link #acquireDirect}, which also
 * runs the sample (DAC) and timer effect (TFX) modes: they write the volume register from the audio
 * callback, not on ticks, so a VGM (furnace's own export too) has none of them. An AY inside an OPN
 * (ext mode) still goes as VGM.
 */
public class PlatformAY8910 extends DivDispatch {

    private static final int[] AY8914_REG_REMAP = {0, 4, 1, 5, 2, 6, 9, 8, 11, 12, 13, 3, 7, 10, 14, 15};

    /** bit 4: timer FX, bit 3: DAC, bit 2: envelope, bit 1: noise, bit 0: tone */
    static final class PSGMode {
        int val;

        PSGMode(int v) {
            val = v;
        }

        int getTone() {
            return (val & 8) != 0 ? 0 : (val & 1);
        }

        int getNoise() {
            return (val & 8) != 0 ? 0 : (val & 2);
        }

        int getEnvelope() {
            return (val & 8) != 0 ? 0 : (val & 4);
        }
    }

    static class Channel extends SharedChannel {
        final PSGMode curPSGMode = new PSGMode(0);
        final PSGMode nextPSGMode = new PSGMode(1);
        int dacSample = -1;
        boolean dacSetPos;
        int dacPos, dacRate, dacPeriod, dacOut;
        int tfxOffset = 1, tfxDen = 1, tfxNum = 1, tfxMode, tfxLowBound, tfxPeriod, tfxOut;
        float tfxCounter;
        int autoEnvNum, autoEnvDen;
        int fixedFreq;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    protected final Channel[] chan = new Channel[3];
    protected final boolean[] isMuted = new boolean[3];
    protected final DivPitchTable pitchTable = new DivPitchTable();

    private final boolean extMode;
    private int extClock;
    private int extDiv;
    protected boolean stereo, sunsoft, intellivision, clockSel, yamaha;
    private boolean ioPortA, ioPortB;
    private int portAVal, portBVal;

    private final int[] oldWrites = new int[16];
    private final int[] pendingWrites = new int[16];
    private int ayEnvMode;
    private int ayEnvPeriod;
    private int ayEnvSlideLow;
    private int ayEnvSlide;

    public PlatformAY8910() {
        this(false, (int) COLOR_NTSC, 8);
    }

    /** for chips that have an AY inside them clocked by the host, the OPN family */
    public PlatformAY8910(boolean useExtMode, int eclk, int ediv) {
        extMode = useExtMode;
        extClock = eclk;
        extDiv = ediv;
    }

    private int regRemap(int reg) {
        return intellivision ? AY8914_REG_REMAP[reg & 0x0f] : reg & 0x0f;
    }

    private int chipDivider() {
        return extMode ? extDiv : (sunsoft || clockSel) ? 16 : 8;
    }

    /** queues a register, written by the end of the tick if it changed */
    private void rWriteP(int a, int v) {
        if (!skipRegisterWrites) pendingWrites[a] = v;
    }

    /** writes a register now: queued for the chip when it plays here (not while a VGM is made), and dumped */
    protected void immWrite(int a, int v) {
        if (!skipRegisterWrites && !dumpWrites && !extMode) writes.add(new int[] {regRemap(a), v & 0xff});
        if (!skipRegisterWrites && dumpWrites) addWrite(regRemap(a), v & 0xff);
    }

    /** furnace's (MAME's) chip of the chip type */
    private mdplayer.lib.ay.Ay8910 ay;
    private int stereoSep;
    /** the writes the chip is yet to get: register (the 8914's numbering on one), value */
    private final java.util.ArrayDeque<int[]> writes = new java.util.ArrayDeque<>();
    private final short[] ayBuf = new short[3];
    private final int[] lastOut = new int[2];

    @Override
    public boolean hasAcquire() {
        return !extMode;
    }

    @Override
    public boolean hasAcquireDirect() {
        return !extMode;
    }

    /** furnace's core plays it, not the VGM's AY (which levels and steps it otherwise) */
    @Override
    public boolean preferDirect() {
        return !extMode;
    }

    /** pow(i / 255, 0.36) * 15, rounded */
    private static final int[] DAC_LOG_TABLE_AY = new int[256];

    static {
        for (int i = 0; i < 256; i++) DAC_LOG_TABLE_AY[i] = (int) Math.round(Math.pow(i / 255.0, 0.36) * 15.0);
    }

    /** runDAC(): a sample channel's volume register, at the sample's rate */
    private void runDAC(int runRate, int advance) {
        if (runRate == 0) runRate = rate; // dacRate, MAME's core
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i];
            if (c.active && (c.curPSGMode.val & 8) != 0 && c.dacSample != -1) {
                c.dacPeriod += c.dacRate * advance;
                boolean end = false, changed = false;
                int prevOut = c.dacOut;
                while (c.dacPeriod >= runRate && !end) {
                    DivSample s = parent.getSample(c.dacSample);
                    if (s.samples <= 0 || c.dacPos < 0 || c.dacPos >= s.samples) {
                        c.dacSample = -1;
                        immWrite(0x08 + i, 0);
                        end = true;
                        break;
                    }
                    int dacData = DAC_LOG_TABLE_AY[(s.data8()[c.dacPos] ^ 0x80) & 0xff];
                    c.dacOut = c.active && !isMuted[i] ? Math.max(0, dacData - (15 - c.outVol)) : 0;
                    if (prevOut != c.dacOut) {
                        prevOut = c.dacOut;
                        changed = true;
                    }
                    c.dacPos++;
                    if (s.isLoopable() && c.dacPos >= s.loopEnd) {
                        c.dacPos = s.loopStart;
                    } else if (c.dacPos >= s.samples) {
                        c.dacSample = -1;
                        end = true;
                        break;
                    }
                    c.dacPeriod -= runRate;
                }
                if (changed && !end) {
                    if (!isMuted[i]) immWrite(0x08 + i, c.dacOut);
                }
            }
        }
    }

    /** runTFX(): the timer effects (pwm, syncbuzzer), at the timer's period */
    private void runTFX(int runRate, int advance) {
        float counterRatio = advance;
        if (runRate != 0) counterRatio = (float) ((double) rate / (double) runRate);
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i];
            if (c.active && (c.curPSGMode.val & 16) != 0 && (c.curPSGMode.val & 8) == 0) {
                if (c.tfxMode == -1 && !isMuted[i]) {
                    if (intellivision && c.curPSGMode.getEnvelope() != 0) {
                        immWrite(0x08 + i, (c.outVol & 0xc) << 2);
                    } else {
                        immWrite(0x08 + i, (c.outVol & 15) | (c.curPSGMode.getEnvelope() << 2));
                    }
                    continue;
                }
                c.tfxCounter += counterRatio;
                if (c.tfxCounter >= c.tfxPeriod) {
                    c.tfxCounter -= c.tfxPeriod;
                    switch (c.tfxMode) {
                        case 0 -> c.tfxOut ^= 1;
                        case 1 -> {
                            if (!isMuted[i]) {
                                if (intellivision && c.curPSGMode.getEnvelope() != 0) {
                                    immWrite(0x08 + i, (c.outVol & 0xc) << 2);
                                } else {
                                    immWrite(0x08 + i, (c.outVol & 15) | (c.curPSGMode.getEnvelope() << 2));
                                }
                            }
                            immWrite(0xd, ayEnvMode);
                        }
                        default -> {
                        }
                    }
                }
                if (c.tfxMode == 0) {
                    int output = c.tfxOut != 0 ? c.outVol : (c.tfxLowBound - (15 - c.outVol));
                    output = output <= 0 ? 0 : output;
                    output = output >= 15 ? 15 : output;
                    output &= 15;
                    if (!isMuted[i]) immWrite(0x08 + i, output | (c.curPSGMode.getEnvelope() << 2));
                }
            }
            int timerPeriod = c.tfxNum > 0 ? c.freq * c.tfxDen / c.tfxNum : c.freq * c.tfxDen;
            if (c.tfxNum > 0 && c.tfxDen > 0) c.tfxPeriod = timerPeriod + c.tfxOffset;
            if (clockSel || sunsoft) c.tfxPeriod = c.tfxPeriod * 2;
        }
    }

    /** checkWrites() */
    private void checkWrites() {
        while (!writes.isEmpty()) {
            int[] w = writes.poll();
            if (ay.isAy8914()) {
                ay.write8914(w[0], w[1]);
            } else {
                ay.addressW(w[0]);
                ay.dataW(w[1]);
            }
        }
    }

    /**
     * acquire_mame(): the chip in steps to its next edge, a step of 1 while writes wait. furnace's DAC and
     * TFX (sample and timer effects) are not ported, so neither bounds a step here.
     */
    @Override
    public void acquireDirect(DeltaSink bb, int len) {
        for (int i = 0; i < len; i++) {
            int advance = len - i;
            boolean careAboutEnv = false, careAboutNoise = false;
            if (!writes.isEmpty()) {
                advance = 1;
            } else {
                for (int j = 0; j < 3; j++) {
                    mdplayer.lib.ay.Ay8910.Tone t = ay.tone[j];
                    if (!ay.toneEnable(j) && t.volume != 0) {
                        int period = Math.max(1, t.period) * (ay.stepMul << 1);
                        int remain = (period - t.count) >> 1;
                        if (remain < advance) advance = remain;
                    }
                    if (!ay.noiseEnable(j) && t.volume != 0) careAboutNoise = true;
                    if ((t.volume & 16) != 0) careAboutEnv = true;
                    Channel c = chan[j];
                    if (c.active && (c.curPSGMode.val & 8) != 0 && c.dacSample != -1) {
                        if (c.dacRate <= 0) continue;
                        int remainTime = (rate - c.dacPeriod + c.dacRate - 1) / c.dacRate;
                        if (remainTime < advance) advance = remainTime;
                    }
                    if (c.active && (c.curPSGMode.val & 16) != 0 && (c.curPSGMode.val & 8) == 0 && c.tfxMode != -1) {
                        int remainTime = (int) (c.tfxPeriod - c.tfxCounter);
                        if (remainTime < advance) advance = remainTime;
                    }
                    if (advance <= 1) break;
                }
                if (careAboutEnv) {
                    mdplayer.lib.ay.Ay8910.Envelope e = ay.envelope[0];
                    if (e.holding == 0) {
                        int periodEnv = Math.max(1, e.period) * ay.envStepMul;
                        int remainEnv = periodEnv - e.count;
                        if (remainEnv < advance) advance = remainEnv;
                    }
                }
                if (careAboutNoise) {
                    int noisePeriod = ay.noisePeriod() * ay.stepMul;
                    int noiseRemain = noisePeriod - ay.countNoise;
                    if (noiseRemain < advance) advance = noiseRemain;
                }
            }
            if (advance < 1) advance = 1;
            runDAC(0, advance);
            runTFX(0, advance);
            checkWrites();
            ay.soundStreamUpdate(ayBuf, advance);
            i += advance - 1;
            if (sunsoft) {
                if (lastOut[0] != ayBuf[0]) {
                    bb.delta(0, i, ayBuf[0] - lastOut[0]);
                    bb.delta(1, i, ayBuf[0] - lastOut[0]);
                    lastOut[0] = ayBuf[0];
                }
            } else if (stereo) {
                int out0 = ayBuf[0] + ayBuf[1] + ((ayBuf[2] * stereoSep) >> 8);
                int out1 = ((ayBuf[0] * stereoSep) >> 8) + ayBuf[1] + ayBuf[2];
                if (lastOut[0] != out0) {
                    bb.delta(0, i, out0 - lastOut[0]);
                    lastOut[0] = out0;
                }
                if (lastOut[1] != out1) {
                    bb.delta(1, i, out1 - lastOut[1]);
                    lastOut[1] = out1;
                }
            } else {
                int out = ayBuf[0] + ayBuf[1] + ayBuf[2];
                if (lastOut[0] != out) {
                    bb.delta(0, i, out - lastOut[0]);
                    bb.delta(1, i, out - lastOut[0]);
                    lastOut[0] = out;
                }
            }
        }
    }

    private void writeVol(int i, int vol, PSGMode mode) {
        if (isMuted[i]) {
            rWriteP(0x08 + i, 0);
        } else if (intellivision && mode.getEnvelope() != 0) {
            rWriteP(0x08 + i, (vol & 0xc) << 2);
        } else {
            rWriteP(0x08 + i, (vol & 15) | (mode.getEnvelope() << 2));
        }
    }

    private void updateOutSel(boolean immediate) {
        int v = ~((chan[0].curPSGMode.getTone())
                | ((chan[1].curPSGMode.getTone()) << 1)
                | ((chan[2].curPSGMode.getTone()) << 2)
                | ((chan[0].curPSGMode.getNoise()) << 2)
                | ((chan[1].curPSGMode.getNoise()) << 3)
                | ((chan[2].curPSGMode.getNoise()) << 4)
                | ((ioPortA ? 0 : 1) << 6)
                | ((ioPortB ? 0 : 1) << 7)) & 0xff;
        if (immediate) immWrite(0x07, v);
        else rWriteP(0x07, v);
    }

    private void writeEnvPeriod() {
        immWrite(0x0b, ayEnvPeriod);
        immWrite(0x0c, ayEnvPeriod >> 8);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = Math.min(15, c.std.vol.val) - (15 - (c.vol & 15));
                if (c.outVol < 0) c.outVol = 0;
                if ((c.nextPSGMode.val & 8) == 0 || (c.nextPSGMode.val & 16) == 0) {
                    writeVol(i, c.outVol, c.nextPSGMode);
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
                rWriteP(0x06, (31 - c.std.duty.val) & 0xff);
            }
            if (c.std.wave.had) {
                if ((c.nextPSGMode.val & 8) == 0) {
                    c.nextPSGMode.val = c.std.wave.val & 7;
                    c.nextPSGMode.val |= (c.curPSGMode.val & 16);
                    if (c.active) {
                        c.curPSGMode.val = c.nextPSGMode.val;
                    }
                    writeVol(i, c.outVol, c.nextPSGMode);
                }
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
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1) {
                    c.tfxCounter = 0;
                    c.tfxOut = 0;
                    if ((c.nextPSGMode.val & 8) != 0) {
                        if (c.dacSample < 0 || c.dacSample >= parent.song.sample.size()) {
                            if (dumpWrites) {
                                rWriteP(0x08 + i, 0);
                            }
                            if (c.dacSetPos) {
                                c.dacSetPos = false;
                            } else {
                                c.dacPos = 0;
                            }
                            c.dacPeriod = 0;
                            c.keyOn = true;
                        }
                    }
                    oldWrites[0x08 + i] = -1;
                    oldWrites[0x0d] = -1;
                }
            }
            if (c.std.ex2.had) {
                ayEnvMode = c.std.ex2.val & 0xff;
                rWriteP(0x0d, ayEnvMode);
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
            if (c.std.ex4.had) {
                c.fixedFreq = c.std.ex4.val & 0xffff;
                c.freqChanged = true;
            }
            if (c.std.ex5.had) {
                ayEnvPeriod = c.std.ex5.val & 0xffff;
                writeEnvPeriod();
            }
            if (c.std.ex6.had) {
                c.nextPSGMode.val |= 16;
                c.tfxMode = switch (c.std.ex6.val) {
                    case 1 -> 0;
                    case 2 -> 1;
                    case 3 -> 2;
                    default -> -1;
                };
            }
            if (c.std.ex7.had) {
                c.tfxOffset = c.std.ex7.val;
            }
            if (c.std.ex8.had) {
                c.tfxNum = c.std.ex8.val;
                c.freqChanged = true;
                if (!c.std.fms.will) c.tfxDen = 1;
            }
            if (c.std.fms.had) {
                c.tfxDen = c.std.fms.val;
                c.freqChanged = true;
                if (!c.std.ex8.will) c.tfxNum = 1;
            }
            if (c.std.ams.had) {
                c.tfxLowBound = c.std.ams.val;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if ((c.curPSGMode.val & 8) != 0) {
                    double off = 1.0;
                    if (c.dacSample >= 0 && c.dacSample < parent.song.sample.size()) {
                        DivSample s = parent.getSample(c.dacSample);
                        off = s.centerRate < 1 ? 1.0 : parent.getCenterRate() / (double) s.centerRate;
                    }
                    c.dacRate = (int) (((double) rate * ((sunsoft || clockSel) ? 8.0 : 16.0)) / Math.max(1, off * c.freq));
                }
                if (!c.rawFreq) {
                    if (c.freq < 0) c.freq = 0;
                    if (c.freq > 4095) c.freq = 4095;
                }
                if (c.fixedFreq > 4095) c.fixedFreq = 4095;
                if (c.keyOn) {
                    if ((c.nextPSGMode.val & 8) == 0) {
                        c.curPSGMode.val = c.nextPSGMode.val;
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
                if (c.keyOn) c.keyOn = false;
                if (c.keyOff) c.keyOff = false;
                if (c.freqChanged && c.autoEnvNum > 0 && c.autoEnvDen > 0) {
                    ayEnvPeriod = ((c.freq * c.autoEnvDen / c.autoEnvNum) >> 4) & 0xffff;
                    writeEnvPeriod();
                }
                c.freqChanged = false;
            }
        }

        updateOutSel(false);

        if (ayEnvSlide != 0) {
            ayEnvSlideLow += ayEnvSlide;
            while (ayEnvSlideLow > 7) {
                ayEnvSlideLow -= 8;
                if (ayEnvPeriod < 0xffff) {
                    ayEnvPeriod++;
                    writeEnvPeriod();
                }
            }
            while (ayEnvSlideLow < -7) {
                ayEnvSlideLow += 8;
                if (ayEnvPeriod > 0) {
                    ayEnvPeriod--;
                    writeEnvPeriod();
                }
            }
        }

        for (int i = 0; i < 16; i++) {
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
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AY);
                if (ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample) {
                    ch.nextPSGMode.val |= 8;
                } else {
                    ch.nextPSGMode.val &= ~8;
                }
                if ((ch.nextPSGMode.val & 8) != 0) {
                    if (skipRegisterWrites) break;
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
                        break;
                    } else if (dumpWrites) {
                        rWriteP(0x08 + c.chan, 0);
                    }
                    if (ch.dacSetPos) {
                        ch.dacSetPos = false;
                    } else {
                        ch.dacPos = 0;
                    }
                    ch.dacPeriod = 0;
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
                if (c.value != NOTE_NULL) {
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.fixedFreq = 0;
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if ((ch.nextPSGMode.val & 8) == 0) {
                    writeVol(c.chan, ch.vol, ch.nextPSGMode);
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
                        writeVol(c.chan, ch.vol, ch.nextPSGMode);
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
                if ((ch.nextPSGMode.val & 8) == 0) {
                    ch.nextPSGMode.val |= 16;
                    ch.tfxMode = (((c.value & 0xf0) >> 4) & 3) - 1;
                    if ((c.value & 15) < 16) {
                        ch.nextPSGMode.val = (c.value + 1) & 7;
                        ch.nextPSGMode.val |= ch.curPSGMode.val & 16;
                        if (ch.active) {
                            ch.curPSGMode.val = ch.nextPSGMode.val;
                        }
                        if (isMuted[c.chan]) {
                            rWriteP(0x08 + c.chan, 0);
                        } else if (ch.active) {
                            writeVol(c.chan, ch.outVol, ch.nextPSGMode);
                        }
                    }
                }
                break;
            case STD_NOISE_FREQ:
                rWriteP(0x06, (31 - c.value) & 0xff);
                break;
            case AY_ENVELOPE_SET:
                ayEnvMode = (c.value >> 4) & 0xff;
                rWriteP(0x0d, ayEnvMode);
                if ((c.value & 15) != 0) {
                    ch.nextPSGMode.val |= 4;
                } else {
                    ch.nextPSGMode.val &= ~4;
                }
                if ((ch.nextPSGMode.val & 8) == 0 && ch.active) {
                    ch.curPSGMode.val = ch.nextPSGMode.val;
                }
                writeVol(c.chan, ch.vol, ch.nextPSGMode);
                break;
            case AY_ENVELOPE_LOW:
                ayEnvPeriod &= 0xff00;
                ayEnvPeriod |= c.value & 0xff;
                writeEnvPeriod();
                break;
            case AY_ENVELOPE_HIGH:
                ayEnvPeriod &= 0xff;
                ayEnvPeriod |= (c.value << 8) & 0xff00;
                writeEnvPeriod();
                break;
            case AY_ENVELOPE_SLIDE:
                ayEnvSlide = (short) c.value;
                break;
            case AY_AUTO_ENVELOPE:
                ch.autoEnvNum = (c.value >> 4) & 15;
                ch.autoEnvDen = c.value & 15;
                ch.freqChanged = true;
                break;
            case AY_IO_WRITE:
                if (c.value == 255) break;
                if (c.value != 0) {
                    ioPortB = true;
                    portBVal = c.value2 & 0xff;
                } else {
                    ioPortA = true;
                    portAVal = c.value2 & 0xff;
                }
                updateOutSel(true);
                immWrite(14 + (c.value != 0 ? 1 : 0), c.value != 0 ? portBVal : portAVal);
                break;
            case AY_NOISE_MASK_AND:
                ch.tfxNum = c.value >> 4;
                ch.tfxDen = c.value & 15;
                break;
            case AY_AUTO_PWM:
                ch.tfxOffset = (byte) c.value;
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
                ch.dacPos = c.value;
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
                return 15;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_AY));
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
        Channel c = chan[ch];
        if (isMuted[ch]) {
            rWriteP(0x08 + ch, 0);
        } else if (c.active && (c.nextPSGMode.val & 8) != 0) {
            rWriteP(0x08 + ch, c.dacOut);
        } else if (intellivision && c.nextPSGMode.getEnvelope() != 0 && c.active) {
            rWriteP(0x08 + ch, (c.vol & 0xc) << 2);
        } else if (c.active) {
            rWriteP(0x08 + ch, (c.outVol & 15) | (c.nextPSGMode.getEnvelope() << 2));
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 3; i++) {
            chan[i].curPSGMode.val &= ~8;
            chan[i].nextPSGMode.val &= ~8;
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
        }
        writeEnvPeriod();
        immWrite(0x0d, ayEnvMode);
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
        return (int) Math.round(15.0 * Math.pow(vel, 0.33));
    }

    @Override
    public float getGain(int ch, int vol) {
        if (vol == 0) return 0;
        return (float) (1.0 / Math.pow(10.0, (15 - vol) * 2.0 / 20.0));
    }

    private void softReset() {
        immWrite(7, 0x3f);
        immWrite(8, 0);
        immWrite(9, 0);
        immWrite(10, 0);
    }

    @Override
    public void reset() {
        writes.clear();
        if (ay != null) ay.deviceReset();
        for (int i = 0; i < 3; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].vol = 0x0f;
        }
        if (dumpWrites) {
            softReset();
        }
        Arrays.fill(oldWrites, -1);
        Arrays.fill(pendingWrites, -1);
        ayEnvPeriod = 0;
        ayEnvMode = 0;
        ayEnvSlide = 0;
        ayEnvSlideLow = 0;
        lastOut[0] = 0;
        lastOut[1] = 0;
        ioPortA = false;
        ioPortB = false;
        portAVal = 0;
        portBVal = 0;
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
    public boolean getLegacyAlwaysSetVolume() {
        return false;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 3; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        if (sample == -1) {
            pitchTable.init(parent.song.tuning, chipClock, chipDivider(), 0xfff, true, parent.song.compatFlags.linearPitch != 0);
        }
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfff;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    /** the clock and divider of the host chip, for an AY inside an OPN */
    public void setExtClockDiv(int eclk, int ediv) {
        if (extMode) {
            extClock = eclk;
            extDiv = ediv;
        }
    }

    /** the chip type flag, see {@link #setFlags} */
    public int chipType() {
        return yamaha ? (sunsoft ? 2 : 1) : intellivision ? 3 : 0;
    }

    public boolean isClockSel() {
        return clockSel;
    }

    public boolean isStereo() {
        return stereo;
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (extMode) {
            chipClock = extClock;
            rate = chipClock / extDiv;
            clockSel = false;
        } else {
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
                case 15 -> 38400 * 13 * 4;
                default -> (int) (COLOR_NTSC / 2.0);
            };
            checkCustomClock(flags);
        }

        switch (flags.getInt("chipType", 0)) {
            case 1 -> {
                clockSel = flags.getBool("halfClock", false);
                yamaha = true;
                sunsoft = false;
                intellivision = false;
            }
            case 2 -> {
                yamaha = true;
                sunsoft = true;
                intellivision = false;
                clockSel = false;
            }
            case 3 -> {
                yamaha = false;
                sunsoft = false;
                intellivision = true;
                clockSel = false;
            }
            default -> {
                yamaha = false;
                sunsoft = false;
                intellivision = false;
                clockSel = false;
            }
        }
        if (!extMode) {
            ay = mdplayer.lib.ay.Ay8910.of(flags.getInt("chipType", 0), clockSel);
            ay.deviceStart();
            ay.deviceReset();
        }
        rate = chipClock / 8;

        stereo = flags.getBool("stereo", false);
        stereoSep = flags.getInt("stereoSep", 0) & 255;

        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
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

    @Override
    public boolean getDCOffRequired() {
        return true;
    }
}
