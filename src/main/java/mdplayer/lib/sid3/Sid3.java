/*
 * SID3, a fantasy sound chip by LTVA (furnace's platform/sound/sid3.c, MIT), ported.
 */

package mdplayer.lib.sid3;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;


/**
 * SID3: six SID-like channels (five waveforms and their mixes, a 30-bit LFSR noise, ADSR, four
 * chained filters each) and a wavetable/PCM channel, clocked at {@link #setClockRate} (1 MHz).
 * <p>
 * uint32 registers are kept in {@code int} (the same wrap around), the envelope counters in
 * {@code long} masked to 32 bits since they are compared unsigned. Where the C reads past an
 * array (a source register out of range) this reads 0.
 */
public class Sid3 {

    public static final int NUM_CHANNELS = 7;
    public static final int NUM_FILTERS = 4;
    public static final int REGISTERS_PER_CHANNEL = 64;
    public static final int REGISTERS_PER_FILTER = 8;
    public static final int NUM_REGISTERS = NUM_CHANNELS * REGISTERS_PER_CHANNEL;
    public static final int MAX_VOL = 255;
    public static final int NUM_UNIQUE_SPECIAL_WAVES = 28;
    public static final int NUM_SPECIAL_WAVES = NUM_UNIQUE_SPECIAL_WAVES * 2 + 2;
    static final int SPECIAL_WAVE_LENGTH = 16384;
    static final int EXPONENTIAL_LUT_LENGTH = (0xff0000 >> 8) + 1;
    static final int ACC_BITS = 30;
    static final int ACC_MASK = (1 << ACC_BITS) - 1;

    // flags
    public static final int CHAN_ENABLE_GATE = 1, CHAN_ENABLE_RING_MOD = 2, CHAN_ENABLE_HARD_SYNC = 4,
            CHAN_ENABLE_PHASE_MOD = 8, CHAN_PHASE_RESET = 16, CHAN_ENV_RESET = 32, CHAN_NOISE_PHASE_RESET = 64,
            CHAN_1_BIT_NOISE = 128;
    static final int INV_SIGNAL_RIGHT = 1, INV_SIGNAL_LEFT = 2;
    public static final int WAVE_TRIANGLE = 1, WAVE_SAW = 2, WAVE_PULSE = 4, WAVE_NOISE = 8, WAVE_SPECIAL = 16;
    static final int MIX_8580 = 0, MIX_AND = 1, MIX_OR = 2, MIX_XOR = 3, MIX_SUM = 4;
    public static final int FILTER_LP = 1, FILTER_HP = 2, FILTER_BP = 4, FILTER_MODES_MASK = 7, FILTER_ENABLE = 8,
            FILTER_CHANNEL_INPUT = 16, FILTER_OUTPUT = 32;

    // registers
    public static final int REGISTER_FLAGS = 0, REGISTER_ADSR_A = 1, REGISTER_ADSR_D = 2, REGISTER_ADSR_S = 3,
            REGISTER_ADSR_SR = 4, REGISTER_ADSR_R = 5, REGISTER_WAVEFORM = 6, REGISTER_PW_HIGH = 7, REGISTER_PW_LOW = 8,
            REGISTER_SPECIAL_WAVE = 9, REGISTER_FREQ_HIGH = 10, REGISTER_FREQ_MID = 11, REGISTER_FREQ_LOW = 12,
            REGISTER_ADSR_VOL = 13, REGISTER_MIXMODE = 14, REGISTER_RING_MOD_SRC = 15, REGISTER_SYNC_SRC = 16,
            REGISTER_FILT_BASE = 17, REGISTER_FILT_MODE = 17, REGISTER_FILT_CUTOFF_HIGH = 18,
            REGISTER_FILT_CUTOFF_LOW = 19, REGISTER_FILT_RESONANCE = 20, REGISTER_FILT_DISTORTION = 21,
            REGISTER_FILT_CONNECTION = 22, REGISTER_FILT_OUTPUT_VOLUME = 23;
    static final int AFTER_FILT = REGISTER_FILT_BASE + REGISTERS_PER_FILTER * NUM_FILTERS;
    public static final int REGISTER_PHASE_MOD_SRC = AFTER_FILT, REGISTER_PAN_LEFT = AFTER_FILT + 1,
            REGISTER_PAN_RIGHT = AFTER_FILT + 2, REGISTER_NOISE_FREQ_HIGH = AFTER_FILT + 3,
            REGISTER_NOISE_FREQ_MID = AFTER_FILT + 4, REGISTER_NOISE_FREQ_LOW = AFTER_FILT + 5,
            REGISTER_NOISE_LFSR_HIGHEST = AFTER_FILT + 6, REGISTER_NOISE_LFSR_HIGH = AFTER_FILT + 7,
            REGISTER_NOISE_LFSR_MID = AFTER_FILT + 8, REGISTER_NOISE_LFSR_LOW = AFTER_FILT + 9,
            REGISTER_STREAMED_SAMPLE_HIGH = AFTER_FILT + 10, REGISTER_STREAMED_SAMPLE_LOW = AFTER_FILT + 11,
            REGISTER_PHASE_INVERSION = AFTER_FILT + 12, REGISTER_FEEDBACK = AFTER_FILT + 13;

    private static final int ATTACK = 0, DECAY = 1, SUSTAIN = 2, RELEASE = 3;

    // ----- the special waves (from furnace's waveEdit.cpp) -----

    private static double square(double x) {
        return (x % (2 * Math.PI)) >= Math.PI ? -1 : 1;
    }

    private static double triangle(double x) {
        return Math.asin(Math.sin(x)) / (Math.PI / 2);
    }

