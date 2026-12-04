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
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivSample;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * YM2608 OPNA (port of platform/ym2608.cpp, register dump only).
 * <p>
 * channels: FM 0-5, SSG 6-8, rhythm (RSS) 9-14, ADPCM-B 15.
 */
public class PlatformYM2608 extends PlatformYM2203 {

    private static final int MEM_SIZE = 262144;

    private final byte[] adpcmBMem = new byte[MEM_SIZE];
    private int adpcmBMemLen;
    private final int[] sampleOffB = new int[32768];
    private final boolean[] sampleLoaded = new boolean[32768];

    private int writeRSSOff, writeRSSOn;
    private int globalRSSVolume = 0x3f;
    private int memConfig;

    public PlatformYM2608() {
        super(2, 6, 9, 15, 16, 9437184.0, 72, 32, 16,
                new int[] {0x000, 0x001, 0x002, 0x100, 0x101, 0x102}, new int[] {0, 1, 2, 4, 5, 6}, true);
    }

    private int noteAdpcmB(int note) {
        OPNChannelStereo c = chan[adpcmBChanOffs];
        if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
            double off = 65535.0 * parent.getSample(c.sample).centerRate / parent.getCenterRate();
            return (int) parent.calcBaseFreq(chipClock / 144.0, off, note, false);
        }
        return 0;
    }

    private int noteOpnb(int ch, int note) {
        if (ch >= adpcmBChanOffs) {
            chan[ch].rawFreq = (note & NOTE_RAW_FLAG) != 0;
            if (chan[ch].rawFreq) return note & ~NOTE_RAW_FLAG;
            return noteAdpcmB(note);
        }
        return noteFnumBlock(note, 11, chan[ch].state.block);
    }

    private void writeRSSVol(int ch) {
        OPNChannelStereo c = chan[ch];
        immWrite(0x18 + (ch - adpcmAChanOffs), isMuted[ch] ? 0 : ((c.pan << 6) | c.outVol));
    }

    @Override
    protected int tickAdpcm() {
        int elapsed = 0;
        for (int i = adpcmAChanOffs; i < adpcmBChanOffs; i++) {
            OPNChannelStereo c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = (c.vol * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul;
            }
            if (c.std.duty.had) {
                if (globalRSSVolume != (c.std.duty.val & 0x3f)) {
                    globalRSSVolume = c.std.duty.val & 0x3f;
                    immWrite(0x11, globalRSSVolume);
                    elapsed++;
                }
            }
            if (c.std.panL.had) {
                c.pan = c.std.panL.val & 3;
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.keyOn = true;
                }
            }
            if (!isMuted[i] && (c.std.vol.had || c.std.panL.had)) {
                writeRSSVol(i);
                elapsed++;
            }
            if (c.keyOff) {
                writeRSSOff |= 1 << (i - adpcmAChanOffs);
                c.keyOff = false;
            }
            if (c.keyOn) {
                writeRSSOn |= 1 << (i - adpcmAChanOffs);
                c.keyOn = false;
            }
        }

        OPNChannelStereo b = chan[adpcmBChanOffs];
        b.std.next();
        if (b.std.vol.had) {
            b.outVol = (b.vol * Math.min(b.macroVolMul, b.std.vol.val)) / b.macroVolMul;
            immWrite(0x10b, b.outVol);
            elapsed++;
        }
        if (newArpStrat()) {
            b.handleArp();
        } else if (b.std.arp.had && !b.rawFreq) {
            if (!b.inPorta) {
                b.baseFreq = noteAdpcmB(parent.calcArp(b.note, b.std.arp.val));
            }
            b.freqChanged = true;
        }
        if (b.std.pitch.had) {
            if (b.std.pitch.mode != 0) {
                b.pitch2 += b.std.pitch.val;
                b.pitch2 = Math.clamp(b.pitch2, -65535, 65535);
            } else {
                b.pitch2 = b.std.pitch.val;
            }
            b.freqChanged = true;
        }
        if (b.std.panL.had) {
            if (b.pan != (b.std.panL.val & 3)) {
                b.pan = b.std.panL.val & 3;
                if (!isMuted[adpcmBChanOffs]) {
                    immWrite(0x101, (b.pan << 6) | memConfig);
                    elapsed++;
                }
            }
        }
        if (b.std.phaseReset.had) {
            if (b.std.phaseReset.val == 1 && b.active) {
                b.keyOn = true;
            }
        }
        if (b.freqChanged || b.keyOn || b.keyOff) {
            if (b.rawFreq) {
                b.freq = b.baseFreq;
            } else if (b.sample >= 0 && b.sample < parent.song.sample.size()) {
                double off = 65535.0 * parent.getSample(b.sample).centerRate / parent.getCenterRate();
                b.freq = parent.calcFreq(b.baseFreq, b.pitch, b.fixedArp ? b.baseNoteOverride : b.arpOff, b.fixedArp, false, 4, b.pitch2, chipClock / 144.0, off);
            } else {
                b.freq = 0;
            }
            b.freq = Math.clamp(b.freq, 0, 65535);
            immWrite(0x109, b.freq & 0xff);
            immWrite(0x10a, (b.freq >> 8) & 0xff);
            elapsed += 2;
            if (b.keyOn || b.keyOff) {
                if (b.keyOff) {
                    immWrite(0x100, 0x01); // reset
                    elapsed++;
                }
                if (b.active && b.keyOn && !b.keyOff) {
                    if (b.sample >= 0 && b.sample < parent.song.sample.size()) {
                        DivSample s = parent.getSample(b.sample);
                        immWrite(0x100, s.isLoopable() ? 0xb0 : 0xa0); // start/repeat
                        elapsed++;
                    }
                }
                b.keyOn = false;
                b.keyOff = false;
            }
            b.freqChanged = false;
        }

        if (writeRSSOff != 0) {
            immWrite(0x10, 0x80 | writeRSSOff);
            elapsed++;
            writeRSSOff = 0;
        }
        if (writeRSSOn != 0) {
            immWrite(0x10, writeRSSOn);
            elapsed++;
            writeRSSOn = 0;
        }
        return elapsed;
    }

    @Override
    public int dispatch(DivCommand c) {
        if (c.chan >= adpcmAChanOffs) {
            OPNChannelStereo ch = chan[c.chan];
            boolean isB = c.chan >= adpcmBChanOffs;
            switch (c.cmd) {
                case NOTE_ON: {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_FM);
                    if (!isB) { // RSS
                        ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 31;
                        if (skipRegisterWrites) break;
                        ch.macroInit(ins);
                        if (!ch.std.vol.will) {
                            ch.outVol = ch.vol;
                            writeRSSVol(c.chan);
                        }
                        ch.active = true;
                        ch.keyOn = true;
                        break;
                    }
                    ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 255;
                    if (skipRegisterWrites) break;
                    ch.macroInit(ins);
                    if (!ch.std.vol.will) {
                        ch.outVol = ch.vol;
                        immWrite(0x10b, ch.outVol);
                    }
                    int value = c.value;
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.sampleNote = value;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                    }
                    if (ch.sample >= 0 && ch.sample < parent.song.sample.size()) {
                        DivSample s = parent.getSample(ch.sample);
                        int off = sampleOffB[ch.sample];
                        immWrite(0x100, 0x01); // reset
                        immWrite(0x102, (off >> 5) & 0xff);
                        immWrite(0x103, (off >> 13) & 0xff);
                        int end = off + s.length[DivSample.DEPTH_ADPCM_B] - 1;
                        immWrite(0x104, (end >> 5) & 0xff);
                        immWrite(0x105, (end >> 13) & 0xff);
                        immWrite(0x101, (isMuted[c.chan] ? 0 : (ch.pan << 6)) | memConfig);
                        if (value != NOTE_NULL) {
                            ch.note = value;
                            ch.rawFreq = (value & NOTE_RAW_FLAG) != 0;
                            ch.baseFreq = ch.rawFreq ? ch.note & ~NOTE_RAW_FLAG : noteAdpcmB(ch.note);
                            ch.freqChanged = true;
                        }
                        ch.active = true;
                        ch.keyOn = true;
                    } else {
                        immWrite(0x100, 0x01); // reset
                        immWrite(0x102, 0);
                        immWrite(0x103, 0);
                        immWrite(0x104, 0);
                        immWrite(0x105, 0);
                    }
                    break;
                }
                case VOLUME:
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                    }
                    if (isB) {
                        immWrite(0x10b, ch.outVol);
                    } else {
                        writeRSSVol(c.chan);
                    }
                    break;
                case PANNING:
                    ch.pan = (c.value == 0 && c.value2 == 0) ? 3 : ((c.value2 > 0 ? 1 : 0) | ((c.value > 0 ? 1 : 0) << 1));
                    if (isB) {
                        immWrite(0x101, (isMuted[c.chan] ? 0 : (ch.pan << 6)) | memConfig);
                    } else {
                        writeRSSVol(c.chan);
                    }
                    break;
                case NOTE_PORTA:
                    return slide(ch, noteOpnb(c.chan, c.value2 + ch.sampleNoteDelta), c.value);
                case LEGATO:
                    ch.baseFreq = noteOpnb(c.chan, c.value + ch.sampleNoteDelta);
                    ch.freqChanged = true;
                    break;
                case GET_VOLMAX:
                    return isB ? 255 : 31;
                case ADPCMA_GLOBAL_VOLUME:
                    globalVolume(c.value);
                    break;
                default:
                    return super.dispatch(c);
            }
            return 1;
        }
        if (c.chan < fmCount) {
            OPNChannelStereo ch = chan[c.chan];
            switch (c.cmd) {
                case PANNING:
                    ch.pan = (c.value == 0 && c.value2 == 0) ? 3 : ((c.value2 > 0 ? 1 : 0) | ((c.value > 0 ? 1 : 0) << 1));
                    writeLRAF(c.chan);
                    return 1;
                case FM_LFO:
                    lfoValue = (c.value & 7) | ((c.value >> 4) << 3);
                    rWrite(0x22, lfoValue);
                    return 1;
                case FM_FMS:
                    ch.state.fms = c.value & 7;
                    writeLRAF(c.chan);
                    return 1;
                case FM_AMS:
                    ch.state.ams = c.value & 3;
                    writeLRAF(c.chan);
                    return 1;
                case ADPCMA_GLOBAL_VOLUME:
                    globalVolume(c.value);
                    return 1;
                default:
                    break;
            }
        }
        return super.dispatch(c);
    }

    private void globalVolume(int v) {
        if (globalRSSVolume != (v & 0x3f)) {
            globalRSSVolume = v & 0x3f;
            immWrite(0x11, globalRSSVolume);
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        if (ch >= adpcmBChanOffs) {
            immWrite(0x101, (isMuted[ch] ? 0 : (chan[ch].pan << 6)) | memConfig);
            return;
        }
        if (ch >= adpcmAChanOffs) {
            writeRSSVol(ch);
            return;
        }
        super.muteChannel(ch, mute);
    }

    @Override
    public void forceIns() {
        super.forceIns();
        immWrite(0x11, globalRSSVolume & 0x3f);
        immWrite(0x22, lfoValue);
    }

    @Override
    protected void softReset() {
        super.softReset();
        for (int i = 0; i < 3; i++) {
            immWrite(0x180 + i, 0xff);
            immWrite(0x184 + i, 0xff);
            immWrite(0x188 + i, 0xff);
            immWrite(0x18c + i, 0xff);
        }
        for (int i = 0; i < 3; i++) {
            immWrite(0x28, 4 + i);
        }
    }

    @Override
    protected void resetRegs() {
        for (int i = adpcmAChanOffs; i < adpcmBChanOffs; i++) {
            chan[i].vol = 0x1f;
        }
        chan[adpcmBChanOffs].vol = 0xff;
        writeRSSOff = 0;
        writeRSSOn = 0;
        globalRSSVolume = 0x3f;

        immWrite(0x29, 0x80);
        if (dumpWrites) {
            softReset();
        }
        immWrite(0x22, lfoValue);
        immWrite(0x11, globalRSSVolume); // A
        immWrite(0x10b, 0xff); // B
        immWrite(0x10d, 0xff);
        immWrite(0x10c, 0xff);
        immWrite(0x2d, 0xff);
        immWrite(prescale, 0xff);
    }

    @Override
    public int getMaxFreq(int ch) {
        if (ch == csmChan) return 0x3ff;
        if (ch >= adpcmBChanOffs) return 0xffff;
        if (ch >= adpcmAChanOffs) return 0;
        if (ch >= psgChanOffs) return 0xfff;
        return 0x3fff;
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? adpcmBMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? MEM_SIZE : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? adpcmBMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        Arrays.fill(adpcmBMem, (byte) 0);
        Arrays.fill(sampleOffB, 0);
        Arrays.fill(sampleLoaded, false);

        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOffB[i] = 0;
                continue;
            }
            int len = s.length[DivSample.DEPTH_ADPCM_B];
            byte[] data = s.data[DivSample.DEPTH_ADPCM_B];
            int paddedLen = Math.min((len + 31) & ~0x1f, MEM_SIZE);
            if ((memPos & 0x1c0000) != ((memPos + paddedLen) & 0x1c0000)) {
                memPos = (memPos + 0x3ffff) & 0x1c0000;
            }
            if (memPos >= MEM_SIZE) {
                break;
            }
            int n = Math.min(paddedLen, MEM_SIZE - memPos);
            if (data != null) System.arraycopy(data, 0, adpcmBMem, memPos, Math.min(n, data.length));
            sampleLoaded[i] = memPos + paddedLen < MEM_SIZE;
            sampleOffB[i] = memPos;
            memPos += paddedLen;
        }
        adpcmBMemLen = memPos + 256;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = flags.getInt("clockSel", 0) == 0x01 ? 38400 * 13 * 16 : 8000000;
        switch (flags.getInt("prescale", 0)) {
            case 0x01 -> { // /3
                prescale = 0x2e;
                fmFreqBase = 9437184.0 / 2.0;
                fmDivBase = 36;
                ayDiv = 16;
            }
            case 0x02 -> { // /2
                prescale = 0x2f;
                fmFreqBase = 9437184.0 / 3.0;
                fmDivBase = 24;
                ayDiv = 8;
            }
            default -> { // /6
                prescale = 0x2d;
                fmFreqBase = 9437184.0;
                fmDivBase = 72;
                ayDiv = 32;
            }
        }
        checkCustomClock(flags);
        noExtMacros = flags.getBool("noExtMacros", false);
        sharedExtBlock = flags.getBool("sharedExtBlock", false);
        fbAllOps = flags.getBool("fbAllOps", false);
        ssgVol = flags.getInt("ssgVol", 128);
        fmVol = flags.getInt("fmVol", 256);
        memConfig = (flags.getBool("memROM", false) ? 1 : 0) | (flags.getBool("memParallel", true) ? 2 : 0);
        // ymfm's sample_rate at furnace's OPN_FIDELITY_MIN (its default core): what the hard reset waits count in
        rate = chipClock / 48;
        immWrite(0x2d, 0xff);
        immWrite(prescale, 0xff);
        ay.setExtClockDiv(chipClock, ayDiv);
        ay.setFlags(ayFlags);
        notifyPitchTable(-1);
    }
}
