/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import mdplayer.lib.fur.DirectRenderer;
import mdplayer.lib.vgm.VgmExt;
import mdsound.Instrument.BaseInstrument;
import vavi.util.compat.Tuple;


/**
 * furnace's systems that have no VGM form, played by {@link DirectRenderer} as the VGM's
 * {@link VgmExt#FUR_DIRECT} writes tell which tick it is at.
 * <p>
 * the song is not in the VGM: the plugin hands it over by {@link #setSource} before the chips start.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class FurDirectSoundInst extends BaseInstrument {

    /**
     * what to play: a renderer of the song from its start, the ticks of the VGM, the tick its
     * loop starts at (-1: none) and the gain the VGM's header asks the player for, which the
     * renderer's own mix is not to get
     */
    public record Source(Supplier<DirectRenderer> renderer, int ticks, int loopTick, double vgmGain) {}

    private static volatile Source source;

    /** the song the next chip plays, set by the plugin */
    public static void setSource(Source s) {
        source = s;
    }

    private static final class Chip {
        final Source src;
        DirectRenderer r;
        /** the rendered samples not yet played */
        int[] qL = new int[8192], qR = new int[8192];
        int head, tail;
        final int[] tick = new int[3];
        double step, pos;
        int curL, curR;
        /** undoes the VGM header's volume modifier */
        final double gain;

        Chip(Source src, int samplingRate) {
            this.src = src;
            this.r = src.renderer().get();
            step = DirectRenderer.RATE / (double) samplingRate;
            gain = src.vgmGain() > 0 ? 1 / src.vgmGain() : 1;
        }

        /** the VGM's tick for the renderer's {@code k}th one: past the end, the loop again */
        int vgmTick(int k) {
            if (k < src.ticks() || src.loopTick() < 0 || src.ticks() <= src.loopTick()) return k;
            return src.loopTick() + (k - src.loopTick()) % (src.ticks() - src.loopTick());
        }

        int[][] room(int n) {
            if (head > 0 && tail + n > qL.length) { // compact
                System.arraycopy(qL, head, qL, 0, tail - head);
                System.arraycopy(qR, head, qR, 0, tail - head);
                tail -= head;
                head = 0;
            }
            if (tail + n > qL.length) {
                int size = Math.max(qL.length * 2, tail + n);
                qL = java.util.Arrays.copyOf(qL, size);
                qR = java.util.Arrays.copyOf(qR, size);
            }
            return new int[][] {new int[n], new int[n]};
        }

        /** the VGM is at tick {@code t}: render it */
        void onTick(int t) {
            if (vgmTick(r.ticks()) != t) { // a seek: run the song again from its start up to there
                r.quit();
                r = src.renderer().get();
                int[][][] scratch = {{new int[0], new int[0]}};
                while (r.ticks() < t) {
                    int got = r.tick(len -> {
                        if (scratch[0][0].length < len) scratch[0] = new int[][] {new int[len], new int[len]};
                        return scratch[0];
                    });
                    if (got == 0) break;
                }
                head = tail = 0;
            }
            if (tail - head > 4096) { // samples the player never took (it skipped ahead)
                head = tail = 0;
            }
            int[][][] got = new int[1][][];
            int n = r.tick(len -> got[0] = room(len));
            if (n > 0) {
                System.arraycopy(got[0][0], 0, qL, tail, n);
                System.arraycopy(got[0][1], 0, qR, tail, n);
                tail += n;
            }
        }

        void next() {
            if (head < tail) {
                curL = (int) (qL[head] * gain);
                curR = (int) (qR[head] * gain);
                head++;
            } else {
                curL = curR = 0;
            }
        }
    }

    private final Chip[] chips = new Chip[1];

    public FurDirectSoundInst() {
        visVolume = new int[][][] {{{0, 0}}};
    }

    @Override
    public String getName() {
        return "Furnace";
    }

    @Override
    public String getShortName() {
        return "FUR";
    }

    @Override
    public void reset(int chipId) {
    }

    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        if (chipId != 0 || source == null) return samplingRate;
        chips[0] = new Chip(source, samplingRate);
        return samplingRate;
    }

    @Override
    public void stop(int chipId) {
        if (chipId == 0 && chips[0] != null) {
            chips[0].r.quit();
            chips[0] = null;
        }
    }

    @Override
    public void update(int chipId, int[][] outputs, int samples) {
        Chip c = chipId == 0 ? chips[0] : null;
        if (c == null) return;
        for (int i = 0; i < samples; i++) {
            c.pos += c.step;
            while (c.pos >= 1) {
                c.next();
                c.pos -= 1;
            }
            outputs[0][i] += c.curL;
            outputs[1][i] += c.curR;
        }
        visVolume[0][0][0] = outputs[0][0];
        visVolume[0][0][1] = outputs[1][0];
    }

    @Override
    public int read(int chipId, int adr) {
        return 0;
    }

    @Override
    public int write(int chipId, int port, int adr, int data) {
        Chip c = chipId == 0 ? chips[0] : null;
        if (c == null) return 0;
        adr &= 0xffff;
        if (adr >= VgmExt.FUR_DIRECT_TICK && adr < VgmExt.FUR_DIRECT_TICK + 3) {
            c.tick[adr - VgmExt.FUR_DIRECT_TICK] = data & 0xff;
            if (adr == VgmExt.FUR_DIRECT_TICK + 2) {
                c.onTick(c.tick[0] | (c.tick[1] << 8) | (c.tick[2] << 16));
            }
        }
        return 0;
    }

    @Override
    public Tuple<Integer, Double> getRegulationVolume() {
        return new Tuple<>(0x100, 1d);
    }

    @Override
    public Map<String, Object> getView(int chipId, String key, Object... args) {
        Map<String, Object> result = new HashMap<>();
        switch (key) {
            case "volume" -> result.put(getName(), getMonoVolume(visVolume[0][0][0], visVolume[0][0][1], 0, 0));
            case "NAME" -> result.put(getName(), "Furnace");
            case "FAMILY" -> result.put(getName(), "Furnace");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "furnace, tildearrow and contributors (GPL 2+)");
        }
        return result;
    }
}
