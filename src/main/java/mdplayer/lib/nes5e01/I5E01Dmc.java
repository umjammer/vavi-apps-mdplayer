/*
 * NSFPlay's 2A03 bottom half as furnace modified it for the 5E01 (nes_nsfplay/5e01_dmc.cpp), ported.
 */

package mdplayer.lib.nes5e01;

import java.util.function.IntUnaryOperator;


/**
 * The 5E01's wave (the triangle with three more shapes, $4009), noise (32 pitches) and DPCM channels,
 * and the frame sequencer that also clocks {@link I5E01Apu}.
 */
public class I5E01Dmc {

    public static final int OPT_ENABLE_4011 = 0, OPT_ENABLE_PNOISE = 1, OPT_UNMUTE_ON_RESET = 2,
            OPT_DPCM_ANTI_CLICK = 3, OPT_NONLINEAR_MIXER = 4, OPT_RANDOMIZE_NOISE = 5, OPT_TRI_MUTE = 6,
            OPT_RANDOMIZE_TRI = 7, OPT_DPCM_REVERSE = 8, OPT_END = 9;

    private static final int[][] WAVLEN_TABLE = {
            { // NTSC
                    4, 5, 6, 7, 9, 12, 15, 19, 23, 29, 37, 46, 58, 72, 91, 114, 142, 178, 222, 278, 348, 435, 544, 681, 851, 1064, 1331, 1664, 2081, 2602, 3253, 4068
            },
            { // PAL
                    3, 4, 6, 7, 9, 12, 15, 18, 23, 29, 36, 45, 56, 70, 88, 110, 137, 171, 213, 266, 332, 414, 517, 644, 804, 1003, 1251, 1560, 1946, 2428, 3028, 3778
            }};

    private static final int[][] FREQ_TABLE = {
            {428, 380, 340, 320, 286, 254, 226, 214, 190, 160, 142, 128, 106, 84, 72, 54},
            {398, 354, 316, 298, 276, 236, 210, 198, 176, 148, 132, 118, 98, 78, 66, 50}};

    private static final int[] BITREVERSE = {
    0x00, 0x80, 0x40, 0xC0, 0x20, 0xA0, 0x60, 0xE0, 0x10, 0x90, 0x50, 0xD0, 0x30, 0xB0, 0x70, 0xF0,
    0x08, 0x88, 0x48, 0xC8, 0x28, 0xA8, 0x68, 0xE8, 0x18, 0x98, 0x58, 0xD8, 0x38, 0xB8, 0x78, 0xF8,
    0x04, 0x84, 0x44, 0xC4, 0x24, 0xA4, 0x64, 0xE4, 0x14, 0x94, 0x54, 0xD4, 0x34, 0xB4, 0x74, 0xF4,
    0x0C, 0x8C, 0x4C, 0xCC, 0x2C, 0xAC, 0x6C, 0xEC, 0x1C, 0x9C, 0x5C, 0xDC, 0x3C, 0xBC, 0x7C, 0xFC,
    0x02, 0x82, 0x42, 0xC2, 0x22, 0xA2, 0x62, 0xE2, 0x12, 0x92, 0x52, 0xD2, 0x32, 0xB2, 0x72, 0xF2,
    0x0A, 0x8A, 0x4A, 0xCA, 0x2A, 0xAA, 0x6A, 0xEA, 0x1A, 0x9A, 0x5A, 0xDA, 0x3A, 0xBA, 0x7A, 0xFA,
    0x06, 0x86, 0x46, 0xC6, 0x26, 0xA6, 0x66, 0xE6, 0x16, 0x96, 0x56, 0xD6, 0x36, 0xB6, 0x76, 0xF6,
    0x0E, 0x8E, 0x4E, 0xCE, 0x2E, 0xAE, 0x6E, 0xEE, 0x1E, 0x9E, 0x5E, 0xDE, 0x3E, 0xBE, 0x7E, 0xFE,
    0x01, 0x81, 0x41, 0xC1, 0x21, 0xA1, 0x61, 0xE1, 0x11, 0x91, 0x51, 0xD1, 0x31, 0xB1, 0x71, 0xF1,
    0x09, 0x89, 0x49, 0xC9, 0x29, 0xA9, 0x69, 0xE9, 0x19, 0x99, 0x59, 0xD9, 0x39, 0xB9, 0x79, 0xF9,
    0x05, 0x85, 0x45, 0xC5, 0x25, 0xA5, 0x65, 0xE5, 0x15, 0x95, 0x55, 0xD5, 0x35, 0xB5, 0x75, 0xF5,
    0x0D, 0x8D, 0x4D, 0xCD, 0x2D, 0xAD, 0x6D, 0xED, 0x1D, 0x9D, 0x5D, 0xDD, 0x3D, 0xBD, 0x7D, 0xFD,
    0x03, 0x83, 0x43, 0xC3, 0x23, 0xA3, 0x63, 0xE3, 0x13, 0x93, 0x53, 0xD3, 0x33, 0xB3, 0x73, 0xF3,
    0x0B, 0x8B, 0x4B, 0xCB, 0x2B, 0xAB, 0x6B, 0xEB, 0x1B, 0x9B, 0x5B, 0xDB, 0x3B, 0xBB, 0x7B, 0xFB,
    0x07, 0x87, 0x47, 0xC7, 0x27, 0xA7, 0x67, 0xE7, 0x17, 0x97, 0x57, 0xD7, 0x37, 0xB7, 0x77, 0xF7,
    0x0F, 0x8F, 0x4F, 0xCF, 0x2F, 0xAF, 0x6F, 0xEF, 0x1F, 0x9F, 0x5F, 0xDF, 0x3F, 0xBF, 0x7F, 0xFF,
    };

