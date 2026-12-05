/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import libgme.spc.SpcDsp;
import mdsound.Instrument.BaseInstrument;
import vavi.util.compat.Tuple;


/**
 * The SNES S-DSP on its own, libgme's, with no SPC700: written register by register and its ram
 * loaded by data blocks.
 * <p>
 * Writes go through a queue the way furnace's own player feeds the DSP: one a DSP sample, some held
 * for more samples after them (a key off has to be seen before the key on that follows it). A write's
 * address carries that hold above the register, {@code (delay << 8) | register}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class SpcSoundInst extends BaseInstrument implements RamInstrument {

    private static final int MAX_CHIPS = 2;

    /** the DSP's sample rate */
    private static final int DSP_RATE = 32000;

    private static final class Chip {
        final SpcDsp dsp = new SpcDsp();
        final byte[] ram = new byte[65536];
        final byte[] out = new byte[4];
        final ArrayDeque<int[]> writes = new ArrayDeque<>();
        int delay;
        double step, pos;
        int prevL, prevR, curL, curR;

        Chip(int samplingRate) {
            dsp.init(ram, new byte[SpcDsp.register_count], 0);
            dsp.setVolume(1.0);
            step = DSP_RATE / (double) samplingRate;
            pos = 1;
        }

        /** one DSP sample, letting a queued write through first as furnace does */
        void next() {
            if (--delay <= 0) {
                delay = 0;
                int[] w = writes.poll();
                if (w != null) {
                    dsp.write(w[0], w[1]);
                    delay = w[2];
                }
            }
            dsp.setOutput(out);
            dsp.run(1);
            prevL = curL;
            prevR = curR;
            curL = (short) (((out[0] & 0xff) << 8) | (out[1] & 0xff));
            curR = (short) (((out[2] & 0xff) << 8) | (out[3] & 0xff));
        }
    }

    private final Chip[] chips = new Chip[MAX_CHIPS];

    public SpcSoundInst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    @Override
    public String getName() {
        return "S-DSP";
    }

    @Override
    public String getShortName() {
        return "SDSP";
    }

    @Override
    public void reset(int chipId) {
    }

    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        assert chipId < MAX_CHIPS;
        chips[chipId] = new Chip(samplingRate);
        return samplingRate;
    }

    @Override
    public void stop(int chipId) {
    }

    @Override
    public void update(int chipId, int[][] outputs, int samples) {
        Chip c = chips[chipId];
        if (c == null) return;
        for (int i = 0; i < samples; i++) {
            c.pos += c.step;
            while (c.pos >= 1) {
                c.next();
                c.pos -= 1;
            }
            outputs[0][i] += (int) (c.prevL + (c.curL - c.prevL) * c.pos);
            outputs[1][i] += (int) (c.prevR + (c.curR - c.prevR) * c.pos);
        }
        visVolume[chipId][0][0] = outputs[0][0];
        visVolume[chipId][0][1] = outputs[1][0];
    }

    @Override
    public int read(int chipId, int adr) {
        Chip c = chips[chipId];
        return c == null ? 0 : c.dsp.regs[adr & 0x7f] & 0xff;
    }

    /** @param adr {@code (delay << 8) | register}, the delay in DSP samples after this write */
    @Override
    public int write(int chipId, int port, int adr, int data) {
        Chip c = chips[chipId];
        if (c != null) c.writes.add(new int[] {adr & 0x7f, data & 0xff, (adr >> 8) & 0xff});
        return 0;
    }

    @Override
    public void writeRam(int chipId, int start, byte[] buf, int adr, int size) {
        Chip c = chips[chipId];
        if (c == null) return;
        for (int i = 0; i < size; i++) c.ram[(start + i) & 0xffff] = buf[adr + i];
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
            case "NAME" -> result.put(getName(), "S-DSP");
            case "FAMILY" -> result.put(getName(), "SNES");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "libgme, Shay Green");
        }
        return result;
    }
}