    private static double saw(double x) {
        return Math.atan(Math.tan(x / 2)) / (Math.PI / 2);
    }

    private static double rectSquare(double x) {
        return square(x) > 0 ? square(x) : 0;
    }

    private static double rectSin(double x) { return Math.sin(x) > 0 ? Math.sin(x) : 0; }
    private static double absSin(double x) { return Math.abs(Math.sin(x)); }
    private static double quartSin(double x) { return absSin(x) * rectSquare(2 * x); }
    private static double squiSin(double x) { return Math.sin(x) >= 0 ? Math.sin(2 * x) : 0; }
    private static double squiAbsSin(double x) { return Math.abs(squiSin(x)); }
    private static double rectSaw(double x) { return saw(x) > 0 ? saw(x) : 0; }
    private static double absSaw(double x) { return saw(x) < 0 ? saw(x) + 1 : saw(x); }
    private static double rectTri(double x) { return triangle(x) > 0 ? triangle(x) : 0; }
    private static double absTri(double x) { return Math.abs(triangle(x)); }
    private static double quartTri(double x) { return absTri(x) * rectSquare(2 * x); }
    private static double squiTri(double x) { return Math.sin(x) >= 0 ? triangle(2 * x) : 0; }
    private static double absSquiTri(double x) { return Math.abs(squiTri(x)); }
    private static double cub(double x) { return Math.pow(x, 3); }

    private static double waveFunc(int i, double x) {
        return switch (i) {
            case 0 -> Math.sin(x);
            case 1 -> rectSin(x);
            case 2 -> absSin(x);
            case 3 -> quartSin(x);
            case 4 -> squiSin(x);
            case 5 -> squiAbsSin(x);
            case 6 -> rectSaw(x);
            case 7 -> absSaw(x);
            case 8 -> cub(saw(x));
            case 9 -> cub(rectSaw(x));
            case 10 -> cub(absSaw(x));
            case 11 -> cub(Math.sin(x));
            case 12 -> cub(rectSin(x));
            case 13 -> cub(absSin(x));
            case 14 -> cub(quartSin(x));
            case 15 -> cub(squiSin(x));
            case 16 -> cub(squiAbsSin(x));
            case 17 -> rectTri(x);
            case 18 -> absTri(x);
            case 19 -> quartTri(x);
            case 20 -> squiTri(x);
            case 21 -> absSquiTri(x);
            case 22 -> cub(triangle(x));
            case 23 -> cub(rectTri(x));
            case 24 -> cub(absTri(x));
            case 25 -> cub(quartTri(x));
            case 26 -> cub(squiTri(x));
            case 27 -> Math.abs(cub(squiTri(x)));
            default -> throw new IllegalArgumentException(String.valueOf(i));
        };
    }

    /** wave8580__ST, wave8580_P_T, wave8580_PS_, wave8580_PST (reSID's) */
    private static final byte[] WAVE8580_ST = new byte[4096], WAVE8580_P_T = new byte[4096],
            WAVE8580_PS_ = new byte[4096], WAVE8580_PST = new byte[4096];

    static {
        try (InputStream is = Sid3.class.getResourceAsStream("/mdplayer/lib/sid3/wave8580.bin")) {
            DataInputStream dis = new DataInputStream(is);
            dis.readFully(WAVE8580_ST);
            dis.readFully(WAVE8580_P_T);
            dis.readFully(WAVE8580_PS_);
            dis.readFully(WAVE8580_PST);
        } catch (IOException | NullPointerException e) {
            throw new IllegalStateException("sid3 wave tables", e);
        }
    }

    // ----- the tables made at create -----

    /** the same for every chip */
    private static final char[][] SPECIAL_WAVES = new char[NUM_SPECIAL_WAVES][SPECIAL_WAVE_LENGTH];
    private static final int[] ENV_COUNTER_TO_EXPONENTIAL_OUTPUT = new int[EXPONENTIAL_LUT_LENGTH];
    private static final int[] EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER = new int[EXPONENTIAL_LUT_LENGTH];

    static {
        for (int i = 0; i < NUM_UNIQUE_SPECIAL_WAVES; i++) {
            for (int j = 0; j < SPECIAL_WAVE_LENGTH; j++) {
                SPECIAL_WAVES[i][j] = (char) (int) (waveFunc(i, (double) j * 2.0 * Math.PI / (double) SPECIAL_WAVE_LENGTH) * (double) 0x7fff + (double) 0x7fff);
                int clipped = ((int) SPECIAL_WAVES[i][j] - 0x7fff) * 2;
                clipped = Math.clamp(clipped, -0x7fff, 0x7fff);
                SPECIAL_WAVES[i + NUM_UNIQUE_SPECIAL_WAVES][j] = (char) (clipped + 0x7fff);
            }
        }
        for (int j = 0; j < SPECIAL_WAVE_LENGTH; j++) {
            int clipped = (int) (triangle((double) j * 2.0 * Math.PI / (double) SPECIAL_WAVE_LENGTH) * (double) 0x7fff) * 2;
            clipped = Math.clamp(clipped, -0x7fff, 0x7fff);
            SPECIAL_WAVES[NUM_UNIQUE_SPECIAL_WAVES * 2][j] = (char) (clipped + 0x7fff);

            clipped = (int) (saw((double) j * 2.0 * Math.PI / (double) SPECIAL_WAVE_LENGTH) * (double) 0x7fff) * 2;
            clipped = Math.clamp(clipped, -0x7fff, 0x7fff);
            SPECIAL_WAVES[NUM_UNIQUE_SPECIAL_WAVES * 2 + 1][j] = (char) (clipped + 0x7fff);
        }

        double minVal = Math.exp(-2.0);
        double maxVal = Math.exp(2.0);
        double scaleFactor = (double) 0xffff / (maxVal - minVal);
        for (int i = 0; i < EXPONENTIAL_LUT_LENGTH; i++) {
            ENV_COUNTER_TO_EXPONENTIAL_OUTPUT[i] = ((int) ((Math.exp(-2.0 + (double) i * 4.0 / (double) EXPONENTIAL_LUT_LENGTH) - minVal) * scaleFactor)) & 0xffff;
        }
        ENV_COUNTER_TO_EXPONENTIAL_OUTPUT[0] = 0; // just in case

        for (int i = 0; i < EXPONENTIAL_LUT_LENGTH; i++) {
            EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[(int) ((long) ENV_COUNTER_TO_EXPONENTIAL_OUTPUT[i] * EXPONENTIAL_LUT_LENGTH / 0xffff)] = i << 8;
        }
        for (int i = 0; i < EXPONENTIAL_LUT_LENGTH; i++) { // fill the gaps...
            if (Integer.compareUnsigned(EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[i], 0xff0000) > 0) {
                EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[i] = 0xff0000;
            }
            if (EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[i] == 0) {
                for (int howFar = 1; howFar <= 6; howFar++) {
                    if (i > howFar - 1 && EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[i - howFar] != 0) {
                        EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[i] = EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[i - howFar];
                        break;
                    }
                }
            }
        }
    }

