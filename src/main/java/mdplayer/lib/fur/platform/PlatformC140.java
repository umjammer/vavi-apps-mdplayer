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
 * Namco C140 / C219 (port of platform/c140.cpp, register dump only).
 */
public class PlatformC140 extends DivDispatch {

    static class Channel extends SharedChannel {
        int audPos;
        int sample = -1;
        boolean setPos, invert, surround, noise, volChangedL, volChangedR, writeCtrl;
        int chPanL = 255, chPanR = 255;
        int chVolL = 255, chVolR = 255;
        int macroVolMul = 64;
        int macroPanMul = 127;

        Channel(boolean linear) {
            super(255, linear);
        }
    }

    private final Channel[] chan = new Channel[24];
    private final boolean[] isMuted = new boolean[24];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private byte[] sampleMem;
    private int sampleMemLen;
    private final int[] sampleOff = new int[32768];
    private final int[] groupBank = new int[4];
    private int totalChans = 24, bankType;
    private boolean is219;

    public void set219(boolean is219) {
        this.is219 = is219;
        totalChans = is219 ? 16 : 24;
    }

    private int chipFreqBase() {
        return is219 ? 74448896 : 12582912;
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < totalChans; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = (c.vol * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul;
                c.volChangedL = true;
                c.volChangedR = true;
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (is219) {
                if (c.std.duty.had) {
                    int singleByte = (c.noise ? 1 : 0) | (c.invert ? 2 : 0) | (c.surround ? 4 : 0);
                    if (singleByte != (c.std.duty.val & 7)) {
                        c.noise = (c.std.duty.val & 1) != 0;
                        c.invert = (c.std.duty.val & 2) != 0;
                        c.surround = (c.std.duty.val & 4) != 0;
                        c.freqChanged = true;
                        c.writeCtrl = true;
                    }
                }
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
            if (c.std.panL.had) {
                c.chPanL = (255 * (c.std.panL.val & 255)) / c.macroPanMul;
                c.volChangedL = true;
            }
            if (c.std.panR.had) {
                c.chPanR = (255 * (c.std.panR.val & 255)) / c.macroPanMul;
                c.volChangedR = true;
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.audPos = 0;
                    c.setPos = true;
                }
            }
            if (c.volChangedL) {
                c.chVolL = (c.outVol * c.chPanL) / 255;
                rWrite(1 + (i << 4), c.chVolL & 0xff);
                c.volChangedL = false;
            }
            if (c.volChangedR) {
                c.chVolR = (c.outVol * c.chPanR) / 255;
                rWrite(i << 4, c.chVolR & 0xff);
                c.volChangedR = false;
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
                int len8 = s.length[DivSample.DEPTH_8BIT];
                int ctrl;
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq = Math.clamp(c.freq, 0, 65535);
                }
                if (is219) {
                    ctrl = (c.active ? 0x80 : 0) | ((s.isLoopable() || c.noise) ? 0x10 : 0) | (s.depth == DivSample.DEPTH_C219 ? 1 : 0)
                            | (c.invert ? 0x40 : 0) | (c.surround ? 8 : 0) | (c.noise ? 4 : 0);
                } else {
                    ctrl = (c.active ? 0x80 : 0) | (s.isLoopable() ? 0x10 : 0) | (s.depth == DivSample.DEPTH_MULAW ? 0x08 : 0);
                }
                if (c.keyOn) {
                    int bank = 0;
                    int start = 0;
                    int loop = 0;
                    int end = 0;
                    boolean valid = c.sample >= 0 && c.sample < parent.song.sample.size();
                    if (valid) {
                        if (is219) {
                            bank = (sampleOff[c.sample] >> 16) & 3;
                            start = sampleOff[c.sample] & 0xffff;
                            end = Math.min(start + (len8 >> 1) - 1, 65535);
                        } else {
                            bank = (sampleOff[c.sample] >> 16) & 0xff;
                            start = sampleOff[c.sample] & 0xffff;
                            end = Math.min(start + len8 - 1, 65535);
                        }
                    } else if (c.noise && is219) {
                        bank = groupBank[i >> 2];
                        start = 0;
                        end = 1;
                    }
                    if (c.audPos > 0) {
                        start = Math.min(start + (Math.min(c.audPos, len8) >> 1), 65535);
                    }
                    if (valid && s.isLoopable()) {
                        if (is219) {
                            loop = Math.min(start + (s.loopStart >> 1), 65535);
                            end = Math.min(start + (s.loopEnd >> 1), 65535);
                        } else {
                            loop = Math.min(start + s.loopStart + 1, 65535);
                            end = Math.min(start + s.loopEnd + 1, 65535);
                        }
                    } else if (c.noise && is219) {
                        loop = 0;
                    }
                    rWrite(0x05 + (i << 4), 0); // force keyoff first
                    if (is219) {
                        if (groupBank[i >> 2] != bank) {
                            groupBank[i >> 2] = bank;
                            rWrite(0x1f1 + (((3 + (i >> 2)) & 3) << 1), groupBank[i >> 2]);
                            // shut everyone else up
                            for (int j = 0; j < 4; j++) {
                                int ch = (i & ~3) | j;
                                if (chan[ch].active && !chan[ch].keyOn && (i & 3) != j) {
                                    chan[ch].sample = -1;
                                    chan[ch].pitchTable = samplePitchTable.get(chan[ch].sample);
                                    chan[ch].active = false;
                                    chan[ch].keyOff = true;
                                    chan[ch].macroInit(null);
                                    rWrite(0x05 + (ch << 4), ctrl);
                                }
                            }
                        }
                    } else {
                        switch (bankType) {
                            case 0 -> bank = ((bank & 8) << 2) | (bank & 7);
                            case 1 -> bank = ((bank & 0x18) << 1) | (bank & 7);
                        }
                        rWrite(0x04 + (i << 4), bank & 0xff);
                    }
                    rWrite(0x06 + (i << 4), (start >> 8) & 0xff);
                    rWrite(0x07 + (i << 4), start & 0xff);
                    rWrite(0x08 + (i << 4), (end >> 8) & 0xff);
                    rWrite(0x09 + (i << 4), end & 0xff);
                    rWrite(0x0a + (i << 4), (loop >> 8) & 0xff);
                    rWrite(0x0b + (i << 4), loop & 0xff);
                    if (!c.std.vol.had) {
                        c.outVol = c.vol;
                        c.volChangedL = true;
                        c.volChangedR = true;
                    }
                    c.writeCtrl = true;
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    c.writeCtrl = true;
                    c.keyOff = false;
                }
                if (c.freqChanged) {
                    rWrite(0x02 + (i << 4), (c.freq >> 8) & 0xff);
                    rWrite(0x03 + (i << 4), c.freq & 0xff);
                    c.freqChanged = false;
                }
                if (c.writeCtrl) {
                    rWrite(0x05 + (i << 4), ctrl);
                    c.writeCtrl = false;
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
                ch.macroPanMul = ins.type == DivInstrument.INS_AMIGA ? 127 : 255;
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
                    ch.pitchTable = samplePitchTable.get(ch.sample);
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
                    ch.volChangedL = true;
                    ch.volChangedR = true;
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
                ch.vol = c.value;
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                ch.volChangedL = true;
                ch.volChangedR = true;
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) {
                    return ch.vol;
                }
                return ch.outVol;
            case STD_NOISE_MODE:
                if (!is219) break;
                ch.noise = c.value != 0;
                ch.writeCtrl = true;
                break;
            case SNES_INVERT:
                if (!is219) break;
                ch.invert = (c.value & 15) != 0;
                ch.surround = (c.value >> 4) != 0;
                ch.writeCtrl = true;
                break;
            case PANNING:
                ch.chPanL = c.value;
                ch.chPanR = c.value2;
                ch.volChangedL = true;
                ch.volChangedR = true;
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
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < totalChans; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].volChangedL = true;
            chan[i].volChangedR = true;
            chan[i].sample = -1;
        }
        if (is219) {
            // restore banks
            for (int i = 0; i < 4; i++) {
                rWrite(0x1f1 + (((3 + i) & 3) << 1), groupBank[i]);
            }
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
        for (int i = 0; i < totalChans; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void reset() {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < totalChans; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            rWrite(0x05 + (i << 4), 0);
        }
        Arrays.fill(groupBank, 0);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, chipFreqBase(), 0xffff, false, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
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
        if (index != 0) return 0;
        if (is219) return 524288;
        return switch (bankType) {
            case 0 -> 2097152;
            case 1 -> 4194304;
            default -> 16777216;
        };
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        sampleMem = new byte[is219 ? 524288 : 16777216];
        Arrays.fill(sampleOff, 0);
        int cap = getSampleMemCapacity(0);
        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            if (is219) { // C219 (8-bit)
                int length = s.length[DivSample.DEPTH_8BIT] + 4;
                // fit sample size to single bank size
                if (length > 131072) {
                    length = 131072;
                }
                if ((length & 1) != 0) length++;
                if ((memPos & 0xfe0000) != ((memPos + length) & 0xfe0000)) {
                    memPos = (memPos + 0x1ffff) & 0xfe0000;
                }
                if (memPos >= cap) {
                    break;
                }
                if (memPos + length >= cap) {
                    length = cap - memPos;
                }
                int depth = s.depth == DivSample.DEPTH_C219 ? DivSample.DEPTH_C219 : DivSample.DEPTH_8BIT;
                byte[] src = s.data[depth];
                int srcLen = s.length[depth];
                byte next = 0;
                int sPos = 0;
                for (int k = 0; k < length; k++) {
                    if (sPos < srcLen) {
                        next = src[sPos++];
                        if (s.isLoopable()) {
                            if (sPos >= s.loopEnd) {
                                sPos = s.loopStart;
                            }
                        }
                    }
                    sampleMem[(memPos + k) ^ 1] = next;
                }
                sampleOff[i] = memPos >> 1;
                memPos += length;
            } else { // C140 (16-bit)
                int length = s.length[DivSample.DEPTH_16BIT] + 4;
                // fit sample size to single bank size
                if (length > 131072) {
                    length = 131072;
                }
                if ((memPos & 0xfe0000) != ((memPos + length) & 0xfe0000)) {
                    memPos = (memPos + 0x1ffff) & 0xfe0000;
                }
                if (memPos >= cap) {
                    break;
                }
                if (memPos + length >= cap) {
                    length = cap - memPos;
                }
                if (s.depth == DivSample.DEPTH_MULAW) {
                    byte[] mu = s.data[DivSample.DEPTH_MULAW];
                    int muLen = s.length[DivSample.DEPTH_MULAW];
                    for (int k = 0; k < length; k += 2) {
                        if ((k >> 1) >= muLen) break;
                        int x = (mu[k >> 1] ^ 0xff) & 0xff;
                        if ((x & 0x80) != 0) x ^= 15;
                        int c140Mu = (x & 0x80) | ((x & 15) << 3) | ((x & 0x70) >> 4);
                        sampleMem[k + memPos] = 0;
                        if (1 + k + memPos < sampleMem.length) sampleMem[1 + k + memPos] = (byte) c140Mu;
                    }
                } else {
                    short next = 0;
                    int sPos = 0;
                    for (int k = 0; k < length; k += 2) {
                        if (sPos < s.samples && s.data16 != null && sPos < s.data16.length) {
                            next = s.data16[sPos++];
                            if (s.isLoopable()) {
                                if (sPos >= s.loopEnd) {
                                    sPos = s.loopStart;
                                }
                            }
                        }
                        sampleMem[memPos + k] = (byte) next;
                        if (memPos + k + 1 < sampleMem.length) sampleMem[memPos + k + 1] = (byte) (next >> 8);
                    }
                }
                sampleOff[i] = memPos >> 1;
                memPos += length;
            }
        }
        sampleMemLen = memPos + 256;
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (is219) {
            chipClock = 50113000; // 50.113MHz clock input in Namco NA-1/NA-2 PCB
            checkCustomClock(flags);
            rate = chipClock / 1136;
        } else {
            chipClock = 32000 * 256;
            checkCustomClock(flags);
            rate = chipClock / 192;
        }
        bankType = flags.getInt("bankType", 0);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        bankType = 0;
        for (int i = 0; i < 24; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        sampleMem = new byte[is219 ? 524288 : 16777216];
        sampleMemLen = 0;
        setFlags(flags);
        reset();
        return totalChans;
    }
}
