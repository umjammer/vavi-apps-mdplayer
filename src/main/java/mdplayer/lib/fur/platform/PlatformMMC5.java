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
 * Nintendo MMC5 (port of platform/mmc5.cpp, register dump only).
 * <p>
 * the registers are the cartridge's own addresses, 0x5000..0x5015. the PCM channel is left out:
 * furnace plays it from {@code acquire()}, writing 0x5011 a sample at a time, which a register dump
 * does not carry.
 */
public class PlatformMMC5 extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;

    static class Channel extends SharedChannel {
        int prevFreq = 65535;
        int duty;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[3];
    private final boolean[] isMuted = new boolean[3];
    private final DivPitchTable pitchTable = new DivPitchTable();

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 2; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                // ok, why are the volumes like that?
                c.outVol = Math.max(0, volScaleLinearBroken(c.vol & 15, Math.min(15, c.std.vol.val), 15));
                rWrite(0x5000 + i * 4, 0x30 | c.outVol | ((c.duty & 3) << 6));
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
                c.duty = c.std.duty.val;
                rWrite(0x5000 + i * 4, 0x30 | c.outVol | ((c.duty & 3) << 6));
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
                if (c.std.phaseReset.val == 1) {
                    c.freqChanged = true;
                    c.prevFreq = -1;
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq--;
                    c.freq = Math.clamp(c.freq, 0, 2047);
                }
                if (c.keyOff) {
                    rWrite(0x5000 + i * 4, 0x30);
                }
                rWrite(0x5002 + i * 4, c.freq & 0xff);
                if ((c.prevFreq >> 8) != (c.freq >> 8)) {
                    rWrite(0x5003 + i * 4, 0xf8 | (c.freq >> 8));
                }
                if (c.freq != 65535 && c.freq != 0) {
                    c.prevFreq = c.freq;
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON:
                if (c.chan == 2) { // PCM, played from acquire(): silent here
                    ch.active = true;
                    break;
                }
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_STD));
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                rWrite(0x5000 + c.chan * 4, 0x30 | ch.vol | ((ch.duty & 3) << 6));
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
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.ins = c.value;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                    }
                    if (ch.active && c.chan != 2) {
                        rWrite(0x5000 + c.chan * 4, 0x30 | ch.vol | ((ch.duty & 3) << 6));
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
                ch.duty = c.value;
                if (c.chan != 2) {
                    rWrite(0x5000 + c.chan * 4, 0x30 | (ch.active ? ch.outVol : 0) | ((ch.duty & 3) << 6));
                }
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_STD));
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
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 3; i++) {
            chan[i].insChanged = true;
            chan[i].prevFreq = 65535;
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
        for (int i = 0; i < 3; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        rWrite(0x5015, 0x03);
        rWrite(0x5010, 0x00);
        for (int i = 0; i < 2; i++) {
            rWrite(0x5000 + i * 4, 0x30 | ((chan[i].duty & 3) << 6));
        }
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 3; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x800, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x7ff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        int clockSel = flags.getInt("clockSel", 0);
        if (clockSel == 2) { // Dendy
            chipClock = (int) (COLOR_PAL * 2.0 / 5.0);
        } else if (clockSel == 1) { // PAL
            chipClock = (int) (COLOR_PAL * 3.0 / 8.0);
        } else { // NTSC
            chipClock = (int) (COLOR_NTSC / 2.0);
        }
        checkCustomClock(flags);
        rate = chipClock;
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
}
