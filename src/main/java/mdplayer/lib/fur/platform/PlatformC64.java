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
 * Commodore 64, a SID 6581 or 8580 (port of platform/c64.cpp, register dump only).
 * <p>
 * the registers are the SID's, 0x00..0x18. the fourth channel (PCM through the volume register,
 * furnace plays it from {@code acquire()}) is left out, as is the choice of core: the dump is played
 * on reSID, furnace's default.
 */
public class PlatformC64 extends DivDispatch {

    private static final int CHIP_FREQBASE = 524288;

    static class Channel extends SharedChannel {
        int prevFreq = 65535, testWhen;
        int wave, attack, decay, sustain, release;
        int duty;
        boolean filter, resetMask, resetFilter, resetDuty, gate = true, ring, sync, test;
        int pwSlide;

        Channel(boolean linear) {
            super(15, linear);
        }

        int control(boolean gateBit) {
            return (wave << 4) | (test ? 8 : 0) | (ring ? 4 : 0) | (sync ? 2 : 0) | (gateBit ? 1 : 0);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final int[] chanOrder = new int[3];

    private int filtControl, filtRes, vol;
    private int filtCut, resetTime, initResetTime;
    private int cutoffSlide;
    private int testAD, testSR;
    private boolean keyPriority, no1EUpdate, multiplyRel, macroRace, filterOld;
    private boolean is6581 = true;

    /** which SID: true for the 6581, set before {@code init} by the system */
    public void setChipModel(boolean is6581) {
        this.is6581 = is6581;
    }

    public boolean is6581() {
        return is6581;
    }

    private void updateFilter() {
        rWrite(0x15, filtCut & 7);
        rWrite(0x16, filtCut >> 3);
        rWrite(0x17, (filtRes << 4) | (chan[2].filter ? 4 : 0) | (chan[1].filter ? 2 : 0) | (chan[0].filter ? 1 : 0));
        updateVolume();
    }

    private void updateVolume() {
        rWrite(0x18, (filtControl << 4) | vol);
    }

    @Override
    public void tick(boolean sysTick) {
        boolean willUpdateFilter = false;
        for (int _i = 0; _i < 3; _i++) {
            int i = chanOrder[_i];
            Channel c = chan[i];
            c.std.next();
            if (sysTick) {
                if (c.pwSlide != 0) {
                    c.duty -= c.pwSlide;
                    c.duty = Math.clamp(c.duty, 0, 0xfff);
                    rWrite(i * 7 + 2, c.duty & 0xff);
                    rWrite(i * 7 + 3, (c.duty >> 8) | (c.outVol << 4));
                }
                if (cutoffSlide != 0) {
                    filtCut += cutoffSlide;
                    filtCut = Math.clamp(filtCut, 0, 0x7ff);
                    updateFilter();
                }
            }
            if (c.std.vol.had) {
                vol = Math.min(15, c.std.vol.val);
                willUpdateFilter = true;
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
                DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_C64);
                if (ins.c64.dutyIsAbs) {
                    c.duty = c.std.duty.val;
                } else {
                    if (multiplyRel) {
                        c.duty -= ((byte) c.std.duty.val) * 4;
                    } else {
                        c.duty -= c.std.duty.val;
                    }
                }
                c.duty &= 4095;
                rWrite(i * 7 + 2, c.duty & 0xff);
                rWrite(i * 7 + 3, c.duty >> 8);
            }
            if (c.std.wave.had) {
                c.wave = c.std.wave.val & 0xff;
                rWrite(i * 7 + 4, c.control(c.active && c.gate));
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
            DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_C64);
            boolean condition = c.std.alg.will;
            if (filterOld) {
                condition = c.std.alg.had && (_i == 2 || macroRace);
            } else if (!ins.c64.filterIsAbs || macroRace) {
                condition = c.std.alg.had;
            }
            if (condition) { // new cutoff macro
                if (ins.c64.filterIsAbs) {
                    filtCut = Math.min(2047, c.std.alg.val);
                } else {
                    if (multiplyRel) {
                        filtCut += ((byte) c.std.alg.val) * 7;
                    } else {
                        filtCut += c.std.alg.val;
                    }
                    filtCut = Math.clamp(filtCut, 0, 2047);
                }
                willUpdateFilter = true;
            }
            if (c.std.ex1.had) {
                filtControl = c.std.ex1.val & 15;
                willUpdateFilter = true;
            }
            if (c.std.ex2.had) {
                filtRes = c.std.ex2.val & 15;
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
                c.test = (c.std.ex4.val & 8) != 0;
                c.freqChanged = true;
                rWrite(i * 7 + 4, c.control(c.active && c.gate));
            }
            if (c.std.ex5.had) {
                c.attack = c.std.ex5.val & 15;
                rWrite(i * 7 + 5, (c.attack << 4) | c.decay);
            }
            if (c.std.ex6.had) {
                c.decay = c.std.ex6.val & 15;
                rWrite(i * 7 + 5, (c.attack << 4) | c.decay);
            }
            if (c.std.ex7.had) {
                c.sustain = c.std.ex7.val & 15;
                rWrite(i * 7 + 6, (c.sustain << 4) | c.release);
            }
            if (c.std.ex8.had) {
                c.release = c.std.ex8.val & 15;
                rWrite(i * 7 + 6, (c.sustain << 4) | c.release);
            }
            if (sysTick) {
                if (c.testWhen > 0) {
                    if (--c.testWhen < 1) {
                        if (!c.resetMask && !c.inPorta) {
                            rWrite(i * 7 + 5, testAD);
                            rWrite(i * 7 + 6, testSR);
                            rWrite(i * 7 + 4, (c.wave << 4) | (ins.c64.noTest ? 0 : 8) | (c.test ? 8 : 0) | (c.ring ? 4 : 0) | (c.sync ? 2 : 0));
                        }
                    }
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq = Math.clamp(c.freq, 0, 0xffff);
                }
                if (c.keyOn) {
                    rWrite(i * 7 + 5, (c.attack << 4) | c.decay);
                    rWrite(i * 7 + 6, (c.sustain << 4) | c.release);
                    rWrite(i * 7 + 4, c.control(c.gate));
                }
                if (c.keyOff) {
                    rWrite(i * 7 + 5, (c.attack << 4) | c.decay);
                    rWrite(i * 7 + 6, (c.sustain << 4) | c.release);
                    rWrite(i * 7 + 4, c.control(false));
                }
                rWrite(i * 7, c.freq & 0xff);
                rWrite(i * 7 + 1, (c.freq >> 8) & 0xff);
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
        if (willUpdateFilter) updateFilter();
    }

    @Override
    public int dispatch(DivCommand c) {
        if (c.chan > 3) return 0;
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                if (c.chan > 2) break; // PCM, played from acquire(): silent here
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_C64);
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
                    rWrite(c.chan * 7 + 2, ch.duty & 0xff);
                    rWrite(c.chan * 7 + 3, ch.duty >> 8);
                }
                if (ch.insChanged) {
                    ch.wave = (ins.c64.noiseOn ? 8 : 0) | (ins.c64.pulseOn ? 4 : 0) | (ins.c64.sawOn ? 2 : 0) | (ins.c64.triOn ? 1 : 0);
                    ch.attack = ins.c64.a;
                    ch.decay = ins.c64.s == 15 ? 0 : ins.c64.d;
                    ch.sustain = ins.c64.s;
                    ch.release = ins.c64.r;
                    ch.ring = ins.c64.ringMod != 0;
                    ch.sync = ins.c64.oscSync != 0;
                }
                if (ch.insChanged || ch.resetFilter) {
                    ch.filter = ins.c64.toFilter;
                    if (ins.c64.initFilter) {
                        filtCut = ins.c64.cut;
                        filtRes = ins.c64.res;
                        filtControl = (ins.c64.lp ? 1 : 0) | (ins.c64.bp ? 2 : 0) | (ins.c64.hp ? 4 : 0) | (ins.c64.ch3off ? 8 : 0);
                    }
                    updateFilter();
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
                if (c.chan > 2) break;
                ch.active = false;
                ch.keyOff = true;
                ch.keyOn = false;
                ch.std.release();
                break;
            case ENV_RELEASE:
                if (c.chan > 2) break;
                ch.std.release();
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                    ch.ins = c.value;
                }
                break;
            case VOLUME:
                if (c.chan > 2) break;
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        vol = ch.outVol;
                    } else {
                        vol = ch.vol;
                    }
                    updateFilter();
                }
                break;
            case GET_VOLUME:
                return ch.vol;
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
            case STD_NOISE_MODE:
                if (c.chan > 2) break;
                ch.duty = (c.value * 4095) / 100;
                rWrite(c.chan * 7 + 2, ch.duty & 0xff);
                rWrite(c.chan * 7 + 3, ch.duty >> 8);
                break;
            case C64_FINE_DUTY:
                if (c.chan > 2) break;
                ch.duty = c.value;
                rWrite(c.chan * 7 + 2, ch.duty & 0xff);
                rWrite(c.chan * 7 + 3, (ch.duty >> 8) & 0xff);
                break;
            case WAVE:
                if (c.chan > 2) break;
                ch.wave = c.value;
                rWrite(c.chan * 7 + 4, ch.control(ch.active && ch.gate));
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta || parent.song.compatFlags.preNoteNoEffect) {
                        ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_C64));
                        ch.keyOn = true;
                    }
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case PRE_NOTE:
                if (c.chan > 2) break;
                if (resetTime != 0) ch.testWhen = c.value - resetTime + 1;
                break;
            case GET_VOLMAX:
                return 15;
            case C64_CUTOFF:
                if (c.chan > 2) break;
                filtCut = (Math.min(c.value, 100) + 2) * 2047 / 102;
                updateFilter();
                break;
            case C64_FINE_CUTOFF:
                if (c.chan > 2) break;
                filtCut = c.value;
                updateFilter();
                break;
            case C64_RESONANCE:
                if (c.chan > 2) break;
                filtRes = Math.min(c.value, 15);
                updateFilter();
                break;
            case C64_FILTER_MODE:
                if (c.chan > 2) break;
                filtControl = c.value & 7;
                updateFilter();
                break;
            case C64_RESET_TIME:
                if (c.chan > 2) break;
                resetTime = c.value;
                break;
            case C64_RESET_MASK:
                if (c.chan > 2) break;
                ch.resetMask = c.value != 0;
                break;
            case C64_FILTER_RESET:
                if (c.chan > 2) break;
                if ((c.value & 15) != 0) {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_C64);
                    if (ins.c64.initFilter) {
                        filtCut = ins.c64.cut;
                        updateFilter();
                    }
                }
                ch.resetFilter = (c.value >> 4) != 0;
                break;
            case C64_DUTY_RESET:
                if (c.chan > 2) break;
                if ((c.value & 15) != 0) {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_C64);
                    ch.duty = ins.c64.duty;
                    rWrite(c.chan * 7 + 2, ch.duty & 0xff);
                    rWrite(c.chan * 7 + 3, ch.duty >> 8);
                }
                ch.resetDuty = (c.value >> 4) != 0;
                break;
            case C64_EXTENDED:
                if (c.chan > 2) break;
                switch (c.value >> 4) {
                    case 0 -> {
                        ch.attack = c.value & 15;
                        if (!no1EUpdate) rWrite(c.chan * 7 + 5, (ch.attack << 4) | ch.decay);
                    }
                    case 1 -> {
                        ch.decay = c.value & 15;
                        if (!no1EUpdate) rWrite(c.chan * 7 + 5, (ch.attack << 4) | ch.decay);
                    }
                    case 2 -> {
                        ch.sustain = c.value & 15;
                        if (!no1EUpdate) rWrite(c.chan * 7 + 6, (ch.sustain << 4) | ch.release);
                    }
                    case 3 -> {
                        ch.release = c.value & 15;
                        if (!no1EUpdate) rWrite(c.chan * 7 + 6, (ch.sustain << 4) | ch.release);
                    }
                    case 4 -> {
                        ch.ring = (c.value & 15) != 0;
                        rWrite(c.chan * 7 + 4, ch.control(ch.active && ch.gate));
                    }
                    case 5 -> {
                        ch.sync = (c.value & 15) != 0;
                        rWrite(c.chan * 7 + 4, ch.control(ch.active && ch.gate));
                    }
                    case 6 -> {
                        filtControl &= 7;
                        filtControl |= (c.value & 15) != 0 ? 8 : 0;
                    }
                    default -> {}
                }
                break;
            case C64_AD:
                if (c.chan > 2) break;
                ch.attack = (c.value >> 4) & 15;
                ch.decay = c.value & 15;
                rWrite(c.chan * 7 + 5, (ch.attack << 4) | ch.decay);
                break;
            case C64_SR:
                if (c.chan > 2) break;
                ch.sustain = (c.value >> 4) & 15;
                ch.release = c.value & 15;
                rWrite(c.chan * 7 + 6, (ch.sustain << 4) | ch.release);
                break;
            case C64_PW_SLIDE:
                if (c.chan > 2) break;
                ch.pwSlide = c.value * c.value2;
                break;
            case C64_CUTOFF_SLIDE:
                if (c.chan > 2) break;
                cutoffSlide = c.value * c.value2;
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
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].testWhen = 0;
            if (chan[i].active) {
                chan[i].keyOn = true;
                chan[i].freqChanged = true;
            }
        }
        updateFilter();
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
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffff, false, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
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
    public void reset() {
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].std.setEngine(parent);
            chan[i].pwSlide = 0;
            chan[i].pitchTable = pitchTable;
        }
        cutoffSlide = 0;
        rWrite(0x18, 0x0f);
        filtControl = 7;
        filtRes = 0;
        filtCut = 2047;
        resetTime = initResetTime;
        vol = 15;
        chanOrder[0] = 0;
        chanOrder[1] = 1;
        chanOrder[2] = 2;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 0 -> (int) (COLOR_NTSC * 2.0 / 7.0); // NTSC C64
            case 1 -> (int) (COLOR_PAL * 2.0 / 9.0); // PAL C64
            default -> (int) (14318180.0 / 16.0); // SSI 2001
        };
        checkCustomClock(flags);
        rate = chipClock;
        keyPriority = flags.getBool("keyPriority", true);
        no1EUpdate = flags.getBool("no1EUpdate", false);
        multiplyRel = flags.getBool("multiplyRel", false);
        macroRace = flags.getBool("macroRace", false);
        filterOld = flags.getBool("filterOld", false);
        testAD = ((flags.getInt("testAttack", 0) & 15) << 4) | (flags.getInt("testDecay", 0) & 15);
        testSR = ((flags.getInt("testSustain", 0) & 15) << 4) | (flags.getInt("testRelease", 0) & 15);
        initResetTime = flags.getInt("initResetTime", 2);
        if (initResetTime < 0) initResetTime = 1;
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 4; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 4;
    }

    @Override
    public boolean getDCOffRequired() {
        return true;
    }
}
