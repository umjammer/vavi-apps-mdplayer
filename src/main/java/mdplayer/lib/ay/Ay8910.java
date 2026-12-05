/*
 * MAME's ay8910 (BSD-3-Clause, Couriersud and others) as furnace carries it (platform/sound/ay8910.cpp,
 * with its advance per update), ported.
 */

package mdplayer.lib.ay;

/**
 * The AY-3-8910 family furnace plays its AY8910 system with (AY8910, YM2149, Sunsoft 5B, AY8914), and the
 * AY8930's expanded mode. Outputs per channel (three streams), or the 5B's one mixed by the resistor table.
 */
public class Ay8910 {

    public enum Type { AY8910, AY8914, AY8930, YM2149, SUNSOFT_5B_SOUND }

    private static final int PSG_PIN26_IS_CLKSEL = 0x1, PSG_HAS_INTERNAL_DIVIDER = 0x2,
            PSG_EXTENDED_ENVELOPE = 0x4, PSG_HAS_EXPANDED_MODE = 0x8;
    private static final int AY8910_LEGACY_OUTPUT = 0x01, AY8910_SINGLE_OUTPUT = 0x02,
            AY8910_RESISTOR_OUTPUT = 0x08, YM2149_PIN26_LOW = 0x10;

    private static final int NUM_CHANNELS = 3;
    private static final int AY_AFINE = 0x00, AY_ACOARSE = 0x01, AY_BFINE = 0x02, AY_BCOARSE = 0x03,
            AY_CFINE = 0x04, AY_CCOARSE = 0x05, AY_NOISEPER = 0x06, AY_ENABLE = 0x07, AY_AVOL = 0x08,
            AY_BVOL = 0x09, AY_CVOL = 0x0a, AY_EAFINE = 0x0b, AY_EACOARSE = 0x0c, AY_EASHAPE = 0x0d,
            AY_PORTA = 0x0e, AY_EBFINE = 0x10, AY_EBCOARSE = 0x11, AY_ECFINE = 0x12,
            AY_ECCOARSE = 0x13, AY_EBSHAPE = 0x14, AY_ECSHAPE = 0x15, AY_ADUTY = 0x16, AY_BDUTY = 0x17,
            AY_CDUTY = 0x18, AY_NOISEAND = 0x19, AY_NOISEOR = 0x1a;

    private static final double MAX_OUTPUT = 1.0;

    private static final int[] DUTY_CYCLE = {
            0x80000000, 0xc0000000, 0xf0000000, 0xff000000, 0xffff0000, 0xffffff00, 0xfffffff0, 0xfffffffc,
            0xfffffffe
    };

    private record Param(double rUp, double rDown, int resCount, double[] res) {}

    private static final Param YM2149_PARAM = new Param(630, 801, 16, new double[] {
            73770, 37586, 27458, 21451, 15864, 12371, 8922, 6796, 4763, 3521, 2403, 1737, 1123, 762, 438, 251});
    private static final Param YM2149_PARAM_ENV = new Param(630, 801, 32, new double[] {
            103350, 73770, 52657, 37586, 32125, 27458, 24269, 21451, 18447, 15864, 14009, 12371, 10506, 8922,
            7787, 6796, 5689, 4763, 4095, 3521, 2909, 2403, 2043, 1737, 1397, 1123, 925, 762, 578, 438, 332, 251});
    private static final Param AY8910_PARAM = new Param(800000, 8000000, 16, new double[] {
            15950, 15350, 15090, 14760, 14275, 13620, 12890, 11370, 10600, 8590, 7190, 5985, 4820, 3945, 3017,
            2345});

    /** the 8914's register map onto the 8910's */
    private static final int[] MAPPING_8914_TO_8910 = {0, 2, 4, 11, 1, 3, 5, 12, 7, 6, 13, 8, 9, 10, 14, 15};

    public static final class Tone {
        public int period, volume, duty, count, dutyCycle, output;

        void reset() {
            period = 1;
            volume = duty = count = dutyCycle = output = 0;
        }

        void setPeriod(int fine, int coarse) {
            period = Math.max(1, fine | (coarse << 8));
        }
    }

    public static final class Envelope {
        public int period, count, step, volume, hold, alternate, attack, holding;

        void reset() {
            period = 1;
            count = step = volume = hold = alternate = attack = holding = 0;
        }

