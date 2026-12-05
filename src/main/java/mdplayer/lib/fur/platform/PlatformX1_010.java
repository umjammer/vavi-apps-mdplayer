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
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.DivWavetable;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Seta/Allumer X1-010 (port of platform/x1_010.cpp, register dump only).
 * <p>
 * the chip ram is shadowed here because furnace reads the control register back.
 * the banked mode's bank slots are external logic: neither furnace's VGM nor this one carries them.
 */
public class PlatformX1_010 extends DivDispatch {

    private static final int CHIP_FREQBASE = 4194304;

    static class Channel extends SharedChannel {
        // envelope
        int envShape = -1, envPeriod, envSlide, envSlidefrac;
        boolean envEnable, envOneshot, envSplit, envHinvR, envVinvR, envHinvL, envVinvL;

        int fixedFreq;
        int wave = -1, sample = -1;
        int pan = 255, autoEnvNum, autoEnvDen;
        boolean envChanged = true, pcm, setPos;
        int lvol = 15, rvol = 15;
        int macroVolMul = 15;
        int waveBank;
        int bankSlot;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(15, linear);
        }

        void reset() {
            freq = baseFreq = pitch = pitch2 = note = 0;
            wave = sample = ins = -1;
            pan = 255;
            autoEnvNum = autoEnvDen = 0;
            active = false;
            insChanged = envChanged = freqChanged = true;
            keyOn = keyOff = inPorta = pcm = setPos = false;
            vol = outVol = lvol = rvol = 15;
            waveBank = 0;
            envShape = -1;
            envPeriod = 0;
            envEnable = envOneshot = envSplit = envHinvR = envVinvR = envHinvL = envVinvL = false;
        }

