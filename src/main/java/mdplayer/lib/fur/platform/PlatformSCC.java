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
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Konami SCC / SCC+ (port of platform/scc.cpp, register dump only).
 */
public class PlatformSCC extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;

    static class Channel extends SharedChannel {
        boolean freqInit;
        int wave = -1;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[5];
    private final boolean[] isMuted = new boolean[5];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private int lastUpdated34;
    private boolean isPlus;
    private int regBase;
    private final int[] regPool = new int[225];

    public void setChipModel(boolean isPlus) {
        this.isPlus = isPlus;
    }

    @Override
    protected void rWrite(int a, int v) {
        if (!skipRegisterWrites) {
            regPool[a] = v & 0xff;
            super.rWrite(a, v);
        }
    }

    private void updateWave(int ch) {
        int dstCh = (!isPlus && ch >= 4) ? 3 : ch;
        if (ch == 3) {
            lastUpdated34 = 3;
        } else if (ch == 4) {
            lastUpdated34 = 4;
        }
        for (int i = 0; i < 32; i++) {
            rWrite(dstCh * 32 + i, (chan[ch].ws.output[i] & 0xff) - 128);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 5; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = ((c.vol & 15) * Math.min(15, c.std.vol.val)) / 15;
                rWrite(regBase + 10 + i, c.outVol);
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
            if (c.freqChanged) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq--;
                    if (c.freq < 0) c.freq = 0;
                    if (c.freq > 4095) c.freq = 4095;
                }
                if (!c.freqInit || regPool[regBase + i * 2] != (c.freq & 0xff)) {
                    rWrite(regBase + i * 2, c.freq & 0xff);
                }
                if (!c.freqInit || regPool[regBase + 1 + i * 2] != ((c.freq >> 8) & 0xff)) {
                    rWrite(regBase + 1 + i * 2, c.freq >> 8);
                }
                c.freqChanged = false;
                c.freqInit = !skipRegisterWrites;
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
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    if (ch.outVol != ch.vol) {
                        ch.outVol = ch.vol;
                        rWrite(regBase + 10 + c.chan, ch.outVol);
                    }
                }
                if (!isMuted[c.chan]) {
                    rWrite(regBase + 15, regPool[regBase + 15] | (1 << c.chan));
                }
                if (ch.wave < 0) {
                    ch.wave = 0;
                    ch.ws.changeWave1(ch.wave);
                }
                ch.ws.init(ins, 32, 255, ch.insChanged);
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.macroInit(null);
                rWrite(regBase + 15, regPool[regBase + 15] & ~(1 << c.chan));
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
                        rWrite(regBase + 10 + c.chan, c.value);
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
            case TEST_REG:
                rWrite(regBase + (isPlus ? 32 : 96), c.value2);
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
        if (mute) {
            rWrite(regBase + 15, regPool[regBase + 15] & ~(1 << ch));
        } else if (chan[ch].active) {
            rWrite(regBase + 15, regPool[regBase + 15] | (1 << ch));
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 5; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].freqInit = false;
            if (isPlus || i < 3) {
                updateWave(i);
            }
            rWrite(regBase + 10 + i, chan[i].outVol);
        }
        if (!isPlus) {
            if (lastUpdated34 >= 3) {
                updateWave(lastUpdated34);
            }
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
        Arrays.fill(regPool, 0);
        for (int i = 0; i < 5; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent, 128);
            chan[i].ws.init(null, 32, 255, false);
            chan[i].vol = 15;
            chan[i].outVol = 15;
            rWrite(regBase + 10 + i, 15);
        }
        if (dumpWrites) {
            rWrite(regBase + 15, 0);
        }
        lastUpdated34 = 0;
    }

    @Override
    public int getOutputCount() {
        return 1;
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 5; i++) {
            if (chan[i].wave == wave) {
                chan[i].ws.changeWave1(chan[i].wave);
                if (chan[i].active) {
                    updateWave(i);
                }
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 5; i++) {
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
        switch (flags.getInt("clockSel", 0)) {
            case 0x01 -> chipClock = (int) (COLOR_PAL * 2.0 / 5.0);
            case 0x02 -> chipClock = (int) (3000000.0 / 2.0);
            case 0x03 -> chipClock = (int) (4000000.0 / 2.0);
            default -> chipClock = (int) (COLOR_NTSC / 2.0);
        }
        checkCustomClock(flags);
        rate = chipClock * 2;
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 5; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        regBase = isPlus ? 0xa0 : 0x80;
        reset();
        return 5;
    }
}
