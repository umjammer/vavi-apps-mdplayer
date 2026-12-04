/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.chips;

import mdplayer.instruments.VeraSoundInst;
import mdsound.Instrument;


/**
 * The Commander X16 VERA, its PSG and PCM.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class VeraSoundChip extends ExtSoundChip {

    @Override
    @SuppressWarnings("unchecked")
    public Class<? extends Instrument>[] implementations() {
        return new Class[] {VeraSoundInst.class};
    }
}
