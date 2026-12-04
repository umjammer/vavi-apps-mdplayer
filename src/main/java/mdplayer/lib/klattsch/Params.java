/*
 * klattsch-cpp (MIT License, Copyright (c) 2026 Tony Gies), ported.
 */

package mdplayer.lib.klattsch;


/**
 * klattsch::Params and ParamId: a voice's parameters as a float array indexed by the ParamId order.
 */
public final class Params {

    private Params() {}

    public static final int F0 = 0, VOICING = 1, F1 = 2, BW1 = 3, A1 = 4, F2 = 5, BW2 = 6, A2 = 7,
            F3 = 8, BW3 = 9, A3 = 10, GAIN = 11, VIBRATO_DEPTH = 12, VIBRATO_RATE = 13,
            TREMOLO_DEPTH = 14, TREMOLO_RATE = 15, ASPIRATION = 16, TILT = 17, EFFORT = 18;

    public static final int NUM = 19;

    /** Params{} */
    public static final float[] DEFAULT = {
            120f, 0f,
            500f, 80f, 0f,
            1500f, 120f, 0f,
            2500f, 160f, 0f,
            3.5f,
            0f, 5f,
            0f, 5f,
            0f, 0f, 0.5f,
    };

    /** a new Params{} */
    public static float[] defaults() {
        return DEFAULT.clone();
    }

    /** phoneme_banks.cpp makeParams */
    static float[] make(float voicing, float f1, float f2, float f3, float bw1, float bw2, float bw3,
                        float a1, float a2, float a3, float aspiration, float effort) {
        return new float[] {
                120f, voicing,
                f1, bw1, a1,
                f2, bw2, a2,
                f3, bw3, a3,
                3.5f,
                0f, 5f,
                0f, 5f,
                aspiration, 0f, effort,
        };
    }
}
