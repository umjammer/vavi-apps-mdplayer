/*
 * SameBoy's APU (apu.c, timing.c) as furnace carries it (platform/sound/gb), ported.
 * Copyright (c) 2015-2021 Lior Halphon, MIT license.
 */

package mdplayer.lib.gb;

/**
 * The Game Boy APU furnace plays its GB systems with: SameBoy's, with the DIV timer that clocks its frame
 * sequencer. {@link #write} a register (0x10..0x3f, I/O space offsets), {@link #advanceCycles} by the core
 * quality, read {@link #finalLeft}/{@link #finalRight}.
 * <p>
 * C's unsigned 8/16 bit fields are masked where they can wrap; the GB_sample_t fields are int16 and the
 * sums into them are truncated as C does.
 */
public class GbApu {

    public static final int MODEL_DMG_B = 0x002, MODEL_CGB_C = 0x203, MODEL_CGB_E = 0x205, MODEL_AGB = 0x206,
            MODEL_AGB_NATIVE = 0x226;
    private static final int MODEL_CGB_FAMILY = 0x200;

    private static final int GB_CLOCK_RATE = 0x400000;
    private static final int DAC_DECAY_SPEED = 20000, DAC_ATTACK_SPEED = 20000;
    private static final int MAX_CH_AMP = 0xFF0;
    private static final int CH_STEP = MAX_CH_AMP / 0xF / 8;
    private static final int INTERNAL_DIV_CYCLES = 0x40000;

    private static final int SQUARE_1 = 0, SQUARE_2 = 1, WAVE = 2, NOISE = 3, N_CHANNELS = 4;

    private static final int NR10 = 0x10, NR11 = 0x11, NR12 = 0x12, NR13 = 0x13, NR14 = 0x14,
            NR21 = 0x16, NR22 = 0x17, NR23 = 0x18, NR24 = 0x19,
            NR30 = 0x1a, NR31 = 0x1b, NR32 = 0x1c, NR33 = 0x1d, NR34 = 0x1e,
            NR41 = 0x20, NR42 = 0x21, NR43 = 0x22, NR44 = 0x23,
            NR50 = 0x24, NR51 = 0x25, NR52 = 0x26, WAV_START = 0x30, WAV_END = 0x3f;

    private static final int SKIP_DIV_EVENT_INACTIVE = 0, SKIP_DIV_EVENT_SKIPPED = 1, SKIP_DIV_EVENT_SKIP = 2;

    private static final int[] DUTIES = {
            0, 0, 0, 0, 0, 0, 0, 1,
            1, 0, 0, 0, 0, 0, 0, 1,
            1, 0, 0, 0, 0, 1, 1, 1,
            0, 1, 1, 1, 1, 1, 1, 0,
    };

    // ----- GB_gameboy_t (the part furnace keeps) -----

    private final int model;
    private final int[] io = new int[0x80];
    private int divCycles, divState, divCounter;

    // ----- GB_apu_t -----

    /** an envelope: current_volume, volume_countdown and its GB_envelope_clock_t */
    private static final class Env {
        int currentVolume, volumeCountdown;
        boolean locked, clock;
    }

    private static final class Square {
        int pulseLength, currentSampleIndex, sampleCountdown, sampleLength;
        boolean lengthEnabled;
        final Env env = new Env();
    }

    private boolean globalEnable;
    private int apuCycles;
    private final int[] samples = new int[N_CHANNELS];
    private final boolean[] isActive = new boolean[N_CHANNELS];
    private int divDivider, lfDiv, squareSweepCountdown, squareSweepCalculateCountdown;
    private int sweepLengthAddend, shadowSweepSampleLength;
    private boolean unshiftedSweep;
    private final Square[] square = {new Square(), new Square()};
    // wave channel
    private boolean waveEnable;
    private int wavePulseLength, waveShift, waveSampleLength;
    private boolean waveLengthEnabled, waveDoubleLength, waveBankSelect, waveForce3;
    private int waveSampleCountdown, waveCurrentSampleIndex, waveCurrentSample;
    private final int[] waveForm = new int[64];
    private boolean waveFormJustRead;
    // noise channel
    private int noisePulseLength;
    private final Env noiseEnv = new Env();
    private int lfsr;
    private boolean narrow;
    private int counterCountdown, counter;
    private boolean noiseLengthEnabled;
    private int alignment;

    private int skipDivEvent;
    private boolean currentLfsrSample;
    private int channel1RestartHold, channel4Delta;
    private boolean channel4CountdownReloaded;
    private int channel4DmgDelayedStart, channel1CompletedAddend;

    // ----- GB_apu_output_t -----

    private final int sampleRate;
    private double sampleCycles;
    private final double cyclesPerSample;
    private int cyclesSinceRender;
    private final int[] lastUpdate = new int[N_CHANNELS];
    private final short[] currentL = new short[N_CHANNELS], currentR = new short[N_CHANNELS];
    private final short[] summedL = new short[N_CHANNELS], summedR = new short[N_CHANNELS];
    private final double[] dacDischarge = new double[N_CHANNELS];
    /** the output, int16 */
    public short finalLeft, finalRight;

    /** memset(gb, 0) with the model set, GB_apu_init(), GB_set_sample_rate() (DivPlatformGB::reset) */
    public GbApu(int model, int sampleRate) {
        this.model = model;
        apuInit();
        this.sampleRate = sampleRate;
        cyclesPerSample = 2 * GB_CLOCK_RATE / (double) sampleRate;
    }

