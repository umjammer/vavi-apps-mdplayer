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
import mdplayer.lib.fur.DivPitchTableManager;
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.FilterTables;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Generic PCM DAC (port of platform/pcmdac.cpp). There is no chip: the dispatch mixes its samples
 * itself, so it plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformPCMDAC extends DivDispatch {

    /** the frequency is an 8.16 step relative to the output rate */
    private static final int CHIP_FREQBASE = 65536;

    static class Channel extends SharedChannel {
        boolean audDir;
        int audLen;
        final short[] audDat = new short[8];
        int audPos, audSub;
        int sample = -1, wave = -1;
        int panL = 255, panR = 255;
        boolean useWave, setPos;
        int envVol = 64;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(255, linear);
        }

        void shift(int v) {
            System.arraycopy(audDat, 1, audDat, 0, 7);
            audDat[7] = (short) v;
        }
    }

    private Channel[] chan;
    private boolean[] isMuted;
    private int chans;
    private int outDepth, interp, volMax;
    private boolean outStereo;
    private float volMult;
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private int interpolate(Channel c) {
        short[] d = c.audDat;
        switch (interp) {
            case 1: // linear
                return d[6] + (((d[7] - d[6]) * ((c.audSub >> 1) & 0x7fff)) >> 15);
            case 2: { // cubic
                float[] t = FilterTables.cubic();
                int o = ((c.audSub & 0xffff) >> 6) << 2;
                float r = d[4] * t[o] + d[5] * t[o + 1] + d[6] * t[o + 2] + d[7] * t[o + 3];
                return (int) Math.clamp(r, -32768f, 32767f);
            }
            case 3: { // sinc
                float[] t = FilterTables.sinc8();
                int t1 = (8191 - ((c.audSub & 0xffff) >> 3)) << 2;
                int t2 = ((c.audSub & 0xffff) >> 3) << 2;
                float r = d[0] * t[t2 + 3] + d[1] * t[t2 + 2] + d[2] * t[t2 + 1] + d[3] * t[t2]
                        + d[4] * t[t1] + d[5] * t[t1 + 1] + d[6] * t[t1 + 2] + d[7] * t[t1 + 3];
                return (int) Math.clamp(r, -32768f, 32767f);
            }
            default:
                return d[7];
        }
    }

    @Override
    public void acquire(short[][] buf, int len) {
        int depthScale = 15 - outDepth;
        int sampleLen = parent.song.sample.size();
        for (int h = 0; h < len; h++) {
            int sumL = 0, sumR = 0;
            for (int i = 0; i < chans; i++) {
                Channel c = chan[i];
                int output = 0;
                if (!c.active) continue;
                if (c.useWave || (c.sample >= 0 && c.sample < sampleLen)) {
                    c.audSub += c.freq;
                    if (c.useWave) {
                        while (c.audSub >= 0x10000) {
                            c.audSub -= 0x10000;
                            c.audPos++;
                            if (c.audPos >= c.audLen) {
                                c.audPos %= c.audLen;
                                c.audDir = false;
                            }
                            c.shift((c.ws.output[c.audPos] - 0x80) << 8);
                        }
                        output = interpolate(c);
                    } else {
                        DivSample s = parent.getSample(c.sample);
                        if (s.samples > 0) {
                            while (c.audSub >= 0x10000) {
                                c.audSub -= 0x10000;
                                c.audPos += c.audDir ? -1 : 1;
                                if (c.audDir) {
                                    if (s.isLoopable()) {
                                        switch (s.loopMode) {
                                            case DivSample.LOOP_FORWARD, DivSample.LOOP_PINGPONG:
                                                if (c.audPos < s.loopStart) {
                                                    c.audPos = s.loopStart + (s.loopStart - c.audPos);
                                                    c.audDir = false;
                                                }
                                                break;
                                            case DivSample.LOOP_BACKWARD:
                                                if (c.audPos < s.loopStart) {
                                                    c.audPos = s.loopEnd - 1 - (s.loopStart - c.audPos);
                                                    c.audDir = true;
                                                }
                                                break;
                                            default:
                                                if (c.audPos < 0) c.sample = -1;
                                                break;
                                        }
                                    } else if (c.audPos >= s.samples) {
                                        c.sample = -1;
                                    }
                                } else {
                                    if (s.isLoopable()) {
                                        switch (s.loopMode) {
                                            case DivSample.LOOP_FORWARD:
                                                if (c.audPos >= s.loopEnd) {
                                                    c.audPos = (c.audPos + s.loopStart) - s.loopEnd;
                                                    c.audDir = false;
                                                }
                                                break;
                                            case DivSample.LOOP_BACKWARD, DivSample.LOOP_PINGPONG:
                                                if (c.audPos >= s.loopEnd) {
                                                    c.audPos = s.loopEnd - 1 - (s.loopEnd - 1 - c.audPos);
                                                    c.audDir = true;
                                                }
                                                break;
                                            default:
                                                if (c.audPos >= s.samples) c.sample = -1;
                                                break;
                                        }
                                    } else if (c.audPos >= s.samples) {
                                        c.sample = -1;
                                    }
                                }
                                c.shift(c.audPos >= 0 && c.audPos < s.samples && s.data16 != null && c.audPos < s.data16.length
                                        ? s.data16[c.audPos] : 0);
                            }
                        } else {
                            c.sample = -1;
                            c.audSub = 0;
                            c.audPos = 0;
                        }
                        output = interpolate(c);
                    }
                }
                if (isMuted[i]) {
                    output = 0;
                } else {
                    output = ((output * Math.min(volMax, c.vol) * Math.min(c.envVol, 64)) >> 6) / volMax;
                }
                if (outStereo) {
                    sumL += ((output * c.panL) >> (depthScale + 8)) << depthScale;
                    sumR += ((output * c.panR) >> (depthScale + 8)) << depthScale;
                } else {
                    output = (output >> depthScale) << depthScale;
                    sumL += output;
                    sumR += output;
                }
            }
            sumL = (int) (sumL * volMult);
            sumR = (int) (sumR * volMult);
            buf[0][h] = (short) Math.clamp(sumL, -32768, 32767);
            buf[1][h] = (short) Math.clamp(sumR, -32768, 32767);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < chans; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.envVol = c.std.vol.val;
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.useWave && c.std.wave.had) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    c.ws.changeWave1(c.wave);
                    if (!c.keyOff) c.keyOn = true;
                }
            }
            if (c.useWave && c.active) {
                c.ws.tick();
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
            if (c.std.panL.had) {
                c.panL = (c.std.panL.val & 0x7f) * 2;
            }
            if (c.std.panR.had) {
                c.panR = (c.std.panR.val & 0x7f) * 2;
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1) {
                    c.audDir = false;
                    c.audPos = 0;
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq > 16777215) c.freq = 16777215;
                }
                if (c.keyOn) {
                    if (!c.std.vol.had) {
                        c.envVol = 64;
                    }
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    c.keyOff = false;
                }
                c.freqChanged = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        if (c.chan >= chans) return 0;
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                int value = c.value;
                if (ins.amiga.useWave) {
                    ch.pitchTable = samplePitchTable.get(-1);
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                    ch.useWave = true;
                    ch.audLen = ins.amiga.waveLen + 1;
                    if (ch.insChanged) {
                        if (ch.wave < 0) {
                            ch.wave = 0;
                            ch.ws.setWidth(ch.audLen);
                            ch.ws.changeWave1(ch.wave);
                        }
                    }
                } else {
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    } else if (ch.sampleNote != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(ch.sampleNote);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        value = ins.amiga.getFreq(ch.sampleNote);
                    }
                    ch.useWave = false;
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                }
                if (ch.useWave || ch.sample < 0 || ch.sample >= parent.song.sample.size()) {
                    ch.sample = -1;
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                }
                if (ch.setPos) {
                    ch.setPos = false;
                } else {
                    ch.audDir = false;
                    ch.audPos = 0;
                }
                ch.audSub = 0;
                Arrays.fill(ch.audDat, (short) 0);
                if (value != NOTE_NULL) {
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.envVol = 64;
                }
                if (ch.useWave) {
                    ch.ws.init(ins, ch.audLen, 255, ch.insChanged);
                }
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.sample = -1;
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
                        ch.envVol = 64;
                    }
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PANNING:
                ch.panL = c.value;
                ch.panR = c.value2;
                break;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                if (!ch.useWave) break;
                ch.wave = c.value;
                ch.keyOn = true;
                ch.ws.changeWave1(ch.wave);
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
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_AMIGA));
                }
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                if (ch.useWave) break;
                ch.audPos = c.value;
                ch.setPos = true;
                break;
            case GET_VOLMAX:
                return volMax;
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
        if (ch < chans) isMuted[ch] = mute;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < chans; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].audDir = false;
            chan[i].audPos = 0;
            chan[i].sample = -1;
        }
    }

    @Override
    public SharedChannel getChanState(int ch) {
        return ch < chans ? chan[ch] : null;
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        return ch < chans ? chan[ch].std : null;
    }

    @Override
    public void reset() {
        for (int i = 0; i < chans; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent);
            chan[i].ws.init(null, 32, 255);
        }
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < chans; i++) {
            if (chan[i].ins == ins) chan[i].insChanged = true;
        }
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < chans; i++) {
            if (chan[i].useWave && chan[i].wave == wave) chan[i].ws.changeWave1(wave);
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < chans; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffffff, false,
                parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffffff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        rate = Math.max(1000, flags.getInt("rate", 44100));
        chipClock = rate;
        outDepth = flags.getInt("outDepth", 15) & 15;
        outStereo = flags.getBool("stereo", true);
        interp = flags.getInt("interpolation", 0);
        volMax = Math.max(1, flags.getInt("volMax", 255));
        volMult = Math.clamp(flags.getFloat("volMult", 1.0f), 0f, 1f);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        chans = channels;
        chan = new Channel[channels];
        isMuted = new boolean[channels];
        for (int i = 0; i < channels; i++) chan[i] = new Channel(true);
        setFlags(flags);
        reset();
        return 1;
    }
}
