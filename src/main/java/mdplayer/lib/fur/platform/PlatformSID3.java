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
import mdplayer.lib.sid3.Sid3;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.sid3.Sid3.*;


/**
 * SID3, LTVA's fantasy SID (port of furnace's platform/sid3.cpp). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer} at the chip clock (1 MHz).
 */
public class PlatformSID3 extends DivDispatch {

    private static final int CHIP_FREQBASE = 524288 * 64;

    /** LFSR taps whose noise sounds like a SID2 mode, and how its pitch is scaled to match */
    private static final int[] NOISE_MASKS = {524288, 541065280, 2068, 66};
    private static final float[] NOISE_SCALES = {523.0f / 1675.0f, 523.0f / 104.0f / 2.0f, 1.0f, 523.0f / 540.0f / 2.0f};

    static class Filter {
        int cutoff, resonance, outputVolume, distortionLevel, mode;
        boolean enabled;
        int filterMatrix;
        /** short */
        int cutoffSlide;
        boolean bindCutoffToNote;
        int bindCutoffToNoteStrength, bindCutoffToNoteCenter;
        boolean bindCutoffToNoteDir, bindResonanceToNote;
        int bindResonanceToNoteStrength, bindResonanceToNoteCenter;
        boolean bindResonanceToNoteDir;
    }

    static class Channel extends SharedChannel {
        int prevFreq = 0xffffff;
        int wave, specialWave, attack, decay, sustain, sr, release;
        int duty;
        boolean resetMask, resetFilter, resetDuty, gate = true, ring, sync, phase, oneBitNoise;
        boolean phaseReset, envReset, phaseResetNoise;
        boolean noiseFreqChanged;
        int noiseMode, mixMode;
        int ringSrc, syncSrc, phaseSrc;
        int panLeft = 0xff, panRight = 0xff;
        int noiseFreq;
        boolean independentNoiseFreq;
        int noiseLFSRMask = (1 << 29) | (1 << 5) | (1 << 3) | 1;
        final Filter[] filt = {new Filter(), new Filter(), new Filter(), new Filter()};
        int noiseBaseNoteOverride;
        boolean noiseFixedArp;
        int noiseArpOff, noisePitch2;
        boolean noiseHasArp, noiseHasPitch;
        boolean pcm;
        int wavetable = -1;
        long dacPeriod, dacRate, dacOut;
        long dacPos;
        int dacSample = -1;
        int phaseInv, feedback;
        /** shorts */
        int pwSlide, phaseResetCounter = -1, noisePhaseResetCounter = -1, envelopeResetCounter = -1;

        Channel(boolean linear) {
            super(MAX_VOL, linear);
            vol = MAX_VOL;
        }

        void handleArpNoise(int offset) {
            DivMacroInt.MacroStruct m = std.op[3].am;
            if (m.had) {
                noiseHasArp = true;
                if (m.val < 0) {
                    if ((m.val & 0x40000000) == 0) {
                        noiseBaseNoteOverride = (m.val | 0x40000000) + offset;
                        noiseFixedArp = true;
                    } else {
                        noiseArpOff = m.val;
                        noiseFixedArp = false;
                    }
                } else {
                    if ((m.val & 0x40000000) != 0) {
                        noiseBaseNoteOverride = (m.val & ~0x40000000) + offset;
                        noiseFixedArp = true;
                    } else {
                        noiseArpOff = m.val;
                        noiseFixedArp = false;
                    }
                }
                noiseFreqChanged = true;
            } else {
                noiseHasArp = false;
            }
        }

        void handlePitchNoise() {
            DivMacroInt.MacroStruct m = std.op[0].ar;
            if (m.had) {
                noiseHasPitch = true;
                if (m.mode != 0) {
                    noisePitch2 = Math.clamp(noisePitch2 + m.val, -131071, 131071);
                } else {
                    noisePitch2 = m.val;
                }
                noiseFreqChanged = true;
            } else {
                noiseHasPitch = false;
            }
        }

        int calcNoiseFreq() {
            if (rawFreq) return baseFreq;
            if (pitchTable == null) return 0;
            if (!pitchTable.linearity) return pitchTable.get(baseFreq, pitch, pitch2);
            if (noiseFixedArp) return pitchTable.get(noiseBaseNoteOverride << 7, pitch, pitch2);
            return pitchTable.get(baseFreq + (noiseArpOff << 7), pitch, pitch2);
        }
    }

    private final Channel[] chan = new Channel[NUM_CHANNELS];
    private final boolean[] isMuted = new boolean[NUM_CHANNELS];
    private final WriteQueue writes = new WriteQueue(NUM_REGISTERS * 4);
    private final DivWaveSynth ws = new DivWaveSynth();
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final Sid3 sid3 = new Sid3();
    private final int[] regPool = new int[NUM_REGISTERS];
    private int sampleTick;
    private boolean updateSample;

