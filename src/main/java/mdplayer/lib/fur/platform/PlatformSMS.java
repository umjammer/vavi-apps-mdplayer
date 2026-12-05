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

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * SN76489 (port of platform/sms.cpp). Register 0 is the data port, 1 the Game Gear stereo port.
 */
public class PlatformSMS extends DivDispatch {

    /** furnace's (MAME's) chip of the chip type */
    private mdplayer.lib.sn.Sn76496 sn;
    private int chipType;
    /** the writes the chip is yet to get: register, value */
    private final java.util.ArrayDeque<int[]> writes = new java.util.ArrayDeque<>();
    private final short[] outs = new short[2];
    private final int[] lastOut = new int[2];

    /** rWrite: queued for the chip when it plays here (not while a VGM is made of the writes), and dumped */
    @Override
    protected void rWrite(int addr, int value) {
        if (!skipRegisterWrites && !dumpWrites) writes.add(new int[] {addr, value & 0xff});
        super.rWrite(addr, value);
    }

    @Override
    public boolean hasAcquire() {
        return true;
    }

    @Override
    public boolean hasAcquireDirect() {
        return true;
    }

    /**
     * the TI chips (and the NCR, PSSJ) play here: VGM's SN76489 (and the player's core) has no form of their
     * negated output, XNOR noise or 17 bit LFSR, nor furnace's 2 clock SN94624. Sega's and the Game Gear's
     * go as VGM, which plays them right.
     */
    @Override
    public boolean preferDirect() {
        return chipType != 0 && chipType != 3;
    }

    @Override
    public float getPostAmp() {
        return 1.5f;
    }

    /** acquire_mame(): the writes all at once, then the chip in steps to the next edge */
    @Override
    public void acquireDirect(DeltaSink bb, int len) {
        while (!writes.isEmpty()) {
            int[] w = writes.poll();
            if (stereo && w[0] == 1) sn.stereoW(w[1]);
            else if (w[0] == 0) sn.write(w[1]);
        }
        for (int h = 0; h < len; h++) {
            int advance = len - h;
            for (int i = 0; i < 4; i++) {
                if (sn.volume[i] == 0) continue;
                if (sn.count[i] < advance) advance = sn.count[i];
            }
            if (advance < 1) advance = 1;
            sn.soundStreamUpdate(outs, advance);
            h += advance - 1;
            if (outs[0] != lastOut[0]) {
                bb.delta(0, h, outs[0] - lastOut[0]);
                lastOut[0] = outs[0];
            }
            if (stereo && outs[1] != lastOut[1]) {
                bb.delta(1, h, outs[1] - lastOut[1]);
                lastOut[1] = outs[1];
            }
        }
    }

    static class Channel extends SharedChannel {
        int actualNote;
        boolean writeVol;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private int lastPan, oldValue, snNoiseMode;
    private double toneDivider = 64.0, noiseDivider = 64.0;
    private int divider = 16;
    private boolean updateSNMode, resetPhase, isRealSN, stereo, easyNoise;
    private final DivPitchTable tonePitchTable = new DivPitchTable(), noisePitchTable = new DivPitchTable();

    private double noteSN(int ch, int note) {
        double chipDivider = ch == 3 ? noiseDivider : toneDivider;
        if (parent.song.compatFlags.linearPitch != 0 || !easyNoise) {
            return chan[ch].calcBaseFreq(note);
        }
        int easyStartingPeriod = 16;
        int easyThreshold = (int) Math.round(12.0 * Math.log((chipClock / (easyStartingPeriod * chipDivider)) / (0.0625 * parent.song.tuning)) / Math.log(2.0)) - 3 + 60;
        if (note > easyThreshold) {
            return Math.max(0, easyStartingPeriod - (note - easyThreshold));
        }
        return chan[ch].calcBaseFreq(note);
    }

