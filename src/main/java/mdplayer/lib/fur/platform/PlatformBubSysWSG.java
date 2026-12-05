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
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Konami Bubble System WSG, a K005289 (port of platform/bubsyswsg.cpp, register dump only).
 * <p>
 * furnace keeps each channel's wave in its own memory rather than in the K005289's prom; this port
 * dumps it as writes to {@code 0x100 + ch * 32 + i} (0..15), which {@code VgmExport} turns into the
 * prom bank of the channel. the registers: 0/1 the period (12 bits), 2/3 {@code wave << 5 | volume}.
 */
public class PlatformBubSysWSG extends DivDispatch {

    private static final int CHIP_DIVIDER = 32;

    /** where the wave dump starts */
    public static final int WAVE_BASE = 0x100;

    static class Channel extends SharedChannel {
        int wave = -1;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[2];
    private final boolean[] isMuted = new boolean[2];
    private final DivPitchTable pitchTable = new DivPitchTable();

    private void updateWave(int ch) {
        Channel c = chan[ch];
        for (int i = 0; i < 32; i++) {
            rWrite(WAVE_BASE + (ch << 5) + i, c.ws.output[i] & 15);
        }
        if (c.active) {
            rWrite(2 + ch, (ch << 5) | c.outVol);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 2; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = ((c.vol & 15) * Math.min(15, c.std.vol.val)) / 15;
                rWrite(2 + i, (c.wave << 5) | c.outVol);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.std.wave.had) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    c.ws.changeWave1(c.wave);
                    if (!c.keyOff) c.keyOn = true;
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
            if (c.active) {
                if (c.ws.tick()) {
                    updateWave(i);
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq = 0x1000 - c.freq;
                    if (c.freq < 0) c.freq = 0;
                    if (c.freq > 4095) c.freq = 4095;
                }
                rWriteWide(i, c.freq); // 12 bits
                if (c.keyOff) {
                    rWrite(2 + i, (c.wave << 5));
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
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SCC);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                rWrite(2 + c.chan, (ch.wave << 5) | ch.vol);
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (ch.wave < 0) {
                    ch.wave = 0;
                    ch.ws.changeWave1(ch.wave);
                }
                ch.ws.init(ins, 32, 15, ch.insChanged);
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
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        if (ch.active) rWrite(2 + c.chan, (ch.wave << 5) | ch.outVol);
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
                ch.wave = c.value;
                ch.ws.changeWave1(ch.wave);
                ch.keyOn = true;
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
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SCC));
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
        for (int i = 0; i < 2; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            updateWave(i);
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
        for (int i = 0; i < 2; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent, 8);
            chan[i].ws.init(null, 32, 15, false);
        }
        // furnace clears its wave memory (to 0, which it plays as -8 a step but at volume 0);
        // the prom banks are cleared to the silent 8 here, the volume is 0 all the same
        if (dumpWrites) {
            for (int i = 0; i < 2; i++) {
                for (int j = 0; j < 32; j++) rWrite(WAVE_BASE + (i << 5) + j, 8);
                rWrite(i, 0);
                rWrite(2 + i, 0);
            }
        }
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 2; i++) {
            if (chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 2; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0xfff, true, parent.song.compatFlags.linearPitch != 0);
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
        chipClock = (int) COLOR_NTSC;
        checkCustomClock(flags);
        rate = chipClock;
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 2; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 2;
    }
}
