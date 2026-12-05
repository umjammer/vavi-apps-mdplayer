/*
 * MAME's sn76496 (BSD-3-Clause, Nicola Salmoria and others) as furnace carries it
 * (platform/sound/sn76496.cpp, with its advance per update and NCR changes), ported.
 */

package mdplayer.lib.sn;

/**
 * The SN76489 family furnace plays its SMS system with: the variants differ in the noise LFSR (taps,
 * width, start value), output negation, the NCR's XNOR noise and Game Gear stereo.
 */
public class Sn76496 {

    private static final int MAX_OUTPUT = 0x7fff;

    private final int feedbackMask, noiseStart, whitenoiseTap1, whitenoiseTap2;
    private final boolean negate, stereo, ncrStylePsg, segaStylePsg;

    private final int[] volTable = new int[16];
    private final int[] register = new int[8];
    private int lastRegister;
    public final int[] volume = new int[4];
    private int rng;
    private int stereoMask;
    private final int[] period = new int[4];
    public final int[] count = new int[4];
    private final int[] output = new int[4];

    private Sn76496(int feedbackMask, int noiseStart, int tap1, int tap2, boolean negate, boolean stereo, boolean ncr, boolean sega) {
        this.feedbackMask = feedbackMask;
        this.noiseStart = noiseStart;
        this.whitenoiseTap1 = tap1;
        this.whitenoiseTap2 = tap2;
        this.negate = negate;
        this.stereo = stereo;
        this.ncrStylePsg = ncr;
        this.segaStylePsg = sega;
    }

    /** the 7 argument constructor: the noise starts at the feedback mask */
    private Sn76496(int feedbackMask, int tap1, int tap2, boolean negate, boolean stereo, boolean ncr, boolean sega) {
        this(feedbackMask, feedbackMask, tap1, tap2, negate, stereo, ncr, sega);
    }

    /**
     * the chip of a furnace SMS chip type (sms.cpp setFlags)
     *
     * @param chipType 0 Sega, 1 SN76489, 2 TI+Atari, 3 Game Gear, 4 SN76489A, 5 SN76496, 6 NCR 8496,
     *                 7 Tandy PSSJ, 8 SN94624, 9 SN76494
     */
    public static Sn76496 of(int chipType) {
        return switch (chipType) {
            case 1, 8 -> new Sn76496(0x4000, 0x01, 0x02, true, false, false, true); // sn76489, sn94624
            case 2 -> new Sn76496(0x4000, 0x0f35, 0x01, 0x02, true, false, false, true);
            case 3 -> new Sn76496(0x8000, 0x01, 0x08, true, true, false, false); // gamegear
            case 4, 5, 9 -> new Sn76496(0x10000, 0x04, 0x08, false, false, false, true); // sn76489a, sn76496, sn76494
            case 6 -> new Sn76496(0x8000, 0x02, 0x20, true, false, true, true); // ncr8496
            case 7 -> new Sn76496(0x8000, 0x02, 0x20, false, false, true, true); // pssj3
            default -> new Sn76496(0x8000, 0x01, 0x08, true, false, false, false); // segapsg
        };
    }

    public boolean isStereo() {
        return stereo;
    }

    public void deviceStart() {
        for (int i = 0; i < 4; i++) volume[i] = 0;
        lastRegister = segaStylePsg ? 3 : 0;
        for (int i = 0; i < 8; i += 2) {
            register[i] = 0;
            register[i + 1] = 0x0;
        }
        for (int i = 0; i < 4; i++) {
            output[i] = 0;
            period[i] = 0;
            count[i] = 0;
        }
        rng = feedbackMask;
        output[3] = rng & 1;
        stereoMask = 0xFF;
        double out = MAX_OUTPUT / 4; // integer division, as the C
        for (int i = 0; i < 15; i++) {
            volTable[i] = out > MAX_OUTPUT / 4 ? MAX_OUTPUT / 4 : (int) out;
            out /= 1.258925412;
        }
        volTable[15] = 0;
    }

