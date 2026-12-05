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
import mdplayer.lib.sid2.Sid2;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * SID2, furnace's fantasy SID (port of platform/sid2.cpp). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformSID2 extends DivDispatch {

    private static final int CHIP_FREQBASE = 524288;

    static class Channel extends SharedChannel {
        int prevFreq = 0x1ffff;
        int wave, attack, decay, sustain, release;
        int duty;
        boolean filter;
        boolean resetMask, resetFilter, resetDuty, gate = true, ring, sync, test;
        int filtControl, filtRes, noiseMode, mixMode;
        int filtCut;
        int cutoffSlide, pwSlide;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[3];
    private final boolean[] isMuted = new boolean[3];
    private final WriteQueue writes = new WriteQueue(128);
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final Sid2 sid2 = new Sid2();
    private boolean keyPriority;
    private final int[] chanOrder = {0, 1, 2};

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        qWrite(writes, a, v & 0xff);
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int i = 0; i < len; i++) {
            if (!writes.isEmpty()) {
                sid2.write(writes.addr(), writes.val());
                writes.pop();
            }
            sid2.clock();
            buf[0][i] = (short) sid2.output();
        }
    }

    private void updateFilter(int ch) {
        Channel c = chan[ch];
        w(0x15 + 3 * ch, (c.filtCut & 15) | ((c.filtControl & 7) << 4) | ((c.filter ? 1 : 0) << 7));
        w(0x16 + 3 * ch, c.filtCut >> 4);
        w(0x17 + 3 * ch, c.filtRes);
    }

    private int ctl(Channel c, boolean test, boolean gateOn) {
        return (c.wave << 4) | (test ? 8 : 0) | ((c.ring ? 1 : 0) << 2) | ((c.sync ? 1 : 0) << 1) | (gateOn ? 1 : 0);
    }

    private void write1e() {
        w(0x1e, chan[0].noiseMode | (chan[1].noiseMode << 2) | (chan[2].noiseMode << 4) | ((chan[0].freq >> 16) << 6) | ((chan[1].freq >> 16) << 7));
    }

    private void write1f() {
        w(0x1f, chan[0].mixMode | (chan[1].mixMode << 2) | (chan[2].mixMode << 4) | ((chan[2].freq >> 16) << 6));
    }

    @Override
    public void tick(boolean sysTick) {
        for (int _i = 0; _i < 3; _i++) {
            int i = chanOrder[_i];
            Channel c = chan[i];
            boolean willUpdateFilter = false;
            c.std.next();
            if (sysTick) {
                if (c.pwSlide != 0) {
                    c.duty = Math.clamp(c.duty - c.pwSlide, 0, 0xfff);
                    w(i * 7 + 2, c.duty & 0xff);
                    w(i * 7 + 3, (c.duty >> 8) | (c.outVol << 4));
                }
                if (c.cutoffSlide != 0) {
                    c.filtCut = Math.clamp(c.filtCut + c.cutoffSlide, 0, 0xfff);
                    updateFilter(i);
                }
            }
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol & 15, Math.min(15, c.std.vol.val), 15);
                w(i * 7 + 3, (c.duty >> 8) | (c.outVol << 4));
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
                DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_SID2);
                if (ins.c64.dutyIsAbs) c.duty = c.std.duty.val;
                else c.duty -= c.std.duty.val;
                c.duty &= 4095;
                w(i * 7 + 2, c.duty & 0xff);
                w(i * 7 + 3, (c.duty >> 8) | (c.outVol << 4));
            }
            if (c.std.wave.had) {
                c.wave = c.std.wave.val & 0xff;
                w(i * 7 + 4, ctl(c, false, c.active && c.gate));
                c.freqChanged = true;
            }
            if (c.std.fms.had) {
                c.noiseMode = c.std.fms.val & 0xff;
                write1e();
                c.freqChanged = true;
            }
            if (c.std.ams.had) {
                c.mixMode = c.std.ams.val & 0xff;
                write1f();
            }
            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -65535, 65535);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.std.alg.had) {
                DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_SID2);
                if (ins.c64.filterIsAbs) {
                    c.filtCut = Math.min(4095, c.std.alg.val);
                } else {
                    c.filtCut = Math.clamp(c.filtCut + c.std.alg.val, 0, 4095);
                }
                willUpdateFilter = true;
            }
            if (c.std.ex1.had) {
                c.filtControl = c.std.ex1.val & 15;
                willUpdateFilter = true;
            }
            if (c.std.ex2.had) {
                c.filtRes = c.std.ex2.val & 255;
                willUpdateFilter = true;
            }
            if (c.std.ex3.had) {
                c.filter = (c.std.ex3.val & 1) != 0;
                willUpdateFilter = true;
            }
            if (c.std.ex4.had) {
                c.gate = (c.std.ex4.val & 1) != 0;
                c.sync = (c.std.ex4.val & 2) != 0;
                c.ring = (c.std.ex4.val & 4) != 0;
                c.freqChanged = true;
                w(i * 7 + 4, ctl(c, false, c.active && c.gate));
            }
            if (c.std.phaseReset.had) {
                c.test = (c.std.phaseReset.val & 1) != 0;
                w(i * 7 + 4, ctl(c, c.test, c.active && c.gate));
                w(i * 7 + 4, ctl(c, false, c.active && c.gate));
                c.test = false;
            }
            if (c.std.ex5.had) {
                c.attack = c.std.ex5.val & 15;
                w(i * 7 + 5, (c.attack << 4) | c.decay);
            }
            if (c.std.ex6.had) {
                c.decay = c.std.ex6.val & 15;
                w(i * 7 + 5, (c.attack << 4) | c.decay);
            }
            if (c.std.ex7.had) {
                c.sustain = c.std.ex7.val & 15;
                w(i * 7 + 6, (c.sustain << 4) | c.release);
            }
            if (c.std.ex8.had) {
                c.release = c.std.ex8.val & 15;
                w(i * 7 + 6, (c.sustain << 4) | c.release);
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) c.freq = Math.clamp(c.freq, 0, 0x1ffff);
                if (c.keyOn) {
                    if (!c.resetMask) {
                        c.gate = true;
                        w(i * 7 + 4, ctl(c, false, false));
                        w(i * 7 + 4, ctl(c, false, c.gate));
                        w(i * 7 + 5, (c.attack << 4) | c.decay);
                        w(i * 7 + 6, (c.sustain << 4) | c.release);
                    }
                    w(i * 7 + 3, (c.duty >> 8) | (c.outVol << 4));
                    write1e();
                    write1f();
                }
                if (c.keyOff) {
                    c.gate = false;
                    w(i * 7 + 5, (c.attack << 4) | c.decay);
                    w(i * 7 + 6, (c.sustain << 4) | c.release);
                    w(i * 7 + 4, ctl(c, false, false));
                }
                if (c.wave == 0x8) {
                    if (c.noiseMode == 1) c.freq = (int) ((double) c.freq * 523.25 / 349.0);
                    if (c.noiseMode == 2) c.freq = (int) ((double) c.freq * 523.25 / 270.0);
                    if (c.noiseMode == 3) c.freq = (int) ((double) c.freq * 523.25 / 133.0);
                }
                c.freq = Math.clamp(c.freq, 0, 0x1ffff);
                w(i * 7, c.freq & 0xff);
                w(i * 7 + 1, c.freq >> 8);
                write1e();
                write1f();
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
            if (willUpdateFilter) updateFilter(i);
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        if (c.chan > 2) return 0;
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SID2);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.test = false;
                if (((ch.insChanged || ch.resetDuty || ins.std.wave().len > 0) && ins.c64.resetDuty) || ch.resetDuty) {
                    ch.duty = ins.c64.duty;
                    w(c.chan * 7 + 2, ch.duty & 0xff);
                    w(c.chan * 7 + 3, (ch.duty >> 8) | (ch.outVol << 4));
                }
                if (ch.insChanged) {
                    ch.wave = ((ins.c64.noiseOn ? 1 : 0) << 3) | ((ins.c64.pulseOn ? 1 : 0) << 2) | ((ins.c64.sawOn ? 1 : 0) << 1) | (ins.c64.triOn ? 1 : 0);
                    ch.attack = ins.c64.a;
                    ch.decay = ins.c64.s == 15 ? 0 : ins.c64.d;
                    ch.sustain = ins.c64.s;
                    ch.release = ins.c64.r;
                    ch.ring = ins.c64.ringMod != 0;
                    ch.sync = ins.c64.oscSync != 0;
                    ch.noiseMode = ins.sid2.noiseMode;
                    ch.mixMode = ins.sid2.mixMode;
                }
                if (ch.insChanged || ch.resetFilter) {
                    ch.filter = ins.c64.toFilter;
                    if (ins.c64.initFilter) {
                        ch.filtCut = ins.c64.cut;
                        ch.filtRes = ins.c64.res;
                        ch.filtControl = (ins.c64.lp ? 1 : 0) | ((ins.c64.bp ? 1 : 0) << 1) | ((ins.c64.hp ? 1 : 0) << 2);
                    }
                    updateFilter(c.chan);
                }
                ch.insChanged = false;
                if (keyPriority) {
                    if (chanOrder[1] == c.chan) {
                        chanOrder[1] = chanOrder[2];
                        chanOrder[2] = c.chan;
                    } else if (chanOrder[0] == c.chan) {
                        chanOrder[0] = chanOrder[1];
                        chanOrder[1] = chanOrder[2];
                        chanOrder[2] = c.chan;
                    }
                }
                ch.macroInit(ins);
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.keyOn = false;
                break;
            case NOTE_OFF_ENV:
                ch.active = false;
                ch.keyOff = true;
                ch.keyOn = false;
                ch.std.release();
                break;
            case ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                    ch.ins = c.value;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        ch.vol = ch.outVol;
                        w(c.chan * 7 + 3, (ch.duty >> 8) | (ch.vol << 4));
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) return ch.vol;
                return ch.outVol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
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
            case C64_FINE_DUTY:
                ch.duty = c.value;
                w(c.chan * 7 + 2, ch.duty & 0xff);
                w(c.chan * 7 + 3, (ch.duty >> 8) | (ch.outVol << 4));
                break;
            case WAVE:
                ch.wave = c.value & 0xff;
                w(c.chan * 7 + 4, ctl(ch, false, ch.active && ch.gate));
                ch.freqChanged = true;
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta || parent.song.compatFlags.preNoteNoEffect) {
                        ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SID2));
                        ch.keyOn = true;
                    }
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 15;
            case C64_FINE_CUTOFF:
                ch.filtCut = c.value;
                updateFilter(c.chan);
                break;
            case C64_RESONANCE:
                ch.filtRes = Math.min(c.value, 255);
                updateFilter(c.chan);
                break;
            case C64_FILTER_MODE:
                ch.filtControl = c.value & 7;
                updateFilter(c.chan);
                break;
            case C64_RESET_MASK:
                ch.resetMask = c.value != 0;
                break;
            case C64_FILTER_RESET:
                if ((c.value & 15) != 0) {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SID2);
                    if (ins.c64.initFilter) {
                        ch.filtCut = ins.c64.cut;
                        updateFilter(c.chan);
                    }
                }
                ch.resetFilter = (c.value >> 4) != 0;
                break;
            case C64_DUTY_RESET:
                if ((c.value & 15) != 0) {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SID2);
                    ch.duty = ins.c64.duty;
                    w(c.chan * 7 + 2, ch.duty & 0xff);
                    w(c.chan * 7 + 3, (ch.duty >> 8) | (ch.outVol << 4));
                }
                ch.resetDuty = (c.value >> 4) != 0;
                break;
            case C64_EXTENDED:
                switch (c.value >> 4) {
                    case 0 -> {
                        ch.attack = c.value & 15;
                        w(c.chan * 7 + 5, (ch.attack << 4) | ch.decay);
                    }
                    case 1 -> {
                        ch.decay = c.value & 15;
                        w(c.chan * 7 + 5, (ch.attack << 4) | ch.decay);
                    }
                    case 2 -> {
                        ch.sustain = c.value & 15;
                        w(c.chan * 7 + 6, (ch.sustain << 4) | ch.release);
                    }
                    case 3 -> {
                        ch.release = c.value & 15;
                        w(c.chan * 7 + 6, (ch.sustain << 4) | ch.release);
                    }
                    case 4 -> {
                        ch.ring = (c.value & 0xff) != 0;
                        w(c.chan * 7 + 4, ctl(ch, false, ch.active && ch.gate));
                    }
                    case 5 -> {
                        ch.sync = (c.value & 0xff) != 0;
                        w(c.chan * 7 + 4, ctl(ch, false, ch.active && ch.gate));
                    }
                    case 6 -> {
                        ch.filtControl = c.value & 0xff;
                        updateFilter(c.chan);
                    }
                    case 7 -> {
                        ch.mixMode = c.value & 3;
                        write1f();
                    }
                    case 8 -> {
                        ch.noiseMode = c.value & 3;
                        ch.freqChanged = true;
                        write1e();
                    }
                    case 9 -> {
                        ch.test = true;
                        w(c.chan * 7 + 4, ctl(ch, ch.test, ch.active && ch.gate));
                        w(c.chan * 7 + 4, ctl(ch, false, ch.active && ch.gate));
                        ch.test = false;
                    }
                    case 0xa -> {
                        ch.gate = (c.value & 1) != 0;
                        w(c.chan * 7 + 4, ctl(ch, false, ch.active && ch.gate));
                    }
                    case 0xb -> {
                        ch.filter = (c.value & 1) != 0;
                        updateFilter(c.chan);
                    }
                    default -> {}
                }
                break;
            case C64_PW_SLIDE:
                ch.pwSlide = (short) (c.value * c.value2);
                break;
            case C64_CUTOFF_SLIDE:
                ch.cutoffSlide = (short) (c.value * c.value2);
                break;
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
        sid2.setMuted(ch, mute);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 3; i++) {
            chan[i].insChanged = true;
            if (chan[i].active) {
                chan[i].keyOn = true;
                chan[i].freqChanged = true;
            }
            updateFilter(i);
        }
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 3; i++) if (chan[i].ins == ins) chan[i].insChanged = true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 3; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0x1ffff, false, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x1ffff;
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
    public boolean getWantPreNote() {
        return true;
    }

    @Override
    public boolean isVolGlobal() {
        return true;
    }

    @Override
    public float getPostAmp() {
        return 1.0f;
    }

    @Override
    public void reset() {
        writes.clear();
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            c.pitchTable = pitchTable;
            c.std.setEngine(parent);
            c.vol = 15;
            c.filtControl = 7;
            c.filtRes = 0;
            c.filtCut = 4095;
            c.noiseMode = 0;
            w(0x3 + 7 * i, 0xf0);
            c.cutoffSlide = 0;
            c.pwSlide = 0;
        }
        sid2.reset();
        chanOrder[0] = 0;
        chanOrder[1] = 1;
        chanOrder[2] = 2;
    }

    @Override
    public void poke(int addr, int val) {
        w(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 0 -> (int) (COLOR_NTSC * 2.0 / 7.0);
            case 1 -> (int) (COLOR_PAL * 2.0 / 9.0);
            default -> (int) (14318180.0 / 16.0);
        };
        checkCustomClock(flags);
        rate = chipClock;
        keyPriority = flags.getBool("keyPriority", true);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 3; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 3;
    }

    @Override
    public boolean getDCOffRequired() {
        return true;
    }
}
