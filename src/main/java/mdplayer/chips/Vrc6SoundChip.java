/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.chips;

import mdplayer.instruments.Vrc6SoundInst;
import mdsound.Instrument;


/**
 * Konami VRC6, the NES expansion: two pulses and a sawtooth, played on its own (not as part of an NSF, see {@link NpNesChip}).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class Vrc6SoundChip extends ExtSoundChip {

    @Override
    @SuppressWarnings("unchecked")
    public Class<? extends Instrument>[] implementations() {
        return new Class[] {Vrc6SoundInst.class};
    }
}