    // ----- state -----

    static final class Filter {
        int input, output;
        float vhp, vbp, vlp;
        float w0, w0Ceil1, _1024DivQ;
        double distortionMultiplier, tanhDistortionMultiplier;
        int cutoff, resonance, distortionLevel, mode, outputVolume;
    }

    static final class Adsr {
        int a, d, s, sr, r, vol, state;
        /** uint32 */
        long envelopeCounter, envelopeSpeed;
        boolean holdZero;
    }

    /** what the six channels and the wave channel share */
    static class Chan {
        int accumulator, syncBit, frequency;
        final Adsr adsr = new Adsr();
        int flags, ringModSrc, hardSyncSrc, phaseModSource;
        final Filter[] filt = {new Filter(), new Filter(), new Filter(), new Filter()};
        final int[] connectionMatrix = new int[NUM_FILTERS];
        int clockFilter;
        int panningLeft, panningRight;
        int outputBeforeFilter;
        int phaseInv;
    }

    static final class Channel extends Chan {
        int noiseAccumulator, noiseFrequency;
        int lfsr, lfsrTaps;
        int waveform, specialWave, pw, mixMode;
        int feedback;
        int prevOutput, prevOutput2;
    }

    static final class WaveChan extends Chan {
        int streamedSample;
        final int[] wavetable = new int[256];
        int waveAddress, mode;
    }

    private final Channel[] chan = new Channel[NUM_CHANNELS - 1];
    private WaveChan waveChan = new WaveChan();

    public int outputL, outputR;

    private final int[] channelSignalsBeforeADSR = new int[NUM_CHANNELS];
    private final int[] channelOutput = new int[NUM_CHANNELS];
    private int waveChannelSignalBeforeADSR, waveChannelOutput;

    private final boolean[] muted = new boolean[NUM_CHANNELS];
    /** in Hz, 1 MHz default (uint32) */
    private int clockRate;

    public Sid3() {
        for (int i = 0; i < chan.length; i++) chan[i] = new Channel();
    }

    // ----- envelope speeds -----

    private static final int FACTOR_A_SR = 10, FACTOR_DR = 15;

    private double clockMHz() {
        return (float) Integer.toUnsignedLong(clockRate) / 1000000.0;
    }

    /** double to uint32 as C converts an in range value */
    private static long u32(double d) {
        return ((long) d) & 0xffffffffL;
    }

    private long envspdA(int rate) {
        return u32((double) 0xff0000 / ((rate == 0 ? 1 : (rate * FACTOR_A_SR)) * (rate == 0 ? 1 : (rate * FACTOR_A_SR * clockMHz()))));
    }

    private long envspdDr(int rate) {
        return u32((double) 0xff0000 / ((rate == 0 ? 1 : (rate * FACTOR_DR)) * (rate == 0 ? 1 : (rate * FACTOR_DR * clockMHz()))));
    }

    private long envspdSr(int rate) {
        return rate == 0 ? 0 : u32((double) 0xff0000 / ((256 - rate) * (256 - rate) * FACTOR_A_SR * FACTOR_A_SR * clockMHz()));
    }

    // ----- waves -----

    private static int pulse(int acc, int pw) { // 0-FFFF pulse width range
        return (acc >>> (ACC_BITS - 16)) >= (pw == 0xffff ? pw + 1 : pw) ? 0xffff : 0;
    }

    private static int saw(int acc) {
        return (acc >>> (ACC_BITS - 16)) & 0xffff;
    }

    private static int triangle(int acc) {
        return (((Integer.compareUnsigned(acc, 1 << (ACC_BITS - 1)) > 0) ? ~acc : acc) >>> (ACC_BITS - 17)) & 0xffff;
    }

    private static void clockLfsr(Channel ch) {
        int feedback = ch.lfsr & 1;
        ch.lfsr >>>= 1;
        if (feedback != 0) ch.lfsr ^= ch.lfsrTaps;
    }

    private static int noise(int lfsr, boolean oneBit) {
        return oneBit ? ((lfsr & 1) != 0 ? 0xffff : 0) :
                ((((lfsr & 1) << 7) |
                        ((lfsr & 4) << 4) |
                        ((lfsr & 0x40) >>> 1) |
                        ((lfsr & 0x200) >>> 5) |
                        ((lfsr & 0x800) >>> 8) |
                        ((lfsr & 0x8000) >>> 13) |
                        ((lfsr & 0x40000) >>> 17) |
                        ((lfsr & 0x100000) >>> 20)) << 8); // bits like in SID
    }

