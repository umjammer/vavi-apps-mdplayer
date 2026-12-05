/*
 * puNES's APU as furnace carries it (platform/sound/nes: apu.cpp, apu.h, cpu_inline.h), ported.
 * Copyright (C) 2010-2019 Fabio Cavallo (aka FHorse), GPL v2 or later; furnace modifications by tildearrow.
 */

package mdplayer.lib.nes;

import java.util.function.IntUnaryOperator;


/**
 * The NES APU furnace plays its NES systems with by default (puNES). It runs at the CPU clock and reports
 * its output as level changes ({@link DeltaSink}), as furnace's blip_buf direct path takes them.
 * <p>
 * {@link #write} at a chip clock within the frame, then {@link #tick} to the frame end; a frame starts at
 * timestamp 0 ({@link #startFrame}).
 */
public class PuNesApu {

    /** a level change of the mixed output at a chip clock of the frame */
    public interface DeltaSink {
        void delta(int time, int delta);
    }

    private static final int APU_60HZ = 0, APU_48HZ = 1;
    private static final int DMC_NORMAL = 0, DMC_CPU_WRITE = 1, DMC_R4014 = 2, DMC_NNL_DMA = 3;

    // ----- tables (apu.h) -----

    private static final int[][][] APU_PERIOD = {
            {
                    {7459, 7456, 7458, 7457, 1, 1, 7457},
                    {8315, 8314, 8312, 8313, 1, 1, 8313},
                    {7459, 7456, 7458, 7457, 1, 1, 7457}
            },
            {
                    {1, 7458, 7456, 7458, 7458, 7451, 0},
                    {1, 8314, 8314, 8312, 8314, 8311, 0},
                    {1, 7458, 7456, 7458, 7458, 7451, 0}
            }
    };

    private static final int[] LENGTH_TABLE = {
            0x0A, 0xFE, 0x14, 0x02, 0x28, 0x04, 0x50, 0x06,
            0xA0, 0x08, 0x3C, 0x0A, 0x0E, 0x0C, 0x1A, 0x0E,
            0x0C, 0x10, 0x18, 0x12, 0x30, 0x14, 0x60, 0x16,
            0xC0, 0x18, 0x48, 0x1A, 0x10, 0x1C, 0x20, 0x1E
    };

    private static final int[][] SQUARE_DUTY = {
            {1, 0, 0, 0, 0, 0, 0, 0},
            {1, 1, 0, 0, 0, 0, 0, 0},
            {1, 1, 1, 1, 0, 0, 0, 0},
            {0, 0, 1, 1, 1, 1, 1, 1}
    };

    private static final int[] TRIANGLE_DUTY = {
            0x0F, 0x0E, 0x0D, 0x0C, 0x0B, 0x0A, 0x09, 0x08,
            0x07, 0x06, 0x05, 0x04, 0x03, 0x02, 0x01, 0x00,
            0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07,
            0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F,
    };

    private static final int[][] NOISE_TIMER = {
            {0x0004, 0x0008, 0x0010, 0x0020, 0x0040, 0x0060, 0x0080, 0x00A0, 0x00CA, 0x00FE, 0x017C, 0x01FC, 0x02FA, 0x03F8, 0x07F2, 0x0FE4},
            {0x0004, 0x0007, 0x000E, 0x001E, 0x003C, 0x0058, 0x0076, 0x0094, 0x00BC, 0x00EC, 0x0162, 0x01D8, 0x02C4, 0x03B0, 0x0762, 0x0EC2},
            {0x0004, 0x0008, 0x0010, 0x0020, 0x0040, 0x0060, 0x0080, 0x00A0, 0x00CA, 0x00FE, 0x017C, 0x01FC, 0x02FA, 0x03F8, 0x07F2, 0x0FE4}
    };

    private static final int[][] DMC_RATE = {
            {0x01AC, 0x017C, 0x0154, 0x0140, 0x011E, 0x00FE, 0x00E2, 0x00D6, 0x00BE, 0x00A0, 0x008E, 0x0080, 0x006A, 0x0054, 0x0048, 0x0036},
            {0x018E, 0x0162, 0x013C, 0x012A, 0x0114, 0x00EC, 0x00D2, 0x00C6, 0x00B0, 0x0094, 0x0084, 0x0076, 0x0062, 0x004E, 0x0042, 0x0032},
            {0x01AC, 0x017C, 0x0154, 0x0140, 0x011E, 0x00FE, 0x00E2, 0x00D6, 0x00BE, 0x00A0, 0x008E, 0x0080, 0x006A, 0x0054, 0x0048, 0x0036}
    };