    private boolean cgb() {
        return (model & MODEL_CGB_FAMILY) != 0;
    }

    // ----- apu.c -----

    private void refreshChannel(int index, int cyclesOffset) {
        int multiplier = cyclesSinceRender + cyclesOffset - lastUpdate[index];
        summedL[index] = (short) (summedL[index] + currentL[index] * multiplier);
        summedR[index] = (short) (summedR[index] + currentR[index] * multiplier);
        lastUpdate[index] = cyclesSinceRender + cyclesOffset;
    }

    private boolean isDacEnabled(int index) {
        if (model >= MODEL_AGB) return true;
        return switch (index) {
            case SQUARE_1 -> (io[NR12] & 0xF8) != 0;
            case SQUARE_2 -> (io[NR22] & 0xF8) != 0;
            case WAVE -> waveEnable;
            case NOISE -> (io[NR42] & 0xF8) != 0;
            default -> false;
        };
    }

    private int agbBiasForChannel(int index) {
        if (!isActive[index]) return 0;
        return switch (index) {
            case SQUARE_1 -> square[SQUARE_1].env.currentVolume;
            case SQUARE_2 -> square[SQUARE_2].env.currentVolume;
            case NOISE -> noiseEnv.currentVolume;
            default -> 0;
        };
    }

    /** @param value int8 */
    private void updateSample(int index, int value, int cyclesOffset) {
        value = (byte) value;
        if (model >= MODEL_AGB) {
            samples[index] = value & 0xff;
            if (sampleRate != 0) {
                int rightVolume = (io[NR50] & 7) + 1;
                int leftVolume = ((io[NR50] >> 4) & 7) + 1;
                if (index == WAVE) value = (byte) (value ^ 0xF); // channel 3 is inverted on the AGB
                int bias = agbBiasForChannel(index);
                short r = (io[NR51] & (1 << index)) != 0 ? (short) ((0xf - value * 2 + bias) * rightVolume) : (short) (0xf * rightVolume);
                short l = (io[NR51] & (0x10 << index)) != 0 ? (short) ((0xf - value * 2 + bias) * leftVolume) : (short) (0xf * leftVolume);
                if (currentL[index] != l || currentR[index] != r) {
                    refreshChannel(index, cyclesOffset);
                    currentL[index] = l;
                    currentR[index] = r;
                }
            }
            return;
        }
        if (!isDacEnabled(index)) {
            value = (byte) samples[index];
        } else {
            samples[index] = value & 0xff;
        }
        if (sampleRate != 0) {
            int rightVolume = 0;
            if ((io[NR51] & (1 << index)) != 0) rightVolume = (io[NR50] & 7) + 1;
            int leftVolume = 0;
            if ((io[NR51] & (0x10 << index)) != 0) leftVolume = ((io[NR50] >> 4) & 7) + 1;
            short l = (short) ((0xf - value * 2) * leftVolume), r = (short) ((0xf - value * 2) * rightVolume);
            if (currentL[index] != l || currentR[index] != r) {
                refreshChannel(index, cyclesOffset);
                currentL[index] = l;
                currentR[index] = r;
            }
        }
    }

    private static double smooth(double x) {
        return 3 * x * x - 2 * x * x * x;
    }

    private void render() {
        short outL = 0, outR = 0;
        for (int i = 0; i < N_CHANNELS; i++) {
            double multiplier = CH_STEP;
            if (model < MODEL_AGB) {
                if (!isDacEnabled(i)) {
                    dacDischarge[i] -= ((double) DAC_DECAY_SPEED) / Integer.toUnsignedLong(sampleRate);
                    if (dacDischarge[i] < 0) {
                        multiplier = 0;
                        dacDischarge[i] = 0;
                    } else {
                        multiplier *= smooth(dacDischarge[i]);
                    }
                } else {
                    dacDischarge[i] += ((double) DAC_ATTACK_SPEED) / Integer.toUnsignedLong(sampleRate);
                    if (dacDischarge[i] > 1) {
                        dacDischarge[i] = 1;
                    } else {
                        multiplier *= smooth(dacDischarge[i]);
                    }
                }
            }
            if (lastUpdate[i] == 0) {
                outL = (short) (int) (outL + currentL[i] * multiplier);
                outR = (short) (int) (outR + currentR[i] * multiplier);
            } else {
                refreshChannel(i, 0);
                double div = Integer.toUnsignedLong(cyclesSinceRender);
                outL = (short) (int) (outL + summedL[i] * multiplier / div);
                outR = (short) (int) (outR + summedR[i] * multiplier / div);
                summedL[i] = summedR[i] = 0;
            }
            lastUpdate[i] = 0;
        }
        cyclesSinceRender = 0;
        // furnace leaves the high pass off (GB_HIGHPASS_OFF) and the interference at 0
        finalLeft = outL;
        finalRight = outR;
    }

    private void updateSquareSample(int index) {
        Square s = square[index];
        if ((s.currentSampleIndex & 0x80) != 0) return;
        int duty = io[index == SQUARE_1 ? NR11 : NR21] >> 6;
        updateSample(index, DUTIES[s.currentSampleIndex + duty * 8] != 0 ? s.env.currentVolume : 0, 0);
    }