        void setPeriod(int fine, int coarse) {
            period = Math.max(1, fine | (coarse << 8));
        }

        void setShape(int shape, int mask) {
            attack = (shape & 0x04) != 0 ? mask : 0x00;
            if ((shape & 0x08) == 0) {
                hold = 1;
                alternate = attack;
            } else {
                hold = shape & 0x01;
                alternate = shape & 0x02;
            }
            step = mask;
            holding = 0;
            volume = step ^ attack;
        }
    }

    private final Type chipType;
    private boolean psgTypeAy;
    private int streams;
    private int ready;
    private boolean active;
    private int registerLatch;
    private final int[] regs = new int[16 * 2];
    private int lastEnable;
    public final Tone[] tone = new Tone[NUM_CHANNELS];
    public final Envelope[] envelope = new Envelope[NUM_CHANNELS];
    private int prescaleNoise;
    private short noiseValue;
    /** signed short in the C */
    public short countNoise;
    private int rng;
    private int noiseOut;
    private int mode;
    private int envStepMask;
    public int stepMul, envStepMul;
    private int zeroIsOff;
    private final int[] volEnabled = new int[NUM_CHANNELS];
    private Param par, parEnv;
    private final short[][] volTable = new short[NUM_CHANNELS][16];
    private final short[][] envTable = new short[NUM_CHANNELS][32];
    private short[] vol3dTable;
    private int flags;
    private final int feature;
    private final int[] resLoad = {1000, 1000, 1000};
    public int lastIndx;

    private Ay8910(Type type, boolean ay, int streams, int feature, boolean clkSel) {
        this.chipType = type;
        this.psgTypeAy = ay;
        this.streams = streams;
        this.feature = feature;
        for (int i = 0; i < NUM_CHANNELS; i++) {
            tone[i] = new Tone();
            envelope[i] = new Envelope();
        }
        envStepMask = (feature & PSG_HAS_EXPANDED_MODE) == 0 && ay ? 0x0f : 0x1f;
        stepMul = (feature & PSG_HAS_INTERNAL_DIVIDER) != 0 || ((feature & PSG_PIN26_IS_CLKSEL) != 0 && clkSel) ? 2 : 1;
        envStepMul = (feature & PSG_HAS_EXPANDED_MODE) != 0 || ay ? stepMul << 1 : stepMul;
        flags = AY8910_LEGACY_OUTPUT | ((feature & PSG_PIN26_IS_CLKSEL) != 0 && clkSel ? YM2149_PIN26_LOW : 0);
        setType((feature & PSG_HAS_EXPANDED_MODE) != 0 ? false : ay, clkSel);
    }

    /**
     * furnace's chip of an AY8910 system chip type (ay.cpp setFlags)
     *
     * @param chipType 0 AY-3-8910, 1 YM2149, 2 Sunsoft 5B, 3 AY-3-8914
     * @param halfClock YM2149's pin 26 low
     */
    public static Ay8910 of(int chipType, boolean halfClock) {
        return switch (chipType) {
            case 1 -> new Ay8910(Type.YM2149, false, 3, PSG_PIN26_IS_CLKSEL, halfClock);
            case 2 -> new Ay8910(Type.SUNSOFT_5B_SOUND, false, 1, PSG_HAS_INTERNAL_DIVIDER, false);
            case 3 -> new Ay8910(Type.AY8914, true, 3, PSG_EXTENDED_ENVELOPE, false);
            default -> new Ay8910(Type.AY8910, true, 3, 0, false);
        };
    }

    /** the AY8930 (ay8930.cpp's chip) */
    public static Ay8910 ay8930(boolean clkSel) {
        return new Ay8910(Type.AY8930, false, 3, PSG_PIN26_IS_CLKSEL | PSG_HAS_EXPANDED_MODE, clkSel);
    }

    private boolean isClockDivided() {
        return (feature & PSG_HAS_INTERNAL_DIVIDER) != 0 || ((feature & PSG_PIN26_IS_CLKSEL) != 0 && (flags & YM2149_PIN26_LOW) != 0);
    }