    private static final int[][] WAVTBL = {
            {
                    15, 14, 13, 12, 11, 10, 9, 8,
                    7, 6, 5, 4, 3, 2, 1, 0,
                    0, 1, 2, 3, 4, 5, 6, 7,
                    8, 9, 10, 11, 12, 13, 14, 15,
            },
            {
                    11, 11, 11, 11, 10, 10, 10, 10,
                    9, 9, 9, 9, 8, 8, 8, 8,
                    7, 7, 7, 7, 6, 6, 6, 6,
                    5, 5, 5, 5, 4, 4, 4, 4,
            },
            {
                    11, 11, 11, 11, 11, 11, 11, 11,
                    11, 11, 11, 11, 11, 11, 11, 11,
                    4, 4, 4, 4, 4, 4, 4, 4,
                    4, 4, 4, 4, 4, 4, 4, 4,
            },
            {
                    8, 9, 10, 12, 13, 14, 14, 15,
                    15, 15, 14, 14, 13, 12, 10, 9,
                    8, 6, 5, 3, 2, 1, 1, 0,
                    0, 0, 1, 1, 2, 3, 5, 6,
            },
    };

    /** [linear/nonlinear][t 16][n 16][d 128] */
    private final int[] tndTable = new int[2 * 16 * 16 * 128];

    private static int tnd(int k, int t, int n, int d) {
        return ((k * 16 + t) * 16 + n) * 128 + d;
    }

    private final int[] option = new int[OPT_END];
    private int mask;
    private final int[][] sm = new int[2][3];
    private final int[] reg = new int[0x10];
    private int lenReg, adrReg;
    /** reads the DPCM byte at a CPU address */
    private IntUnaryOperator memory = a -> 0;
    private int daddress, dlength, data;
    private boolean empty;
    private int damp;
    private int dacLsb;
    private boolean dmcPop;
    private int dmcPopOffset, dmcPopFollow;
    private double clock;
    private int rate;
    private int pal;
    private int mode;
    private boolean irq;

    private final int[] counter = new int[3];
    private int tphase, tduty;
    private int nfreq, dfreq;

    private int triFreq;
    private int linearCounter, linearCounterReload;
    private boolean linearCounterHalt, linearCounterControl;

