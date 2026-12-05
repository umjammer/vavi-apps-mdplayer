/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import java.util.HashMap;
import java.util.Map;

import mdplayer.lib.su.SoundUnit;
import mdplayer.lib.vgm.VgmExt;
import mdsound.Instrument.BaseInstrument;
import vavi.util.compat.Tuple;


/**
 * tildearrow's Sound Unit ({@link SoundUnit}), written register by register as
 * {@link VgmExt#SOUND_UNIT} describes, its sample memory loaded by data blocks.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class SoundUnitSoundInst extends BaseInstrument implements RamInstrument {

    private static final int MAX_CHIPS = 2;

    private static final class Chip {
        final SoundUnit su = new SoundUnit();
        final int[] out = new int[2];
        double step, pos0;
        int prevL, prevR, curL, curR;

        Chip(int samplingRate, int clock) {
            step = clock / 4.0 / samplingRate;
            pos0 = 1;
        }

        void next() {
            su.nextSample(out);
            curL = out[0];
            curR = out[1];
        }

        void write(int adr, int data) {
            if (adr < 0x100) {
                su.write(adr, data);
            } else if (adr == VgmExt.SU_CONFIG) {
                su.setConfig((data & 1) != 0 ? 65536 : 8192, (data & 2) != 0);
            }
        }
    }

    private final Chip[] chips = new Chip[MAX_CHIPS];

    public SoundUnitSoundInst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    @Override
    public String getName() {
        return "Sound Unit";
    }

    @Override
    public String getShortName() {
        return "SU";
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
        // the chip runs ~7 times the output rate: average what falls in each output sample
        for (int i = 0; i < samples; i++) {
            c.pos0 += c.step;
            int sumL = 0, sumR = 0, n = 0;
            while (c.pos0 >= 1) {
                c.next();
                sumL += c.curL;
                sumR += c.curR;
                n++;
                c.pos0 -= 1;
            }
            if (n > 0) {
                c.prevL = sumL / n;
                c.prevR = sumR / n;
            }
            outputs[0][i] += c.prevL;
            outputs[1][i] += c.prevR;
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
        if (c != null) c.write(adr & 0xffff, data & 0xff);
        return 0;
    }

    @Override
    public void writeRam(int chipId, int start, byte[] buf, int adr, int size) {
        Chip c = chips[chipId];
        if (c == null) return;
        for (int i = 0; i < size; i++) c.su.pcm[(start + i) & 0xffff] = buf[adr + i];
    }

    /** a channel's last output, for a level meter */
    public int channelOutput(int chipId, int ch) {
        Chip c = chips[chipId];
        return c == null ? 0 : c.su.getSample(ch);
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
            case "NAME" -> result.put(getName(), "Sound Unit");
            case "FAMILY" -> result.put(getName(), "tildearrow");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "furnace su.cpp, tildearrow (MIT)");
        }
        return result;
    }
}
