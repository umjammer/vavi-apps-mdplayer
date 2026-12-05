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
 * Capcom QSound (port of platform/qsound.cpp, register dump only).
 * <p>
 * registers are 16 bit: the values written here are words. 16 PCM channels and 3 ADPCM ones.
 */
public class PlatformQSound extends DivDispatch {

    private static final int Q1V_BANK = 0;
    private static final int Q1V_START = 1;
    private static final int Q1V_FREQ = 2;
    private static final int Q1V_PHASE = 3;
    private static final int Q1V_LOOP = 4;
    private static final int Q1V_END = 5;
    private static final int Q1V_VOL = 6;
    private static final int Q1_PAN = 0x80;
    private static final int Q1_ECHO = 0xba;
    private static final int Q1A_KEYON = 0xd6;
    private static final int Q1_ECHO_FEEDBACK = 0x93;
    private static final int Q1_ECHO_LENGTH = 0xd9;

    private static final int[][] Q1_REG_MAP = {
            {0x78, 0x00, 0x08, 0x10, 0x18, 0x20, 0x28, 0x30, 0x38, 0x40, 0x48, 0x50, 0x58, 0x60, 0x68, 0x70},
            {0x01, 0x09, 0x11, 0x19, 0x21, 0x29, 0x31, 0x39, 0x41, 0x49, 0x51, 0x59, 0x61, 0x69, 0x71, 0x79},
            {0x02, 0x0a, 0x12, 0x1a, 0x22, 0x2a, 0x32, 0x3a, 0x42, 0x4a, 0x52, 0x5a, 0x62, 0x6a, 0x72, 0x7a},
            {0x03, 0x0b, 0x13, 0x1b, 0x23, 0x2b, 0x33, 0x3b, 0x43, 0x4b, 0x53, 0x5b, 0x63, 0x6b, 0x73, 0x7b},
            {0x04, 0x0c, 0x14, 0x1c, 0x24, 0x2c, 0x34, 0x3c, 0x44, 0x4c, 0x54, 0x5c, 0x64, 0x6c, 0x74, 0x7c},
            {0x05, 0x0d, 0x15, 0x1d, 0x25, 0x2d, 0x35, 0x3d, 0x45, 0x4d, 0x55, 0x5d, 0x65, 0x6d, 0x75, 0x7d},
            {0x06, 0x0e, 0x16, 0x1e, 0x26, 0x2e, 0x36, 0x3e, 0x46, 0x4e, 0x56, 0x5e, 0x66, 0x6e, 0x76, 0x7e},
    };
    private static final int[] Q1A_START_MAP = {0xca, 0xce, 0xd2};
    private static final int[] Q1A_END_MAP = {0xcb, 0xcf, 0xd3};
    private static final int[] Q1A_BANK_MAP = {0xcc, 0xd0, 0xd4};
    private static final int[] Q1A_VOL_MAP = {0xcd, 0xd1, 0xd5};

    private static final int MEM_CAPACITY = 16777216;

    static class Channel extends SharedChannel {
        int resVol = 4095;
        int sample = -1;
        int panning = 0x10;
        int echo;
        int audPos;
        boolean surround = true, isNewQSound, setPos;

        Channel(boolean linear) {
            super(255, linear);
        }
    }

    private final Channel[] chan = new Channel[19];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private byte[] sampleMem = new byte[MEM_CAPACITY];
    private int sampleMemLen, sampleMemLenBS, sampleMemUsage;
    private final int[] offPCM = new int[32768];
    private final int[] offBS = new int[32768];
    private int echoDelay, echoFeedback;

    /** 16 bit register write */
    private void rw(int a, int v) {
        if (!skipRegisterWrites) {
            rWriteWide(a, v & 0xffff);
        }
    }

    /** furnace writes these even while skipping */
    private void immWrite(int a, int v) {
        if (dumpWrites) addWrite(a, v & 0xffff);
    }

    private void writeVol(int i) {
        if (i < 16) {
            rw(Q1_REG_MAP[Q1V_VOL][i], chan[i].resVol);
        } else {
            rw(Q1A_VOL_MAP[i - 16], chan[i].resVol);
        }
    }

