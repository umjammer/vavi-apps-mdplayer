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
import mdplayer.lib.fur.DivWavetable;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Famicom Disk System (port of platform/fds.cpp, register dump only).
 */
public class PlatformFDS extends DivDispatch {

    private static final int CHIP_FREQBASE = 262144;

    static class Channel extends SharedChannel {
        int modFreq, modDepth, modPos, autoModNum, autoModDen;
        boolean modOn;
        int wave = -1;
        final int[] modTable = new int[32];

        Channel(boolean linear) {
            super(32, linear);
        }
    }

    private final Channel[] chan = new Channel[1];
    private final boolean[] isMuted = new boolean[1];
    private final DivWaveSynth ws = new DivWaveSynth();
    private final DivPitchTable pitchTable = new DivPitchTable();

    private void updateWave() {
        rWrite(0x4089, 0x80);
        for (int i = 0; i < 64; i++) {
            rWrite(0x4040 + i, ws.output[i]);
        }
        rWrite(0x4089, 0);
    }

    private void writeModCtl(Channel c) {
        rWrite(0x4084, (c.modOn ? 0x80 : 0) | 0x40 | (c.modDepth & 0xff));
    }

    private void writeModTable(Channel c) {
        rWrite(0x4087, 0x80 | c.modFreq >> 8);
        for (int i = 0; i < 32; i++) {
            rWrite(0x4088, c.modTable[i]);
        }
        rWrite(0x4087, c.modFreq >> 8);
    }

