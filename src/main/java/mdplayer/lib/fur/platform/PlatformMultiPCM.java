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
 * Sega MultiPCM / YMW258-F (port of platform/multipcm.cpp, register dump only).
 * <p>
 * furnace's dump of this chip is broken twice over: its guard {@code a<7 && a>9} never lets a data write
 * through, and it picks the slot as {@code slotsMPCM[c>>4]} of what is already a channel number. its own
 * VGMs carry nothing but slot selects. this port writes what the code means: slot of the channel, then
 * address and data, skipping the OPL4-only envelope registers 7..9.
 * one wave per instrument: the wave number is the instrument number, the instrument table is in the rom.
 */
public class PlatformMultiPCM extends DivDispatch {

    private static final int[] SLOTS_MPCM = {
            0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06,
            0x08, 0x09, 0x0a, 0x0b, 0x0c, 0x0d, 0x0e,
            0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16,
            0x18, 0x19, 0x1a, 0x1b, 0x1c, 0x1d, 0x1e,
    };
    private static final int CHIP_FREQBASE = 117440512;
    private static final int MEM_CAPACITY = 2097152;

    private static final int PCM_ADDR_PAN = 0;
    private static final int PCM_ADDR_WAVE_L = 1;
    private static final int PCM_ADDR_WAVE_H_FN_L = 2;
    private static final int PCM_ADDR_FN_H_OCT = 3;
    private static final int PCM_ADDR_KEY = 4;
    private static final int PCM_ADDR_TL = 5;
    private static final int PCM_ADDR_LFO_VIB = 6;
    private static final int PCM_ADDR_AM = 10;

    static class Channel extends SharedChannel {
        int freqH, freqL;
        int sample = -1;
        boolean writeCtrl, levelDirect = true;
        int lfo, vib, am;
        int pan;
        int macroVolMul = 64;

        Channel(boolean linear) {
            super(0x7f, linear);
        }
    }

    private final Channel[] chan = new Channel[28];
    private final boolean[] isMuted = new boolean[28];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private byte[] pcmMem = new byte[MEM_CAPACITY];
    private int pcmMemLen;
    private final int[] sampleOff = new int[32768];
    private final int[] oldWrites = new int[448];
    private final int[] pendingWrites = new int[448];

    private void addRegWrite(int c, int a, int v) {
        if (dumpWrites) {
            addWrite(1, SLOTS_MPCM[c % 28]);
            int reg = a & 0xf;
            if (reg < 7 || reg > 9) {
                addWrite(2, reg);
                addWrite(0, v & 0xff);
            }
        }
    }

    private void immWrite(int a, int v) {
        if (!skipRegisterWrites) {
            addRegWrite(a >> 4, a, v);
        }
    }

    private void chWrite(int c, int a, int v) {
        if (!skipRegisterWrites) {
            pendingWrites[(c << 4) | (a & 0xf)] = v;
        }
    }

    private void chImmWrite(int c, int a, int v) {
        if (!skipRegisterWrites) {
            addRegWrite(c, a, v);
        }
    }

    private void writeTL(int i) {
        chImmWrite(i, PCM_ADDR_TL, ((0x7f - chan[i].outVol) << 1) | (chan[i].levelDirect ? 1 : 0));
    }

    private void writePan(int i) {
        chImmWrite(i, PCM_ADDR_PAN, (isMuted[i] ? 8 : chan[i].pan) << 4);
    }