    /** the non linear mixer, init_nla_table(500, 500) (SWORD, truncated) */
    private static final short[] NLA_PULSE = new short[32], NLA_TND = new short[203];

    static {
        for (int i = 0; i < NLA_PULSE.length; i++) {
            double vl = 95.52 / (8128.0 / (double) i + 100.0);
            NLA_PULSE[i] = (short) (int) (vl * 500);
        }
        for (int i = 0; i < NLA_TND.length; i++) {
            double vl = 163.67 / (24329.0 / (double) i + 100.0);
            NLA_TND[i] = (short) (int) (vl * 500);
        }
    }

    // ----- state (BYTE fields are kept within 0..255, SBYTE delays wrap as bytes) -----

    private static final class Envelope {
        boolean enabled;
        int divider, counter;
        boolean constantVolume;
        byte delay;
    }

    private static final class Sweep {
        boolean enabled, negate, reload, silence;
        int divider, shift;
        byte delay;
    }

    private static final class Length {
        int value;
        boolean enabled, halt;
    }

    private static final class Square {
        int timer, frequency;
        boolean firstTime;
        int duty;
        final Envelope envelope = new Envelope();
        int volume, sequencer;
        final Sweep sweep = new Sweep();
        final Length length = new Length();
        int output;
    }

    // _apu
    private int mode, type, step;
    private boolean lengthClocked;
    private short cycles;
    private int cpuCycles, cpuOpcodeCycle;
    private boolean oddCycle;
    // _r4011
    private int r4011Value, r4011Frames, r4011Cycles, r4011Output;
    // _r4015
    private int r4015;
    // _r4017
    private int r4017Value, jitterValue;
    private boolean jitterDelay;
    private int resetFrameDelay;

    private Square s1, s2;
    // triangle
    private int trTimer, trFrequency;
    private int trLinearValue, trLinearReload;
    private boolean trLinearHalt;
    private final Length trLength = new Length();
    private int trSequencer;
    private boolean trFirstTime;
    private int trOutput;
    // noise
    private int nsTimer, nsFrequency;
    private final Envelope nsEnvelope = new Envelope();
    private boolean nsMode;
    private int nsVolume, nsShift;
    private final Length nsLength = new Length();
    private boolean nsFirstTime;
    private int nsOutput;
    // DMC
    private int dmcFrequency, dmcRemain;
    private boolean dmcIrqEnabled, dmcLoop;
    private int dmcRateIndex, dmcAddressStart, dmcAddress, dmcLength, dmcCounter;
    private boolean dmcEmpty;
    private int dmcBuffer, dmcDmaCycle;
    private boolean dmcSilence;
    private int dmcShift, dmcCounterOut, dmcOutput, dmcTickType;

    private int timestamp, lastSample;
    public final boolean[] muted = new boolean[5];

    private final IntUnaryOperator readDMC;
    private DeltaSink bb;

    /** @param readDMC reads the DPCM memory at a CPU address */
    public PuNesApu(IntUnaryOperator readDMC) {
        this.readDMC = readDMC;
    }

    /** apu_turn_on */
    public void turnOn(int apuType) {
        mode = APU_60HZ;
        type = apuType;
        step = 0;
        lengthClocked = false;
        cycles = 0;
        cpuCycles = cpuOpcodeCycle = 0;
        oddCycle = false;
        r4015 = 0;
        r4017Value = jitterValue = 0;
        jitterDelay = false;
        resetFrameDelay = 0;
        s1 = new Square();
        s2 = new Square();
        trTimer = trFrequency = trLinearValue = trLinearReload = 0;
        trLinearHalt = false;
        trLength.value = 0;
        trLength.enabled = trLength.halt = false;
        trSequencer = 0;
        trFirstTime = false;
        trOutput = 0;
        nsTimer = nsFrequency = 0;
        nsEnvelope.enabled = nsEnvelope.constantVolume = false;
        nsEnvelope.divider = nsEnvelope.counter = 0;
        nsEnvelope.delay = 0;
        nsMode = false;
        nsVolume = nsShift = 0;
        nsLength.value = 0;
        nsLength.enabled = nsLength.halt = false;
        nsFirstTime = false;
        nsOutput = 0;
        dmcFrequency = dmcRemain = 0;
        dmcIrqEnabled = dmcLoop = false;
        dmcRateIndex = dmcAddressStart = dmcAddress = dmcLength = dmcCounter = 0;
        dmcEmpty = false;
        dmcBuffer = dmcDmaCycle = 0;
        dmcSilence = false;
        dmcShift = dmcCounterOut = dmcOutput = dmcTickType = 0;

        changeStep(step);
        s1.frequency = 1;
        s1.sweep.delay = 1;
        s1.sweep.divider = 1;
        s2.frequency = 1;
        s2.sweep.delay = 1;
        s2.sweep.divider = 1;
        trFrequency = 1;
        trSequencer = 7; // this was 0 but it clicks
        nsFrequency = 1;
        nsShift = 1;
        dmcFrequency = 1;
        dmcEmpty = true;
        dmcSilence = true;
        dmcCounterOut = 8;
        dmcLength = 1;
        dmcAddressStart = 0xC000;
        oddCycle = false;
        r4011Frames = 0;
        lastSample = 0;

        s1.timer = 2048;
        s2.timer = 2048;
        trTimer = 2048;
        nsTimer = 0x0FE4;
    }

