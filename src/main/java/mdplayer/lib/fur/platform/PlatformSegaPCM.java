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
 * Sega PCM (port of platform/segapcm.cpp, register dump only).
 */
public class PlatformSegaPCM extends DivDispatch {

    private static final int CHIP_FREQBASE = 32768;

    static class Channel extends SharedChannel {
        int chVolL = 127, chVolR = 127, chPanL = 127, chPanR = 127;
        int macroVolMul = 64;
        boolean isNewSegaPCM, setPos;
        int pcmSample = -1, pcmPos, pcmFreq;

        Channel(boolean linear) {
            super(127, linear);
        }
    }

    private final Channel[] chan = new Channel[16];
    private final boolean[] isMuted = new boolean[16];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();

    private byte[] sampleMem;
    private int sampleMemLen, sampleMemSize;
    private final int[] sampleOffSegaPCM = new int[32768];
    private final int[] sampleEndSegaPCM = new int[32768];
    private int maxChans, bankShift;
    private boolean oldSlides, isDiscrete;

    private void chWrite(int c, int a, int v) {
        rWrite(((isDiscrete ? 0x40 : 0) | (c << 3)) + a, v);
    }

    private void bankWrite(int c, int v, int b) {
        rWrite(((isDiscrete ? 0x40 : 0) | (c << 3)) + 0x86, v + (b << bankShift));
    }