        /** sets the flags from the macro/effect bits; returns which changed */
        int setEnvFlags(int v) {
            int changed = 0;
            boolean[] next = {(v & 1) != 0, (v & 2) != 0, (v & 4) != 0, (v & 8) != 0, (v & 16) != 0, (v & 32) != 0, (v & 64) != 0};
            boolean[] cur = {envEnable, envOneshot, envSplit, envHinvR, envVinvR, envHinvL, envVinvL};
            for (int i = 0; i < 7; i++) if (next[i] != cur[i]) changed |= 1 << i;
            envEnable = next[0];
            envOneshot = next[1];
            envSplit = next[2];
            envHinvR = next[3];
            envVinvR = next[4];
            envHinvL = next[5];
            envVinvL = next[6];
            return changed;
        }
    }

    private final Channel[] chan = new Channel[16];
    private final boolean[] isMuted = new boolean[16];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final int[] ram = new int[0x2000];
    private byte[] sampleMem;
    private int sampleMemLen;
    private final int[] sampleOffX1 = new int[32768];
    private final int[] bankSlot = new int[8];
    private boolean stereo, isBanked;

    private void rw(int a, int v) {
        if (!skipRegisterWrites) {
            ram[a & 0x1fff] = v & 0xff;
            rWrite(a, v & 0xff);
        }
    }

    private int chRead(int c, int a) {
        return ram[(c << 3) | (a & 7)];
    }

    private void chWrite(int c, int a, int v) {
        rw((c << 3) | (a & 7), v);
    }

    private void waveWrite(int c, int a, int v) {
        rw(0x1000 | (chan[c].waveBank << 11) | (c << 7) | (a & 0x7f), (v - 128) & 0xff);
    }

    private void envFill(int c, int a) {
        rw(0x800 | (c << 7) | (a & 0x7f), (chan[c].lvol << 4) | chan[c].rvol);
    }

    private void envWrite(int c, int a, int l, int r) {
        rw(0x800 | (c << 7) | (a & 0x7f), (((chan[c].lvol * l) / 15) << 4) | ((chan[c].rvol * r) / 15));
    }

    private void refreshControl(int c) {
        Channel ch = chan[c];
        chWrite(c, 0, ch.active ? (ch.pcm ? 1 : ((ch.envEnable && ch.envOneshot) ? 7 : 3)) : 0);
    }

    private void updateWave(int ch) {
        Channel c = chan[ch];
        if (c.active) {
            c.waveBank ^= 1;
        }
        for (int i = 0; i < 128; i++) {
            waveWrite(ch, i, c.ws.output[i]);
        }
        if (!c.pcm) {
            chWrite(ch, 1, (c.waveBank << 4) | (ch & 0xf));
        }
    }

    private void updateEnvelope(int ch) {
        Channel c = chan[ch];
        if (!c.pcm) {
            if (isMuted[ch]) {
                for (int i = 0; i < 128; i++) {
                    rw(0x800 | (ch << 7) | (i & 0x7f), 0);
                }
            } else {
                if (!c.envEnable) {
                    for (int i = 0; i < 128; i++) {
                        envFill(ch, i);
                    }
                } else {
                    DivWavetable wt = parent.getWave(c.envShape);
                    for (int i = 0; i < 128; i++) {
                        if (wt.max < 1 || wt.len < 1) {
                            envFill(ch, i);
                        } else if (c.envSplit || c.envHinvR || c.envVinvR || c.envHinvL || c.envVinvL) { // Stereo config
                            int la = i, ra = i;
                            int lo, ro;
                            if (c.envHinvR) ra = 127 - i;
                            if (c.envHinvL) la = 127 - i;
                            if (c.envSplit) { // Split shape to left and right half
                                lo = wt.data[la * (wt.len / 128 / 2)] * 15 / wt.max;
                                ro = wt.data[(ra + 128) * (wt.len / 128 / 2)] * 15 / wt.max;
                            } else {
                                lo = wt.data[la * wt.len / 128] * 15 / wt.max;
                                ro = wt.data[ra * wt.len / 128] * 15 / wt.max;
                            }
                            if (c.envVinvR) ro = 15 - ro;
                            if (c.envVinvL) lo = 15 - lo;
                            envWrite(ch, i, Math.clamp(lo, 0, 15), Math.clamp(ro, 0, 15));
                        } else {
                            int out = Math.clamp(wt.data[i * wt.len / 128] * 15 / wt.max, 0, 15);
                            envWrite(ch, i, out, out);
                        }
                    }
                }
            }
            chWrite(ch, 5, 0x10 | (ch & 0xf));
        } else {
            chWrite(ch, 1, isMuted[ch] ? 0 : ((c.lvol << 4) | c.rvol));
        }
    }

    /** the envelope flag bits that make envChanged when they change, besides enable */
    private static final int ENV_SHAPE_BITS = 4 | 8 | 16 | 32 | 64;

    private void applyEnvFlags(int i, int v) {
        Channel c = chan[i];
        int changed = c.setEnvFlags(v);
        if ((changed & 1) != 0) {
            if (!c.pcm) {
                if (!isMuted[i]) {
                    c.envChanged = true;
                }
                refreshControl(i);
            }
        }
        if ((changed & 2) != 0) {
            if (!c.pcm) {
                refreshControl(i);
            }
        }
        if ((changed & ENV_SHAPE_BITS) != 0) {
            if (!isMuted[i] && !c.pcm) {
                c.envChanged = true;
            }
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 16; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                int macroVol = (byte) (((c.vol & 15) * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul);
                if (!isMuted[i] && macroVol != c.outVol) {
                    c.outVol = macroVol;
                    c.envChanged = true;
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
            if (c.std.wave.had && !c.pcm) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    if (!c.pcm) {
                        c.ws.changeWave1(c.wave);
                        if (!c.keyOff) c.keyOn = true;
                    }
                }
            }
            if (c.std.panL.had) {
                c.pan &= 0x0f;
                c.pan |= (c.std.panL.val & 15) << 4;
                c.envChanged = true;
            }
            if (c.std.panR.had) {
                c.pan &= 0xf0;
                c.pan |= c.std.panR.val & 15;
                c.envChanged = true;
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
            if (c.std.ex1.had) {
                applyEnvFlags(i, c.std.ex1.val);
            }
            if (c.std.ex2.had) {
                if (c.envShape != c.std.ex2.val) {
                    c.envShape = c.std.ex2.val;
                    if (!c.pcm) {
                        if (c.envEnable && !isMuted[i]) {
                            c.envChanged = true;
                        }
                        if (!c.keyOff) c.keyOn = true;
                    }
                }
            }
            if (c.std.ex3.had) {
                c.autoEnvNum = c.std.ex3.val & 0xff;
                if (!c.pcm) {
                    c.freqChanged = true;
                    if (!c.std.alg.will) c.autoEnvDen = 1;
                }
            }
            if (c.std.alg.had) {
                c.autoEnvDen = c.std.alg.val & 0xff;
                if (!c.pcm) {
                    c.freqChanged = true;
                    if (!c.std.ex3.will) c.autoEnvNum = 1;
                }
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val != 0 && c.active && c.pcm) {
                    chWrite(i, 0, 0);
                    refreshControl(i);
                }
            }
            if (c.active) {
                if (c.ws.tick()) {
                    updateWave(i);
                }
            }
            if (c.envChanged) {
                c.lvol = isMuted[i] ? 0 : (((c.outVol & 0xf) * ((c.pan >> 4) & 0xf)) / 15);
                c.rvol = isMuted[i] ? 0 : (((c.outVol & 0xf) * (c.pan & 0xf)) / 15);
                updateEnvelope(i);
                c.envChanged = false;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (c.fixedFreq != 0) c.freq = c.fixedFreq;
                if (c.pcm) {
                    if (!c.rawFreq) {
                        c.freq = Math.clamp(c.freq, 1, 255);
                    }
                    chWrite(i, 2, c.freq & 0xff);
                } else {
                    if (!c.rawFreq) {
                        c.freq = Math.clamp(c.freq, 0, 65535);
                    }
                    chWrite(i, 2, c.freq & 0xff);
                    chWrite(i, 3, (c.freq >> 8) & 0xff);
                    if (c.freqChanged && c.autoEnvNum > 0 && c.autoEnvDen > 0) {
                        c.envPeriod = (c.freq * c.autoEnvDen / c.autoEnvNum) >> 12;
                        chWrite(i, 4, c.envPeriod);
                    }
                }
                if (c.keyOn || c.keyOff || (chRead(i, 0) & 1) != 0) {
                    refreshControl(i);
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
            if (sysTick) {
                if (c.envSlide != 0) {
                    c.envSlidefrac += c.envSlide;
                    while (c.envSlidefrac > 0xf) {
                        c.envSlidefrac -= 0x10;
                        if (c.envPeriod < 0xff) {
                            c.envPeriod++;
                            if (!c.pcm) {
                                chWrite(i, 4, c.envPeriod);
                            }
                        }
                    }
                    while (c.envSlidefrac < -0xf) {
                        c.envSlidefrac += 0x10;
                        if (c.envPeriod > 0) {
                            c.envPeriod--;
                            if (!c.pcm) {
                                chWrite(i, 4, c.envPeriod);
                            }
                        }
                    }
                }
            }
        }
    }

    private void resetRegs(int ch) {
        chWrite(ch, 0, 0); // reset
        chWrite(ch, 1, 0);
        chWrite(ch, 2, 0);
        chWrite(ch, 4, 0);
        chWrite(ch, 5, 0);
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                chWrite(c.chan, 0, 0); // reset previous note
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_X1_010);
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 15;
                if (ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample || ch.pcm) {
                    if (ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample) {
                        ch.pcm = true;
                    } else {
                        ch.pcm = false;
                        ch.sampleNote = NOTE_NULL;
                        ch.sampleNoteDelta = 0;
                        resetRegs(c.chan);
                        updateWave(c.chan);
                    }
                }
                if (ch.pcm) {
                    if (skipRegisterWrites) break;
                    ch.macroInit(ins);
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    }
                    if (ch.sample >= 0 && ch.sample < parent.song.sample.size()) {
                        DivSample s = parent.getSample(ch.sample);
                        int len8 = s.length[DivSample.DEPTH_8BIT];
                        if (isBanked) {
                            ch.bankSlot = ins.x1_010BankSlot;
                            bankSlot[ch.bankSlot & 7] = sampleOffX1[ch.sample] >> 17;
                            int bankedOffs = (ch.bankSlot << 17) | (sampleOffX1[ch.sample] & 0x1ffff);
                            chWrite(c.chan, 4, (bankedOffs >> 12) & 0xff);
                            int end = (bankedOffs + Math.min(len8, 0x1ffff) + 0xfff) & ~0xfff; // padded
                            chWrite(c.chan, 5, (0x100 - (end >> 12)) & 0xff);
                        } else {
                            chWrite(c.chan, 4, (sampleOffX1[ch.sample] >> 12) & 0xff);
                            int end = (sampleOffX1[ch.sample] + len8 + 0xfff) & ~0xfff; // padded
                            chWrite(c.chan, 5, (0x100 - (end >> 12)) & 0xff);
                        }
                        if (value != NOTE_NULL) {
                            ch.note = value;
                            ch.baseFreq = ch.calcBaseFreq(ch.note);
                            ch.fixedFreq = 0;
                            ch.freqChanged = true;
                        }
                    } else {
                        ch.macroInit(null);
                        ch.outVol = ch.vol;
                        resetRegs(c.chan);
                    }
                } else if (value != NOTE_NULL) {
                    ch.pitchTable = pitchTable;
                    ch.note = value;
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                    ch.fixedFreq = 0;
                    ch.freqChanged = true;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.envChanged = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (ch.wave < 0) {
                    ch.wave = 0;
                    ch.ws.changeWave1(ch.wave);
                }
                ch.ws.init(ins, 128, 255, ch.insChanged);
                ch.insChanged = false;
                refreshControl(c.chan);
                break;
            }
            case NOTE_OFF:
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
                        if (ch.outVol != c.value) {
                            ch.outVol = c.value;
                            if (!isMuted[c.chan]) {
                                ch.envChanged = true;
                            }
                        }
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
                ch.wave = c.value;
                ch.ws.changeWave1(ch.wave);
                ch.keyOn = true;
                break;
            case X1_010_ENVELOPE_SHAPE:
                if (ch.envShape != c.value) {
                    ch.envShape = c.value;
                    if (!ch.pcm) {
                        if (ch.envEnable && !isMuted[c.chan]) {
                            ch.envChanged = true;
                        }
                        ch.keyOn = true;
                    }
                }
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
            case SAMPLE_MODE:
                if (ch.pcm != ((c.value & 1) != 0)) {
                    ch.pcm = (c.value & 1) != 0;
                    ch.freqChanged = true;
                    ch.envChanged = true;
                }
                break;
            case PANNING: {
                if (!stereo) break;
                int newPan = ((c.value & 0xf0) | (c.value2 >> 4)) & 0xff;
                if (ch.pan != newPan) {
                    ch.pan = newPan;
                    if (!isMuted[c.chan]) {
                        ch.envChanged = true;
                    }
                }
                break;
            }
            case LEGATO:
                ch.note = c.value;
                ch.baseFreq = ch.calcBaseFreq(ch.note + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_X1_010));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat()) {
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                }
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_FREQ:
                if (ch.pcm) {
                    ch.freq = Math.max(1, c.value & 0xff);
                    chWrite(c.chan, 2, ch.freq & 0xff);
                    if ((chRead(c.chan, 0) & 1) != 0) {
                        refreshControl(c.chan);
                    }
                }
                break;
            case X1_010_ENVELOPE_MODE:
                applyEnvFlags(c.chan, c.value);
                break;
            case X1_010_ENVELOPE_PERIOD:
                ch.envPeriod = c.value;
                if (!ch.pcm) {
                    chWrite(c.chan, 4, ch.envPeriod);
                }
                break;
            case X1_010_ENVELOPE_SLIDE:
                ch.envSlide = c.value;
                break;
            case X1_010_AUTO_ENVELOPE:
                ch.autoEnvNum = (c.value >> 4) & 0xff;
                ch.autoEnvDen = c.value & 15;
                ch.freqChanged = true;
                break;
            case X1_010_SAMPLE_BANK_SLOT:
                ch.bankSlot = c.value & 7;
                break;
            case GET_VOLMAX:
                return 15;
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
        chan[ch].envChanged = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 16; i++) {
            chan[i].insChanged = true;
            chan[i].envChanged = true;
            chan[i].freqChanged = true;
            updateWave(i);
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
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 16; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 16; i++) {
            if (chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
    }

    @Override
    public void reset() {
        Arrays.fill(ram, 0);
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 16; i++) {
            chan[i] = new Channel(linear);
            chan[i].reset();
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent);
            chan[i].ws.init(null, 128, 255, false);
        }
        for (int i = 0; i < 16; i++) {
            chWrite(i, 0, 0);
        }
        for (int b = 0; b < 8; b++) {
            bankSlot[b] = b;
        }
    }

    @Override
    public int getOutputCount() {
        return stereo ? 2 : 1;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffff, false, linear);
        samplePitchTable.update(chan, parent.song.tuning, chipClock, 8192, 0xff, false, linear, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void poke(int addr, int val) {
        rw(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 1 -> (int) (50000000.0 / 3.0);
            case 2 -> (int) (COLOR_NTSC * 4.0);
            default -> 16000000;
        };
        checkCustomClock(flags);
        rate = chipClock / 512;
        stereo = flags.getBool("stereo", false);
        isBanked = flags.getBool("isBanked", false);
        notifyPitchTable(-1);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index >= 0 ? sampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? (isBanked ? 16777216 : 1048576) : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index >= 0 ? sampleMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        sampleMem = new byte[16777216];
        Arrays.fill(sampleOffX1, 0);
        int cap = getSampleMemCapacity(0);
        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOffX1[i] = 0;
                continue;
            }
            int paddedLen = (s.length[DivSample.DEPTH_8BIT] + 4095) & ~0xfff;
            if (isBanked) {
                // fit sample bank size to 128KB for Seta 2 external bankswitching logic (not emulated yet!)
                if (paddedLen > 131072) {
                    paddedLen = 131072;
                }
                if ((memPos & 0xfe0000) != ((memPos + paddedLen) & 0xfe0000)) {
                    memPos = (memPos + 0x1ffff) & 0xfe0000;
                }
            }
            if (memPos >= cap) {
                break;
            }
            byte[] d8 = s.data8();
            if (d8 != null) System.arraycopy(d8, 0, sampleMem, memPos, Math.min(Math.min(paddedLen, cap - memPos), d8.length));
            sampleOffX1[i] = memPos;
            memPos += paddedLen;
        }
        sampleMemLen = memPos + 256;
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        stereo = false;
        for (int i = 0; i < 16; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        sampleMem = new byte[16777216];
        sampleMemLen = 0;
        reset();
        return 16;
    }
}
