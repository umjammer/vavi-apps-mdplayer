/*
 * klattsch-cpp (MIT License, Copyright (c) 2026 Tony Gies), ported.
 */

package mdplayer.lib.klattsch;


/**
 * klattsch::Synth: a Klatt style formant synthesizer, a glottal pulse and noise through three band
 * passes in parallel (port of klattsch-cpp's klattsch.cpp, double precision as its default build).
 */
public class Synth {

    public static final int DEFAULT_NOISE_SEED = 0xACE1ACE1;

    private static final double PI = 3.14159265358979323846;
    private static final double TAU = 2 * PI;
    private static final float SOFT_CLIP_THRESHOLD = 0.85f;

    /** a ScheduleEvent: at a sample of the clock, a target to move to in transitionSamples */
    public static final class ScheduleEvent {
        public long atSample;
        public int transitionSamples;
        public final ParamUpdate target = new ParamUpdate();
    }

    private static final class BandpassBiquad {
        double x1, x2, y1, y2;
        double b0, b1, b2, a1, a2;
        float lastF = -1f, lastBw = -1f;

        void setFreq(float f, float bw, float sr) {
            if (f == lastF && bw == lastBw) return;
            lastF = f;
            lastBw = bw;
            double fd = clamp(f, 40, (double) sr * 0.45);
            double bwd = Math.max(bw, 20);
            double w0 = 2 * PI * fd / sr;
            double cosw0 = Math.cos(w0);
            double sinw0 = Math.sin(w0);
            double q = fd / bwd;
            double alpha = sinw0 / (2 * q);
            double a0 = 1 + alpha;
            b0 = alpha / a0;
            b1 = 0;
            b2 = -alpha / a0;
            a1 = -2 * cosw0 / a0;
            a2 = (1 - alpha) / a0;
        }

        double process(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
            return y;
        }

        void reset() {
            x1 = x2 = y1 = y2 = 0;
        }
    }

    private static double clamp(double x, double lo, double hi) {
        return Math.min(Math.max(x, lo), hi);
    }

    private static double glottalPulse(double phase, double effort) {
        double e = clamp(effort, 0, 1);
        double tp = 0.5 - e * 0.2;
        double tn = 0.25 - e * 0.17;
        final double norm = 0.1;
        if (phase < tp) {
            return norm * 0.5 * (PI / tp) * Math.sin(PI * phase / tp);
        }
        if (phase < tp + tn) {
            return -norm * (PI / (2 * tn)) * Math.sin(PI * (phase - tp) / (2 * tn));
        }
        return 0;
    }

    private static float softClip(float x) {
        float a = Math.abs(x);
        if (a <= SOFT_CLIP_THRESHOLD) return x;
        float sign = x < 0f ? -1f : 1f;
        float excess = a - SOFT_CLIP_THRESHOLD;
        return sign * (SOFT_CLIP_THRESHOLD + (1f - SOFT_CLIP_THRESHOLD) * excess / (excess + 1f));
    }

    private final float sr;
    private final int noiseSeed;

    private final double[] current = new double[Params.NUM];
    private final double[] target = new double[Params.NUM];
    private final double[] increment = new double[Params.NUM];
    /** uint32 */
    private int transitionSamples;

    private double glottalPhase, vibratoPhase, tremoloPhase;
    private float tiltPrev;

    private final BandpassBiquad bp1 = new BandpassBiquad(), bp2 = new BandpassBiquad(), bp3 = new BandpassBiquad();

    /** xorshift32 */
    private int noise;

    private ScheduleEvent[] schedule;
    private int scheduleCount, scheduleIdx;
    private long sampleClock;

    public Synth(int sampleRate) {
        this(sampleRate, DEFAULT_NOISE_SEED);
    }

    public Synth(int sampleRate, int noiseSeed) {
        sr = sampleRate;
        this.noiseSeed = noiseSeed;
        for (int i = 0; i < Params.NUM; i++) current[i] = target[i] = Params.DEFAULT[i];
        noise = noiseSeed;
    }

    private double nextNoise() {
        int x = noise;
        x ^= x << 13;
        x ^= x >>> 17;
        x ^= x << 5;
        noise = x;
        return x / 2147483648.0;
    }

    public float target(int id) {
        return (float) target[id];
    }

    public void reset() {
        reset(Params.DEFAULT);
    }

    public void reset(float[] initial) {
        for (int i = 0; i < Params.NUM; i++) current[i] = target[i] = initial[i];
        java.util.Arrays.fill(increment, 0);
        transitionSamples = 0;
        glottalPhase = vibratoPhase = tremoloPhase = 0;
        tiltPrev = 0f;
        bp1.reset();
        bp2.reset();
        bp3.reset();
        noise = noiseSeed;
        schedule = null;
        scheduleCount = 0;
        scheduleIdx = 0;
        sampleClock = 0;
    }

