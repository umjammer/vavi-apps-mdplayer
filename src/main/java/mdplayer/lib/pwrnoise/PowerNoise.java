/*
 * Copyright (c) 2024 scratchminer
 *
 * MIT License (see furnace's extern/pwrnoise/LICENSE)
 */

package mdplayer.lib.pwrnoise;

/**
 * Power Noise, the fantasy chip (port of pwrnoise.c).
 */
public class PowerNoise {

    public static class Noise {
        boolean enable, am, tapbEnable;
        int period, periodCounter, octave, octaveCounter, tapa, tapb;
        public int lfsr; // uint16
        int vol, outLatch, prev;

        void write(int reg, int val) {
            switch (reg & 0x1f) {
                case 1 -> {
                    enable = (val & 0x80) != 0;
                    am = (val & 0x02) != 0;
                    tapbEnable = (val & 0x01) != 0;
                }
                case 2 -> period = (period & 0xf00) | val;
                case 3 -> {
                    period = (period & 0xff) | ((val << 8) & 0xf00);
                    octave = val >> 4;
                }
                case 4 -> lfsr = (lfsr & 0xff00) | val;
                case 5 -> lfsr = (lfsr & 0x00ff) | (val << 8);
                case 6 -> {
                    tapa = val >> 4;
                    tapb = val & 0x0f;
                }
                case 7 -> vol = val;
            }
        }

        void step(int cycles) {
            if (!enable) {
                outLatch = 0;
                return;
            }
            octaveCounter = (octaveCounter + cycles) & 0xffff;
            if ((cycles >= 2 && (cycles >> (octave + 1)) != 0)
                    || ((((octaveCounter - 1) >> octave) & 1) == 0 && ((octaveCounter >> octave) & 1) != 0)) {
                periodCounter = (periodCounter + (cycles >> (octave + 1))) & 0xffff;
                if ((cycles >> (octave + 1)) == 0) periodCounter = (periodCounter + 1) & 0xffff;
                while (periodCounter >= 4096) {
                    prev = lfsr >> 15;
                    int in = ((lfsr >> tapa) ^ (tapbEnable ? (lfsr >> tapb) : 0)) & 1;
                    lfsr = ((lfsr << 1) | in) & 0xffff;
                    periodCounter = (periodCounter - (4096 - period)) & 0xffff;
                }
            }
            outLatch = prev != 0 ? vol : 0;
        }
    }

    public static class Slope {
        boolean enable;
        int flags, period, periodCounter, octave, octaveCounter, alength, blength, a, b;
        boolean portion;
        int aoffset, boffset;
        public int accum;
        int vol, outLatch, prev;

        void write(int reg, int val) {
            switch (reg & 0x1f) {
                case 0 -> accum = val & 0x7f;
                case 1 -> {
                    enable = (val & 0x80) != 0;
                    if ((val & 0x40) != 0) {
                        a = 0;
                        b = 0;
                        portion = false;
                    }
                    flags = val & 0x3f;
                }
                case 2 -> period = (period & 0xf00) | val;
                case 3 -> {
                    period = (period & 0xff) | ((val << 8) & 0xf00);
                    octave = val >> 4;
                }
                case 4 -> alength = val;
                case 5 -> blength = val;
                case 6 -> {
                    aoffset = val >> 4;
                    boffset = val & 0x0f;
                }
                case 7 -> vol = val;
            }
        }

        private static int shift(int v, int n) {
            return switch (n) {
                case 0, 1 -> v >> 3;
                case 2, 3 -> v >> 2;
                case 4, 5, 6, 7 -> v >> 1;
                default -> v;
            };
        }

