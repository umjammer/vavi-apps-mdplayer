/*
 * ESFMu: emulator for the ESS "ESFM" enhanced OPL3 clone
 * Copyright (C) 2023 Kagamiin~
 *
 * This file includes code and data from the Nuked OPL3 project, copyright (C)
 * 2013-2023 Nuke.YKT. Its usage, modification and redistribution is allowed
 * under the terms of the GNU Lesser General Public License version 2.1 or
 * later.
 *
 * ESFMu is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation, either version 2.1
 * of the License, or (at your option) any later version.
 *
 * ESFMu is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with ESFMu. If not, see <https://www.gnu.org/licenses/>.
 */

package mdplayer.lib.esfm;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;


/**
 * The ESS ESFM, native mode only (a port of ESFMu as furnace bundles it, esfm.c and
 * esfm_registers.c). Furnace never leaves native mode, so the OPL3 compatible mode is not ported,
 * nor the timers, the test bits, or the speed-ups (the LFSR jump, the envelope fast paths, the
 * "fast" feedback), which only make the same samples sooner.
 * <p>
 * One sample is {@code clock / 288}. Writes go through ESFMu's write buffer as furnace's
 * {@code ESFM_write_reg_buffered_fast}: taken at the end of the next sample, a key on held one more
 * sample after a key off of the same channel.
 */
public class Esfm {

    /** 8 waves of 1024: bit 15 the sign, the rest a log attenuation */
    private static final short[] LOGSIN = new short[1024 * 8];

    private static final int[] EXPROM = {
            0xff4, 0xfea, 0xfde, 0xfd4, 0xfc8, 0xfbe, 0xfb4, 0xfa8, 0xf9e, 0xf92, 0xf88, 0xf7e, 0xf72, 0xf68, 0xf5c, 0xf52,
            0xf48, 0xf3e, 0xf32, 0xf28, 0xf1e, 0xf14, 0xf08, 0xefe, 0xef4, 0xeea, 0xee0, 0xed4, 0xeca, 0xec0, 0xeb6, 0xeac,
            0xea2, 0xe98, 0xe8e, 0xe84, 0xe7a, 0xe70, 0xe66, 0xe5c, 0xe52, 0xe48, 0xe3e, 0xe34, 0xe2a, 0xe20, 0xe16, 0xe0c,
            0xe04, 0xdfa, 0xdf0, 0xde6, 0xddc, 0xdd2, 0xdca, 0xdc0, 0xdb6, 0xdac, 0xda4, 0xd9a, 0xd90, 0xd88, 0xd7e, 0xd74,
            0xd6a, 0xd62, 0xd58, 0xd50, 0xd46, 0xd3c, 0xd34, 0xd2a, 0xd22, 0xd18, 0xd10, 0xd06, 0xcfe, 0xcf4, 0xcec, 0xce2,
            0xcda, 0xcd0, 0xcc8, 0xcbe, 0xcb6, 0xcae, 0xca4, 0xc9c, 0xc92, 0xc8a, 0xc82, 0xc78, 0xc70, 0xc68, 0xc60, 0xc56,
            0xc4e, 0xc46, 0xc3c, 0xc34, 0xc2c, 0xc24, 0xc1c, 0xc12, 0xc0a, 0xc02, 0xbfa, 0xbf2, 0xbea, 0xbe0, 0xbd8, 0xbd0,
            0xbc8, 0xbc0, 0xbb8, 0xbb0, 0xba8, 0xba0, 0xb98, 0xb90, 0xb88, 0xb80, 0xb78, 0xb70, 0xb68, 0xb60, 0xb58, 0xb50,
            0xb48, 0xb40, 0xb38, 0xb32, 0xb2a, 0xb22, 0xb1a, 0xb12, 0xb0a, 0xb02, 0xafc, 0xaf4, 0xaec, 0xae4, 0xade, 0xad6,
            0xace, 0xac6, 0xac0, 0xab8, 0xab0, 0xaa8, 0xaa2, 0xa9a, 0xa92, 0xa8c, 0xa84, 0xa7c, 0xa76, 0xa6e, 0xa68, 0xa60,
            0xa58, 0xa52, 0xa4a, 0xa44, 0xa3c, 0xa36, 0xa2e, 0xa28, 0xa20, 0xa18, 0xa12, 0xa0c, 0xa04, 0x9fe, 0x9f6, 0x9f0,
            0x9e8, 0x9e2, 0x9da, 0x9d4, 0x9ce, 0x9c6, 0x9c0, 0x9b8, 0x9b2, 0x9ac, 0x9a4, 0x99e, 0x998, 0x990, 0x98a, 0x984,
            0x97c, 0x976, 0x970, 0x96a, 0x962, 0x95c, 0x956, 0x950, 0x948, 0x942, 0x93c, 0x936, 0x930, 0x928, 0x922, 0x91c,
            0x916, 0x910, 0x90a, 0x904, 0x8fc, 0x8f6, 0x8f0, 0x8ea, 0x8e4, 0x8de, 0x8d8, 0x8d2, 0x8cc, 0x8c6, 0x8c0, 0x8ba,
            0x8b4, 0x8ae, 0x8a8, 0x8a2, 0x89c, 0x896, 0x890, 0x88a, 0x884, 0x87e, 0x878, 0x872, 0x86c, 0x866, 0x860, 0x85a,
            0x854, 0x850, 0x84a, 0x844, 0x83e, 0x838, 0x832, 0x82c, 0x828, 0x822, 0x81c, 0x816, 0x810, 0x80c, 0x806, 0x800
    };

