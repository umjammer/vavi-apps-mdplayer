/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import java.util.HashMap;
import java.util.Map;

import mdplayer.lib.sid.libsidplayfp.builders.resid_builder.resid.Sid;
import mdplayer.lib.sid.libsidplayfp.builders.resid_builder.resid.SidDefs;
import mdsound.Instrument.BaseInstrument;
import vavi.util.compat.Tuple;


/**
 * A SID on its own, reSID (the one {@code lib/sid} plays .sid files on), written register by register
 * instead of by a 6510.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public abstract class SidSoundInst extends BaseInstrument {

    private static final int MAX_CHIPS = 2;

    private final Sid[] chips = new Sid[MAX_CHIPS];
    private final double[] cyclesPerSample = new double[MAX_CHIPS];
    private short[] buf = new short[0];

    /** the DC blocker, as furnace's engine runs after a SID: reSID carries the voices' offsets */
    private final double[] dcX = new double[MAX_CHIPS], dcY = new double[MAX_CHIPS];
    private final double[] dcR = new double[MAX_CHIPS];

    /** reSID renders a voice about 24 dB under furnace's mix of it */
    private static final int GAIN = 16;

    protected SidSoundInst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    protected abstract SidDefs.ChipModel model();

    @Override
    public void reset(int chipId) {
        if (chips[chipId] != null) {
            chips[chipId].reset();
            settle(chipId);
        }
    }

    /**
     * the 6581 moves its offset with the volume: sets it to full volume, as furnace's reset leaves
     * it, and lets the blocker start at the offset it settles at, or the first notes come after a
     * thump
     */
    private void settle(int chipId) {
        Sid sid = chips[chipId];
        sid.write(0x18, 0x0f);
        short[] settle = new short[4096];
        int cycles = (int) (settle.length * cyclesPerSample[chipId]) + 2;
        int n = 0;
        for (int i = 0; i < 8; i++) n = sid.clock(cycles, settle, 0, settle.length, 1);
        dcX[chipId] = n > 0 ? settle[n - 1] : 0;
        dcY[chipId] = 0;
    }

    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        assert chipId < MAX_CHIPS;
        Sid sid = new Sid(samplingRate);
        sid.set_chip_model(model());
        sid.setSamplingParameters(clock, SidDefs.SamplingMethod.INTERPOLATE, samplingRate, -1, 0.97);
        sid.reset();
        chips[chipId] = sid;
        cyclesPerSample[chipId] = clock / (double) samplingRate;
        dcR[chipId] = 1 - 2 * Math.PI * 10 / samplingRate; // 10 Hz
        settle(chipId);
        return samplingRate;
    }

    @Override
    public void stop(int chipId) {
    }

    @Override
    public void update(int chipId, int[][] outputs, int samples) {
        Sid sid = chips[chipId];
        if (sid == null) return;
        if (buf.length < samples) buf = new short[samples];
        // more cycles than the samples take: reSID stops at the samples, keeping its own fraction
        int cycles = (int) Math.ceil(samples * cyclesPerSample[chipId]) + 2;
        int got = 0;
        while (got < samples) {
            int n = sid.clock(cycles, buf, got, samples - got, 1);
            if (n <= 0) break;
            got += n;
        }
        double x1 = dcX[chipId], y1 = dcY[chipId], r = dcR[chipId];
        for (int i = 0; i < got; i++) {
            double x = buf[i];
            double y = x - x1 + r * y1;
            x1 = x;
            y1 = y;
            int o = (int) (y * GAIN);
            outputs[0][i] += o;
            outputs[1][i] += o;
        }
        dcX[chipId] = x1;
        dcY[chipId] = y1;
        visVolume[chipId][0][0] = outputs[0][0];
        visVolume[chipId][0][1] = outputs[1][0];
    }

    @Override
    public int read(int chipId, int adr) {
        return chips[chipId] == null ? 0 : chips[chipId].read(adr & 0x1f);
    }

    /** @param adr a register, 0x00..0x18 */
    @Override
    public int write(int chipId, int port, int adr, int data) {
        Sid sid = chips[chipId];
        if (sid != null) {
            // a cycle off the envelopes' reset, which a write would lose (see envelopeStepPending)
            if (sid.envelopeStepPending()) sid.clock();
            sid.write(adr & 0x1f, data & 0xff);
        }
        return 0;
    }

    @Override
    public synchronized void setMuteMask(int chipId, long mask) {
        if (chips[chipId] != null) chips[chipId].setVoiceMask((int) ~mask & 0x0f);
    }

    @Override
    public Tuple<Integer, Double> getRegulationVolume() {
        return new Tuple<>(0x100, 1d);
    }

    @Override
    public Map<String, Object> getView(int chipId, String key, Object... args) {
        Map<String, Object> result = new HashMap<>();
        switch (key) {
            case "volume" ->
                    result.put(getName(), getMonoVolume(visVolume[0][0][0], visVolume[0][0][1], visVolume[1][0][0], visVolume[1][0][1]));
            case "NAME" -> result.put(getName(), getName());
            case "FAMILY" -> result.put(getName(), "SID");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "reSID, Dag Lem");
        }
        return result;
    }

    /** MOS 6581 */
    public static class Mos6581 extends SidSoundInst {
        @Override
        protected SidDefs.ChipModel model() {
            return SidDefs.ChipModel.MOS6581;
        }

        @Override
        public String getName() {
            return "SID6581";
        }

        @Override
        public String getShortName() {
            return "6581";
        }
    }

    /** MOS 8580 */
    public static class Mos8580 extends SidSoundInst {
        @Override
        protected SidDefs.ChipModel model() {
            return SidDefs.ChipModel.MOS8580;
        }

        @Override
        public String getName() {
            return "SID8580";
        }

        @Override
        public String getShortName() {
            return "8580";
        }
    }
}