    @Override
    public void tick(boolean sysTick) {
        Channel c = chan[0];
        c.std.next();
        if (c.std.vol.had) {
            c.outVol = volScaleLinearBroken(c.vol, c.std.vol.val, 32);
            if (c.outVol < 0) c.outVol = 0;
            rWrite(0x4080, 0x80 | c.outVol);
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
            if (c.wave != c.std.wave.val || ws.activeChanged()) {
                c.wave = c.std.wave.val;
                ws.changeWave1(c.wave);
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
            if (ws.tick()) {
                updateWave();
                if (!c.keyOff) c.keyOn = true;
            }
        }
        if (c.std.ex1.had) { // mod depth
            c.modOn = c.std.ex1.val != 0;
            c.modDepth = c.std.ex1.val & 0xff;
            writeModCtl(c);
        }
        if (c.std.ex2.had) { // mod speed
            c.modFreq = c.std.ex2.val;
            rWrite(0x4086, c.modFreq & 0xff);
            rWrite(0x4087, c.modFreq >> 8);
        }
        if (c.std.ex3.had) { // mod position
            c.modPos = c.std.ex3.val & 0xff;
            rWrite(0x4087, 0x80 | c.modFreq >> 8);
            rWrite(0x4085, c.modPos);
            rWrite(0x4087, c.modFreq >> 8);
        }
        if (c.freqChanged || c.keyOn || c.keyOff) {
            c.freq = c.calcFreq();
            if (!c.rawFreq) {
                c.freq = Math.clamp(c.freq, 0, 4095);
            }
            if (c.keyOff) {
                rWrite(0x4080, 0x80);
            }
            rWrite(0x4082, c.freq & 0xff);
            rWrite(0x4083, (c.freq >> 8) & 15);

            if (c.autoModNum > 0 && c.autoModDen > 0) {
                c.modFreq = Math.clamp((c.freq * c.autoModNum) / c.autoModDen, 0, 4095);
                rWrite(0x4086, c.modFreq & 0xff);
                rWrite(0x4087, c.modFreq >> 8);
            }

            c.keyOn = false;
            c.keyOff = false;
            c.freqChanged = false;
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_FDS);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                if (ch.insChanged) {
                    if (ins.fds.initModTableWithFirstWave) { // compatible
                        if (ch.wave == -1) {
                            DivWavetable wt = parent.getWave(0);
                            for (int i = 0; i < 32; i++) {
                                if (wt.max < 1 || wt.len < 1) {
                                    ch.modTable[i] = 0;
                                } else {
                                    ch.modTable[i] = Math.clamp(wt.data[i * Math.min(32, wt.len) / 32] * 7 / wt.max, 0, 7);
                                }
                            }
                            writeModTable(ch);
                        }
                    } else { // the familiar way
                        ch.modDepth = ins.fds.modDepth & 0xff;
                        ch.modOn = ins.fds.modDepth != 0;
                        ch.modFreq = ins.fds.modSpeed;
                        writeModCtl(ch);
                        rWrite(0x4086, ch.modFreq & 0xff);
                        for (int i = 0; i < 32; i++) {
                            ch.modTable[i] = ins.fds.modTable[i] & 7;
                        }
                        writeModTable(ch);
                    }
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (ch.wave < 0) {
                    ch.wave = 0;
                    ws.changeWave1(ch.wave);
                }
                ws.init(ins, 64, 63, ch.insChanged);
                rWrite(0x4080, 0x80 | ch.vol);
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
                    }
                    rWrite(0x4080, 0x80 | ch.vol);
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                if (ch.wave != c.value) {
                    ch.wave = c.value;
                    ws.changeWave1(ch.wave);
                }
                break;
            case FDS_MOD_DEPTH:
                ch.modDepth = c.value & 0xff;
                writeModCtl(ch);
                break;
            case FDS_MOD_HIGH:
                ch.modOn = (c.value >> 4) != 0;
                ch.modFreq = ((c.value & 15) << 8) | (ch.modFreq & 0xff);
                writeModCtl(ch);
                rWrite(0x4087, ch.modFreq >> 8);
                break;
            case FDS_MOD_LOW:
                ch.modFreq = (ch.modFreq & 0xf00) | (c.value & 0xff);
                rWrite(0x4086, ch.modFreq & 0xff);
                break;
            case FDS_MOD_POS:
                ch.modPos = c.value & 0x7f;
                rWrite(0x4087, 0x80 | ch.modFreq >> 8);
                rWrite(0x4085, ch.modPos);
                rWrite(0x4087, ch.modFreq >> 8);
                break;
            case FDS_MOD_WAVE: {
                DivWavetable wt = parent.getWave(c.value);
                for (int i = 0; i < 32; i++) {
                    if (wt.max < 1 || wt.len < 1) {
                        rWrite(0x4040 + i, 0);
                    } else {
                        ch.modTable[i] = Math.clamp(wt.data[i * Math.min(32, wt.len) / 32] * 7 / wt.max, 0, 7);
                    }
                }
                writeModTable(ch);
                break;
            }
            case FDS_MOD_AUTO:
                ch.autoModNum = (c.value >> 4) & 15;
                ch.autoModDen = c.value & 15;
                ch.freqChanged = true;
                ch.modOn = ch.autoModNum != 0 && ch.autoModDen != 0;
                writeModCtl(ch);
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
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_FDS));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 32;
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
        chan[0].insChanged = true;
        updateWave();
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
        chan[0] = new Channel(parent.song.compatFlags.linearPitch != 0);
        chan[0].pitchTable = pitchTable;
        chan[0].std.setEngine(parent);
        ws.setEngine(parent, 0);
        ws.init(null, 64, 63, false);

        rWrite(0x4023, 0);
        rWrite(0x4023, 0x83);
        rWrite(0x4089, 0);
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        chan[0].std.notifyInsDeletion(ins);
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
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        switch (flags.getInt("clockSel", 0)) {
            case 2 -> chipClock = (int) (COLOR_PAL * 2.0 / 5.0); // Dendy
            case 1 -> chipClock = (int) (COLOR_PAL * 3.0 / 8.0); // PAL
            default -> chipClock = (int) (COLOR_NTSC / 2.0);
        }
        checkCustomClock(flags);
        rate = chipClock / 16; // furnace renders with nsfplay
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        isMuted[0] = false;
        chan[0] = new Channel(true);
        setFlags(flags);
        reset();
        return 1;
    }
}
