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

import java.util.ArrayList;
import java.util.List;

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
 * Bandai WonderSwan (port of platform/swan.cpp, register dump only).
 */
public class PlatformSwan extends DivDispatch {

    private static final int CHIP_DIVIDER = 32;

    static class Channel extends SharedChannel {
        int pan = 255;
        int wave = -1;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    /** written after the tick's writes; furnace pops the front but writes the back each time */
    private final List<RegWrite> postDACWrites = new ArrayList<>();
    private boolean pcm, sweep, setPos, stereo;
    private int noise, dacSample = -1, dacRate;

    private void postWrite(int a, int v) {
        postDACWrites.add(new RegWrite(a, v));
    }

    private void updateWave(int ch) {
        int addr = 0x40 + ch * 16;
        for (int i = 0; i < 16; i++) {
            int nibble1 = chan[ch].ws.output[i << 1];
            int nibble2 = chan[ch].ws.output[1 + (i << 1)];
            rWrite(addr + i, nibble1 | (nibble2 << 4));
        }
    }

    private void calcAndWriteOutVol(int ch, int env) {
        Channel c = chan[ch];
        int vl = c.vol * ((c.pan >> 4) & 0x0f) * env / 225;
        int vr = c.vol * (c.pan & 0x0f) * env / 225;
        if (ch == 1 && pcm) {
            vl = vl > 0 ? (vl > 7 ? 3 : 2) : 0;
            vr = vr > 0 ? (vr > 7 ? 3 : 2) : 0;
            c.outVol = vr | (vl << 2);
        } else {
            c.outVol = vr | (vl << 4);
        }
        writeOutVol(ch);
    }