        void step(int cycles, boolean forceZero) {
            if (!enable) {
                outLatch = 0;
                return;
            }
            octaveCounter = (octaveCounter + cycles) & 0xffff;
            if ((cycles >= 2 && (cycles >> (octave + 1)) != 0)
                    || ((((octaveCounter - 1) >> octave) & 1) == 0 && ((octaveCounter >> octave) & 1) != 0)) {
                periodCounter = (periodCounter + (cycles >> (octave + 1))) & 0xffff;
                if ((cycles >> (octave + 1)) == 0) periodCounter = (periodCounter + 1) & 0xffff;
                while (periodCounter >= 4096) {
                    if (!portion) {
                        if ((flags & 0x02) != 0) accum = (accum - aoffset) & 0xff;
                        else accum = (accum + aoffset) & 0xff;
                        if ((flags & 0x20) != 0 && accum > 0x7f) accum = (flags & 0x02) != 0 ? 0 : 0x7f;
                        accum &= 0x7f;
                        a = (a + 1) & 0xffff;
                        if (a > alength) {
                            if ((flags & 0x04) != 0) accum = (flags & 0x01) != 0 ? 0x7f : 0;
                            b = 0;
                            portion = true;
                        }
                    } else {
                        if ((flags & 0x01) != 0) accum = (accum - boffset) & 0xff;
                        else accum = (accum + boffset) & 0xff;
                        if ((flags & 0x10) != 0 && accum > 0x7f) accum = (flags & 0x01) != 0 ? 0 : 0x7f;
                        accum &= 0x7f;
                        b = (b + 1) & 0xffff;
                        if (b > blength) {
                            if ((flags & 0x08) != 0) accum = (flags & 0x02) != 0 ? 0x7f : 0;
                            a = 0;
                            portion = false;
                        }
                    }
                    periodCounter = (periodCounter - (4096 - period)) & 0xffff;
                    int left = shift(accum >> 3, vol >> 4) & (vol >> 4);
                    int right = shift(accum >> 3, vol & 0xf) & (vol & 0xf);
                    prev = ((left << 4) | right) & 0xff;
                }
            }
            outLatch = forceZero ? 0 : prev;
        }
    }

    int flags, gpioa, gpiob;
    public final Noise n1 = new Noise(), n2 = new Noise(), n3 = new Noise();
    public final Slope s = new Slope();

    public void reset() {
        flags = gpioa = gpiob = 0;
        for (Noise n : new Noise[] {n1, n2, n3}) {
            n.enable = n.am = n.tapbEnable = false;
            n.period = n.periodCounter = n.octave = n.octaveCounter = n.tapa = n.tapb = 0;
            n.lfsr = n.vol = n.outLatch = n.prev = 0;
        }
        s.enable = s.portion = false;
        s.flags = s.period = s.periodCounter = s.octave = s.octaveCounter = s.alength = s.blength = s.a = s.b = 0;
        s.aoffset = s.boffset = s.accum = s.vol = s.outLatch = s.prev = 0;
    }

    public void write(int reg, int val) {
        reg &= 0x1f;
        val &= 0xff;
        if (reg == 0) {
            flags = val;
        } else if (reg == 0x08 && (flags & 0x20) == 0) {
            gpioa = val;
        } else if (reg == 0x10 && (flags & 0x40) == 0) {
            gpiob = val;
        } else if (reg < 0x08) {
            n1.write(reg % 8, val);
        } else if (reg < 0x10) {
            n2.write(reg % 8, val);
        } else if (reg < 0x18) {
            n3.write(reg % 8, val);
        } else {
            s.write(reg % 8, val);
        }
    }

    /** @param lr {left, right} out */
    public void step(int cycles, short[] lr) {
        int fl, fr;
        if ((flags & 0x80) != 0) {
            n1.step(cycles);
            n2.step(cycles);
            n3.step(cycles);
            s.step(cycles, (n1.am && n1.prev == 0) || (n2.am && n2.prev == 0) || (n3.am && n3.prev == 0));
            fl = (n1.outLatch >> 4) + (n2.outLatch >> 4) + (n3.outLatch >> 4) + (s.outLatch >> 4);
            fr = (n1.outLatch & 0xf) + (n2.outLatch & 0xf) + (n3.outLatch & 0xf) + (s.outLatch & 0xf);
        } else {
            fl = 0;
            fr = 0;
        }
        lr[0] = (short) ((fl * 65535 / 63 - 32768) * (flags & 7) / 7);
        lr[1] = (short) ((fr * 65535 / 63 - 32768) * (flags & 7) / 7);
    }
}