    private void setType(boolean ay, boolean clkSel) {
        psgTypeAy = ay;
        if (ay) {
            envStepMask = 0x0f;
            envStepMul = isClockDivided() ? 4 : 2;
            zeroIsOff = 1;
            par = AY8910_PARAM;
            parEnv = AY8910_PARAM;
        } else {
            envStepMask = 0x1f;
            envStepMul = isClockDivided() ? 2 : 1;
            zeroIsOff = 0;
            par = YM2149_PARAM;
            parEnv = YM2149_PARAM_ENV;
        }
        if ((feature & PSG_HAS_EXPANDED_MODE) != 0) envStepMul <<= 1;
        setClockSel(clkSel);
    }

    public void setClockSel(boolean clkSel) {
        if ((feature & PSG_PIN26_IS_CLKSEL) != 0) {
            if (clkSel) flags |= YM2149_PIN26_LOW;
            else flags &= ~YM2149_PIN26_LOW;
            stepMul = isClockDivided() ? 2 : 1;
            envStepMul = (feature & PSG_HAS_EXPANDED_MODE) == 0 && psgTypeAy ? stepMul << 1 : stepMul;
            if ((feature & PSG_HAS_EXPANDED_MODE) != 0) envStepMul <<= 1;
        }
    }

    // ----- inline helpers -----

    private static int bit(int x, int n) {
        return (x >>> n) & 1;
    }

    private void noiseRngTick() {
        if ((feature & PSG_HAS_EXPANDED_MODE) != 0) rng = (rng >>> 1) | ((bit(rng, 0) ^ bit(rng, 2)) << 16);
        else rng = (rng >>> 1) | ((bit(rng, 0) ^ bit(rng, 3)) << 16);
    }

    public boolean toneEnable(int chan) {
        return bit(regs[AY_ENABLE], chan) != 0;
    }

    private int toneVolume(Tone t) {
        return t.volume & (isExpandedMode() ? 0x1f : 0x0f);
    }

    private int toneEnvelope(Tone t) {
        return (t.volume >> (isExpandedMode() ? 5 : 4)) & ((feature & PSG_EXTENDED_ENVELOPE) != 0 ? 3 : 1);
    }

    private int toneDuty(Tone t) {
        return isExpandedMode() ? ((t.duty & 0x8) != 0 ? 0x8 : (t.duty & 0xf)) : 0x4;
    }

    private int getEnvelopeChan(int chan) {
        return isExpandedMode() ? chan : 0;
    }

    public boolean noiseEnable(int chan) {
        return bit(regs[AY_ENABLE], 3 + chan) != 0;
    }

    public int noisePeriod() {
        return Math.max(1, isExpandedMode() ? (regs[AY_NOISEPER] & 0xff) : (regs[AY_NOISEPER] & 0x1f));
    }

    private int noiseOutput() {
        return isExpandedMode() ? noiseOut & 1 : rng & 1;
    }

    private boolean isExpandedMode() {
        return (feature & PSG_HAS_EXPANDED_MODE) != 0 && (mode & 0xe) == 0xa;
    }

    private int getRegisterBank() {
        return isExpandedMode() ? (mode & 0x1) << 4 : 0;
    }

    private int noiseAnd() {
        return regs[AY_NOISEAND] & 0xff;
    }

    private int noiseOr() {
        return regs[AY_NOISEOR] & 0xff;
    }

    // ----- tables -----

    private static void build3DTable(double rl, Param par, Param parEnv, boolean normalize, double factor, int zeroIsOff, short[] tab) {
        double min = 10.0, max = 0.0;
        double[] temp = new double[8 * 32 * 32 * 32];
        for (int e = 0; e < 8; e++) {
            Param p1 = (e & 0x01) != 0 ? parEnv : par;
            Param p2 = (e & 0x02) != 0 ? parEnv : par;
            Param p3 = (e & 0x04) != 0 ? parEnv : par;
            for (int j1 = 0; j1 < p1.resCount; j1++)
                for (int j2 = 0; j2 < p2.resCount; j2++)
                    for (int j3 = 0; j3 < p3.resCount; j3++) {
                        double n;
                        if (zeroIsOff != 0) {
                            n = (j1 != 0 || (e & 0x01) != 0) ? 1 : 0;
                            n += (j2 != 0 || (e & 0x02) != 0) ? 1 : 0;
                            n += (j3 != 0 || (e & 0x04) != 0) ? 1 : 0;
                        } else {
                            n = 3.0;
                        }
                        double rt = n / par.rUp + 3.0 / par.rDown + 1.0 / rl;
                        double rw = n / par.rUp;
                        rw += 1.0 / p1.res[j1];
                        rt += 1.0 / p1.res[j1];
                        rw += 1.0 / p2.res[j2];
                        rt += 1.0 / p2.res[j2];
                        rw += 1.0 / p3.res[j3];
                        rt += 1.0 / p3.res[j3];
                        int indx = (e << 15) | (j3 << 10) | (j2 << 5) | j1;
                        temp[indx] = rw / rt;
                        if (temp[indx] < min) min = temp[indx];
                        if (temp[indx] > max) max = temp[indx];
                    }
        }
        for (int j = 0; j < 32 * 32 * 32 * 8; j++)
            tab[j] = (short) (int) (normalize ? 8000 * MAX_OUTPUT * ((temp[j] - min) / (max - min)) * factor : 8000 * MAX_OUTPUT * temp[j]);
    }