    private void writePan(int i) {
        immWrite(Q1_PAN + i, chan[i].panning + 0x110 + (chan[i].surround ? 0 : 0x30));
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 19; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                if (c.isNewQSound) {
                    c.outVol = ((c.vol & 0xff) * Math.min(16383, c.std.vol.val)) / 16383;
                    c.resVol = ((c.vol & 0xff) * Math.min(16383, c.std.vol.val)) / 255;
                } else {
                    c.outVol = ((c.vol & 0xff) * c.std.vol.val) >> 6;
                    c.resVol = c.outVol << 4;
                }
                // Check if enabled and write volume
                if (c.active) {
                    writeVol(i);
                }
            }
            // uint16_t in furnace
            int qsoundBank = 0;
            int qsoundAddr = 0;
            int qsoundLoop = 0;
            int qsoundEnd = 0;
            if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                DivSample s = parent.getSample(c.sample);
                if (i < 16) {
                    qsoundBank = 0x8000 | (offPCM[c.sample] >> 16);
                    qsoundAddr = offPCM[c.sample] & 0xffff;
                } else {
                    qsoundBank = 0x8000 | (offBS[c.sample] >> 16);
                    qsoundAddr = offBS[c.sample] & 0xffff;
                }
                int loopStart = s.loopStart;
                int length = s.isLoopable() ? s.loopEnd : s.samples;
                if (i < 16) {
                    if (length > 65536 - 16) {
                        length = 65536 - 16;
                    }
                } else {
                    // ADPCM address is byte aligned
                    length >>= 1;
                    if (length > 65535) {
                        length = 65535;
                    }
                }
                if (i < 16) {
                    if (!s.isLoopable()) {
                        qsoundEnd = offPCM[c.sample] + length + 15;
                        qsoundLoop = 15;
                    } else {
                        qsoundEnd = offPCM[c.sample] + length;
                        qsoundLoop = length - loopStart;
                    }
                } else {
                    // ADPCM can't loop
                    qsoundEnd = offBS[c.sample] + length;
                }
                qsoundBank &= 0xffff;
                qsoundEnd &= 0xffff;
                qsoundLoop &= 0xffff;
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.isNewQSound && c.std.duty.had) {
                c.echo = Math.clamp(c.std.duty.val, 0, 32767);
                if (i < 16) {
                    immWrite(Q1_ECHO + i, c.echo & 0x7fff);
                }
            }
            if (c.isNewQSound && c.std.ex1.had) {
                immWrite(Q1_ECHO_FEEDBACK, c.std.ex1.val & 0x3fff);
            }
            if (c.isNewQSound && c.std.ex2.had) {
                immWrite(Q1_ECHO_LENGTH, 0xfff - (2725 - Math.clamp(c.std.ex2.val & 0xfff, 0, 2725)));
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
                c.panning = c.std.panL.val + 16;
            }
            if (c.std.panR.had) { // surround
                c.surround = c.std.panR.val != 0;
            }
            if (c.std.panL.had || c.std.panR.had) {
                writePan(i);
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active && (c.sample >= 0 && c.sample < parent.song.sample.size())) {
                    c.keyOn = true;
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq > 0xefff) c.freq = 0xefff;
                }
                if (c.keyOn) {
                    if (c.setPos) {
                        c.setPos = false;
                    } else {
                        c.audPos = 0;
                    }
                    if (i < 16) {
                        rw(Q1_REG_MAP[Q1V_BANK][i], qsoundBank);
                        rw(Q1_REG_MAP[Q1V_END][i], qsoundEnd);
                        rw(Q1_REG_MAP[Q1V_LOOP][i], qsoundLoop);
                        rw(Q1_REG_MAP[Q1V_START][i], qsoundAddr + c.audPos);
                        rw(Q1_REG_MAP[Q1V_PHASE][i], 0x8000);
                    } else {
                        rw(Q1A_KEYON + (i - 16), 0);
                        rw(Q1A_BANK_MAP[i - 16], qsoundBank);
                        rw(Q1A_END_MAP[i - 16], qsoundEnd);
                        rw(Q1A_START_MAP[i - 16], qsoundAddr + c.audPos);
                        rw(Q1A_KEYON + (i - 16), 1);
                    }
                    // Write sample address. Enable volume
                    if (!c.std.vol.had) {
                        if (c.isNewQSound) {
                            c.resVol = (c.vol * 16383) / 255;
                        } else {
                            c.resVol = c.vol << 4;
                        }
                        writeVol(i);
                    }
                }
                if (c.keyOff) {
                    // Disable volume
                    if (i < 16) {
                        rw(Q1_REG_MAP[Q1V_VOL][i], 0);
                        rw(Q1_REG_MAP[Q1V_FREQ][i], 0);
                    } else {
                        rw(Q1A_VOL_MAP[i - 16], 0);
                        rw(Q1A_KEYON + (i - 16), 0);
                        rw(Q1A_END_MAP[i - 16], 1);
                        rw(Q1A_START_MAP[i - 16], 0);
                        rw(Q1A_KEYON + (i - 16), 1);
                    }
                } else if (c.active) {
                    if (i < 16) {
                        rw(Q1_REG_MAP[Q1V_FREQ][i], c.freq);
                    }
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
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
                ch.isNewQSound = ins.type == DivInstrument.INS_QSOUND;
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
                ch.keyOff = false;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                    if (ch.isNewQSound) {
                        ch.resVol = (ch.outVol * 16383) / 255;
                    } else {
                        ch.resVol = ch.outVol << 4;
                    }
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
                        if (ch.isNewQSound) {
                            ch.resVol = (ch.outVol * 16383) / 255;
                        } else {
                            ch.resVol = ch.outVol << 4;
                        }
                        if (ch.active) {
                            writeVol(c.chan);
                        }
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) {
                    return ch.vol;
                }
                return ch.outVol;
            case PANNING:
                ch.panning = DivEngine.convertPanSplitToLinearLR(c.value, c.value2, 32);
                writePan(c.chan);
                break;
            case QSOUND_ECHO_LEVEL:
                ch.echo = c.value << 7;
                if (c.chan >= 16) break;
                immWrite(Q1_ECHO + c.chan, ch.echo & 0x7fff);
                break;
            case QSOUND_ECHO_FEEDBACK:
                immWrite(Q1_ECHO_FEEDBACK, c.value << 6);
                break;
            case QSOUND_ECHO_DELAY:
                immWrite(Q1_ECHO_LENGTH, c.value > 2725 ? 0xfff : 0xfff - (2725 - c.value));
                break;
            case QSOUND_SURROUND:
                ch.surround = c.value != 0;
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
                if (ch.active) {
                    ch.keyOn = true;
                }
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
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 19; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].keyOff = true;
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
        for (int i = 0; i < 19; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void reset() {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 19; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
        }
        immWrite(Q1_ECHO_LENGTH, 0xfff - (2725 - echoDelay));
        immWrite(Q1_ECHO_FEEDBACK, echoFeedback << 6);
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
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, rate, 4096, 0xefff, false, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void poke(int addr, int val) {
        rw(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        echoDelay = Math.clamp(2725 - flags.getInt("echoDelay", 0), 0, 2725);
        echoFeedback = flags.getInt("echoFeedback", 0) & 255;
        notifyPitchTable(-1);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return (index == 0 || index == 1) ? sampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? MEM_CAPACITY : index == 1 ? (sampleMemUsage >= MEM_CAPACITY ? 1 : MEM_CAPACITY - sampleMemUsage) : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : index == 1 ? (sampleMemUsage >= sampleMemLenBS ? 0 : sampleMemLenBS - sampleMemUsage) : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        sampleMem = new byte[MEM_CAPACITY];
        Arrays.fill(offPCM, 0);
        Arrays.fill(offBS, 0);
        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                offPCM[i] = 0;
                continue;
            }
            int length = Math.min(s.length[DivSample.DEPTH_8BIT], 65536 - 16);
            if ((memPos & 0xff0000) != ((memPos + length) & 0xff0000)) {
                memPos = (memPos + 0xffff) & 0xff0000;
            }
            if (memPos >= MEM_CAPACITY) {
                break;
            }
            byte[] d8 = s.data8();
            int n = Math.min(length, MEM_CAPACITY - memPos);
            for (int k = 0; k < n; k++) {
                sampleMem[(memPos + k) ^ 0x8000] = d8 != null && k < d8.length ? d8[k] : 0;
            }
            offPCM[i] = memPos ^ 0x8000;
            memPos += length + 16;
        }
        sampleMemLen = memPos + 256;
        memPos = (memPos + 0xffff) & 0xff0000;
        sampleMemUsage = memPos;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[1][sysID]) {
                offBS[i] = 0;
                continue;
            }
            int length = Math.min(s.length[DivSample.DEPTH_QSOUND_ADPCM], 65536);
            if ((memPos & 0xff0000) != ((memPos + length) & 0xff0000)) {
                memPos = (memPos + 0xffff) & 0xff0000;
            }
            if (memPos >= MEM_CAPACITY) {
                break;
            }
            byte[] a = s.data[DivSample.DEPTH_QSOUND_ADPCM];
            int n = Math.min(length, MEM_CAPACITY - memPos);
            if (a != null) System.arraycopy(a, 0, sampleMem, memPos, Math.min(n, a.length));
            offBS[i] = memPos;
            memPos += length;
        }
        sampleMemLenBS = memPos + 256;
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 19; i++) {
            chan[i] = new Channel(true);
        }
        chipClock = 60000000;
        rate = chipClock / 2 / 1248; // DSP program uses 1248 machine cycles per iteration
        sampleMem = new byte[MEM_CAPACITY];
        sampleMemLen = 0;
        sampleMemLenBS = 0;
        sampleMemUsage = 0;
        setFlags(flags);
        reset();
        return 19;
    }
}
