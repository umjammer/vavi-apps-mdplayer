/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import mdplayer.lib.amiga.AmigaAudio;
import mdplayer.lib.amiga.Paula;
import mdplayer.lib.vgm.VgmExt;
import mdsound.Instrument.BaseInstrument;
import vavi.util.compat.Tuple;


/**
 * The Amiga's Paula (AmiJa's, {@link Paula}) on its own bus ({@link AmigaAudio}), written register by
 * register as {@link VgmExt#AMIGA} describes, its chip ram loaded by data blocks.
 * <p>
 * The registers go through a queue as in furnace's Amiga: one a colour clock, and after a DMACON
 * write that switches channels off, nothing for 6144 colour clocks, so the channel has stopped before
 * it is started again. The pseudo registers of the next block are held until Paula has taken the
 * channel's start ({@link Paula#setReloadListener}). The output is furnace's too: the channels 0 and 3
 * left, 1 and 2 right, mixed by the stereo separation, and its two-pole filter of the model and the LED.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class PaulaSoundInst extends BaseInstrument implements RamInstrument {

    private static final int MAX_CHIPS = 2;

    /** colour clocks furnace holds the queue after a DMACON write that clears */
    private static final int DMA_OFF_DELAY = 6144;

    /** a full-scale byte at volume 64, as furnace's output is */
    private static final float SCALE = 128 * 64;

    private static final class Chip {
        final AmigaAudio bus;
        final Paula paula;
        final ArrayDeque<int[]> writes = new ArrayDeque<>();
        int delay;
        int latch;
        final int[][] next = new int[4][3];
        final boolean[] nextArmed = new boolean[4];
        boolean filterOn;
        int model;
        int sep1 = 127, sep2 = 127;
        final int rate;
        final double mcPerSample;
        double sampleAt;
        int filtConst = -1;
        final int[][] filter = new int[2][2];
        /** the DC blocker: Paula holds its last sample when a channel stops, the output's capacitor lets it go */
        final double[] dcX = new double[2], dcY = new double[2];
        final double dcR;

        Chip(int clock, int rate) {
            bus = new AmigaAudio(clock > 3_560_000);
            paula = bus.paula();
            paula.setReloadListener(this::reloaded);
            this.rate = rate;
            mcPerSample = 2.0 * clock / rate;
            dcR = 1 - 2 * Math.PI * 10 / rate; // 10 Hz, as for the SID
            updateFilter();
        }

        /** Paula has loaded channel {@code ch}'s pointer: the next block may be written now */
        private void reloaded(int ch) {
            if (!nextArmed[ch]) return;
            nextArmed[ch] = false;
            bus.write(0xa0 + ch * 16, next[ch][0]);
            bus.write(0xa2 + ch * 16, next[ch][1]);
            bus.write(0xa4 + ch * 16, next[ch][2]);
        }

        void apply(int reg, int value) {
            if (reg >= 0x310 && reg < 0x350) {
                int ch = (reg - 0x310) >> 4;
                int i = (reg & 0xf) >> 1;
                if (i > 2) return;
                next[ch][i] = value;
                if (i == 2) nextArmed[ch] = true;
                return;
            }
            switch (reg) {
                case 0x300 -> {
                    filterOn = (value & 1) != 0;
                    updateFilter();
                }
                case 0x302 -> {
                    model = value;
                    updateFilter();
                }
                case 0x304 -> {
                    sep1 = (value & 127) + 127;
                    sep2 = 127 - (value & 127);
                }
                default -> {
                    if (reg == 0x96 && (value & 0x8000) == 0) delay = DMA_OFF_DELAY;
                    bus.write(reg, value);
                }
            }
        }

        /** furnace's postProcess() */
        private void updateFilter() {
            double filtFreq = 100000.0;
            if (filterOn) {
                filtFreq = model != 0 ? 12000.0 : 8000.0;
            } else if (model == 0) {
                filtFreq = 18000.0;
            }
            filtConst = filtFreq >= rate / 2.0 ? -1 : (int) (Math.sin(Math.PI * filtFreq / (rate * 2.0)) * 4096.0);
        }

        /** runs the bus to master cycle {@code mc}, letting the queued writes through */
        void runTo(double mc) {
            while (paula.now() < mc) {
                int cck = (int) Math.ceil((mc - paula.now()) / 2);
                if (delay > 0) {
                    int n = Math.min(cck, delay);
                    bus.run(n);
                    delay -= n;
                } else if (!writes.isEmpty()) {
                    int[] w = writes.poll();
                    apply(w[0], w[1]);
                    bus.run(1);
                } else {
                    bus.run(cck);
                }
            }
        }

        int dcBlock(int side, int in) {
            double y = in - dcX[side] + dcR * dcY[side];
            dcX[side] = in;
            dcY[side] = y;
            return (int) y;
        }

        int filter(int side, int in) {
            if (filtConst < 0) return in;
            int[] f = filter[side];
            f[0] += (filtConst * (in - f[0])) >> 12;
            f[1] += (filtConst * (f[0] - f[1])) >> 12;
            return f[1];
        }
    }

    private final Chip[] chips = new Chip[MAX_CHIPS];

    public PaulaSoundInst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    @Override
    public String getName() {
        return "Paula";
    }

    @Override
    public String getShortName() {
        return "PAULA";
    }

    @Override
    public void reset(int chipId) {
    }

    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        assert chipId < MAX_CHIPS;
        chips[chipId] = new Chip(clock & 0x3fffffff, samplingRate);
        return samplingRate;
    }

    @Override
    public void stop(int chipId) {
    }

    @Override
    public void update(int chipId, int[][] outputs, int samples) {
        Chip c = chips[chipId];
        if (c == null) return;
        Paula p = c.paula;
        for (int i = 0; i < samples; i++) {
            c.sampleAt += c.mcPerSample;
            c.runTo(c.sampleAt);
            double lag = p.now() - c.sampleAt;
            int a = (int) ((p.output(0, c.rate, lag) + p.output(3, c.rate, lag)) * SCALE);
            int b = (int) ((p.output(1, c.rate, lag) + p.output(2, c.rate, lag)) * SCALE);
            int l = c.filter(0, (a * c.sep1 + b * c.sep2) >> 7);
            int r = c.filter(1, (a * c.sep2 + b * c.sep1) >> 7);
            outputs[0][i] += c.dcBlock(0, l);
            outputs[1][i] += c.dcBlock(1, r);
        }
        visVolume[chipId][0][0] = outputs[0][0];
        visVolume[chipId][0][1] = outputs[1][0];
    }

    @Override
    public int read(int chipId, int adr) {
        return 0;
    }

    /**
     * @param adr a custom register, an odd one sets the high byte of the next even write, or a pseudo
     *            register, see {@link VgmExt#AMIGA}
     */
    @Override
    public int write(int chipId, int port, int adr, int data) {
        Chip c = chips[chipId];
        if (c == null) return 0;
        if ((adr & 1) != 0) {
            c.latch = data & 0xff;
        } else {
            c.writes.add(new int[] {adr & 0xfffe, (c.latch << 8) | (data & 0xff)});
        }
        return 0;
    }

    @Override
    public void writeRam(int chipId, int start, byte[] buf, int adr, int size) {
        Chip c = chips[chipId];
        if (c == null) return;
        byte[] ram = c.bus.chipRam();
        for (int i = 0; i < size; i++) ram[(start + i) & (AmigaAudio.RAM_SIZE - 1)] = buf[adr + i];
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
            case "NAME" -> result.put(getName(), "Paula");
            case "FAMILY" -> result.put(getName(), "Amiga");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "AmiJa, zolfrik");
        }
        return result;
    }
}
