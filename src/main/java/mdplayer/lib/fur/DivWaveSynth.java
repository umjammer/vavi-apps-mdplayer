/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.fur;

import java.util.Arrays;

import static mdplayer.lib.fur.DivInstrument.*;


/**
 * The wavetable synthesizer of the wave channels (port of waveSynth.cpp).
 */
public class DivWaveSynth {

    private DivEngine e;
    private final DivInstrument.WaveSynth state = new DivInstrument.WaveSynth();
    private int pos, stage, divCounter, width = 32, height = 31, subDivCounter;
    private boolean first, activeChangedB, stageDir;
    /** unsigned char in furnace */
    private final int[] wave1 = new int[256];
    private final int[] wave2 = new int[256];
    /** the wave to be written to the chip */
    public final int[] output = new int[256];

    private static boolean effectOnlyAltersOutput(int effect) {
        return switch (effect) {
            case WS_NONE, WS_INVERT, WS_ADD, WS_SUBTRACT, WS_AVERAGE -> true;
            default -> false;
        };
    }

    private static void copy(DivInstrument.WaveSynth src, DivInstrument.WaveSynth dst) {
        dst.wave1 = src.wave1;
        dst.wave2 = src.wave2;
        dst.rateDivider = src.rateDivider;
        dst.effect = src.effect;
        dst.oneShot = src.oneShot;
        dst.enabled = src.enabled;
        dst.global = src.global;
        dst.speed = src.speed;
        dst.param1 = src.param1;
        dst.param2 = src.param2;
        dst.param3 = src.param3;
        dst.param4 = src.param4;
    }

    /** @return whether the "active" status has changed */
    public boolean activeChanged() {
        if (activeChangedB) {
            activeChangedB = false;
            return true;
        }
        return first;
    }

    public boolean tick() {
        return tick(false);
    }

