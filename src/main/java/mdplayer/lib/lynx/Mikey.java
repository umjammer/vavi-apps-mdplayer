/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2022 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.lynx;

/**
 * The Atari Lynx's Mikey audio (port of furnace's sound/lynx/Mikey.cpp). Time runs in 16 MHz ticks
 * at 1 MHz resolution: the low 4 bits of a queued time say what fires, 0..3 a channel's timer, 4 a
 * sample.
 */
public class Mikey {

    private static final long CNT_MAX = Long.MAX_VALUE & ~15L;

    private static final class Timer {
        long valueUpdateTick;
        int audShift;
        boolean enableReload, enableCount, timerDone;
        int backup, value; // unsigned chars

        long setBackup(long tick, int b) {
            backup = b;
            return computeAction(tick);
        }

        long setControlA(long tick, int controlA) {
            timerDone ^= (controlA & 0x40) != 0;
            enableReload = (controlA & 0x10) != 0;
            enableCount = (controlA & 0x08) != 0;
            audShift = controlA & 0x07;
            return computeAction(tick);
        }

        long setCount(long tick) {
            return computeTriggerTime(tick);
        }

        void setControlB(int controlB) {
            timerDone = (controlB & 0x08) != 0;
        }

        long fireAction(long tick) {
            timerDone = true;
            return computeAction(tick);
        }

        private long scaleDiff(long older, long newer) {
            long mask = ~0L << (audShift + 4);
            return ((newer & mask) - (older & mask)) >> (audShift + 4);
        }

        private void updateValue(long tick) {
            if (enableCount) value = (int) (Math.max(0, value - scaleDiff(valueUpdateTick, tick)) & 0xff);
            valueUpdateTick = tick;
        }

        private long computeTriggerTime(long tick) {
            if (enableCount && value != 0) {
                return tick + (1L + value) * (1L << (audShift + 4));
            } else {
                return CNT_MAX;
            }
        }

        private long computeAction(long tick) {
            updateValue(tick);
            if (value == 0 && enableReload) value = backup;
            return computeTriggerTime(tick);
        }
    }

    private static final class Channel {
        final Timer timer = new Timer();
        final int number;
        int shiftRegister, tapSelector;
        boolean enableIntegrate;
        byte volume, output;
        int ctrlA = 0;

        Channel(int number) {
            this.number = number;
        }

        long adjust(long tick) {
            return tick | number;
        }

        long fireAction(long tick) {
            trigger();
            return adjust(timer.fireAction(tick));
        }

        void setFeedback(int v) {
            tapSelector = (tapSelector & 0b0011_1100_0000) | (v & 0b0011_1111) | ((v & 0b1100_0000) << 4);
        }

        void setShift(int v) {
            shiftRegister = (shiftRegister & 0xff00) | v;
        }

        long setControl(long tick, int v) {
            if (ctrlA == v) return 0;
            ctrlA = v;
            tapSelector = (tapSelector & 0b1111_0111_1111) | (v & 0x80);
            enableIntegrate = (v & 0x20) != 0;
            return adjust(timer.setControlA(tick, v & ~(0x80 | 0x20)));
        }

        void setOther(int v) {
            shiftRegister = (shiftRegister & 0b0000_1111_1111) | ((v & 0b1111_0000) << 4);
            timer.setControlB(v & 0x0f);
        }

        void trigger() {
            int parity = Integer.bitCount(tapSelector & shiftRegister) & 1;
            int newShift = (shiftRegister << 1) | (parity ^ 1);
            shiftRegister = newShift;
            if (enableIntegrate) {
                int temp = output + ((newShift & 1) != 0 ? volume : -volume);
                output = (byte) Math.clamp(temp, -128, 127);
            } else {
                output = (byte) ((newShift & 1) != 0 ? volume : -volume);
            }
        }
    }

    private final Channel[] channels = {new Channel(0), new Channel(1), new Channel(2), new Channel(3)};
    private final int[] attenuationLeft = {0x3c, 0x3c, 0x3c, 0x3c}, attenuationRight = {0x3c, 0x3c, 0x3c, 0x3c};
    private int pan = 0xff, stereo;

    /** the action queue: 4 timers and the sampling */
    private final long[] queue = {CNT_MAX, CNT_MAX | 1, CNT_MAX | 2, CNT_MAX | 3, CNT_MAX | 4};
    private long tick, nextTick;
    private final int sampleRate;
    private int samplesRemainder;
    private final int ticksPerSample, ticksPerSampleRem;

    public Mikey(int sampleRate) {
        this.sampleRate = sampleRate;
        ticksPerSample = 16000000 / sampleRate;
        ticksPerSampleRem = 16000000 % sampleRate;
        enqueueSampling();
    }

    private void push(long value) {
        int idx = (int) (value & 15);
        if (idx < queue.length && (value & ~15L) != 0) queue[idx] = value;
    }

    private long pop() {
        long min = Math.min(Math.min(Math.min(queue[0], queue[1]), Math.min(queue[2], queue[3])), queue[4]);
        queue[(int) (min & 15)] = CNT_MAX | (min & 15);
        return min;
    }

    public void write(int address, int value) {
        address &= 0xff;
        value &= 0xff;
        long action = 0;
        if (address < 0x40) {
            if (address < 0x20) return;
            Channel c = channels[(address >> 3) & 3];
            switch (address & 7) {
                case 0 -> c.volume = (byte) value;
                case 1 -> c.setFeedback(value);
                case 2 -> c.output = (byte) value;
                case 3 -> c.setShift(value);
                case 4 -> action = c.adjust(c.timer.setBackup(tick, value));
                case 5 -> action = c.setControl(tick, value);
                case 6 -> action = c.adjust(c.timer.setCount(tick));
                case 7 -> c.setOther(value);
            }
        } else {
            int idx = address & 3;
            switch (address) {
                case 0x40, 0x41, 0x42, 0x43 -> {
                    attenuationRight[idx] = (value & 0x0f) << 2;
                    attenuationLeft[idx] = (value & 0xf0) >> 2;
                }
                case 0x44 -> pan = value;
                case 0x50 -> stereo = value;
            }
        }
        if (action != 0) push(action);
    }

    private void enqueueSampling() {
        tick = nextTick & ~15L;
        nextTick += ticksPerSample;
        samplesRemainder += ticksPerSampleRem;
        if (samplesRemainder > sampleRate) {
            samplesRemainder %= sampleRate;
            nextTick += 1;
        }
        push((nextTick & ~15L) | 4);
    }

    /** renders one sample into {@code out[0]} (left) and {@code out[1]} (right) at {@code o} */
    public void sampleAudio(short[][] out, int o) {
        while (true) {
            long value = pop();
            if ((value & 4) == 0) {
                long newAction = channels[(int) (value & 0x0f)].fireAction(value);
                if (newAction != 0) push(newAction);
            } else {
                int left = 0, right = 0;
                for (int i = 0; i < 4; i++) {
                    if ((stereo & (0x01 << i)) == 0) {
                        int att = (pan & (0x01 << i)) != 0 ? attenuationLeft[i] : 0x3c;
                        left += channels[i].output * att;
                    }
                    if ((stereo & (0x10 << i)) == 0) {
                        int att = (pan & (0x01 << i)) != 0 ? attenuationRight[i] : 0x3c;
                        right += channels[i].output * att;
                    }
                }
                out[0][o] = (short) left;
                out[1][o] = (short) right;
                enqueueSampling();
                return;
            }
        }
    }
}
