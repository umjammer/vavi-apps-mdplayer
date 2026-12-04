/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import java.util.HashMap;
import java.util.Map;

import mdplayer.lib.vera.Vera;
import mdplayer.lib.vgm.VgmExt;
import mdsound.Instrument.BaseInstrument;
import vavi.util.compat.Tuple;


/**
 * The Commander X16's VERA ({@link Vera}), written register by register as {@link VgmExt#VERA}
 * describes, its samples loaded by data blocks.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class VeraSoundInst extends BaseInstrument implements RamInstrument {

    private static final int MAX_CHIPS = 2;

    private static final class Chip {
        final Vera vera = new Vera(3);
        final int[] out = new int[2];
        /** the latched {@link VgmExt#VERA_FEED_SAMPLE} and {@link VgmExt#VERA_FEED_POS} bytes */
        final byte[] sample = new byte[16], pos = new byte[3];
        double step, pos0;
        int prevL, prevR, curL, curR;

        Chip(int samplingRate, int clock) {
            step = clock / 512.0 / samplingRate;
            pos0 = 1;
        }

        void next() {
            vera.generate(out);
            prevL = curL;
            prevR = curR;
            curL = out[0];
            curR = out[1];
        }

        int sampleField(int i) {
            return (sample[i * 4] & 0xff) | (sample[i * 4 + 1] & 0xff) << 8 | (sample[i * 4 + 2] & 0xff) << 16 | (sample[i * 4 + 3] & 0xff) << 24;
        }

        void write(int adr, int data) {
            if (adr < 0x40) {
                vera.writePsg(adr, data);
            } else if (adr == 0x40) {
                vera.writeCtrl(data);
            } else if (adr == 0x41) {
                vera.writeRate(data);
            } else if (adr == 0x42) {
                vera.writeFifo(data);
            } else if (adr == VgmExt.VERA_CHIP_TYPE) {
                vera.setChipType(data);
            } else if (adr == VgmExt.VERA_FEED_PAN) {
                vera.setFeedPan(data);
            } else if (adr >= VgmExt.VERA_FEED_POS && adr < VgmExt.VERA_FEED_POS + 3) {
                pos[adr - VgmExt.VERA_FEED_POS] = (byte) data;
                if (adr == VgmExt.VERA_FEED_POS + 2) {
                    vera.setFeedPos((pos[0] & 0xff) | (pos[1] & 0xff) << 8 | (pos[2] & 0xff) << 16);
                }
            } else if (adr >= VgmExt.VERA_FEED_SAMPLE && adr < VgmExt.VERA_FEED_SAMPLE + 16) {
                sample[adr - VgmExt.VERA_FEED_SAMPLE] = (byte) data;
            } else if (adr == VgmExt.VERA_FEED_CTRL) {
                if ((data & 0x80) != 0) {
                    vera.stopFeed();
                } else {
                    vera.startFeed(sampleField(0), sampleField(1), sampleField(2), sampleField(3), (data & 2) != 0, (data & 1) != 0);
                }
            }
        }
    }

    private final Chip[] chips = new Chip[MAX_CHIPS];

    public VeraSoundInst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    @Override
    public String getName() {
        return "VERA";
    }

    @Override
    public String getShortName() {
        return "VERA";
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
            c.pos0 += c.step;
            while (c.pos0 >= 1) {
                c.next();
                c.pos0 -= 1;
            }
            outputs[0][i] += (int) (c.prevL + (c.curL - c.prevL) * c.pos0);
            outputs[1][i] += (int) (c.prevR + (c.curR - c.prevR) * c.pos0);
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
        if (c.vera.ram.length < start + size) {
            c.vera.ram = java.util.Arrays.copyOf(c.vera.ram, start + size);
        }
        System.arraycopy(buf, adr, c.vera.ram, start, size);
    }

    /** a channel's last output (16 the pcm), for a level meter */
    public int channelOutput(int chipId, int ch) {
        Chip c = chips[chipId];
        return c == null ? 0 : c.vera.channelOutput(ch);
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
            case "NAME" -> result.put(getName(), "VERA");
            case "FAMILY" -> result.put(getName(), "Commander X16");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "x16-emulator, Frank van den Hoef (BSD 2-clause)");
        }
        return result;
    }
}
