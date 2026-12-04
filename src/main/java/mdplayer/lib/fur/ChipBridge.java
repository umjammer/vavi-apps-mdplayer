/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.lib.fur;

import java.util.function.Supplier;

import mdplayer.instruments.SidSoundInst;
import mdplayer.instruments.Vrc6SoundInst;
import mdsound.Instrument;
import mdsound.instrument.Ay8910Inst;
import mdsound.instrument.Ay8930Inst;
import mdsound.instrument.Sn76489Inst;
import mdsound.instrument.Ym2151Inst;
import mdsound.instrument.Ym2413Inst;


/**
 * Plays a system past VGM's two chips of a kind ({@link DirectRenderer}): its dispatch's register writes,
 * as the VGM would carry them, go to a chip of its own, the same core the player gives the VGM's first two.
 * <p>
 * the output is scaled to furnace's level of the chip ({@link #gain}), so that the renderer's mix (the
 * system's volume, post amp, master volume) applies as to an acquire()d chip.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public abstract class ChipBridge {

    protected final Instrument inst;
    /** the chip's sample rate */
    public final int rate;
    /** to furnace's level of the chip */
    protected final float gain;
    private final int[][] tmp = new int[2][];
    private final int[][] one = new int[2][1];

    protected ChipBridge(Instrument inst, int rate, float gain) {
        this.inst = inst;
        this.rate = rate;
        this.gain = gain;
    }

    /** a write of the dispatch's register dump */
    public abstract void write(int addr, int val);

    /** renders {@code len} stereo samples */
    public void acquire(short[][] buf, int off, int len) {
        if (len <= 0) return;
        if (tmp[0] == null || tmp[0].length < len) {
            tmp[0] = new int[len + 256];
            tmp[1] = new int[len + 256];
        }
        // a sample a call, as MDSound asks: some cores render one whatever the length
        for (int i = 0; i < len; i++) {
            one[0][0] = one[1][0] = 0;
            update(one, 1);
            buf[0][off + i] = (short) Math.clamp(Math.round(one[0][0] * gain), -32768, 32767);
            buf[1][off + i] = (short) Math.clamp(Math.round(one[1][0] * gain), -32768, 32767);
        }
    }

    protected void update(int[][] out, int len) {
        inst.update(0, out, len);
    }

    /** @return the bridge for a system, null when there is none */
    public static ChipBridge of(DivSystem sys, DivDispatch d) {
        int clock = d.chipClock;
        return switch (sys) {
            case SMS -> new Simple(new Sn76489Inst(), DirectRenderer.RATE, clock, 1f) {
                @Override public void write(int addr, int val) {
                    if (addr == 1) ((Sn76489Inst) inst).setPan(0, val); // GG stereo
                    else if (addr == 0) inst.write(0, 0, 0, val);
                }
            };
            case T6W28 -> new T6W28(clock);
            case AY8910 -> new Simple(new Ay8910Inst(), DirectRenderer.RATE, clock / 2, 1f) {
                @Override public void write(int addr, int val) {
                    if (addr < 0x10) inst.write(0, 0, addr, val);
                }
            };
            case AY8930 -> new Simple(new Ay8930Inst(), DirectRenderer.RATE, clock, 1f, false) {
                @Override public void write(int addr, int val) {
                    if (addr < 0x100) inst.write(0, 0, addr, val);
                }
            };
            case YM2151 -> new Opm(clock, false);
            case OPZ -> new Opm(clock, true);
            case OPLL -> new Simple(new Ym2413Inst(), DirectRenderer.RATE, clock, 1f) {
                @Override public void write(int addr, int val) {
                    if (addr < 0x100) inst.write(0, 0, addr, val);
                }
            };
            case VRC6 -> ext(Vrc6SoundInst::new, clock, 0.4f);
            case C64_6581 -> ext(SidSoundInst.Mos6581::new, clock, 1 / 40f); // SidSoundInst's gain of 16 undone, then -8 dB to furnace's level
            case C64_8580 -> ext(SidSoundInst.Mos8580::new, clock, 1 / 40f);
            default -> null;
        };
    }

    /** whether a system has a bridge */
    public static boolean supports(DivSystem sys) {
        return switch (sys) {
            case SMS, T6W28, AY8910, AY8930, YM2151, OPZ, OPLL, VRC6, C64_6581, C64_8580 -> true;
            default -> false;
        };
    }

    private static ChipBridge ext(Supplier<Instrument> s, int clock, float gain) {
        return new Simple(s.get(), DirectRenderer.RATE, clock, gain) {
            @Override public void write(int addr, int val) {
                if (addr < 0x10000) inst.write(0, 0, addr, val);
            }
        };
    }

    /** a chip started once, at a rate */
    private abstract static class Simple extends ChipBridge {
        Simple(Instrument inst, int rate, int clock, float gain, Object... option) {
            super(inst, start(inst, 0, rate, clock, option), gain);
        }
    }

    /** as MDSound starts a chip: start, reset, then init */
    private static int start(Instrument inst, int chipId, int rate, int clock, Object... option) {
        int r = inst.start(chipId, rate, clock, option);
        inst.reset(chipId);
        inst.init();
        return r > 0 ? r : rate;
    }

    /** an OPM, at its own rate (clock / 64), the OPZ's own registers left out as the VGM leaves them */
    private static final class Opm extends ChipBridge {
        private final boolean opz;
        private final VgmExport.OpzPan pan = new VgmExport.OpzPan();

        Opm(int clock, boolean opz) {
            this(new Ym2151Inst(), clock, opz);
        }

        private Opm(Instrument inst, int clock, boolean opz) {
            super(inst, start(inst, 0, clock / 64, clock), 1f);
            this.opz = opz;
        }

        @Override
        public void write(int addr, int val) {
            if (addr >= 0x100) return;
            if (!opz) {
                inst.write(0, 0, addr, val);
                return;
            }
            if (VgmExport.isOpzOnly(addr & 0xff, val)) return;
            pan.write(addr & 0xff, val, (a, v) -> inst.write(0, 0, a, v));
        }
    }

    /** two SN76489s paired as the NGP's (tone from the first, the second the right volumes) */
    private static final class T6W28 extends ChipBridge {
        private final int[][] t2 = new int[2][];

        T6W28(int clock) {
            this(new Sn76489Inst(), clock);
        }

        private T6W28(Instrument inst, int clock) {
            // the core pairs a chip started with bit 31 with the one started just before it
            super(inst, start(inst, 0, DirectRenderer.RATE, clock), 3.7f); // +11.4 dB to furnace's level
            start(inst, 1, DirectRenderer.RATE, clock | 0x8000_0000);
        }

        @Override
        public void write(int addr, int val) {
            inst.write(addr != 0 ? 1 : 0, 0, 0, val);
        }

        @Override
        protected void update(int[][] out, int len) {
            inst.update(0, out, len);
            if (t2[0] == null || t2[0].length < len) t2[0] = new int[len + 256];
            if (t2[1] == null || t2[1].length < len) t2[1] = new int[len + 256];
            java.util.Arrays.fill(t2[0], 0, len, 0);
            java.util.Arrays.fill(t2[1], 0, len, 0);
            inst.update(1, t2, len);
            for (int i = 0; i < len; i++) {
                out[0][i] += t2[0][i];
                out[1][i] += t2[1][i];
            }
        }
    }
}