    private static void nrx2Glitch0(Env e, int value, int oldValue) {
        if (e.clock) e.volumeCountdown = value & 7;
        boolean shouldTick = (value & 7) != 0 && (oldValue & 7) == 0 && !e.locked;
        boolean shouldInvert = ((value & 8) ^ (oldValue & 8)) != 0;
        if ((value & 0xF) == 8 && (oldValue & 0xF) == 8 && !e.locked) shouldTick = true;
        if (shouldInvert) {
            if ((value & 8) != 0) {
                if ((oldValue & 7) == 0 && !e.locked) {
                    e.currentVolume ^= 0xF;
                } else {
                    e.currentVolume = (0xE - e.currentVolume) & 0xF;
                }
                shouldTick = false;
            } else {
                e.currentVolume = (0x10 - e.currentVolume) & 0xF;
            }
        }
        if (shouldTick) {
            if ((value & 8) != 0) e.currentVolume++;
            else e.currentVolume--;
            e.currentVolume &= 0xF;
        } else if ((value & 7) == 0 && e.clock) {
            if (!shouldInvert) {
                if (e.currentVolume == 0xF && (value & 8) != 0) e.locked = true;
                else if (e.currentVolume == 0 && (value & 8) == 0) e.locked = true;
            } else if (e.currentVolume == 1 && (value & 8) == 0) {
                e.locked = true;
            } else if (e.currentVolume == 0xE && (value & 8) != 0) {
                e.locked = true;
            }
            e.clock = false;
        }
    }

    private void nrx2Glitch(Env e, int value, int oldValue) {
        if (model <= MODEL_CGB_C) {
            nrx2Glitch0(e, 0xFF, oldValue);
            nrx2Glitch0(e, value, 0xFF);
        } else {
            nrx2Glitch0(e, value, oldValue);
        }
    }

    private void tickSquareEnvelope(int index) {
        int nrx2 = io[index == SQUARE_1 ? NR12 : NR22];
        Env e = square[index].env;
        if (e.locked) return;
        if ((nrx2 & 7) == 0) return;
        if ((nrx2 & 8) != 0) {
            if (e.currentVolume < 0xF) e.currentVolume++;
            else e.locked = true;
        } else {
            if (e.currentVolume > 0) e.currentVolume--;
            else e.locked = true;
        }
        if (isActive[index]) updateSquareSample(index);
    }

    private void tickNoiseEnvelope() {
        int nr42 = io[NR42];
        Env e = noiseEnv;
        if (e.locked) return;
        if ((nr42 & 7) == 0) return;
        if ((nr42 & 8) != 0) {
            if (e.currentVolume < 0xF) e.currentVolume++;
            else e.locked = true;
        } else {
            if (e.currentVolume > 0) e.currentVolume--;
            else e.locked = true;
        }
        if (isActive[NOISE]) updateSample(NOISE, (lfsr & 1) != 0 ? e.currentVolume : 0, 0);
    }

    private void triggerSweepCalculation() {
        if ((io[NR10] & 0x70) != 0 && squareSweepCountdown == 7) {
            if ((io[NR10] & 0x07) != 0) {
                square[SQUARE_1].sampleLength = (sweepLengthAddend + shadowSweepSampleLength + ((io[NR10] & 0x8) != 0 ? 1 : 0)) & 0x7FF;
            }
            if (channel1RestartHold == 0) {
                sweepLengthAddend = (square[SQUARE_1].sampleLength >> (io[NR10] & 7)) & 0xffff;
            }
            squareSweepCalculateCountdown = ((io[NR10] & 0x7) * 2 + 5 - lfDiv) & 0xff;
            unshiftedSweep = (io[NR10] & 0x7) == 0;
            squareSweepCountdown = ((io[NR10] >> 4) & 7) ^ 7;
        }
    }

    private void divEvent() {
        if (!globalEnable) return;
        if (skipDivEvent == SKIP_DIV_EVENT_SKIP) {
            skipDivEvent = SKIP_DIV_EVENT_SKIPPED;
            return;
        }
        if (skipDivEvent == SKIP_DIV_EVENT_SKIPPED) {
            skipDivEvent = SKIP_DIV_EVENT_INACTIVE;
        } else {
            divDivider = (divDivider + 1) & 0xff;
        }
        if ((divDivider & 7) == 7) {
            for (int i = SQUARE_2 + 1; i-- > 0; ) {
                Env e = square[i].env;
                if (!e.clock) e.volumeCountdown = (e.volumeCountdown - 1) & 7;
            }
            if (!noiseEnv.clock) noiseEnv.volumeCountdown = (noiseEnv.volumeCountdown - 1) & 7;
        }
        for (int i = SQUARE_2 + 1; i-- > 0; ) {
            if (square[i].env.clock) {
                tickSquareEnvelope(i);
                square[i].env.clock = false;
            }
        }
        if (noiseEnv.clock) {
            tickNoiseEnvelope();
            noiseEnv.clock = false;
        }
        if ((divDivider & 1) == 1) {
            for (int i = SQUARE_2 + 1; i-- > 0; ) {
                Square s = square[i];
                if (s.lengthEnabled && s.pulseLength != 0) {
                    s.pulseLength = (s.pulseLength - 1) & 0xffff;
                    if (s.pulseLength == 0) {
                        isActive[i] = false;
                        updateSample(i, 0, 0);
                    }
                }
            }
            if (waveLengthEnabled && wavePulseLength != 0) {
                wavePulseLength = (wavePulseLength - 1) & 0xffff;
                if (wavePulseLength == 0) {
                    isActive[WAVE] = false;
                    updateSample(WAVE, 0, 0);
                }
            }
            if (noiseLengthEnabled && noisePulseLength != 0) {
                noisePulseLength = (noisePulseLength - 1) & 0xffff;
                if (noisePulseLength == 0) {
                    isActive[NOISE] = false;
                    updateSample(NOISE, 0, 0);
                }
            }
        }
        if ((divDivider & 3) == 3) {
            squareSweepCountdown = (squareSweepCountdown + 1) & 7;
            triggerSweepCalculation();
        }
    }

