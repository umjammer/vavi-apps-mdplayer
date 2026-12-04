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
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * OKI MSM5232 (port of platform/msm5232.cpp, register dump only).
 * <p>
 * furnace's core takes a voice's level from outside ({@code set_vol_input}) where a group's control
 * has bit 5 clear, and models its capacitors (390 nF by default); neither is a register of the chip.
 * this port dumps them as mdsound's {@code Msm5232} takes them: {@code 0x28 + voice} the level
 * (0..127), {@code 0x30 + voice} the capacitor in 10 nF. furnace's part volumes go out as libvgm's
 * output volumes {@code 0x10..0x17} when they are not the default, its clock drift lfo is left out.
 */
public class PlatformMSM5232 extends DivDispatch {

    private static final int[] ATTACK_MAP = {0, 1, 2, 3, 4, 5, 5, 5};
    private static final int[] DECAY_MAP = {0, 1, 2, 3, 8, 9, 4, 10, 5, 11, 12, 13, 13, 13, 13, 13};

    static class Channel extends SharedChannel {
        int noise;

        Channel(boolean linear) {
            super(127, linear);
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private final int[] groupControl = new int[2], groupAR = new int[2], groupDR = new int[2];
    private final boolean[] updateGroup = new boolean[2], updateGroupAR = new boolean[2], updateGroupDR = new boolean[2];
    private final boolean[] groupEnv = new boolean[2];
    private final int[] initPartVolume = new int[8];
    private final float[] capacitance = new float[8];
    /** the voice levels last written, -1 none yet */
    private final int[] lastInput = new int[8];

    /** NOTE_LINEAR */
    private static int noteLinear(int x) {
        return (x & NOTE_RAW_FLAG) != 0 ? x & 0xff : x << 7;
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol & 127, Math.min(127, c.std.vol.val), 127);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = noteLinear(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.std.duty.had) {
                groupControl[i >> 2] = (c.std.duty.val & 0x1f) | (groupEnv[i >> 2] ? 0x20 : 0);
                updateGroup[i >> 2] = true;
            }
            if (c.std.ex1.had) { // attack
                groupAR[i >> 2] = ATTACK_MAP[c.std.ex1.val & 7];
                updateGroupAR[i >> 2] = true;
            }
            if (c.std.ex2.had) { // decay
                groupDR[i >> 2] = DECAY_MAP[c.std.ex2.val & 15];
                updateGroupDR[i >> 2] = true;
            }
            if (c.std.ex3.had) { // noise
                c.noise = c.std.ex3.val;
                c.freqChanged = true;
            }
        }
        for (int i = 0; i < 2; i++) {
            if (updateGroup[i]) {
                rWrite(12 + i, groupControl[i]);
                // do not retrigger inactive channels
                for (int j = i << 2; j < (i + 1) << 2; j++) {
                    if (!chan[j].active) rWrite(j, 0);
                }
                updateGroup[i] = false;
            }
            if (updateGroupAR[i]) {
                rWrite(8 + i, groupAR[i]);
                updateGroupAR[i] = false;
            }
            if (updateGroupDR[i]) {
                rWrite(10 + i, groupDR[i]);
                updateGroupDR[i] = false;
            }
        }
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            if (c.freqChanged || c.keyOn || c.keyOff) {
                if (c.rawFreq) {
                    c.freq = ((c.baseFreq + c.pitch2) & 0xff) << 7;
                } else {
                    c.freq = c.baseFreq + c.pitch + c.pitch2 - (72 << 7);
                    if (!parent.song.compatFlags.oldArpStrategy) {
                        if (c.fixedArp) {
                            c.freq = (c.baseNoteOverride << 7) + c.pitch - (72 << 7);
                        } else {
                            c.freq += c.arpOff << 7;
                        }
                    }
                    if (c.freq < 0) c.freq = 0;
                    if (c.freq > 0x2aff) c.freq = 0x2aff;
                }
                if (c.active) {
                    rWrite(i, c.noise != 0 ? 0xd8 : (0x80 | (c.freq >> 7)));
                }
                if (c.keyOff) {
                    rWrite(i, 0);
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
        // set_vol_input
        for (int i = 0; i < 8; i++) {
            int input = chan[i].active ? chan[i].outVol : 0;
            if (input != lastInput[i]) {
                rWrite(0x28 + i, input);
                lastInput[i] = input;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_PCE);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = noteLinear(c.value);
                    ch.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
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
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                    }
                }
                break;
            case GET_VOLUME:
                return ch.std.vol.has ? ch.vol : ch.outVol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                int destFreq = noteLinear(c.value2);
                boolean return2 = false;
                int speed = parent.song.compatFlags.pitchSlideSpeed;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += c.value * speed;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= c.value * speed;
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
            case WAVE:
                groupControl[c.chan >> 2] = c.value & 0x1f;
                updateGroup[c.chan >> 2] = true;
                break;
            case STD_NOISE_MODE:
                ch.noise = c.value;
                ch.freqChanged = true;
                break;
            case FM_AR:
                groupAR[c.chan >> 2] = ATTACK_MAP[c.value & 7];
                updateGroupAR[c.chan >> 2] = true;
                break;
            case FM_DR:
                groupDR[c.chan >> 2] = DECAY_MAP[c.value & 15];
                updateGroupDR[c.chan >> 2] = true;
                break;
            case LEGATO:
                ch.baseFreq = noteLinear(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_PCE));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = noteLinear(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 127;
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
        for (int i = 0; i < 8; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
        }
        for (int i = 0; i < 2; i++) {
            updateGroup[i] = true;
            updateGroupAR[i] = true;
            updateGroupDR[i] = true;
        }
        Arrays.fill(lastInput, -1);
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
        for (int i = 0; i < 8; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].std.setEngine(parent);
        }
        for (int i = 0; i < 2; i++) {
            groupControl[i] = 15 | (groupEnv[i] ? 0x20 : 0);
            groupAR[i] = 0;
            groupDR[i] = 5;
            updateGroup[i] = true;
            updateGroupAR[i] = true;
            updateGroupDR[i] = true;
        }
        Arrays.fill(lastInput, -1);
        if (dumpWrites) {
            for (int i = 0; i < 8; i++) {
                rWrite(0x30 + i, Math.clamp(Math.round(capacitance[i] / 10f), 1, 255));
                if (initPartVolume[i] != 255) {
                    // libvgm's output volume, 0x80 = 100%, against furnace's 256
                    rWrite(0x10 + i, initPartVolume[i] >> 1);
                }
            }
        }
        for (int i = 0; i < 8; i++) {
            rWrite(i, 0);
        }
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 8; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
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
        chipClock = 2119040;
        checkCustomClock(flags);
        int detune = flags.getInt("detune", 0);
        chipClock += detune * 1024;
        rate = chipClock / 16;
        for (int i = 0; i < 8; i++) {
            initPartVolume[i] = flags.getInt("partVolume" + i, 255);
            capacitance[i] = flags.getFloat("capValue" + i, 390.0f);
        }
        groupEnv[0] = flags.getBool("groupEnv0", true);
        groupEnv[1] = flags.getBool("groupEnv1", true);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 8; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 8;
    }
}