    /** nes->timestamp=0; nes->bb=bb[0] */
    public void startFrame(DeltaSink bb) {
        this.bb = bb;
        timestamp = 0;
    }

    private void changeStep(int index) {
        cycles = (short) (cycles + APU_PERIOD[mode][type][index]);
    }

    // ----- the macros -----

    private void lengthRun(Length l) {
        if (!l.halt && l.value != 0) l.value--;
    }

    private void lengthClock() {
        lengthClocked = true;
        lengthRun(s1.length);
        lengthRun(s2.length);
        lengthRun(trLength);
        lengthRun(nsLength);
    }

    private static void envelopeRun(Envelope e, Length l) {
        if (e.enabled) {
            e.enabled = false;
            e.counter = 15;
            e.delay = (byte) (e.divider + 1);
        } else if ((e.delay = (byte) (e.delay - 1)) == 0) {
            e.delay = (byte) (e.divider + 1);
            if (e.counter != 0 || l.halt) e.counter = (e.counter - 1) & 0x0F;
        }
    }

    private static int envelopeVolume(Envelope e, Length l) {
        if (l.value == 0) return 0;
        if (e.constantVolume) return e.divider;
        return e.counter;
    }

    private void envelopeClock() {
        envelopeRun(s1.envelope, s1.length);
        envelopeRun(s2.envelope, s2.length);
        envelopeRun(nsEnvelope, nsLength);
    }

    private static void sweepSilence(Square s) {
        int offset = (s.timer >> s.sweep.shift) & 0xffff;
        s.sweep.silence = s.timer <= 8 || (!s.sweep.negate && (s.timer + offset) >= 0x800);
    }

    private static void sweepRun(Square s, int negativeAdjust) {
        if ((s.sweep.delay = (byte) (s.sweep.delay - 1)) == 0) {
            s.sweep.delay = (byte) (s.sweep.divider + 1);
            if (s.sweep.enabled && s.sweep.shift != 0 && s.timer >= 8) {
                int offset = (short) (s.timer >> s.sweep.shift);
                if (s.sweep.negate) {
                    s.timer += (short) negativeAdjust - offset;
                } else if (s.timer + offset <= 0x800) {
                    s.timer += offset;
                }
            }
            sweepSilence(s);
        }
        if (s.sweep.reload) {
            s.sweep.reload = false;
            s.sweep.delay = (byte) (s.sweep.divider + 1);
        }
    }

    private void sweepClock() {
        sweepRun(s1, -1);
        sweepRun(s2, 0);
    }

    private void linearClock() {
        if (trLinearHalt) {
            trLinearValue = trLinearReload;
        } else if (trLinearValue != 0) {
            trLinearValue--;
        }
        if (!trLength.halt) trLinearHalt = false;
    }

    private static void squareOutput(Square s) {
        s.volume = envelopeVolume(s.envelope, s.length);
        if (s.sweep.silence) {
            s.output = 0;
        } else {
            s.output = SQUARE_DUTY[s.duty][s.sequencer] * s.volume;
        }
    }

    private void triangleOutput() {
        trOutput = TRIANGLE_DUTY[trSequencer];
        if (trTimer < 2) trOutput = TRIANGLE_DUTY[8];
    }

    private void noiseOutput() {
        nsVolume = envelopeVolume(nsEnvelope, nsLength);
        nsOutput = 0;
        if (nsLength.value != 0 && (nsShift & 0x0001) == 0) nsOutput = nsVolume;
    }