    private static int bsr32(int v) {
        return v == 0 ? -1 : 32 - Integer.numberOfLeadingZeros(v);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 28; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLog(c.vol & 0x7f, (0x7f * c.std.vol.val) / c.macroVolMul, 0x7f);
                writeTL(i);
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
                    c.pitch2 = Math.clamp(c.pitch2, -131071, 131071);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.keyOn = true;
                    c.writeCtrl = true;
                }
            }
            if (c.std.panL.had) { // panning
                c.pan = c.std.panL.val & 0xf;
                writePan(i);
            }
            if (c.std.ex1.had) {
                c.lfo = c.std.ex1.val & 0x7;
                chWrite(i, PCM_ADDR_LFO_VIB, (c.lfo << 3) | c.vib);
            }
            if (c.std.fms.had) {
                c.vib = c.std.fms.val & 0x7;
                chWrite(i, PCM_ADDR_LFO_VIB, (c.lfo << 3) | c.vib);
            }
            if (c.std.ams.had) {
                c.am = c.std.ams.val & 0x7;
                chWrite(i, PCM_ADDR_AM, c.am);
            }
        }
        for (int i = 0; i < 448; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }
        for (int i = 0; i < 28; i++) {
            Channel c = chan[i];
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (c.rawFreq) {
                    c.freqL = c.freq & 0xff;
                    c.freqH = (c.freq >> 8) & 0x3f;
                } else {
                    if (c.freq < 0x400) c.freq = 0x400;
                    c.freqH = 0;
                    if (c.freq > 0x3ffffff) {
                        c.freq = 0x3ffffff;
                        c.freqH = 15;
                    } else if (c.freq >= 0x800) {
                        c.freqH = bsr32(c.freq) - 11;
                    }
                    c.freqL = (c.freq >> c.freqH) & 0x3ff;
                    c.freqH = 8 ^ c.freqH;
                }
                int ctrl = c.active ? 0x80 : 0;
                int waveNum = c.sample;
                if (waveNum >= 0) {
                    if (c.keyOn) {
                        chImmWrite(i, PCM_ADDR_KEY, ctrl & ~0x80); // force keyoff first
                        chImmWrite(i, PCM_ADDR_WAVE_H_FN_L, ((c.freqL & 0x3f) << 2) | ((waveNum >> 8) & 1));
                        chImmWrite(i, PCM_ADDR_WAVE_L, waveNum & 0xff);
                        if (!c.std.vol.had) {
                            c.outVol = c.vol;
                            writeTL(i);
                        }
                        c.writeCtrl = true;
                        c.keyOn = false;
                    }
                    if (c.keyOff) {
                        c.writeCtrl = true;
                        c.keyOff = false;
                    }
                    if (c.freqChanged) {
                        chImmWrite(i, PCM_ADDR_WAVE_H_FN_L, ((c.freqL & 0x3f) << 2) | ((waveNum >> 8) & 1));
                        chImmWrite(i, PCM_ADDR_FN_H_OCT, ((c.freqH & 0xf) << 4) | ((c.freqL >> 6) & 0xf));
                        c.freqChanged = false;
                    }
                    if (c.writeCtrl) {
                        chImmWrite(i, PCM_ADDR_KEY, ctrl);
                        c.writeCtrl = false;
                    }
                } else {
                    // cut if we don't have a sample
                    chImmWrite(i, PCM_ADDR_KEY, ctrl & ~0x80);
                }
            }
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        writePan(ch);
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_MULTIPCM);
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 127;
                if (c.value != NOTE_NULL) {
                    ch.sample = ch.ins;
                    ch.pitchTable = samplePitchTable.get(parent.getIns(ch.ins, DivInstrument.INS_MULTIPCM).amiga.initSample);
                    ch.sampleNote = c.value;
                    ch.sampleNoteDelta = 0;
                }
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                }
                if (ch.sample < 0 || ch.sample >= parent.song.ins.size()) {
                    ch.sample = -1;
                }
                if (c.value != NOTE_NULL) {
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                if (ch.insChanged) {
                    if (ins.type == DivInstrument.INS_MULTIPCM) {
                        ch.lfo = ins.multipcm.lfo;
                        ch.vib = ins.multipcm.vib;
                        ch.am = ins.multipcm.am;
                    } else {
                        ch.lfo = 0;
                        ch.vib = 0;
                        ch.am = 0;
                    }
                    ch.insChanged = false;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                break;
            }
            case NOTE_OFF:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                ch.sample = -1;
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
                writeTL(c.chan);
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
                ch.pan = 8 ^ Math.min(DivEngine.convertPanSplitToLinearLR(c.value, c.value2, 15) + 1, 15);
                writePan(c.chan);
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
                ch.note = c.value;
                ch.freqChanged = true;
                break;
            case MULTIPCM_LFO:
                ch.lfo = c.value & 7;
                chWrite(c.chan, PCM_ADDR_LFO_VIB, (ch.lfo << 3) | ch.vib);
                break;
            case MULTIPCM_VIB:
                ch.vib = c.value & 7;
                chWrite(c.chan, PCM_ADDR_LFO_VIB, (ch.lfo << 3) | ch.vib);
                break;
            case MULTIPCM_AM:
                ch.am = c.value & 7;
                chWrite(c.chan, PCM_ADDR_AM, ch.am);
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
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_MULTIPCM));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat()) {
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                }
                ch.inPorta = c.value != 0;
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 28; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            writePan(i);
        }
        Arrays.fill(oldWrites, -1);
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
        for (int i = 0; i < 28; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 28; i++) {
            if (chan[i].ins == ins) chan[i].insChanged = true;
        }
    }

    private void softReset() {
        for (int i = 0; i < 28; i++) {
            for (int j = 0; j < 16; j++) {
                chImmWrite(i, j, 0);
            }
        }
    }

    @Override
    public void reset() {
        renderInstruments();
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 28; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            writePan(i);
        }
        Arrays.fill(oldWrites, -1);
        Arrays.fill(pendingWrites, -1);
        if (dumpWrites) {
            softReset();
        }
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return false;
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE, 0x3ffffff, false, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3fff;
    }

    @Override
    public int getPortaFloor(int ch) {
        return 60;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 10000000;
        checkCustomClock(flags);
        rate = chipClock / 224;
        notifyPitchTable(-1);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? pcmMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? MEM_CAPACITY : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? pcmMemLen : 0;
    }

    /** the instrument table at the head of the rom, 12 bytes per instrument */
    private void renderInstruments() {
        int insCount = Math.min(parent.song.ins.size(), 512);
        for (int i = 0; i < insCount; i++) {
            DivInstrument ins = parent.song.ins.get(i);
            int insAddr = i * 12;
            int sample = ins.amiga.initSample;
            if (sample >= 0 && sample < parent.song.sample.size()) {
                DivSample s = parent.song.sample.get(sample);
                int bitDepth;
                int startPos = sampleOff[sample];
                int endPos = Math.clamp(s.isLoopable() ? s.loopEnd : (s.samples + 1), 1, 0x10000);
                int loop = s.isLoopable() ? Math.clamp(s.loopStart, 0, endPos - 2) : (endPos - 2);
                if (s.depth == DivSample.DEPTH_12BIT) {
                    bitDepth = 3;
                    if (!s.isLoopable()) {
                        endPos++;
                        loop++;
                    }
                } else {
                    bitDepth = 0;
                }
                pcmMem[insAddr] = (byte) ((bitDepth << 6) | ((startPos >> 16) & 0x1f));
                pcmMem[1 + insAddr] = (byte) (startPos >> 8);
                pcmMem[2 + insAddr] = (byte) startPos;
                pcmMem[3 + insAddr] = (byte) (loop >> 8);
                pcmMem[4 + insAddr] = (byte) loop;
                pcmMem[5 + insAddr] = (byte) ((~(endPos - 1)) >> 8);
                pcmMem[6 + insAddr] = (byte) ~(endPos - 1);
                if (ins.type == DivInstrument.INS_MULTIPCM) {
                    DivInstrument.MultiPCM m = ins.multipcm;
                    pcmMem[7 + insAddr] = (byte) ((m.lfo << 3) | m.vib); // LFO, VIB
                    pcmMem[8 + insAddr] = (byte) ((m.ar << 4) | m.d1r); // AR, D1R
                    pcmMem[9 + insAddr] = (byte) ((m.dl << 4) | m.d2r); // DL, D2R
                    pcmMem[10 + insAddr] = (byte) ((m.rc << 4) | m.rr); // RC, RR
                    pcmMem[11 + insAddr] = (byte) m.am; // AM
                } else {
                    pcmMem[7 + insAddr] = 0;
                    pcmMem[8 + insAddr] = (byte) 0xff;
                    pcmMem[9 + insAddr] = 0;
                    pcmMem[10 + insAddr] = (byte) 0xff;
                    pcmMem[11 + insAddr] = 0;
                }
            } else {
                // fill to dummy instrument
                Arrays.fill(pcmMem, insAddr, insAddr + 5, (byte) 0);
                pcmMem[5 + insAddr] = (byte) 0xff;
                pcmMem[6 + insAddr] = (byte) 0xff;
                pcmMem[7 + insAddr] = 0;
                pcmMem[8 + insAddr] = (byte) 0xff;
                pcmMem[9 + insAddr] = (byte) 0xff;
                pcmMem[10 + insAddr] = (byte) 0xff;
                pcmMem[11 + insAddr] = 0;
            }
        }
    }

    @Override
    public void renderSamples(int sysID) {
        pcmMem = new byte[MEM_CAPACITY];
        Arrays.fill(sampleOff, 0);
        int memPos = 0x1800;
        int sampleCount = Math.min(parent.song.sample.size(), 512);
        for (int i = 0; i < sampleCount; i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            int length;
            int sampleLength;
            byte[] src;
            if (s.depth == DivSample.DEPTH_12BIT) {
                src = s.getBuf(DivSample.DEPTH_12BIT);
                sampleLength = s.getLoopEndPosition(DivSample.DEPTH_12BIT);
                length = Math.min(98303, sampleLength + 3);
            } else {
                src = s.getBuf(DivSample.DEPTH_8BIT);
                sampleLength = s.getLoopEndPosition(DivSample.DEPTH_8BIT);
                length = Math.min(65535, sampleLength + 1);
            }
            if (sampleLength < 1) length = 0;
            int actualLength = Math.min(MEM_CAPACITY - memPos, length);
            if (actualLength > 0) {
                for (int k = 0, j = 0; k < actualLength; k++, j++) {
                    if (j >= sampleLength && s.depth != DivSample.DEPTH_12BIT) j = sampleLength - 1;
                    pcmMem[memPos + k] = j < src.length ? src[j] : 0;
                }
                sampleOff[i] = memPos;
                memPos += length;
            }
            if (actualLength < length) {
                break;
            }
            pcmMemLen = memPos + 256;
        }
        renderInstruments();
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 28; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        pcmMem = new byte[MEM_CAPACITY];
        pcmMemLen = 0;
        reset();
        return 28;
    }
}
