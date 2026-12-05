/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import mdplayer.lib.esfm.Esfm;
import mdplayer.lib.vgm.VgmExt;
import mdsound.Instrument.BaseInstrument;
import vavi.util.compat.Tuple;


/**
 * The ESS ESFM (ESFMu's, {@link Esfm}), written register by register as {@link VgmExt#ESFM}
 * describes.
 * <p>
 * Writes go through a queue as in furnace: one a chip sample. Furnace's hard reset counts on it,
 * filling the time a released envelope needs with dummy writes.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class EsfmSoundInst extends BaseInstrument {

    private static final int MAX_CHIPS = 2;

    private static final class Chip {
        final Esfm esfm = new Esfm(Esfm.REV_ES1868);
        final ArrayDeque<int[]> writes = new ArrayDeque<>();
        final int[] out = new int[2];
        double step, pos;
        int prevL, prevR, curL, curR;

        Chip(int samplingRate, int clock) {
            step = clock / 288.0 / samplingRate;
            pos = 1;
        }

        /** one chip sample, letting a queued write through first as furnace does */
        void next() {
            int[] w = writes.poll();
            if (w != null) {
                if (w[0] == VgmExt.ESFM_REVISION) {
                    esfm.setRevision(w[1]);
                } else {
                    esfm.writeRegBuffered(w[0], w[1]);
                }
            }
            esfm.generate(out);
            prevL = curL;
            prevR = curR;
            curL = out[0];
            curR = out[1];
        }
    }

    private final Chip[] chips = new Chip[MAX_CHIPS];

    public EsfmSoundInst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    @Override
    public String getName() {
        return "ESFM";
    }

    @Override
    public String getShortName() {
        return "ESFM";
    }

    @Override
    public void reset(int chipId) {
    }

    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        assert chipId < MAX_CHIPS;
        chips[chipId] = new Chip(samplingRate, clock & 0x3fff_ffff);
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
        return 0;
    }

    @Override
    public int write(int chipId, int port, int adr, int data) {
        Chip c = chips[chipId];
        if (c != null) c.writes.add(new int[] {adr & 0xffff, data & 0xff});
        return 0;
    }

    /** a channel's last output, for a level meter */
    public int channelOutput(int chipId, int ch) {
        Chip c = chips[chipId];
        return c == null ? 0 : c.esfm.channelOutput(ch);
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
            case "NAME" -> result.put(getName(), "ESFM");
            case "FAMILY" -> result.put(getName(), "ESS");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "ESFMu, Kagamiin~ (LGPL 2.1+)");
        }
        return result;
    }
}