    private boolean newSegaPCM() {
        return parent.song.compatFlags.newSegaPCM;
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < maxChans; i++) {
            Channel c = chan[i];
            c.std.next();

            if (newSegaPCM()) {
                if (c.std.vol.had) {
                    c.outVol = (c.vol * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul;
                    c.chVolL = (c.outVol * c.chPanL) / 127;
                    c.chVolR = (c.outVol * c.chPanR) / 127;
                    chWrite(i, 2, c.chVolL);
                    chWrite(i, 3, c.chVolR);
                }
            }

            if (newArpStrat()) {
                c.handleArp();
                if (c.std.arp.had && !c.rawFreq) {
                    if (c.freqChanged) c.pcmFreq = -1;
                }
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
                c.pcmFreq = -1;
            }

            if (newSegaPCM() && c.std.panL.had) {
                c.chPanL = c.std.panL.val & 127;
                c.chVolL = (c.outVol * c.chPanL) / 127;
                chWrite(i, 2, c.chVolL);
            }

            if (newSegaPCM() && c.std.panR.had) {
                c.chPanR = c.std.panR.val & 127;
                c.chVolR = (c.outVol * c.chPanR) / 127;
                chWrite(i, 3, c.chVolR);
            }

            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -32768, 32767);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
                c.pcmFreq = -1;
            }

            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.keyOn = true;
                }
            }

            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (c.pcmFreq == -1) {
                    c.pcmFreq = c.freq;
                    chWrite(i, 7, c.pcmFreq);
                }
                c.freqChanged = false;
                if (c.keyOn || c.keyOff) {
                    if (c.keyOn && !c.keyOff) {
                        chWrite(i, 0x86, 3);
                        if (c.setPos) {
                            c.setPos = false;
                        } else {
                            c.pcmPos = 0;
                        }
                        DivSample s = parent.getSample(c.pcmSample);
                        int loopStart = s.getLoopStartPosition(DivSample.DEPTH_8BIT);
                        int actualPos = sampleOffSegaPCM[c.pcmSample] + c.pcmPos;
                        bankWrite(i, 3, actualPos >> 16);
                        chWrite(i, 0x84, actualPos & 0xff);
                        chWrite(i, 0x85, (actualPos >> 8) & 0xff);
                        chWrite(i, 6, sampleEndSegaPCM[c.pcmSample]);
                        if (!s.isLoopable()) {
                            bankWrite(i, 2, actualPos >> 16);
                        } else {
                            int loopPos = (sampleOffSegaPCM[c.pcmSample] & 0xffff) + loopStart;
                            chWrite(i, 4, loopPos & 0xff);
                            chWrite(i, 5, (loopPos >> 8) & 0xff);
                            bankWrite(i, 0, actualPos >> 16);
                        }
                    }
                    c.keyOn = false;
                    c.keyOff = false;
                }
            }
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                if (skipRegisterWrites) break;
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 127;
                ch.isNewSegaPCM = ins.type == DivInstrument.INS_SEGAPCM;
                if (value != NOTE_NULL) {
                    ch.pcmSample = ins.amiga.getSample(value);
                    ch.pitchTable = samplePitchTable.get(ch.pcmSample);
                    ch.sampleNote = value;
                    value = ins.amiga.getFreq(value);
                    ch.sampleNoteDelta = value - ch.sampleNote;
                }
                if (ch.pcmSample < 0 || ch.pcmSample >= parent.song.sample.size()) {
                    ch.pcmSample = -1;
                    chWrite(c.chan, 0x86, 3);
                    ch.macroInit(null);
                    break;
                }
                if (value != NOTE_NULL) {
                    ch.note = value;
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.pcmFreq = -1;
                }
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                    if (newSegaPCM()) {
                        ch.chVolL = (ch.outVol * ch.chPanL) / 127;
                        ch.chVolR = (ch.outVol * ch.chPanR) / 127;
                        chWrite(c.chan, 2, ch.chVolL);
                        chWrite(c.chan, 3, ch.chVolR);
                    }
                }
                ch.active = true;
                ch.keyOn = true;
                break;
            }
            case NOTE_OFF:
                ch.pcmSample = -1;
                chWrite(c.chan, 0x86, 3);
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                ch.std.release();
                break;
            case ENV_RELEASE:
                ch.std.release();
                break;
            case VOLUME:
                ch.vol = c.value;
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                if (newSegaPCM()) {
                    ch.chVolL = (c.value * ch.chPanL) / 127;
                    ch.chVolR = (c.value * ch.chPanR) / 127;
                } else {
                    ch.chVolL = c.value;
                    ch.chVolR = c.value;
                }
                chWrite(c.chan, 2, ch.chVolL);
                chWrite(c.chan, 3, ch.chVolR);
                break;
            case GET_VOLUME:
                return ch.vol;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                }
                ch.ins = c.value;
                break;
            case PANNING:
                if (newSegaPCM()) {
                    ch.chPanL = c.value >> 1;
                    ch.chPanR = c.value2 >> 1;
                    ch.chVolL = (ch.outVol * ch.chPanL) / 127;
                    ch.chVolR = (ch.outVol * ch.chPanR) / 127;
                } else {
                    ch.chVolL = c.value >> 1;
                    ch.chVolR = c.value2 >> 1;
                }
                chWrite(c.chan, 2, ch.chVolL);
                chWrite(c.chan, 3, ch.chVolR);
                break;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                ch.pcmFreq = -1;
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2 + ch.sampleNoteDelta);
                int newFreq;
                int mul = (oldSlides || parent.song.compatFlags.linearPitch == 0) ? 8 : 1;
                boolean return2 = false;
                if (destFreq > ch.baseFreq) {
                    newFreq = ch.baseFreq + c.value * mul;
                    if (newFreq >= destFreq) {
                        newFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    newFreq = ch.baseFreq - c.value * mul;
                    if (newFreq <= destFreq) {
                        newFreq = destFreq;
                        return2 = true;
                    }
                }
                ch.baseFreq = newFreq;
                ch.freqChanged = true;
                ch.pcmFreq = -1;
                if (return2) {
                    ch.inPorta = false;
                    return 2;
                }
                break;
            }
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta);
                ch.freqChanged = true;
                ch.pcmFreq = -1;
                break;
            case SAMPLE_POS:
                ch.pcmPos = c.value;
                ch.setPos = true;
                if (ch.active) {
                    ch.keyOn = true;
                }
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
            case GET_VOLMAX:
                return 127;
            case PRE_PORTA:
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat()) {
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                }
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_FREQ:
                ch.pcmFreq = c.value;
                chWrite(c.chan, 7, ch.pcmFreq);
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < maxChans; i++) {
            chan[i].insChanged = true;
            chWrite(i, 2, chan[i].chVolL);
            chWrite(i, 3, chan[i].chVolR);
            chWrite(i, 7, chan[i].pcmFreq);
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
    public void notifyInsChange(int ins) {
        for (int i = 0; i < maxChans; i++) {
            if (chan[i].ins == ins) chan[i].insChanged = true;
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < maxChans; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE, 0xff, false, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? sampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? sampleMemSize : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    @Override
    public void reset() {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 16; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            chan[i].vol = 0x7f;
            chan[i].outVol = 0x7f;
        }
        for (int i = 0; i < 16; i++) {
            chWrite(i, 0x86, 3);
            chWrite(i, 2, 0x7f);
            chWrite(i, 3, 0x7f);
        }
    }

    @Override
    public void renderSamples(int sysID) {
        int memPos = 0;
        sampleMem = new byte[2097152];
        Arrays.fill(sampleOffSegaPCM, 0);
        Arrays.fill(sampleEndSegaPCM, 0);
        int cap = getSampleMemCapacity(0);

        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample sample = parent.getSample(i);
            if (!sample.renderOn[0][sysID]) {
                sampleOffSegaPCM[i] = 0;
                continue;
            }
            int alignedSize = sample.getLoopEndPosition(DivSample.DEPTH_8BIT);
            if (alignedSize >= 65279) alignedSize = 65279;
            if ((memPos & ~0xffff) != ((memPos + alignedSize) & ~0xffff)) {
                memPos = (memPos + 0xffff) & ~0xffff;
            }
            if ((alignedSize & 0xff) != 0) {
                memPos = ((memPos + 255) & ~0xff) + 256 - (alignedSize & 0xff);
            }
            if (memPos >= cap) break;
            sampleOffSegaPCM[i] = memPos;
            byte[] d8 = sample.data8();
            for (int j = 0; j < alignedSize; j++) {
                if (j >= sample.samples || d8 == null || j >= d8.length) {
                    sampleMem[memPos++] = 0;
                } else {
                    sampleMem[memPos++] = (byte) ((d8[j] & 0xff) + 0x80);
                }
                sampleEndSegaPCM[i] = (((memPos + 0xff) >> 8) - 1) & 0xff;
                if (memPos >= cap) break;
            }
            if (memPos >= cap) break;
        }
        sampleMemLen = memPos;
    }

    @Override
    public void setFlags(DivConfig flags) {
        switch (flags.getInt("clockSel", 0)) {
            case 0 -> chipClock = 4000000;
            case 1 -> chipClock = (int) (32215900.0 / 8.0);
        }
        switch (flags.getInt("memSize", 0)) {
            case 0 -> sampleMemSize = 0x200000;
            case 1 -> sampleMemSize = 0x80000;
        }
        bankShift = sampleMemSize == 0x200000 ? 3 : 4;
        isDiscrete = flags.getBool("isDiscrete", false);
        checkCustomClock(flags);
        if (isDiscrete) {
            chipClock *= 2;
            maxChans = 8;
            sampleMemSize = 0x10000;
        } else {
            maxChans = 16;
        }
        rate = chipClock / 128;
        oldSlides = flags.getBool("oldSlides", false);
        notifyPitchTable(-1);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 16; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        sampleMem = new byte[2097152];
        setFlags(flags);
        reset();
        return 16;
    }
}