    private static int specialWave(int acc, int wave) {
        if (wave >= NUM_SPECIAL_WAVES) return 0; // past the table in the C
        return SPECIAL_WAVES[wave][acc >>> (ACC_BITS - 14)];
    }

    private static int w8580(byte[] t, int acc) {
        return (t[acc >>> (ACC_BITS - 12)] & 0xff) << 8;
    }

    /**
     * env_counter_to_exponential_output[index], also past its end: an attack overshoots 0xff0000 and the
     * C then reads on into the next struct member, exponential_output_to_envelope_counter (uint32, after 2
     * bytes of zeroed padding), as little-endian uint16 halves. furnace plays that for a sample an attack.
     */
    private static int expOut(int index) {
        if (index < EXPONENTIAL_LUT_LENGTH) return ENV_COUNTER_TO_EXPONENTIAL_OUTPUT[index];
        int offset = index * 2 - (EXPONENTIAL_LUT_LENGTH * 2 + 2);
        if (offset < 0) return 0; // the padding
        int j = offset >> 2;
        if (j >= EXPONENTIAL_LUT_LENGTH) return 0;
        int v = EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[j];
        return (offset & 2) == 0 ? v & 0xffff : v >>> 16;
    }

    // ----- reset, gate, envelope -----

    public void reset() {
        for (int i = 0; i < NUM_CHANNELS - 1; i++) {
            chan[i] = new Channel();
            chan[i].adsr.holdZero = true;
            chan[i].lfsr = 0x3fffffff;
            chan[i].lfsrTaps = 1 | (1 << 23) | (1 << 25) | (1 << 29);
        }
        waveChan = new WaveChan();
        waveChan.adsr.holdZero = true;
    }

    private void gateBit(boolean gate, Adsr adsr) {
        // The rate counter is never reset, thus there will be a delay before the
        // envelope counter starts counting up (attack) or down (release).
        if (gate) {
            if (adsr.state != ATTACK) {
                adsr.envelopeCounter = (long) expOut((int) (adsr.envelopeCounter >>> 8)) << 8;
            }
            adsr.state = ATTACK;
            adsr.envelopeSpeed = envspdA(adsr.a);
            // Switching to attack state unlocks the zero freeze.
            adsr.holdZero = false;
        } else {
            if (adsr.state == ATTACK && !adsr.holdZero) {
                adsr.envelopeCounter = EXPONENTIAL_OUTPUT_TO_ENVELOPE_COUNTER[(int) (adsr.envelopeCounter >>> 8)] & 0xffffffffL;
            }
            adsr.state = RELEASE;
            adsr.envelopeSpeed = envspdDr(adsr.r);
        }
        if (adsr.envelopeCounter > 0xff0000) adsr.envelopeCounter = 0xff0000;
    }

    private void adsrClock(Adsr adsr) {
        if (adsr.holdZero) return;

        switch (adsr.state) {
            case ATTACK -> {
                adsr.envelopeCounter = (adsr.envelopeCounter + adsr.envelopeSpeed) & 0xffffffffL;
                if (adsr.envelopeCounter >= 0xff0000) {
                    adsr.state = DECAY;
                    adsr.envelopeSpeed = envspdDr(adsr.d);
                }
            }
            case DECAY -> {
                adsr.envelopeCounter = (adsr.envelopeCounter - adsr.envelopeSpeed) & 0xffffffffL;
                if (adsr.envelopeCounter > 0xff0000) adsr.envelopeCounter = 0xff0000;
                if (adsr.envelopeCounter <= ((long) adsr.s << 16)) {
                    adsr.state = SUSTAIN;
                    adsr.envelopeCounter = (long) adsr.s << 16;
                    adsr.envelopeSpeed = envspdSr(adsr.sr);
                }
                if (adsr.envelopeCounter <= adsr.envelopeSpeed || adsr.envelopeCounter > 0xfff0000L) {
                    adsr.envelopeCounter = 0;
                    adsr.holdZero = true;
                }
            }
            default -> { // SUSTAIN, RELEASE
                adsr.envelopeCounter = (adsr.envelopeCounter - adsr.envelopeSpeed) & 0xffffffffL;
                if (adsr.envelopeCounter > 0xff0000) adsr.envelopeCounter = 0xff0000;
                if (adsr.envelopeCounter <= adsr.envelopeSpeed) {
                    adsr.envelopeCounter = 0;
                    adsr.holdZero = true;
                }
            }
        }
    }

    private static int adsrOutput(Adsr adsr, int input) {
        if (adsr.holdZero) return 0;
        if (adsr.state == ATTACK) {
            return (int) ((long) input * adsr.envelopeCounter / 0xff0000L * adsr.vol / MAX_VOL);
        } else {
            return (int) ((long) input * expOut((int) (adsr.envelopeCounter >>> 8)) / 0xffffL * adsr.vol / MAX_VOL);
        }
    }

    private void setFilterSettings(Filter filt) {
        final double pi = 3.1415926535897932385;
        double clock = Integer.toUnsignedLong(clockRate);
        filt.w0 = (float) ((2.0 * pi * (float) filt.cutoff) / (clock / 2.0) / 5.0); // "/ 5.0" bc we have 16 bit cutoff instead of 12-bit
        // Limit f0 to 16kHz to keep 1 cycle filter stable.
        final float w0Max1 = (float) ((2.0 * pi * 20000.0) / (clock / 2.0));
        filt.w0Ceil1 = filt.w0 <= w0Max1 ? filt.w0 : w0Max1;
        filt._1024DivQ = (float) (1.0 / (0.707 + 4.0 * (float) filt.resonance / (float) 0x0ff));
        filt.distortionMultiplier = (double) filt.distortionLevel / 16.0;
        filt.tanhDistortionMultiplier = Math.tanh(filt.distortionMultiplier);
    }