    private void r4017Jitter(int apc) {
        r4017Value = jitterValue & 0xC0;
        resetFrameDelay = 1;
        if (cycles == apc) {
            if (mode == APU_48HZ) resetFrameDelay += 1;
            else resetFrameDelay += 2;
        }
        mode = (r4017Value & 0x80) != 0 ? APU_48HZ : APU_60HZ;
        if ((r4017Value & 0x40) != 0) r4015 &= 0xBF;
    }

    private void r4017ResetFrame() {
        if (resetFrameDelay != 0 && --resetFrameDelay == 0) {
            step = 0;
            cycles = 0;
            changeStep(step);
        }
    }

    private int output() {
        int p = (muted[0] ? 0 : s1.output) + (muted[1] ? 0 : s2.output);
        int t = (muted[2] ? 0 : trOutput) * 3 + (muted[3] ? 0 : nsOutput) * 2 + (muted[4] ? 0 : dmcOutput);
        return (NLA_PULSE[p] + NLA_TND[t]) << 6;
    }

    /** apu_tick: runs up to chip clock {@code len} of the frame */
    public void tick(int len) {
        if (len <= timestamp) return;

        int rem = len - timestamp;
        if (rem > 1) {
            // output now just in case
            int sample = output();
            if (sample != lastSample) {
                bb.delta(timestamp, sample - lastSample);
                lastSample = sample;
            }
        }

        while (rem > 0) {
            // predict advance
            int advance = rem;
            if (jitterDelay) advance = 1;
            if (advance > cycles) advance = cycles;
            if (advance > s1.frequency) advance = s1.frequency;
            if (advance > s2.frequency) advance = s2.frequency;
            if (advance > trFrequency) advance = trFrequency;
            if (advance > nsFrequency) advance = nsFrequency;
            if (advance > dmcFrequency) advance = dmcFrequency;
            if (advance < 1) advance = 1;

            int postTS = timestamp + advance - 1;

            cycles = (short) (cycles - advance);
            lengthClocked = false;
            if (jitterDelay) {
                jitterDelay = false;
                r4017Jitter(0);
            }
            r4017ResetFrame();

            if (cycles == 0) {
                switch (step) {
                    case 0 -> {
                        if (mode == APU_48HZ) {
                            lengthClock();
                            sweepClock();
                        }
                        envelopeClock();
                        linearClock();
                        changeStep(++step);
                    }
                    case 1 -> {
                        if (mode == APU_60HZ) {
                            lengthClock();
                            sweepClock();
                        }
                        envelopeClock();
                        linearClock();
                        changeStep(++step);
                    }
                    case 2 -> {
                        if (mode == APU_48HZ) {
                            lengthClock();
                            sweepClock();
                        }
                        envelopeClock();
                        linearClock();
                        changeStep(++step);
                    }
                    case 3 -> {
                        if (mode == APU_60HZ) {
                            if ((r4017Value & 0x40) == 0) r4015 |= 0x40;
                        } else {
                            envelopeClock();
                            linearClock();
                        }
                        changeStep(++step);
                    }
                    case 4 -> {
                        if (mode == APU_60HZ) {
                            lengthClock();
                            sweepClock();
                            envelopeClock();
                            linearClock();
                            if ((r4017Value & 0x40) == 0) r4015 |= 0x40;
                        }
                        changeStep(++step);
                    }
                    case 5 -> {
                        if (mode == APU_60HZ) {
                            if ((r4017Value & 0x40) == 0) r4015 |= 0x40;
                            step++;
                        } else {
                            step = 0;
                        }
                        changeStep(step);
                    }
                    case 6 -> {
                        envelopeClock();
                        linearClock();
                        step = 1;
                        changeStep(step);
                    }
                    default -> {
                    }
                }
            }

            // square 1
            if ((s1.frequency = (s1.frequency - advance) & 0xffff) == 0) {
                squareOutput(s1);
                s1.frequency = ((s1.timer + 1) << 1) & 0xffff;
                s1.sequencer = (s1.sequencer + 1) & 0x07;
            }
            // square 2
            if ((s2.frequency = (s2.frequency - advance) & 0xffff) == 0) {
                squareOutput(s2);
                s2.frequency = ((s2.timer + 1) << 1) & 0xffff;
                s2.sequencer = (s2.sequencer + 1) & 0x07;
            }
            // triangle
            if ((trFrequency = (trFrequency - advance) & 0xffff) == 0) {
                trFrequency = (trTimer + 1) & 0xffff;
                if (trLength.value != 0 && trLinearValue != 0) {
                    trSequencer = (trSequencer + 1) & 0x1F;
                    triangleOutput();
                }
            }
            // noise
            if ((nsFrequency = (nsFrequency - advance) & 0xffff) == 0) {
                if (nsMode) {
                    nsShift = (nsShift >> 1) | (((nsShift ^ (nsShift >> 6)) & 0x0001) << 14);
                } else {
                    nsShift = (nsShift >> 1) | (((nsShift ^ (nsShift >> 1)) & 0x0001) << 14);
                }
                nsShift &= 0x7FFF;
                noiseOutput();
                // power on leaves nsTimer at 0x0FE4, which C uses as an index (reading past the table) until $400E
                nsFrequency = nsTimer < 16 ? NOISE_TIMER[type][nsTimer] : nsTimer;
            }
            // DMC
            if ((dmcFrequency = (dmcFrequency - advance) & 0xffff) == 0) {
                if (!dmcSilence) {
                    if ((dmcShift & 0x01) == 0) {
                        if (dmcCounter > 1) dmcCounter -= 2;
                    } else {
                        if (dmcCounter < 126) dmcCounter += 2;
                    }
                }
                dmcShift >>= 1;
                dmcOutput = dmcCounter & 0x7F;
                if ((dmcCounterOut = (dmcCounterOut - 1) & 0xff) == 0) {
                    dmcCounterOut = 8;
                    if (!dmcEmpty) {
                        dmcShift = dmcBuffer;
                        dmcEmpty = true;
                        dmcSilence = false;
                    } else {
                        dmcSilence = true;
                    }
                }
                dmcFrequency = DMC_RATE[type][dmcRateIndex];
            }
            if (dmcEmpty && dmcRemain != 0) {
                int tick = switch (dmcTickType) {
                    case DMC_CPU_WRITE -> 3;
                    case DMC_R4014 -> 2;
                    case DMC_NNL_DMA -> 1;
                    default -> 4;
                };
                dmcBuffer = readDMC.applyAsInt(dmcAddress) & 0xff;
                cpuCycles += tick;
                dmcDmaCycle = cpuOpcodeCycle & 0xff;
                dmcEmpty = false;
                if (++dmcAddress > 0xFFFF) dmcAddress = 0x8000;
                if ((dmcRemain = (dmcRemain - 1) & 0xffff) == 0) {
                    if (dmcLoop) {
                        dmcRemain = dmcLength;
                        dmcAddress = dmcAddressStart;
                    } else if (dmcIrqEnabled) {
                        r4015 |= 0x80;
                    }
                }
            }

            r4011Cycles += advance;
            if ((advance & 1) != 0) oddCycle = !oddCycle;

            // output sample
            timestamp = postTS;
            int sample = output();
            if (sample != lastSample) {
                bb.delta(timestamp, sample - lastSample);
                lastSample = sample;
            }

            rem -= advance;
            timestamp++;
        }
        timestamp = len;
    }