    private void divSecondaryEvent() {
        for (int i = SQUARE_2 + 1; i-- > 0; ) {
            int nrx2 = io[i == SQUARE_1 ? NR12 : NR22];
            Env e = square[i].env;
            if (isActive[i] && e.volumeCountdown == 0) {
                e.volumeCountdown = nrx2 & 7;
                e.clock = e.volumeCountdown != 0;
            }
        }
        if (isActive[NOISE] && noiseEnv.volumeCountdown == 0) {
            noiseEnv.volumeCountdown = io[NR42] & 7;
            noiseEnv.clock = noiseEnv.volumeCountdown != 0;
        }
    }

    private void stepLfsr(int cyclesOffset) {
        int highBitMask = narrow ? 0x4040 : 0x4000;
        boolean newHighBit = ((lfsr ^ (lfsr >> 1) ^ 1) & 1) != 0;
        lfsr >>= 1;
        if (newHighBit) lfsr |= highBitMask;
        else lfsr &= ~highBitMask;
        lfsr &= 0xffff;
        currentLfsrSample = (lfsr & 1) != 0;
        if (isActive[NOISE]) updateSample(NOISE, currentLfsrSample ? noiseEnv.currentVolume : 0, cyclesOffset);
    }

    private void apuRun() {
        int cycles = (apuCycles >> 2) & 0xff; // 4 MHz to 2 MHz
        apuCycles = 0;
        if (cycles == 0) return;

        boolean startCh4 = false;
        if (channel4DmgDelayedStart != 0) {
            if (channel4DmgDelayedStart == cycles) {
                channel4DmgDelayedStart = 0;
                startCh4 = true;
            } else if (channel4DmgDelayedStart > cycles) {
                channel4DmgDelayedStart -= cycles;
            } else {
                // split it into two
                cycles -= channel4DmgDelayedStart;
                apuCycles = (channel4DmgDelayedStart * 4) & 0xff;
                apuRun();
            }
        }
        lfDiv ^= cycles & 1; // to align the square signal to 1MHz
        alignment = (alignment + cycles) & 0xff;

        if (squareSweepCalculateCountdown != 0 &&
                (((io[NR10] & 7) != 0 || unshiftedSweep) || squareSweepCalculateCountdown <= 3)) {
            if (squareSweepCalculateCountdown > cycles) {
                squareSweepCalculateCountdown -= cycles;
            } else {
                // APU bug: sweep frequency is checked after adding the sweep delta twice
                if (channel1RestartHold == 0) shadowSweepSampleLength = square[SQUARE_1].sampleLength;
                if ((io[NR10] & 8) != 0) sweepLengthAddend ^= 0x7FF;
                if (shadowSweepSampleLength + sweepLengthAddend > 0x7FF && (io[NR10] & 8) == 0) {
                    isActive[SQUARE_1] = false;
                    updateSample(SQUARE_1, 0, squareSweepCalculateCountdown - cycles);
                }
                channel1CompletedAddend = sweepLengthAddend;
                squareSweepCalculateCountdown = 0;
            }
        }

        if (channel1RestartHold != 0) {
            if (channel1RestartHold > cycles) channel1RestartHold -= cycles;
            else channel1RestartHold = 0;
        }

        for (int i = SQUARE_1; i <= SQUARE_2; i++) {
            if (isActive[i]) {
                Square s = square[i];
                int cyclesLeft = cycles;
                while (cyclesLeft > s.sampleCountdown) {
                    cyclesLeft -= s.sampleCountdown + 1;
                    s.sampleCountdown = ((s.sampleLength ^ 0x7FF) * 2 + 1) & 0xffff;
                    s.currentSampleIndex = (s.currentSampleIndex + 1) & 0x7;
                    updateSquareSample(i);
                }
                if (cyclesLeft != 0) s.sampleCountdown = (s.sampleCountdown - cyclesLeft) & 0xffff;
            }
        }

        waveFormJustRead = false;
        if (isActive[WAVE]) {
            int cyclesLeft = cycles;
            while (cyclesLeft > waveSampleCountdown) {
                int base = (!waveDoubleLength && waveBankSelect) ? 32 : 0;
                cyclesLeft -= waveSampleCountdown + 1;
                waveSampleCountdown = (waveSampleLength ^ 0x7FF) & 0xffff;
                waveCurrentSampleIndex = (waveCurrentSampleIndex + 1) & (waveDoubleLength ? 0x3F : 0x1F);
                waveCurrentSample = waveForm[base + waveCurrentSampleIndex] & 0xff;
                updateSample(WAVE, waveSample(), cycles - cyclesLeft);
                waveFormJustRead = true;
            }
            if (cyclesLeft != 0) {
                waveSampleCountdown = (waveSampleCountdown - cyclesLeft) & 0xffff;
                waveFormJustRead = false;
            }
        }

        // the noise channel can step even if inactive on the DMG
        if (isActive[NOISE] || !cgb()) {
            int cyclesLeft = cycles;
            int divisor = (io[NR43] & 0x07) << 2;
            if (divisor == 0) divisor = 2;
            if (counterCountdown == 0) counterCountdown = divisor;
            while (cyclesLeft >= counterCountdown) {
                cyclesLeft -= counterCountdown;
                counterCountdown = (divisor + channel4Delta) & 0xff;
                channel4Delta = 0;
                boolean oldBit = ((counter >> (io[NR43] >> 4)) & 1) != 0;
                counter = (counter + 1) & 0x3FFF;
                boolean newBit = ((counter >> (io[NR43] >> 4)) & 1) != 0;
                if (newBit && !oldBit) stepLfsr(cycles - cyclesLeft);
            }
            if (cyclesLeft != 0) {
                counterCountdown = (counterCountdown - cyclesLeft) & 0xff;
                channel4CountdownReloaded = false;
            } else {
                channel4CountdownReloaded = true;
            }
        }

        if (sampleRate != 0) {
            cyclesSinceRender += cycles;
            if (sampleCycles >= cyclesPerSample) {
                sampleCycles -= cyclesPerSample;
                render();
            }
        }
        if (startCh4) write(NR44, io[NR44] | 0x80);
    }

