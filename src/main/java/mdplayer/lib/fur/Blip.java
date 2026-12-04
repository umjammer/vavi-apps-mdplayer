/*
 * blip_buf 1.1.0 as furnace carries it (extern/blip_buf), ported.
 * Copyright (C) 2003-2009 Shay Green, LGPL 2.1 or later; the optional high pass by tildearrow.
 */

package mdplayer.lib.fur;

import java.util.Arrays;


/**
 * Band limited resampling of a chip's output, as furnace's dispatch container does it: the chip's level
 * changes go in at chip clocks ({@link #addDelta}), output samples come out ({@link #read}). The 64 bit
 * build (pre_shift 32), the accurate delta ({@code blip_add_delta_slow}, furnace's default quality).
 */
public final class Blip {

    private static final int PRE_SHIFT = 32;
    private static final int TIME_BITS = PRE_SHIFT + 20;
    private static final long TIME_UNIT = 1L << TIME_BITS;
    private static final int BASS_SHIFT = 9;
    private static final int END_FRAME_EXTRA = 2;
    private static final int HALF_WIDTH = 8;
    private static final int BUF_EXTRA = HALF_WIDTH * 2 + END_FRAME_EXTRA;
    private static final int PHASE_BITS = 5;
    private static final int PHASE_COUNT = 1 << PHASE_BITS;
    private static final int DELTA_BITS = 15;
    private static final int DELTA_UNIT = 1 << DELTA_BITS;
    private static final int FRAC_BITS = TIME_BITS - PRE_SHIFT;
    private static final int MAX_RATIO = 1 << 20;

    private static final short[][] BL_STEP = {
            {43, -115, 350, -488, 1136, -914, 5861, 21022},
            {44, -118, 348, -473, 1076, -799, 5274, 21001},
            {45, -121, 344, -454, 1011, -677, 4706, 20936},
            {46, -122, 336, -431, 942, -549, 4156, 20829},
            {47, -123, 327, -404, 868, -418, 3629, 20679},
            {47, -122, 316, -375, 792, -285, 3124, 20488},
            {47, -120, 303, -344, 714, -151, 2644, 20256},
            {46, -117, 289, -310, 634, -17, 2188, 19985},
            {46, -114, 273, -275, 553, 117, 1758, 19675},
            {44, -108, 255, -237, 471, 247, 1356, 19327},
            {43, -103, 237, -199, 390, 373, 981, 18944},
            {42, -98, 218, -160, 310, 495, 633, 18527},
            {40, -91, 198, -121, 231, 611, 314, 18078},
            {38, -84, 178, -81, 153, 722, 22, 17599},
            {36, -76, 157, -43, 80, 824, -241, 17092},
            {34, -68, 135, -3, 8, 919, -476, 16558},
            {32, -61, 115, 34, -60, 1006, -683, 16001},
            {29, -52, 94, 70, -123, 1083, -862, 15422},
            {27, -44, 73, 106, -184, 1152, -1015, 14824},
            {25, -36, 53, 139, -239, 1211, -1142, 14210},
            {22, -27, 34, 170, -290, 1261, -1244, 13582},
            {20, -20, 16, 199, -335, 1301, -1322, 12942},
            {18, -12, -3, 226, -375, 1331, -1376, 12293},
            {15, -4, -19, 250, -410, 1351, -1408, 11638},
            {13, 3, -35, 272, -439, 1361, -1419, 10979},
            {11, 9, -49, 292, -464, 1362, -1410, 10319},
            {9, 16, -63, 309, -483, 1354, -1383, 9660},
            {7, 22, -75, 322, -496, 1337, -1339, 9005},
            {6, 26, -85, 333, -504, 1312, -1280, 8355},
            {4, 31, -94, 341, -507, 1278, -1205, 7713},
            {3, 35, -102, 347, -506, 1238, -1119, 7082},
            {1, 40, -110, 350, -499, 1190, -1021, 6464},
            {0, 43, -115, 350, -488, 1136, -914, 5861},
    };