    private int noiseVolume;
    private int noise, noiseTap;

    private boolean envelopeLoop, envelopeDisable, envelopeWrite;
    private int envelopeDivPeriod, envelopeDiv, envelopeCounter;

    private final boolean[] enable = new boolean[2];
    private final int[] lengthCounter = new int[2];

    private I5E01Apu apu;
    private int frameSequenceCount, frameSequenceLength, frameSequenceStep, frameSequenceSteps;
    private boolean frameIrq, frameIrqEnable;

    public final int[] out = new int[3];

    public I5E01Dmc() {
        setClock(I5E01Apu.DEFAULT_CLOCK);
        setRate(I5E01Apu.DEFAULT_RATE);
        setPal(false);
        option[OPT_ENABLE_4011] = 1;
        option[OPT_ENABLE_PNOISE] = 1;
        option[OPT_UNMUTE_ON_RESET] = 1;
        option[OPT_DPCM_ANTI_CLICK] = 0;
        option[OPT_NONLINEAR_MIXER] = 1;
        option[OPT_RANDOMIZE_NOISE] = 1;
        option[OPT_RANDOMIZE_TRI] = 1;
        option[OPT_TRI_MUTE] = 1;
        option[OPT_DPCM_REVERSE] = 0;

        apu = null;
        frameSequenceCount = 0;
        frameSequenceLength = 7458;
        frameSequenceSteps = 4;

        for (int c = 0; c < 2; ++c)
            for (int t = 0; t < 3; ++t)
                sm[c][t] = 128;
    }

    public void setStereoMix(int trk, int mixl, int mixr) {
        if (trk < 0 || trk > 2) return;
        sm[0][trk] = (short) mixl;
        sm[1][trk] = (short) mixr;
    }

    public void frameSequence(int s) {
        if (s > 3) return; // no operation in step 4

        if (apu != null) apu.frameSequence(s);

        if (s == 0 && frameSequenceSteps == 4) {
            if (frameIrqEnable) frameIrq = true;
        }

        // 240hz clock
        {
            // triangle linear counter
            if (linearCounterHalt) {
                linearCounter = linearCounterReload;
            } else {
                if (linearCounter > 0) --linearCounter;
            }
            if (!linearCounterControl) linearCounterHalt = false;

            // noise envelope
            boolean divider = false;
            if (envelopeWrite) {
                envelopeWrite = false;
                envelopeCounter = 15;
                envelopeDiv = 0;
            } else {
                ++envelopeDiv;
                if (envelopeDiv > envelopeDivPeriod) {
                    divider = true;
                    envelopeDiv = 0;
                }
            }
            if (divider) {
                if (envelopeLoop && envelopeCounter == 0)
                    envelopeCounter = 15;
                else if (envelopeCounter > 0)
                    --envelopeCounter;
            }
        }

        // 120hz clock
        if ((s & 1) == 0) {
            if (!linearCounterControl && (lengthCounter[0] > 0)) --lengthCounter[0];
            if (!envelopeLoop && (lengthCounter[1] > 0)) --lengthCounter[1];
        }
    }

    /** the wave channel, 0-15 */
    private int calcTri(int clocks) {
        if (linearCounter > 0 && lengthCounter[0] > 0 && (option[OPT_TRI_MUTE] == 0 || triFreq > 0)) {
            counter[0] -= clocks;
            while (counter[0] < 0) {
                tphase = (tphase + 1) & 31;
                counter[0] += triFreq + 1;
            }
        }
        return WAVTBL[tduty][tphase];
    }

