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
 * Konami K053260 (port of platform/k053260.cpp, register dump only).
 */
public class PlatformK053260 extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;
    private static final int TICK_DIVIDER = 64;
    private static final int MEM_CAPACITY = 2097152;
    private static final int MEM_OFFSET = 1;

    static class Channel extends SharedChannel {
        int audPos;
        int sample = -1;
        int panning = 4;
        boolean setPos, reverse;
        int macroVolMul = 64;

        Channel(boolean linear) {
            super(127, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final int[] regPool = new int[64];
    private byte[] sampleMem = new byte[MEM_CAPACITY];
    private int sampleMemLen;
    private final int[] sampleOff = new int[32768];

    private void rw(int a, int v) {
        if (!skipRegisterWrites) {
            regPool[a] = v & 0xff;
            rWrite(a, v & 0xff);
        }
    }

    private void chWrite(int ch, int addr, int val) {
        if (!skipRegisterWrites) {
            rw(8 + ((ch << 3) | (addr & 7)), val);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        int panMask = 0;
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = ((c.vol & 0x7f) * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul;
                chWrite(i, 7, c.outVol);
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
            if (c.std.panL.had) { // panning
                c.panning = 4 + c.std.panL.val;
                if (!isMuted[i]) {
                    panMask |= 1 << i;
                }
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.audPos = 0;
                    c.setPos = true;
                }
            }
            if (c.setPos) {
                // force keyon
                c.keyOn = true;
                c.setPos = false;
            } else {
                c.audPos = 0;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                int sample = c.sample;
                DivSample s = parent.getSample(sample);
                boolean adpcm = s.depth == DivSample.DEPTH_ADPCM_K;
                int keyon = (regPool[0x28] | (1 << i)) & 0xff;
                int keyoff = keyon & ~(0x11 << i) & 0xff;
                int loopoff = regPool[0x2a] & ~(0x11 << i) & 0xff;
                int loopon = loopoff | (s.isLoopable() ? (1 << i) : 0) | (adpcm ? (0x10 << i) : 0);
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq = Math.clamp(0x1000 - c.freq, 0, 4095);
                }
                if (c.keyOn) {
                    // unsigned int in furnace
                    long start = 0;
                    long length = 0;
                    int lenK = s.length[DivSample.DEPTH_ADPCM_K];
                    int len8 = s.length[DivSample.DEPTH_8BIT];
                    if (sample >= 0 && sample < parent.song.sample.size()) {
                        start = sampleOff[sample];
                        length = adpcm ? lenK : len8;
                        if (c.reverse) {
                            start += length;
                            keyon |= 16 << i;
                        }
                    }
                    if (c.audPos > 0) {
                        if (adpcm) {
                            c.audPos >>= 1;
                            if (c.reverse) {
                                start = start - Math.min(c.audPos, lenK);
                            } else {
                                start = start + Math.min(c.audPos, lenK);
                            }
                        } else {
                            if (c.reverse) {
                                start = start - Math.min(c.audPos, len8);
                            } else {
                                start = start + Math.min(c.audPos, len8);
                            }
                        }
                        length = Math.max(1, (length - c.audPos) & 0xffffffffL);
                    }
                    start = Math.min(start & 0xffffffffL, MEM_CAPACITY);
                    length = Math.min(65535, Math.min(length, MEM_CAPACITY));
                    rw(0x28, keyoff); // force keyoff first
                    rw(0x2a, loopoff);
                    chWrite(i, 2, (int) (length & 0xff));
                    chWrite(i, 3, (int) (length >> 8));
                    chWrite(i, 4, (int) (start & 0xff));
                    chWrite(i, 5, (int) (start >> 8));
                    chWrite(i, 6, (int) (start >> 16));
                    if (!c.std.vol.had) {
                        c.outVol = c.vol;
                        chWrite(i, 7, c.outVol);
                    }
                    rw(0x2a, loopon);
                    rw(0x28, keyon);
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    rw(0x28, keyoff);
                    rw(0x2a, loopoff);
                    c.keyOff = false;
                }
                if (c.freqChanged) {
                    chWrite(i, 0, c.freq & 0xff);
                    chWrite(i, 1, c.freq >> 8);
                    c.freqChanged = false;
                }
            }
        }
        if (panMask != 0) {
            updatePanning(panMask);
        }
    }

    private void updatePanning(int mask) {
        if ((mask & 3) != 0) {
            rw(0x2c, (isMuted[0] ? 0 : chan[0].panning) | (isMuted[1] ? 0 : chan[1].panning << 3));
        }
        if ((mask & 0xc) != 0) {
            rw(0x2d, (isMuted[2] ? 0 : chan[2].panning) | (isMuted[3] ? 0 : chan[3].panning << 3));
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 127;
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
                        chWrite(c.chan, 7, ch.outVol);
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) {
                    return ch.vol;
                }
                return ch.outVol;
            case PANNING:
                ch.panning = Math.min(DivEngine.convertPanSplitToLinearLR(c.value, c.value2, 7) + 1, 7);
                if (!isMuted[c.chan]) {
                    updatePanning(1 << c.chan);
                }
                break;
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
                // furnace leaves the -12 out here
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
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
            case SAMPLE_DIR:
                ch.reverse = (c.value & 1) != 0;
                break;
            case GET_VOLMAX:
                return 127;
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
        updatePanning(1 << ch);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].sample = -1;
            chWrite(i, 1, isMuted[i] ? 0 : chan[i].panning);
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
    public void reset() {
        Arrays.fill(regPool, 0);
        rw(0x28, 0); // keyoff all channels
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
        }
        updatePanning(0xf);
        rw(0x2f, 2); // sound enable
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_DIVIDER, 0x1000, true, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfff;
    }

    @Override
    public void poke(int addr, int val) {
        rw(addr & 0x3f, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = flags.getInt("clockSel", 0) == 1 ? 4000000 : (int) COLOR_NTSC;
        checkCustomClock(flags);
        rate = chipClock / TICK_DIVIDER;
        notifyPitchTable(-1);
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
    public int getSampleMemOffset(int index) {
        return index == 0 ? MEM_OFFSET : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        sampleMem = new byte[MEM_CAPACITY];
        Arrays.fill(sampleOff, 0);
        int memPos = MEM_OFFSET; // for avoid silence
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            int depth = s.depth == DivSample.DEPTH_ADPCM_K ? DivSample.DEPTH_ADPCM_K : DivSample.DEPTH_8BIT;
            int length = Math.min(65535, s.getEndPosition(depth));
            int actualLength = Math.min(MEM_CAPACITY - memPos - MEM_OFFSET, length);
            if (actualLength > 0) {
                sampleOff[i] = memPos - MEM_OFFSET;
                byte[] d = s.data[depth];
                for (int j = 0; j < actualLength; j++) {
                    sampleMem[memPos++] = d != null && j < d.length ? d[j] : 0;
                }
                sampleMem[memPos++] = 0; // Silence for avoid popping noise
            }
            if (actualLength < length) {
                break;
            }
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