    // ----- the waveform -----

    private static int getWaveform(Channel ch) {
        if (ch.waveform == 0) return 0;

        int acc = ch.accumulator;
        boolean oneBit = (ch.flags & CHAN_1_BIT_NOISE) != 0;
        int wave = 0;

        switch (ch.mixMode) {
            case MIX_8580 -> {
                int w = ch.waveform;
                int sp = (w & WAVE_SPECIAL) != 0 ? specialWave(acc, ch.specialWave) : 0xffff;
                switch (w & ~WAVE_SPECIAL) {
                    case 0 -> wave = (w & WAVE_SPECIAL) != 0 ? sp : 0;
                    case WAVE_TRIANGLE -> wave = triangle(acc) & sp;
                    case WAVE_SAW -> wave = saw(acc) & sp;
                    case WAVE_SAW | WAVE_TRIANGLE -> wave = w8580(WAVE8580_ST, acc) & sp;
                    case WAVE_PULSE -> wave = pulse(acc, ch.pw) & sp;
                    case WAVE_PULSE | WAVE_TRIANGLE -> wave = w8580(WAVE8580_P_T, acc) & pulse(acc, ch.pw) & sp;
                    case WAVE_PULSE | WAVE_SAW -> wave = w8580(WAVE8580_PS_, acc) & pulse(acc, ch.pw) & sp;
                    case WAVE_PULSE | WAVE_SAW | WAVE_TRIANGLE -> wave = w8580(WAVE8580_PST, acc) & pulse(acc, ch.pw) & sp;
                    case WAVE_NOISE -> wave = noise(ch.lfsr, oneBit) & sp;
                    case WAVE_NOISE | WAVE_TRIANGLE -> wave = noise(ch.lfsr, oneBit) & triangle(acc) & sp;
                    case WAVE_NOISE | WAVE_SAW -> wave = noise(ch.lfsr, oneBit) & saw(acc) & sp;
                    case WAVE_NOISE | WAVE_SAW | WAVE_TRIANGLE -> wave = w8580(WAVE8580_ST, acc) & noise(ch.lfsr, oneBit) & sp;
                    case WAVE_NOISE | WAVE_PULSE -> wave = noise(ch.lfsr, oneBit) & pulse(acc, ch.pw) & sp;
                    case WAVE_NOISE | WAVE_PULSE | WAVE_TRIANGLE -> wave = w8580(WAVE8580_P_T, acc) & noise(ch.lfsr, oneBit) & sp;
                    case WAVE_NOISE | WAVE_PULSE | WAVE_SAW -> wave = w8580(WAVE8580_PS_, acc) & noise(ch.lfsr, oneBit) & sp;
                    case WAVE_NOISE | WAVE_PULSE | WAVE_SAW | WAVE_TRIANGLE -> wave = w8580(WAVE8580_PST, acc) & noise(ch.lfsr, oneBit) & sp;
                    default -> wave = 0; // waveform bits past the five
                }
                wave -= 0x8000;
            }
            case MIX_AND -> {
                wave = 0xffff;
                if ((ch.waveform & WAVE_TRIANGLE) != 0) wave &= triangle(acc);
                if ((ch.waveform & WAVE_SAW) != 0) wave &= saw(acc);
                if ((ch.waveform & WAVE_PULSE) != 0) wave &= pulse(acc, ch.pw);
                if ((ch.waveform & WAVE_NOISE) != 0) wave &= noise(ch.lfsr, oneBit);
                if ((ch.waveform & WAVE_SPECIAL) != 0) wave &= specialWave(acc, ch.specialWave);
                wave -= 0x8000;
            }
            case MIX_OR -> {
                int w16 = 0;
                if ((ch.waveform & WAVE_TRIANGLE) != 0) w16 |= triangle(acc);
                if ((ch.waveform & WAVE_SAW) != 0) w16 |= saw(acc);
                if ((ch.waveform & WAVE_PULSE) != 0) w16 |= pulse(acc, ch.pw);
                if ((ch.waveform & WAVE_NOISE) != 0) w16 |= noise(ch.lfsr, oneBit);
                if ((ch.waveform & WAVE_SPECIAL) != 0) w16 |= specialWave(acc, ch.specialWave);
                wave = (w16 & 0xffff) - 0x8000;
            }
            case MIX_XOR -> {
                int w16 = 0;
                if ((ch.waveform & WAVE_TRIANGLE) != 0) w16 ^= triangle(acc);
                if ((ch.waveform & WAVE_SAW) != 0) w16 ^= saw(acc);
                if ((ch.waveform & WAVE_PULSE) != 0) w16 ^= pulse(acc, ch.pw);
                if ((ch.waveform & WAVE_NOISE) != 0) w16 ^= noise(ch.lfsr, oneBit);
                if ((ch.waveform & WAVE_SPECIAL) != 0) w16 ^= specialWave(acc, ch.specialWave);
                wave = (w16 & 0xffff) - 0x8000;
            }
            case MIX_SUM -> {
                if ((ch.waveform & WAVE_TRIANGLE) != 0) wave += triangle(acc) - 0x8000;
                if ((ch.waveform & WAVE_SAW) != 0) wave += saw(acc) - 0x8000;
                if ((ch.waveform & WAVE_PULSE) != 0) wave += pulse(acc, ch.pw) - 0x8000;
                if ((ch.waveform & WAVE_NOISE) != 0) wave += noise(ch.lfsr, oneBit) - 0x8000;
                if ((ch.waveform & WAVE_SPECIAL) != 0) wave += specialWave(acc, ch.specialWave) - 0x8000;
            }
            default -> {
            }
        }
        return wave;
    }

