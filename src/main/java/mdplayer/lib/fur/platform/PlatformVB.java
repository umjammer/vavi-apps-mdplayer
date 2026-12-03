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
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.DivWavetable;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Nintendo Virtual Boy VSU (port of platform/vb.cpp, register dump only).
 * <p>
 * the envelope warnings read back from the emulator are left out.
 */
public class PlatformVB extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;

    static class Channel extends SharedChannel {
        int antiClickPeriodCount, antiClickWavePos;
        int pan = 255, envLow, envHigh;
        boolean deferredWaveUpdate, intWritten;
        int wave = -1;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[6];
    private final boolean[] isMuted = new boolean[6];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private boolean antiClickEnabled, screwThis, romMode;
    private int modulation;
    private final int[] modTable = new int[32];

    private void chWrite(int c, int a, int v) {
        rWrite(0x400 + (c << 6) + (a << 2), v);
    }

    private void updateWave(int ch) {
        if (romMode) return;
        if (ch >= 5) return;
        Channel c = chan[ch];
        for (int i = 0; i < 32; i++) {
            rWrite((ch << 7) + (i << 2), c.ws.output[(i + c.antiClickWavePos) & 31]);
        }
        c.antiClickWavePos &= 31;
    }

    private void writeEnv(int ch) {
        writeEnv(ch, false);
    }

    private void writeEnv(int ch, boolean upperByteToo) {
        chWrite(ch, 0x04, (chan[ch].outVol << 4) | (chan[ch].envLow & 15));
        if (ch < 5 || upperByteToo) {
            chWrite(ch, 0x05, chan[ch].envHigh);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        boolean mustUpdateWaves = false;

        for (int i = 0; i < 6; i++) {
            Channel c = chan[i];
            int actualFreq = 2047 - c.freq;
            if (antiClickEnabled && !screwThis && sysTick && actualFreq > 0) {
                c.antiClickPeriodCount += (int) (chipClock / Math.max(parent.divider, 1.0f));
                c.antiClickWavePos += c.antiClickPeriodCount / actualFreq;
                c.antiClickPeriodCount %= actualFreq;
            }

            c.std.next();
            if (c.std.phaseReset.had && c.std.phaseReset.val == 1) {
                chWrite(i, 0x00, 0x80);
                c.intWritten = true;
                c.antiClickWavePos = 0;
                c.antiClickPeriodCount = 0;
            }
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol & 15, Math.min(15, c.std.vol.val), 15);
                writeEnv(i);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (i == 5 && c.std.duty.had) {
                if ((c.std.duty.val & 7) != ((c.envHigh >> 4) & 7)) {
                    c.envHigh &= ~0x70;
                    c.envHigh |= (c.std.duty.val & 7) << 4;
                    writeEnv(i, true);
                }
            }
            if (c.std.wave.had) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    if (romMode) {
                        chWrite(i, 0x06, c.wave);
                    }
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
                chWrite(i, 0x01, isMuted[i] ? 0 : c.pan);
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
            if (c.active) {
                if (c.ws.tick() || (c.std.phaseReset.had && c.std.phaseReset.val == 1)) {
                    if (!romMode) {
                        c.deferredWaveUpdate = true;
                    }
                    mustUpdateWaves = true;
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq < 1) c.freq = 1;
                    if (c.freq > 2047) c.freq = 2047;
                    c.freq = 2048 - c.freq;
                }
                chWrite(i, 0x02, c.freq & 0xff);
                chWrite(i, 0x03, c.freq >> 8);
                if (c.keyOff) {
                    chWrite(i, 0x04, 0);
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }

        if (mustUpdateWaves && !romMode) {
            if (!screwThis) {
                rWrite(0x580, 1);
            }
            for (int i = 0; i < 5; i++) {
                updateWave(i);
            }
            if (!screwThis) {
                for (int i = 0; i < 6; i++) {
                    if (chan[i].intWritten) {
                        chWrite(i, 0x00, 0x80);
                    }
                }
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_PCE);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (c.chan == 4 && ch.insChanged && ins.fds.initModTableWithFirstWave) {
                    chWrite(4, 0x00, 0x00);
                    for (int i = 0; i < 32; i++) {
                        modTable[i] = ins.fds.modTable[i];
                        rWrite(0x280 + (i << 2), modTable[i]);
                    }
                    chWrite(4, 0x00, 0x80);
                }
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                    writeEnv(c.chan);
                }
                if (ch.wave < 0) {
                    ch.wave = 0;
                    ch.ws.changeWave1(ch.wave);
                }
                ch.ws.init(ins, 32, 63, ch.insChanged);
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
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
                            writeEnv(c.chan);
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
                if (romMode) {
                    chWrite(c.chan, 0x06, ch.wave);
                }
                ch.keyOn = true;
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
            case STD_NOISE_MODE:
                if (c.chan != 5) break;
                ch.envHigh &= ~0x70;
                ch.envHigh |= (c.value & 7) << 4;
                writeEnv(c.chan, true);
                break;
            case STD_NOISE_FREQ:
                ch.envHigh &= ~3;
                ch.envHigh |= (c.value >> 4) & 3;
                ch.envLow = c.value & 15;
                writeEnv(c.chan, true);
                break;
            case FDS_MOD_DEPTH:
                if (c.chan != 4) break;
                modulation = (c.value & 15) << 4;
                chWrite(4, 0x07, modulation);
                ch.envHigh &= ~0x70;
                if (modulation != 0) {
                    ch.envHigh |= 0x40 | (c.value & 0xf0);
                }
                writeEnv(4);
                break;
            case GB_SWEEP_TIME:
                if (c.chan != 4) break;
                modulation = c.value;
                chWrite(4, 0x07, modulation);
                ch.envHigh &= ~0x70;
                if (modulation != 0) {
                    ch.envHigh |= 0x40;
                }
                writeEnv(4);
                break;
            case FDS_MOD_WAVE: {
                if (c.chan != 4) break;
                DivWavetable wt = parent.getWave(c.value);
                chWrite(4, 0x00, 0x00);
                for (int i = 0; i < 32; i++) {
                    if (wt.max < 1 || wt.len < 1) {
                        modTable[i] = 0;
                    } else {
                        modTable[i] = Math.clamp((wt.data[i * wt.len / 32] * 255 / wt.max) - 128, -128, 127);
                    }
                    rWrite(0x280 + (i << 2), modTable[i]);
                }
                chWrite(4, 0x00, 0x80);
                break;
            }
            case PANNING:
                ch.pan = (c.value & 0xf0) | ((c.value2 & 0xff) >> 4);
                chWrite(c.chan, 0x01, isMuted[c.chan] ? 0 : ch.pan);
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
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
        chWrite(ch, 0x01, isMuted[ch] ? 0 : chan[ch].pan);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 6; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            updateWave(i);
            if (romMode) {
                chWrite(i, 0x06, chan[i].wave);
            }
            chWrite(i, 0x01, isMuted[i] ? 0 : chan[i].pan);
        }
        if (chan[5].active) {
            writeEnv(5, true);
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
    public void reset() {
        for (int i = 0; i < 6; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent, 0);
            chan[i].ws.init(null, 32, 63, false);
        }
        if (dumpWrites) {
            rWrite(0x580, 0xff);
        }
        modulation = 0;
        java.util.Arrays.fill(modTable, 0);
        updateROMWaves();
        for (int i = 0; i < 6; i++) {
            chWrite(i, 0x01, isMuted[i] ? 0 : chan[i].pan);
            chWrite(i, 0x05, 0x00);
            chan[i].intWritten = true;
            chWrite(i, 0x00, 0x80);
            chWrite(i, 0x06, romMode ? 0 : i);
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

    private void updateROMWaves() {
        if (!romMode) return;
        for (int i = 0; i < 5; i++) {
            DivWavetable w = parent.getWave(i);
            for (int j = 0; j < 32; j++) {
                int data;
                if (w.max < 1 || w.len < 1) {
                    data = 0;
                } else {
                    data = Math.clamp(w.data[j * w.len / 32] * 63 / w.max, 0, 63);
                }
                rWrite((i << 7) + (j << 2), data);
            }
        }
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 6; i++) {
            if (chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
        updateROMWaves();
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 6; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x7ff, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x7ff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 5000000;
        checkCustomClock(flags);
        rate = chipClock;
        romMode = flags.getBool("romMode", false);
        antiClickEnabled = !flags.getBool("noAntiClick", false);
        screwThis = flags.getBool("screwThis", false);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 6; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 6;
    }
}