    private void applyMaskedTarget(ParamUpdate update) {
        for (int i = 0; i < Params.NUM; i++) {
            if ((update.mask & (1 << i)) != 0) target[i] = update.values[i];
        }
    }

    private void recomputeIncrements() {
        double n = Integer.toUnsignedLong(Math.max(transitionSamples, 1));
        for (int i = 0; i < Params.NUM; i++) increment[i] = (target[i] - current[i]) / n;
    }

    /** max(a, 1) of a uint32 */
    private static int atLeast1(int a) {
        return a == 0 ? 1 : a;
    }

    public void setTarget(ParamUpdate update, int transitionSamples) {
        this.transitionSamples = atLeast1(transitionSamples);
        applyMaskedTarget(update);
        recomputeIncrements();
    }

    /** setScheduleView: the events (sorted) are read as they are when due, not copied */
    public void setScheduleView(ScheduleEvent[] sortedEvents, int count) {
        schedule = sortedEvents;
        scheduleCount = count;
        scheduleIdx = 0;
        sampleClock = 0;
    }

    public void clearSchedule() {
        schedule = null;
        scheduleCount = 0;
        scheduleIdx = 0;
    }

    public void finishPending() {
        while (schedule != null && scheduleIdx < scheduleCount) {
            applyMaskedTarget(schedule[scheduleIdx].target);
            ++scheduleIdx;
        }
        System.arraycopy(target, 0, current, 0, Params.NUM);
        java.util.Arrays.fill(increment, 0);
        transitionSamples = 0;
        schedule = null;
        scheduleCount = 0;
        scheduleIdx = 0;
        sampleClock = 0;
    }

    public void process(float[] monoOut, int frames) {
        double srReal = sr;
        for (int i = 0; i < frames; ++i) {
            while (schedule != null && scheduleIdx < scheduleCount && schedule[scheduleIdx].atSample <= sampleClock) {
                ScheduleEvent evt = schedule[scheduleIdx++];
                transitionSamples = atLeast1(evt.transitionSamples);
                applyMaskedTarget(evt.target);
                recomputeIncrements();
            }
            ++sampleClock;

            if (transitionSamples != 0) {
                for (int k = 0; k < Params.NUM; ++k) current[k] += increment[k];
                --transitionSamples;
                if (transitionSamples == 0) System.arraycopy(target, 0, current, 0, Params.NUM);
            }

            double curVibratoRate = current[Params.VIBRATO_RATE];
            double curVibratoDepth = current[Params.VIBRATO_DEPTH];
            double curTremoloRate = current[Params.TREMOLO_RATE];
            double curTremoloDepth = current[Params.TREMOLO_DEPTH];
            double curF0 = current[Params.F0];
            double curVoicing = current[Params.VOICING];
            double curEffort = current[Params.EFFORT];
            double curAspiration = current[Params.ASPIRATION];
            double curA1 = current[Params.A1];
            double curA2 = current[Params.A2];
            double curA3 = current[Params.A3];
            double curGain = current[Params.GAIN];
            double curTilt = current[Params.TILT];

            vibratoPhase += TAU * curVibratoRate / srReal;
            vibratoPhase -= TAU * Math.floor(vibratoPhase / TAU);
            double effF0 = curF0 + curVibratoDepth * Math.sin(vibratoPhase);

            tremoloPhase += TAU * curTremoloRate / srReal;
            tremoloPhase -= TAU * Math.floor(tremoloPhase / TAU);
            double tremoloMod = 1 - curTremoloDepth * (0.5 + 0.5 * Math.sin(tremoloPhase));

            double v = clamp(curVoicing, 0, 1);
            double noiseSample = nextNoise();
            double pulseVal = glottalPulse(glottalPhase, curEffort);
            double voicedGain = 1 - curAspiration * 0.85;
            double exc = v * pulseVal * voicedGain + (1 - v) * noiseSample * 0.35 + curAspiration * noiseSample * 0.5;
            glottalPhase += effF0 / srReal;
            glottalPhase -= Math.floor(glottalPhase);

            bp1.setFreq((float) current[Params.F1], (float) current[Params.BW1], sr);
            bp2.setFreq((float) current[Params.F2], (float) current[Params.BW2], sr);
            bp3.setFreq((float) current[Params.F3], (float) current[Params.BW3], sr);

            double y = (bp1.process(exc) * curA1 + bp2.process(exc) * curA2 + bp3.process(exc) * curA3) * curGain * tremoloMod;

            double tilted = y - curTilt * tiltPrev;
            tiltPrev = (float) y;
            monoOut[i] = softClip((float) tilted);
        }
    }
}