    /** int8: the current wave sample, shifted by the volume */
    private int waveSample() {
        return (byte) (waveForce3 ? (waveCurrentSample * 3) >> 2 : waveCurrentSample >> waveShift);
    }

    private void apuInit() {
        // memset(&gb->apu, 0)
        globalEnable = false;
        apuCycles = 0;
        java.util.Arrays.fill(samples, 0);
        java.util.Arrays.fill(isActive, false);
        divDivider = lfDiv = squareSweepCountdown = squareSweepCalculateCountdown = 0;
        sweepLengthAddend = shadowSweepSampleLength = 0;
        unshiftedSweep = false;
        for (int i = 0; i < 2; i++) square[i] = new Square();
        waveEnable = false;
        wavePulseLength = waveShift = waveSampleLength = 0;
        waveLengthEnabled = waveDoubleLength = waveBankSelect = waveForce3 = false;
        waveSampleCountdown = waveCurrentSampleIndex = waveCurrentSample = 0;
        java.util.Arrays.fill(waveForm, 0);
        waveFormJustRead = false;
        noisePulseLength = 0;
        noiseEnv.currentVolume = noiseEnv.volumeCountdown = 0;
        noiseEnv.locked = noiseEnv.clock = false;
        lfsr = 0;
        narrow = false;
        counterCountdown = counter = 0;
        noiseLengthEnabled = false;
        alignment = 0;
        skipDivEvent = 0;
        currentLfsrSample = false;
        channel1RestartHold = channel4Delta = 0;
        channel4CountdownReloaded = false;
        channel4DmgDelayedStart = channel1CompletedAddend = 0;

        // restore the wave form
        for (int reg = WAV_START; reg <= WAV_END; reg++) {
            waveForm[(reg - WAV_START) * 2] = io[reg] >> 4;
            waveForm[(reg - WAV_START) * 2 + 1] = io[reg] & 0xF;
            waveForm[(reg - WAV_START) * 2 + 32] = io[reg] >> 4;
            waveForm[(reg - WAV_START) * 2 + 33] = io[reg] & 0xF;
        }
        lfDiv = 1;
        // APU glitch: turning the APU on while DIV's bit 4 is on skips the first DIV/APU event
        if ((divCounter & 0x1000) != 0) {
            skipDivEvent = SKIP_DIV_EVENT_SKIP;
            divDivider = 1;
        }
    }

    private int effectiveChannel4Counter() {
        int c = counter;
        switch (model) {
            case MODEL_DMG_B, MODEL_CGB_C -> {
                if ((c & 8) != 0) c |= 0xE;
                if ((c & 0x80) != 0) c |= 0xFF;
                if ((c & 0x100) != 0) c |= 0x1;
                if ((c & 0x200) != 0) c |= 0x2;
                if ((c & 0x400) != 0) c |= 0x4;
                if ((c & 0x800) != 0) {
                    if ((io[NR43] & 8) != 0) c |= 0x400;
                    c |= 0x8;
                }
                if ((c & 0x1000) != 0) c |= 0x10;
                if ((c & 0x2000) != 0) c |= 0x20;
            }
            case MODEL_CGB_E -> {
                if ((c & ((io[NR43] & 8) != 0 ? 0x40 : 0x80)) != 0) c |= 0xFF;
                if ((c & 0x1000) != 0) c |= 0x10;
            }
            default -> {
            }
        }
        return c & 0xffff;
    }

