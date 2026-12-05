/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.chips;

import mdplayer.instruments.FurDirectSoundInst;
import mdsound.Instrument;


/**
 * The furnace's systems that have no VGM form, played by the engine itself.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class FurDirectSoundChip extends ExtSoundChip {

    @Override
    @SuppressWarnings("unchecked")
    public Class<? extends Instrument>[] implementations() {
        return new Class[] {FurDirectSoundInst.class};
    }
}