    // ----- filters -----

    private static int processFiltersBlock(Chan ch) {
        int output = 0;

        ch.clockFilter = (ch.clockFilter + 1) & 0xff;

        if ((ch.clockFilter & 1) != 0) {
            for (int i = 0; i < NUM_FILTERS; i++) {
                if ((ch.filt[i].mode & FILTER_OUTPUT) != 0) output += ch.filt[i].output;
            }
            return output;
        }

        for (int i = 0; i < NUM_FILTERS; i++) ch.filt[i].input = 0;

        for (int i = 0; i < NUM_FILTERS; i++) {
            if ((ch.filt[i].mode & FILTER_CHANNEL_INPUT) != 0) ch.filt[i].input += ch.outputBeforeFilter;
            for (int j = 0; j < NUM_FILTERS; j++) {
                if ((ch.connectionMatrix[i] & (1 << j)) != 0) ch.filt[i].input += ch.filt[j].output;
            }
        }

        for (int i = 0; i < NUM_FILTERS; i++) {
            Filter f = ch.filt[i];
            if ((f.mode & FILTER_ENABLE) != 0) {
                float vi = f.input;

                float dVbp = f.w0Ceil1 * f.vhp;
                float dVlp = f.w0Ceil1 * f.vbp;
                f.vbp += dVbp;
                f.vlp += dVlp;
                f.vhp = vi - f.vlp - (f.vbp * f._1024DivQ);

                float vo = switch (f.mode & FILTER_MODES_MASK) {
                    case FILTER_LP -> f.vlp;
                    case FILTER_HP -> f.vhp;
                    case FILTER_LP | FILTER_HP -> f.vlp + f.vhp;
                    case FILTER_BP -> f.vbp;
                    case FILTER_BP | FILTER_LP -> f.vlp + f.vbp;
                    case FILTER_BP | FILTER_HP -> f.vhp + f.vbp;
                    case FILTER_BP | FILTER_HP | FILTER_LP -> f.vlp + f.vbp + f.vhp;
                    default -> 0;
                };

                if (f.distortionLevel > 0) {
                    if (vo > 0.0) {
                        vo = (float) ((Math.tanh((vo / 39767.0) * f.distortionMultiplier) / f.tanhDistortionMultiplier) * 39767.0);
                    } else {
                        double ahh = (vo / 39767.0) * f.distortionMultiplier;
                        vo = (float) (((Math.exp(ahh) - 1.0) / f.tanhDistortionMultiplier) * 39767.0);
                    }
                }

                f.output = (int) (vo * f.outputVolume / 0xff);
            } else {
                f.output = 0;
            }

            if ((f.mode & FILTER_OUTPUT) != 0) output += f.output;
        }
        return output;
    }

    private static boolean anyFilter(Chan ch) {
        return ((ch.filt[0].mode | ch.filt[1].mode | ch.filt[2].mode | ch.filt[3].mode) & FILTER_ENABLE) != 0;
    }

    private static void decayFilters(Chan ch) {
        ch.outputBeforeFilter = 0;
        for (int j = 0; j < NUM_FILTERS; j++) {
            Filter f = ch.filt[j];
            if ((f.mode & FILTER_ENABLE) != 0) {
                if (f.output > 0) f.output--;
                if (f.output < 0) f.output++;
            }
        }
    }

    private int channelOutputOf(int src) {
        return src == NUM_CHANNELS - 1 ? waveChannelOutput : src < NUM_CHANNELS ? channelOutput[src] : 0;
    }

    private int syncBitOf(int src) {
        return src == NUM_CHANNELS - 1 ? waveChan.syncBit : src < NUM_CHANNELS - 1 ? chan[src].syncBit : 0;
    }

    // ----- clock -----

