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
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * OKI MSM6295 (port of platform/msm6295.cpp, register dump only).
 * <p>
 * furnace's write delays only pace its own emulator; the dump has none.
 */
public class PlatformMSM6295 extends DivDispatch {

    static class Channel extends SharedChannel {
        int sample = -1;

        Channel(boolean linear) {
            super(8, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private byte[] adpcmMem;
    private int adpcmMemLen;
    private final int[] phraseBank = new int[32768];
    private final int[] phraseIndex = new int[32768];
    private final int[] phraseLength = new int[32768];
    private boolean rateSel, rateSelInit, isBanked;

    private void setPhrase(int c) {
        if (isBanked) {
            rWrite(16 + c, phraseBank[chan[c].sample]);
            rWrite(0, 0x80 | (c << 5) | phraseIndex[chan[c].sample]);
        } else {
            rWrite(0, 0x80 | chan[c].sample);
        }
    }

    private void writeRate() {
        rWrite(12, rateSel ? 0 : 1);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            if (!parent.song.compatFlags.disableSampleMacro) {
                c.std.next();
                if (c.std.vol.had) {
                    c.outVol = volScaleLogBroken(c.std.vol.val, c.vol, 8);
                }
                if (c.std.duty.had) {
                    if (rateSel != ((c.std.duty.val & 1) != 0)) {
                        rateSel = (c.std.duty.val & 1) != 0;
                        writeRate();
                    }
                }
                if (c.std.phaseReset.had) {
                    if (c.std.phaseReset.val != 0 && c.active) {
                        c.keyOn = true;
                    }
                }
            }
            if (c.keyOn || c.keyOff) {
                rWrite(0, 8 << i); // turn off
                if (c.active && !c.keyOff) {
                    if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                        setPhrase(i);
                        rWrite(0, (16 << i) | (8 - c.outVol)); // turn on
                    } else {
                        c.sample = -1;
                    }
                } else {
                    c.sample = -1;
                }
                c.keyOn = false;
                c.keyOff = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_FM);
                if (skipRegisterWrites) break;
                ch.macroInit(ins);
                if (!ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (c.value != NOTE_NULL) ch.sample = ins.amiga.getSample(c.value);
                if (ch.sample >= 0 && ch.sample < parent.song.sample.size()) {
                    if (c.value != NOTE_NULL) {
                        ch.note = c.value;
                    }
                    ch.active = true;
                    ch.keyOn = true;
                    rWrite(0, 8 << c.chan); // turn off
                    setPhrase(c.chan);
                    rWrite(0, (16 << c.chan) | (8 - ch.outVol)); // turn on
                }
                break;
            }
            case NOTE_OFF:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                rWrite(0, 8 << c.chan); // turn off
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                rWrite(0, 8 << c.chan); // turn off
                ch.std.release();
                break;
            case ENV_RELEASE:
                ch.std.release();
                break;
            case VOLUME:
                ch.vol = Math.min(8, c.value);
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                }
                ch.ins = c.value;
                break;
            case NOTE_PORTA:
                return 2;
            case SAMPLE_FREQ:
                rateSel = c.value != 0;
                writeRate();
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
            case GET_VOLMAX:
                return 8;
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
        }
        writeRate();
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
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 4; i++) {
            if (chan[i].ins == ins) chan[i].insChanged = true;
        }
    }

    private void softReset() {
        rWrite(0, 0x78); // disable all channels
        rWrite(12, 1); // select rate
    }

    @Override
    public void reset() {
        if (dumpWrites) {
            softReset();
        }
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(linear);
            chan[i].std.setEngine(parent);
            chan[i].vol = 8;
            chan[i].outVol = 8;
        }
        rateSel = rateSelInit;
        rWrite(12, rateSelInit ? 0 : 1);
        if (isBanked) {
            rWrite(14, 0x81);
        }
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return false;
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0;
    }

    private int getMaxSamples(int index) {
        return index == 0 ? (isBanked ? 8192 : 128) : 0;
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? adpcmMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? (isBanked ? 16777216 : 262144) : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? adpcmMemLen : 0;
    }

    private void copy(DivSample s, int memPos, int len) {
        byte[] d = s.data[DivSample.DEPTH_VOX];
        if (d != null) System.arraycopy(d, 0, adpcmMem, memPos, Math.min(len, d.length));
    }

    @Override
    public void renderSamples(int sysID) {
        int[] sampleOffVOX = new int[32768];
        adpcmMem = new byte[16777216];
        java.util.Arrays.fill(phraseBank, 0);
        java.util.Arrays.fill(phraseIndex, 0);
        java.util.Arrays.fill(phraseLength, 0);
        int cap = getSampleMemCapacity(0);

        int memPos = 128 * 8;
        int sampleCount = Math.min(parent.song.sample.size(), getMaxSamples(0));
        if (isBanked) {
            int bankInd = 0;
            int phraseInd = 0;
            for (int i = 0; i < sampleCount; i++) {
                DivSample s = parent.song.sample.get(i);
                if (!s.renderOn[0][sysID]) {
                    sampleOffVOX[i] = 0;
                    continue;
                }
                int paddedLen = s.length[DivSample.DEPTH_VOX];
                // fit to single bank size
                if (paddedLen > 65536 - 0x400) {
                    paddedLen = 65536 - 0x400;
                }
                // 32 phrase per bank
                if (phraseInd >= 32 || (memPos & 0xff0000) != ((memPos + paddedLen) & 0xff0000)) {
                    memPos = ((memPos + 0xffff) & 0xff0000) + 0x400;
                    bankInd++;
                    phraseInd = 0;
                }
                if (memPos >= cap) break;
                copy(s, memPos, Math.min(paddedLen, cap - memPos));
                sampleOffVOX[i] = memPos;
                phraseBank[i] = bankInd;
                phraseIndex[i] = phraseInd;
                phraseLength[i] = paddedLen;
                memPos += paddedLen;
                phraseInd++;
            }
            adpcmMemLen = memPos + 256;
            // phrase book
            for (int i = 0; i < sampleCount; i++) {
                int endPos = sampleOffVOX[i] + phraseLength[i];
                for (int b = 0; b < 4; b++) {
                    int bankedAddr = (phraseBank[i] << 16) + (b << 8) + (phraseIndex[i] * 8);
                    adpcmMem[bankedAddr] = (byte) b;
                    adpcmMem[bankedAddr + 1] = (byte) (sampleOffVOX[i] >> 8);
                    adpcmMem[bankedAddr + 2] = (byte) sampleOffVOX[i];
                    adpcmMem[bankedAddr + 3] = (byte) b;
                    adpcmMem[bankedAddr + 4] = (byte) (endPos >> 8);
                    adpcmMem[bankedAddr + 5] = (byte) endPos;
                }
            }
        } else {
            for (int i = 0; i < sampleCount; i++) {
                DivSample s = parent.song.sample.get(i);
                if (!s.renderOn[0][sysID]) {
                    sampleOffVOX[i] = 0;
                    continue;
                }
                int paddedLen = s.length[DivSample.DEPTH_VOX];
                if (memPos >= cap) break;
                copy(s, memPos, Math.min(paddedLen, cap - memPos));
                sampleOffVOX[i] = memPos;
                memPos += paddedLen;
            }
            adpcmMemLen = memPos + 256;
            // phrase book
            for (int i = 0; i < sampleCount; i++) {
                DivSample s = parent.song.sample.get(i);
                int endPos = sampleOffVOX[i] + s.length[DivSample.DEPTH_VOX];
                adpcmMem[i * 8] = (byte) (sampleOffVOX[i] >> 16);
                adpcmMem[1 + i * 8] = (byte) (sampleOffVOX[i] >> 8);
                adpcmMem[2 + i * 8] = (byte) sampleOffVOX[i];
                adpcmMem[3 + i * 8] = (byte) (endPos >> 16);
                adpcmMem[4 + i * 8] = (byte) (endPos >> 8);
                adpcmMem[5 + i * 8] = (byte) endPos;
            }
        }
    }

    @Override
    public void setFlags(DivConfig flags) {
        rateSelInit = flags.getBool("rateSel", false);
        isBanked = flags.getBool("isBanked", false);
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 1 -> 4224000 / 4;
            case 2 -> 4000000;
            case 3 -> 4224000;
            case 4 -> (int) COLOR_NTSC;
            case 5 -> (int) (COLOR_NTSC / 2.0);
            case 6 -> (int) (COLOR_NTSC * 2.0 / 7.0);
            case 7 -> (int) (COLOR_NTSC / 4.0);
            case 8 -> 4000000 / 2;
            case 9 -> 4224000 / 2;
            case 10 -> 875000;
            case 11 -> 937500;
            case 12 -> 1500000;
            case 13 -> 3000000;
            case 14 -> (int) (COLOR_NTSC / 3.0);
            case 15 -> 3200000;
            default -> 4000000 / 4;
        };
        checkCustomClock(flags);
        rate = chipClock / 3;
        if (rateSel != rateSelInit) {
            rWrite(12, rateSelInit ? 0 : 1);
            rateSel = rateSelInit;
        }
        rWrite(14, isBanked ? 0x81 : 0);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        adpcmMem = new byte[16777216];
        adpcmMemLen = 0;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 4; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 4;
    }
}