    /** the noise channel, 0-15: clocked at the full rate inside and averaged (a simple anti-alias) */
    private int calcNoise(int clocks) {
        long env = envelopeDisable ? noiseVolume : envelopeCounter;
        if (lengthCounter[1] < 1) env = 0;

        long last = (noise & 0x4000) != 0 ? 0 : env;
        if (clocks < 1) return (int) last;

        long count = 0;
        long accum = (counter[1] * last) & 0xffffffffL; // samples pending from previous calc
        long accumClocks = counter[1] & 0xffffffffL;
        if (counter[1] < 0) { // only happens on startup when using the randomize noise option
            accum = 0;
            accumClocks = 0;
        }

        counter[1] -= clocks;
        while (counter[1] < 0) {
            // tick the noise generator
            int feedback = (noise & 1) ^ ((noise & noiseTap) != 0 ? 1 : 0);
            noise = (noise >>> 1) | (feedback << 14);

            last = (noise & 0x4000) != 0 ? 0 : env;
            accum = (accum + last * nfreq) & 0xffffffffL;
            counter[1] += nfreq;
            ++count;
            accumClocks = (accumClocks + nfreq) & 0xffffffffL;
        }

        if (count < 1) return (int) last; // no change over interval, don't anti-alias

        accum = (accum - last * counter[1]) & 0xffffffffL; // remove these samples which belong in the next calc
        accumClocks = (accumClocks - counter[1]) & 0xffffffffL;

        return (int) (accum / accumClocks);
    }

    /** ticks the DMC for the clocks, gives its output counter */
    private int calcDmc(int clocks) {
        counter[2] -= clocks;
        while (counter[2] < 0) {
            counter[2] += dfreq;

            if (data > 0x100) { // data = 0x100 when shift register is empty
                if (!empty) {
                    if ((data & 1) != 0 && damp < 63)
                        damp++;
                    else if ((data & 1) == 0 && 0 < damp)
                        damp--;
                }
                data >>>= 1;
            }

            if (data <= 0x100) { // shift register is empty
                if (dlength > 0) {
                    data = memory.applyAsInt(daddress & 0xffff);
                    data &= 0xFF; // read 8 bits
                    if (option[OPT_DPCM_REVERSE] != 0) data = BITREVERSE[data];
                    data |= 0x10000; // use an extra bit to signal end of data
                    empty = false;
                    daddress = ((daddress + 1) & 0xFFFF) | 0x8000;
                    --dlength;
                    if (dlength == 0) {
                        if ((mode & 1) != 0) { // looped DPCM = auto-reload
                            daddress = (adrReg << 6) | 0xC000;
                            dlength = (lenReg << 4) + 1;
                        } else if ((mode & 2) != 0) { // IRQ and not looped
                            irq = true;
                        }
                    }
                } else {
                    data = 0x10000; // DMC will do nothing
                    empty = true;
                }
            }
        }
        return (damp << 1) + dacLsb;
    }

    public void tickFrameSequence(int clocks) {
        frameSequenceCount += clocks;
        while (frameSequenceCount > frameSequenceLength) {
            frameSequence(frameSequenceStep);
            frameSequenceCount -= frameSequenceLength;
            ++frameSequenceStep;
            if (frameSequenceStep >= frameSequenceSteps) frameSequenceStep = 0;
        }
    }

    public void tick(int clocks) {
        out[0] = calcTri(clocks);
        out[1] = calcNoise(clocks);
        out[2] = calcDmc(clocks);
    }

