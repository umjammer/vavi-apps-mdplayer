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
 * Yamaha YMZ280B PCMD8 (port of platform/ymz280b.cpp, register dump only).
 */
public class PlatformYMZ280B extends DivDispatch {

    private static final int CHIP_FREQBASE = 25165824;
    private static final int MEM_CAPACITY = 16777216;

    static class Channel extends SharedChannel {
        int audPos;
        int sample = -1;
        int panning = 8;
        boolean setPos, isNewYMZ;
        int macroVolMul = 64;

        Channel(boolean linear) {
            super(255, linear);
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private byte[] sampleMem;
    private int sampleMemLen;
    private final int[] sampleOff = new int[32768];
    private int chipType = 280;

    public void setChipModel(int type) {
        chipType = type;
    }

    private void writeOutVol(int ch) {
        rWrite(0x02 + ch * 4, isMuted[ch] ? 0 : chan[ch].outVol & 0xff);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = ((c.vol & 0xff) * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul;
                writeOutVol(i);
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
                if (c.isNewYMZ) {
                    c.panning = 8 + c.std.panL.val;
                } else {
                    c.panning = Math.min((c.std.panL.val * 15 / 16 + 15) / 2 + 1, 15);
                }
                rWrite(0x03 + i * 4, c.panning & 0xff);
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
                DivSample s = parent.getSample(c.sample);
                int ctrl = switch (s.depth) {
                    case DivSample.DEPTH_YMZ_ADPCM -> 0x20;
                    case DivSample.DEPTH_8BIT -> 0x40;
                    case DivSample.DEPTH_16BIT -> 0x60;
                    default -> 0;
                };
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq--;
                    c.freq = Math.clamp(c.freq, 0, 511);
                    // ADPCM has half the range
                    if (s.depth == DivSample.DEPTH_YMZ_ADPCM && c.freq > 255) c.freq = 255;
                }
                ctrl = (ctrl | (c.active ? 0x80 : 0) | (s.isLoopable() ? 0x10 : 0) | (c.freq >> 8)) & 0xff;
                if (c.keyOn) {
                    int start = 0;
                    int loopStart = 0;
                    int loopEnd = 0;
                    int end = 0;
                    if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                        start = sampleOff[c.sample];
                        end = Math.min(start + s.getCurBufLen(), MEM_CAPACITY - 1);
                    }
                    if (s.isLoopable()) {
                        switch (s.depth) {
                            case DivSample.DEPTH_YMZ_ADPCM -> {
                                loopStart = start + s.loopStart / 2;
                                loopEnd = start + s.loopEnd / 2;
                            }
                            case DivSample.DEPTH_8BIT -> {
                                loopStart = start + s.loopStart;
                                loopEnd = start + s.loopEnd;
                            }
                            case DivSample.DEPTH_16BIT -> {
                                loopStart = start + s.loopStart * 2;
                                loopEnd = start + s.loopEnd * 2;
                            }
                            default -> {
                            }
                        }
                        loopEnd = Math.min(loopEnd, end);
                        loopStart = Math.min(loopStart, loopEnd);
                    }
                    if (c.audPos > 0) {
                        switch (s.depth) {
                            case DivSample.DEPTH_YMZ_ADPCM -> start += c.audPos / 2;
                            case DivSample.DEPTH_8BIT -> start += c.audPos;
                            case DivSample.DEPTH_16BIT -> start += c.audPos * 2;
                            default -> {
                            }
                        }
                        start = Math.min(start, end);
                    }
                    rWrite(0x01 + i * 4, ctrl & ~0x80); // force keyoff first
                    rWrite(0x20 + i * 4, (start >> 16) & 0xff);
                    rWrite(0x21 + i * 4, (loopStart >> 16) & 0xff);
                    rWrite(0x22 + i * 4, (loopEnd >> 16) & 0xff);
                    rWrite(0x23 + i * 4, (end >> 16) & 0xff);
                    rWrite(0x40 + i * 4, (start >> 8) & 0xff);
                    rWrite(0x41 + i * 4, (loopStart >> 8) & 0xff);
                    rWrite(0x42 + i * 4, (loopEnd >> 8) & 0xff);
                    rWrite(0x43 + i * 4, (end >> 8) & 0xff);
                    rWrite(0x60 + i * 4, start & 0xff);
                    rWrite(0x61 + i * 4, loopStart & 0xff);
                    rWrite(0x62 + i * 4, loopEnd & 0xff);
                    rWrite(0x63 + i * 4, end & 0xff);
                    if (!c.std.vol.had) {
                        c.outVol = c.vol;
                        writeOutVol(i);
                    }
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    c.keyOff = false;
                }
                if (c.freqChanged) {
                    rWrite(i * 4, c.freq & 0xff);
                    c.freqChanged = false;
                }
                rWrite(0x01 + i * 4, ctrl);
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
                ch.isNewYMZ = ins.type == DivInstrument.INS_YMZ280B;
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
                        writeOutVol(c.chan);
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) {
                    return ch.vol;
                }
                return ch.outVol;
            case PANNING:
                ch.panning = Math.min(DivEngine.convertPanSplitToLinearLR(c.value, c.value2, 15) + 1, 15);
                rWrite(0x03 + c.chan * 4, ch.panning);
                break;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2 + ch.sampleNoteDelta);
                boolean return2 = false;
                int multiplier = parent.song.compatFlags.linearPitch != 0 ? 1 : 256;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += c.value * multiplier;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= c.value * multiplier;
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
        writeOutVol(ch);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 8; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].sample = -1;
            rWrite(0x03 + i * 4, chan[i].panning & 0xff);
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
        for (int i = 0; i < 8; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void reset() {
        rWrite(0xff, 0x80); // enable keyon
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 8; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            rWrite(0x02 + i * 4, 255);
            rWrite(0x03 + i * 4, 8);
        }
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE / 256.0, 0x200, false, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x1ff;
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
        return index == 0 ? MEM_CAPACITY : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        sampleMem = new byte[MEM_CAPACITY];
        Arrays.fill(sampleOff, 0);
        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            int length = s.getCurBufLen();
            byte[] src = s.getCurBuf();
            int actualLength = Math.min(MEM_CAPACITY - memPos, length);
            if (actualLength > 0) {
                if (s.depth == DivSample.DEPTH_16BIT) {
                    // big endian in the chip
                    for (int k = 0; k < actualLength; k++) {
                        int sk = k ^ 1;
                        sampleMem[memPos + k] = sk < src.length ? src[sk] : 0;
                    }
                } else {
                    System.arraycopy(src, 0, sampleMem, memPos, Math.min(actualLength, src.length));
                }
                sampleOff[i] = memPos;
                memPos += length;
            }
            if (actualLength < length) {
                break;
            }
        }
        sampleMemLen = memPos;
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (chipType == 759) {
            rate = 32000;
            chipClock = rate * 384;
        } else {
            chipClock = switch (flags.getInt("clockSel", 0)) {
                case 0x01 -> (int) (COLOR_NTSC * 4.0);
                case 0x02 -> (int) (COLOR_PAL * 16.0 / 5.0);
                case 0x03 -> 16000000;
                case 0x04 -> (int) (50000000.0 / 3.0);
                case 0x05 -> 14000000;
                default -> 16934400;
            };
            checkCustomClock(flags);
            rate = chipClock / 384;
        }
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 8; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        sampleMem = new byte[MEM_CAPACITY];
        sampleMemLen = 0;
        setFlags(flags);
        reset();
        return 8;
    }
}
