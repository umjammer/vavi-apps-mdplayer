/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.fmdsp;

import mdplayer.lib.fmp.fmplayer98.FmDriverFmp;


/**
 * A driver ported from 98fmplayer, which keeps its own {@code struct fmdriver_work}: the track
 * status 98fmplayer's fmdsp draws from, the MML's notes and lengths rather than what can be read
 * back from the chip. {@link FmDriverWorkReader} shows it in place of {@link Ym2608Reader}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public interface FmDriverWorkSource {

    /** the driver's work, null until the song is started */
    FmDriverFmp.Work fmDriverWork();
}
