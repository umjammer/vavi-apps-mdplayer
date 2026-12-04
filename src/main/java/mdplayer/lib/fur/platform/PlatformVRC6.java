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
 * Konami VRC6 (port of platform/vrc6.cpp, register dump only).
 * <p>
 * the registers are the cartridge's own addresses, 0x9000..0xb002. the pulses' PCM mode is left out:
 * furnace plays it from {@code acquire()}, writing the volume register a sample at a time, which a
 * register dump does not carry; such a note stays silent.
 */
public class PlatformVRC6 extends DivDispatch {

    static class Channel extends SharedChannel {
        int duty;
        boolean pcm;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[3];
    private final boolean[] isMuted = new boolean[3];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTable sawPitchTable = new DivPitchTable();

    private void chWrite(int c, int a, int v) {
        rWrite(0x9000 + (c << 12) + (a & 3), v);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                if (i == 2) { // sawtooth
                    c.outVol = Math.clamp(((c.vol & 63) * Math.min(63, c.std.vol.val)) / 63, 0, 63);
                    if (!isMuted[i]) {
                        chWrite(i, 0, c.outVol);
                    }
                } else { // pulse
                    c.outVol = Math.clamp(((c.vol & 15) * Math.min(15, c.std.vol.val)) / 15, 0, 15);
                    if (!isMuted[i] && !c.pcm) {
                        chWrite(i, 0, (c.outVol & 0xf) | ((c.duty & 7) << 4));
                    }
                }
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
                if (!isMuted[i] && i != 2 && !c.pcm) { // pulse
                    chWrite(i, 0, (c.outVol & 0xf) | ((c.duty & 7) << 4));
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
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) c.freq--;
                if (!c.rawFreq) {
                    c.freq = Math.clamp(c.freq, 0, 4095);
                }
                if (c.keyOff) {
                    chWrite(i, 2, 0);
                } else if (c.active && !c.pcm) {
                    chWrite(i, 1, c.freq & 0xff);
                    chWrite(i, 2, 0x80 | ((c.freq >> 8) & 0xf));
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
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_VRC6);
                if (c.chan != 2) {
                    ch.pcm = ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample;
                    if (ch.pcm) {
                        // the PCM mode is played from acquire(): silent here
                        ch.active = true;
                        ch.macroInit(ins);
                        break;
                    }
                }
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!isMuted[c.chan]) {
                    if (c.chan == 2) { // sawtooth
                        chWrite(c.chan, 0, ch.vol);
                    } else {
                        chWrite(c.chan, 0, (ch.vol & 0xf) | ((ch.duty & 7) << 4));
                    }
                }
                break;
            }
            case NOTE_OFF:
                ch.pcm = false;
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
                    if (!isMuted[c.chan] && ch.active) {
                        if (c.chan == 2) { // sawtooth
                            chWrite(c.chan, 0, ch.vol);
                        } else if (!ch.pcm) {
                            chWrite(c.chan, 0, (ch.vol & 0xf) | ((ch.duty & 7) << 4));
                        }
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
                if (c.chan != 2 && !ch.pcm) { // pulse
                    ch.duty = c.value;
                    if (!isMuted[c.chan]) {
                        chWrite(c.chan, 0, (ch.outVol & 0xf) | ((ch.duty & 7) << 4));
                    }
                }
                break;
            case SAMPLE_MODE:
                if (c.chan != 2) {
                    ch.pcm = c.value != 0;
                }
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_VRC6));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return c.chan == 2 ? 63 : 15;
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
        if (isMuted[ch]) {
            chWrite(ch, 0, 0);
        } else if (chan[ch].active) {
            if (ch == 2) {
                chWrite(ch, 0, chan[ch].outVol);
            } else if (!chan[ch].pcm) {
                chWrite(ch, 0, (chan[ch].outVol & 0xf) | ((chan[ch].duty & 7) << 4));
            }
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 3; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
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
            chan[i].pitchTable = i == 2 ? sawPitchTable : pitchTable;
            chan[i].std.setEngine(parent);
        }
        // HELP
        chan[2].vol = 63;
        chan[2].outVol = 63;
        // initialize control register
        rWrite(0x9003, 0);
        // clear internal IRQ
        rWrite(0xf000, 0);
        rWrite(0xf001, 0);
        rWrite(0xf002, 0);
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
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, 16, 0x1000, true, linear);
        sawPitchTable.init(parent.song.tuning, chipClock, 14, 0x1000, true, linear);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfff;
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
