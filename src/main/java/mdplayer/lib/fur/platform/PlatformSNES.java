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
import mdplayer.lib.fur.DivPitchTableManager;
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.snes.SpcDsp;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Nintendo SNES S-DSP (port of platform/snes.cpp, register dump only).
 * <p>
 * furnace queues the DSP's registers and lets one through each DSP sample, holding some back for a
 * few samples more (a key off must be seen before the key on that follows it). a dump keeps that:
 * a register write is {@code (delay << 8) | register}, the delay in DSP samples after it.
 * <p>
 * furnace writes the sample directory and the wavetables straight into the DSP's 64 KiB of ram; this
 * port dumps those bytes as writes to {@code RAM | address}, and the BRR samples as the ram image
 * ({@link #getSampleMem}).
 */
public class PlatformSNES extends DivDispatch {

    private static final int CHIP_FREQBASE = 131072;

    /** a dumped write at or above this is a byte of the ram */
    public static final int RAM = 0x10000;

    static class Channel extends SharedChannel {
        int audPos;
        int sample = -1, wave = -1;
        int panL = 127, panR = 127;
        boolean useWave, setPos, noise, echo, pitchMod, invertL, invertR, shallWriteVol, shallWriteEnv;
        int wtLen = 16;
        final DivInstrument.SNES state = new DivInstrument.SNES();
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(127, linear);
        }

        void setState(DivInstrument.SNES s) {
            state.useEnv = s.useEnv;
            state.sus = s.sus;
            state.gainMode = s.gainMode;
            state.gain = s.gain;
            state.a = s.a;
            state.d = s.d;
            state.s = s.s;
            state.r = s.r;
            state.d2 = s.d2;
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final DivPitchTable[] wavePitchTable = new DivPitchTable[16];

    private int globalVolL, globalVolR;
    private int noiseFreq;
    private int echoVolL, echoVolR, echoFeedback;
    private int dryVolL, dryVolR;
    private final int[] echoFIR = new int[8];
    private int echoDelay;
    private int sampleTableBase = 0x400;
    private boolean writeControl, writeNoise, writePitchMod, writeEcho, writeDryVol;
    private boolean echoOn;

    private boolean initEchoOn;
    private int initEchoVolL, initEchoVolR, initEchoFeedback, initEchoDelay, initEchoMask;
    private final int[] initEchoFIR = new int[8];
    private boolean interpolationOff, antiClick;

    /** the ram as furnace leaves it after rendering the samples */
    private final byte[] copyOfSampleMem = new byte[65536];
    /** the ram as the dispatch has written it */
    private final byte[] sampleMem = new byte[65536];
    private int sampleMemLen;
    private final int[] sampleOff = new int[32768];

    public PlatformSNES() {
        for (int i = 0; i < 16; i++) wavePitchTable[i] = new DivPitchTable();
    }

    private int sampleTableAddr(int c) {
        return sampleTableBase + c * 4;
    }

    private int waveTableAddr(int c) {
        return sampleTableBase + 8 * 4 + c * 9 * 16;
    }

    private void chWrite(int c, int a, int v) {
        rWrite(a + c * 16, v & 0xff);
    }

    private void rWriteDelay(int a, int v, int d) {
        rWrite((d << 8) | a, v & 0xff);
    }

    /** furnace's S-DSP, playing {@link #sampleMem} in place */
    private final SpcDsp dsp = new SpcDsp();
    /** the register writes the DSP is yet to get: register, value, the samples to hold after it */
    private final java.util.ArrayDeque<int[]> writes = new java.util.ArrayDeque<>();
    private int delay;

    /** rWrite/rWriteDelay: queued for the DSP, the delay above the register; ram writes are in place already */
    @Override
    protected void rWrite(int addr, int v) {
        if (!skipRegisterWrites && (addr & RAM) == 0) writes.add(new int[] {addr & 0x7f, v & 0xff, (addr >> 8) & 0xff});
        super.rWrite(addr, v);
    }

    @Override
    public boolean hasAcquire() {
        return true;
    }

    /** furnace's DSP (the accurate one) is not libgme's, which the VGM path has */
    @Override
    public boolean preferDirect() {
        return true;
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    /** acquire: a queued write when the last one's hold is over, then 32 DSP clocks a sample */
    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            if (--delay <= 0) {
                delay = 0;
                int[] w = writes.poll();
                if (w != null) {
                    dsp.write(w[0], w[1]);
                    delay = w[2];
                }
            }
            dsp.run(32);
            buf[0][h] = (short) dsp.outL;
            buf[1][h] = (short) dsp.outR;
        }
    }

    private void ramWrite(int addr, int v) {
        addr &= 0xffff;
        sampleMem[addr] = (byte) v;
        rWrite(RAM | addr, v & 0xff);
    }

    @Override
    public void tick(boolean sysTick) {
        // KON/KOFF can't be written several times per one sample, so they have to be accumulated
        int kon = 0;
        int koff = 0;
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
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.std.duty.had) {
                noiseFreq = c.std.duty.val;
                writeControl = true;
            }
            if (c.useWave && c.std.wave.had) {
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
            if (c.std.panL.had) {
                c.panL = c.std.panL.val & 0x7f;
            }
            if (c.std.panR.had) {
                c.panR = c.std.panR.val & 0x7f;
            }
            boolean hasInverted = false;
            if (c.std.ex1.had) {
                int v = c.std.ex1.val;
                if (c.invertL != ((v & 16) != 0)) {
                    c.invertL = (v & 16) != 0;
                    hasInverted = true;
                }
                if (c.invertR != ((v & 8) != 0)) {
                    c.invertR = (v & 8) != 0;
                    hasInverted = true;
                }
                if (c.pitchMod != ((v & 4) != 0)) {
                    c.pitchMod = (v & 4) != 0;
                    writePitchMod = true;
                }
                if (c.echo != ((v & 2) != 0)) {
                    c.echo = (v & 2) != 0;
                    writeEcho = true;
                }
                if (c.noise != ((v & 1) != 0)) {
                    c.noise = (v & 1) != 0;
                    writeNoise = true;
                }
            }
            if (c.std.vol.had || c.std.panL.had || c.std.panR.had || hasInverted) {
                c.shallWriteVol = true;
            }
            if (c.std.ex2.had) {
                int v = c.std.ex2.val;
                if ((v & 0x80) != 0) {
                    c.state.gainMode = switch (v & 0x60) {
                        case 0x00 -> DivInstrument.SNES.GAIN_MODE_DEC_LINEAR;
                        case 0x20 -> DivInstrument.SNES.GAIN_MODE_DEC_LOG;
                        case 0x40 -> DivInstrument.SNES.GAIN_MODE_INC_LINEAR;
                        default -> DivInstrument.SNES.GAIN_MODE_INC_INVLOG;
                    };
                    c.state.gain = v & 31;
                } else {
                    c.state.gainMode = DivInstrument.SNES.GAIN_MODE_DIRECT;
                    c.state.gain = v & 127;
                }
                c.shallWriteEnv = true;
            }
            if (c.setPos) {
                // force keyon
                c.keyOn = true;
                c.setPos = false;
            } else {
                c.audPos = 0;
            }
            if (c.useWave && c.active) {
                if (c.ws.tick()) {
                    updateWave(i);
                }
            }
        }
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            if (c.freqChanged || c.keyOn || c.keyOff) {
                DivSample s = parent.getSample(c.sample);
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq > 16383) c.freq = 16383;
                }
                if (c.keyOn) {
                    int start, end, loop;
                    int tabAddr = sampleTableAddr(i);
                    if (c.useWave) {
                        start = waveTableAddr(i);
                        loop = start;
                    } else if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                        start = sampleOff[c.sample];
                        int lengthBRR = s.length[DivSample.DEPTH_BRR];
                        end = Math.min(start + Math.max(lengthBRR + ((s.loop && s.depth != DivSample.DEPTH_BRR) ? 9 : 0), 1), getSampleMemCapacity(0));
                        loop = Math.max(start, end - 1);
                        if (c.audPos > 0) {
                            start = start + Math.min(c.audPos / 16 * 9, end - start);
                        }
                        if (s.isLoopable()) {
                            loop = ((s.depth != DivSample.DEPTH_BRR) ? 9 : 0) + start + ((s.loopStart / 16) * 9);
                        }
                    } else {
                        start = 0;
                        loop = 0;
                    }
                    ramWrite(tabAddr, start & 0xff);
                    ramWrite(tabAddr + 1, (start >> 8) & 0xff);
                    ramWrite(tabAddr + 2, loop & 0xff);
                    ramWrite(tabAddr + 3, (loop >> 8) & 0xff);
                    kon |= 1 << i;
                    koff |= 1 << i;
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    if (c.state.sus == 0) {
                        koff |= 1 << i;
                    }
                    c.keyOff = false;
                }
                if (c.freqChanged) {
                    chWrite(i, 2, c.freq & 0xff);
                    chWrite(i, 3, c.freq >> 8);
                    c.freqChanged = false;
                }
            }
        }
        if (koff != 0) {
            if (antiClick) {
                for (int i = 0; i < 8; i++) {
                    if ((koff & (1 << i)) != 0) {
                        chWrite(i, 5, 0);
                        chWrite(i, 7, 0x9f);
                        chan[i].shallWriteEnv = true;
                    }
                }
                rWriteDelay(0x7e, 0, 64);
            }
            rWriteDelay(0x5c, koff, 8);
        }
        if (writeControl) {
            rWrite(0x6c, (noiseFreq & 0x1f) | (echoOn ? 0 : 0x20));
            writeControl = false;
        }
        if (writeNoise) {
            int bits = 0;
            for (int i = 0; i < 8; i++) if (chan[i].noise) bits |= 1 << i;
            rWrite(0x3d, bits);
            writeNoise = false;
        }
        if (writePitchMod) {
            int bits = 0;
            for (int i = 0; i < 8; i++) if (chan[i].pitchMod) bits |= 1 << i;
            rWrite(0x2d, bits);
            writePitchMod = false;
        }
        if (writeEcho) {
            int bits = 0;
            for (int i = 0; i < 8; i++) if (chan[i].echo) bits |= 1 << i;
            rWrite(0x4d, bits);
            writeEcho = false;
        }
        if (writeDryVol) {
            rWrite(0x0c, dryVolL & 0xff);
            rWrite(0x1c, dryVolR & 0xff);
            writeDryVol = false;
        }
        for (int i = 0; i < 8; i++) {
            if (chan[i].shallWriteEnv) {
                writeEnv(i);
                chan[i].shallWriteEnv = false;
            }
        }
        if (koff != 0) {
            rWriteDelay(0x5c, 0, 8);
        }
        for (int i = 0; i < 8; i++) {
            if (chan[i].shallWriteVol) {
                writeOutVol(i);
                chan[i].shallWriteVol = false;
            }
        }
        if (kon != 0) {
            rWrite(0x4c, kon);
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SNES);
                int value = c.value;
                if (ins.amiga.useWave) {
                    ch.useWave = true;
                    ch.wtLen = ins.amiga.waveLen + 1;
                    ch.pitchTable = wavePitchTable[((ch.wtLen >> 4) - 1) & 15];
                    if (ch.insChanged) {
                        if (ch.wave < 0) {
                            ch.wave = 0;
                        }
                        ch.ws.setWidth(ch.wtLen);
                        ch.ws.changeWave1(ch.wave);
                    }
                    ch.ws.init(ins, ch.wtLen, 15, ch.insChanged);
                } else {
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(ch.sample);
                        value = ins.amiga.getFreq(value);
                    }
                    ch.useWave = false;
                }
                if (ch.useWave || ch.sample < 0 || ch.sample >= parent.song.sample.size()) {
                    ch.sample = -1;
                }
                if (ch.insChanged) {
                    ch.setState(ins.snes);
                }
                ch.active = true;
                if (ch.insChanged || ch.state.sus != 0) {
                    ch.shallWriteEnv = true;
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    if (ch.outVol != ch.vol) ch.shallWriteVol = true;
                    ch.outVol = ch.vol;
                }
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.keyOn = false;
                if (ch.state.sus != 0) {
                    ch.shallWriteEnv = true;
                } else {
                    ch.macroInit(null);
                }
                break;
            case NOTE_OFF_ENV:
                ch.active = false;
                ch.keyOff = true;
                ch.keyOn = false;
                if (ch.state.sus != 0) {
                    ch.shallWriteEnv = true;
                }
                ch.std.release();
                break;
            case ENV_RELEASE:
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
                        ch.shallWriteVol = true;
                    }
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PANNING:
                ch.panL = c.value >> 1;
                ch.panR = c.value2 >> 1;
                ch.shallWriteVol = true;
                break;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                if (!ch.useWave) break;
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
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SNES));
                }
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                ch.audPos = c.value;
                ch.setPos = true;
                break;
            case STD_NOISE_MODE:
                ch.noise = c.value != 0;
                writeNoise = true;
                break;
            case SNES_PITCH_MOD:
                ch.pitchMod = c.value != 0;
                writePitchMod = true;
                break;
            case SNES_INVERT:
                ch.invertL = (c.value >> 4) != 0;
                ch.invertR = (c.value & 15) != 0;
                ch.shallWriteVol = true;
                break;
            case SNES_GAIN_MODE:
                if (c.value != 0) {
                    ch.state.useEnv = false;
                    switch (c.value) {
                        case 1 -> ch.state.gainMode = DivInstrument.SNES.GAIN_MODE_DIRECT;
                        case 2 -> ch.state.gainMode = DivInstrument.SNES.GAIN_MODE_DEC_LINEAR;
                        case 3 -> ch.state.gainMode = DivInstrument.SNES.GAIN_MODE_DEC_LOG;
                        case 4 -> ch.state.gainMode = DivInstrument.SNES.GAIN_MODE_INC_LINEAR;
                        case 5 -> ch.state.gainMode = DivInstrument.SNES.GAIN_MODE_INC_INVLOG;
                        default -> {}
                    }
                } else {
                    ch.state.useEnv = true;
                }
                ch.shallWriteEnv = true;
                break;
            case SNES_GAIN:
                if (ch.state.gainMode == DivInstrument.SNES.GAIN_MODE_DIRECT) {
                    ch.state.gain = c.value & 0x7f;
                } else {
                    ch.state.gain = c.value & 0x1f;
                }
                if (!ch.state.useEnv) ch.shallWriteEnv = true;
                break;
            case STD_NOISE_FREQ:
                noiseFreq = c.value & 0x1f;
                writeControl = true;
                break;
            case FM_AR:
                ch.state.a = c.value & 15;
                if (ch.state.useEnv) ch.shallWriteEnv = true;
                break;
            case FM_DR:
                ch.state.d = c.value & 7;
                if (ch.state.useEnv) ch.shallWriteEnv = true;
                break;
            case FM_SL:
                ch.state.s = c.value & 7;
                if (ch.state.useEnv) ch.shallWriteEnv = true;
                break;
            case FM_RR:
                ch.state.r = c.value & 0x1f;
                if (ch.state.useEnv) ch.shallWriteEnv = true;
                break;
            case SNES_ECHO:
                ch.echo = c.value != 0;
                writeEcho = true;
                break;
            case SNES_ECHO_DELAY: {
                echoDelay = c.value & 15;
                int esa = 0xf8 - (echoDelay << 3);
                if (echoOn) {
                    rWrite(0x6d, esa);
                    rWrite(0x7d, echoDelay);
                }
                break;
            }
            case SNES_ECHO_ENABLE:
                echoOn = c.value != 0;
                initEcho();
                break;
            case SNES_ECHO_FEEDBACK:
                echoFeedback = c.value;
                if (echoOn) rWrite(0x0d, echoFeedback & 0xff);
                break;
            case SNES_ECHO_FIR:
                echoFIR[c.value & 7] = c.value2;
                if (echoOn) rWrite(0x0f + ((c.value & 7) << 4), echoFIR[c.value & 7] & 0xff);
                break;
            case SNES_ECHO_VOL_LEFT:
                echoVolL = c.value;
                if (echoOn) rWrite(0x2c, echoVolL & 0xff);
                break;
            case SNES_ECHO_VOL_RIGHT:
                echoVolR = c.value;
                if (echoOn) rWrite(0x3c, echoVolR & 0xff);
                break;
            case SNES_GLOBAL_VOL_LEFT:
                dryVolL = c.value;
                writeDryVol = true;
                break;
            case SNES_GLOBAL_VOL_RIGHT:
                dryVolR = c.value;
                writeDryVol = true;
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

    private void updateWave(int ch) {
        // due to the overflow bug in hardware's resampler, the written amplitude here is half of maximum
        int pos = waveTableAddr(ch);
        for (int i = 0; i < chan[ch].wtLen / 16; i++) {
            ramWrite(pos++, 0xb0);
            for (int j = 0; j < 8; j++) {
                int nibble1 = (chan[ch].ws.output[i * 16 + j * 2] - 8) & 15;
                int nibble2 = (chan[ch].ws.output[i * 16 + j * 2 + 1] - 8) & 15;
                ramWrite(pos++, (nibble1 << 4) | nibble2);
            }
        }
        ramWrite(pos - 9, 0xb3); // mark loop
    }

    private void writeOutVol(int ch) {
        int outL = 0;
        int outR = 0;
        if (!isMuted[ch]) {
            outL = (globalVolL * ((chan[ch].outVol * chan[ch].panL) / 127)) / 127;
            outR = (globalVolR * ((chan[ch].outVol * chan[ch].panR) / 127)) / 127;
            if (chan[ch].invertL) outL = -outL;
            if (chan[ch].invertR) outR = -outR;
        }
        chWrite(ch, 0, outL);
        chWrite(ch, 1, outR);
    }

    private void writeEnv(int ch) {
        DivInstrument.SNES st = chan[ch].state;
        if (st.useEnv) {
            if (st.sus != 0) {
                if (chan[ch].active) {
                    chWrite(ch, 5, st.a | (st.d << 4) | 0x80);
                    chWrite(ch, 6, (st.s << 5) | (st.d2 & 31));
                } else {
                    switch (st.sus) {
                        case 1 -> { // dec linear
                            chWrite(ch, 7, 0x80 | st.r);
                            chWrite(ch, 5, 0);
                        }
                        case 2 -> { // dec exp
                            chWrite(ch, 7, 0xa0 | st.r);
                            chWrite(ch, 5, 0);
                        }
                        case 3 -> // update r
                                chWrite(ch, 6, (st.s << 5) | (st.r & 31));
                        default -> {}
                    }
                }
            } else {
                chWrite(ch, 5, st.a | (st.d << 4) | 0x80);
                chWrite(ch, 6, st.r | (st.s << 5));
            }
        } else {
            chWrite(ch, 5, 0);
            switch (st.gainMode) {
                case DivInstrument.SNES.GAIN_MODE_DIRECT -> chWrite(ch, 7, st.gain & 127);
                case DivInstrument.SNES.GAIN_MODE_DEC_LINEAR -> chWrite(ch, 7, 0x80 | (st.gain & 31));
                case DivInstrument.SNES.GAIN_MODE_INC_LINEAR -> chWrite(ch, 7, 0xc0 | (st.gain & 31));
                case DivInstrument.SNES.GAIN_MODE_DEC_LOG -> chWrite(ch, 7, 0xa0 | (st.gain & 31));
                case DivInstrument.SNES.GAIN_MODE_INC_INVLOG -> chWrite(ch, 7, 0xe0 | (st.gain & 31));
                default -> {}
            }
        }
    }

    private void initEcho() {
        int esa = 0xf8 - (echoDelay << 3);
        int control = (noiseFreq & 0x1f) | (echoOn ? 0 : 0x20);
        if (echoOn) {
            rWrite(0x6d, esa);
            rWrite(0x7d, echoDelay);
            rWrite(0x0d, echoFeedback & 0xff);
            rWrite(0x2c, echoVolL & 0xff);
            rWrite(0x3c, echoVolR & 0xff);
            for (int i = 0; i < 8; i++) {
                rWrite(0x0f + (i << 4), echoFIR[i] & 0xff);
            }
            rWrite(0x6c, control);
        } else {
            rWrite(0x2c, 0);
            rWrite(0x3c, 0);
            rWrite(0x6c, control);
            rWrite(0x7d, 0);
            rWrite(0x6d, 0xff);
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        chan[ch].shallWriteVol = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 8; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].sample = -1;
            if (chan[i].active && chan[i].useWave) {
                updateWave(i);
            }
            writeOutVol(i);
        }
        writeControl = true;
        writeNoise = true;
        writePitchMod = true;
        writeEcho = true;
        initEcho();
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
        delay = 0;
        System.arraycopy(copyOfSampleMem, 0, sampleMem, 0, 65536);
        dsp.init(sampleMem);
        dsp.setupInterpolation(!interpolationOff);
        sampleTableBase = 0x400;
        rWrite(0x5d, sampleTableBase >> 8);
        rWrite(0x0c, 127); // global volume left
        rWrite(0x1c, 127); // global volume right
        rWrite(0x6c, 0); // get DSP out of reset
        for (int i = 0; i < 8; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = wavePitchTable[1]; // default
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent, 0);
            chan[i].ws.init(null, 32, 15, false);
            writeOutVol(i);
            chWrite(i, 4, i); // source number
        }
        writeControl = false;
        writeNoise = false;
        writePitchMod = false;
        writeEcho = true;
        writeDryVol = false;
        dryVolL = 127;
        dryVolR = 127;
        echoDelay = initEchoDelay;
        echoFeedback = initEchoFeedback;
        System.arraycopy(initEchoFIR, 0, echoFIR, 0, 8);
        echoVolL = initEchoVolL;
        echoVolR = initEchoVolR;
        echoOn = initEchoOn;
        for (int i = 0; i < 8; i++) {
            if ((initEchoMask & (1 << i)) != 0) {
                chan[i].echo = true;
            }
        }
        initEcho();
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 8; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 8; i++) {
            if (chan[i].useWave && chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                if (chan[i].active) {
                    updateWave(i);
                }
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 8; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE, 0x3fff, false, linear, sample);
        if (sample == -1) {
            for (int i = 0; i < 16; i++) {
                wavePitchTable[i].init(parent.song.tuning, chipClock, CHIP_FREQBASE * (1 + i) / 2.0, 0x3fff, false, linear);
            }
        }
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3fff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? copyOfSampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? (0xf800 - echoDelay * 2048) : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        Arrays.fill(copyOfSampleMem, (byte) 0);
        Arrays.fill(sampleOff, 0);

        // skip past sample table and wavetable buffer
        int memPos = sampleTableBase + 8 * 4 + 8 * 9 * 16;
        int sampleTablePos = memPos;

        int maxSample = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            if (parent.song.sample.get(i).renderOn[0][sysID]) maxSample = i;
        }
        memPos += (maxSample + 1) * 4;

        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            int lengthBRR = s.length[DivSample.DEPTH_BRR];
            int length = lengthBRR + ((s.loop && s.depth != DivSample.DEPTH_BRR) ? 9 : 0);
            int actualLength = Math.min((getSampleMemCapacity(0) - memPos) / 9 * 9, length);
            byte[] brr = s.data[DivSample.DEPTH_BRR];
            if (actualLength > 0 && brr != null) {
                sampleOff[i] = memPos;
                System.arraycopy(brr, 0, copyOfSampleMem, memPos, Math.min(actualLength, brr.length));
                // inject loop if needed
                if (s.loop) {
                    copyOfSampleMem[memPos + actualLength - 9] |= 3;
                } else {
                    copyOfSampleMem[memPos + actualLength - 9] &= ~3;
                    copyOfSampleMem[memPos + actualLength - 9] |= 1;
                }
                memPos += actualLength;
            }
            if (actualLength < length) {
                // terminate the sample
                copyOfSampleMem[memPos - 9] = 1;
                break;
            }
        }
        sampleMemLen = memPos;

        // finish sample table
        for (int i = 0; i <= maxSample && i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            int p = sampleTablePos + i * 4;
            if (!s.renderOn[0][sysID]) {
                copyOfSampleMem[p] = copyOfSampleMem[p + 1] = copyOfSampleMem[p + 2] = copyOfSampleMem[p + 3] = 0;
                continue;
            }
            int start = sampleOff[i];
            int lengthBRR = s.length[DivSample.DEPTH_BRR];
            int end = Math.min(start + Math.max(lengthBRR + ((s.loop && s.depth != DivSample.DEPTH_BRR) ? 9 : 0), 1), getSampleMemCapacity(0));
            int loop = Math.max(start, end - 1);
            if (s.isLoopable()) {
                loop = ((s.depth != DivSample.DEPTH_BRR) ? 9 : 0) + start + ((s.loopStart / 16) * 9);
            }
            copyOfSampleMem[p] = (byte) start;
            copyOfSampleMem[p + 1] = (byte) (start >> 8);
            copyOfSampleMem[p + 2] = (byte) loop;
            copyOfSampleMem[p + 3] = (byte) (loop >> 8);
        }
        System.arraycopy(copyOfSampleMem, 0, sampleMem, 0, 65536);
    }

    @Override
    public void setFlags(DivConfig flags) {
        globalVolL = 127 - flags.getInt("volScaleL", 0);
        globalVolR = 127 - flags.getInt("volScaleR", 0);
        initEchoOn = flags.getBool("echo", false);
        initEchoVolL = flags.getInt("echoVolL", 127);
        initEchoVolR = flags.getInt("echoVolR", 127);
        initEchoDelay = flags.getInt("echoDelay", 0) & 15;
        initEchoFeedback = flags.getInt("echoFeedback", 0);
        initEchoFIR[0] = flags.getInt("echoFilter0", 127);
        for (int i = 1; i < 8; i++) initEchoFIR[i] = flags.getInt("echoFilter" + i, 0);
        initEchoMask = flags.getInt("echoMask", 0);
        interpolationOff = flags.getBool("interpolationOff", false);
        antiClick = flags.getBool("antiClick", true);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        sampleMemLen = 0;
        chipClock = 1024000;
        rate = chipClock / 32;
        for (int i = 0; i < 8; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 8;
    }
}
