/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.chips;

import mdplayer.instruments.N163SoundInst;
import mdsound.Instrument;


/**
 * Namco 163, the NES expansion: up to eight wavetable channels in 128 bytes of ram, played on its own (not as part of an NSF, see {@link NpNesChip}).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class N163SoundChip extends ExtSoundChip {

    @Override
    @SuppressWarnings("unchecked")
    public Class<? extends Instrument>[] implementations() {
        return new Class[] {N163SoundInst.class};
    }
}
