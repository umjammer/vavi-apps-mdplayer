/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.fmdsp;

import mdplayer.lib.fmp.fmplayer98.FmDriverFmp;
import mdplayer.lib.fmp.fmplayer98.FmDriverFmp.TrackStatus;
import mdplayer.lib.fmp.fmplayer98.FmDriverFmp.Work;

import static mdplayer.lib.fmp.fmplayer98.FmDriverFmp.FMDRIVER_TRACK_ADPCM;
import static mdplayer.lib.fmp.fmplayer98.FmDriverFmp.FMDRIVER_TRACK_FM_1;
import static mdplayer.lib.fmp.fmplayer98.FmDriverFmp.FMDRIVER_TRACK_FM_3_EX_1;
import static mdplayer.lib.fmp.fmplayer98.FmDriverFmp.FMDRIVER_TRACK_FM_4;
import static mdplayer.lib.fmp.fmplayer98.FmDriverFmp.FMDRIVER_TRACK_SSG_1;


/**
 * The OPNA of a driver that keeps 98fmplayer's track status, see {@link FmDriverWorkSource}.
 * <p>
 * Everything the chip can answer - the level meters, the pans, the key edges, the operators on
 * the right half - is read off the chip as {@link Ym2608Reader} does it. What the driver knows
 * better is laid over that: the key the MML asked for, the tone and volume as the MML counts
 * them, the driver's software LFOs behind "M:", and the note length bar in the driver's own
 * ticks. It takes the screen from {@link Ym2608Reader} by priority, and that one stands aside for
 * as long as such a driver plays.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public class FmDriverWorkReader extends Ym2608Reader {

    /** the FM rows, FM 1-6 then the ch3 extension rows, as 98fmplayer numbers its tracks */
    private static final int[] FM_TRACKS = {
            FMDRIVER_TRACK_FM_1, FMDRIVER_TRACK_FM_1 + 1, FMDRIVER_TRACK_FM_1 + 2,
            FMDRIVER_TRACK_FM_4, FMDRIVER_TRACK_FM_4 + 1, FMDRIVER_TRACK_FM_4 + 2,
            FMDRIVER_TRACK_FM_3_EX_1, FMDRIVER_TRACK_FM_3_EX_1 + 1, FMDRIVER_TRACK_FM_3_EX_1 + 2,
    };

    /** the driver's work, null while the driver playing keeps none */
    private Work work() {
        return driver != null && driver.get() instanceof FmDriverWorkSource s ? s.fmDriverWork() : null;
    }

    @Override public int priority() { return 9; }

    @Override
    public boolean ready() {
        return work() != null && super.ready();
    }

    @Override
    protected boolean standsAside() {
        return false;
    }

    /** the extension rows as soon as the song plays a part on them, not only once ch3 is switched */
    @Override
    public int channels(Group group) {
        int channels = super.channels(group);
        Work work = work();
        if (group == Group.FM && channels < FM_TRACKS.length && work != null) {
            for (int i = 0; i < 3; i++) {
                if (work.track_status[FMDRIVER_TRACK_FM_3_EX_1 + i].playing) return FM_TRACKS.length;
            }
        }
        return channels;
    }

    @Override
    public void read(Group group, int ch, FmDspChannel out) {
        super.read(group, ch, out);

        Work work = work();
        if (work == null) return;
        int t = switch (group) {
            case FM -> ch < FM_TRACKS.length ? FM_TRACKS[ch] : -1;
            case SSG -> ch < 3 ? FMDRIVER_TRACK_SSG_1 + ch : -1;
            case PCM -> ch == 0 ? FMDRIVER_TRACK_ADPCM : -1;
            default -> -1;
        };
        if (t < 0) return;
        TrackStatus track = work.track_status[t];
        if (!track.playing) return;

        out.toneNum = track.tonenum;
        out.volume = track.volume;
        out.status = new String(track.status, 0, 8);
        out.ticks = track.ticks;
        out.ticksLeft = track.ticks_left;
        out.gate = track.gate;
        out.mmlNote = noteOf(track.key);
        if (track.info == FmDriverFmp.FMDRIVER_TRACK_INFO_FM3EX) {
            for (int s = 0; s < 4; s++) out.fmSlotMask[s] = track.fmslotmask[s];
        }
    }

    /** 98fmplayer's key, octave in the high nibble, as semitones above C0; -1 for its rest */
    static int noteOf(int key) {
        if (key == 0xff) return -1;
        return (key >> 4) * 12 + (key & 0x0f);
    }
}