    // ----- cpu_inline.h -----

    private static void squareReg0(Square s, int value) {
        s.duty = value >> 6;
        s.length.halt = (value & 0x20) != 0;
        s.envelope.constantVolume = (value & 0x10) != 0;
        s.envelope.divider = value & 0x0F;
    }

    private static void squareReg1(Square s, int value) {
        s.sweep.reload = true;
        s.sweep.divider = (value >> 4) & 0x07;
        s.sweep.shift = value & 0x07;
        s.sweep.enabled = (value & 0x80) != 0;
        s.sweep.negate = (value & 0x08) != 0;
    }

    private static void squareReg2(Square s, int value) {
        s.timer = (s.timer & 0x0700) | value;
        if (!s.firstTime) {
            s.frequency = 1;
            s.firstTime = true;
        }
    }

    private static void squareReg3(Square s, int value, boolean lengthClocked) {
        if (s.length.enabled && !(lengthClocked && s.length.value != 0)) {
            s.length.value = LENGTH_TABLE[value >> 3];
        }
        s.envelope.enabled = true;
        s.timer = (s.timer & 0x00FF) | ((value & 0x07) << 8);
        s.sequencer = 0;
        if (!s.firstTime) {
            s.frequency = 1;
            s.firstTime = true;
        }
    }