    public int render(int[] b) {
        out[0] = (mask & 1) != 0 ? 0 : out[0];
        out[1] = (mask & 2) != 0 ? 0 : out[1];
        out[2] = (mask & 4) != 0 ? 0 : out[2];

        int[] m = new int[3];
        m[0] = tndTable[tnd(0, out[0], 0, 0)];
        m[1] = tndTable[tnd(0, 0, out[1], 0)];
        m[2] = tndTable[tnd(0, 0, 0, out[2])];

        if (option[OPT_NONLINEAR_MIXER] != 0) {
            int ref = m[0] + m[1] + m[2];
            int voltage = tndTable[tnd(1, out[0], out[1], out[2])];
            if (ref != 0) {
                for (int i = 0; i < 3; ++i) m[i] = (m[i] * voltage) / ref;
            } else {
                for (int i = 0; i < 3; ++i) m[i] = voltage;
            }
        }

        // anti-click nullifies any 4011 write but preserves nonlinearity
        if (option[OPT_DPCM_ANTI_CLICK] != 0) {
            if (dmcPop) { // $4011 will cause pop this frame
                dmcPopOffset += dmcPopFollow - m[2];
                dmcPop = false;
                final int OFFSET_MAX = (1 << 30) - (4 << 16);
                if (dmcPopOffset > OFFSET_MAX) dmcPopOffset = OFFSET_MAX;
                if (dmcPopOffset < -OFFSET_MAX) dmcPopOffset = -OFFSET_MAX;
            }
            dmcPopFollow = m[2];
            m[2] += dmcPopOffset;
            if (dmcPopOffset > 0) --dmcPopOffset;
            else if (dmcPopOffset < 0) ++dmcPopOffset;
        }

        b[0] = (m[0] * sm[0][0] + m[1] * sm[0][1] + m[2] * sm[0][2]) >> 7;
        b[1] = (m[0] * sm[1][0] + m[1] * sm[1][1] + m[2] * sm[1][2]) >> 7;
        return 2;
    }

    public void setClock(double c) {
        clock = c;
    }

    public void setRate(double r) {
        rate = (int) (r != 0 ? r : I5E01Apu.DEFAULT_RATE);
    }

    public void setPal(boolean isPal) {
        pal = isPal ? 1 : 0;
        frameSequenceLength = isPal ? 8314 : 7458;
    }

    public void setApu(I5E01Apu apu) {
        this.apu = apu;
    }

    public void setMemory(IntUnaryOperator r) {
        memory = r;
    }

    public void setMask(int m) {
        mask = m;
    }

    /** the TRI, NOISE, DPCM mixing tables */
    private void initializeTNDTable(double wt, double wn, double wd) {
        // volume adjusted by 0.95 based on empirical measurements
        final double MASTER = 8192.0 * 0.95;
        for (int t = 0; t < 16; t++)
            for (int n = 0; n < 16; n++)
                for (int d = 0; d < 128; d++)
                    tndTable[tnd(0, t, n, d)] = (int) (long) (MASTER * (3.0 * t + 2.0 * n + d) / 208.0);
        tndTable[tnd(1, 0, 0, 0)] = 0;
        for (int t = 0; t < 16; t++)
            for (int n = 0; n < 16; n++)
                for (int d = 0; d < 128; d++)
                    if (t != 0 || n != 0 || d != 0)
                        tndTable[tnd(1, t, n, d)] = (int) (long) ((MASTER * 159.79) / (100.0 + 1.0 / ((double) t / wt + (double) n / wn + (double) d / wd)));
    }

    public void reset() {
        mask = 0;

        initializeTNDTable(8227, 12241, 22638);

        counter[0] = 0;
        counter[1] = 0;
        counter[2] = 0;
        tphase = 0;
        tduty = 0;
        nfreq = WAVLEN_TABLE[0][0];
        dfreq = FREQ_TABLE[0][0];
        triFreq = 0;
        linearCounter = 0;
        linearCounterReload = 0;
        linearCounterHalt = false;
        linearCounterControl = false;
        noiseVolume = 0;
        noise = 0;
        noiseTap = 0;
        envelopeLoop = false;
        envelopeDisable = false;
        envelopeWrite = false;
        envelopeDivPeriod = 0;
        envelopeDiv = 0;
        envelopeCounter = 0;
        enable[0] = false;
        enable[1] = false;
        lengthCounter[0] = 0;
        lengthCounter[1] = 0;
        frameIrq = false;
        frameIrqEnable = false;
        frameSequenceCount = 0;
        frameSequenceSteps = 4;
        frameSequenceStep = 0;

        // these go through write()'s +0x100 "hack" too, so none reaches a register (as in furnace)
        for (int i = 0; i < 0x0F; i++)
            write(0x4108 + i, 0);
        write(0x4117, 0x40);

        irq = false;
        write(0x4115, 0x00);
        if (option[OPT_UNMUTE_ON_RESET] != 0)
            write(0x4115, 0x0f);

        out[0] = out[1] = out[2] = 0;
        damp = 0;
        dmcPop = false;
        dmcPopOffset = 0;
        dmcPopFollow = 0;
        dacLsb = 0;
        data = 0x100;
        empty = true;
        adrReg = 0;
        dlength = 0;
        lenReg = 0;
        daddress = 0;
        noise = 1;
        noiseTap = 1 << 1;

        setRate(rate);
    }

