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
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * HuC6280 (port of platform/pce.cpp, register dump only).
 */
public class PlatformPCE extends DivDispatch {

    private static final int CHIP_DIVIDER = 64;

    private static final int[] NOISE_FREQ = {4, 13, 15, 18, 21, 23, 25, 27, 29, 31, 0, 2};

    static class Channel extends SharedChannel {
        int antiClickPeriodCount, antiClickWavePos;
        int dacPeriod, dacRate, dacOut;
        int dacPos;
        int dacSample = -1;
        int pan = 255;
        boolean noise, pcm, deferredWaveUpdate, setPos;
        int wave = -1;
        int macroVolMul = 31, noiseSeek;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(31, linear);
        }
    }

    private final Channel[] chan = new Channel[6];
    private final boolean[] isMuted = new boolean[6];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private boolean antiClickEnabled, updateLFO;
    private int lfoMode, lfoSpeed, curChan;

    private void chWrite(int c, int a, int v) {
        if (!skipRegisterWrites) {
            if (curChan != c) {
                curChan = c;
                rWrite(0, curChan);
            }
            rWrite(a, v);
        }
    }

    private void updateWave(int ch) {
        Channel c = chan[ch];
        if (c.pcm) {
            c.deferredWaveUpdate = true;
            return;
        }

        chWrite(ch, 0x04, 0x5f);
        chWrite(ch, 0x04, 0x1f);
        for (int i = 0; i < 32; i++) {
            chWrite(ch, 0x06, c.ws.output[(i + c.antiClickWavePos) & 31]);
        }
        c.antiClickWavePos &= 31;
        if (c.active) {
            chWrite(ch, 0x04, 0x80 | c.outVol);
        }
        c.deferredWaveUpdate = false;
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 6; i++) {
            Channel c = chan[i];
            if (antiClickEnabled && sysTick && c.freq > 0) {
                c.antiClickPeriodCount += (int) ((chipClock >> 1) / Math.max(parent.divider, 1.0f));
                c.antiClickWavePos += c.antiClickPeriodCount / c.freq;
                c.antiClickPeriodCount %= c.freq;
            }

            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLogBroken(c.vol & 31, Math.min(31, c.std.vol.val), 31);
                chWrite(i, 0x04, (c.pcm ? 0xc0 : 0x80) | c.outVol);
            }
            if (c.std.duty.had && i >= 4) {
                c.noise = c.std.duty.val != 0;
                c.freqChanged = true;
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    int noiseSeek = parent.calcArp(c.note, c.std.arp.val);
                    c.baseFreq = c.calcBaseFreq(noiseSeek);
                    if (noiseSeek < 60) noiseSeek = 60;
                    c.noiseSeek = noiseSeek;
                }
                c.freqChanged = true;
            }
            if (c.std.wave.had && !c.pcm) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    c.ws.changeWave1(c.wave);
                    if (!c.keyOff) c.keyOn = true;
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
                chWrite(i, 0x05, isMuted[i] ? 0 : c.pan);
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
            boolean phaseReset = c.std.phaseReset.had && c.std.phaseReset.val == 1;
            if (phaseReset) {
                if (c.pcm) {
                    if (c.active && c.dacSample >= 0 && c.dacSample < parent.song.sample.size()) {
                        if (c.setPos) {
                            c.setPos = false;
                        } else {
                            c.dacPos = 0;
                        }
                        c.dacPeriod = 0;
                        chWrite(i, 0x04, parent.song.compatFlags.disableSampleMacro ? 0xdf : (0xc0 | c.vol));
                        addWrite(0xffff0000 + (i << 8), c.dacSample);
                        c.keyOn = true;
                    }
                }
                c.antiClickWavePos = 0;
                c.antiClickPeriodCount = 0;
            }
            if (c.active) {
                if (c.ws.tick() || phaseReset || c.deferredWaveUpdate) {
                    updateWave(i);
                }
            }

            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (c.pcm) {
                    double off = 1.0;
                    if (c.dacSample >= 0 && c.dacSample < parent.song.sample.size()) {
                        DivSample s = parent.getSample(c.dacSample);
                        off = s.centerRate < 1 ? 1.0 : parent.getCenterRate() / (double) s.centerRate;
                    }
                    c.dacRate = (int) ((double) chipClock / (4 * Math.max(1, off * c.freq)));
                    addWrite(0xffff0001 + (i << 8), c.dacRate);
                }
                if (!c.rawFreq) {
                    if (c.freq < 1) c.freq = 1;
                    if (c.freq > 4096) c.freq = 4096;
                }
                chWrite(i, 0x02, c.freq & 0xff);
                chWrite(i, 0x03, (c.freq >> 8) & 0xf);

                if (i >= 4) {
                    int noiseSeek = (c.fixedArp ? c.baseNoteOverride : (c.note + c.arpOff)) + c.pitch2;
                    if (!parent.song.compatFlags.properNoiseLayout && noiseSeek < 0) noiseSeek = 0;
                    if (!newArpStrat()) {
                        noiseSeek = c.noiseSeek;
                    }
                    noiseSeek -= 60;
                    chWrite(i, 0x07, c.noise ? (0x80 | (parent.song.compatFlags.properNoiseLayout ? (noiseSeek & 31) : NOISE_FREQ[Math.floorMod(noiseSeek, 12)])) : 0);
                }
                if (c.keyOff) {
                    chWrite(i, 0x04, 0);
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
        if (updateLFO) {
            rWrite(0x08, lfoSpeed);
            rWrite(0x09, lfoMode);
            updateLFO = false;
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_PCE);
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 31;
                if (ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample) {
                    ch.pcm = true;
                } else {
                    ch.pcm = false;
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                    addWrite(0xffff0002 + (c.chan << 8), 0);
                }
                if (ch.pcm) {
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
                        addWrite(0xffff0002 + (c.chan << 8), 0);
                        break;
                    } else {
                        if (dumpWrites) {
                            chWrite(c.chan, 0x04, parent.song.compatFlags.disableSampleMacro ? 0xdf : (0xc0 | ch.vol));
                            addWrite(0xffff0000 + (c.chan << 8), ch.dacSample);
                        }
                    }
                    if (ch.setPos) {
                        ch.setPos = false;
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
                    break;
                }
                ch.sampleNote = NOTE_NULL;
                ch.sampleNoteDelta = 0;
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
                    ch.noiseSeek = value;
                    if (ch.noiseSeek < 0) ch.noiseSeek = 0;
                }
                ch.active = true;
                ch.keyOn = true;
                chWrite(c.chan, 0x04, 0x80 | ch.vol);
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (ch.wave < 0) {
                    ch.wave = 0;
                    ch.ws.changeWave1(ch.wave);
                }
                ch.ws.init(ins, 32, 31, ch.insChanged);
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.dacSample = -1;
                addWrite(0xffff0002 + (c.chan << 8), 0);
                ch.pcm = false;
                ch.active = false;
                ch.keyOff = true;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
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
                        if (ch.active) {
                            chWrite(c.chan, 0x04, (ch.pcm ? 0xc0 : 0x80) | ch.outVol);
                        }
                    }
                }
                break;
            case GET_VOLUME:
                return ch.std.vol.has ? ch.vol : ch.outVol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                ch.wave = c.value;
                ch.ws.changeWave1(ch.wave);
                ch.keyOn = true;
                break;
            case PCE_LFO_MODE:
                lfoMode = c.value;
                updateLFO = true;
                break;
            case PCE_LFO_SPEED:
                lfoSpeed = (255 - c.value) & 0xff;
                updateLFO = true;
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
            case STD_NOISE_MODE:
                ch.noise = c.value != 0;
                ch.freqChanged = true;
                break;
            case SAMPLE_MODE:
                ch.pcm = c.value != 0;
                break;
            case SAMPLE_POS:
                ch.dacPos = c.value;
                ch.setPos = true;
                break;
            case PANNING:
                ch.pan = (c.value & 0xf0) | ((c.value2 & 0xff) >> 4);
                chWrite(c.chan, 0x05, isMuted[c.chan] ? 0 : ch.pan);
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_PCE));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 31;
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
        chWrite(ch, 0x05, isMuted[ch] ? 0 : chan[ch].pan);
        if (!isMuted[ch] && chan[ch].pcm && chan[ch].dacSample != -1) {
            chWrite(ch, 0x04, parent.song.compatFlags.disableSampleMacro ? 0xdf : (0xc0 | chan[ch].outVol));
            chWrite(ch, 0x06, chan[ch].dacOut & 0x1f);
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 6; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            updateWave(i);
            chWrite(i, 0x05, isMuted[i] ? 0 : chan[i].pan);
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
        return ((chan[ch].pan & 0xf0) << 4) | (chan[ch].pan & 15);
    }

    @Override
    public int mapVelocity(int ch, float vel) {
        return (int) Math.round(31.0 * Math.pow(vel, 0.22));
    }

    @Override
    public float getGain(int ch, int vol) {
        if (vol == 0) return 0;
        return (float) (1.0 / Math.pow(10.0, (31 - vol) * 3.0 / 20.0));
    }

    private void softReset() {
        for (int i = 0; i < 6; i++) {
            rWrite(0, i);
            rWrite(4, 0x5f);
            rWrite(4, 0x1f);
            for (int j = 0; j < 32; j++) {
                rWrite(6, 0);
            }
        }
    }

    @Override
    public void reset() {
        for (int i = 0; i < 6; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent);
            chan[i].ws.init(null, 32, 31, false);
        }
        if (dumpWrites) {
            softReset();
        }
        curChan = -1;
        lfoMode = 0;
        lfoSpeed = 255;
        rWrite(0, 0);
        rWrite(0x01, 0xff);
        updateLFO = true;
        for (int i = 0; i < 6; i++) {
            chWrite(i, 0x05, isMuted[i] ? 0 : chan[i].pan);
        }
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
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 6; i++) {
            if (chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 6; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x1000, true, linear);
        samplePitchTable.update(chan, parent.song.tuning, 1, 1, 65535, false, linear, sample);
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = (int) (COLOR_PAL * 8.0 / 5.0);
        } else {
            chipClock = (int) (COLOR_NTSC * 2.0);
        }
        checkCustomClock(flags);
        antiClickEnabled = !flags.getBool("noAntiClick", false);
        rate = chipClock;
        notifyPitchTable(-1);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        updateLFO = false;
        for (int i = 0; i < 6; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 6;
    }
}
