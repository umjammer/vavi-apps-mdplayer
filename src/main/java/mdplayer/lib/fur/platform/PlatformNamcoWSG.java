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
import mdplayer.lib.namco.NamcoWsg;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Namco WSG, Pole Position, C15 and C30 (port of platform/namcowsg.cpp). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}: there is no VGM form.
 */
public class PlatformNamcoWSG extends DivDispatch {

    private static final int CHIP_FREQBASE = 4194304;

    static class Channel extends SharedChannel {
        int pan = 255, rearPan;
        boolean noise;
        int wave = -1;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private final WriteQueue writes = new WriteQueue(256);
    private final DivPitchTable pitchTable = new DivPitchTable();
    private NamcoWsg namco;
    private final int devType;
    private int chans;
    private boolean newNoise, romMode;

    public PlatformNamcoWSG(int devType) {
        this.devType = devType;
        chans = switch (devType) {
            case 1 -> 3;
            default -> 8;
        };
    }

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        qWrite(writes, a, v & 0xff);
    }

    @Override
    public void acquire(short[][] buf, int len) {
        while (!writes.isEmpty()) {
            namco.write(writes.addr(), writes.val());
            writes.pop();
        }
        short[][] one = new short[buf.length][1];
        for (int h = 0; h < len; h++) {
            namco.update(one, 0);
            for (int k = 0; k < buf.length; k++) buf[k][h] = one[k][0];
        }
    }