    /** GB_apu_write */
    public void write(int reg, int value) {
        reg &= 0xff;
        value &= 0xff;
        if (!globalEnable && reg != NR52 && reg < WAV_START &&
                (cgb() || (reg != NR11 && reg != NR21 && reg != NR31 && reg != NR41))) {
            return;
        }
        if (reg >= WAV_START && reg <= WAV_END && isActive[WAVE]) {
            if (!cgb() && !waveFormJustRead) return;
            reg = WAV_START + waveCurrentSampleIndex / 2;
        }

        switch (reg) {
            case NR50, NR51 -> {
                io[reg] = value;
                for (int i = N_CHANNELS; i-- > 0; ) updateSample(i, samples[i], 0);
            }
            case NR52 -> {
                int[] oldPulseLengths = {square[0].pulseLength & 0xff, square[1].pulseLength & 0xff,
                        wavePulseLength & 0xff, noisePulseLength & 0xff}; // (uint8_t[])
                if ((value & 0x80) != 0 && !globalEnable) {
                    apuInit();
                    globalEnable = true;
                } else if ((value & 0x80) == 0 && globalEnable) {
                    for (int i = N_CHANNELS; i-- > 0; ) updateSample(i, 0, 0);
                    apuInit0();
                    for (int r = NR10; r < WAV_START; r++) io[r] = 0;
                    globalEnable = false;
                }
                if (!cgb() && (value & 0x80) != 0) {
                    square[0].pulseLength = oldPulseLengths[0];
                    square[1].pulseLength = oldPulseLengths[1];
                    wavePulseLength = oldPulseLengths[2];
                    noisePulseLength = oldPulseLengths[3];
                }
            }
            case NR10 -> {
                boolean oldNegate = (io[NR10] & 8) != 0;
                io[NR10] = value;
                if (shadowSweepSampleLength + channel1CompletedAddend + (oldNegate ? 1 : 0) > 0x7FF && (value & 8) == 0) {
                    isActive[SQUARE_1] = false;
                    updateSample(SQUARE_1, 0, 0);
                }
                triggerSweepCalculation();
            }
            case NR11, NR21 -> {
                int index = reg == NR21 ? SQUARE_2 : SQUARE_1;
                square[index].pulseLength = 0x40 - (value & 0x3f);
                if (!globalEnable) value &= 0x3f;
            }
            case NR12, NR22 -> {
                int index = reg == NR22 ? SQUARE_2 : SQUARE_1;
                if ((value & 0xF8) == 0) {
                    io[reg] = value; // disables the DAC
                    isActive[index] = false;
                    updateSample(index, 0, 0);
                } else if (isActive[index]) {
                    nrx2Glitch(square[index].env, value, io[reg]);
                    updateSquareSample(index);
                }
            }
            case NR13, NR23 -> {
                int index = reg == NR23 ? SQUARE_2 : SQUARE_1;
                square[index].sampleLength = (square[index].sampleLength & ~0xFF) | (value & 0xFF);
            }
            case NR14, NR24 -> writeNrX4(reg == NR24 ? SQUARE_2 : SQUARE_1, value);
            case NR30 -> {
                waveEnable = (value & 0x80) != 0;
                if (!waveEnable) {
                    isActive[WAVE] = false;
                    updateSample(WAVE, 0, 0);
                }
                if (model == MODEL_AGB_NATIVE) {
                    waveBankSelect = (value & 0x40) != 0;
                    waveDoubleLength = (value & 0x20) != 0;
                }
            }
            case NR31 -> wavePulseLength = 0x100 - value;
            case NR32 -> {
                waveShift = new int[] {4, 0, 1, 2}[(value >> 5) & 3];
                if (model == MODEL_AGB_NATIVE) waveForce3 = (value & 0x80) != 0;
                if (isActive[WAVE]) updateSample(WAVE, waveSample(), 0);
            }
            case NR33 -> waveSampleLength = (waveSampleLength & ~0xFF) | (value & 0xFF);
            case NR34 -> writeNr34(value);
            case NR41 -> noisePulseLength = 0x40 - (value & 0x3f);
            case NR42 -> {
                if ((value & 0xF8) == 0) {
                    io[reg] = value; // disables the DAC
                    isActive[NOISE] = false;
                    updateSample(NOISE, 0, 0);
                } else if (isActive[NOISE]) {
                    nrx2Glitch(noiseEnv, value, io[reg]);
                    updateSample(NOISE, currentLfsrSample ? noiseEnv.currentVolume : 0, 0);
                }
            }
            case NR43 -> {
                narrow = (value & 8) != 0;
                int effectiveCounter = effectiveChannel4Counter();
                boolean oldBit = ((effectiveCounter >> (io[NR43] >> 4)) & 1) != 0;
                io[NR43] = value;
                boolean newBit = ((effectiveCounter >> (io[NR43] >> 4)) & 1) != 0;
                if (channel4CountdownReloaded) {
                    int divisor = (io[NR43] & 0x07) << 2;
                    if (divisor == 0) divisor = 2;
                    int[] t = model > MODEL_CGB_C ? new int[] {2, 1, 0, 3} : new int[] {2, 1, 4, 3};
                    counterCountdown = (divisor + (divisor == 2 ? 0 : t[alignment & 3])) & 0xff;
                    channel4Delta = 0;
                }
                if (newBit && (!oldBit || model <= MODEL_CGB_C)) {
                    if (model <= MODEL_CGB_C) {
                        boolean previousNarrow = narrow;
                        narrow = true;
                        stepLfsr(0);
                        narrow = previousNarrow;
                    } else {
                        stepLfsr(0);
                    }
                }
            }
            case NR44 -> writeNr44(value);
            default -> {
                if (reg >= WAV_START && reg <= WAV_END) {
                    int base = 0;
                    if (model == MODEL_AGB_NATIVE && (!globalEnable || !waveBankSelect)) base = 32;
                    waveForm[base + (reg - WAV_START) * 2] = value >> 4;
                    waveForm[base + (reg - WAV_START) * 2 + 1] = value & 0xF;
                }
            }
        }
        io[reg] = value;
    }

