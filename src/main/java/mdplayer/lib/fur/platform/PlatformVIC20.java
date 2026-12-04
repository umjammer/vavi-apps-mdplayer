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
import mdplayer.lib.vic20.Vic20Sound;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Commodore VIC-20 (port of platform/vic20.cpp). It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformVIC20 extends DivDispatch {

    private static final int CHIP_DIVIDER = 32;
    private static final int SAMP_DIVIDER = 4;
    private static final int[] LOAD_FREQ = {0x7e, 0x7d, 0x7b};
    private static final int[] WAVE_PATTERNS = {
        0b0, 0b10, 0b100, 0b110, 0b1000, 0b1010, 0b1011, 0b1110,
        0b10010, 0b10100, 0b10110, 0b11000, 0b11010, 0b100100, 0b101010, 0b101100
    };

    static class Channel extends SharedChannel {
        int wave, waveWriteCycle = -1;
        boolean onOff = true;

        Channel() {
            super(15, true);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final boolean[] isMuted = new boolean[4];
    private boolean hasWaveWrite, filterOff;
    private final Vic20Sound vic = new Vic20Sound();

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        vic.store(a, v & 0xff);
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            if (hasWaveWrite) {
                hasWaveWrite = false;
                for (int i = 0; i < 3; i++) {
                    Channel c = chan[i];
                    if (c.waveWriteCycle >= 0) {
                        if (c.waveWriteCycle >= 16 * 7) {
                            w(10 + i, 126);
                        } else if (c.waveWriteCycle >= 16) {
                            int bit = 8 - (c.waveWriteCycle / 16);
                            w(10 + i, LOAD_FREQ[i] | ((WAVE_PATTERNS[c.wave] << bit) & 0x80));
                        } else {
                            w(10 + i, 255 - c.freq);
                        }
                        c.waveWriteCycle -= SAMP_DIVIDER;
                        hasWaveWrite = true;
                    }
                }
            }
            buf[0][h] = vic.calculateSample(SAMP_DIVIDER);
        }
    }

    private void calcAndWriteOutVol(int ch, int env) {
        chan[ch].outVol = Math.min(chan[ch].vol * env / 15, 15);
        writeOutVol(ch);
    }

    private void writeOutVol(int ch) {
        w(14, chan[ch].outVol);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                calcAndWriteOutVol(i, c.std.vol.val);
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
                boolean v = c.std.duty.val != 0;
                if (c.onOff != v) {
                    c.onOff = v;
                    if (c.active) {
                        c.keyOn = c.onOff;
                        c.keyOff = !c.onOff;
                    }
                }
            }
            if (c.std.wave.had) {
                if (c.wave != c.std.wave.val) {
                    c.wave = c.std.wave.val & 0x0f;
                    c.keyOn = true;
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
                if (c.rawFreq) {
                    c.freq = 255 - c.freq;
                } else {
                    if (i < 3) {
                        c.freq >>= 2 - i;
                    } else {
                        c.freq >>= 1;
                    }
                    if (c.freq < 1) c.freq = 1;
                    if (c.freq > 127) c.freq = 0;
                }
                if (isMuted[i]) c.keyOn = false;
                if (c.keyOn) {
                    if (i < 3) {
                        c.waveWriteCycle = 137 * 16 - 1;
                        hasWaveWrite = true;
                    } else {
                        w(10 + i, 255 - c.freq);
                    }
                    c.keyOn = false;
                } else if (c.freqChanged && c.active && !isMuted[i]) {
                    w(10 + i, 255 - c.freq);
                }
                if (c.keyOff) {
                    w(10 + i, 0);
                    c.keyOff = false;
                }
                c.freqChanged = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_VIC);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.onOff = true;
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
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
                if (ch.ins != c.value || c.value2 == 1) ch.ins = c.value;
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) calcAndWriteOutVol(c.chan, 15);
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                ch.wave = c.value & 0x0f;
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
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_VIC));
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
        if (chan[ch].onOff) {
            if (mute) {
                chan[ch].keyOff = true;
            } else if (chan[ch].active) {
                chan[ch].keyOn = true;
            }
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.insChanged = true;
            if (c.onOff && c.active) {
                c.freqChanged = true;
            } else {
                c.freqChanged = false;
                c.keyOff = true;
                c.keyOn = false;
                c.waveWriteCycle = -1;
            }
            writeOutVol(i);
        }
    }

    @Override
    public boolean isVolGlobal() {
        return true;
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
            chan[i] = new Channel();
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        vic.init(rate, chipClock, filterOff);
        hasWaveWrite = false;
        w(14, 15);
        vic.clock(4);
    }

    @Override
    public int getOutputCount() {
        return 1;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x400, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        filterOff = flags.getBool("filterOff", false);
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = (int) (COLOR_PAL / 4.0);
        } else {
            chipClock = (int) (COLOR_NTSC * 2.0 / 7.0);
        }
        checkCustomClock(flags);
        rate = chipClock / 4;
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        w(addr, val);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 4; i++) {
            isMuted[i] = false;
            chan[i] = new Channel();
        }
        setFlags(flags);
        reset();
        return 4;
    }
}
