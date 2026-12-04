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
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.vgm.VgmExt;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Commander X16 VERA (port of platform/vera.cpp), dumped as {@link VgmExt#VERA}.
 * <p>
 * the PSG writes are furnace's own. the PCM channel differs: furnace feeds the FIFO from
 * {@code acquire()} (and, dumping, writes the whole sample at once for a ZSM). here the samples go
 * out as a data block ({@link #getSampleMem}) and a note tells the chip which sample to feed, with
 * the pseudo registers of {@link VgmExt#VERA}; the chip feeds it as {@code acquire()} does.
 */
public class PlatformVERA extends DivDispatch {

    static class Channel extends SharedChannel {
        int pan;
        // pcm
        int sample = -1, pos;
        boolean depth16, setPos;

        Channel() {
            super(0, true);
        }
    }

    private final Channel[] chan = new Channel[17];
    private final boolean[] isMuted = new boolean[17];
    private final int[] regPool = new int[69];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private int chipType;

    private byte[] sampleMem = new byte[0];
    private int sampleMemLen;
    private int[] sampleOff = new int[0];

    /** rWrite: vera.cpp's ignores skipRegisterWrites */
    private void w(int c, int a, int d) {
        regPool[c * 4 + a] = d & 0xff;
        addWrite(c * 4 + a, d & 0xff);
    }

    private void wLo(int c, int a, int d) {
        w(c, a, (regPool[c * 4 + a] & ~0x3f) | (d & 0x3f));
    }

    private void wHi(int c, int a, int d) {
        w(c, a, (regPool[c * 4 + a] & ~0xc0) | ((d << 6) & 0xc0));
    }

    private void writePCMCtrl(int d) {
        regPool[64] = d & 0xff;
        addWrite(64, d & 0xff);
    }

    private void writePCMRate(int d) {
        regPool[65] = d & 0xff;
        addWrite(65, d & 0xff);
    }

    private void writePCMVol(int d) {
        writePCMCtrl((regPool[64] & ~0x8f) | (d & 15));
    }

    private void writeFeedPos(int pos) {
        for (int i = 0; i < 3; i++) addWrite(VgmExt.VERA_FEED_POS + i, (pos >> (i * 8)) & 0xff);
    }

    private void writeFeedPan() {
        addWrite(VgmExt.VERA_FEED_PAN, chan[16].pan);
    }

    /** what acquire() will feed: the chosen sample, from where it stands */
    private void writeFeed() {
        Channel c = chan[16];
        DivSample s = parent.getSample(c.sample);
        if (c.sample < 0 || s.samples <= 0 || c.sample >= sampleOff.length) {
            addWrite(VgmExt.VERA_FEED_CTRL, 0x80);
            return;
        }
        int[] v = {sampleOff[c.sample], s.samples, Math.max(s.loopStart, 0), s.loopEnd};
        for (int i = 0; i < 16; i++) {
            addWrite(VgmExt.VERA_FEED_SAMPLE + i, (v[i / 4] >> ((i & 3) * 8)) & 0xff);
        }
        addWrite(VgmExt.VERA_FEED_CTRL, (c.depth16 ? 1 : 0) | (s.isLoopable() ? 2 : 0));
    }

    @Override
    public void toggleRegisterDump(boolean enable) {
        super.toggleRegisterDump(enable);
        if (enable) {
            addWrite(VgmExt.VERA_CHIP_TYPE, chipType);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 16; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = Math.max(c.vol + c.std.vol.val - 63, 0);
                wLo(i, 2, c.outVol);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.std.duty.had) {
                wLo(i, 3, c.std.duty.val);
            }
            if (c.std.wave.had) {
                wHi(i, 3, c.std.wave.val);
            }
            if (c.std.panL.had) {
                c.pan = c.std.panL.val & 3;
                c.pan = ((c.pan & 1) << 1) | ((c.pan & 2) >> 1);
                wHi(i, 2, isMuted[i] ? 0 : c.pan);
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
            if (c.freqChanged) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq > 65535) c.freq = 65535;
                }
                w(i, 0, c.freq & 0xff);
                w(i, 1, (c.freq >> 8) & 0xff);
                c.freqChanged = false;
            }
        }
        // PCM
        Channel c = chan[16];
        c.std.next();
        if (c.std.vol.had) {
            c.outVol = Math.max(c.vol + Math.min(c.std.vol.val / 4, 15) - 15, 0);
            writePCMVol(c.outVol & 15);
        }
        if (newArpStrat()) {
            c.handleArp();
        } else if (c.std.arp.had && !c.rawFreq) {
            if (!c.inPorta) {
                c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
            }
            c.freqChanged = true;
        }
        if (c.freqChanged) {
            c.freq = c.calcFreq();
            if (c.freq > 128) c.freq = 128;
            writePCMRate(c.freq & 0xff);
            c.freqChanged = false;
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        int tmp;
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                if (c.chan < 16) {
                    wLo(c.chan, 2, ch.vol);
                } else {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_VERA);
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    } else if (ch.sampleNote != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(ch.sampleNote);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        value = ins.amiga.getFreq(ch.sampleNote);
                    }
                    if (ch.sample < 0 || ch.sample >= parent.song.sample.size()) {
                        ch.sample = -1;
                    }
                    boolean keepPos = ch.setPos;
                    if (ch.setPos) {
                        ch.setPos = false;
                    } else {
                        ch.pos = 0;
                    }
                    DivSample s = parent.getSample(ch.sample);
                    int ctrl = 0x90 | ch.vol; // always stereo
                    if (s.depth == DivSample.DEPTH_16BIT) {
                        ch.depth16 = true;
                        ctrl |= 0x20;
                    } else {
                        ch.depth16 = false;
                        if (s.depth != DivSample.DEPTH_8BIT) ch.sample = -1;
                    }
                    writePCMCtrl(ctrl);
                    // where acquire() starts: the position set by SAMPLE_POS stands, else the start
                    if (!keepPos) writeFeedPos(0);
                    writeFeed();
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_VERA));
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                if (c.chan < 16) {
                    wLo(c.chan, 2, 0);
                } else {
                    ch.sample = -1;
                    addWrite(VgmExt.VERA_FEED_CTRL, 0x80);
                    writePCMCtrl(0x80);
                    writePCMRate(0);
                }
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                ch.ins = c.value & 0xff;
                break;
            case VOLUME:
                if (c.chan < 16) {
                    tmp = c.value & 0x3f;
                    ch.vol = tmp;
                    if (ch.active) {
                        wLo(c.chan, 2, tmp);
                    }
                } else {
                    tmp = c.value & 0x0f;
                    ch.vol = tmp;
                    if (ch.active) {
                        writePCMVol(tmp);
                    }
                }
                break;
            case GET_VOLUME:
                return ch.vol;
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
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_VERA));
                }
                if (!ch.inPorta && c.value != 0 && ch.std.arp.will && !newArpStrat()) ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case STD_NOISE_MODE:
                if (c.chan < 16) wLo(c.chan, 3, c.value);
                break;
            case WAVE:
                if (c.chan < 16) wHi(c.chan, 3, c.value);
                break;
            case PANNING: {
                tmp = 0;
                tmp |= c.value > 0 ? 1 : 0;
                tmp |= c.value2 > 0 ? 2 : 0;
                ch.pan = tmp & 3;
                if (c.chan < 16) {
                    wHi(c.chan, 2, isMuted[c.chan] ? 0 : ch.pan);
                } else {
                    writeFeedPan();
                }
                break;
            }
            case SAMPLE_POS:
                if (c.chan != 16) break;
                ch.pos = c.value;
                ch.setPos = true;
                writeFeedPos(c.value);
                break;
            case GET_VOLMAX:
                return c.chan < 16 ? 63 : 15;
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
    public SharedChannel getChanState(int ch) {
        return chan[ch];
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        return chan[ch].std;
    }

    @Override
    public int getPan(int ch) {
        return ((chan[ch].pan & 1) << 8) | ((chan[ch].pan & 2) >> 1);
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        if (ch < 16) {
            wHi(ch, 2, mute ? 0 : chan[ch].pan);
        }
    }

    @Override
    public boolean getLegacyAlwaysSetVolume() {
        return false;
    }

    @Override
    public float getPostAmp() {
        return 4.0f;
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void reset() {
        for (int i = 0; i < 17; i++) {
            chan[i] = new Channel();
            chan[i].std.setEngine(parent);
        }
        Arrays.fill(regPool, 0);
        for (int i = 0; i < 16; i++) {
            chan[i].vol = 63;
            chan[i].pan = 3;
            chan[i].pitchTable = pitchTable;
            wHi(i, 2, isMuted[i] ? 0 : 3);
        }
        chan[16].vol = 15;
        chan[16].pan = 3;
        chan[16].pitchTable = samplePitchTable.get(-1);
        // the chip's own reset: an idle fifo, a centred feed
        addWrite(VgmExt.VERA_FEED_CTRL, 0x80);
        writeFeedPan();
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 17; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, 2097152, 0xffff, false, linear);
        samplePitchTable.update(chan, parent.song.tuning, chipClock, 65536, 0x80, false, linear, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return ch >= 16 ? 0xff : 0xffff;
    }

    @Override
    public void poke(int addr, int val) {
        switch (addr) {
            case 64 -> writePCMCtrl(val);
            case 65 -> writePCMRate(val);
            case 66 -> addWrite(66, val & 0xff);
            default -> w(0, addr, val);
        }
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? sampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? sampleMem.length : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    /** every 8 and 16 bit sample, one after another, as the chip's feed reads them */
    @Override
    public void renderSamples(int sysID) {
        int n = parent.song.sample.size();
        sampleOff = new int[n];
        java.io.ByteArrayOutputStream mem = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < n; i++) {
            DivSample s = parent.song.sample.get(i);
            sampleOff[i] = mem.size();
            if (!s.renderOn[0][sysID] || s.samples <= 0) continue;
            if (s.depth == DivSample.DEPTH_16BIT && s.data16 != null) {
                for (int j = 0; j < s.samples; j++) {
                    short v = j < s.data16.length ? s.data16[j] : 0;
                    mem.write(v & 0xff);
                    mem.write((v >> 8) & 0xff);
                }
            } else if (s.depth == DivSample.DEPTH_8BIT && s.data8() != null) {
                byte[] d = s.data8();
                for (int j = 0; j < s.samples; j++) {
                    mem.write(j < d.length ? d[j] : 0);
                }
            }
        }
        sampleMem = mem.toByteArray();
        sampleMemLen = sampleMem.length;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipType = flags.getInt("chipType", 3);
        chipClock = 25000000;
        checkCustomClock(flags);
        rate = chipClock / 512;
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 17; i++) {
            isMuted[i] = false;
            chan[i] = new Channel();
        }
        setFlags(flags);
        reset();
        return 17;
    }
}