    private static void buildSingleTable(double rl, Param par, boolean normalize, short[] tab, int zeroIsOff) {
        double[] temp = new double[32];
        double min = 10.0, max = 0.0;
        for (int j = 0; j < par.resCount; j++) {
            double rt = 1.0 / par.rDown + 1.0 / rl;
            double rw = 1.0 / par.res[j];
            rt += 1.0 / par.res[j];
            if (!(zeroIsOff != 0 && j == 0)) {
                rw += 1.0 / par.rUp;
                rt += 1.0 / par.rUp;
            }
            temp[j] = rw / rt;
            if (temp[j] < min) min = temp[j];
            if (temp[j] > max) max = temp[j];
        }
        for (int j = 0; j < par.resCount; j++)
            tab[j] = (short) (int) (normalize ? 16384 * MAX_OUTPUT * (((temp[j] - min) / (max - min)) - 0.25) * 0.5 : 16384 * MAX_OUTPUT * temp[j]);
    }

    private void buildMixerTable() {
        boolean normalize = (flags & AY8910_LEGACY_OUTPUT) != 0;
        if ((flags & AY8910_RESISTOR_OUTPUT) != 0) {
            throw new UnsupportedOperationException("resistor output"); // furnace never sets it
        } else if (streams == NUM_CHANNELS) {
            for (int chan = 0; chan < NUM_CHANNELS; chan++) {
                buildSingleTable(resLoad[chan], par, normalize, volTable[chan], zeroIsOff);
                buildSingleTable(resLoad[chan], parEnv, normalize, envTable[chan], 0);
            }
        } else {
            vol3dTable = new short[32 * 32 * 32 * 8];
            build3DTable(resLoad[0], par, parEnv, normalize, 3, zeroIsOff, vol3dTable);
        }
    }

    private int mix3D() {
        int indx = 0;
        for (int chan = 0; chan < NUM_CHANNELS; chan++) {
            Tone t = tone[chan];
            if (toneEnvelope(t) != 0) {
                Envelope env = envelope[getEnvelopeChan(chan)];
                int envVolume = env.volume;
                int envMask = 1 << (chan + 15);
                if ((feature & PSG_HAS_EXPANDED_MODE) != 0) {
                    if (!isExpandedMode()) {
                        envVolume >>>= 1;
                        envMask = 0;
                    }
                }
                if ((feature & PSG_EXTENDED_ENVELOPE) != 0) {
                    indx |= envMask | (volEnabled[chan] != 0 ? ((envVolume >>> (3 - toneEnvelope(t))) << (chan * 5)) : 0);
                } else {
                    indx |= envMask | (volEnabled[chan] != 0 ? envVolume << (chan * 5) : 0);
                }
            } else {
                int toneMask = isExpandedMode() ? 1 << (chan + 15) : 0;
                indx |= toneMask | (volEnabled[chan] != 0 ? toneVolume(t) << (chan * 5) : 0);
            }
        }
        lastIndx = indx;
        return vol3dTable[indx];
    }

    // ----- registers -----

