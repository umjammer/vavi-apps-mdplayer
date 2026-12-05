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

import mdplayer.lib.dave.Dave;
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

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Enterprise DAVE (port of platform/dave.cpp). It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformDave extends DivDispatch {

    private static final int CHIP_DIVIDER = 8;
    private static final int[] SNAP_PERIOD_LONG = {0, 1, 3, 3, 3, 6, 6, 7, 7, 10, 10, 12, 12, 13, 13};
    private static final int[] SNAP_PERIOD_SHORT = {2, 2, 2, 2, 5, 5, 5, 8, 8, 8, 11, 11, 11, 11, 11};
    private static final int[] WAVE_MAP = {0, 1, 1, 2, 3, 0, 0, 0};

    static class Channel extends SharedChannel {
        int dacPeriod, dacRate, dacOut, dacPos, dacSample = -1;
        int noiseFreq, panL = 63, panR = 63, wave;
        boolean writeVol, highPass, ringMod, swapCounters, lowPass, resetPhase, setPos;

        Channel(boolean linear) {
            super(63, linear);
        }
    }

    private final Channel[] chan = new Channel[6];
    private final boolean[] isMuted = new boolean[6];
    private final WriteQueue writes = new WriteQueue(512);
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final Dave dave = new Dave();
    private boolean writeControl, clockDiv;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        qWrite(writes, a, v & 0xff);
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            for (int i = 4; i < 6; i++) {
                Channel c = chan[i];
                if (c.dacSample != -1) {
                    c.dacPeriod += c.dacRate;
                    while (c.dacPeriod > rate) {
                        DivSample s = parent.getSample(c.dacSample);
                        byte[] d8 = s.data8();
                        if (s.samples <= 0 || c.dacPos >= s.samples || d8 == null) {
                            c.dacSample = -1;
                            writeControl = true;
                            chan[0].writeVol = true;
                            c.dacPeriod -= rate;
                            continue;
                        }
                        int dacData = (byte) ((d8[Math.min(c.dacPos, d8.length - 1)] * c.outVol) >> 8);
                        c.dacOut = dacData + 32;
                        c.dacPos++;
                        if (!isMuted[i]) w(8 + ((i - 4) << 2), c.dacOut & 0x3f);
                        if (s.isLoopable() && c.dacPos >= s.loopEnd) {
                            c.dacPos = s.loopStart;
                        } else if (c.dacPos >= s.samples) {
                            c.dacSample = -1;
                            writeControl = true;
                            chan[0].writeVol = true;
                        }
                        c.dacPeriod -= rate;
                    }
                }
            }
            if (!writes.isEmpty()) {
                dave.writePort(writes.addr(), writes.val());
                writes.pop();
            }
            int next = dave.runOneCycle();
            buf[0][h] = (short) (next & 0xffff);
            buf[1][h] = (short) (next >>> 16);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 6; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol & 63, Math.min(63, c.std.vol.val), 63);
                c.writeVol = true;
            }
            if (c.std.duty.had) {
                c.noiseFreq = c.std.duty.val & 3;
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
                c.wave = c.std.wave.val & 7;
                if (i == 3 && c.wave > 3) c.wave = 3;
                c.freqChanged = true;
            }
            if (c.std.panL.had) c.panL = c.std.panL.val & 63;
            if (c.std.panR.had) c.panR = c.std.panR.val & 63;
            if (c.std.panL.had || c.std.panR.had) c.writeVol = true;
            if (c.std.ex1.had) {
                c.highPass = (c.std.ex1.val & 1) != 0;
                c.ringMod = (c.std.ex1.val & 2) != 0;
                c.swapCounters = (c.std.ex1.val & 4) != 0;
                c.lowPass = (c.std.ex1.val & 8) != 0;
                c.freqChanged = true;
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
            if (c.std.phaseReset.had && c.std.phaseReset.val == 1) {
                if (i >= 4) {
                    if (c.active && c.dacSample >= 0 && c.dacSample < parent.song.sample.size()) {
                        if (c.setPos) c.setPos = false;
                        else c.dacPos = 0;
                        c.dacPeriod = 0;
                        c.keyOn = true;
                    }
                } else {
                    c.resetPhase = true;
                    writeControl = true;
                }
            }
            if (c.writeVol) {
                if (i < 4) {
                    boolean l = i != 0 || chan[4].dacSample < 0 || isMuted[4];
                    boolean r = i != 0 || chan[5].dacSample < 0 || isMuted[5];
                    if (c.active && !isMuted[i]) {
                        if (l) w(8 + i, (63 + c.outVol * c.panL) >> 6);
                        if (r) w(12 + i, (63 + c.outVol * c.panR) >> 6);
                    } else {
                        if (l) w(8 + i, 0);
                        if (r) w(12 + i, 0);
                    }
                }
                c.writeVol = false;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (i >= 4) c.dacRate = c.freq;
                if (i < 3 && !c.rawFreq) {
                    switch (c.wave) {
                        case 0 -> c.freq >>= 2;
                        case 1 -> {
                            c.freq /= 5;
                            c.freq >>= 1;
                        }
                        case 2 -> {
                            c.freq /= 15;
                            c.freq >>= 1;
                        }
                        case 3 -> c.freq /= 63;
                        case 4 -> c.freq >>= 5;
                    }
                }
                if (i < 4 && !c.rawFreq) c.freq = Math.clamp(c.freq, 1, 4095);
                if (i < 3) {
                    if (!c.rawFreq) {
                        if (c.wave == 1) {
                            c.freq = 15 * (c.freq / 15) + SNAP_PERIOD_SHORT[c.freq % 15];
                        } else if (c.wave == 2) {
                            c.freq = 15 * (c.freq / 15) + SNAP_PERIOD_LONG[c.freq % 15];
                        } else if (c.wave == 3) {
                            if ((c.freq % 30) == (c.freq / 30) - 1) c.freq++;
                        }
                    }
                    w(i << 1, c.freq & 0xff);
                    w(1 + (i << 1), (c.freq >> 8) | (WAVE_MAP[c.wave & 7] << 4) | (c.highPass ? 0x40 : 0) | (c.ringMod ? 0x80 : 0));
                } else if (i == 3) {
                    w(6, (c.noiseFreq & 3) | ((c.wave & 3) << 2) | (c.swapCounters ? 0x10 : 0) | (c.lowPass ? 0x20 : 0)
                            | (c.highPass ? 0x40 : 0) | (c.ringMod ? 0x80 : 0));
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
        if (writeControl) {
            int dac = (chan[4].dacSample >= 0 && !isMuted[4] ? 8 : 0) | (chan[5].dacSample >= 0 && !isMuted[5] ? 16 : 0);
            w(7, (chan[0].resetPhase ? 1 : 0) | (chan[1].resetPhase ? 2 : 0) | (chan[2].resetPhase ? 4 : 0) | dac);
            w(7, dac);
            for (int i = 0; i < 4; i++) chan[i].resetPhase = false;
            writeControl = false;
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins;
                int value = c.value;
                if (c.chan >= 4) {
                    ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                    if (value != NOTE_NULL) {
                        ch.dacSample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.dacSample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    } else if (ch.sampleNote != NOTE_NULL) {
                        ch.dacSample = ins.amiga.getSample(ch.sampleNote);
                        ch.pitchTable = samplePitchTable.get(ch.dacSample);
                        value = ins.amiga.getFreq(ch.sampleNote);
                    }
                    if (ch.dacSample < 0 || ch.dacSample >= parent.song.sample.size()) {
                        ch.dacSample = -1;
                        chan[0].writeVol = true;
                    }
                    if (value != NOTE_NULL) {
                        ch.baseFreq = ch.calcBaseFreq(value);
                        ch.freqChanged = true;
                        ch.note = value;
                    }
                    if (ch.setPos) ch.setPos = false;
                    else ch.dacPos = 0;
                    ch.dacPeriod = 0;
                    writeControl = true;
                } else {
                    ins = parent.getIns(ch.ins, DivInstrument.INS_DAVE);
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                    if (value != NOTE_NULL) {
                        ch.baseFreq = ch.calcBaseFreq(value);
                        ch.freqChanged = true;
                        ch.note = value;
                    }
                }
                ch.active = true;
                ch.keyOn = true;
                ch.writeVol = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) ch.outVol = ch.vol;
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.writeVol = true;
                if (c.chan >= 4) {
                    ch.dacSample = -1;
                    chan[0].writeVol = true;
                    writeControl = true;
                }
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
                        if (ch.active) ch.writeVol = true;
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
                ch.wave = Math.min(c.value, 4);
                if (c.chan == 3 && ch.wave > 3) ch.wave = 3;
                ch.freqChanged = true;
                break;
            case STD_NOISE_MODE:
                ch.noiseFreq = c.value & 3;
                ch.freqChanged = true;
                break;
            case DAVE_HIGH_PASS:
                ch.highPass = c.value != 0;
                ch.freqChanged = true;
                break;
            case DAVE_RING_MOD:
                ch.ringMod = c.value != 0;
                ch.freqChanged = true;
                break;
            case DAVE_SWAP_COUNTERS:
                ch.swapCounters = c.value != 0;
                ch.freqChanged = true;
                break;
            case DAVE_LOW_PASS:
                ch.lowPass = c.value != 0;
                ch.freqChanged = true;
                break;
            case DAVE_CLOCK_DIV:
                clockDiv = c.value != 0;
                w(31, clockDiv ? 2 : 0);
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
            case PANNING:
                ch.panL = (c.value >> 2) & 0xff;
                ch.panR = (c.value2 >> 2) & 0xff;
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta);
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_DAVE));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                if (c.chan < 4) break;
                ch.dacPos = c.value;
                ch.setPos = true;
                break;
            case GET_VOLMAX:
                return 63;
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
        chan[ch].writeVol = true;
        if (ch >= 4) {
            chan[0].writeVol = true;
            writeControl = true;
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 6; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].writeVol = true;
        }
        writeControl = true;
        w(31, clockDiv ? 2 : 0);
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
        for (int i = 0; i < 6; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = i > 3 ? samplePitchTable.get(-1) : pitchTable;
            chan[i].std.setEngine(parent);
        }
        writeControl = false;
        clockDiv = false;
        dave.reset();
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
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 6; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        samplePitchTable.update(chan, parent.song.tuning, 1, 1, 0xffffff, false, linear, sample);
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x3ffff, true, linear);
    }

    @Override
    public int getMaxFreq(int ch) {
        return ch >= 4 ? 0xffffff : 0xfff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 8000000;
        checkCustomClock(flags);
        rate = chipClock / 16;
        notifyPitchTable(-1);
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
        for (int i = 0; i < 6; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 6;
    }
}
