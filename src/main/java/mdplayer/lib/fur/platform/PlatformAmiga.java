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
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.DivPitchTableManager;
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Commodore Amiga, Paula (port of platform/amiga.cpp, register dump only).
 * <p>
 * the dump is the custom registers ({@code $DFF000 + reg}, 16 bit values) the way furnace queues
 * them for its own Paula, and the chip ram: the waves and the samples ({@link #getSampleMem}), then
 * the bytes of a wave as it changes, as writes to {@code RAM | address}.
 * <p>
 * furnace's own Paula takes the start of a sample when DMA goes on and lets the dispatch write the
 * location of the loop right after; a real Paula loads its pointer from AUDxLC only at the channel's
 * first DMA slot, a line later, and would start at the loop. so the loop goes out to pseudo
 * registers ({@link #LOOP}), which the player writes to AUDxLC/AUDxLEN when the channel has taken
 * its start, as a replayer does from the audio interrupt. furnace's interrupt handler is not dumped:
 * it only switches off a sample that does not loop, which the silent word at $400 does as well.
 * <p>
 * the other pseudo registers: {@link #FILTER} (the LED filter, effect 10xx), {@link #MODEL} (0 A500,
 * 1 A1200), {@link #STEREO_SEP}.
 */
public class PlatformAmiga extends DivDispatch {

    private static final int AMIGA_DIVIDER = 8;
    private static final int CHIP_DIVIDER = 16;

    /** a dumped write at or above this is a byte of chip ram */
    public static final int RAM = 0x40000000;
    /** pseudo register: the LED filter, bit 0 */
    public static final int FILTER = 0x300;
    /** pseudo register: the model, 0 A500, 1 A1200 */
    public static final int MODEL = 0x302;
    /** pseudo register: the stereo separation, 0..127 */
    public static final int STEREO_SEP = 0x304;
    /** pseudo registers: the next block's AUDxLCH, AUDxLCL, AUDxLEN, at {@code LOOP + x * 16 + 0, 2, 4} */
    public static final int LOOP = 0x310;

    static class Channel extends SharedChannel {
        int audLen, irLocL, irLocH, irLen = 2;
        int audPos;
        int sample = -1, wave = -1;
        boolean useWave, setPos, useV, useP, writeVol = true, updateWave = true;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(64, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private boolean updateADKCon;
    private int amigaModel, stereoSep, chipMem;

    private final int[] sampleOff = new int[32768];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final DivPitchTable wavePitchTable = new DivPitchTable();

    private final byte[] sampleMem = new byte[1 << 21];
    private int sampleMemLen;

    private void chWrite(int c, int a, int v) {
        rWriteWide((c << 4) + 0xa0 + a, v & 0xffff);
    }

    private void updateWave(int ch) {
        for (int i = 0; i < Math.min(256, chan[ch].audLen << 1); i++) {
            int a = (ch << 8) | i;
            sampleMem[a] = (byte) (chan[ch].ws.output[i] ^ 0x80);
            rWrite(RAM | a, sampleMem[a]);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = ((c.vol % 65) * Math.min(64, c.std.vol.val)) >> 6;
                c.writeVol = true;
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                c.freqChanged = true;
            }
            if (c.useWave && c.std.wave.had) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    c.ws.changeWave1(c.wave);
                    c.updateWave = true;
                }
            }
            if (c.useWave && c.active) {
                if (c.ws.tick()) {
                    c.updateWave = true;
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
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.keyOn = true;
                }
            }
        }

        int dmaOff = 0;
        int dmaOn = 0;
        for (int i = 0; i < 4; i++) {
            if (chan[i].keyOn || chan[i].keyOff) {
                chWrite(i, 6, 1);
                dmaOff |= 1 << i;
            }
        }

        if (dmaOff != 0) rWriteWide(0x96, dmaOff);

        for (int i = 0; i < 4; i++) {
            if (chan[i].updateWave) {
                chan[i].updateWave = false;
                updateWave(i);
            }
        }

        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq > 4095) c.freq = 4095;
                    if (c.freq < 0) c.freq = 0;
                }

                chWrite(i, 6, c.freq & 0xfff);

                if (c.keyOn) {
                    if (c.useWave) {
                        rWriteWide(0x9a, 128 << i);
                        chWrite(i, 0, 0);
                        chWrite(i, 2, i << 8);
                        chWrite(i, 4, c.audLen);
                        dmaOn |= 1 << i;
                    } else {
                        if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                            DivSample s = parent.getSample(c.sample);
                            int start = c.audPos & ~1;
                            int loopEnd8 = s.getLoopEndPosition(DivSample.DEPTH_8BIT);
                            if (start > loopEnd8) start = loopEnd8;
                            int len = loopEnd8 - start;
                            if (len < 0) len = 0;
                            if (len > 131070) len = 131070;
                            len >>= 1;

                            start += sampleOff[c.sample];

                            if (len < 1) {
                                chWrite(i, 0, 0);
                                chWrite(i, 2, 0x400);
                                chWrite(i, 4, 1);
                            } else {
                                chWrite(i, 0, start >> 16);
                                chWrite(i, 2, start);
                                chWrite(i, 4, len);
                            }

                            dmaOn |= 1 << i;
                            if (s.isLoopable()) {
                                int loopPos = (sampleOff[c.sample] + s.getLoopStartPosition(DivSample.DEPTH_8BIT)) & ~1;
                                int loopLen = (loopEnd8 - s.getLoopStartPosition(DivSample.DEPTH_8BIT)) >> 1;
                                c.irLocH = loopPos >> 16;
                                c.irLocL = loopPos & 0xffff;
                                c.irLen = Math.min(65535, loopLen);
                            } else {
                                c.irLocH = 0;
                                c.irLocL = 0x400;
                                c.irLen = 1;
                            }
                            rWriteWide(0x9a, 0x8000 | (128 << i));
                        } else {
                            chWrite(i, 0, 0);
                            chWrite(i, 2, 0x400);
                            chWrite(i, 4, 1);
                        }
                    }
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }

        if (dmaOn != 0) rWriteWide(0x96, 0x8000 | dmaOn);

        for (int i = 0; i < 4; i++) {
            if ((dmaOn & (1 << i)) != 0 && !chan[i].useWave) {
                // the latched loc/len: furnace writes AUDxLC/LEN here, see the class comment
                rWriteWide(LOOP + i * 16, chan[i].irLocH);
                rWriteWide(LOOP + i * 16 + 2, chan[i].irLocL);
                rWriteWide(LOOP + i * 16 + 4, chan[i].irLen);
            }
        }

        for (int i = 0; i < 4; i++) {
            if (chan[i].writeVol) {
                chan[i].writeVol = false;
                chWrite(i, 8, isMuted[i] ? 0 : chan[i].outVol);
            }
        }

        if (updateADKCon) {
            updateADKCon = false;
            rWriteWide(0x9e, 0xff);
            rWriteWide(0x9e, 0x8000
                    | (chan[0].useV ? 1 : 0) | (chan[1].useV ? 2 : 0) | (chan[2].useV ? 4 : 0) | (chan[3].useV ? 8 : 0)
                    | (chan[0].useP ? 16 : 0) | (chan[1].useP ? 32 : 0) | (chan[2].useP ? 64 : 0) | (chan[3].useP ? 128 : 0));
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
                    if (!ch.useWave) ch.updateWave = true;
                    ch.useWave = true;
                    ch.audLen = (ins.amiga.waveLen + 1) >> 1;
                    if (ch.insChanged) {
                        if (ch.wave < 0) {
                            ch.wave = 0;
                            ch.ws.setWidth(ch.audLen << 1);
                            ch.ws.changeWave1(ch.wave);
                            ch.updateWave = true;
                        }
                    }
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                    ch.pitchTable = wavePitchTable;
                } else {
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    }
                    ch.useWave = false;
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                }
                if (ch.useWave || ch.sample < 0 || ch.sample >= parent.song.sample.size()) {
                    ch.sample = -1;
                }
                if (ch.setPos) {
                    ch.setPos = false;
                } else {
                    ch.audPos = 0;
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
                    ch.writeVol = true;
                }
                if (ch.useWave) {
                    ch.ws.init(ins, ch.audLen << 1, 255, ch.insChanged);
                    ch.updateWave = true;
                }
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
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        ch.writeVol = true;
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
            case WAVE:
                if (!ch.useWave) break;
                ch.wave = c.value;
                ch.keyOn = true;
                ch.ws.changeWave1(ch.wave);
                ch.updateWave = true;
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
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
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
                if (ch.useWave) break;
                ch.audPos = c.value;
                if (ch.active) ch.keyOn = true;
                ch.setPos = true;
                break;
            case AMIGA_FILTER:
                rWriteWide(FILTER, c.value != 0 ? 1 : 0);
                break;
            case AMIGA_AM:
                ch.useV = c.value != 0;
                updateADKCon = true;
                break;
            case AMIGA_PM:
                ch.useP = c.value != 0;
                updateADKCon = true;
                break;
            case GET_VOLMAX:
                return 64;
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
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].writeVol = true;
            if (!chan[i].useWave) {
                rWriteWide(0x96, 1 << i);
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
    public void reset() {
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = wavePitchTable; // default
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent);
            chan[i].ws.init(null, 32, 255);
        }
        updateADKCon = true;
        rWriteWide(MODEL, amigaModel);
        rWriteWide(STEREO_SEP, stereoSep);
        rWriteWide(FILTER, 0);
        // enable DMA
        rWriteWide(0x96, 0x8200);
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 4; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 4; i++) {
            if (chan[i].useWave && chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                chan[i].updateWave = true;
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_DIVIDER, 0xfff, true, linear, sample);
        if (sample == -1) {
            wavePitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0xfff, true, linear);
        }
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfff;
    }

    @Override
    public void poke(int addr, int val) {
        rWriteWide(addr, val);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? sampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? 1 << chipMem : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        Arrays.fill(sampleMem, (byte) 0);
        Arrays.fill(sampleOff, 0);

        // first 1024 bytes reserved for wavetable, the next 2 bytes for end of sample
        int memPos = 1026;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            if (memPos >= getSampleMemCapacity(0)) {
                break;
            }
            int length = s.getLoopEndPosition(DivSample.DEPTH_8BIT);
            int actualLength = Math.min(getSampleMemCapacity(0) - memPos, length);
            byte[] data8 = s.data8();
            if (actualLength > 0 && data8 != null) {
                sampleOff[i] = memPos;
                System.arraycopy(data8, 0, sampleMem, memPos, Math.min(actualLength, data8.length));
                memPos += actualLength;
            }
            // align memPos to short
            if ((memPos & 1) != 0) memPos++;
        }
        sampleMemLen = memPos;
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = (int) (COLOR_PAL * 4.0 / 5.0);
        } else {
            chipClock = (int) COLOR_NTSC;
        }
        checkCustomClock(flags);
        rate = chipClock;
        stereoSep = flags.getInt("stereoSep", 0) & 127;
        amigaModel = flags.getInt("chipType", 0);
        chipMem = Math.clamp(flags.getInt("chipMem", 21), 18, 21);
        notifyPitchTable(-1);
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
        setFlags(flags);
        reset();
        return 6;
    }
}