    /** memset(&gb->apu, 0) alone (turning the APU off) */
    private void apuInit0() {
        int divCounterSave = divCounter;
        int[] ioSave = io.clone();
        java.util.Arrays.fill(io, WAV_START, WAV_END + 1, 0); // so apuInit's wave restore leaves zeros
        divCounter = 0; // so apuInit's skip glitch is not taken
        apuInit();
        lfDiv = 0;
        System.arraycopy(ioSave, WAV_START, io, WAV_START, WAV_END - WAV_START + 1);
        divCounter = divCounterSave;
    }

    private void writeNrX4(int index, int value) {
        Square s = square[index];
        int nrx2 = index == SQUARE_1 ? NR12 : NR22;
        boolean wasActive = isActive[index];
        if ((value & 0x80) == 0 && isActive[index]) {
            if (model == MODEL_CGB_E || (s.sampleCountdown & 1) != 0) {
                if (s.sampleCountdown >> 1 == (s.sampleLength ^ 0x7FF)) {
                    s.currentSampleIndex = (s.currentSampleIndex - 1) & 7;
                }
            }
        }
        int oldSampleLength = s.sampleLength;
        s.sampleLength = (s.sampleLength & 0xFF) | ((value & 7) << 8);
        if ((value & 0x80) != 0) {
            s.env.locked = false;
            s.env.clock = false;
            if (!isActive[index]) {
                s.sampleCountdown = (s.sampleLength ^ 0x7FF) * 2 + 6 - lfDiv;
                if (model <= MODEL_CGB_C && lfDiv != 0) s.sampleCountdown += 2;
            } else {
                int extraDelay = 0;
                if (model == MODEL_CGB_E) {
                    if ((value & 4) == 0 && ((((s.sampleCountdown - 1) / 2) & 0x400) == 0)) {
                        s.currentSampleIndex = (s.currentSampleIndex + 1) & 0x7;
                        isActive[index] = true;
                    } else if (s.sampleLength == 0x7FF && oldSampleLength != 0x7FF && (s.currentSampleIndex & 0x80) != 0) {
                        extraDelay += 2;
                    }
                }
                // timing quirk: if already active, sound starts 2 (2MHz) ticks earlier
                s.sampleCountdown = (s.sampleLength ^ 0x7FF) * 2 + 4 - lfDiv + extraDelay;
                if (model <= MODEL_CGB_C && lfDiv != 0) s.sampleCountdown += 2;
            }
            s.sampleCountdown &= 0xffff;
            s.env.currentVolume = io[nrx2] >> 4;
            if (isActive[index]) updateSquareSample(index);
            s.env.volumeCountdown = io[nrx2] & 7;
            if ((io[nrx2] & 0xF8) != 0 && !isActive[index]) {
                isActive[index] = true;
                updateSample(index, 0, 0);
                s.currentSampleIndex |= 0x80; // not actually playing yet
            }
            if (s.pulseLength == 0) {
                s.pulseLength = 0x40;
                s.lengthEnabled = false;
            }
            if (index == SQUARE_1) {
                shadowSweepSampleLength = 0;
                channel1CompletedAddend = 0;
                if ((io[NR10] & 7) != 0) {
                    // APU bug: if shift is nonzero, overflow check also occurs on trigger
                    squareSweepCalculateCountdown = ((io[NR10] & 0x7) * 2 + 5 - lfDiv) & 0xff;
                    unshiftedSweep = false;
                    if (!wasActive) squareSweepCalculateCountdown = (squareSweepCalculateCountdown + 2) & 0xff;
                    sweepLengthAddend = (square[SQUARE_1].sampleLength >> (io[NR10] & 7)) & 0xffff;
                } else {
                    sweepLengthAddend = 0;
                }
                channel1RestartHold = (2 - lfDiv + (cgb() ? 1 : 0) * 2) & 0xff;
                if (model <= MODEL_CGB_C && lfDiv != 0) channel1RestartHold = (channel1RestartHold + 2) & 0xff;
                squareSweepCountdown = ((io[NR10] >> 4) & 7) ^ 7;
            }
        }
        // APU glitch: if length is enabled while the DIV-divider's LSB is 1, tick the length once
        if ((value & 0x40) != 0 && !s.lengthEnabled && (divDivider & 1) != 0 && s.pulseLength != 0) {
            s.pulseLength--;
            if (s.pulseLength == 0) {
                if ((value & 0x80) != 0) {
                    s.pulseLength = 0x3F;
                } else {
                    isActive[index] = false;
                    updateSample(index, 0, 0);
                }
            }
        }
        s.lengthEnabled = (value & 0x40) != 0;
    }

