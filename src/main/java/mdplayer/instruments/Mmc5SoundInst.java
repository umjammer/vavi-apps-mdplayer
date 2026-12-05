/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import mdsound.np.chip.NesMmc5;


/**
 * Nintendo MMC5 on its own, nsfplay's emulation, its frame sequencer clocked from the 2A03's clock.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class Mmc5SoundInst extends NpSoundInst<NesMmc5> {

    @Override
    protected NesMmc5 newChip() {
        return new NesMmc5();
    }

    @Override
    protected void tick(NesMmc5 chip, int clocks) {
        chip.tickFrameSequence(clocks);
        chip.tick(clocks);
    }

    /** the chip renders a pulse at full volume about ±1200; furnace mixes it 30 dB louder */
    @Override
    protected int gainShift() {
        return 4;
    }

    @Override
    public String getName() {
        return "MMC5Sound";
    }

    @Override
    public String getShortName() {
        return "MMC5";
    }
}