    private void writeReg(int r, int v) {
        if ((r & 0xf) == AY_EASHAPE) r &= 0xf;
        regs[r] = v & 0xff;
        int coarse;
        switch (r) {
            case AY_AFINE, AY_ACOARSE -> {
                coarse = regs[AY_ACOARSE] & (isExpandedMode() ? 0xff : 0xf);
                tone[0].setPeriod(regs[AY_AFINE], coarse);
            }
            case AY_BFINE, AY_BCOARSE -> {
                coarse = regs[AY_BCOARSE] & (isExpandedMode() ? 0xff : 0xf);
                tone[1].setPeriod(regs[AY_BFINE], coarse);
            }
            case AY_CFINE, AY_CCOARSE -> {
                coarse = regs[AY_CCOARSE] & (isExpandedMode() ? 0xff : 0xf);
                tone[2].setPeriod(regs[AY_CFINE], coarse);
            }
            case AY_NOISEPER -> {
            }
            case AY_AVOL -> tone[0].volume = regs[AY_AVOL];
            case AY_BVOL -> tone[1].volume = regs[AY_BVOL];
            case AY_CVOL -> tone[2].volume = regs[AY_CVOL];
            case AY_EACOARSE, AY_EAFINE -> envelope[0].setPeriod(regs[AY_EAFINE], regs[AY_EACOARSE]);
            case AY_ENABLE -> lastEnable = regs[AY_ENABLE];
            case AY_EASHAPE -> {
                if ((feature & PSG_HAS_EXPANDED_MODE) != 0) {
                    int oldMode = mode;
                    mode = (v >> 4) & 0xf;
                    if (oldMode != mode) {
                        if (((oldMode & 0xe) == 0xa) ^ ((mode & 0xe) == 0xa)) {
                            for (int i = 0; i < AY_EASHAPE; i++) {
                                writeReg(i, 0);
                                writeReg(i + 0x10, 0);
                            }
                        }
                    }
                }
                envelope[0].setShape(regs[AY_EASHAPE], envStepMask);
            }
            case AY_EBFINE, AY_EBCOARSE -> envelope[1].setPeriod(regs[AY_EBFINE], regs[AY_EBCOARSE]);
            case AY_ECFINE, AY_ECCOARSE -> envelope[2].setPeriod(regs[AY_ECFINE], regs[AY_ECCOARSE]);
            case AY_EBSHAPE -> envelope[1].setShape(regs[AY_EBSHAPE], envStepMask);
            case AY_ECSHAPE -> envelope[2].setShape(regs[AY_ECSHAPE], envStepMask);
            case AY_ADUTY -> tone[0].duty = regs[AY_ADUTY];
            case AY_BDUTY -> tone[1].duty = regs[AY_BDUTY];
            case AY_CDUTY -> tone[2].duty = regs[AY_CDUTY];
            case AY_NOISEAND, AY_NOISEOR -> {
            }
            default -> regs[r] = 0;
        }
    }

    private void writeYm(int addr, int data) {
        data &= 0xff;
        if ((addr & 1) != 0) {
            if (active) {
                int latch = registerLatch + getRegisterBank();
                writeReg(latch, data);
            }
        } else {
            active = (data >> 4) == 0;
            if (active) registerLatch = data & 0x0f;
        }
    }

    public void addressW(int data) {
        writeYm(0, data);
    }

    public void dataW(int data) {
        writeYm(1, data);
    }

    /** ay8914_device::write: an 8914 register */
    public void write8914(int offset, int data) {
        addressW(MAPPING_8914_TO_8910[offset & 0xf]);
        dataW(data & 0xff);
    }

    public boolean isAy8914() {
        return chipType == Type.AY8914;
    }

    public void deviceStart() {
        if ((flags & AY8910_SINGLE_OUTPUT) != 0) streams = 1;
        buildMixerTable();
    }

    public void deviceReset() {
        lastIndx = 0;
        active = false;
        registerLatch = 0;
        rng = (feature & PSG_HAS_EXPANDED_MODE) != 0 ? 0x1ffff : 1;
        mode = 0;
        noiseValue = 0;
        noiseOut = 0;
        for (int chan = 0; chan < NUM_CHANNELS; chan++) {
            tone[chan].reset();
            envelope[chan].reset();
        }
        countNoise = 0;
        prescaleNoise = 0;
        lastEnable = -1;
        for (int i = 0; i < AY_PORTA; i++) writeReg(i, 0);
        ready = 1;
    }