    /** apu_wr_reg: a register write at chip clock {@code ts} of the frame */
    public void write(int ts, int address, int value) {
        address &= 0xffff;
        value &= 0xff;
        tick(ts);

        if ((address & 0x0010) == 0) {
            if (address <= 0x4003) {
                switch (address) {
                    case 0x4000 -> squareReg0(s1, value);
                    case 0x4001 -> { squareReg1(s1, value); sweepSilence(s1); }
                    case 0x4002 -> { squareReg2(s1, value); sweepSilence(s1); }
                    case 0x4003 -> { squareReg3(s1, value, lengthClocked); sweepSilence(s1); }
                    default -> { }
                }
                return;
            }
            if (address <= 0x4007) {
                switch (address) {
                    case 0x4004 -> squareReg0(s2, value);
                    case 0x4005 -> { squareReg1(s2, value); sweepSilence(s2); }
                    case 0x4006 -> { squareReg2(s2, value); sweepSilence(s2); }
                    case 0x4007 -> { squareReg3(s2, value, lengthClocked); sweepSilence(s2); }
                    default -> { }
                }
                return;
            }
            if (address <= 0x400B) {
                if (address == 0x4008) {
                    trLength.halt = (value & 0x80) != 0;
                    trLinearReload = value & 0x7F;
                } else if (address == 0x400A) {
                    trTimer = (trTimer & 0x0700) | value;
                    if (!trFirstTime) {
                        trFirstTime = true;
                        trFrequency = 1;
                    }
                } else if (address == 0x400B) {
                    if (trLength.enabled && !(lengthClocked && trLength.value != 0)) {
                        trLength.value = LENGTH_TABLE[value >> 3];
                    }
                    trTimer = (trTimer & 0x00FF) | ((value & 0x07) << 8);
                    trLinearHalt = true;
                    if (!trFirstTime) {
                        trFirstTime = true;
                        trFrequency = 1;
                    }
                }
                return;
            }
            if (address <= 0x400F) {
                if (address == 0x400C) {
                    nsLength.halt = (value & 0x20) != 0;
                    nsEnvelope.constantVolume = (value & 0x10) != 0;
                    nsEnvelope.divider = value & 0x0F;
                } else if (address == 0x400E) {
                    nsMode = (value & 0x80) != 0;
                    nsTimer = value & 0x0F;
                    if (!nsFirstTime) {
                        nsFirstTime = true;
                        nsFrequency = 1;
                    }
                } else if (address == 0x400F) {
                    if (nsLength.enabled && !(lengthClocked && nsLength.value != 0)) {
                        nsLength.value = LENGTH_TABLE[value >> 3];
                    }
                    nsEnvelope.enabled = true;
                }
            }
            return;
        }

        if (address <= 0x4013) {
            switch (address) {
                case 0x4010 -> {
                    dmcIrqEnabled = (value & 0x80) != 0;
                    if (!dmcIrqEnabled) r4015 &= 0x7F;
                    dmcLoop = (value & 0x40) != 0;
                    dmcRateIndex = value & 0x0F;
                }
                case 0x4011 -> {
                    int save = dmcCounter;
                    value &= 0x7F;
                    if (r4011Frames > 1) {
                        r4011Output = (short) ((value - save) >> 3);
                        dmcCounter = dmcOutput = (save + r4011Output) & 0xff;
                    } else {
                        dmcCounter = dmcOutput = value;
                    }
                    r4011Cycles = r4011Frames = 0;
                    r4011Value = value;
                }
                case 0x4012 -> dmcAddressStart = ((value << 6) | 0xC000) & 0xffff;
                case 0x4013 -> dmcLength = ((value << 4) | 0x01) & 0xffff;
                default -> { }
            }
            return;
        }
        if (address == 0x4015) {
            r4015 = (r4015 & 0x60) | (value & 0x1F);
            if (!(s1.length.enabled = (r4015 & 0x01) != 0)) s1.length.value = 0;
            if (!(s2.length.enabled = (r4015 & 0x02) != 0)) s2.length.value = 0;
            if (!(trLength.enabled = (r4015 & 0x04) != 0)) trLength.value = 0;
            if (!(nsLength.enabled = (r4015 & 0x08) != 0)) nsLength.value = 0;
            if ((r4015 & 0x10) == 0) {
                dmcRemain = 0;
                dmcEmpty = true;
            } else if (dmcRemain == 0) {
                dmcRemain = dmcLength;
                dmcAddress = dmcAddressStart;
            }
            return;
        }
        if (address == 0x4017) {
            jitterValue = value;
            if (oddCycle) {
                jitterDelay = true;
            } else {
                jitterDelay = false;
                r4017Jitter(1);
                r4017ResetFrame();
            }
        }
    }
}
