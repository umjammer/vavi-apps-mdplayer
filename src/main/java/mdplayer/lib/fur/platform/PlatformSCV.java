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

import java.util.ArrayDeque;

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.upd1771.Upd1771c;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * NEC uPD1771C, the Epoch Super Cassette Vision's sound (port of platform/scvtone.cpp, on
 * {@link Upd1771c}). Each tick sends the chip a whole packet, a noise one (the three pulses, channels
 * 1..3, and the noise, channel 4) or, in wave mode, channel 4's tone. It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformSCV extends DivDispatch {

    static class Channel extends SharedChannel {
        int wave, pos, duty;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTable pitchTable = new DivPitchTable(), wavePitchTable = new DivPitchTable();
    /** furnace's FixedQueue of 512 */
    private final ArrayDeque<Integer> writes = new ArrayDeque<>();
    private final Upd1771c scv = new Upd1771c();
    private final int[] kon = new int[4];
    private final int[] packet = new int[16];
    private boolean writePacket, waveMode;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void pWrite(int a, int v) {
        if (skipRegisterWrites) return;
        packet[a] = v & 0xff;
        writePacket = true;
        if (dumpWrites) addWrite(a, v & 0xff);
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            while (!writes.isEmpty()) scv.write(writes.poll());
            scv.soundStreamUpdate(buf[0], h, 1);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol & 31, Math.min(31, c.std.vol.val), 31);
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
                c.wave = c.std.wave.val & 7;
            }
            if (c.std.duty.had && i == 3) {
                waveMode = (c.std.duty.val & 1) != 0;
            }
            if (c.std.ex1.had) {
                c.pos = c.std.ex1.val & 31;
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
                if (i == 3) {
                    if (waveMode) {
                        c.freq = c.calcFreq();
                    } else {
                        if (c.rawFreq) {
                            c.freq = c.baseFreq;
                        } else {
                            c.freq = c.baseFreq + c.pitch + c.pitch2 + 143;
                        }
                    }
                    if (!parent.song.compatFlags.oldArpStrategy) {
                        if (c.fixedArp) {
                            c.freq = c.baseNoteOverride + c.pitch + c.pitch2;
                        } else {
                            c.freq += c.arpOff;
                        }
                    }
                } else {
                    c.freq = c.calcFreq();
                }
                if (i == 3) {
                    if (waveMode) {
                        if (c.keyOn) kon[i] = 1;
                        if (c.keyOff) kon[i] = 0;
                    }
                    if (!c.rawFreq && c.freq < 0) c.freq = 0;
                } else {
                    if (!c.rawFreq && c.freq < 1) c.freq = 1;
                }
                if (!c.rawFreq && c.freq > 255) c.freq = 255;
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }

            if (waveMode) {
                if (kon[i] != 0) {
                    if (i == 3) {
                        pWrite(0, 2);
                        pWrite(1, (c.wave << 5) | c.pos);
                        float p = (float) c.freq / (float) (31 - c.pos) * 31.0f;
                        pWrite(2, Math.min(Math.max((int) p, 0), 255));
                        pWrite(3, c.outVol);
                    }
                } else {
                    if (i == 0) {
                        pWrite(0, 0);
                    }
                }
            }
        }

        if (!waveMode) {
            pWrite(0, 1);
            pWrite(1, chan[3].wave << 5);
            pWrite(2, 0xff - chan[3].freq);
            pWrite(3, chan[3].active && !isMuted[3] ? chan[3].outVol & 0x1f : 0);
            pWrite(4, chan[0].freq - 1);
            pWrite(5, chan[1].freq - 1);
            pWrite(6, chan[2].freq - 1);
            pWrite(7, chan[0].active && !isMuted[0] ? chan[0].outVol : 0);
            pWrite(8, chan[1].active && !isMuted[1] ? chan[1].outVol : 0);
            pWrite(9, chan[2].active && !isMuted[2] ? chan[2].outVol : 0);
        }

        if (writePacket) {
            writePacket = false;
            int len = packet[0] == 2 ? 4 : packet[0] == 1 ? 10 : 1;
            for (int i = 0; i < len; i++) {
                if (writes.size() < 512) writes.add(packet[i]);
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_UPD1771C);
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
                    if (!ch.std.vol.has) ch.outVol = c.value;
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
            case STD_NOISE_MODE:
                ch.wave = c.value & 7;
                ch.duty = c.value >> 4 & 1;
                break;
            case N163_WAVE_POSITION:
                ch.pos = c.value;
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_UPD1771C));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 31;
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
        writes.clear();
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = i < 3 ? pitchTable : wavePitchTable;
            chan[i].std.setEngine(parent);
        }
        scv.deviceReset();
        java.util.Arrays.fill(kon, 0);
        java.util.Arrays.fill(packet, 0);
        writePacket = false;
        waveMode = false;
    }

    @Override
    public int getOutputCount() {
        return 1;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, 512, 0xff, true, linear);
        wavePitchTable.init(parent.song.tuning, chipClock, 64, 0xff, true, linear);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 6000000;
        checkCustomClock(flags);
        rate = chipClock / 4;
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        pWrite(addr, val);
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
        return 1;
    }
}