    /** unsigned fixed point */
    private long factor, offset;
    private int avail;
    private int integrator;
    private boolean hipass = true;
    private int[] buf;

    public Blip(int size) {
        buf = new int[size + BUF_EXTRA];
        factor = TIME_UNIT / MAX_RATIO;
        clear();
    }

    public void setDc(boolean hipass) {
        this.hipass = hipass;
    }

    /** blip_set_rates(): the factor rounded up */
    public void setRates(double clockRate, double sampleRate) {
        double f = TIME_UNIT * sampleRate / clockRate;
        // f is below 2^63 for any ratio blip_buf takes
        factor = (long) f;
        if (factor < f) factor++;
    }

    public void clear() {
        offset = factor / 2;
        avail = 0;
        integrator = 0;
        Arrays.fill(buf, 0);
    }

    public int clocksNeeded(int samples) {
        ensure(avail + samples);
        long needed = (long) samples << TIME_BITS;
        if (Long.compareUnsigned(needed, offset) < 0) return 0;
        return (int) Long.divideUnsigned(needed - offset + factor - 1, factor);
    }

    public void endFrame(int t) {
        long off = (t & 0xffffffffL) * factor + offset;
        avail += (int) (off >>> TIME_BITS);
        offset = off & (TIME_UNIT - 1);
        ensure(avail);
    }

    public int samplesAvail() {
        return avail;
    }

    /** the buffer grows instead of failing as the C asserts */
    private void ensure(int samples) {
        if (samples + BUF_EXTRA + 64 > buf.length) buf = Arrays.copyOf(buf, (samples + BUF_EXTRA) * 2 + 64);
    }

    private void removeSamples(int count) {
        int remain = avail + BUF_EXTRA - count;
        avail -= count;
        System.arraycopy(buf, count, buf, 0, remain);
        Arrays.fill(buf, remain, remain + count, 0);
    }

    /** blip_read_samples(), mono: into {@code out} from {@code off} */
    public int read(short[] out, int off, int count) {
        if (count > avail) count = avail;
        if (count > 0) {
            int sum = integrator;
            for (int i = 0; i < count; i++) {
                int s = sum >> DELTA_BITS;
                sum += buf[i];
                if ((short) s != s) s = (s >> 16) ^ 0x7FFF;
                out[off + i] = (short) s;
                if (hipass) sum -= s << (DELTA_BITS - BASS_SHIFT);
            }
            integrator = sum;
            removeSamples(count);
        }
        return count;
    }

    /** blip_add_delta_slow() */
    public void addDelta(int time, int delta) {
        int fixed = (int) (((time & 0xffffffffL) * factor + offset) >>> PRE_SHIFT);
        int out = avail + (fixed >>> FRAC_BITS);
        ensure(out + HALF_WIDTH * 2);
        int phaseShift = FRAC_BITS - PHASE_BITS;
        int phase = (fixed >>> phaseShift) & (PHASE_COUNT - 1);
        short[] in = BL_STEP[phase];
        short[] in2 = BL_STEP[phase + 1]; // in + half_width: the next phase's row
        short[] rev = BL_STEP[PHASE_COUNT - phase];
        short[] rev2 = BL_STEP[PHASE_COUNT - phase - 1 < 0 ? 0 : PHASE_COUNT - phase - 1]; // rev - half_width
        int interp = (fixed >>> (phaseShift - DELTA_BITS)) & (DELTA_UNIT - 1);
        int delta2 = (delta * interp) >> DELTA_BITS;
        delta -= delta2;
        int[] b = buf;
        for (int k = 0; k < HALF_WIDTH; k++) b[out + k] += in[k] * delta + in2[k] * delta2;
        for (int k = 0; k < HALF_WIDTH; k++) b[out + HALF_WIDTH + k] += rev[7 - k] * delta + rev2[7 - k] * delta2;
    }
}
