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
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Game Boy Advance MinMod, a software mixer driving the DMA channels (port of
 * platform/gbaminmod.cpp). It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformGBAMinMod extends DivDispatch {

    private static final int CHIP_FREQBASE = 16777216;

    static class Channel extends SharedChannel {
        int echo, audPos, wtLen = 1, sample = -1, wave = -1;
        boolean useWave, setPos, volChangedL, volChangedR, invertL, invertR;
        int chPanL = 255, chPanR = 255, macroVolMul = 256, macroPanMul = 127;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(255, linear);
        }
    }

    private final Channel[] chan = new Channel[16];
    private final boolean[] isMuted = new boolean[16];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final int[] sampleOff = new int[32768];
    private final boolean[] sampleLoaded = new boolean[32768];
    private byte[] sampleMem = new byte[1];
    private int volScale, chanMax;

    // emulator part
    private int mixBufs, dacDepth, sampCycles, sampTimer, updCycles, updTimer;
    private final byte[][] mixBuf = new byte[15 * 2][1024];
    /** unsigned bytes */
    private final int[][] mixOut = new int[2][4];
    private final int[][] chanOut = new int[16][2];
    private int mixBufPage, mixBufReadPos, mixBufWritePos, mixBufOffset;
    private short sampL, sampR;
    /** unsigned shorts */
    private final int[] regPool = new int[16 * 16];
    private final byte[] wtMem = new byte[256 * 16];

    // per acquire channel state
    private final long[] stAddress = new long[16];
    private final int[] stFreq = new int[16], stLoopEnd = new int[16], stLoopStart = new int[16];
    private final short[] stVolL = new short[16], stVolR = new short[16];

    private void reg(int a, int v) {
        regPool[a] = v & 0xffff;
    }

    @Override
    public boolean hasAcquire() {
        return true;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        int sampPos = mixBufReadPos & 3;
        boolean newSamp = false;
        for (int i = 0; i < chanMax; i++) {
            int r = i * 16;
            stAddress[i] = (regPool[r] & 0xffffL) | ((regPool[r + 1] & 0xffffL) << 16) | ((regPool[r + 2] & 0xffffL) << 32) | ((regPool[r + 3] & 0xffffL) << 48);
            stFreq[i] = regPool[r + 8] | (regPool[r + 9] << 16);
            stLoopEnd[i] = regPool[r + 10] | (regPool[r + 11] << 16);
            stLoopStart[i] = regPool[r + 12] | (regPool[r + 13] << 16);
            stVolL[i] = (short) regPool[r + 14];
            stVolR[i] = (short) regPool[r + 15];
        }
        for (int h = 0; h < len; h++) {
            while (Integer.compareUnsigned(sampTimer, sampCycles) >= 0) {
                sampPos = mixBufReadPos & 3;
                if (sampPos == mixBufOffset) {
                    for (int j = mixBufOffset; j < 4; j++) {
                        mixOut[0][j] = 0;
                        mixOut[1][j] = 0;
                    }
                    for (int i = 0; i < chanMax; i++) {
                        for (int j = mixBufOffset; j < 4; j++) {
                            int lastAddr = (int) (stAddress[i] >>> 32);
                            stAddress[i] += (stFreq[i] & 0xffffffffL) << 8;
                            int newAddr = (int) (stAddress[i] >>> 32);
                            if (newAddr != lastAddr) {
                                if (Integer.compareUnsigned(newAddr, stLoopEnd[i]) >= 0) {
                                    newAddr = newAddr - stLoopEnd[i] + stLoopStart[i];
                                    stAddress[i] = (stAddress[i] & 0xffffffffL) | ((newAddr & 0xffffffffL) << 32);
                                }
                                int ns = 0;
                                switch (newAddr >>> 24) {
                                    case 2 -> {
                                        int a = newAddr & 0x0003ffff;
                                        if (a < wtMem.length) ns = wtMem[a];
                                    }
                                    case 3 -> {
                                        int a = newAddr & 0x00007fff;
                                        if (a > 0x800) {
                                            int page = (a - 0x800) / 1024;
                                            if (page < mixBuf.length) ns = mixBuf[page][a & 1023];
                                        }
                                    }
                                    case 8, 9, 10, 11, 12 -> {
                                        int a = newAddr & 0x01ffffff;
                                        if (a < sampleMem.length) ns = sampleMem[a];
                                    }
                                    default -> {}
                                }
                                chanOut[i][0] = ns * stVolL[i];
                                chanOut[i][1] = ns * stVolR[i];
                            }
                            mixOut[0][j] = (mixOut[0][j] + ((chanOut[i][0] >> 15) & 0xff)) & 0xff;
                            mixOut[1][j] = (mixOut[1][j] + ((chanOut[i][1] >> 15) & 0xff)) & 0xff;
                        }
                    }
                    for (int j = mixBufOffset; j < 4; j++) {
                        if (mixBufWritePos < 1024) {
                            mixBuf[mixBufPage][mixBufWritePos] = (byte) mixOut[0][j];
                            mixBuf[mixBufPage + 1][mixBufWritePos] = (byte) mixOut[1][j];
                        }
                        mixBufWritePos++;
                    }
                    mixBufOffset = 0;
                }
                newSamp = true;
                mixBufReadPos++;
                sampTimer -= sampCycles;
            }
            if (newSamp) {
                sampL = (short) (((short) mixOut[0][sampPos] << 8) & (0xff80 << (9 - dacDepth)));
                sampR = (short) (((short) mixOut[1][sampPos] << 8) & (0xff80 << (9 - dacDepth)));
                newSamp = false;
            }
            buf[0][h] = sampL;
            buf[1][h] = sampR;
            while (Integer.compareUnsigned(updTimer, updCycles) >= 0) {
                mixBufPage = (mixBufPage + 2) % (mixBufs * 2);
                Arrays.fill(mixBuf[mixBufPage], (byte) 0);
                Arrays.fill(mixBuf[mixBufPage + 1], (byte) 0);
                mixBufOffset = mixBufWritePos - mixBufReadPos;
                for (int j = 0; j < mixBufOffset; j++) {
                    mixOut[0][j] = mixOut[0][(mixBufReadPos & 3) + j];
                    mixOut[1][j] = mixOut[1][(mixBufReadPos & 3) + j];
                    mixBuf[mixBufPage][j] = (byte) mixOut[0][j];
                    mixBuf[mixBufPage + 1][j] = (byte) mixOut[1][j];
                }
                mixBufReadPos = 0;
                mixBufWritePos = mixBufOffset;
                for (int i = 0; i < chanMax; i++) {
                    int echoDelay = Math.min(chan[i].echo & 0x0f, mixBufs - 1);
                    if (echoDelay != 0) {
                        echoDelay = (echoDelay * 2 - ((chan[i].echo & 0x10) != 0 ? 0 : 1)) & 0xff;
                        int echoPage = (mixBufPage + mixBufs * 2 - echoDelay) % (mixBufs * 2);
                        stAddress[i] = (0x03000800L + echoPage * 1024L) << 32;
                        stLoopStart[i] = -echoDelay;
                        stLoopEnd[i] = -echoDelay;
                    }
                }
                updTimer -= updCycles;
                float hz = (float) parent.divider;
                float updCyclesNew = hz >= 1 ? 16777216f / hz : 1;
                while (true) {
                    updCycles = (int) Math.floor(updCyclesNew);
                    if (updCycles >= 65536 * 256) {
                        updCycles &= ~1024;
                    } else if (updCycles >= 65536 * 64) {
                        updCycles &= ~256;
                    } else if (updCycles >= 65536) {
                        updCycles &= ~64;
                    }
                    int bufSize = (updCycles / sampCycles + 3) & ~3;
                    if (bufSize < 1024 || updCyclesNew < 1) break;
                    updCyclesNew /= 2;
                }
            }
            updTimer += 1 << dacDepth;
            sampTimer += 1 << dacDepth;
        }
        for (int i = 0; i < chanMax; i++) {
            int r = i * 16;
            regPool[r] = (int) (stAddress[i] & 0xffff);
            regPool[r + 1] = (int) ((stAddress[i] >>> 16) & 0xffff);
            regPool[r + 2] = (int) ((stAddress[i] >>> 32) & 0xffff);
            regPool[r + 3] = (int) ((stAddress[i] >>> 48) & 0xffff);
            regPool[r + 10] = stLoopEnd[i] & 0xffff;
            regPool[r + 11] = (stLoopEnd[i] >>> 16) & 0xffff;
            regPool[r + 12] = stLoopStart[i] & 0xffff;
            regPool[r + 13] = (stLoopStart[i] >>> 16) & 0xffff;
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < chanMax; i++) {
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
            if (c.useWave && c.std.wave.had) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    c.ws.changeWave1(c.wave);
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
            if (c.std.ex1.had) {
                if (c.invertL != ((c.std.ex1.val & 16) != 0)) {
                    c.invertL = (c.std.ex1.val & 2) != 0;
                    c.volChangedL = true;
                }
                if (c.invertR != ((c.std.ex1.val & 8) != 0)) {
                    c.invertR = (c.std.ex1.val & 1) != 0;
                    c.volChangedR = true;
                }
            }
            if (c.setPos) {
                c.keyOn = true;
                c.setPos = false;
            } else {
                c.audPos = 0;
            }
            if (c.useWave && c.active) {
                if (c.ws.tick()) updateWave(i);
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                DivSample s = parent.getSample(c.sample);
                c.freq = c.calcFreq();
                if (c.keyOn) {
                    int start, end, loop;
                    if ((c.echo & 0xf) != 0) {
                        if (c.freq > CHIP_FREQBASE) c.freq = CHIP_FREQBASE;
                        start = loop = 0x08000000;
                        end = 0x08000001;
                    } else if (c.useWave) {
                        start = (i * 256) | 0x02000000;
                        end = start + c.wtLen;
                        loop = start;
                    } else {
                        int maxPos = 33554432;
                        start = c.sample >= 0 ? sampleOff[c.sample] : 0;
                        if (s.isLoopable()) {
                            end = Math.min(start + Math.max(s.loopEnd, 1), maxPos);
                            loop = start + s.loopStart;
                        } else {
                            end = Math.min(start + s.length8() + 16, maxPos);
                            loop = Math.min(start + s.length8(), maxPos);
                        }
                        if (c.audPos > 0) start = start + Math.min(c.audPos, end);
                        start |= 0x08000000;
                        end |= 0x08000000;
                        loop |= 0x08000000;
                    }
                    reg(2 + i * 16, start & 0xffff);
                    reg(3 + i * 16, start >>> 16);
                    reg(10 + i * 16, end & 0xffff);
                    reg(11 + i * 16, end >>> 16);
                    reg(12 + i * 16, loop & 0xffff);
                    reg(13 + i * 16, loop >>> 16);
                    if (!c.std.vol.had) c.outVol = c.vol;
                    c.volChangedL = true;
                    c.volChangedR = true;
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    c.volChangedL = true;
                    c.volChangedR = true;
                    c.keyOff = false;
                }
                if (c.freqChanged) {
                    reg(8 + i * 16, c.freq & 0xffff);
                    reg(9 + i * 16, c.freq >>> 16);
                    c.freqChanged = false;
                }
            }
            if (c.volChangedL) {
                int out = c.outVol * c.chPanL;
                if ((c.echo & 0xf) == 0) out = (out * volScale) >> 16;
                else out = out >> 1;
                if (c.invertL) out = -out;
                reg(14 + i * 16, (isMuted[i] || !c.active) ? 0 : out);
                c.volChangedL = false;
            }
            if (c.volChangedR) {
                int out = c.outVol * c.chPanR;
                if ((c.echo & 0xf) == 0) out = (out * volScale) >> 16;
                else out = out >> 1;
                if (c.invertR) out = -out;
                reg(15 + i * 16, (isMuted[i] || !c.active) ? 0 : out);
                c.volChangedR = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                int value = c.value;
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 255;
                ch.macroPanMul = ins.type == DivInstrument.INS_AMIGA ? 127 : 255;
                if (ins.amiga.useWave) {
                    ch.useWave = true;
                    ch.pitchTable = samplePitchTable.get(-1);
                    ch.wtLen = ins.amiga.waveLen + 1;
                    if (ch.insChanged) {
                        if (ch.wave < 0) ch.wave = 0;
                        ch.ws.setWidth(ch.wtLen);
                        ch.ws.changeWave1(ch.wave);
                    }
                    ch.ws.init(ins, ch.wtLen, 255, ch.insChanged);
                } else {
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        value = ins.amiga.getFreq(value);
                    }
                    ch.useWave = false;
                }
                if (ch.useWave || ch.sample < 0 || ch.sample >= parent.song.sample.size()) ch.sample = -1;
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) ch.outVol = ch.vol;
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
                if (ch.ins != c.value || c.value2 == 1) ch.ins = c.value;
                break;
            case VOLUME:
                ch.vol = c.value;
                if (!ch.std.vol.has) ch.outVol = c.value;
                ch.volChangedL = true;
                ch.volChangedR = true;
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) return ch.vol;
                return ch.outVol;
            case SNES_INVERT:
                ch.invertL = (c.value >> 4) != 0;
                ch.invertR = (c.value & 15) != 0;
                ch.volChangedL = true;
                ch.volChangedR = true;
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
            case WAVE:
                if (!ch.useWave) break;
                ch.wave = c.value;
                ch.ws.changeWave1(ch.wave);
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2);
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
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val - 12 : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_AMIGA));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                ch.audPos = c.value;
                ch.setPos = true;
                break;
            case MINMOD_ECHO:
                ch.echo = c.value & 0xff;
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

    private void updateWave(int ch) {
        int addr = ch * 256;
        for (int i = 0; i < chan[ch].wtLen && addr + i < wtMem.length; i++) {
            wtMem[addr + i] = (byte) (chan[ch].ws.output[i] - 128);
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        chan[ch].volChangedL = true;
        chan[ch].volChangedR = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < chanMax; i++) {
            chan[i].insChanged = true;
            chan[i].volChangedL = true;
            chan[i].volChangedR = true;
            chan[i].sample = -1;
            chan[i].active = false;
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
        resetMixer();
        Arrays.fill(regPool, 0);
        Arrays.fill(wtMem, (byte) 0);
        for (int i = 0; i < 16; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent);
            chan[i].ws.init(null, 32, 255);
        }
    }

    private void resetMixer() {
        sampTimer = sampCycles;
        updTimer = 0;
        updCycles = 0;
        mixBufReadPos = 0;
        mixBufWritePos = 0;
        mixBufPage = 0;
        mixBufOffset = 0;
        sampL = 0;
        sampR = 0;
        for (byte[] b : mixBuf) Arrays.fill(b, (byte) 0);
        for (int[] o : chanOut) Arrays.fill(o, 0);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 16; i++) if (chan[i].ins == ins) chan[i].insChanged = true;
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 16; i++) {
            if (chan[i].useWave && chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 16; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE, 0xfffffff, false, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfffffff;
    }

    @Override
    public void poke(int addr, int val) {
        reg(addr, val);
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? 33554432 : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        int maxPos = 33554432;
        Arrays.fill(sampleOff, 0);
        Arrays.fill(sampleLoaded, false);
        int total = 1;
        for (DivSample s : parent.song.sample) total += (s.data8() == null ? 0 : s.length8()) + 16;
        sampleMem = new byte[Math.min(maxPos, total)];
        int memPos = 1;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            byte[] d8 = s.data8();
            int length = d8 == null ? 0 : s.length8();
            int actualLength = Math.min(maxPos - memPos, length);
            if (actualLength > 0) {
                sampleOff[i] = memPos;
                System.arraycopy(d8, 0, sampleMem, memPos, Math.min(actualLength, d8.length));
                memPos += actualLength;
                if (!s.isLoopable()) memPos += Math.min(maxPos - memPos, 16);
            }
            if (actualLength < length) break;
            sampleLoaded[i] = true;
        }
    }

    @Override
    public void setFlags(DivConfig flags) {
        volScale = flags.getInt("volScale", 4096);
        mixBufs = Math.clamp(flags.getInt("mixBufs", 15), 1, 15);
        dacDepth = flags.getInt("dacDepth", 9);
        chanMax = Math.clamp(flags.getInt("channels", 16), 1, 16);
        rate = 16777216 >> dacDepth;
        sampCycles = 16777216 / flags.getInt("sampRate", 21845);
        chipClock = 16777216 / sampCycles;
        resetMixer();
        notifyPitchTable(-1);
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
        setFlags(flags);
        reset();
        return 16;
    }
}
