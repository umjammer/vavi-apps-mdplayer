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
 * YM2610 and YM2610B OPNB (port of platform/ym2610.cpp, ym2610b.cpp and ym2610shared.h, register dump only).
 * <p>
 * YM2610: FM 0-3 (the chip's channels 1, 2, 4, 5), SSG 4-6, ADPCM-A 7-12, ADPCM-B 13.<br>
 * YM2610B: FM 0-5, SSG 6-8, ADPCM-A 9-14, ADPCM-B 15.
 */
public class PlatformYM2610 extends PlatformYM2203 {

    /** furnace allows 16MB each, the memory here grows with the samples */
    private static final int MEM_CAPACITY = 16777216;

    private byte[] adpcmAMem = new byte[0];
    private byte[] adpcmBMem = new byte[0];
    private int adpcmAMemLen, adpcmBMemLen;
    private final int[] sampleOffA = new int[32768];
    private final int[] sampleOffB = new int[32768];

    private int writeADPCMAOff, writeADPCMAOn;
    private int globalADPCMAVolume = 0x3f;

    /** YM2610 */
    public PlatformYM2610() {
        this(false);
    }

    /** @param b true for YM2610B */
    public PlatformYM2610(boolean b) {
        super(b ? 2 : 1, b ? 6 : 4, b ? 9 : 7, b ? 15 : 13, b ? 16 : 14, 9437184.0, 72, 32, 16,
                b ? new int[] {0x000, 0x001, 0x002, 0x100, 0x101, 0x102} : new int[] {0x001, 0x002, 0x101, 0x102},
                b ? new int[] {0, 1, 2, 4, 5, 6} : new int[] {1, 2, 5, 6}, true);
    }

    private boolean validSample(int s) {
        return s >= 0 && s < parent.song.sample.size();
    }

    private int noteAdpcmB(int note) {
        OPNChannelStereo c = chan[adpcmBChanOffs];
        if (validSample(c.sample)) {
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

    private void writeAVol(int ch) {
        OPNChannelStereo c = chan[ch];
        immWrite(0x108 + (ch - adpcmAChanOffs), isMuted[ch] ? 0 : ((c.pan << 6) | c.outVol));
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
                if (globalADPCMAVolume != (c.std.duty.val & 0x3f)) {
                    globalADPCMAVolume = c.std.duty.val & 0x3f;
                    immWrite(0x101, globalADPCMAVolume);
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
                writeAVol(i);
                elapsed++;
            }
            if (c.keyOff) {
                writeADPCMAOff |= 1 << (i - adpcmAChanOffs);
                c.keyOff = false;
            }
            if (c.keyOn) {
                if (validSample(c.sample)) {
                    writeADPCMAOn |= 1 << (i - adpcmAChanOffs);
                }
                c.keyOn = false;
            }
        }

        OPNChannelStereo b = chan[adpcmBChanOffs];
        b.std.next();
        if (b.std.vol.had) {
            b.outVol = (b.vol * Math.min(b.macroVolMul, b.std.vol.val)) / b.macroVolMul;
            immWrite(0x1b, b.outVol);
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
                    immWrite(0x11, b.pan << 6);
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
            } else if (validSample(b.sample)) {
                double off = 65535.0 * parent.getSample(b.sample).centerRate / parent.getCenterRate();
                b.freq = parent.calcFreq(b.baseFreq, b.pitch, b.fixedArp ? b.baseNoteOverride : b.arpOff, b.fixedArp, false, 4, b.pitch2, chipClock / 144.0, off);
            } else {
                b.freq = 0;
            }
            b.freq = Math.clamp(b.freq, 0, 65535);
            immWrite(0x19, b.freq & 0xff);
            immWrite(0x1a, (b.freq >> 8) & 0xff);
            elapsed += 2;
            if (b.keyOn || b.keyOff) {
                immWrite(0x10, 0x01); // reset
                elapsed++;
                if (b.active && b.keyOn && !b.keyOff) {
                    if (validSample(b.sample)) {
                        DivSample s = parent.getSample(b.sample);
                        immWrite(0x10, s.isLoopable() ? 0x90 : 0x80); // start/repeat
                        elapsed++;
                    }
                }
                b.keyOn = false;
                b.keyOff = false;
            }
            b.freqChanged = false;
        }

        if (writeADPCMAOff != 0) {
            immWrite(0x100, 0x80 | writeADPCMAOff);
            elapsed++;
            writeADPCMAOff = 0;
        }
        if (writeADPCMAOn != 0) {
            immWrite(0x100, writeADPCMAOn);
            elapsed++;
            writeADPCMAOn = 0;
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
                    int value = c.value;
                    if (isB) {
                        ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 255;
                        if (skipRegisterWrites) break;
                        ch.macroInit(ins);
                        if (!ch.std.vol.will) {
                            ch.outVol = ch.vol;
                            immWrite(0x1b, ch.outVol);
                        }
                        if (value != NOTE_NULL) {
                            ch.sample = ins.amiga.getSample(value);
                            ch.sampleNote = value;
                            value = ins.amiga.getFreq(value);
                            ch.sampleNoteDelta = value - ch.sampleNote;
                        }
                        if (validSample(ch.sample)) {
                            DivSample s = parent.getSample(ch.sample);
                            int off = sampleOffB[ch.sample];
                            immWrite(0x12, (off >> 8) & 0xff);
                            immWrite(0x13, off >> 16);
                            int end = off + s.length[DivSample.DEPTH_ADPCM_B] - 1;
                            immWrite(0x14, (end >> 8) & 0xff);
                            immWrite(0x15, end >> 16);
                            immWrite(0x11, isMuted[c.chan] ? 0 : (ch.pan << 6));
                            if (value != NOTE_NULL) {
                                ch.note = value;
                                ch.rawFreq = (value & NOTE_RAW_FLAG) != 0;
                                ch.baseFreq = ch.rawFreq ? ch.note & ~NOTE_RAW_FLAG : noteAdpcmB(ch.note);
                                ch.freqChanged = true;
                            }
                            ch.active = true;
                            ch.keyOn = true;
                        } else {
                            immWrite(0x10, 0x01); // reset
                            immWrite(0x12, 0);
                            immWrite(0x13, 0);
                            immWrite(0x14, 0);
                            immWrite(0x15, 0);
                        }
                        break;
                    }
                    ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 31;
                    if (skipRegisterWrites) break;
                    ch.macroInit(ins);
                    if (!ch.std.vol.will) {
                        ch.outVol = ch.vol;
                    }
                    if (value != NOTE_NULL) ch.sample = ins.amiga.getSample(value);
                    int n = c.chan - adpcmAChanOffs;
                    if (validSample(ch.sample)) {
                        DivSample s = parent.getSample(ch.sample);
                        int off = sampleOffA[ch.sample];
                        immWrite(0x110 + n, (off >> 8) & 0xff);
                        immWrite(0x118 + n, off >> 16);
                        int end = off + s.length[DivSample.DEPTH_ADPCM_A] - 1;
                        immWrite(0x120 + n, (end >> 8) & 0xff);
                        immWrite(0x128 + n, end >> 16);
                        writeAVol(c.chan);
                        if (value != NOTE_NULL) {
                            ch.note = value;
                            ch.baseFreq = noteAdpcmB(ch.note);
                            ch.freqChanged = true;
                        }
                        ch.active = true;
                        ch.keyOn = true;
                    } else {
                        writeADPCMAOff |= 1 << n;
                        immWrite(0x110 + n, 0);
                        immWrite(0x118 + n, 0);
                        immWrite(0x120 + n, 0);
                        immWrite(0x128 + n, 0);
                    }
                    break;
                }
                case VOLUME:
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                    }
                    if (isB) {
                        immWrite(0x1b, ch.outVol);
                    } else {
                        writeAVol(c.chan);
                    }
                    break;
                case PANNING:
                    ch.pan = (c.value == 0 && c.value2 == 0) ? 3 : ((c.value2 > 0 ? 1 : 0) | ((c.value > 0 ? 1 : 0) << 1));
                    if (isB) {
                        immWrite(0x11, isMuted[c.chan] ? 0 : (ch.pan << 6));
                    } else {
                        writeAVol(c.chan);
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
        if (globalADPCMAVolume != (v & 0x3f)) {
            globalADPCMAVolume = v & 0x3f;
            immWrite(0x101, globalADPCMAVolume);
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        if (ch >= adpcmBChanOffs) {
            immWrite(0x11, isMuted[ch] ? 0 : (chan[ch].pan << 6));
        }
        if (ch >= adpcmAChanOffs) {
            if (ch < adpcmBChanOffs) writeAVol(ch);
            return;
        }
        super.muteChannel(ch, mute);
    }

    @Override
    public void forceIns() {
        super.forceIns();
        immWrite(0x101, globalADPCMAVolume & 0x3f);
        immWrite(0x22, lfoValue);
    }

    @Override
    protected void softReset() {
        immWrite(7, 0x3f);
        immWrite(8, 0);
        immWrite(9, 0);
        immWrite(10, 0);
        for (int i = 0; i < 3; i++) {
            immWrite(0x80 + i, 0xff);
            immWrite(0x84 + i, 0xff);
            immWrite(0x88 + i, 0xff);
            immWrite(0x8c + i, 0xff);
        }
        for (int i = 0; i < 3; i++) {
            immWrite(0x28, i);
        }
        for (int i = 0; i < 3; i++) {
            immWrite(0x180 + i, 0xff);
            immWrite(0x184 + i, 0xff);
            immWrite(0x188 + i, 0xff);
            immWrite(0x18c + i, 0xff);
        }
        for (int i = 0; i < 3; i++) {
            immWrite(0x28, 4 + i);
        }
        immWrite(0x100, 0xbf);
    }

    @Override
    protected void resetRegs() {
        for (int i = adpcmAChanOffs; i < adpcmBChanOffs; i++) {
            chan[i].vol = 0x1f;
            chan[i].outVol = 0x1f;
        }
        chan[adpcmBChanOffs].vol = 0xff;
        chan[adpcmBChanOffs].outVol = 0xff;
        for (int i = psgChanOffs; i < adpcmAChanOffs; i++) {
            chan[i].outVol = 0x0f;
        }
        writeADPCMAOff = 0;
        writeADPCMAOn = 0;
        globalADPCMAVolume = 0x3f;

        if (dumpWrites) {
            softReset();
        }
        immWrite(0x22, lfoValue);
        immWrite(0x101, globalADPCMAVolume); // A
        immWrite(0x1b, 0xff); // B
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
        return index == 0 ? adpcmAMem : index == 1 ? adpcmBMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 || index == 1 ? MEM_CAPACITY : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? adpcmAMemLen : index == 1 ? adpcmBMemLen : 0;
    }

    /**
     * packs one sample kind as ym2610shared.h does
     * @param bank the bank size a sample must not cross, 0 for none
     */
    private byte[] pack(int sysID, int type, int depth, int[] offs, int bank, int[] memLen) {
        Arrays.fill(offs, 0);
        int memPos = 0;
        int n = parent.song.sample.size();
        int[] pos = new int[n];
        int[] lens = new int[n];
        for (int i = 0; i < n; i++) {
            DivSample s = parent.song.sample.get(i);
            pos[i] = -1;
            if (!s.renderOn[type][sysID]) continue;
            int paddedLen = (s.length[depth] + 255) & ~0xff;
            if (bank != 0) {
                paddedLen = Math.min(paddedLen, bank);
                if ((memPos & -bank) != ((memPos + paddedLen) & -bank)) {
                    memPos = (memPos + bank - 1) & -bank;
                }
            }
            if (memPos >= MEM_CAPACITY) break;
            offs[i] = memPos;
            pos[i] = memPos;
            lens[i] = Math.min(paddedLen, MEM_CAPACITY - memPos);
            memPos += paddedLen;
        }
        byte[] mem = new byte[Math.min(memPos, MEM_CAPACITY)];
        for (int i = 0; i < n; i++) {
            if (pos[i] < 0) continue;
            byte[] data = parent.song.sample.get(i).data[depth];
            if (data != null) System.arraycopy(data, 0, mem, pos[i], Math.min(lens[i], data.length));
        }
        memLen[0] = memPos + 256;
        return mem;
    }

    @Override
    public void renderSamples(int sysID) {
        int[] len = new int[1];
        adpcmAMem = pack(sysID, 0, DivSample.DEPTH_ADPCM_A, sampleOffA, 0x100000, len);
        adpcmAMemLen = len[0];
        adpcmBMem = pack(sysID, 1, DivSample.DEPTH_ADPCM_B, sampleOffB, 0, len);
        adpcmBMemLen = len[0];
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = flags.getInt("clockSel", 0) == 0x01 ? 24167829 / 3 : 8000000;
        checkCustomClock(flags);
        noExtMacros = flags.getBool("noExtMacros", false);
        sharedExtBlock = flags.getBool("sharedExtBlock", false);
        fbAllOps = flags.getBool("fbAllOps", false);
        ssgVol = flags.getInt("ssgVol", 128);
        fmVol = flags.getInt("fmVol", 256);
        rate = chipClock / 144;
        ay.setExtClockDiv(chipClock, 32);
        ay.setFlags(ayFlags);
        notifyPitchTable(-1);
    }
}
