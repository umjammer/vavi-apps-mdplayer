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

import java.util.ArrayDeque;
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
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.nds.NdsSound;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Nintendo DS (port of platform/nds.cpp, its ORIG_NDS_CORE build). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformNDS extends DivDispatch {

    private static final int CHIP_DIVIDER = 32;
    private static final int NDS_CORE_QUALITY = 64;

    static class Channel extends SharedChannel {
        int audPos, sample = -1, wave = -1, panning = 64, duty;
        boolean setPos, pcm, busy;
        int macroVolMul = 64;

        Channel(boolean linear) {
            super(127, linear);
        }
    }

    private record QueuedWrite(int addr, int size, int val) {}

    private final Channel[] chan = new Channel[16];
    private final boolean[] isMuted = new boolean[16];
    private boolean isDSi;
    private int globalVolume;
    private final int[] sampleOff = new int[32768];
    private final boolean[] sampleLoaded = new boolean[32768];
    private final ArrayDeque<QueuedWrite> writes = new ArrayDeque<>();
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private byte[] sampleMem = new byte[4];
    private final NdsSound nds = new NdsSound(new NdsSound.Memory() {
        @Override
        public int readByte(int addr) {
            return addr >= 0 && addr < sampleMem.length && addr < sampleMemCapacity() ? sampleMem[addr] & 0xff : 0;
        }

        @Override
        public void writeByte(int addr, int data) {
            if (addr >= 0 && addr < sampleMemCapacity()) {
                if (addr >= sampleMem.length) sampleMem = Arrays.copyOf(sampleMem, Math.min(sampleMemCapacity(), Math.max(addr + 1, sampleMem.length * 2)));
                sampleMem[addr] = (byte) data;
            }
        }
    });

    private int sampleMemCapacity() {
        return isDSi ? 16777216 : 4194304;
    }

    private void rWrite8(int a, int v) {
        if (!skipRegisterWrites) writes.add(new QueuedWrite(a, 1, v & 0xff));
    }

    private void rWrite16(int a, int v) {
        if (!skipRegisterWrites) writes.add(new QueuedWrite(a, 2, v & 0xffff));
    }

    private void rWrite32(int a, int v) {
        if (!skipRegisterWrites) writes.add(new QueuedWrite(a, 4, v));
    }

    private int rRead8(int a) {
        return nds.read8(a);
    }

    @Override
    public boolean hasAcquire() {
        return true;
    }

    @Override
    public boolean hasAcquireDirect() {
        return true;
    }

    @Override
    public void acquireDirect(DeltaSink sink, int len) {
        nds.resetTs(sink::delta);
        while (!writes.isEmpty()) {
            QueuedWrite w = writes.poll();
            if (w.size == 4) nds.write32(w.addr >>> 2, w.val);
            else if (w.size == 2) nds.write16(w.addr >>> 1, w.val);
            else nds.write8(w.addr, w.val);
        }
        nds.tickDirect(sink::delta, len);
    }

    /** furnace's ORIG_NDS_CORE path, unused while {@link #hasAcquireDirect} */
    @Override
    public void acquire(short[][] buf, int len) {
        while (!writes.isEmpty()) {
            QueuedWrite w = writes.poll();
            if (w.size == 4) nds.write32(w.addr >>> 2, w.val);
            else if (w.size == 2) nds.write16(w.addr >>> 1, w.val);
            else nds.write8(w.addr, w.val);
        }
        for (int h = 0; h < len; h++) {
            nds.tick(NDS_CORE_QUALITY);
            int lout = (nds.loutput() - 0x200) << 5;
            int rout = (nds.routput() - 0x200) << 5;
            buf[0][h] = (short) Math.clamp(lout, -32768, 32767);
            buf[1][h] = (short) Math.clamp(rout, -32768, 32767);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 16; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = ((c.vol & 0x7f) * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul;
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
            if (i >= 8 && i < 14) {
                if (c.std.duty.had) {
                    c.duty = c.std.duty.val;
                    if (!c.pcm) rWrite8(0x03 + i * 16, (rRead8(0x03 + i * 16) & 0xe8) | (c.duty & 7));
                }
            }
            if (c.std.panL.had) {
                c.panning = 0x40 + c.std.panL.val;
                rWrite8(0x02 + i * 16, c.panning);
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.audPos = 0;
                    c.setPos = true;
                    if ((rRead8(0x03 + i * 16) & 0x80) == 0) c.busy = true;
                }
            }
            if (c.setPos) {
                c.keyOn = true;
                c.setPos = false;
            } else {
                c.audPos = 0;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                int ctrl;
                if (c.pcm || i < 8) {
                    DivSample s = parent.getSample(c.sample);
                    ctrl = switch (s.depth) {
                        case DivSample.DEPTH_IMA_ADPCM -> 0x40;
                        case DivSample.DEPTH_16BIT -> 0x20;
                        default -> 0x00;
                    };
                    c.freq = c.calcFreq();
                    if (!c.rawFreq) {
                        c.freq = Math.clamp(0x10000 - c.freq, 0, 65535);
                    }
                    if (!c.keyOn && (rRead8(0x03 + i * 16) & 0x80) == 0) c.busy = false;
                    ctrl |= (c.busy ? 0x80 : 0) | (s.isLoopable() ? 0x08 : 0x10);
                    if (c.keyOn) {
                        int start = 0, loopStart, loopEnd, end = 0;
                        if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                            start = sampleOff[c.sample];
                            end = bufLen(s) / 4;
                        }
                        if (c.audPos > 0) {
                            switch (s.depth) {
                                case DivSample.DEPTH_IMA_ADPCM -> { start += c.audPos / 2; end -= c.audPos / 8; }
                                case DivSample.DEPTH_16BIT -> { start += c.audPos * 2; end -= c.audPos / 2; }
                                default -> { start += c.audPos; end -= c.audPos / 4; }
                            }
                        }
                        if (s.isLoopable()) {
                            int div = switch (s.depth) {
                                case DivSample.DEPTH_IMA_ADPCM -> 8;
                                case DivSample.DEPTH_16BIT -> 2;
                                default -> 4;
                            };
                            if (c.audPos > 0) {
                                loopStart = (s.loopStart - c.audPos) / div;
                                loopEnd = (s.loopEnd - s.loopStart) / div;
                                if (Integer.compareUnsigned(c.audPos, s.loopStart) > 0) {
                                    loopStart = 0;
                                    loopEnd -= (c.audPos - s.loopStart) / div;
                                }
                            } else {
                                loopStart = s.loopStart / div;
                                loopEnd = (s.loopEnd - s.loopStart) / div;
                            }
                            loopEnd = Math.clamp(loopEnd, 0, 0x3fffff);
                            loopStart = Math.clamp(loopStart, 0, 0xffff);
                            rWrite16(0x0a + i * 16, loopStart);
                            rWrite32(0x0c + i * 16, loopEnd);
                        } else {
                            end = Math.clamp(end, 0, 0x3fffff);
                            rWrite16(0x0a + i * 16, 0);
                            rWrite32(0x0c + i * 16, end & 0x3fffff);
                        }
                        rWrite8(0x03 + i * 16, ctrl & ~0x80);
                        rWrite32(0x04 + i * 16, start & 0x7fffffc);
                    }
                } else {
                    c.freq = c.calcFreq();
                    if (!c.rawFreq) c.freq = 0x10000 - c.freq;
                    c.freq = Math.clamp(c.freq, 0, 65535);
                    ctrl = (c.active ? 0xe8 : 0) | (c.duty & 7);
                    if (c.keyOff || c.keyOn) rWrite8(0x03 + i * 16, ctrl & ~0x80);
                }
                c.keyOn = false;
                c.keyOff = false;
                if (c.freqChanged) {
                    rWrite16(0x08 + i * 16, c.freq & 0xffff);
                    c.freqChanged = false;
                }
                rWrite8(0x03 + i * 16, ctrl);
            }
        }
    }

    /** furnace's getCurBufLen: bytes of the sample in its own depth */
    private static int bufLen(DivSample s) {
        return switch (s.depth) {
            case DivSample.DEPTH_16BIT -> s.data16 == null ? 0 : s.data16.length * 2;
            case DivSample.DEPTH_IMA_ADPCM -> s.getBuf(DivSample.DEPTH_IMA_ADPCM).length;
            default -> s.data8() == null ? 0 : s.length8();
        };
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_NDS);
                int value = c.value;
                ch.pcm = ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample || c.chan < 8;
                if (ch.pcm || c.chan < 8) {
                    ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 127;
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    }
                    if (ch.sample < 0 || ch.sample >= parent.song.sample.size()) ch.sample = -1;
                } else {
                    ch.macroVolMul = 127;
                    ch.pitchTable = pitchTable;
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.busy = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) ch.outVol = ch.vol;
                break;
            }
            case NOTE_OFF:
                ch.sample = -1;
                ch.active = false;
                ch.busy = false;
                ch.keyOff = true;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) ch.ins = c.value;
                break;
            case ADPCMA_GLOBAL_VOLUME:
                if (globalVolume != (c.value & 0x7f)) {
                    globalVolume = c.value & 0x7f;
                    rWrite32(0x100, 0x8000 | globalVolume);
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
                if (ch.std.vol.has) return ch.vol;
                return ch.outVol;
            case PANNING:
                ch.panning = Math.min(DivEngine.convertPanSplitToLinearLR(c.value, c.value2, 127), 127);
                rWrite8(0x02 + c.chan * 16, ch.panning);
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
            case STD_NOISE_MODE:
                if (c.chan >= 8 && c.chan < 14 && !ch.pcm) {
                    ch.duty = c.value;
                    rWrite8(0x03 + c.chan * 16, (rRead8(0x03 + c.chan * 16) & 0xe8) | (ch.duty & 7));
                }
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val - 12 : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_NDS));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                if (ch.pcm || c.chan < 8) {
                    ch.audPos = c.value;
                    ch.setPos = true;
                }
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

    private void writeOutVol(int ch) {
        rWrite8(ch * 16, isMuted[ch] ? 0 : chan[ch].outVol);
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        writeOutVol(ch);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 16; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].sample = -1;
            rWrite8(0x02 + i * 16, chan[i].panning);
            writeOutVol(i);
        }
        rWrite32(0x100, 0x8000 | globalVolume);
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
        nds.reset();
        writes.clear();
        globalVolume = 0x7f;
        rWrite32(0x100, 0x8000 | globalVolume);
        rWrite32(0x104, 0x200);
        for (int i = 0; i < 16; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            rWrite32(i * 16, isMuted[i] ? 0x400000 : 0x40007f);
        }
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
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 16; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, 8, 0x10000, true, linear);
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_DIVIDER, 0x10000, true, linear, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite8(addr, val);
    }

    @Override
    public float getPostAmp() {
        return 1.0f;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? sampleMemCapacity() : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        Arrays.fill(sampleOff, 0);
        Arrays.fill(sampleLoaded, false);
        int cap = sampleMemCapacity();
        int total = 4;
        for (DivSample s : parent.song.sample) total += bufLen(s) + 4;
        sampleMem = new byte[Math.min(cap, total)];
        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            byte[] src = switch (s.depth) {
                case DivSample.DEPTH_16BIT -> s.getBuf(DivSample.DEPTH_16BIT);
                case DivSample.DEPTH_IMA_ADPCM -> s.getBuf(DivSample.DEPTH_IMA_ADPCM);
                default -> s.data8() == null ? new byte[0] : s.data8();
            };
            int length = Math.min(16777212, Math.min(bufLen(s), src.length));
            int actualLength = Math.min(cap - memPos, length);
            if (actualLength > 0) {
                System.arraycopy(src, 0, sampleMem, memPos, actualLength);
                sampleOff[i] = memPos;
                memPos += actualLength;
            }
            if (actualLength < length) break;
            memPos = (memPos + 3) & ~3;
            sampleLoaded[i] = true;
        }
    }

    @Override
    public void setFlags(DivConfig flags) {
        isDSi = flags.getBool("chipType", false);
        chipClock = 33513982;
        checkCustomClock(flags);
        rate = chipClock / 2; // the default core (acquireDirect); ORIG_NDS_CORE: chipClock / (2 * NDS_CORE_QUALITY)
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
        nds.reset();
        setFlags(flags);
        reset();
        return 16;
    }
}