    private void writeOutVol(int ch) {
        int val = isMuted[ch] ? 0 : chan[ch].outVol;
        if (ch == 1 && pcm) {
            rWrite(0x14, val);
        } else {
            rWrite(0x08 + ch, val);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        int sndCtrl = (pcm ? 0x20 : 0) | (sweep ? 0x40 : 0) | (noise > 0 ? 0x80 : 0);
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                int env = c.std.vol.val;
                if (parent.getIns(c.ins, DivInstrument.INS_SWAN).type == DivInstrument.INS_AMIGA) {
                    env = Math.min(env / 4, 15);
                }
                calcAndWriteOutVol(i, env);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.std.wave.had && !(i == 1 && pcm)) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    c.ws.changeWave1(c.wave);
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
                calcAndWriteOutVol(i, c.std.vol.will ? c.std.vol.val : 15);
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
                sndCtrl |= 1 << i;
                if (c.ws.tick()) {
                    updateWave(i);
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (i == 1 && pcm) {
                    double off = 1.0;
                    if (dacSample >= 0 && dacSample < parent.song.sample.size()) {
                        DivSample s = parent.getSample(dacSample);
                        off = s.centerRate < 1 ? 1.0 : parent.getCenterRate() / s.centerRate;
                    }
                    dacRate = (int) ((chipClock / 2.0) / Math.max(1, off * c.freq));
                    if (dumpWrites) postWrite(0xffff0001, dacRate);
                }
                if (c.rawFreq) {
                    rWrite(i * 2, c.freq & 0xff);
                    rWrite(i * 2 + 1, (c.freq >> 8) & 7);
                } else {
                    if (c.freq > 2048) c.freq = 2048;
                    if (c.freq < 1) c.freq = 1;
                    int rVal = 2048 - c.freq;
                    rWrite(i * 2, rVal & 0xff);
                    rWrite(i * 2 + 1, rVal >> 8);
                }
                if (c.keyOn) {
                    if (!c.std.vol.will) {
                        calcAndWriteOutVol(i, 15);
                    }
                    c.keyOn = false;
                }
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
        Channel c3 = chan[3];
        if (c3.std.duty.had) {
            if (noise != c3.std.duty.val) {
                noise = c3.std.duty.val;
                if (noise > 0) {
                    rWrite(0x0e, ((noise - 1) & 0x07) | 0x18);
                    sndCtrl |= 0x80;
                } else {
                    sndCtrl &= ~0x80;
                }
            }
        }
        if (c3.std.phaseReset.had) {
            if (noise > 0) {
                rWrite(0x0e, ((noise - 1) & 0x07) | 0x18);
                sndCtrl |= 0x80;
            } else {
                sndCtrl &= ~0x80;
            }
        }
        int origSndCtrl = sndCtrl;
        boolean phaseResetHappens = false;
        for (int i = 0; i < 4; i++) {
            if (chan[i].std.phaseReset.had) {
                phaseResetHappens = true;
                sndCtrl &= ~(1 << i);
            }
        }
        if (phaseResetHappens) {
            rWrite(0x10, sndCtrl);
            sndCtrl = origSndCtrl;
        }
        rWrite(0x10, sndCtrl);

        if (!postDACWrites.isEmpty()) {
            RegWrite w = postDACWrites.getLast();
            for (int i = 0; i < postDACWrites.size(); i++) {
                if (dumpWrites) addWrite(w.addr(), w.val());
            }
            postDACWrites.clear();
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SWAN);
                int value = c.value;
                if (c.chan == 1) {
                    if (ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample) {
                        pcm = true;
                    } else {
                        pcm = false;
                        ch.sampleNote = NOTE_NULL;
                        ch.sampleNoteDelta = 0;
                    }
                    if (pcm) {
                        if (skipRegisterWrites) break;
                        setPos = false;
                        if (value != NOTE_NULL) {
                            dacSample = ins.amiga.getSample(value);
                            ch.sampleNote = value;
                            value = ins.amiga.getFreq(value);
                            ch.sampleNoteDelta = value - ch.sampleNote;
                        } else if (ch.sampleNote != NOTE_NULL) {
                            dacSample = ins.amiga.getSample(ch.sampleNote);
                            value = ins.amiga.getFreq(ch.sampleNote);
                        }
                        if (dacSample < 0 || dacSample >= parent.song.sample.size()) {
                            dacSample = -1;
                            if (dumpWrites) postWrite(0xffff0002, 0);
                            break;
                        } else if (dumpWrites) {
                            postWrite(0xffff0000, dacSample);
                        }
                        if (value != NOTE_NULL) {
                            ch.baseFreq = ch.calcBaseFreq(value);
                            ch.freqChanged = true;
                            ch.note = value;
                        }
                        ch.active = true;
                        ch.keyOn = true;
                        ch.macroInit(ins);
                        break;
                    }
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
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
                if (c.chan == 1 && pcm) {
                    dacSample = -1;
                    if (dumpWrites) postWrite(0xffff0002, 0);
                    pcm = false;
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                }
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
                        calcAndWriteOutVol(c.chan, 15);
                    }
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                ch.wave = c.value;
                ch.ws.changeWave1(ch.wave);
                ch.keyOn = true;
                break;
            case WS_SWEEP_TIME:
                if (c.chan == 2) {
                    if (c.value == 0) {
                        sweep = false;
                    } else {
                        sweep = true;
                        rWrite(0x0d, (c.value - 1) & 0xff);
                    }
                }
                break;
            case WS_SWEEP_AMOUNT:
                if (c.chan == 2) {
                    rWrite(0x0c, c.value & 0xff);
                }
                break;
            case WS_GLOBAL_SPEAKER_VOLUME:
                if (c.value <= 1) {
                    rWrite(0x11, 0x09 | (3 << 1));
                } else if (c.value <= 3) {
                    rWrite(0x11, 0x09 | (2 << 1));
                } else if (c.value <= 7) {
                    rWrite(0x11, 0x09 | (1 << 1));
                } else {
                    rWrite(0x11, 0x09);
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
            case STD_NOISE_MODE:
                if (c.chan == 3) {
                    noise = c.value & 0xff;
                    if (noise > 0) rWrite(0x0e, ((noise - 1) & 0x07) | 0x18);
                }
                break;
            case SAMPLE_MODE:
                if (c.chan == 1) {
                    pcm = c.value != 0;
                    if (!pcm) {
                        ch.sampleNote = NOTE_NULL;
                        ch.sampleNoteDelta = 0;
                    }
                }
                break;
            case SAMPLE_POS:
                setPos = true;
                break;
            case PANNING:
                ch.pan = (c.value & 0xf0) | ((c.value2 & 0xff) >> 4);
                calcAndWriteOutVol(c.chan, ch.std.vol.will ? ch.std.vol.val : 15);
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SWAN));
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
        writeOutVol(ch);
    }

    @Override
    public void forceIns() {
        noise = 0;
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            updateWave(i);
            writeOutVol(i);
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
        postDACWrites.clear();
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].vol = 15;
            chan[i].pan = 0xff;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent, 0);
            chan[i].ws.init(null, 32, 15, false);
            rWrite(0x08 + i, 0xff);
        }
        pcm = false;
        sweep = false;
        setPos = false;
        noise = 0;
        dacRate = 0;
        dacSample = -1;
        rWrite(0x0f, 0x00); // wave table at 0x0000
        rWrite(0x11, 0x0f); // enable speakers, minimum headphone volume
    }

    @Override
    public int getOutputCount() {
        return stereo ? 2 : 1;
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 4; i++) {
            if (chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x800, true, linear);
        samplePitchTable.update(chan, parent.song.tuning, 1, 1, 0xffff, false, linear, sample);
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
        chipClock = 3072000;
        checkCustomClock(flags);
        rate = chipClock / 128;
        stereo = flags.getBool("stereo", true);
        notifyPitchTable(-1);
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