    public void stereoW(int data) {
        if (stereo) stereoMask = data & 0xff;
    }

    public void write(int data) {
        data &= 0xff;
        int r;
        if ((data & 0x80) != 0) {
            r = (data & 0x70) >> 4;
            lastRegister = r;
            if (ncrStylePsg && r == 6 && (data & 0x04) != (register[6] & 0x04)) rng = noiseStart;
            register[r] = (register[r] & 0x3f0) | (data & 0x0f);
        } else {
            r = lastRegister;
        }
        int c = r >> 1;
        switch (r) {
            case 0, 2, 4 -> {
                if ((data & 0x80) == 0) register[r] = (register[r] & 0x0f) | ((data & 0x3f) << 4);
                if (register[r] != 0 || !segaStylePsg) period[c] = register[r];
                else period[c] = 0x400;
                if (r == 4) {
                    if ((register[6] & 0x03) == 0x03) period[3] = period[2] << 1;
                }
            }
            case 1, 3, 5, 7 -> {
                volume[c] = volTable[data & 0x0f];
                if ((data & 0x80) == 0) register[r] = (register[r] & 0x3f0) | (data & 0x0f);
            }
            case 6 -> {
                if ((data & 0x80) == 0) register[r] = (register[r] & 0x3f0) | (data & 0x0f);
                int n = register[6];
                period[3] = (n & 3) == 3 ? period[2] << 1 : 1 << (5 + (n & 3));
                if (!ncrStylePsg) rng = noiseStart;
            }
            default -> {
            }
        }
    }

    private boolean inNoiseMode() {
        return (register[6] & 4) != 0;
    }

    /** {@code outputs[0]} (and [1] when stereo) after {@code advance} steps */
    public void soundStreamUpdate(short[] outputs, int advance) {
        for (int i = 0; i < 3; i++) {
            count[i] -= advance;
            if (count[i] <= 0) {
                output[i] ^= 1;
                count[i] = period[i];
            }
        }
        count[3] -= advance;
        if (count[3] <= 0) {
            boolean t1 = (rng & whitenoiseTap1) != 0;
            boolean t2 = ((rng & whitenoiseTap2) != (ncrStylePsg ? whitenoiseTap2 : 0)) && inNoiseMode();
            if (t1 != t2) {
                rng >>>= 1;
                rng |= feedbackMask;
            } else {
                rng >>>= 1;
            }
            output[3] = rng & 1;
            count[3] = period[3];
        }
        int out, out2 = 0;
        if (stereo) {
            out = ((stereoMask & 0x10) != 0 && output[0] != 0 ? volume[0] : 0)
                    + ((stereoMask & 0x20) != 0 && output[1] != 0 ? volume[1] : 0)
                    + ((stereoMask & 0x40) != 0 && output[2] != 0 ? volume[2] : 0)
                    + ((stereoMask & 0x80) != 0 && output[3] != 0 ? volume[3] : 0);
            out2 = ((stereoMask & 0x1) != 0 && output[0] != 0 ? volume[0] : 0)
                    + ((stereoMask & 0x2) != 0 && output[1] != 0 ? volume[1] : 0)
                    + ((stereoMask & 0x4) != 0 && output[2] != 0 ? volume[2] : 0)
                    + ((stereoMask & 0x8) != 0 && output[3] != 0 ? volume[3] : 0);
        } else {
            out = (output[0] != 0 ? volume[0] : 0)
                    + (output[1] != 0 ? volume[1] : 0)
                    + (output[2] != 0 ? volume[2] : 0)
                    + (output[3] != 0 ? volume[3] : 0);
        }
        // int16_t out, out2
        out = (short) out;
        out2 = (short) out2;
        if (negate) {
            out = (short) -out;
            out2 = (short) -out2;
        }
        outputs[0] = (short) out;
        if (stereo) outputs[1] = (short) out2;
    }
}
