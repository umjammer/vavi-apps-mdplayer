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
 * Atari POKEY (port of platform/pokey.cpp, register dump only).
 */
public class PlatformPOKEY extends DivDispatch {

    private static final int CHIP_DIVIDER = 1;

    private static final int[] SNAP_PERIOD_LONG = {0, 1, 1, 3, 3, 6, 6, 7, 7, 10, 10, 12, 12, 13, 13};
    private static final int[] SNAP_PERIOD_SHORT = {2, 2, 2, 2, 5, 5, 5, 8, 8, 11, 11, 11, 11, 17, 17};
    private static final int[] SNAP_PERIOD_LONG16 = {0, 0, 3, 3, 3, 5, 6, 6, 8, 9, 9, 11, 11, 14, 14};
    private static final int[] SNAP_PERIOD_SHORT16 = {1, 1, 1, 4, 4, 4, 4, 4, 10, 10, 10, 10, 13, 13, 13};
    private static final int[] WAVE_MAP = {0, 1, 2, 3, 4, 5, 6, 6};

    static class Channel extends SharedChannel {
        int wave = 5, audctl;
        boolean ctlChanged = true;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private int audctl, skctl;
    private boolean audctlChanged, skctlChanged, audctlCombine;

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol & 15, Math.min(15, c.std.vol.val), 15);
                c.ctlChanged = true;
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
                c.audctl = c.std.duty.val & 0xff;
                audctl = c.std.duty.val & 0xff;
                audctlChanged = true;
            }
            if (c.std.wave.had) {
                c.wave = c.std.wave.val & 0xff;
                c.ctlChanged = true;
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
        }

        if (audctlChanged) {
            audctlChanged = false;
            if (audctlCombine) {
                audctl = 0;
                for (int i = 0; i < 4; i++) {
                    audctl |= chan[i].audctl;
                }
            }
            rWrite(8, audctl);
            for (int i = 0; i < 4; i++) {
                chan[i].freqChanged = true;
                chan[i].ctlChanged = true;
            }
        }

        if (skctlChanged) {
            skctlChanged = false;
            rWrite(15, skctl);
        }

        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            boolean fast = (i == 0 && (audctl & 64) != 0) || (i == 2 && (audctl & 32) != 0);
            boolean wide = (i == 0 && (audctl & 16) != 0) || (i == 2 && (audctl & 8) != 0);
            boolean wideLow = (i == 1 && (audctl & 16) != 0) || (i == 3 && (audctl & 8) != 0);
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();

                if (c.rawFreq) {
                    rWrite(i << 1, c.freq & 0xff);
                } else {
                    if (!fast) {
                        c.freq /= 7;
                        switch (c.wave) {
                            case 6 -> {
                                c.freq /= 5;
                                c.freq >>= 1;
                            }
                            case 7 -> {
                                if ((audctl & 1) != 0) {
                                    c.freq /= 5;
                                } else {
                                    c.freq /= 15;
                                }
                                c.freq >>= 1;
                            }
                            default -> c.freq >>= 2;
                        }
                    } else {
                        switch (c.wave) {
                            case 6 -> {
                                c.freq <<= 1;
                                c.freq /= 5;
                            }
                            case 7 -> {
                                c.freq <<= 1;
                                c.freq /= 15;
                            }
                            default -> {}
                        }
                    }

                    if ((audctl & 1) != 0 && !fast) {
                        c.freq >>= 2;
                    }

                    if (parent.song.compatFlags.linearPitch == 0) {
                        c.freq -= c.pitch;
                    }

                    if (--c.freq < 0) c.freq = 0;

                    int minFreq8 = 255;
                    if (c.wave == 7) {
                        if (fast) {
                            c.freq = 15 * (c.freq / 15) + SNAP_PERIOD_LONG16[c.freq % 15] + 1;
                        } else {
                            if ((audctl & 1) == 0) c.freq = 15 * (c.freq / 15) + SNAP_PERIOD_LONG[c.freq % 15];
                        }
                    } else if (c.wave == 6) {
                        if (fast) {
                            c.freq = 15 * (c.freq / 15) + SNAP_PERIOD_SHORT16[c.freq % 15] + 1;
                        } else {
                            if ((audctl & 1) == 0) c.freq = 15 * (c.freq / 15) + SNAP_PERIOD_SHORT[c.freq % 15];
                        }
                        minFreq8 = 251;
                    }

                    if (wide) {
                        if (c.freq > 65535) c.freq = 65535;
                    } else {
                        if (c.freq > minFreq8) c.freq = minFreq8;
                    }

                    if (!wideLow) {
                        rWrite(i << 1, c.freq & 0xff);
                        if (wide) {
                            rWrite((1 + i) << 1, c.freq >> 8);
                        }
                    }
                }

                if (c.keyOff) {
                    c.ctlChanged = true;
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
            if (c.ctlChanged) {
                int val = ((c.active && !isMuted[i]) ? (c.outVol & 15) : 0) | (WAVE_MAP[c.wave & 7] << 5);
                c.ctlChanged = false;
                if (wideLow) {
                    // the low half of a 16 bit pair is silent
                } else if (wide) {
                    rWrite(1 + (i << 1), 0);
                    rWrite(3 + (i << 1), val);
                } else {
                    rWrite(1 + (i << 1), val);
                }
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_POKEY);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                    ch.ctlChanged = true;
                }
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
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
                        if (ch.active) {
                            ch.ctlChanged = true;
                        }
                    }
                }
                break;
            case GET_VOLUME:
                return ch.std.vol.has ? ch.vol : ch.outVol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                ch.wave = c.value & 0xff;
                ch.ctlChanged = true;
                ch.freqChanged = true;
                break;
            case STD_NOISE_MODE:
                ch.audctl = c.value & 0xff;
                audctl = c.value & 0xff;
                audctlChanged = true;
                break;
            case STD_NOISE_FREQ:
                skctl = c.value != 0 ? 0x8b : 0x03;
                skctlChanged = true;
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
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value);
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_POKEY));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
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
        chan[ch].ctlChanged = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].ctlChanged = true;
            chan[i].freqChanged = true;
        }
        audctlChanged = true;
        skctlChanged = true;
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
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        if (dumpWrites) {
            for (int i = 0; i < 9; i++) {
                rWrite(i, 0);
            }
        }
        audctl = 0;
        audctlChanged = true;
        skctl = 3;
        skctlChanged = true;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0xfffffff, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = (int) (COLOR_PAL * 2.0 / 5.0);
        } else {
            chipClock = (int) (COLOR_NTSC / 2.0);
        }
        checkCustomClock(flags);
        audctlCombine = flags.getBool("audctlCombine", true);
        rate = chipClock;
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
        return 6;
    }
}