    /** @return whether the wave has changed */
    public boolean tick(boolean skipSubDiv) {
        boolean updated = first;
        first = false;
        if (--subDivCounter > 0 && !skipSubDiv) {
            return updated;
        }
        subDivCounter = e.tickMult;
        if (!state.enabled) return updated;
        if (width < 1) return false;
        if (--divCounter <= 0) {
            int speed = state.speed;
            switch (state.effect) {
                case WS_INVERT -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] = height - output[pos];
                        updated |= output[pos] != old;
                        if (++pos >= width) pos = 0;
                    }
                }
                case WS_ADD -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] += Math.min(height, state.param1);
                        if (output[pos] >= height) output[pos] -= height;
                        updated |= output[pos] != old;
                        if (++pos >= width) pos = 0;
                    }
                }
                case WS_SUBTRACT -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] -= Math.min(height, state.param1);
                        if (output[pos] < 0) output[pos] += height;
                        updated |= output[pos] != old;
                        if (++pos >= width) pos = 0;
                    }
                }
                case WS_AVERAGE -> {
                    for (int i = 0; i <= speed; i++) {
                        int pos1 = pos + 1 >= width ? 0 : pos + 1;
                        int old = output[pos];
                        output[pos] = (128 + output[pos] * (256 - state.param1) + output[pos1] * state.param1) >> 8;
                        if (output[pos] < 0) output[pos] = 0;
                        if (output[pos] > height) output[pos] = height;
                        updated |= output[pos] != old;
                        if (++pos >= width) pos = 0;
                    }
                }
                case WS_PHASE -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] = wave1[(pos + stage) % width];
                        updated |= output[pos] != old;
                        if (++pos >= width) {
                            pos = 0;
                            if (++stage >= width) stage = 0;
                        }
                    }
                }
                case WS_CHORUS -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] = (wave1[pos] + wave1[(pos + stage) % width]) >> 1;
                        updated |= output[pos] != old;
                        if (++pos >= width) {
                            pos = 0;
                            stage += state.param1;
                            while (stage >= width) stage -= width;
                        }
                    }
                }
                case WS_WIPE -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] = (stage & 1) != 0 ? wave1[pos] : wave2[pos];
                        if (output[pos] < 0) output[pos] = 0;
                        if (output[pos] > height) output[pos] = height;
                        updated |= output[pos] != old;
                        if (++pos >= width) {
                            pos = 0;
                            stage = stage == 0 ? 1 : 0;
                        }
                    }
                }
                case WS_FADE -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] = wave1[pos] + (((wave2[pos] - wave1[pos]) * stage) >> 9);
                        updated |= output[pos] != old;
                        if (++pos >= width) {
                            pos = 0;
                            stage += 1 + state.param1;
                            if (stage > 512) stage = 512;
                        }
                    }
                }
                case WS_PING_PONG -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] = wave1[pos] + (((wave2[pos] - wave1[pos]) * stage) >> 8);
                        updated |= output[pos] != old;
                        if (++pos >= width) {
                            pos = 0;
                            if (stageDir) {
                                stage -= 1 + state.param1;
                                if (stage <= 0) {
                                    stageDir = false;
                                    stage = 0;
                                }
                            } else {
                                stage += 1 + state.param1;
                                if (stage >= 256) {
                                    stageDir = true;
                                    stage = 256;
                                }
                            }
                        }
                    }
                }
                case WS_OVERLAY -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] += wave2[pos];
                        if (output[pos] >= height) output[pos] -= height;
                        updated |= output[pos] != old;
                        if (++pos >= width) pos = 0;
                    }
                }
                case WS_NEGATIVE_OVERLAY -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] -= wave2[pos];
                        if (output[pos] < 0) output[pos] += height;
                        updated |= output[pos] != old;
                        if (++pos >= width) pos = 0;
                    }
                }
                case WS_SLIDE -> {
                    for (int i = 0; i <= speed; i++) {
                        int newPos = (pos + stage) % (width * 2);
                        int old = output[pos];
                        output[pos] = newPos >= width ? wave2[newPos - width] : wave1[newPos];
                        updated |= output[pos] != old;
                        if (++pos >= width) {
                            pos = 0;
                            if (++stage >= width * 2) stage = 0;
                        }
                    }
                }
                case WS_MIX -> {
                    for (int i = 0; i <= speed; i++) {
                        int old = output[pos];
                        output[pos] = (wave1[pos] + wave2[(pos + stage) % width]) >> 1;
                        updated |= output[pos] != old;
                        if (++pos >= width) {
                            pos = 0;
                            stage += state.param1;
                            while (stage >= width) stage -= width;
                        }
                    }
                }
                case WS_PHASE_MOD -> {
                    for (int i = 0; i <= speed; i++) {
                        int mod = (wave2[pos] * (state.param2 - stage) * width) / (64 * (height + 1));
                        int old = output[pos];
                        output[pos] = wave1[Math.floorMod(pos + mod, width)];
                        updated |= output[pos] != old;
                        if (++pos >= width) {
                            pos = 0;
                            stage += state.param1;
                            if (stage > state.param2) stage = state.param2;
                        }
                    }
                }
                default -> {}
            }
            divCounter = state.rateDivider;
        }
        return updated;
    }

    public void setWidth(int val) {
        width = Math.clamp(val, 0, 256);
    }

    private boolean shallUpdateOut(boolean force) {
        return !state.enabled || force || effectOnlyAltersOutput(state.effect);
    }

    private void load(int num, int[] dst, boolean toOutput) {
        DivWavetable w = e.getWave(num);
        if (width < 1) return;
        for (int i = 0; i < width; i++) {
            int data;
            if (w.max < 1 || w.len < 1) {
                data = 0;
            } else {
                data = w.data[i * w.len / width] * height / w.max;
                if (data < 0) data = 0;
                if (data > height) data = height;
            }
            dst[i] = data;
            if (toOutput) output[i] = data;
        }
        first = true;
    }

    public void changeWave1(int num) {
        changeWave1(num, false);
    }

    public void changeWave1(int num, boolean force) {
        load(num, wave1, shallUpdateOut(force));
    }

    public void changeWave2(int num) {
        load(num, wave2, false);
    }

    public void init(DivInstrument which, int w, int h) {
        init(which, w, h, false);
    }

    public void init(DivInstrument which, int w, int h, boolean insChanged) {
        width = Math.clamp(w, 0, 256);
        height = h;
        if (e == null) return;
        if (which == null || !which.ws.enabled) {
            if (state.enabled) activeChangedB = true;
            copy(new DivInstrument.WaveSynth(), state);
            return;
        } else {
            if (!state.enabled) activeChangedB = true;
        }
        copy(which.ws, state);
        if (insChanged || !state.global) {
            pos = 0;
            stage = 0;
            stageDir = false;
            divCounter = 0;
            subDivCounter = 0;
            changeWave1(state.wave1, true);
            changeWave2(state.wave2);
            first = true;
        }
    }

    public void setEngine(DivEngine engine) {
        setEngine(engine, 0);
    }

    public void setEngine(DivEngine engine, int waveFloor) {
        e = engine;
        Arrays.fill(wave1, waveFloor & 0xff);
        Arrays.fill(wave2, waveFloor & 0xff);
        Arrays.fill(output, waveFloor);
    }
}
