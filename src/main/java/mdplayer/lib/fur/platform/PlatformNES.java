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
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.nes.PuNesApu;
import mdplayer.lib.nes5e01.I5E01Apu;
import mdplayer.lib.nes5e01.I5E01Dmc;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * Ricoh 2A03 (port of platform/nes.cpp): a register dump for the VGM. The 5E01, which has no VGM
 * form, also plays here by NSFPlay's 5E01 cores (the useNP and isE path of furnace) through
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformNES extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;

    private static final int DPCM_MEM = 262144;

    static class Channel extends SharedChannel {
        int prevFreq = 65535;
        int duty, sweep = 8, envMode = 3, len = 0x1f;
        boolean sweepChanged, setPos;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private static final int[] NOISE_TABLE = new int[253];

    static {
        int[] head = {
                6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 5, 4,
                15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4,
                15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4,
                3, 2, 1, 0, 11, 10, 9, 8, 7, 6, 5, 4,
                15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4,
                3, 2, 1, 0, 11, 10, 9, 8, 7, 6, 5, 4,
                15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4,
                3, 2, 1, 0, 11, 10, 9, 8, 7, 6, 5, 4,
        };
        Arrays.fill(NOISE_TABLE, 15);
        System.arraycopy(head, 0, NOISE_TABLE, 0, head.length);
    }

    private final Channel[] chan = new Channel[5];
    private final boolean[] isMuted = new boolean[5];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private int dacRate, dpcmPos;
    private int dacPos;
    private int dacSample;
    private final byte[] dpcmMem = new byte[DPCM_MEM];
    private int dpcmMemLen;
    private final int[] sampleOffDPCM = new int[32768];
    private final boolean[] sampleLoaded = new boolean[32768];
    private int dpcmBank;
    private int apuType;
    private int linearCount;
    private int nextDPCMFreq, nextDPCMDelta, lastDPCMFreq;
    private boolean dpcmMode, dpcmModeDefault, resetSweep, goingToLoop, countMode;
    /** 5E01 */
    private boolean isE;
    private I5E01Apu e1;
    private I5E01Dmc e2;
    /** the plain NES's core, furnace's default (puNES) */
    private PuNesApu nes;
    /** the register writes the 5E01 cores are yet to get, addr << 8 | value, one a sample */
    private final ArrayDeque<Integer> writes = new ArrayDeque<>();
    private int dacPeriod, dacAntiClick;
    private boolean dacAntiClickOn;
    private final int[] out1 = new int[2], out2 = new int[2];

    public void set5E01(boolean use) {
        isE = use;
    }

    @Override
    public boolean hasAcquire() {
        return true;
    }

    /** the plain NES plays on puNES, as level changes */
    @Override
    public boolean hasAcquireDirect() {
        return !isE;
    }

    /** furnace's NES cores differ from the VGM players' (and theirs carry a DC offset) */
    @Override
    public boolean preferDirect() {
        return true;
    }

    @Override
    protected void rWrite(int addr, int value) {
        if (!skipRegisterWrites) writes.add((addr << 8) | (value & 0xff));
        super.rWrite(addr, value);
    }

    private int readDMC(int addr) {
        return dpcmMem[(addr & 0x3fff) | ((dpcmBank & 15) << 14)] & 0xff;
    }

    private void doWrite(int ts, int addr, int data) {
        if (isE) {
            e1.write(addr, data);
            e2.write(addr, data);
        } else {
            nes.write(ts, addr, data);
        }
    }

    /** furnace's doPCM: the PCM (not DPCM) mode plays a sample by $4011 writes */
    private void doPCM(int i, int pcmAdvance) {
        if (!dpcmMode && dacSample != -1) {
            dacPeriod += dacRate * pcmAdvance;
            if (dacPeriod >= rate) {
                DivSample s = parent.getSample(dacSample);
                byte[] d8 = s.data8();
                if (s.samples > 0 && d8 != null && dacPos < s.samples) {
                    if (!isMuted[4]) {
                        int next = ((((d8[dacPos] & 0xff) + 0x80) >> 1)) & 0xff;
                        if (dacAntiClickOn && dacAntiClick < next) {
                            dacAntiClick += 8;
                            doWrite(i, 0x4011, dacAntiClick);
                        } else {
                            dacAntiClickOn = false;
                            doWrite(i, 0x4011, next);
                        }
                    }
                    dacPos++;
                    if (s.isLoopable() && dacPos >= s.loopEnd) {
                        dacPos = s.loopStart;
                    } else if (dacPos >= s.samples) {
                        dacSample = -1;
                    }
                    dacPeriod -= rate;
                } else {
                    dacSample = -1;
                }
            }
        }
    }

    /** acquire_NSFPlayE */
    @Override
    public void acquire(short[][] buf, int len) {
        for (int i = 0; i < len; i++) {
            doPCM(i, 1);

            Integer w = writes.poll();
            if (w != null) doWrite(i, w >>> 8, w & 0xff);

            e1.tick(8);
            e2.tickFrameSequence(8);
            e2.tick(8);
            e1.render(out1);
            e2.render(out2);

            int sample = (out1[0] + out1[1] + out2[0] + out2[1]) << 1;
            buf[0][i] = (short) Math.clamp(sample, -32768, 32767);
        }
    }

    /** acquire_puNES: a queued write a chip clock, and while none is left, the PCM mode's writes */
    @Override
    public void acquireDirect(DeltaSink sink, int len) {
        nes.startFrame((time, delta) -> sink.delta(0, time, delta));
        for (int i = 0; i < len; i++) {
            // heuristic
            int pcmAdvance = 1;
            if (writes.isEmpty()) {
                if (dpcmMode || dacSample == -1) {
                    break;
                } else {
                    pcmAdvance = len - i;
                    if (dacRate > 0) {
                        int remainTime = (rate - dacPeriod + dacRate - 1) / dacRate;
                        if (remainTime < pcmAdvance) pcmAdvance = remainTime;
                        if (remainTime < 1) pcmAdvance = 1;
                    }
                }
            }
            if (!writes.isEmpty()) {
                pcmAdvance = 1;
                int w = writes.poll();
                doWrite(i, w >>> 8, w & 0xff);
            }
            i += pcmAdvance - 1;
            doPCM(i, pcmAdvance);
        }
        nes.tick(len);
    }

    private void applyMask() {
        if (!isE) {
            if (nes != null) for (int i = 0; i < 5; i++) nes.muted[i] = isMuted[i];
            return;
        }
        e1.setMask((isMuted[0] ? 1 : 0) | (isMuted[1] ? 2 : 0));
        e2.setMask((isMuted[2] ? 1 : 0) | (isMuted[3] ? 2 : 0) | (isMuted[4] ? 4 : 0));
    }

    private static int calcDPCMRate(int inRate) {
        if (inRate < 4450) return 0;
        if (inRate < 5000) return 1;
        if (inRate < 5400) return 2;
        if (inRate < 5900) return 3;
        if (inRate < 6650) return 4;
        if (inRate < 7450) return 5;
        if (inRate < 8100) return 6;
        if (inRate < 8800) return 7;
        if (inRate < 10200) return 8;
        if (inRate < 11700) return 9;
        if (inRate < 13300) return 10;
        if (inRate < 15900) return 11;
        if (inRate < 18900) return 12;
        if (inRate < 23500) return 13;
        if (inRate < 29000) return 14;
        return 15;
    }

    private void writeCtrl(int i) {
        Channel c = chan[i];
        rWrite(0x4000 + i * 4, (c.envMode << 4) | c.outVol | ((c.duty & 3) << 6));
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinearBroken(c.vol & 15, Math.min(15, c.std.vol.val), 15);
                if (c.outVol < 0) c.outVol = 0;
                if (i == 2) {
                    rWrite(0x4000 + i * 4, c.outVol == 0 ? 0 : linearCount);
                    c.freqChanged = true;
                } else {
                    writeCtrl(i);
                }
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (i == 3) {
                    c.baseFreq = parent.calcArp(c.note, c.std.arp.val);
                    if (c.baseFreq > 255 + 60) c.baseFreq = 255 + 60;
                    if (c.baseFreq < 60) c.baseFreq = 60;
                } else {
                    if (!c.inPorta) {
                        c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                    }
                }
                c.freqChanged = true;
            }
            if (c.std.duty.had) {
                c.duty = c.std.duty.val & 0xff;
                if (i == 3) {
                    if (parent.song.compatFlags.properNoiseLayout) {
                        c.duty &= 1;
                    } else if (c.duty > 1) {
                        c.duty = 1;
                    }
                }
                if (i != 2) {
                    writeCtrl(i);
                } else if (isE) {
                    rWrite(0x4000 + 9, c.duty);
                }
                if (i == 3) {
                    c.freqChanged = true;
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
            if (c.sweepChanged) {
                c.sweepChanged = false;
            }
            if (i < 3 && c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1) {
                    c.freqChanged = true;
                    c.prevFreq = -1;
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                if (i == 3) {
                    if (c.rawFreq) {
                        c.freq = (c.baseFreq + c.pitch2) & 15;
                    } else {
                        int ntPos = c.baseFreq - 60;
                        if (newArpStrat()) {
                            if (c.fixedArp) {
                                ntPos = c.baseNoteOverride - 60;
                            } else {
                                ntPos += c.arpOff;
                            }
                        }
                        ntPos += c.pitch2;
                        if (isE) {
                            c.freq = 31 - (ntPos & 31);
                        } else if (parent.song.compatFlags.properNoiseLayout) {
                            c.freq = 15 - (ntPos & 15);
                        } else {
                            if (ntPos < 0) ntPos = 0;
                            if (ntPos > 252) ntPos = 252;
                            c.freq = NOISE_TABLE[ntPos];
                        }
                    }
                } else {
                    c.freq = c.calcFreq();
                    if (!c.rawFreq) {
                        c.freq--;
                        if (c.freq > 2047) c.freq = 2047;
                        if (c.freq < 0) c.freq = 0;
                    }
                }
                if (c.keyOn) {
                    if (c.sweep != 0x08) {
                        c.prevFreq = -1;
                    }
                }
                if (c.keyOff) {
                    rWrite(0x4000 + i * 4, i == 2 ? 0x00 : 0x30);
                }
                if (i == 3) {
                    rWrite(0x4002 + i * 4, (c.duty << 7) | c.freq);
                    rWrite(0x4003 + i * 4, c.len << 3);
                } else {
                    rWrite(0x4002 + i * 4, c.freq & 0xff);
                    if ((c.prevFreq >> 8) != (c.freq >> 8) || i == 2) {
                        rWrite(0x4003 + i * 4, (c.len << 3) | (c.freq >> 8));
                    }
                    if (c.freq != 65535 && c.freq != 0) {
                        c.prevFreq = c.freq;
                    }
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }

        // PCM
        Channel p = chan[4];
        if (p.freqChanged || p.keyOn) {
            p.freq = p.calcFreq();
            if (p.rawFreq) {
                dacRate = 32000;
                nextDPCMFreq = p.freq;
            } else {
                dacRate = Math.min(p.freq, 48000);
            }
            if (p.keyOn) {
                if (dpcmMode && !skipRegisterWrites && dacSample >= 0 && dacSample < parent.song.sample.size()) {
                    DivSample s = parent.getSample(dacSample);
                    int dpcmAddr = sampleOffDPCM[dacSample] + (dacPos >> 3);
                    int dpcmLen = (s.length[DivSample.DEPTH_1BIT_DPCM] - (dacPos >> 3)) >> 4;
                    if (dpcmLen < 0) dpcmLen = 0;
                    if (dpcmLen > 255) dpcmLen = 255;
                    goingToLoop = s.isLoopable();
                    rWrite(0x4015, 15);
                    if (nextDPCMFreq >= 0) {
                        rWrite(0x4010, nextDPCMFreq | (goingToLoop ? 0x40 : 0));
                        nextDPCMFreq = -1;
                    } else {
                        rWrite(0x4010, calcDPCMRate(dacRate) | (goingToLoop ? 0x40 : 0));
                    }
                    if (nextDPCMDelta >= 0) {
                        rWrite(0x4011, nextDPCMDelta);
                        nextDPCMDelta = -1;
                    }
                    rWrite(0x4012, (dpcmAddr >> 6) & 0xff);
                    rWrite(0x4013, dpcmLen & 0xff);
                    rWrite(0x4015, 31);
                    if (dpcmBank != (dpcmAddr >> 14)) {
                        dpcmBank = dpcmAddr >> 14;
                        addWrite(0xffff0004, dpcmBank);
                    }

                    // the loop part is played from the address and length written after the start
                    if (s.loopEnd > s.loopStart && goingToLoop) {
                        int loopStartAddr = sampleOffDPCM[dacSample] + (s.loopStart >> 3);
                        int loopLen = (s.loopEnd - s.loopStart) >> 3;
                        rWrite(0x4012, (loopStartAddr >> 6) & 0xff);
                        rWrite(0x4013, (loopLen >> 4) & 0xff);
                    }
                }
            } else {
                if (nextDPCMFreq >= 0) {
                    rWrite(0x4010, nextDPCMFreq | (goingToLoop ? 0x40 : 0));
                    nextDPCMFreq = -1;
                } else {
                    rWrite(0x4010, calcDPCMRate(dacRate) | (goingToLoop ? 0x40 : 0));
                }
            }
            if (!dpcmMode) addWrite(0xffff0001, dacRate);

            p.keyOn = false;
            p.freqChanged = false;
        }

        nextDPCMFreq = -1;
    }

    private void resetDpcm() {
        dacSample = -1;
        rWrite(0x4015, 15);
        rWrite(0x4010, 0);
        rWrite(0x4012, 0);
        rWrite(0x4013, 0);
        rWrite(0x4015, 31);
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                if (c.chan == 4) {
                    DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_NES);
                    if (ins.type == DivInstrument.INS_NES) {
                        if (!dpcmMode) {
                            dpcmMode = true;
                            addWrite(0xffff0002, 0);
                            resetDpcm();
                        }
                        if (ins.amiga.useNoteMap) {
                            nextDPCMFreq = ins.amiga.getDPCMFreq(value);
                            if (nextDPCMFreq < 0 || nextDPCMFreq > 15) nextDPCMFreq = lastDPCMFreq;
                            lastDPCMFreq = nextDPCMFreq;
                            nextDPCMDelta = ins.amiga.getDPCMDelta(value);
                        } else {
                            if (value == NOTE_NULL) {
                                nextDPCMFreq = lastDPCMFreq;
                            } else if ((value & NOTE_RAW_FLAG) != 0) {
                                nextDPCMFreq = value & 15;
                            } else {
                                nextDPCMFreq = (value - 60) & 15;
                            }
                        }
                    }
                    if (value != NOTE_NULL) {
                        dacSample = ins.amiga.getSample(value);
                        ch.pitchTable = samplePitchTable.get(dacSample);
                        if (ins.type == DivInstrument.INS_AMIGA) {
                            ch.sampleNote = value;
                            value = ins.amiga.getFreq(value);
                            ch.sampleNoteDelta = value - ch.sampleNote;
                        }
                    } else if (ch.sampleNote != NOTE_NULL) {
                        dacSample = ins.amiga.getSample(ch.sampleNote);
                        ch.pitchTable = samplePitchTable.get(dacSample);
                        if (ins.type == DivInstrument.INS_AMIGA) {
                            value = ins.amiga.getFreq(ch.sampleNote);
                        }
                    }
                    if (dacSample < 0 || dacSample >= parent.song.sample.size()) {
                        dacSample = -1;
                        if (!dpcmMode) addWrite(0xffff0002, 0);
                        break;
                    } else {
                        if (!dpcmMode) addWrite(0xffff0000, dacSample);
                    }
                    if (ch.setPos) {
                        ch.setPos = false;
                    } else {
                        dacPos = 0;
                    }
                    dacPeriod = 0;
                    if (value != NOTE_NULL) {
                        if ((value & NOTE_RAW_FLAG) != 0) {
                            ch.baseFreq = value & ~NOTE_RAW_FLAG;
                            ch.rawFreq = true;
                        } else {
                            ch.baseFreq = (int) parent.calcBaseFreq(1, 1, value, false);
                            ch.rawFreq = false;
                        }
                        ch.freqChanged = true;
                        ch.note = value;
                    }
                    ch.active = true;
                    ch.keyOn = true;
                    break;
                } else if (c.chan == 3) {
                    if (value != NOTE_NULL) {
                        ch.baseFreq = value & ~NOTE_RAW_FLAG;
                        ch.rawFreq = (value & NOTE_RAW_FLAG) != 0;
                    }
                } else {
                    if (value != NOTE_NULL) {
                        ch.baseFreq = ch.calcBaseFreq(value);
                    }
                }
                if (value != NOTE_NULL) {
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_NES));
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (c.chan == 2) {
                    rWrite(0x4000 + c.chan * 4, linearCount);
                } else if (!parent.song.compatFlags.brokenOutVol2) {
                    rWrite(0x4000 + c.chan * 4, (ch.envMode << 4) | ch.vol | ((ch.duty & 3) << 6));
                }
                if (resetSweep && c.chan < 2) {
                    if (ch.sweep != 0x08 && !ch.sweepChanged) {
                        ch.sweep = 0x08;
                        ch.prevFreq = -1;
                        rWrite(0x4001 + c.chan * 4, ch.sweep);
                    }
                }
                break;
            }
            case NOTE_OFF:
                if (c.chan == 4) {
                    dacSample = -1;
                    addWrite(0xffff0002, 0);
                    if (dpcmMode && !skipRegisterWrites) rWrite(0x4015, 15);
                }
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
                if (c.chan > 3) break;
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                    }
                    if (ch.active) {
                        if (c.chan == 2) {
                            rWrite(0x4000 + c.chan * 4, linearCount);
                        } else {
                            rWrite(0x4000 + c.chan * 4, (ch.envMode << 4) | ch.vol | ((ch.duty & 3) << 6));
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
                int destFreq = ch.calcBaseFreq(c.value2 + ch.sampleNoteDelta);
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
                ch.duty = c.value & 0xff;
                if (c.chan == 3) {
                    ch.freqChanged = true;
                } else if (c.chan == 2 && isE) {
                    rWrite(0x4000 + 9, ch.duty);
                } else if (c.chan < 2) {
                    rWrite(0x4000 + c.chan * 4, (ch.active ? ((ch.envMode << 4) | ch.outVol) : 0x30) | ((ch.duty & 3) << 6));
                }
                break;
            case NES_SWEEP:
                if (c.chan > 1) break;
                if (c.value2 == 0) {
                    ch.sweep = 0x08;
                } else {
                    if (c.value == 0) { // down
                        ch.sweep = 0x88 | (c.value2 & 0x77);
                    } else { // up
                        ch.sweep = 0x80 | (c.value2 & 0x77);
                    }
                }
                rWrite(0x4001 + c.chan * 4, ch.sweep);
                ch.sweepChanged = true;
                break;
            case NES_ENV_MODE:
                ch.envMode = c.value & 3;
                if (c.chan == 3) {
                    ch.freqChanged = true;
                } else if (c.chan < 2) {
                    rWrite(0x4000 + c.chan * 4, (ch.active ? ((ch.envMode << 4) | ch.outVol) : 0x30) | ((ch.duty & 3) << 6));
                }
                break;
            case NES_LENGTH:
                if (c.chan >= 4) break;
                ch.len = c.value & 0x1f;
                ch.freqChanged = true;
                ch.prevFreq = -1;
                break;
            case NES_COUNT_MODE:
                countMode = c.value != 0;
                rWrite(0x4017, countMode ? 0x80 : 0);
                break;
            case NES_LINEAR_LENGTH:
                if (c.chan == 2) {
                    linearCount = c.value & 0xff;
                    if (ch.active) {
                        rWrite(0x4000 + c.chan * 4, ch.outVol == 0 ? 0 : linearCount);
                        ch.freqChanged = true;
                        ch.prevFreq = -1;
                    }
                }
                break;
            case NES_DMC:
                rWrite(0x4011, c.value & 0x7f);
                break;
            case SAMPLE_MODE:
                dpcmMode = c.value != 0;
                if (dpcmMode) addWrite(0xffff0002, 0);
                resetDpcm();
                break;
            case SAMPLE_FREQ: {
                boolean loops = parent.getSample(dacSample).isLoopable();
                if (dpcmMode) {
                    nextDPCMFreq = c.value & 15;
                    rWrite(0x4010, (c.value & 15) | (loops ? 0x40 : 0));
                }
                break;
            }
            case SAMPLE_POS:
                if (c.chan != 4) break;
                dacPos = c.value;
                dpcmPos = c.value;
                ch.setPos = true;
                if (ch.active) {
                    ch.keyOn = true;
                }
                break;
            case LEGATO:
                if (c.chan == 3) break;
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_NES));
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
        applyMask();
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 5; i++) {
            Channel c = chan[i];
            c.insChanged = true;
            c.prevFreq = 65535;
            if (i < 4) {
                if (i == 2) {
                    rWrite(0x4000 + i * 4, (c.outVol == 0 || !c.active) ? 0 : linearCount);
                } else {
                    rWrite(0x4000 + i * 4, (c.envMode << 4) | (c.active ? c.outVol : 0) | ((c.duty & 3) << 6));
                }
            }
        }
        rWrite(0x4001, chan[0].sweep);
        rWrite(0x4005, chan[1].sweep);
        rWrite(0x4017, countMode ? 0x80 : 0);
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
    public float getPostAmp() {
        return 2.0f;
    }

    @Override
    public void reset() {
        writes.clear();
        for (int i = 0; i < 5; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        if (dumpWrites) {
            rWrite(0x15, 0);
        }

        chan[4].pitchTable = samplePitchTable.get(-1);

        dacPos = 0;
        dpcmPos = 0;
        dacRate = 0;
        dacSample = -1;
        dpcmBank = 0;
        dpcmMode = dpcmModeDefault;
        goingToLoop = false;
        countMode = false;
        nextDPCMFreq = -1;
        nextDPCMDelta = -1;
        lastDPCMFreq = 15;
        linearCount = 255;
        dacPeriod = 0;

        if (isE) {
            e1.reset();
            e2.reset();
            applyMask();
        } else {
            nes.turnOn(apuType);
        }

        rWrite(0x4015, 0x1f);
        rWrite(0x4001, chan[0].sweep);
        rWrite(0x4005, chan[1].sweep);

        for (int i = 0; i < 4; i++) {
            if (i == 2) {
                rWrite(0x4000 + i * 4, 0);
            } else {
                rWrite(0x4000 + i * 4, (chan[i].envMode << 4) | ((chan[i].duty & 3) << 6));
            }
        }

        dacAntiClickOn = true;
        dacAntiClick = 0;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void setFlags(DivConfig flags) {
        int clockSel = flags.getInt("clockSel", 0);
        if (clockSel == 2) { // Dendy
            chipClock = (int) (COLOR_PAL * 2.0 / 5.0);
            apuType = 2;
        } else if (clockSel == 1) { // PAL
            chipClock = (int) (COLOR_PAL * 3.0 / 8.0);
            apuType = 1;
        } else { // NTSC
            chipClock = (int) (COLOR_NTSC / 2.0);
            apuType = 0;
        }
        if (isE) {
            e1.setClock(rate);
            e1.setRate(rate);
            e2.setClock(rate);
            e2.setRate(rate);
            e2.setPal(apuType == 1);
        }
        checkCustomClock(flags);
        rate = chipClock;
        if (isE) rate /= 8;

        dpcmModeDefault = flags.getBool("dpcmMode", true);
        resetSweep = flags.getBool("resetSweep", false);

        notifyPitchTable(-1);
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 5; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x800, true, linear);
        samplePitchTable.update(chan, parent.song.tuning, 1, 1, 32000, false, linear, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        if (ch >= 3) return 15;
        return 0x7ff;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? dpcmMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? DPCM_MEM : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? dpcmMemLen : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        Arrays.fill(dpcmMem, (byte) 0);
        Arrays.fill(sampleOffDPCM, 0);
        Arrays.fill(sampleLoaded, false);

        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOffDPCM[i] = 0;
                continue;
            }
            int lengthDPCM = s.length[DivSample.DEPTH_1BIT_DPCM];
            byte[] dataDPCM = s.data[DivSample.DEPTH_1BIT_DPCM];
            if (dataDPCM == null) lengthDPCM = 0;

            int paddedLen = (lengthDPCM + 63) & ~0x3f;
            if ((memPos & ~0x3fff) != ((memPos + paddedLen) & ~0x3fff)) {
                memPos = (memPos + 0x3fff) & ~0x3fff;
            }
            if (paddedLen > 4081) {
                paddedLen = 4096;
            }
            if (memPos >= DPCM_MEM) {
                logger.log(System.Logger.Level.WARNING, "out of DPCM memory for sample " + i);
                break;
            }
            if (memPos + paddedLen >= DPCM_MEM) {
                if (dataDPCM != null) System.arraycopy(dataDPCM, 0, dpcmMem, memPos, Math.min(dataDPCM.length, DPCM_MEM - memPos));
                logger.log(System.Logger.Level.WARNING, "out of DPCM memory for sample " + i);
            } else {
                if (dataDPCM != null) System.arraycopy(dataDPCM, 0, dpcmMem, memPos, Math.min(Math.min(lengthDPCM, paddedLen), dataDPCM.length));
                sampleLoaded[i] = true;
            }
            sampleOffDPCM[i] = memPos;
            memPos += paddedLen;
        }
        dpcmMemLen = memPos;
    }

    private static final System.Logger logger = System.getLogger(PlatformNES.class.getName());

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        if (isE) {
            e1 = new I5E01Apu();
            e1.setOption(I5E01Apu.OPT_NONLINEAR_MIXER, 1);
            e2 = new I5E01Dmc();
            e2.setOption(I5E01Dmc.OPT_NONLINEAR_MIXER, 1);
            e2.setMemory(this::readDMC);
            e2.setApu(e1);
        } else {
            nes = new PuNesApu(this::readDMC);
        }
        for (int i = 0; i < 5; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);

        dpcmMemLen = 0;
        dpcmBank = 0;
        addWrite(0xffff0004, dpcmBank);

        reset();
        return 5;
    }
}