    public void clock() {
        outputL = outputR = 0;

        for (int i = 0; i < NUM_CHANNELS - 1; i++) {
            Channel ch = chan[i];

            int prevNoiseAcc = ch.noiseAccumulator;

            ch.accumulator += ch.frequency;
            ch.noiseAccumulator += ch.noiseFrequency;

            ch.syncBit = (ch.accumulator & (1 << ACC_BITS)) != 0 ? 1 : 0;

            if ((ch.flags & CHAN_ENABLE_HARD_SYNC) != 0) {
                if (syncBitOf(ch.hardSyncSrc) != 0) {
                    ch.accumulator = 0;
                    ch.noiseAccumulator = 0;
                    ch.lfsr = 0x3fffffff;
                }
            }

            int waveform = 0;

            if (!ch.adsr.holdZero) {
                int accState = ch.accumulator;
                int noiseAccState = ch.noiseAccumulator;

                if ((ch.flags & CHAN_ENABLE_PHASE_MOD) != 0) {
                    int pm = channelOutputOf(ch.phaseModSource) << 18;
                    ch.accumulator += pm;
                    ch.noiseAccumulator += pm;
                }

                if (ch.feedback != 0) {
                    ch.accumulator += (ch.prevOutput + ch.prevOutput2) * ch.feedback;
                }

                ch.accumulator &= ACC_MASK;
                ch.noiseAccumulator &= ACC_MASK;

                if ((prevNoiseAcc & (1 << (ACC_BITS - 6))) != (ch.noiseAccumulator & (1 << (ACC_BITS - 6)))) {
                    clockLfsr(ch);
                }

                waveform = getWaveform(ch);

                ch.accumulator = accState & ACC_MASK;
                ch.noiseAccumulator = noiseAccState & ACC_MASK;

                channelSignalsBeforeADSR[i] = waveform;

                if ((ch.flags & CHAN_ENABLE_RING_MOD) != 0) {
                    int ringModSrc = ch.ringModSrc == NUM_CHANNELS ? i : ch.ringModSrc; // NUM_CHANNELS = self-mod
                    int other = ch.ringModSrc == NUM_CHANNELS - 1 ? waveChannelSignalBeforeADSR
                            : ringModSrc < NUM_CHANNELS ? channelSignalsBeforeADSR[ringModSrc] : 0;
                    waveform = waveform * other / 0xffff; // ring modulation is just multiplication of two signals!
                }
            } else {
                ch.accumulator &= ACC_MASK;
                ch.noiseAccumulator &= ACC_MASK;
            }

            adsrClock(ch.adsr);

            int output = 0;

            if (!ch.adsr.holdZero) {
                ch.outputBeforeFilter = adsrOutput(ch.adsr, waveform);
                output = anyFilter(ch) ? processFiltersBlock(ch) : ch.outputBeforeFilter;

                if (ch.feedback != 0) {
                    ch.prevOutput2 = ch.prevOutput;
                    ch.prevOutput = output + 0xffff;
                }

                if (!muted[i]) {
                    outputL += output * ch.panningLeft / 0x8f0 * ((ch.phaseInv & INV_SIGNAL_LEFT) != 0 ? -1 : 1);
                    outputR += output * ch.panningRight / 0x8f0 * ((ch.phaseInv & INV_SIGNAL_RIGHT) != 0 ? -1 : 1);
                }
            } else {
                decayFilters(ch);
            }

            channelOutput[i] = output;
        }

        // wavetable/streamed PCM sample channel:

        WaveChan ch = waveChan;

        ch.accumulator += ch.frequency;

        ch.syncBit = (ch.accumulator & (1 << ACC_BITS)) != 0 ? 1 : 0;

        if ((ch.flags & CHAN_ENABLE_HARD_SYNC) != 0) {
            if (syncBitOf(ch.hardSyncSrc) != 0) ch.accumulator = 0;
        }

        int waveform = 0;

        if (!ch.adsr.holdZero) {
            int accState = ch.accumulator;

            if ((ch.flags & CHAN_ENABLE_PHASE_MOD) != 0) {
                ch.accumulator += channelOutputOf(ch.phaseModSource) << 18;
            }

            ch.accumulator &= ACC_MASK;

            if (ch.mode != 0) {
                waveform = ch.streamedSample - 0x7fff;
            } else {
                waveform = (ch.wavetable[(ch.accumulator & ACC_MASK) >>> (ACC_BITS - 8)] << 8) - 0x7fff;
            }

            ch.accumulator = accState & ACC_MASK;

            waveChannelSignalBeforeADSR = waveform;

            if ((ch.flags & CHAN_ENABLE_RING_MOD) != 0) {
                int ringModSrc = ch.ringModSrc == NUM_CHANNELS ? 0xff : ch.ringModSrc; // NUM_CHANNELS = self-mod
                // (the C reads signals[0xff], past the array, for a self-mod: 0 here)
                int other = ch.ringModSrc == 0xff ? waveChannelSignalBeforeADSR
                        : ringModSrc < NUM_CHANNELS ? channelSignalsBeforeADSR[ringModSrc] : 0;
                waveform = waveform * other / 0xffff;
            }
        } else {
            ch.accumulator &= ACC_MASK;
        }

        adsrClock(ch.adsr);

        int output = 0;

        if (!ch.adsr.holdZero) {
            ch.outputBeforeFilter = adsrOutput(ch.adsr, waveform);
            output = anyFilter(ch) ? processFiltersBlock(ch) : ch.outputBeforeFilter;

            if (!muted[NUM_CHANNELS - 1]) {
                outputL += output * ch.panningLeft / 0x8f0 * ((ch.phaseInv & INV_SIGNAL_LEFT) != 0 ? -1 : 1);
                outputR += output * ch.panningRight / 0x8f0 * ((ch.phaseInv & INV_SIGNAL_RIGHT) != 0 ? -1 : 1);
            }
        } else {
            decayFilters(ch);
        }

        waveChannelOutput = output;
    }

    // ----- registers -----

