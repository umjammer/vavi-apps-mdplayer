/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import java.util.Map;
import java.util.HashMap;

import mdsound.Instrument.BaseInstrument;
import mdsound.np.Device.SoundChip;
import vavi.util.compat.Tuple;


/**
 * A NES expansion chip of nsfplay's (mdsound's np package) played on its own, without the NSF
 * machine: clocked at the 2A03's rate and rendered a sample at a time.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public abstract class NpSoundInst<T extends SoundChip> extends BaseInstrument {

    private static final int MAX_CHIPS = 2;

    private final SoundChip[] chips = new SoundChip[MAX_CHIPS];

    /** @return the chip {@code chipId}, null before it starts */
    @SuppressWarnings("unchecked")
    protected T chip(int chipId) {
        return (T) chips[chipId];
    }

    private final double[] clockRest = new double[MAX_CHIPS];
    private final double[] clocksPerSample = new double[MAX_CHIPS];

    private final int[] b = new int[2];

    protected NpSoundInst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    protected abstract T newChip();

    /** how much louder than the chip's own output to mix it */
    protected int gainShift() {
        return 0;
    }

    @Override
    public void reset(int chipId) {
        if (chips[chipId] != null) chips[chipId].reset();
    }

    /** @param clock the 2A03's clock, which the chip runs at */
    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        assert chipId < MAX_CHIPS;
        T chip = newChip();
        chip.setClock(clock);
        chip.setRate(samplingRate);
        chip.reset();
        chips[chipId] = chip;
        clockRest[chipId] = 0;
        clocksPerSample[chipId] = clock / (double) samplingRate;
        return samplingRate;
    }

    @Override
    public void stop(int chipId) {
    }

    /** a {@code tick} of {@code clocks}, before the chip's own */
    protected void tick(T chip, int clocks) {
        chip.tick(clocks);
    }

    @Override
    public void update(int chipId, int[][] outputs, int samples) {
        T chip = chip(chipId);
        if (chip == null) return;
        int shift = gainShift();
        for (int i = 0; i < samples; i++) {
            clockRest[chipId] += clocksPerSample[chipId];
            int clocks = (int) clockRest[chipId];
            clockRest[chipId] -= clocks;
            tick(chip, clocks);
            chip.render(b);
            outputs[0][i] += b[0] << shift;
            outputs[1][i] += b[1] << shift;
        }
        visVolume[chipId][0][0] = outputs[0][0];
        visVolume[chipId][0][1] = outputs[1][0];
    }

    @Override
    public int read(int chipId, int adr) {
        return 0;
    }

    /** @param adr the address the chip is written at on the NES bus */
    @Override
    public int write(int chipId, int port, int adr, int data) {
        T chip = chip(chipId);
        if (chip != null) chip.write(adr, data, 0);
        return 0;
    }

    @Override
    public synchronized void setMuteMask(int chipId, long mask) {
        if (chips[chipId] != null) chips[chipId].setMask((int) mask);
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
            case "FAMILY" -> result.put(getName(), "NES expansion");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "nsfplay, Brad Smith and Mitsutaka Okazaki");
        }
        return result;
    }
}