    private void writeNr34(int value) {
        waveSampleLength = (waveSampleLength & 0xFF) | ((value & 7) << 8);
        if ((value & 0x80) != 0) {
            // DMG bug: wave RAM gets corrupted if the channel is retriggered 1 cycle before the APU reads from it
            if (!cgb() && isActive[WAVE] && waveSampleCountdown == 0 && waveEnable) {
                int offset = ((waveCurrentSampleIndex + 1) >> 1) & 0xF;
                if (offset < 4) {
                    io[WAV_START] = io[WAV_START + offset];
                    waveForm[0] = waveForm[offset / 2];
                    waveForm[1] = waveForm[offset / 2 + 1];
                } else {
                    System.arraycopy(io, WAV_START + (offset & ~3), io, WAV_START, 4);
                    System.arraycopy(waveForm, (offset & ~3) * 2, waveForm, 0, 8);
                }
            }
            if (!isActive[WAVE]) {
                isActive[WAVE] = true;
                updateSample(WAVE, waveSample(), 0);
            }
            waveSampleCountdown = ((waveSampleLength ^ 0x7FF) + 3) & 0xffff;
            waveCurrentSampleIndex = 0;
            if (wavePulseLength == 0) {
                wavePulseLength = 0x100;
                waveLengthEnabled = false;
            }
            // the sample is not changed just yet (verified on hardware)
        }
        if ((value & 0x40) != 0 && !waveLengthEnabled && (divDivider & 1) != 0 && wavePulseLength != 0) {
            wavePulseLength--;
            if (wavePulseLength == 0) {
                if ((value & 0x80) != 0) {
                    wavePulseLength = 0xFF;
                } else {
                    isActive[WAVE] = false;
                    updateSample(WAVE, 0, 0);
                }
            }
        }
        waveLengthEnabled = (value & 0x40) != 0;
        if (isActive[WAVE] && !waveEnable) {
            isActive[WAVE] = false;
            updateSample(WAVE, 0, 0);
        }
    }

    private void writeNr44(int value) {
        if ((value & 0x80) != 0) {
            noiseEnv.locked = false;
            noiseEnv.clock = false;
            if (!cgb() && (alignment & 3) != 0) {
                channel4DmgDelayedStart = 6;
            } else {
                int divisor = (io[NR43] & 0x07) << 2;
                if (divisor == 0) divisor = 2;
                channel4Delta = 0;
                int cc = divisor + 4;
                if (divisor == 2) {
                    if (model <= MODEL_CGB_C) {
                        cc += lfDiv;
                        cc -= 1; // not double speed
                    } else {
                        cc += 1 - lfDiv;
                    }
                } else {
                    cc += (model <= MODEL_CGB_C ? new int[] {2, 1, 4, 3} : new int[] {2, 1, 0, 3})[alignment & 3];
                    if (((alignment + 1) & 3) < 2) {
                        if ((io[NR43] & 0x07) == 1) {
                            cc -= 2;
                            channel4Delta = 2;
                        } else {
                            cc -= 4;
                        }
                    }
                }
                if (model <= MODEL_CGB_C) cc -= 2; // not double speed
                counterCountdown = cc & 0xff;
                noiseEnv.currentVolume = io[NR42] >> 4;
                if (isActive[NOISE]) updateSample(NOISE, currentLfsrSample ? noiseEnv.currentVolume : 0, 0);
                lfsr = 0;
                currentLfsrSample = false;
                noiseEnv.volumeCountdown = io[NR42] & 7;
                if (!isActive[NOISE] && (io[NR42] & 0xF8) != 0) {
                    isActive[NOISE] = true;
                    updateSample(NOISE, 0, 0);
                }
                if (noisePulseLength == 0) {
                    noisePulseLength = 0x40;
                    noiseLengthEnabled = false;
                }
            }
        }
        if ((value & 0x40) != 0 && !noiseLengthEnabled && (divDivider & 1) != 0 && noisePulseLength != 0) {
            noisePulseLength--;
            if (noisePulseLength == 0) {
                if ((value & 0x80) != 0) {
                    noisePulseLength = 0x3F;
                } else {
                    isActive[NOISE] = false;
                    updateSample(NOISE, 0, 0);
                }
            }
        }
        noiseLengthEnabled = (value & 0x40) != 0;
    }

    // ----- timing.c -----

    private void setInternalDivCounter(int value) {
        value &= INTERNAL_DIV_CYCLES - 1;
        int triggers = divCounter & ~value;
        // (TIMA: TAC is never written here)
        int apuBit = 0x1000;
        if ((triggers & apuBit) != 0) {
            apuRun();
            divEvent();
        } else {
            int secondaryTriggers = ~divCounter & value;
            if ((secondaryTriggers & apuBit) != 0) {
                apuRun();
                divSecondaryEvent();
            }
        }
        divCounter = value & 0xffff;
    }

    /** GB_timers_run: SameBoy's state machine (GB_STATE_MACHINE / GB_SLEEP, divisor 1) */
    private void timersRun(int cycles) {
        divCycles += cycles;
        if (divCycles <= 0) return;
        if (divState == 0) {
            setInternalDivCounter(0);
            divCycles -= 3;
            if (divCycles <= 0) {
                divState = 1;
                return;
            }
        }
        // states 1 and 2 resume at the top of the loop
        while (true) {
            setInternalDivCounter(divCounter + 4);
            apuCycles = (apuCycles + (4 << 1)) & 0xff;
            divCycles -= 4;
            if (divCycles <= 0) {
                divState = 2;
                return;
            }
        }
    }

    /** GB_advance_cycles */
    public void advanceCycles(int cycles) {
        cycles &= 0xff;
        timersRun(cycles);
        cycles = (cycles << 1) & 0xff; // not double speed
        sampleCycles += cycles;
        apuRun();
    }
}
