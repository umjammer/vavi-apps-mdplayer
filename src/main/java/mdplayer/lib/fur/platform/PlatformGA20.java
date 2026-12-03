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
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Irem GA20 (port of platform/ga20.cpp, register dump only).
 */
public class PlatformGA20 extends DivDispatch {

    private static final int CHIP_DIVIDER = 64;
    private static final int MEM_CAPACITY = 1048576;

    static class Channel extends SharedChannel {
        int prevFreq = -1;
        int audPos;
        int sample = -1;
        boolean volumeChanged, setPos;
        int resVol = 255;
        int macroVolMul = 64;

        Channel(boolean linear) {
            super(255, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private byte[] sampleMem = new byte[MEM_CAPACITY];
    private int sampleMemLen;
    private final int[] sampleOffGA20 = new int[32768];

    private void chWrite(int ch, int addr, int val) {
        if (!skipRegisterWrites) {
            if (ch < 4 && addr < 8) {
                rWrite((ch << 3) + (addr & 7), val & 0xff);
            }
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                // furnace keeps it in a signed char
                int macroVol = (byte) volScaleLog(c.vol & 0xff, (0xff * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul, 0xff);
                if (macroVol != c.outVol) {
                    c.outVol = macroVol;
                    c.volumeChanged = true;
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
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.audPos = 0;
                    c.setPos = true;
                }
            }
            if (c.volumeChanged) {
                c.resVol = c.outVol & 0xff;
                chWrite(i, 0x5, c.resVol);
                c.volumeChanged = false;
            }
            if (c.setPos) {
                // force keyon
                c.keyOn = true;
                c.setPos = false;
            } else {
                c.audPos = 0;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                DivSample s = parent.getSample(c.sample);
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq = Math.clamp(0x100 - c.freq, 0, 255);
                }
                if (c.keyOn) {
                    int start = 0;
                    int end = 0;
                    int length8 = s.length[DivSample.DEPTH_8BIT];
                    if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                        start = sampleOffGA20[c.sample] & 0xfffff;
                        end = start + length8;
                    }
                    if (c.audPos > 0) {
                        start = start + Math.min(c.audPos, Math.min(MEM_CAPACITY - 1, length8));
                    }
                    start = Math.min(start, MEM_CAPACITY - 1);
                    end = Math.min(end, MEM_CAPACITY - 1);
                    // force keyoff first
                    chWrite(i, 5, 0);
                    chWrite(i, 6, 0);
                    // keyon
                    if (c.prevFreq != c.freq) {
                        chWrite(i, 4, c.freq & 0xff);
                        c.prevFreq = c.freq;
                    }
                    chWrite(i, 0, start >> 4);
                    chWrite(i, 1, start >> 12);
                    chWrite(i, 2, end >> 4);
                    chWrite(i, 3, end >> 12);
                    chWrite(i, 5, c.resVol);
                    chWrite(i, 6, 2);
                    if (!c.std.vol.had) {
                        c.outVol = c.vol;
                        c.volumeChanged = true;
                    }
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    chWrite(i, 5, 0);
                    chWrite(i, 6, 0);
                    c.keyOff = false;
                }
                if (c.freqChanged) {
                    if (c.prevFreq != c.freq) {
                        chWrite(i, 4, c.freq & 0xff);
                        c.prevFreq = c.freq;
                    }
                    c.freqChanged = false;
                }
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 255;
                if (value != NOTE_NULL) {
                    ch.sample = ins.amiga.getSample(value);
                    ch.pitchTable = samplePitchTable.get(ch.sample);
                    ch.sampleNote = value;
                    value = ins.amiga.getFreq(value);
                    ch.sampleNoteDelta = value - ch.sampleNote;
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                }
                if (ch.sample < 0 || ch.sample >= parent.song.sample.size()) {
                    ch.sample = -1;
                }
                if (value != NOTE_NULL) {
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                    ch.volumeChanged = true;
                }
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
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        ch.volumeChanged = true;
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
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val - 12 : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_AMIGA));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat()) {
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                }
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                ch.audPos = c.value;
                ch.setPos = true;
                break;
            case GET_VOLMAX:
                return 255;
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
        chan[ch].volumeChanged = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].volumeChanged = true;
            chan[i].freqChanged = true;
            chan[i].prevFreq = -1;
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
        for (int i = 0; i < 4; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 4; i++) {
            if (chan[i].ins == ins) chan[i].insChanged = true;
        }
    }

    @Override
    public void reset() {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            // keyoff all channels
            chWrite(i, 5, 0);
            chWrite(i, 6, 0);
        }
    }

    @Override
    public int getOutputCount() {
        return 1;
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_DIVIDER, 0x100, true, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = (int) COLOR_NTSC;
        checkCustomClock(flags);
        rate = chipClock / 4;
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr & 0x1f, val);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? sampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? MEM_CAPACITY : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        sampleMem = new byte[MEM_CAPACITY];
        Arrays.fill(sampleOffGA20, 0);
        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOffGA20[i] = 0;
                continue;
            }
            int length = s.getLoopEndPosition(DivSample.DEPTH_8BIT);
            int actualLength = Math.min(MEM_CAPACITY - memPos - 1, length);
            if (actualLength > 0) {
                sampleOffGA20[i] = memPos;
                byte[] d8 = s.data8();
                for (int j = 0; j < actualLength; j++) {
                    // convert to 8 bit unsigned
                    int val = ((d8 != null && j < d8.length ? d8[j] : 0) & 0xff) ^ 0x80;
                    sampleMem[memPos++] = (byte) Math.max(val, 0x01);
                }
                // write end of sample marker
                sampleMem[memPos] = 0;
                memPos += 1;
            }
            if (memPos + Math.max(actualLength, 0) >= MEM_CAPACITY - 1) {
                break;
            }
            // align to 16 byte
            memPos = (memPos + 0xf) & ~0xf;
        }
        sampleMemLen = memPos;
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
        sampleMemLen = 0;
        setFlags(flags);
        reset();
        return 4;
    }
}
