/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import mdsound.np.chip.NesVrc6;


/**
 * Konami VRC6 on its own, nsfplay's emulation.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class Vrc6SoundInst extends NpSoundInst<NesVrc6> {

    @Override
    protected NesVrc6 newChip() {
        return new NesVrc6();
    }

    /** the chip renders a pulse at full volume about ±1200; furnace mixes it 30 dB louder */
    @Override
    protected int gainShift() {
        return 4;
    }

    @Override
    public String getName() {
        return "VRC6Sound";
    }

    @Override
    public String getShortName() {
        return "VRC6";
    }
}
