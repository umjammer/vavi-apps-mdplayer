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
 * Game Boy Advance, its two DMA sound channels (port of platform/gbadma.cpp). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformGBADMA extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;
    private static final int[] PRESCALER_VALUES = {0, 6, 8, 10};

    static class Channel extends SharedChannel {
        int audLen, audDat, audPos, audSub, dmaCount, sample = -1, wave = -1, pan = 3, envVol = 2;
        boolean useWave, setPos;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(2, linear);
        }
    }

    private final Channel[] chan = new Channel[2];
    private final boolean[] isMuted = new boolean[2];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final int[] sampleOff = new int[32768];
    private final boolean[] sampleLoaded = new boolean[32768];
    private byte[] sampleMem = new byte[0];
    private final byte[] wtMem = new byte[256 * 2];
    private int outDepth;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        int[] outL = {0, 0}, outR = {0, 0};
        for (int h = 0; h < len; h++) {
            for (int i = 0; i < 2; i++) {
                Channel c = chan[i];
                boolean newSamp = h == 0;
                c.audDat = 0;
                if (c.active && (c.useWave || (c.sample >= 0 && c.sample < parent.song.sample.size()))) {
                    c.audSub += 1 << outDepth;
                    if (c.useWave) {
                        if (c.audPos < c.audLen) c.audDat = wtMem[i * 256 + c.audPos];
                        newSamp = true;
                        if (c.audSub >= c.freq) {
                            int posInc = c.audSub / c.freq;
                            c.audSub -= c.freq * posInc;
                            c.audPos += posInc;
                            c.dmaCount += posInc;
                            if (c.dmaCount >= 16 && c.audPos >= c.audLen) c.audPos %= c.audLen;
                            c.dmaCount &= 15;
                        }
                    } else if (sampleLoaded[c.sample]) {
                        DivSample s = parent.getSample(c.sample);
                        if (s.samples > 0) {
                            if (c.audPos >= 0) {
                                int pos = (sampleOff[c.sample] + c.audPos) & 0x01ffffff;
                                c.audDat = pos < sampleMem.length ? sampleMem[pos] : 0;
                            }
                            newSamp = true;
                            if (c.audSub >= c.freq) {
                                int posInc = c.audSub / c.freq;
                                c.audSub -= c.freq * posInc;
                                c.audPos += posInc;
                                c.dmaCount += posInc;
                                if (s.isLoopable()) {
                                    if (c.dmaCount >= 16 && c.audPos >= s.loopEnd) {
                                        int loopStart = s.loopStart & ~3;
                                        int loopPos = c.audPos - loopStart;
                                        c.audPos = (loopPos % (s.loopEnd - s.loopStart)) + loopStart;
                                    }
                                } else if (c.audPos >= s.samples) {
                                    c.sample = -1;
                                }
                                c.dmaCount &= 15;
                            }
                        } else {
                            c.sample = -1;
                            c.audSub = 0;
                            c.audPos = 0;
                        }
                    }
                }
                if (!isMuted[i] && newSamp) {
                    int out = (c.audDat * (c.vol * c.envVol / 2)) << 1;
                    outL[i] = (c.pan & 2) != 0 ? out : 0;
                    outR[i] = (c.pan & 1) != 0 ? out : 0;
                }
            }
            int l = outL[0] + outL[1];
            int r = outR[0] + outR[1];
            l = (l >> (10 - outDepth)) << (16 - outDepth);
            r = (r >> (10 - outDepth)) << (16 - outDepth);
            buf[0][h] = (short) Math.clamp(l, -32768, 32767);
            buf[1][h] = (short) Math.clamp(r, -32768, 32767);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 2; i++) {
            Channel c = chan[i];
            DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_AMIGA);
            c.std.next();
            if (c.std.vol.had) {
                c.envVol = c.std.vol.val;
                if (ins.type == DivInstrument.INS_AMIGA) c.envVol /= 32;
                else if (c.envVol > 2) c.envVol = 2;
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
                    if (!c.keyOff) c.keyOn = true;
                }
            }
            if (c.useWave && c.active) {
                if (c.ws.tick()) updateWave(i);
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
            if (ins.type == DivInstrument.INS_AMIGA) {
                if (chan[0].std.panL.had) chan[0].pan = (chan[0].pan & ~2) | (chan[0].std.panL.val > 0 ? 2 : 0);
                if (chan[0].std.panR.had) chan[0].pan = (chan[0].pan & ~1) | (chan[0].std.panR.val > 0 ? 1 : 0);
            } else {
                if (c.std.panL.had) c.pan = c.std.panL.val & 3;
            }
            if (c.std.phaseReset.had && c.std.phaseReset.val == 1) c.audPos = 0;
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (c.rawFreq) {
                    c.freq = (c.freq & 0xffff) << PRESCALER_VALUES[(c.freq >> 16) & 3];
                    if (c.freq < 1) c.freq = 1;
                } else {
                    if (c.freq < 65536) {
                        if (c.freq < 1) c.freq = 1;
                    } else if (c.freq < 65536 * 64) {
                        c.freq &= ~63;
                    } else if (c.freq < 65536 * 256) {
                        c.freq &= ~255;
                    } else {
                        c.freq &= ~1024;
                        if (c.freq > 65536 * 1024) c.freq = 65536 * 1024;
                    }
                }
                if (c.keyOn) {
                    if (!c.std.vol.had) c.envVol = 2;
                    c.keyOn = false;
                }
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
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                int value = c.value;
                if (ins.amiga.useWave) {
                    ch.useWave = true;
                    ch.pitchTable = samplePitchTable.get(-1);
                    ch.audLen = ins.amiga.waveLen + 1;
                    if (ch.insChanged) {
                        if (ch.wave < 0) {
                            ch.wave = 0;
                            ch.ws.setWidth(ch.audLen);
                            ch.ws.changeWave1(ch.wave);
                        }
                    }
                } else {
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        value = ins.amiga.getFreq(value);
                    }
                    ch.useWave = false;
                }
                if (value != NOTE_NULL) ch.baseFreq = ch.calcBaseFreq(value);
                if (ch.useWave || ch.sample < 0 || ch.sample >= parent.song.sample.size()) ch.sample = -1;
                if (ch.setPos) ch.setPos = false;
                else ch.audPos = 0;
                ch.audSub = 0;
                ch.audDat = 0;
                ch.dmaCount = 0;
                if (value != NOTE_NULL) {
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) ch.envVol = 2;
                if (ch.useWave) ch.ws.init(ins, ch.audLen, 255, ch.insChanged);
                ch.insChanged = false;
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
                    ch.insChanged = true;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = Math.min(c.value, 2);
                    if (!ch.std.vol.has) ch.envVol = 2;
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PANNING:
                ch.pan = (c.value > 0 ? 2 : 0) | (c.value2 > 0 ? 1 : 0);
                break;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                if (!ch.useWave) break;
                ch.wave = c.value;
                ch.keyOn = true;
                ch.ws.changeWave1(ch.wave);
                break;
            case NOTE_PORTA: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                ch.sample = ins.amiga.getSample(c.value2);
                ch.pitchTable = samplePitchTable.get(ch.sample);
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
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_AMIGA));
                }
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                if (ch.useWave) break;
                ch.audPos = c.value;
                ch.setPos = true;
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

    private void updateWave(int ch) {
        int addr = ch * 256;
        for (int i = 0; i < chan[ch].audLen; i++) {
            if (addr + i >= 512) break;
            wtMem[addr + i] = (byte) (chan[ch].ws.output[i] - 128);
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 2; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].audPos = 0;
            chan[i].sample = -1;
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
        Arrays.fill(wtMem, (byte) 0);
        for (int i = 0; i < 2; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent);
            chan[i].ws.init(null, 32, 255);
            chan[i].audDat = 0;
        }
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 2; i++) if (chan[i].ins == ins) chan[i].insChanged = true;
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_DIVIDER, 0x3ffffff, true, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3ffff;
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 2; i++) {
            if (chan[i].useWave && chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 2; i++) chan[i].std.notifyInsDeletion(ins);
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
        int total = 0;
        for (DivSample s : parent.song.sample) total += ((s.data8() == null ? 0 : s.length8()) + 15) & ~15;
        sampleMem = new byte[Math.min(maxPos, total + 16)];
        int memPos = 0;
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
            }
            if (actualLength < length) break;
            sampleLoaded[i] = true;
            memPos = (memPos + 15) & ~15;
        }
    }

    @Override
    public void setFlags(DivConfig flags) {
        outDepth = flags.getInt("dacDepth", 9);
        chipClock = 1 << 24;
        checkCustomClock(flags);
        rate = chipClock >> outDepth;
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 2; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 2;
    }
}