    /** the outputs: three channels, or one (the 5B) */
    public void soundStreamUpdate(short[] outputs, int advance) {
        if (ready == 0) {
            for (int chan = 0; chan < streams; chan++) outputs[chan] = 0;
        }
        for (int chan = 0; chan < NUM_CHANNELS; chan++) {
            Tone t = tone[chan];
            int period = Math.max(1, t.period) * (stepMul << 1);
            t.count += advance << (isExpandedMode() ? 5 : ((feature & PSG_HAS_EXPANDED_MODE) != 0 ? 0 : 1));
            if (t.count >= period) {
                t.dutyCycle = (t.dutyCycle - (t.count / period)) & 0x1f;
                t.output = isExpandedMode() ? bit(DUTY_CYCLE[toneDuty(t)], t.dutyCycle) : bit(t.dutyCycle, 0);
                t.count = t.count % period;
            }
        }
        int periodNoise = noisePeriod() * stepMul;
        countNoise = (short) (countNoise + advance);
        if (countNoise >= periodNoise) {
            countNoise = 0;
            prescaleNoise = (prescaleNoise + 1) & ((feature & PSG_HAS_EXPANDED_MODE) != 0 ? 3 : 1);
            if (isExpandedMode()) {
                noiseValue = (short) (noiseValue + 1);
                if (noiseValue >= (((rng & 0xff) & noiseAnd()) | noiseOr())) {
                    noiseValue = 0;
                    noiseOut ^= 1;
                    noiseRngTick();
                }
            } else if (prescaleNoise == 0) {
                noiseRngTick();
            }
        }
        for (int chan = 0; chan < NUM_CHANNELS; chan++) {
            Tone t = tone[chan];
            volEnabled[chan] = (t.output | (toneEnable(chan) ? 1 : 0)) & (noiseOutput() | (noiseEnable(chan) ? 1 : 0));
        }
        for (int chan = 0; chan < (isExpandedMode() ? NUM_CHANNELS : 1); chan++) {
            Envelope env = envelope[chan];
            if (env.holding == 0) {
                int period = Math.max(1, env.period) * envStepMul;
                env.count += advance;
                if (env.count >= period) {
                    env.count %= period;
                    env.step = (byte) (env.step - 1);
                    if (env.step < 0) {
                        if (env.hold != 0) {
                            if (env.alternate != 0) env.attack ^= envStepMask;
                            env.holding = 1;
                            env.step = 0;
                        } else {
                            if (env.alternate != 0 && (env.step & (envStepMask + 1)) != 0) env.attack ^= envStepMask;
                            env.step &= envStepMask;
                        }
                    }
                }
            }
            env.volume = env.step ^ env.attack;
        }
        if (streams == 3) {
            for (int chan = 0; chan < NUM_CHANNELS; chan++) {
                Tone t = tone[chan];
                int ve = volEnabled[chan];
                if (toneEnvelope(t) != 0) {
                    Envelope env = envelope[getEnvelopeChan(chan)];
                    int envVolume = env.volume;
                    if ((feature & PSG_HAS_EXPANDED_MODE) != 0) {
                        if (!isExpandedMode()) {
                            envVolume >>>= 1;
                            if ((feature & PSG_EXTENDED_ENVELOPE) != 0)
                                outputs[chan] = volTable[chan][ve != 0 ? envVolume >>> (3 - toneEnvelope(t)) : 0];
                            else
                                outputs[chan] = volTable[chan][ve != 0 ? envVolume : 0];
                        } else {
                            if ((feature & PSG_EXTENDED_ENVELOPE) != 0)
                                outputs[chan] = envTable[chan][ve != 0 ? envVolume >>> (3 - toneEnvelope(t)) : 0];
                            else
                                outputs[chan] = envTable[chan][ve != 0 ? envVolume : 0];
                        }
                    } else {
                        if ((feature & PSG_EXTENDED_ENVELOPE) != 0)
                            outputs[chan] = envTable[chan][ve != 0 ? envVolume >>> (3 - toneEnvelope(t)) : 0];
                        else
                            outputs[chan] = envTable[chan][ve != 0 ? envVolume : 0];
                    }
                } else {
                    if (isExpandedMode())
                        outputs[chan] = envTable[chan][ve != 0 ? toneVolume(t) : 0];
                    else
                        outputs[chan] = volTable[chan][ve != 0 ? toneVolume(t) : 0];
                }
            }
        } else {
            outputs[0] = (short) mix3D();
        }
    }
}