    private void updateWave(int ch) {
        if (romMode) return;
        for (int i = 0; i < 32; i++) {
            if (devType == 30) {
                namco.cus30Write(i + ch * 32, chan[ch].ws.output[i]);
            } else {
                namco.updateWaveform(i + ch * 32, chan[ch].ws.output[i]);
            }
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < chans; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol, c.std.vol.val, 15);
            }
            if (c.std.duty.had) {
                c.noise = c.std.duty.val != 0;
                c.freqChanged = true;
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.std.wave.had) {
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
            if (devType == 2) {
                if (c.std.ex1.had) {
                    c.rearPan &= 0x0f;
                    c.rearPan |= (c.std.ex1.val & 15) << 4;
                }
                if (c.std.ex2.had) {
                    c.rearPan &= 0xf0;
                    c.rearPan |= c.std.ex2.val & 15;
                }
            }
            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = devType == 2 ? Math.clamp(c.pitch2, -65535, 65535) : Math.clamp(c.pitch2, -1048575, 1048575);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.active) {
                if (c.ws.tick() || (c.std.phaseReset.had && c.std.phaseReset.val == 1)) {
                    updateWave(i);
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq = Math.clamp(c.freq, 0, devType == 2 ? 65535 : 1048575);
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }

        switch (devType) {
            case 1 -> {
                int[] volReg = {0x15, 0x1a, 0x1f};
                for (int i = 0; i < 3; i++) {
                    w(volReg[i], chan[i].active && !isMuted[i] ? chan[i].outVol : 0);
                }
                w(0x10, chan[0].freq & 15);
                w(0x11, (chan[0].freq >> 4) & 15);
                w(0x12, (chan[0].freq >> 8) & 15);
                w(0x13, (chan[0].freq >> 12) & 15);
                w(0x14, (chan[0].freq >> 16) & 15);

                w(0x16, (chan[1].freq >> 4) & 15);
                w(0x17, (chan[1].freq >> 8) & 15);
                w(0x18, (chan[1].freq >> 12) & 15);
                w(0x19, (chan[1].freq >> 16) & 15);

                w(0x1b, (chan[2].freq >> 4) & 15);
                w(0x1c, (chan[2].freq >> 8) & 15);
                w(0x1d, (chan[2].freq >> 12) & 15);
                w(0x1e, (chan[2].freq >> 16) & 15);

                w(0x05, romMode ? (chan[0].wave & 7) : 0);
                w(0x0a, romMode ? (chan[1].wave & 7) : 1);
                w(0x0f, romMode ? (chan[2].wave & 7) : 2);
            }
            case 2 -> {
                for (int i = 0; i < 8; i++) {
                    Channel c = chan[i];
                    if (c.active && !isMuted[i]) {
                        w((i << 2) + 0x03, (((c.outVol * ((c.pan >> 4) & 15)) / 15) << 4) | ((c.outVol * (c.pan & 15)) / 15));
                        w((i << 2) + 0x23, (((c.outVol * ((c.rearPan >> 4) & 15)) / 15) << 4) | (romMode ? (c.wave & 7) : i));
                        w((i << 2) + 0x02, ((c.outVol * (c.rearPan & 15)) / 15) << 4);
                    } else {
                        w((i << 2) + 0x02, 0);
                        w((i << 2) + 0x03, 0);
                        w((i << 2) + 0x23, romMode ? (c.wave & 7) : i);
                    }
                    w((i << 2), c.freq & 0xff);
                    w((i << 2) + 0x01, (c.freq >> 8) & 0xff);
                }
            }
            case 15 -> {
                for (int i = 0; i < 8; i++) {
                    Channel c = chan[i];
                    w((i << 3) + 0x03, c.active && !isMuted[i] ? c.outVol : 0);
                    w((i << 3) + 0x04, c.freq & 0xff);
                    w((i << 3) + 0x05, (c.freq >> 8) & 0xff);
                    w((i << 3) + 0x06, ((c.freq >> 16) & 15) | ((romMode ? (c.wave & 7) : i) << 4));
                }
            }
            case 30 -> {
                for (int i = 0; i < 8; i++) {
                    Channel c = chan[i];
                    int noiseNext = chan[(i + 1) & 7].noise ? 0x80 : 0;
                    if (c.active && !isMuted[i]) {
                        w((i << 3) + 0x100, (c.outVol * ((c.pan >> 4) & 15)) / 15);
                        w((i << 3) + 0x104, ((c.outVol * (c.pan & 15)) / 15) | noiseNext);
                    } else {
                        w((i << 3) + 0x100, 0);
                        w((i << 3) + 0x104, noiseNext);
                    }
                    if (c.noise && newNoise) {
                        w((i << 3) + 0x103, Math.clamp(c.freq >> 9, 0, 255));
                    } else {
                        w((i << 3) + 0x103, c.freq & 0xff);
                        w((i << 3) + 0x102, (c.freq >> 8) & 0xff);
                        w((i << 3) + 0x101, ((c.freq >> 16) & 15) | (i << 4));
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
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (ch.wave < 0) {
                    ch.wave = 0;
                    ch.ws.changeWave1(ch.wave);
                }
                ch.ws.init(ins, 32, 15, ch.insChanged);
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
            case WAVE:
                ch.wave = c.value;
                ch.ws.changeWave1(ch.wave);
                ch.keyOn = true;
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2);
                int step = c.value * (parent.song.compatFlags.linearPitch != 0 ? 1 : 8);
                boolean return2 = false;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += step;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= step;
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
            case PANNING:
                ch.pan = (c.value & 0xf0) | (c.value2 >> 4);
                break;
            case SURROUND_PANNING:
                if (devType != 2) break;
                if (c.value == 2) {
                    ch.rearPan = (ch.rearPan & 15) | ((c.value2 & 15) << 4);
                } else if (c.value == 3) {
                    ch.rearPan = (ch.rearPan & 0xf0) | (c.value2 & 15);
                }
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
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < chans; i++) {
            chan[i].insChanged = true;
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
    public void reset() {
        writes.clear();
        for (int i = 0; i < chans; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent);
            chan[i].ws.init(null, 32, 15, false);
        }
        namco.setVoices(chans);
        namco.setStereo(devType == 30);
        namco.setQuadraphonic(devType == 2);
        namco.deviceStart();
        updateROMWaves();
    }

    @Override
    public int getOutputCount() {
        return devType == 2 ? 4 : devType == 30 ? 2 : 1;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    private void updateROMWaves() {
        if (!romMode) return;
        for (int i = 0; i < 8; i++) {
            DivWavetable wt = parent.getWave(i);
            for (int j = 0; j < 32; j++) {
                int data;
                if (wt.max < 1 || wt.len < 1) {
                    data = 0;
                } else {
                    data = Math.clamp(wt.data[j * wt.len / 32] * 15 / wt.max, 0, 15);
                }
                namco.updateWaveform(i * 32 + j, data);
            }
        }
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < chans; i++) {
            if (chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
        updateROMWaves();
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < chans; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, devType == 2 ? 0xffff : 0xfffff, false,
                parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return devType == 2 ? 0xffff : 0xfffff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 3072000;
        checkCustomClock(flags);
        rate = chipClock / 32;
        namco.clockChanged(96000);
        newNoise = flags.getBool("newNoise", true);
        romMode = flags.getBool("romMode", false);
        if (devType == 30) romMode = false;
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        w(addr, val);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < chans; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        namco = new NamcoWsg(devType);
        setFlags(flags);
        reset();
        return 6;
    }
}