    public void write(int address, int data) {
        address &= 0xffff;
        data &= 0xff;
        int channel = address / REGISTERS_PER_CHANNEL;
        if (channel >= NUM_CHANNELS) return;
        boolean isWave = channel == NUM_CHANNELS - 1;
        Chan c = isWave ? waveChan : chan[channel];
        Channel n = isWave ? null : chan[channel];
        int reg = address % REGISTERS_PER_CHANNEL;

        if (reg >= REGISTER_FILT_BASE && reg < AFTER_FILT) {
            int filter = (reg - REGISTER_FILT_MODE) / REGISTERS_PER_FILTER;
            Filter f = c.filt[filter];
            switch ((reg - REGISTER_FILT_MODE) % REGISTERS_PER_FILTER) {
                case 0 -> f.mode = data;
                case 1 -> {
                    f.cutoff = (f.cutoff & 0x00ff) | (data << 8);
                    setFilterSettings(f);
                }
                case 2 -> {
                    f.cutoff = (f.cutoff & 0xff00) | data;
                    setFilterSettings(f);
                }
                case 3 -> {
                    f.resonance = data;
                    setFilterSettings(f);
                }
                case 4 -> {
                    f.distortionLevel = data;
                    setFilterSettings(f);
                }
                case 5 -> c.connectionMatrix[filter] = data;
                case 6 -> f.outputVolume = data;
                default -> {
                }
            }
            return;
        }

        switch (reg) {
            case REGISTER_FLAGS -> {
                int prevFlags = c.flags;
                c.flags = data;
                if ((prevFlags & CHAN_ENABLE_GATE) != (c.flags & CHAN_ENABLE_GATE)) {
                    gateBit((c.flags & CHAN_ENABLE_GATE) != 0, c.adsr);
                }
                if ((c.flags & CHAN_ENV_RESET) != 0) {
                    c.adsr.envelopeCounter = 0;
                    c.adsr.state = ATTACK;
                    c.adsr.envelopeSpeed = envspdA(c.adsr.a);
                    c.adsr.holdZero = false;
                }
                if ((c.flags & CHAN_PHASE_RESET) != 0) {
                    c.accumulator = 0;
                }
                if (n != null && (c.flags & CHAN_NOISE_PHASE_RESET) != 0) {
                    n.noiseAccumulator = 0;
                    n.lfsr = 0x3fffffff;
                }
                c.flags &= ~(CHAN_ENV_RESET | CHAN_NOISE_PHASE_RESET | CHAN_PHASE_RESET);
            }
            case REGISTER_ADSR_A -> {
                c.adsr.a = data;
                if (c.adsr.state == ATTACK) c.adsr.envelopeSpeed = envspdA(c.adsr.a);
            }
            case REGISTER_ADSR_D -> {
                c.adsr.d = data;
                if (c.adsr.state == DECAY) c.adsr.envelopeSpeed = envspdDr(c.adsr.d);
            }
            case REGISTER_ADSR_S -> {
                c.adsr.s = data;
                if (c.adsr.state == SUSTAIN) c.adsr.envelopeCounter = (long) c.adsr.s << 16;
            }
            case REGISTER_ADSR_SR -> {
                c.adsr.sr = data;
                if (c.adsr.state == SUSTAIN) c.adsr.envelopeSpeed = envspdSr(c.adsr.sr);
            }
            case REGISTER_ADSR_R -> {
                c.adsr.r = data;
                if (c.adsr.state == RELEASE) c.adsr.envelopeSpeed = envspdDr(c.adsr.r);
            }
            case REGISTER_WAVEFORM -> {
                if (n != null) n.waveform = data;
                else waveChan.mode = data;
            }
            case REGISTER_PW_HIGH -> {
                if (n != null) n.pw = (n.pw & 0x00ff) | (data << 8);
                else waveChan.waveAddress = data;
            }
            case REGISTER_PW_LOW -> {
                if (n != null) n.pw = (n.pw & 0xff00) | data;
                else waveChan.wavetable[waveChan.waveAddress] = data;
            }
            case REGISTER_SPECIAL_WAVE -> {
                if (n != null) n.specialWave = data;
            }
            case REGISTER_FREQ_HIGH -> c.frequency = (c.frequency & 0x00ffff) | (data << 16);
            case REGISTER_FREQ_MID -> c.frequency = (c.frequency & 0xff00ff) | (data << 8);
            case REGISTER_FREQ_LOW -> c.frequency = (c.frequency & 0xffff00) | data;
            case REGISTER_ADSR_VOL -> c.adsr.vol = data;
            case REGISTER_MIXMODE -> {
                if (n != null) n.mixMode = data;
            }
            case REGISTER_RING_MOD_SRC -> c.ringModSrc = data;
            case REGISTER_SYNC_SRC -> c.hardSyncSrc = data;
            case REGISTER_PHASE_MOD_SRC -> c.phaseModSource = data;
            case REGISTER_PAN_LEFT -> c.panningLeft = data;
            case REGISTER_PAN_RIGHT -> c.panningRight = data;
            case REGISTER_NOISE_FREQ_HIGH -> {
                if (n != null) n.noiseFrequency = (n.noiseFrequency & 0x00ffff) | (data << 16);
            }
            case REGISTER_NOISE_FREQ_MID -> {
                if (n != null) n.noiseFrequency = (n.noiseFrequency & 0xff00ff) | (data << 8);
            }
            case REGISTER_NOISE_FREQ_LOW -> {
                if (n != null) n.noiseFrequency = (n.noiseFrequency & 0xffff00) | data;
            }
            case REGISTER_NOISE_LFSR_HIGHEST -> {
                if (n != null) n.lfsrTaps = ((n.lfsrTaps & 0x00ffffff) | (data << 24)) & 0x3fffffff;
            }
            case REGISTER_NOISE_LFSR_HIGH -> {
                if (n != null) n.lfsrTaps = ((n.lfsrTaps & 0xff00ffff) | (data << 16)) & 0x3fffffff;
            }
            case REGISTER_NOISE_LFSR_MID -> {
                if (n != null) n.lfsrTaps = ((n.lfsrTaps & 0xffff00ff) | (data << 8)) & 0x3fffffff;
            }
            case REGISTER_NOISE_LFSR_LOW -> {
                if (n != null) n.lfsrTaps = ((n.lfsrTaps & 0xffffff00) | data) & 0x3fffffff;
            }
            case REGISTER_STREAMED_SAMPLE_HIGH -> {
                if (n == null) waveChan.streamedSample = (waveChan.streamedSample & 0x00ff) | (data << 8);
            }
            case REGISTER_STREAMED_SAMPLE_LOW -> {
                if (n == null) waveChan.streamedSample = (waveChan.streamedSample & 0xff00) | data;
            }
            case REGISTER_PHASE_INVERSION -> c.phaseInv = data;
            case REGISTER_FEEDBACK -> {
                if (n != null) n.feedback = data * data;
            }
            default -> {
            }
        }
    }

    public void setMuted(int ch, boolean mute) {
        muted[ch] = mute;
    }

    public void setClockRate(int clock) {
        clockRate = clock;
    }
}