    /** the exponent lookup by level, zero past the 13 bit clamp */
    private static final int[] EXPROM_SHIFTED = new int[0x2c00];

    private static final int[] MT = {1, 2, 4, 6, 8, 10, 12, 14, 16, 18, 20, 20, 24, 24, 30, 30};
    private static final int[][] EG_INCSTEP = {{0, 0, 0, 0}, {1, 0, 0, 0}, {1, 0, 1, 0}, {1, 1, 1, 0}};
    private static final int[] KSLROM = {0, 32, 40, 45, 48, 51, 53, 55, 56, 58, 59, 60, 61, 62, 63, 64};
    private static final int[] KSLSHIFT = {8, 1, 2, 0};

    static {
        try (InputStream is = Esfm.class.getResourceAsStream("logsinrom.bin")) {
            if (is == null) throw new IllegalStateException("logsinrom.bin");
            DataInputStream dis = new DataInputStream(is);
            for (int i = 0; i < LOGSIN.length; i++) LOGSIN[i] = dis.readShort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (int level = 0; level < 0x2c00; level++) {
            EXPROM_SHIFTED[level] = level > 0x1fff ? 0 : EXPROM[level & 0xff] >> (level >> 8);
        }
    }

    /** the chip revisions: the later ones overflow instead of clipping */
    public static final int REV_ES1868 = 0, REV_ES1869 = 1;

    private static final int EG_ATTACK = 0, EG_DECAY = 1, EG_SUSTAIN = 2, EG_RELEASE = 3;

    public static final int KEY_ON_REGS_START = 18 * 4 * 8;
    private static final int CONFIG_REG = 0x408;
    private static final int BASSDRUM_REG = 0x4bd;

    private static final int WRITEBUF_SIZE = 1024;

    final class Slot {
        final Channel channel;
        final int slotIdx;

        // registers
        final int[] outEnable = {-1, -1};
        int fNum, block, outputLevel, modInLevel, tLevel, mult, waveform, rhyNoise;
        int attackRate, decayRate, sustainLvl, releaseRate;
        boolean tremoloEn, tremoloDeep, vibratoEn, vibratoDeep, envSustaining, ksr;
        int ksl, envDelay;

        // internal
        int egPosition = 0x1ff, egKslOffset, egOutput = 0x1ff, keyscale;
        int output, feedbackBuf;
        int phaseAcc, phaseOut;
        boolean phaseReset, keyOnGate;
        int egState = EG_RELEASE;
        boolean egDelayRun, egDelayTransitioned10, egDelayTransitioned10Gate, egDelayTransitioned01, egDelayTransitioned01Gate;
        int egDelayCounter, egDelayCounterCompare;

        // caches
        int pgInc, egTlKsl, egKs;

        Slot(Channel channel, int slotIdx) {
            this.channel = channel;
            this.slotIdx = slotIdx;
            refreshCaches();
        }

        boolean keyOn() {
            return channel.channelIdx > 15 && (slotIdx & 2) != 0 ? channel.keyOn2 : channel.keyOn;
        }

        /** native mode: the first slot takes its feedback, the others the slot before */
        int modInput() {
            return slotIdx == 0 ? feedbackBuf : channel.slots[slotIdx - 1].output;
        }

        void refreshCaches() {
            int basefreq = (fNum << block) >> 1;
            pgInc = (basefreq * MT[mult]) >> 1;
            egTlKsl = (tLevel << 2) + (egKslOffset >> KSLSHIFT[ksl]);
            egKs = keyscale >> (ksr ? 0 : 2);
        }

        void updateKeyscale() {
            int k = (KSLROM[fNum >> 6] << 2) - ((0x08 - block) << 5);
            if (k < 0) k = 0;
            egKslOffset = k;
            keyscale = (block << 1) | ((fNum >> (8 + (keyscaleMode ? 0 : 1))) & 0x01);
            refreshCaches();
        }

        void write(int registerIdx, int data) {
            switch (registerIdx & 0x07) {
                case 0x00 -> {
                    tremoloEn = (data & 0x80) != 0;
                    vibratoEn = (data & 0x40) != 0;
                    envSustaining = (data & 0x20) != 0;
                    ksr = (data & 0x10) != 0;
                    mult = data & 0x0f;
                    refreshCaches();
                }
                case 0x01 -> {
                    ksl = data >> 6;
                    tLevel = data & 0x3f;
                    updateKeyscale();
                }
                case 0x02 -> {
                    attackRate = data >> 4;
                    decayRate = data & 0x0f;
                }
                case 0x03 -> {
                    sustainLvl = data >> 4;
                    releaseRate = data & 0x0f;
                }
                case 0x04 -> {
                    fNum = (fNum & 0x300) | data;
                    updateKeyscale();
                }
                case 0x05 -> {
                    if (envDelay < (data >> 5)) {
                        egDelayTransitioned01 = true;
                    } else if (envDelay > (data >> 5)) {
                        egDelayTransitioned10 = true;
                    }
                    envDelay = data >> 5;
                    block = (data >> 2) & 0x07;
                    fNum = (fNum & 0xff) | ((data & 0x03) << 8);
                    updateKeyscale();
                }
                case 0x06 -> {
                    tremoloDeep = (data & 0x80) != 0;
                    vibratoDeep = (data & 0x40) != 0;
                    outEnable[1] = (data & 0x20) != 0 ? -1 : 0;
                    outEnable[0] = (data & 0x10) != 0 ? -1 : 0;
                    modInLevel = (data >> 1) & 0x07;
                }
                case 0x07 -> {
                    outputLevel = data >> 5;
                    rhyNoise = (data >> 3) & 0x03;
                    waveform = data & 0x07;
                }
            }
        }

        void envelopeCalc() {
            boolean keyOn = keyOn();
            int reset = 0;
            int regRate = 0;

            egOutput = egPosition + egTlKsl;
            if (tremoloEn) {
                egOutput += tremolo >> ((tremoloDeep ? 0 : 2) + 2);
            }

            if (egDelayRun && egDelayCounter < 32768) {
                egDelayCounter++;
            }

            // triggers on key-on edge
            if (keyOn && !keyOnGate) {
                egDelayRun = true;
                egDelayCounter = 0;
                egDelayTransitioned01 = false;
                egDelayTransitioned01Gate = false;
                egDelayTransitioned10 = false;
                egDelayTransitioned10Gate = false;
                egDelayCounterCompare = 0;
                if (envDelay > 0) {
                    egDelayCounterCompare = 256 << envDelay;
                }
            } else if (!keyOn) {
                egDelayRun = false;
            }

            if ((egDelayTransitioned10 && !egDelayTransitioned10Gate) || (egDelayTransitioned01 && !egDelayTransitioned01Gate)) {
                egDelayCounterCompare = 0;
                if (envDelay > 0) {
                    egDelayCounterCompare = 256 << envDelay;
                }
                if (egDelayTransitioned10) {
                    egDelayTransitioned10Gate = true;
                }
                if (egDelayTransitioned01) {
                    egDelayTransitioned01Gate = true;
                }
            }

            boolean delayed = egDelayCounter >= egDelayCounterCompare;
            boolean keyOnSignal = keyOn && delayed;

            if (keyOn && egState == EG_RELEASE) {
                if (delayed) {
                    reset = 1;
                    regRate = attackRate;
                } else {
                    regRate = releaseRate;
                }
            } else {
                switch (egState) {
                    case EG_ATTACK -> regRate = attackRate;
                    case EG_DECAY -> regRate = decayRate;
                    case EG_SUSTAIN -> {
                        if (!envSustaining) regRate = releaseRate;
                    }
                    case EG_RELEASE -> regRate = releaseRate;
                }
            }
            keyOnGate = keyOn;
            phaseReset = reset != 0;
            boolean nonzero = regRate != 0;
            int rate = egKs + (regRate << 2);
            int rateHi = rate >> 2;
            int rateLo = rate & 0x03;
            if ((rateHi & 0x10) != 0) {
                rateHi = 0x0f;
            }
            int egShift = rateHi + egClocks;
            int shift = 0;
            if (nonzero) {
                if (rateHi < 12) {
                    if (egTick) {
                        switch (egShift) {
                            case 12 -> shift = 1;
                            case 13 -> shift = (rateLo >> 1) & 0x01;
                            case 14 -> shift = rateLo & 0x01;
                        }
                    }
                } else {
                    shift = (rateHi & 0x03) + EG_INCSTEP[rateLo][globalTimer & 0x03];
                    if ((shift & 0x04) != 0) {
                        shift = 0x03;
                    }
                    if (shift == 0) {
                        shift = egTick ? 1 : 0;
                    }
                }
            }
            int egRout = egPosition;
            int egInc = 0;
            boolean egOff = false;
            // instant attack
            if (reset != 0 && rateHi == 0x0f) {
                egRout = 0x00;
            }
            // envelope off
            if ((egPosition & 0x1f8) == 0x1f8) {
                egOff = true;
            }
            if (egState != EG_ATTACK && reset == 0 && egOff) {
                egRout = 0x1ff;
            }
            switch (egState) {
                case EG_ATTACK -> {
                    if (egPosition == 0) {
                        egState = EG_DECAY;
                    } else if (keyOnSignal && shift > 0 && rateHi != 0x0f) {
                        egInc = ~egPosition >> (4 - shift);
                    }
                }
                case EG_DECAY -> {
                    if ((egPosition >> 4) == sustainLvl) {
                        egState = EG_SUSTAIN;
                    } else if (!egOff && reset == 0 && shift > 0) {
                        egInc = 1 << (shift - 1);
                    }
                }
                default -> {
                    if (!egOff && reset == 0 && shift > 0) {
                        egInc = 1 << (shift - 1);
                    }
                }
            }
            egPosition = (egRout + egInc) & 0x1ff;
            // key off
            if (reset != 0) {
                egState = EG_ATTACK;
            }
            if (!keyOnSignal) {
                egState = EG_RELEASE;
            }
        }

        void phaseGenerate() {
            int phaseInc;
            if (vibratoEn) {
                int f = fNum;
                int range = (f >> 7) & 7;
                int vibpos = vibratoPos;
                if ((vibpos & 3) == 0) {
                    range = 0;
                } else if ((vibpos & 1) != 0) {
                    range >>= 1;
                }
                range >>= vibratoDeep ? 0 : 1;
                if ((vibpos & 4) != 0) {
                    range = -range;
                }
                f = (f + range) & 0xffff;
                int basefreq = (f << block) >> 1;
                phaseInc = (basefreq * MT[mult]) >> 1;
            } else {
                phaseInc = pgInc;
            }
            int phase = (phaseAcc >>> 9) & 0x3ff;
            if (phaseReset) {
                phaseAcc = 0;
            }
            phaseAcc += phaseInc;
            phaseAcc &= (1 << 19) - 1;
            phaseOut = phase;

            // noise mode (rhythm) sounds
            int noise = lfsr;
            if (slotIdx == 3 && rhyNoise != 0) {
                Slot prev = channel.slots[2];
                int hh2 = (phase >> 2) & 1;
                int hh3 = (phase >> 3) & 1;
                int hh7 = (phase >> 7) & 1;
                int hh8 = (phase >> 8) & 1;
                int tc3 = (prev.phaseOut >> 3) & 1;
                int tc5 = (prev.phaseOut >> 5) & 1;
                int rmXor = (hh2 ^ hh7) | (hh3 ^ tc5) | (tc3 ^ tc5);
                switch (rhyNoise) {
                    case 1 -> phaseOut = (hh8 << 9) | ((hh8 ^ (noise & 1)) << 8); // SD
                    case 2 -> { // HH
                        phaseOut = rmXor << 9;
                        phaseOut |= (rmXor ^ (noise & 1)) != 0 ? 0xd0 : 0x34;
                    }
                    case 3 -> phaseOut = (rmXor << 9) | 0x80; // TC
                }
            }
            int nBit = ((noise >> 14) ^ noise) & 0x01;
            lfsr = (noise >> 1) | (nBit << 22);
        }

        /** the fourth slot's modulation in noise mode 3: the slots before it again, at twice the pitch */
        int slot3Noise3ModInput() {
            int outputBuf = channel.slots[0].output;
            for (int i = 1; i < 3; i++) {
                Slot s = channel.slots[i];
                int phase = (short) (s.phaseAcc >>> 8);
                if (s.modInLevel != 0) {
                    phase += outputBuf >> (7 - s.modInLevel);
                }
                outputBuf = wavegen(channel.slots[2].waveform, phase, s.egOutput);
            }
            return outputBuf >> (8 - modInLevel);
        }

        void generate() {
            if (egOutput >= 0x180) {
                // exprom's largest entry is below 2^12: the output is exactly zero
                output = 0;
                return;
            }
            int phase = phaseOut;
            if (modInLevel != 0) {
                if (slotIdx == 3 && rhyNoise == 3) {
                    phase += slot3Noise3ModInput();
                } else {
                    phase += modInput() >> (7 - modInLevel);
                }
            }
            output = wavegen(waveform, (short) phase, egOutput);
            if (outputLevel != 0) {
                int v = output >> (7 - outputLevel);
                channel.output[0] = (short) (channel.output[0] + (v & outEnable[0]));
                channel.output[1] = (short) (channel.output[1] + (v & outEnable[1]));
            }
        }
    }

    final class Channel {
        final int channelIdx;
        final Slot[] slots = new Slot[4];
        final int[] output = new int[2];
        boolean keyOn, keyOn2;

        Channel(int channelIdx) {
            this.channelIdx = channelIdx;
            for (int i = 0; i < 4; i++) slots[i] = new Slot(this, i);
        }

        void process() {
            output[0] = output[1] = 0;
            for (int i = 0; i < 4; i++) {
                Slot slot = slots[i];
                slot.envelopeCalc();
                slot.phaseGenerate();
                // the first slot's feedback takes long: it is generated at the end
                if (i > 0) slot.generate();
            }
        }
    }

    private static int wavegen(int waveform, int phase, int envelope) {
        int lookup = LOGSIN[(waveform << 10) | (phase & 0x3ff)] & 0xffff;
        int out = EXPROM_SHIFTED[(lookup & 0x1fff) + (envelope << 3)];
        return (lookup & 0x8000) != 0 ? -out : out;
    }

    private final Channel[] channels = new Channel[18];
    private int rev;
    private boolean keyscaleMode;

    private long egTimer;
    private int globalTimer;
    private int egClocks;
    private boolean egTick, egTimerOverflow;
    private int tremolo, tremoloPos, vibratoPos;
    private int lfsr = 1;

    // the write buffer
    private final boolean[] wbValid = new boolean[WRITEBUF_SIZE];
    private final int[] wbAddress = new int[WRITEBUF_SIZE];
    private final int[] wbData = new int[WRITEBUF_SIZE];
    private final long[] wbTimestamp = new long[WRITEBUF_SIZE];
    private int wbStart, wbEnd;
    private long wbNow;

    /** @param rev {@link #REV_ES1868} or {@link #REV_ES1869} */
    public Esfm(int rev) {
        this.rev = rev;
        for (int i = 0; i < 18; i++) channels[i] = new Channel(i);
    }

    /** @param rev {@link #REV_ES1868} or {@link #REV_ES1869} */
    public void setRevision(int rev) {
        this.rev = rev;
    }

    /** a register write, now */
    public void writeReg(int address, int data) {
        address &= 0x7ff;
        data &= 0xff;
        if (address < KEY_ON_REGS_START) {
            channels[address >> 5].slots[(address >> 3) & 0x03].write(address & 0x07, data);
        } else if (address < KEY_ON_REGS_START + 16) {
            channels[address - KEY_ON_REGS_START].keyOn = (data & 0x01) != 0;
        } else if (address < KEY_ON_REGS_START + 20) {
            // channels 17 and 18, each half
            Channel channel = channels[16 + ((address & 0x02) >> 1)];
            if ((address & 0x01) != 0) {
                channel.keyOn2 = (data & 0x01) != 0;
            } else {
                channel.keyOn = (data & 0x01) != 0;
            }
        } else {
            switch (address & 0x5ff) {
                case CONFIG_REG -> keyscaleMode = (data & 0x40) != 0;
                case BASSDRUM_REG -> {} // emulation mode only
            }
        }
    }

    /** ESFM_write_reg_buffered_fast */
    public void writeRegBuffered(int address, int data) {
        int e = wbEnd;
        if (wbValid[e]) {
            writeReg(wbAddress[e], wbData[e]);
            wbStart = (wbEnd + 1) % WRITEBUF_SIZE;
        }
        wbValid[e] = true;
        wbAddress[e] = address;
        wbData[e] = data;
        wbTimestamp[e] = wbNow;
        wbEnd = (wbEnd + 1) % WRITEBUF_SIZE;
    }

    /** the key on register a write is to, or -1 */
    private static int keyOnRegOf(int reg) {
        reg &= 0x7ff;
        return reg >= KEY_ON_REGS_START && reg < KEY_ON_REGS_START + 20 ? reg - KEY_ON_REGS_START : -1;
    }

    private void updateWriteBuffer() {
        if (!wbValid[wbStart] || wbTimestamp[wbStart] > wbNow) {
            wbNow++;
            return;
        }
        boolean[] noteOffWritten = new boolean[20];
        boolean bassdrumWritten = false;
        while (wbValid[wbStart] && wbTimestamp[wbStart] <= wbNow) {
            int s = wbStart;
            int which = keyOnRegOf(wbAddress[s]);
            if (which >= 0) {
                if ((wbData[s] & 0x01) == 0) {
                    noteOffWritten[which] = true;
                } else if (noteOffWritten[which]) {
                    // a key on after a key off: the key off first, the rest next sample
                    break;
                }
            }
            if ((wbAddress[s] & 0x7ff) == BASSDRUM_REG) {
                if (bassdrumWritten) break;
                bassdrumWritten = true;
            }
            wbValid[s] = false;
            writeReg(wbAddress[s], wbData[s]);
            wbStart = (wbStart + 1) % WRITEBUF_SIZE;
        }
        wbNow++;
    }

    private void updateTimers() {
        // tremolo
        if ((globalTimer & 0x3f) == 0x3f) {
            tremoloPos++;
            if (tremoloPos == 210) {
                tremoloPos = 0;
            }
            tremolo = tremoloPos < 105 ? tremoloPos : 210 - tremoloPos;
        }
        // vibrato
        if ((globalTimer & 0x3ff) == 0x3ff) {
            vibratoPos = (vibratoPos + 1) & 0x07;
        }
        globalTimer = (globalTimer + 1) & 0x3ff;

        // envelope generator dither clocks
        egClocks = 0;
        if (egTimer != 0) {
            int shift = Long.numberOfTrailingZeros(egTimer);
            if (shift <= 12) {
                egClocks = shift + 1;
            }
        }
        if (egTick || egTimerOverflow) {
            if (egTimer == (1L << 36) - 1) {
                egTimer = 0;
                egTimerOverflow = true;
            } else {
                egTimer++;
                egTimerOverflow = false;
            }
        }
        egTick = !egTick;
    }

    /** the first slots' feedback: 29 rounds of the slot against itself */
    private void processFeedback() {
        for (Channel channel : channels) {
            Slot slot = channel.slots[0];
            if (slot.modInLevel == 0) continue;
            if (slot.egOutput >= 0x180) {
                slot.feedbackBuf = 0;
                continue;
            }
            int wf = slot.waveform << 10;
            int off = slot.pgInc;
            int e = slot.egOutput << 3;
            int ms = 7 - slot.modInLevel;
            int pa = slot.phaseAcc - slot.pgInc * 28;
            int out = 0, last = 0, pfb = 0;
            for (int iter = 0; iter < 29; iter++) {
                pfb = (out + last) >> 2;
                last = out;
                int phase = (pfb >> ms) + (pa >>> 9);
                int lookup = LOGSIN[wf | (phase & 0x3ff)] & 0xffff;
                int o = EXPROM_SHIFTED[(lookup & 0x1fff) + e];
                out = (lookup & 0x8000) != 0 ? -o : o;
                pa += off;
            }
            slot.feedbackBuf = (short) pfb;
        }
    }

    private static int clip(int sample) {
        return Math.clamp(sample, -32768, 32767);
    }

    /** the later revisions' overflow */
    private static int overflowClip(int sample) {
        if ((sample & 0x8000) != 0) {
            return 32767;
        } else if (sample < 0) {
            return -32768;
        } else {
            return (short) (sample & 0xffff);
        }
    }

    /** one sample, {@code buf[0]} left, {@code buf[1]} right */
    public void generate(int[] buf) {
        for (Channel channel : channels) {
            channel.process();
        }
        processFeedback();
        int l = 0, r = 0;
        for (Channel channel : channels) {
            channel.slots[0].generate();
            l += channel.output[0];
            r += channel.output[1];
        }
        if (rev >= REV_ES1869) {
            buf[0] = overflowClip(l);
            buf[1] = overflowClip(r);
        } else {
            buf[0] = clip(l);
            buf[1] = clip(r);
        }
        updateTimers();
        updateWriteBuffer();
    }

    /** a channel's last output, both sides summed, for a level meter */
    public int channelOutput(int ch) {
        int mix = 0;
        for (Slot slot : channels[ch].slots) {
            if (slot.outputLevel != 0) {
                int v = slot.output >> (7 - slot.outputLevel);
                mix += v & slot.outEnable[0];
                mix += v & slot.outEnable[1];
            }
        }
        return clip(mix);
    }
}
