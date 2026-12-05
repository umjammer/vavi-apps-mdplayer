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
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * ZX Spectrum beeper, the QuadTone engine (port of platform/zxbeeperquadtone.cpp). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformZXBeeperQuadTone extends DivDispatch {

    private static final int CHIP_FREQBASE = 2048 * 320;
    private static final int CHIP_DIVIDER = 16 * 13;

    static class Channel extends SharedChannel {
        int sPosition; // unsigned short
        int duty = 128; // unsigned char
        int out; // unsigned char

        Channel(boolean linear) {
            super(2, linear);
        }
    }

    private final Channel[] chan = new Channel[5];
    private final boolean[] isMuted = new boolean[5];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private boolean noHiss;
    private final boolean[] deHisser = new boolean[8];
    private int curSample = -1, curSamplePeriod, curSamplePos, outputClock;
    private final int[] regPool = new int[17];

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        regPool[a] = v & 0xff;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            boolean sampleActive = false;
            if (curSample >= 0 && curSample < parent.song.sample.size()) {
                sampleActive = !isMuted[4];
                while (curSamplePeriod >= chan[4].freq) {
                    DivSample s = parent.getSample(curSample);
                    byte[] d8 = s.data8();
                    if (s.samples > 0 && d8 != null) {
                        chan[4].out = curSamplePos < d8.length && d8[curSamplePos] > 0 ? 1 : 0;
                        curSamplePos++;
                        if (curSamplePos >= s.samples) curSample = -1;
                        if (curSamplePos >= 32768 * 8) curSample = -1;
                    } else {
                        curSample = -1;
                    }
                    curSamplePeriod -= chan[4].freq;
                    if (chan[4].freq <= 0) break;
                }
                curSamplePeriod += 40;
            }
            if (sampleActive) {
                buf[0][h] = (short) (chan[4].out != 0 ? 32767 : 0);
            } else {
                int ch = outputClock / 2;
                int b = ch * 4;
                boolean o = false;
                Channel c = chan[ch];
                if ((outputClock & 1) == 0) {
                    c.sPosition = (c.sPosition + ((regPool[1 + b] << 8) | regPool[b])) & 0xffff;
                    c.out = (regPool[3 + b] + (((c.sPosition >> 8) & 0xff) < regPool[2 + b] ? 1 : 0)) & 0xff;
                }
                if (!isMuted[ch]) o = (c.out & 0x10) != 0;
                if (noHiss) {
                    deHisser[outputClock] = o;
                    int v = -1;
                    for (int i = 0; i < 8; i++) v += deHisser[i] ? 4096 : 0;
                    buf[0][h] = (short) v;
                } else {
                    buf[0][h] = (short) (o ? 32767 : 0);
                }
                c.out = (c.out << 1) & 0xff;
            }
            outputClock = (outputClock + 1) & 7;
        }
    }

    private void writeOutVol(int ch) {
        if (ch >= 4) return;
        int val = chan[ch].outVol >= 1 ? (chan[ch].outVol >= 2 ? 31 : 7) : 0;
        w(3 + ch * 4, chan[ch].active ? val : 0);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = Math.min(c.vol, 2) * Math.min(c.std.vol.val, 2) / 2;
                writeOutVol(i);
            }
            if (c.std.duty.had) {
                c.duty = c.std.duty.val & 0xff;
                w(2 + i * 4, c.duty ^ 0xff);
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
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -65535, 65535);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                if (c.active) {
                    c.freq = c.calcFreq();
                    if (!c.rawFreq) c.freq = Math.clamp(c.freq, 0, 32768);
                    w(i * 4, c.freq & 0xff);
                    w(1 + i * 4, c.freq >> 8);
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
        Channel c = chan[4];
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
                c.pitch2 += c.std.pitch.val;
                c.pitch2 = Math.clamp(c.pitch2, -65535, 65535);
            } else {
                c.pitch2 = c.std.pitch.val;
            }
            c.freqChanged = true;
        }
        if (c.freqChanged || c.keyOn || c.keyOff) {
            if (c.active) {
                c.freq = Math.clamp(c.calcFreq(), 3, 258);
                w(16, (c.freq - 2) & 255);
                c.freq *= 13;
            }
            c.keyOn = false;
            c.keyOff = false;
            c.freqChanged = false;
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                if (c.chan < 4) {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_POKEMINI);
                    if (value != NOTE_NULL) {
                        ch.baseFreq = ch.calcBaseFreq(value);
                        ch.freqChanged = true;
                        ch.note = value;
                    }
                    ch.active = true;
                    ch.keyOn = true;
                    ch.macroInit(ins);
                    ch.insChanged = false;
                    if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                        ch.outVol = ch.vol;
                        writeOutVol(c.chan);
                    }
                } else {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                    if (value != NOTE_NULL) {
                        curSample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(curSample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                        ch.baseFreq = ch.calcBaseFreq(value);
                        ch.freqChanged = true;
                        ch.note = value;
                        curSamplePos = 0;
                        curSamplePeriod = 0;
                    } else if (ch.sampleNote != NOTE_NULL) {
                        curSample = ins.amiga.getSample(ch.sampleNote);
                        ch.pitchTable = samplePitchTable.get(curSample);
                        curSamplePos = 0;
                        curSamplePeriod = 0;
                    }
                    ch.active = true;
                    ch.keyOn = true;
                    ch.macroInit(ins);
                    ch.insChanged = false;
                }
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.macroInit(null);
                writeOutVol(c.chan);
                if (c.chan >= 4) curSample = -1;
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
                        writeOutVol(c.chan);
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
                ch.duty = c.value & 0xff;
                if (c.chan < 4) w(2 + c.chan * 4, ch.duty ^ 0xff);
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_POKEMINI));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 2;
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
        for (int i = 0; i < 5; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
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
        java.util.Arrays.fill(regPool, 0);
        java.util.Arrays.fill(deHisser, false);
        for (int i = 0; i < 5; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = i < 4 ? pitchTable : samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            if (i < 4) w(2 + i * 4, 128);
        }
        curSample = -1;
        curSamplePos = 0;
        curSamplePeriod = 0;
        outputClock = 0;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 5; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0x8000, false, linear);
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_DIVIDER, 258, true, linear, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return ch >= 4 ? 0xff : 0x7fff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = (int) (COLOR_PAL * 4.0 / 5.0);
        } else {
            chipClock = (int) COLOR_NTSC;
        }
        checkCustomClock(flags);
        rate = chipClock / 40;
        noHiss = flags.getBool("noHiss", false);
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        if (addr >= 0 && addr < regPool.length) w(addr, val);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 5; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 5;
    }
}
