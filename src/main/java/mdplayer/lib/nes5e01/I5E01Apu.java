/*
 * NSFPlay's 2A03 upper half as furnace modified it for the 5E01 (nes_nsfplay/5e01_apu.cpp), ported.
 */

package mdplayer.lib.nes5e01;


/**
 * The 5E01's two pulse channels: the 2A03's, with a fourth duty cycle. Its registers are at
 * $4000-$4007 and $4015 like the 2A03's (furnace's "hack" moves them to $41xx inside).
 */
public class I5E01Apu {

    public static final int OPT_UNMUTE_ON_RESET = 0, OPT_PHASE_REFRESH = 1, OPT_NONLINEAR_MIXER = 2,
            OPT_DUTY_SWAP = 3, OPT_NEGATE_SWEEP_INIT = 4, OPT_END = 5;

    static final int DEFAULT_CLOCK = 1789773, DEFAULT_RATE = 1789773;

    static final int[] LENGTH_TABLE = {
            0x0A, 0xFE, 0x14, 0x02, 0x28, 0x04, 0x50, 0x06, 0xA0, 0x08, 0x3C, 0x0A, 0x0E, 0x0C, 0x1A, 0x0E,
            0x0C, 0x10, 0x18, 0x12, 0x30, 0x14, 0x60, 0x16, 0xC0, 0x18, 0x48, 0x1A, 0x10, 0x1C, 0x20, 0x1E
    };