    public void setOption(int id, int val) {
        if (id < OPT_END) {
            option[id] = val;
            if (id == OPT_NONLINEAR_MIXER) initializeTNDTable(8227, 12241, 22638);
        }
    }

    public boolean write(int adr, int val) {
        // hack
        adr += 0x100;

        if (adr == 0x4115) {
            enable[0] = (val & 4) != 0;
            enable[1] = (val & 8) != 0;

            if (!enable[0]) lengthCounter[0] = 0;
            if (!enable[1]) lengthCounter[1] = 0;

            if ((val & 16) != 0 && dlength == 0) {
                daddress = 0xC000 | (adrReg << 6);
                dlength = (lenReg << 4) + 1;
            } else if ((val & 16) == 0) {
                dlength = 0;
            }

            irq = false;

            reg[adr - 0x4108] = val;
            return true;
        }

        if (adr == 0x4117) {
            frameIrqEnable = (val & 0x40) != 0x40;
            if (frameIrqEnable) frameIrq = false;

            frameSequenceCount = 0;
            if ((val & 0x80) != 0) {
                frameSequenceSteps = 5;
                frameSequenceStep = 0;
                frameSequence(frameSequenceStep);
                ++frameSequenceStep;
            } else {
                frameSequenceSteps = 4;
                frameSequenceStep = 1;
            }
        }

        if (adr < 0x4108 || 0x4113 < adr) return false;

        reg[adr - 0x4108] = val & 0xff;

        switch (adr) {
            // tri
            case 0x4108 -> {
                linearCounterControl = ((val >> 7) & 1) != 0;
                linearCounterReload = val & 0x7F;
            }
            case 0x4109 -> tduty = val & 3;
            case 0x410a -> triFreq = val | (triFreq & 0x700);
            case 0x410b -> {
                triFreq = (triFreq & 0xff) | ((val & 0x7) << 8);
                linearCounterHalt = true;
                if (enable[0]) lengthCounter[0] = I5E01Apu.LENGTH_TABLE[(val >> 3) & 0x1f];
            }
            // noise
            case 0x410c -> {
                noiseVolume = val & 15;
                envelopeDivPeriod = val & 15;
                envelopeDisable = ((val >> 4) & 1) != 0;
                envelopeLoop = ((val >> 5) & 1) != 0;
            }
            case 0x410d -> {
            }
            case 0x410e -> {
                if (option[OPT_ENABLE_PNOISE] != 0)
                    noiseTap = (val & 0x80) != 0 ? (1 << 6) : (1 << 1);
                else
                    noiseTap = 1 << 1;
                nfreq = WAVLEN_TABLE[pal][val & 31];
            }
            case 0x410f -> {
                if (enable[1]) lengthCounter[1] = I5E01Apu.LENGTH_TABLE[(val >> 3) & 0xf];
                envelopeWrite = true;
            }
            // dmc
            case 0x4110 -> {
                mode = (val >> 6) & 3;
                if ((mode & 2) == 0) irq = false;
                dfreq = FREQ_TABLE[pal][val & 15];
            }
            case 0x4111 -> {
                if (option[OPT_ENABLE_4011] != 0) {
                    damp = (val >> 1) & 0x3f;
                    dacLsb = val & 1;
                    dmcPop = true;
                }
            }
            case 0x4112 -> adrReg = val & 0xff; // daddress is not updated here
            case 0x4113 -> lenReg = val & 0xff; // nor the length
            default -> {
                return false;
            }
        }
        return true;
    }
}