    private static final int WC = NUM_CHANNELS - 1;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        qWrite(writes, a, v & 0xff);
    }

    private static int reg(int ch, int r) {
        return r + ch * REGISTERS_PER_CHANNEL;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        Channel wc = chan[WC];
        for (int i = 0; i < len; i++) {
            if (wc.pcm && wc.dacSample != -1) {
                wc.dacPeriod += wc.dacRate;
                if (wc.dacPeriod > rate) {
                    DivSample s = parent.getSample(wc.dacSample);
                    if (s.samples <= 0 || wc.dacPos >= s.samples) {
                        wc.dacSample = -1;
                        continue; // (furnace's: this sample is not clocked)
                    }
                    int dacData = (s.data16 != null && wc.dacPos < s.data16.length ? s.data16[(int) wc.dacPos] : 0) + 32767;
                    wc.dacOut = Math.clamp(dacData, 0, 65535);
                    updateSample = true;
                    if (sampleTick > 2) sampleTick = 0;
                    wc.dacPos++;
                    if (s.isLoopable() && wc.dacPos >= s.loopEnd) {
                        wc.dacPos = s.loopStart;
                    } else if (wc.dacPos >= s.samples) {
                        wc.dacSample = -1;
                    }
                    wc.dacPeriod -= rate;
                }
                while (wc.dacPeriod > rate) wc.dacPeriod -= rate;
            }

            sampleTick = (sampleTick + 1) & 0xff;

            if (wc.pcm && sampleTick == 2 && updateSample) {
                int v = (int) (isMuted[WC] ? 32768 >> 8 : wc.dacOut >> 8) & 0xff;
                sid3.write(reg(WC, REGISTER_STREAMED_SAMPLE_HIGH), v);
                regPool[reg(WC, REGISTER_STREAMED_SAMPLE_HIGH)] = v;
            } else if (wc.pcm && sampleTick == 3 && updateSample) {
                int v = (int) (isMuted[WC] ? 32768 & 0xff : wc.dacOut & 0xff);
                sid3.write(reg(WC, REGISTER_STREAMED_SAMPLE_LOW), v);
                regPool[reg(WC, REGISTER_STREAMED_SAMPLE_LOW)] = v;
                sampleTick = 0;
                updateSample = false;
            } else if (!writes.isEmpty()) {
                sid3.write(writes.addr(), writes.val());
                regPool[writes.addr() % NUM_REGISTERS] = writes.val();
                writes.pop();
            }

            sid3.clock();
            buf[0][i] = (short) sid3.outputL;
            buf[1][i] = (short) sid3.outputR;
        }
    }

    private void updateFlags(int channel, boolean gate) {
        Channel c = chan[channel];
        w(reg(channel, REGISTER_FLAGS), (gate ? 1 : 0) |
                (c.ring ? CHAN_ENABLE_RING_MOD : 0) |
                (c.sync ? CHAN_ENABLE_HARD_SYNC : 0) |
                (c.phase ? CHAN_ENABLE_PHASE_MOD : 0) |
                (c.phaseReset ? CHAN_PHASE_RESET : 0) |
                (c.envReset ? CHAN_ENV_RESET : 0) |
                (c.phaseResetNoise ? CHAN_NOISE_PHASE_RESET : 0) |
                (c.oneBitNoise ? CHAN_1_BIT_NOISE : 0));
    }

    private void updateFilter(int channel, int filter) {
        Filter f = chan[channel].filt[filter];
        int base = channel * REGISTERS_PER_CHANNEL + filter * REGISTERS_PER_FILTER;
        w(REGISTER_FILT_MODE + base, f.mode | (f.enabled ? FILTER_ENABLE : 0));
        w(REGISTER_FILT_CUTOFF_HIGH + base, f.cutoff >> 8);
        w(REGISTER_FILT_CUTOFF_LOW + base, f.cutoff & 0xff);
        w(REGISTER_FILT_RESONANCE + base, f.resonance);
        w(REGISTER_FILT_DISTORTION + base, f.distortionLevel);
        w(REGISTER_FILT_CONNECTION + base, f.filterMatrix);
        w(REGISTER_FILT_OUTPUT_VOLUME + base, f.outputVolume);
    }

    private void updateFreq(int channel) {
        int f = chan[channel].freq;
        w(reg(channel, REGISTER_FREQ_HIGH), (f >> 16) & 0xff);
        w(reg(channel, REGISTER_FREQ_MID), (f >> 8) & 0xff);
        w(reg(channel, REGISTER_FREQ_LOW), f & 0xff);
    }

    private void updateNoiseFreq(int channel) {
        int f = chan[channel].noiseFreq;
        w(reg(channel, REGISTER_NOISE_FREQ_HIGH), (f >> 16) & 0xff);
        w(reg(channel, REGISTER_NOISE_FREQ_MID), (f >> 8) & 0xff);
        w(reg(channel, REGISTER_NOISE_FREQ_LOW), f & 0xff);
    }

    private void updateNoiseLFSRMask(int channel) {
        int m = chan[channel].noiseLFSRMask;
        w(reg(channel, REGISTER_NOISE_LFSR_HIGHEST), (m >>> 24) & 0xff);
        w(reg(channel, REGISTER_NOISE_LFSR_HIGH), (m >> 16) & 0xff);
        w(reg(channel, REGISTER_NOISE_LFSR_MID), (m >> 8) & 0xff);
        w(reg(channel, REGISTER_NOISE_LFSR_LOW), m & 0xff);
    }

    private void updateDuty(int channel) {
        w(reg(channel, REGISTER_PW_HIGH), (chan[channel].duty >> 8) & 0xff);
        w(reg(channel, REGISTER_PW_LOW), chan[channel].duty & 0xff);
    }

    private void updateEnvelope(int channel) {
        Channel c = chan[channel];
        w(reg(channel, REGISTER_ADSR_A), c.attack);
        w(reg(channel, REGISTER_ADSR_D), c.decay);
        w(reg(channel, REGISTER_ADSR_S), c.sustain);
        w(reg(channel, REGISTER_ADSR_SR), c.sr);
        w(reg(channel, REGISTER_ADSR_R), c.release);
    }

    private void updatePanning(int channel) {
        w(reg(channel, REGISTER_PAN_LEFT), chan[channel].panLeft);
        w(reg(channel, REGISTER_PAN_RIGHT), chan[channel].panRight);
    }

    private void updateWave() {
        for (int i = 0; i < 256; i++) {
            int val = ws.output[i & 255] & 0xff;
            w(reg(WC, REGISTER_PW_HIGH), i);
            w(reg(WC, REGISTER_PW_LOW), val);
        }
    }

    private double c5Freq() {
        return parent.song.tuning / Math.pow(2, (12.0 * 9.0 + 9.0) / 12.0);
    }

    private double freqForNote(int note) {
        return c5Freq() * Math.pow(2, (double) (note - 60) / 12.0);
    }

    @Override
    public void tick(boolean sysTick) {
        boolean doUpdateWave = false;
        for (int i = 0; i < NUM_CHANNELS; i++) {
            Channel c = chan[i];
            c.std.next();
            DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_SID3);
            boolean panChanged = false, flagsChanged = false, envChanged = false;

            if (sysTick) {
                if (c.pwSlide != 0) {
                    c.duty = Math.clamp(c.duty - c.pwSlide, 0, 0xffff);
                    updateDuty(i);
                }
                for (int j = 0; j < NUM_FILTERS; j++) {
                    if (c.filt[j].cutoffSlide != 0) {
                        c.filt[j].cutoff = Math.clamp(c.filt[j].cutoff + c.filt[j].cutoffSlide, 0, 0xffff);
                        updateFilter(i, j);
                    }
                }
                if (c.phaseResetCounter >= 0) {
                    if (c.phaseResetCounter == 0) {
                        c.phaseReset = true;
                        flagsChanged = true;
                    }
                    c.phaseResetCounter--;
                }
                if (c.noisePhaseResetCounter >= 0) {
                    if (c.noisePhaseResetCounter == 0) {
                        c.phaseResetNoise = true;
                        flagsChanged = true;
                    }
                    c.noisePhaseResetCounter--;
                }
                if (c.envelopeResetCounter >= 0) {
                    if (c.envelopeResetCounter == 0) {
                        c.envReset = true;
                        flagsChanged = true;
                    }
                    c.envelopeResetCounter--;
                }
            }

            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol & 255, Math.min(255, c.std.vol.val), 255);
                w(reg(i, REGISTER_ADSR_VOL), c.outVol);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 = Math.clamp(c.pitch2 + c.std.pitch.val, -65535, 65535);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.std.duty.had) {
                if (ins.sid3.dutyIsAbs) c.duty = c.std.duty.val;
                else c.duty -= c.std.duty.val;
                c.duty &= 65535;
                updateDuty(i);
            }
            if (c.std.wave.had) {
                if (i == WC && ins.sid3.doWavetable) {
                    c.wavetable = c.std.wave.val & 0xff;
                    ws.changeWave1(c.wavetable, true);
                    doUpdateWave = true;
                } else {
                    c.wave = c.std.wave.val & 0xff;
                    w(reg(i, REGISTER_WAVEFORM), c.wave);
                }
            }
            if (c.std.alg.had) { // special wave
                c.specialWave = c.std.alg.val & 0xff;
                w(reg(i, REGISTER_SPECIAL_WAVE), c.specialWave);
            }
            if (c.std.op[3].am.had) { // noise arpeggio
                c.noiseFreqChanged = true;
            }
            c.handleArpNoise(0);
            c.handlePitchNoise();
            if (c.std.op[0].ar.had) { // noise pitch
                c.noiseFreqChanged = true;
            }
            if (c.std.panL.had) {
                panChanged = true;
                c.panLeft = c.std.panL.val & 0xff;
            }
            if (c.std.panR.had) {
                panChanged = true;
                c.panRight = c.std.panR.val & 0xff;
            }
            if (c.std.op[2].ar.had) { // channel signal inversion
                c.phaseInv = c.std.op[2].ar.val & 3;
                w(reg(i, REGISTER_PHASE_INVERSION), c.phaseInv);
            }
            if (c.std.op[0].am.had) { // key on/off
                c.gate = (c.std.op[0].am.val & 1) != 0;
                flagsChanged = true;
            }
            if (c.std.ex1.had) { // ring mod, hard sync, phase mod
                c.phase = (c.std.ex1.val & 1) != 0;
                c.sync = (c.std.ex1.val & 2) != 0;
                c.ring = (c.std.ex1.val & 4) != 0;
                flagsChanged = true;
            }
            if (c.std.ams.had) { // hard sync source
                c.syncSrc = c.std.ams.val & 0xff;
                w(reg(i, REGISTER_SYNC_SRC), c.syncSrc);
            }
            if (c.std.fms.had) { // ring mod source
                c.ringSrc = c.std.fms.val & 0xff;
                w(reg(i, REGISTER_RING_MOD_SRC), c.ringSrc);
            }
            if (c.std.fb.had) { // phase mod source
                c.phaseSrc = c.std.fb.val & 0xff;
                w(reg(i, REGISTER_PHASE_MOD_SRC), c.phaseSrc);
            }
            if (c.std.op[3].ar.had) { // feedback
                c.feedback = c.std.op[3].ar.val & 0xff;
                w(reg(i, REGISTER_FEEDBACK), c.feedback);
            }
            if (c.std.phaseReset.had) {
                c.phaseReset = (c.std.phaseReset.val & 1) != 0;
                if (c.phaseReset) flagsChanged = true;
                if (c.pcm) {
                    if (c.active && c.dacSample >= 0 && c.dacSample < parent.song.sample.size()) {
                        c.dacPos = 0;
                        c.dacPeriod = 0;
                    }
                }
            }
            if (c.std.op[1].am.had) { // noise phase reset
                c.phaseResetNoise = (c.std.op[1].am.val & 1) != 0;
                if (c.phaseResetNoise) flagsChanged = true;
            }
            if (c.std.op[2].am.had) { // envelope reset
                c.envReset = (c.std.op[2].am.val & 1) != 0;
                if (c.envReset) flagsChanged = true;
            }
            if (c.std.ex2.had) {
                c.attack = c.std.ex2.val & 0xff;
                envChanged = true;
            }
            if (c.std.ex3.had) {
                c.decay = c.std.ex3.val & 0xff;
                envChanged = true;
            }
            if (c.std.ex4.had) {
                c.sustain = c.std.ex4.val & 0xff;
                envChanged = true;
            }
            if (c.std.ex5.had) {
                c.sr = c.std.ex5.val & 0xff;
                envChanged = true;
            }
            if (c.std.ex6.had) {
                c.release = c.std.ex6.val & 0xff;
                envChanged = true;
            }
            if (c.std.ex7.had) { // noise LFSR feedback bits
                c.noiseLFSRMask = c.std.ex7.val & 0x3fffffff;
                updateNoiseLFSRMask(i);
                c.noiseFreqChanged = true;
            }
            if (c.std.op[1].ar.had) { // 1-bit noise / PCM mode for wavetable chan
                if (i == WC) {
                    w(reg(i, REGISTER_WAVEFORM), c.std.op[1].ar.val & 1);
                } else {
                    if ((c.oneBitNoise ? 1 : 0) != (c.std.op[1].ar.val & 1)) {
                        c.oneBitNoise = (c.std.op[1].ar.val & 1) != 0;
                        flagsChanged = true;
                    }
                }
            }
            if (c.std.ex8.had) { // wave mix mode
                c.mixMode = c.std.ex8.val & 0xff;
                w(reg(i, REGISTER_MIXMODE), c.mixMode);
            }
            for (int j = 0; j < NUM_FILTERS; j++) { // filter macros
                DivMacroInt.IntOp op = c.std.op[j];
                Filter f = c.filt[j];
                DivInstrument.SID3.Filter insFilt = ins.sid3.filt[j];
                boolean doUpdateFilter = false;
                if (op.d2r.had) { // cutoff
                    if (insFilt.absoluteCutoff) f.cutoff = op.d2r.val;
                    else f.cutoff += op.d2r.val;
                    f.cutoff &= 65535;
                    doUpdateFilter = true;
                }
                if (op.dam.had) {
                    f.resonance = op.dam.val & 0xff;
                    doUpdateFilter = true;
                }
                if (op.dr.had) {
                    f.enabled = (op.dr.val & 1) != 0;
                    doUpdateFilter = true;
                }
                if (op.dt2.had) {
                    f.distortionLevel = op.dt2.val & 0xff;
                    doUpdateFilter = true;
                }
                if (op.dt.had) {
                    f.outputVolume = op.dt.val & 0xff;
                    doUpdateFilter = true;
                }
                if (op.dvb.had) {
                    f.mode &= ~FILTER_CHANNEL_INPUT;
                    f.mode |= (op.dvb.val & 1) != 0 ? FILTER_CHANNEL_INPUT : 0;
                    doUpdateFilter = true;
                }
                if (op.egt.had) {
                    f.mode &= ~FILTER_OUTPUT;
                    f.mode |= (op.egt.val & 1) != 0 ? FILTER_OUTPUT : 0;
                    doUpdateFilter = true;
                }
                if (op.ksl.had) {
                    f.filterMatrix = op.ksl.val & 0xf;
                    doUpdateFilter = true;
                }
                if (op.ksr.had) {
                    f.mode &= ~(FILTER_LP | FILTER_HP | FILTER_BP);
                    if ((op.ksr.val & 1) != 0) f.mode |= FILTER_LP;
                    if ((op.ksr.val & 2) != 0) f.mode |= FILTER_BP;
                    if ((op.ksr.val & 4) != 0) f.mode |= FILTER_HP;
                    doUpdateFilter = true;
                }
                f.mode &= 0xff;
                if (doUpdateFilter) updateFilter(i, j);
            }
            if (panChanged) updatePanning(i);
            if (flagsChanged) {
                updateFlags(i, c.gate);
                c.phaseReset = false;
                c.phaseResetNoise = false;
                c.envReset = false;
            }
            if (envChanged) updateEnvelope(i);

            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (c.keyOn) {
                    if (i == WC) {
                        w(reg(i, REGISTER_WAVEFORM), ins.sid3.doWavetable && !ins.amiga.useSample ? 0 : 1); // wave channel mode
                    } else {
                        w(reg(i, REGISTER_WAVEFORM), c.wave);
                    }
                    w(reg(i, REGISTER_SPECIAL_WAVE), c.specialWave);
                    w(reg(i, REGISTER_ADSR_VOL), c.outVol);
                    w(reg(i, REGISTER_MIXMODE), c.mixMode);
                    w(reg(i, REGISTER_RING_MOD_SRC), c.ringSrc);
                    w(reg(i, REGISTER_SYNC_SRC), c.syncSrc);
                    w(reg(i, REGISTER_PHASE_MOD_SRC), c.phaseSrc);
                    w(reg(i, REGISTER_PHASE_INVERSION), c.phaseInv);
                    w(reg(i, REGISTER_FEEDBACK), c.feedback);
                    updateEnvelope(i);
                    updateFlags(i, false); // gate off
                    updateFlags(i, true); // gate on
                    c.gate = true;
                }
                if (c.keyOff) {
                    updateFlags(i, false);
                    c.gate = false;
                }
                if (c.rawFreq) {
                    c.freq &= 0xffffff;
                } else {
                    c.freq = Math.clamp(c.freq, 0, 0xffffff);
                }
                updateFreq(i);
                for (int j = 0; j < NUM_FILTERS; j++) {
                    Filter f = c.filt[j];
                    boolean doUpdateFilter = false;
                    double currentHz = (double) chipClock / Math.pow(2.0, 30) * (double) c.freq;
                    if (f.bindCutoffToNote && (!ins.sid3.filt[j].bindCutoffOnNote || c.keyOn)) {
                        double scaling = currentHz / freqForNote(f.bindCutoffToNoteCenter) - 1.0;
                        if (f.bindCutoffToNoteDir) scaling *= -1.0;
                        int cutoff = ins.sid3.filt[j].cutoff + (int) (scaling * (double) f.bindCutoffToNoteStrength * 80.0);
                        f.cutoff = Math.clamp(cutoff, 0, 0xffff);
                        doUpdateFilter = true;
                    }
                    if (f.bindResonanceToNote && (!ins.sid3.filt[j].bindResonanceOnNote || c.keyOn)) {
                        double scaling = currentHz / freqForNote(f.bindResonanceToNoteCenter) - 1.0;
                        if (f.bindResonanceToNoteDir) scaling *= -1.0;
                        int res = ins.sid3.filt[j].resonance + (int) (scaling * (double) f.bindResonanceToNoteStrength * 80.0 / 256.0);
                        f.resonance = Math.clamp(res, 0, 0xff);
                        doUpdateFilter = true;
                    }
                    if (doUpdateFilter) updateFilter(i, j);
                }
                if (c.pcm && i == WC) {
                    c.dacRate = c.freq;
                }
                c.noiseFreqChanged = true;
                if (c.independentNoiseFreq) {
                    c.noisePitch2 = c.pitch2;
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }

            if (c.noiseFreqChanged) {
                if (c.independentNoiseFreq) {
                    c.noiseFreq = c.calcNoiseFreq();
                } else {
                    c.noiseFreq = c.freq;
                }
                for (int k = 0; k < NOISE_MASKS.length; k++) {
                    if (NOISE_MASKS[k] == c.noiseLFSRMask) {
                        c.noiseFreq = (int) (c.noiseFreq * NOISE_SCALES[k]);
                        break;
                    }
                }
                c.noiseFreq = Math.clamp(c.noiseFreq, 0, 0xffffff);
                updateNoiseFreq(i);
                c.noiseFreqChanged = false;
            }
        }

        if (chan[WC].active && !chan[WC].pcm) {
            if (ws.tick()) doUpdateWave = true;
        }
        if (doUpdateWave) updateWave();
    }

    @Override
    public int dispatch(DivCommand c) {
        if (c.chan > NUM_CHANNELS - 1) return 0;
        Channel ch = chan[c.chan];
        boolean updEnv = false;
        DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SID3);
        int filter;
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.pcm = ins.amiga.useSample;
                if (ch.pcm && c.chan == WC) {
                    if (skipRegisterWrites) break;
                    if (value != NOTE_NULL) {
                        ch.dacSample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.dacSample);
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
                    }
                    ch.dacPos = 0;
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
                } else {
                    ch.pitchTable = pitchTable;
                }
                if (ch.insChanged) {
                    DivInstrument.SID3 s = ins.sid3;
                    ch.wave = (s.triOn ? WAVE_TRIANGLE : 0) | (s.sawOn ? WAVE_SAW : 0) | (s.pulseOn ? WAVE_PULSE : 0) |
                            (s.noiseOn ? WAVE_NOISE : 0) | (s.specialWaveOn ? WAVE_SPECIAL : 0);
                    ch.specialWave = s.specialWave & 0xff;
                    ch.attack = s.a & 0xff;
                    ch.decay = s.d & 0xff;
                    ch.sustain = s.s & 0xff;
                    ch.sr = s.sr & 0xff;
                    ch.release = s.r & 0xff;
                    ch.sync = s.oscSync != 0;
                    ch.ring = s.ringMod != 0;
                    ch.phase = s.phaseMod;
                    ch.oneBitNoise = s.oneBitNoise;
                    ch.mixMode = s.mixMode & 0xff;
                    ch.ringSrc = s.ringModSource & 0xff;
                    ch.syncSrc = s.syncSource & 0xff;
                    ch.phaseSrc = s.phaseModSource & 0xff;
                    ch.independentNoiseFreq = s.separateNoisePitch;
                    ch.phaseInv = s.phaseInv & 0xff;
                    ch.feedback = s.feedback & 0xff;
                    for (int j = 0; j < NUM_FILTERS; j++) {
                        DivInstrument.SID3.Filter sf = s.filt[j];
                        if (sf.init) {
                            Filter f = ch.filt[j];
                            f.cutoff = sf.cutoff;
                            f.resonance = sf.resonance & 0xff;
                            f.distortionLevel = sf.distortionLevel & 0xff;
                            f.enabled = sf.enabled;
                            f.filterMatrix = sf.filterMatrix & 0xff;
                            f.mode = sf.mode & 0xff;
                            f.outputVolume = sf.outputVolume & 0xff;
                            f.bindCutoffToNote = sf.bindCutoffToNote;
                            f.bindCutoffToNoteStrength = sf.bindCutoffToNoteStrength & 0xff;
                            f.bindCutoffToNoteCenter = sf.bindCutoffToNoteCenter & 0xff;
                            f.bindCutoffToNoteDir = sf.bindCutoffToNoteDir;
                            f.bindResonanceToNote = sf.bindResonanceToNote;
                            f.bindResonanceToNoteStrength = sf.bindResonanceToNoteStrength & 0xff;
                            f.bindResonanceToNoteCenter = sf.bindResonanceToNoteCenter & 0xff;
                            f.bindResonanceToNoteDir = sf.bindResonanceToNoteDir;
                            updateFilter(c.chan, j);
                        }
                    }
                    if (c.chan == WC && !ch.pcm) {
                        ws.changeWave1(ch.wavetable, false);
                        ws.init(ins, 256, 255, ch.insChanged);
                    }
                }
                if (ins.sid3.resetDuty || ch.insChanged) {
                    ch.duty = ins.sid3.duty;
                    updateDuty(c.chan);
                }
                ch.insChanged = false;
                ch.macroInit(ins);
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.keyOn = false;
                break;
            case NOTE_OFF_ENV:
                ch.active = false;
                ch.keyOff = true;
                ch.keyOn = false;
                ch.std.release();
                break;
            case ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                    ch.ins = c.value;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        ch.vol = ch.outVol;
                        w(reg(c.chan, REGISTER_ADSR_VOL), ch.vol);
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) return ch.vol;
                return ch.outVol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2);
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
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta || parent.song.compatFlags.preNoteNoEffect) {
                        ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SID3));
                        ch.keyOn = true;
                    }
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case PANNING: {
                boolean updPan = false;
                if (!ch.std.panL.has) {
                    ch.panLeft = c.value & 0xff;
                    updPan = true;
                }
                if (!ch.std.panR.has) {
                    ch.panRight = c.value2 & 0xff;
                    updPan = true;
                }
                if (updPan) updatePanning(c.chan);
                break;
            }
            case GET_VOLMAX:
                return MAX_VOL;
            case WAVE:
                if (c.chan == WC && ins.sid3.doWavetable) {
                    ch.wavetable = c.value & 0xff;
                    ws.changeWave1(ch.wave); // (sic: furnace passes .wave)
                } else {
                    ch.wave = c.value & 0xff;
                    w(reg(c.chan, REGISTER_WAVEFORM), ch.wave);
                }
                break;
            case SID3_SPECIAL_WAVE:
                ch.specialWave = (c.value % NUM_SPECIAL_WAVES) & 0xff;
                w(reg(c.chan, REGISTER_SPECIAL_WAVE), ch.specialWave);
                break;
            case C64_EXTENDED:
                ch.ring = (c.value & 1) != 0;
                ch.sync = (c.value & 2) != 0;
                ch.phase = (c.value & 4) != 0;
                updateFlags(c.chan, ch.gate);
                break;
            case C64_DUTY_RESET:
                if ((c.value & 15) != 0) {
                    ch.duty = ins.sid3.duty;
                    updateDuty(c.chan);
                }
                ch.resetDuty = (c.value >> 4) != 0;
                break;
            case SID3_RING_MOD_SRC:
                ch.ringSrc = (c.value % (NUM_CHANNELS + 1)) & 0xff;
                w(reg(c.chan, REGISTER_RING_MOD_SRC), ch.ringSrc);
                break;
            case SID3_HARD_SYNC_SRC:
                ch.syncSrc = (c.value % NUM_CHANNELS) & 0xff;
                w(reg(c.chan, REGISTER_SYNC_SRC), ch.syncSrc);
                break;
            case SID3_PHASE_MOD_SRC:
                ch.phaseSrc = (c.value % NUM_CHANNELS) & 0xff;
                w(reg(c.chan, REGISTER_PHASE_MOD_SRC), ch.phaseSrc);
                break;
            case FM_AR:
                ch.attack = c.value & 0xff;
                updEnv = true;
                break;
            case FM_DR:
                ch.decay = c.value & 0xff;
                updEnv = true;
                break;
            case FM_SL:
                ch.sustain = c.value & 0xff;
                updEnv = true;
                break;
            case FM_D2R:
                ch.sr = c.value & 0xff;
                updEnv = true;
                break;
            case FM_RR:
                ch.release = c.value & 0xff;
                updEnv = true;
                break;
            case SID3_WAVE_MIX:
                ch.mixMode = (c.value % 5) & 0xff;
                w(reg(c.chan, REGISTER_MIXMODE), ch.mixMode);
                break;
            case SID3_LFSR_FEEDBACK_BITS:
                ch.noiseLFSRMask &= ~(0xff << (8 * c.value2));
                ch.noiseLFSRMask |= (c.value & (c.value2 == 3 ? 0x3f : 0xff)) << (8 * c.value2);
                updateNoiseLFSRMask(c.chan);
                ch.noiseFreqChanged = true;
                break;
            case SID3_1_BIT_NOISE:
                if (c.chan == WC) {
                    w(reg(c.chan, REGISTER_WAVEFORM), c.value & 1); // PCM mode
                } else if ((ch.oneBitNoise ? 1 : 0) != (c.value & 1)) {
                    ch.oneBitNoise = (c.value & 1) != 0;
                    updateFlags(c.chan, ch.gate);
                }
                break;
            case C64_FINE_DUTY:
                ch.duty = (c.value & 0xfff) << 4;
                updateDuty(c.chan);
                break;
            case FM_FB:
                ch.feedback = c.value & 0xff;
                w(reg(c.chan, REGISTER_FEEDBACK), ch.feedback);
                break;
            case SID3_CHANNEL_INVERSION:
                ch.phaseInv = c.value & 3;
                w(reg(c.chan, REGISTER_PHASE_INVERSION), ch.phaseInv);
                break;
            case C64_FINE_CUTOFF:
                ch.filt[c.value2].cutoff = (c.value & 0xfff) << 4;
                updateFilter(c.chan, c.value2);
                break;
            case C64_RESONANCE:
                ch.filt[c.value2].resonance = c.value & 0xff;
                updateFilter(c.chan, c.value2);
                break;
            case SID3_FILTER_OUTPUT_VOLUME:
                ch.filt[c.value2].outputVolume = c.value & 0xff;
                updateFilter(c.chan, c.value2);
                break;
            case SID3_FILTER_DISTORTION:
                ch.filt[c.value2].distortionLevel = c.value & 0xff;
                updateFilter(c.chan, c.value2);
                break;
            case C64_FILTER_MODE: {
                Filter f = ch.filt[(c.value >> 4) & 3];
                f.mode &= ~(FILTER_LP | FILTER_HP | FILTER_BP);
                if ((c.value & 1) != 0) f.mode |= FILTER_LP;
                if ((c.value & 2) != 0) f.mode |= FILTER_BP;
                if ((c.value & 4) != 0) f.mode |= FILTER_HP;
                updateFilter(c.chan, (c.value >> 4) & 3);
                break;
            }
            case SID3_FILTER_CONNECTION: {
                Filter f = ch.filt[(c.value >> 4) & 3];
                f.mode &= ~(FILTER_CHANNEL_INPUT | FILTER_OUTPUT);
                if ((c.value & 1) != 0) f.mode |= FILTER_CHANNEL_INPUT;
                if ((c.value & 2) != 0) f.mode |= FILTER_OUTPUT;
                updateFilter(c.chan, (c.value >> 4) & 3);
                break;
            }
            case SID3_FILTER_MATRIX:
                ch.filt[(c.value >> 4) & 3].filterMatrix = c.value & 0xf;
                updateFilter(c.chan, (c.value >> 4) & 3);
                break;
            case SID3_FILTER_ENABLE:
                ch.filt[(c.value >> 4) & 3].enabled = (c.value & 1) != 0;
                updateFilter(c.chan, (c.value >> 4) & 3);
                break;
            case C64_PW_SLIDE:
                ch.pwSlide = (short) (c.value * c.value2 * 16);
                break;
            case C64_CUTOFF_SLIDE:
                filter = Math.abs(c.value2) - 1;
                ch.filt[filter].cutoffSlide = (short) (c.value * (c.value2 > 0 ? 1 : -1) * 16);
                break;
            case SID3_PHASE_RESET:
                ch.phaseResetCounter = (short) c.value;
                break;
            case SID3_NOISE_PHASE_RESET:
                ch.noisePhaseResetCounter = (short) c.value;
                break;
            case SID3_ENVELOPE_RESET:
                ch.envelopeResetCounter = (short) c.value;
                break;
            case SID3_CUTOFF_SCALING:
                ch.filt[(c.value >> 4) & 3].bindCutoffToNote = (c.value & 1) != 0;
                ch.filt[(c.value >> 4) & 3].bindCutoffToNoteDir = (c.value & 2) != 0;
                ch.freqChanged = true;
                break;
            case SID3_RESONANCE_SCALING:
                ch.filt[(c.value >> 4) & 3].bindResonanceToNote = (c.value & 1) != 0;
                ch.filt[(c.value >> 4) & 3].bindResonanceToNoteDir = (c.value & 2) != 0;
                ch.freqChanged = true;
                break;
            case SAMPLE_POS:
                ch.dacPos = c.value;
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
            default:
                break;
        }
        if (updEnv) updateEnvelope(c.chan);
        return 1;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        sid3.setMuted(ch, mute);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < NUM_CHANNELS; i++) {
            chan[i].insChanged = true;
            if (chan[i].active) {
                chan[i].keyOn = true;
                chan[i].freqChanged = true;
            }
        }
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < NUM_CHANNELS; i++) if (chan[i].ins == ins) chan[i].insChanged = true;
    }

    @Override
    public void notifyWaveChange(int wave) {
        if (chan[WC].wavetable == wave) {
            ws.changeWave1(wave, false);
            updateWave();
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < NUM_CHANNELS; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffffff, false, linear);
        samplePitchTable.update(chan, parent.song.tuning, 1, 1, 0xffffff, false, linear, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffffff;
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
        return (chan[ch].panLeft << 8) | chan[ch].panRight;
    }

    @Override
    public float getPostAmp() {
        return 1.0f;
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void reset() {
        writes.clear();
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < NUM_CHANNELS; i++) {
            Channel c = chan[i] = new Channel(linear);
            c.pitchTable = pitchTable;
            c.std.setEngine(parent);
            c.vol = MAX_VOL;
            for (int j = 0; j < NUM_FILTERS; j++) {
                c.filt[j].enabled = false;
                updateFilter(i, j);
                c.filt[j].cutoffSlide = 0;
            }
            c.panLeft = c.panRight = 0xff;
            c.freq = c.noiseFreq = 0;
            updatePanning(i);
            c.noiseLFSRMask = 1 | (1 << 23) | (1 << 25) | (1 << 29);
            c.pwSlide = 0;
            c.phaseResetCounter = -1;
            c.noisePhaseResetCounter = -1;
            c.envelopeResetCounter = -1;
        }
        sampleTick = 0;
        updateSample = false;
        ws.setEngine(parent);
        ws.init(null, 256, 255, false);
        sid3.reset();
        java.util.Arrays.fill(regPool, 0);
    }

    @Override
    public void poke(int addr, int val) {
        w(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 1000000;
        checkCustomClock(flags);
        // quarterClock divides the clock by 4 only while not exporting: a render is an export
        rate = chipClock;
        sid3.setClockRate(chipClock);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < NUM_CHANNELS; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return NUM_CHANNELS;
    }
}