    private static final int[][] SQRTBL = {
            {0, 0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
            {0, 0, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
            {0, 0, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0},
            {0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0}
    };

    final int[] option = new int[OPT_END];
    int mask;
    final int[][] sm = new int[2][2];

    final int[] reg = new int[0x20];
    double rate, clock;

    final int[] squareTable = new int[32];
    final int squareLinear;

    final int[] scounter = new int[2];
    final int[] sphase = new int[2];

    final int[] duty = new int[2];
    final int[] volume = new int[2];
    final int[] freq = new int[2];
    final int[] sfreq = new int[2];

    final boolean[] sweepEnable = new boolean[2];
    final boolean[] sweepMode = new boolean[2];
    final boolean[] sweepWrite = new boolean[2];
    final int[] sweepDivPeriod = new int[2];
    final int[] sweepDiv = new int[2];
    final int[] sweepAmount = new int[2];

    final boolean[] envelopeDisable = new boolean[2];
    final boolean[] envelopeLoop = new boolean[2];
    final boolean[] envelopeWrite = new boolean[2];
    final int[] envelopeDivPeriod = new int[2];
    final int[] envelopeDiv = new int[2];
    final int[] envelopeCounter = new int[2];

    final int[] lengthCounter = new int[2];

    final boolean[] enable = new boolean[2];

    public final int[] out = new int[2];

    public I5E01Apu() {
        setClock(DEFAULT_CLOCK);
        setRate(DEFAULT_RATE);
        option[OPT_UNMUTE_ON_RESET] = 1;
        option[OPT_PHASE_REFRESH] = 1;
        option[OPT_NONLINEAR_MIXER] = 1;
        option[OPT_DUTY_SWAP] = 0;
        option[OPT_NEGATE_SWEEP_INIT] = 0;

        squareTable[0] = 0;
        for (int i = 1; i < 32; i++)
            squareTable[i] = (int) ((8192.0 * 95.88) / (8128.0 / i + 100));
        squareLinear = squareTable[15];

        for (int c = 0; c < 2; ++c)
            for (int t = 0; t < 2; ++t)
                sm[c][t] = 128;
    }

    private void sweepSqr(int i) {
        int shifted = freq[i] >> sweepAmount[i];
        if (i == 0 && sweepMode[i]) shifted += 1;
        sfreq[i] = freq[i] + (sweepMode[i] ? -shifted : shifted);
    }

    public void frameSequence(int s) {
        if (s > 3) return; // no operation in step 4

        // 240hz clock
        for (int i = 0; i < 2; ++i) {
            boolean divider = false;
            if (envelopeWrite[i]) {
                envelopeWrite[i] = false;
                envelopeCounter[i] = 15;
                envelopeDiv[i] = 0;
            } else {
                ++envelopeDiv[i];
                if (envelopeDiv[i] > envelopeDivPeriod[i]) {
                    divider = true;
                    envelopeDiv[i] = 0;
                }
            }
            if (divider) {
                if (envelopeLoop[i] && envelopeCounter[i] == 0)
                    envelopeCounter[i] = 15;
                else if (envelopeCounter[i] > 0)
                    --envelopeCounter[i];
            }
        }

        // 120hz clock
        if ((s & 1) == 0)
            for (int i = 0; i < 2; ++i) {
                if (!envelopeLoop[i] && (lengthCounter[i] > 0))
                    --lengthCounter[i];

                if (sweepEnable[i]) {
                    --sweepDiv[i];
                    if (sweepDiv[i] <= 0) {
                        sweepSqr(i); // calculate new sweep target
                        if (freq[i] >= 8 && sfreq[i] < 0x800 && sweepAmount[i] > 0) // update frequency if appropriate
                        {
                            freq[i] = sfreq[i] < 0 ? 0 : sfreq[i];
                        }
                        sweepDiv[i] = sweepDivPeriod[i] + 1;
                    }

                    if (sweepWrite[i]) {
                        sweepDiv[i] = sweepDivPeriod[i] + 1;
                        sweepWrite[i] = false;
                    }
                }
            }
    }

    private int calcSqr(int i, int clocks) {
        scounter[i] -= clocks;
        while (scounter[i] < 0) {
            sphase[i] = (sphase[i] + 1) & 15;
            scounter[i] += freq[i] + 1;
        }

        int ret = 0;
        if (lengthCounter[i] > 0 && freq[i] >= 8 && sfreq[i] < 0x800) {
            int v = envelopeDisable[i] ? volume[i] : envelopeCounter[i];
            ret = SQRTBL[duty[i]][sphase[i]] != 0 ? v : 0;
        }
        return ret;
    }

    public void tick(int clocks) {
        out[0] = calcSqr(0, clocks);
        out[1] = calcSqr(1, clocks);
    }

    /** the waves are 0-8191 */
    public int render(int[] b) {
        out[0] = (mask & 1) != 0 ? 0 : out[0];
        out[1] = (mask & 2) != 0 ? 0 : out[1];

        int m0, m1;
        if (option[OPT_NONLINEAR_MIXER] != 0) {
            int voltage = squareTable[out[0] + out[1]];
            m0 = out[0] << 6;
            m1 = out[1] << 6;
            int ref = m0 + m1;
            if (ref > 0) {
                m0 = (m0 * voltage) / ref;
                m1 = (m1 * voltage) / ref;
            } else {
                m0 = voltage;
                m1 = voltage;
            }
        } else {
            m0 = (out[0] * squareLinear) / 15;
            m1 = (out[1] * squareLinear) / 15;
        }

        b[0] = (m0 * sm[0][0] + m1 * sm[0][1]) >> 7;
        b[1] = (m0 * sm[1][0] + m1 * sm[1][1]) >> 7;
        return 2;
    }

    public void reset() {
        mask = 0;

        for (int i = 0; i < 2; ++i) {
            scounter[i] = 0;
            sphase[i] = 0;
            duty[i] = 0;
            volume[i] = 0;
            freq[i] = 0;
            sfreq[i] = 0;
            sweepEnable[i] = false;
            sweepMode[i] = false;
            sweepWrite[i] = false;
            sweepDivPeriod[i] = 0;
            sweepDiv[i] = 1;
            sweepAmount[i] = 0;
            envelopeDisable[i] = false;
            envelopeLoop[i] = false;
            envelopeWrite[i] = false;
            envelopeDivPeriod[i] = 0;
            envelopeDiv[0] = 0; // sic
            envelopeCounter[i] = 0;
            lengthCounter[i] = 0;
            enable[i] = false;
        }

        // these go through write()'s +0x100 "hack" too, so none reaches a register (as in furnace)
        for (int i = 0x4100; i < 0x4108; i++)
            write(i, 0);

        write(0x4115, 0);
        if (option[OPT_UNMUTE_ON_RESET] != 0)
            write(0x4115, 0x0f);
        if (option[OPT_NEGATE_SWEEP_INIT] != 0) {
            write(0x4101, 0x08);
            write(0x4105, 0x08);
        }

        out[0] = out[1] = 0;

        setRate(rate);
    }

    public void setOption(int id, int val) {
        if (id < OPT_END) option[id] = val;
    }

    public void setClock(double c) {
        clock = c;
    }

    public void setRate(double r) {
        rate = r != 0 ? r : DEFAULT_RATE;
    }

    public void setMask(int m) {
        mask = m;
    }

    public void setStereoMix(int trk, int mixl, int mixr) {
        if (trk < 0 || trk > 1) return;
        sm[0][trk] = (short) mixl;
        sm[1][trk] = (short) mixr;
    }

    public boolean write(int adr, int val) {
        // hack
        adr += 0x100;

        if (0x4100 <= adr && adr < 0x4108) {
            adr &= 0xf;
            int ch = adr >> 2;
            switch (adr) {
                case 0x0, 0x4 -> {
                    volume[ch] = val & 15;
                    envelopeDisable[ch] = ((val >> 4) & 1) != 0;
                    envelopeLoop[ch] = ((val >> 5) & 1) != 0;
                    envelopeDivPeriod[ch] = val & 15;
                    duty[ch] = (val >> 6) & 3;
                    if (option[OPT_DUTY_SWAP] != 0) {
                        if (duty[ch] == 1) duty[ch] = 2;
                        else if (duty[ch] == 2) duty[ch] = 1;
                    }
                }
                case 0x1, 0x5 -> {
                    sweepEnable[ch] = ((val >> 7) & 1) != 0;
                    sweepDivPeriod[ch] = (val >> 4) & 7;
                    sweepMode[ch] = ((val >> 3) & 1) != 0;
                    sweepAmount[ch] = val & 7;
                    sweepWrite[ch] = true;
                    sweepSqr(ch);
                }
                case 0x2, 0x6 -> {
                    freq[ch] = val | (freq[ch] & 0x700);
                    sweepSqr(ch);
                }
                case 0x3, 0x7 -> {
                    freq[ch] = (freq[ch] & 0xFF) | ((val & 0x7) << 8);
                    if (option[OPT_PHASE_REFRESH] != 0)
                        sphase[ch] = 0;
                    envelopeWrite[ch] = true;
                    if (enable[ch]) {
                        lengthCounter[ch] = LENGTH_TABLE[(val >> 3) & 0x1f];
                    }
                    sweepSqr(ch);
                }
                default -> {
                    return false;
                }
            }
            reg[adr] = val;
            return true;
        } else if (adr == 0x4115) {
            enable[0] = (val & 1) != 0;
            enable[1] = (val & 2) != 0;

            if (!enable[0]) lengthCounter[0] = 0;
            if (!enable[1]) lengthCounter[1] = 0;

            reg[adr - 0x4100] = val;
            return true;
        }
        // 4017 is handled in the dmc
        return false;
    }
}