    private int snCalcFreq(int ch) {
        double chipDivider = ch == 3 ? noiseDivider : toneDivider;
        Channel c = chan[ch];
        if (c.rawFreq) return c.calcFreq();
        int easyStartingPeriod = 16;
        int easyThreshold = (int) Math.round(128.0 * 12.0 * Math.log((chipClock / (easyStartingPeriod * chipDivider)) / (0.0625 * parent.song.tuning)) / Math.log(2.0)) - 384 + 64 + 60 * 128;
        int curFreq = c.baseFreq + c.pitch + c.pitch2 + (c.arpOff << 7);
        if (c.fixedArp) {
            curFreq = c.baseNoteOverride << 7;
        }
        if (parent.song.compatFlags.linearPitch != 0 && easyNoise && curFreq > easyThreshold) {
            int ret = ((easyStartingPeriod << 7) - (curFreq - easyThreshold)) >> 7;
            return Math.max(ret, 0);
        }
        return c.calcFreq();
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLog(c.std.vol.val, c.vol, 15);
                if (c.outVol < 0) c.outVol = 0;
                c.writeVol = true;
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    int areYouSerious = parent.calcArp(c.note, c.std.arp.val);
                    if (!easyNoise) while (areYouSerious > 156) areYouSerious -= 12;
                    c.baseFreq = (int) noteSN(i, areYouSerious);
                    c.actualNote = areYouSerious;
                    c.freqChanged = true;
                }
            }
            if (i == 3) {
                if (c.std.duty.had) {
                    if (c.std.duty.val != snNoiseMode || parent.song.compatFlags.snDutyReset) {
                        snNoiseMode = c.std.duty.val & 0xff;
                        if (c.std.duty.val < 2) {
                            chan[3].freqChanged = false;
                        }
                        updateSNMode = true;
                    }
                }
                if (c.std.phaseReset.had) {
                    if (c.std.phaseReset.val == 1) {
                        updateSNMode = true;
                    }
                }
            }
            if (stereo) {
                if (c.std.panL.had) {
                    lastPan &= ~(0x11 << i);
                    lastPan |= ((c.std.panL.val & 1) << i) | (((c.std.panL.val >> 1) & 1) << (i + 4));
                    lastPan &= 0xff;
                    rWrite(1, lastPan);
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
        }
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i];
            if (c.freqChanged) {
                c.freq = snCalcFreq(i);
                if (!c.rawFreq) {
                    if (c.freq > 1023) c.freq = 1023;
                    if (parent.song.compatFlags.snNoLowPeriods) {
                        if (c.freq < 8) c.freq = 1;
                    } else {
                        if (c.freq < 0) c.freq = 0;
                    }
                }
                rWrite(0, 0x80 | i << 5 | (c.freq & 15));
                rWrite(0, c.freq >> 4);
                c.freqChanged = false;
            }
        }
        if (chan[3].freqChanged || updateSNMode) {
            Channel c = chan[3];
            c.freq = snCalcFreq(3);
            if (!c.rawFreq) {
                if (c.freq > 1023) c.freq = 1023;
                if (parent.song.compatFlags.snNoLowPeriods) {
                    if (c.actualNote > 153) c.freq = 0x01;
                }
                if (c.freq < 0) c.freq = 0;
            }
            if ((snNoiseMode & 2) != 0) {
                if (updateSNMode || resetPhase) {
                    rWrite(0, (snNoiseMode & 1) != 0 ? 0xe7 : 0xe3);
                    if (updateSNMode) {
                        rWrite(0, 0xdf);
                    }
                }
                if (c.freqChanged) {
                    rWrite(0, 0xc0 | (c.freq & 15));
                    rWrite(0, c.freq >> 4);
                }
            } else {
                int value;
                if (c.std.arp.had && !c.rawFreq) {
                    value = (parent.calcArp(c.note, c.std.arp.val) % 12) & 0xff;
                } else {
                    value = (c.note % 12) & 0xff;
                }
                if (value < 3) {
                    value = 2 - value;
                    if (value != oldValue || updateSNMode || resetPhase) {
                        oldValue = value;
                        rWrite(0, 0xe0 | value | ((snNoiseMode & 1) << 2));
                    }
                }
            }
            c.freqChanged = false;
            updateSNMode = false;
        }
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            if (c.writeVol) {
                rWrite(0, 0x90 | (i << 5) | (isMuted[i] ? 15 : (15 - (c.outVol & 15))));
                c.writeVol = false;
            }
            if (c.keyOff) {
                rWrite(0, 0x9f | i << 5);
                c.keyOff = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON:
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = (int) noteSN(c.chan, c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                    ch.actualNote = c.value;
                }
                ch.active = true;
                ch.keyOff = false;
                ch.writeVol = true;
                ch.outVol = ch.vol;
                ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_STD));
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                break;
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                ch.ins = c.value;
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                    }
                    if (ch.active) {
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
            case NOTE_PORTA: {
                int destFreq = (int) noteSN(c.chan, c.value2);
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
                snNoiseMode = (c.value & 1) | ((c.value & 16) >> 3);
                updateSNMode = true;
                break;
            case PANNING: {
                if (stereo) {
                    int cc = Math.min(c.chan, 3);
                    lastPan &= ~(0x11 << cc);
                    int pan = 0;
                    if (c.value > 0) pan |= 0x10;
                    if (c.value2 > 0) pan |= 0x01;
                    if (pan == 0) pan = 0x11;
                    lastPan |= pan << cc;
                    lastPan &= 0xff;
                    rWrite(1, lastPan);
                }
                break;
            }
            case LEGATO:
                ch.baseFreq = (int) noteSN(c.chan, c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                ch.actualNote = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_STD));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = (int) noteSN(c.chan, ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 15;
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
        if (chan[ch].active) chan[ch].writeVol = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            if (chan[i].active) {
                chan[i].insChanged = true;
                chan[i].freqChanged = true;
            }
        }
        updateSNMode = true;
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
        if (!stereo) return 0;
        int p = lastPan & (0x11 << ch);
        return ((p & 0xf0) != 0 ? 0x100 : 0) | ((p & 0x0f) != 0 ? 1 : 0);
    }

    @Override
    public int mapVelocity(int ch, float vel) {
        return (int) Math.round(15.0 * Math.pow(vel, 0.33));
    }

    @Override
    public float getGain(int ch, int vol) {
        if (vol == 0) return 0;
        return (float) (1.0 / Math.pow(10.0, (15 - vol) * 2.0 / 20.0));
    }

    private void softReset() {
        for (int i = 0; i < 4; i++) {
            rWrite(0, 0x90 | (i << 5) | 15);
        }
    }

    @Override
    public void reset() {
        writes.clear();
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = i == 3 ? noisePitchTable : tonePitchTable;
            chan[i].std.setEngine(parent);
        }
        if (dumpWrites) {
            softReset();
        }
        sn.deviceStart();
        snNoiseMode = 3;
        rWrite(0, 0xe7);
        updateSNMode = true;
        oldValue = 0xff;
        lastPan = 0xff;
        if (stereo) {
            rWrite(1, 0xff);
        }
        lastOut[0] = 0;
        lastOut[1] = 0;
    }

    @Override
    public int getOutputCount() {
        return stereo ? 2 : 1;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public boolean keyOffAffectsPorta(int ch) {
        return true;
    }

    @Override
    public boolean getLegacyAlwaysSetVolume() {
        return false;
    }

    @Override
    public int getPortaFloor(int ch) {
        return 72;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        tonePitchTable.init(parent.song.tuning, chipClock, toneDivider, 0x3ff, true, parent.song.compatFlags.linearPitch != 0);
        noisePitchTable.init(parent.song.tuning, chipClock, noiseDivider, 0x3ff, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3ff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 1 -> (int) (COLOR_PAL * 4.0 / 5.0);
            case 2 -> 4000000;
            case 3 -> (int) (COLOR_NTSC / 2.0);
            case 4 -> 3000000;
            case 5 -> 2000000;
            case 6 -> (int) (COLOR_NTSC / 8.0);
            default -> (int) COLOR_NTSC;
        };
        checkCustomClock(flags);
        resetPhase = !flags.getBool("noPhaseReset", false);
        easyNoise = !flags.getBool("noEasyNoise", false);
        divider = 16;
        toneDivider = 64.0;
        noiseDivider = 64.0;
        chipType = flags.getInt("chipType", 0);
        sn = mdplayer.lib.sn.Sn76496.of(chipType);
        switch (chipType) {
            case 1, 2 -> {
                isRealSN = true;
                stereo = false;
                noiseDivider = 60.0;
            }
            case 3 -> {
                isRealSN = false;
                stereo = true;
            }
            case 4, 5, 6, 7 -> {
                isRealSN = false;
                stereo = false;
                noiseDivider = 60.0;
            }
            case 8 -> {
                isRealSN = true;
                stereo = false;
                divider = 2;
                toneDivider = 8.0;
                noiseDivider = 7.5;
            }
            case 9 -> {
                isRealSN = false;
                stereo = false;
                divider = 2;
                toneDivider = 8.0;
                noiseDivider = 7.5;
            }
            default -> {
                isRealSN = false;
                stereo = false;
            }
        }
        rate = chipClock / divider;
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        resetPhase = false;
        oldValue = 0xff;
        lastPan = 0xff;
        for (int i = 0; i < 4; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 4;
    }
}
