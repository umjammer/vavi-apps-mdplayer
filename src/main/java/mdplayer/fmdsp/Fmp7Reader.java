/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.fmdsp;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Supplier;

import mdplayer.ChipRegister;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.fmp7.Fmp7Driver;
import mdplayer.lib.fmp7.Fmp7Work;
import vavi.sound.visualizer.fmdsp.LevelDataSource.Pan;
import vavi.sound.visualizer.fmdsp.TrackDetail;


/**
 * FMP7, which plays on an emulated PC and emulates no chip here.
 * <p>
 * Nothing goes past on its way out either - FMP7 synthesizes its own OPNA and hands the result
 * to a sound card - so there are no registers to read back. What there is instead is better:
 * FMP7 publishes what its driver is doing, part by part, as it does it, and that is the note the
 * MML asked for rather than a frequency worked back out of a divider. See {@link Fmp7Work}.
 * <p>
 * A part says which of the three kinds it is - FM, SSG, PCM - and those are the three row groups,
 * so the rows line up with the driver's own parts. Which sound source each one went to (an OPNA,
 * an OPM, the rhythm generator) is in the work too, and is what names the chip over the meters.
 * The analyzer bars are not this reader's business: FMP7's audio goes through mdplayer's mixer,
 * so they are measured off the sound itself.
 * <p>
 * The level meters are this reader's, and the work is a poor thing to drive them from as it is:
 * FMP7 hands its sound card a fifth of a second at a time and is not looked at in between, so
 * a reading stands for a whole window in which a part has typically been struck two or three
 * times, and its volume is a setting rather than a level. Shown as it came, every meter sat at
 * the part's volume and stepped on and off five times a second. So the meter is made here: the
 * volume sets a peak, on the meter's own decibel scale, each key-on strikes it - the ones a
 * window held spread out over it - and it falls away from there in real time.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-08-17 nsano initial version <br>
 */
public class Fmp7Reader implements FmDspChipReader {

    /** rows the visualizer has for each group */
    private static final int FM_ROWS = 9;
    private static final int SSG_ROWS = 3;
    private static final int PCM_ROWS = 9;

    /** FMP7's part volumes run 0 to here */
    private static final int VOLUME_MAX = 127;

    /**
     * What one step of volume is worth on the meter [dB]. The meter spans 48 dB, and spreading
     * the part volume over the whole of it is what keeps a v75 part from looking like a v127 one,
     * which linearly they nearly do: 0.59 is only 4.6 dB down, three segments out of thirty two.
     */
    private static final double DB_PER_STEP = 48.0 / VOLUME_MAX;

    /** how fast a held note's meter falls from its strike [dB/s] */
    private static final double DECAY_DB_PER_SECOND = 40;

    /** how far it falls while the key is held [dB] */
    private static final double SUSTAIN_DB = 15;

    /** the rate FMP7's sound - and so {@link Fmp7Work#atFrame} and this reader's clock - is counted in */
    private static final double FRAME_RATE = 48000;

    /** what a reading is taken to span until two of them have been seen [frames] */
    private static final long DEFAULT_WINDOW = (long) (FRAME_RATE / 5);

    /** meter index for the drums, after the rows */
    private static final int RHYTHM_METER = FM_ROWS + SSG_ROWS + PCM_ROWS;

    private Supplier<BaseDriver> driver;

    /** FMP7 part shown on each row of each group, -1 = none */
    private final int[] fmParts = new int[FM_ROWS];
    private final int[] ssgParts = new int[SSG_ROWS];
    private final int[] pcmParts = new int[PCM_ROWS];

    /** the key-on counter each row was last seen at, for the edge the display flashes on */
    private final int[] fmKeyOn = new int[FM_ROWS];
    private final int[] ssgKeyOn = new int[SSG_ROWS];
    private final int[] pcmKeyOn = new int[PCM_ROWS];

    private final boolean[] struck = new boolean[FM_ROWS + SSG_ROWS + PCM_ROWS];

    /**
     * Where the song was in the reading last seen [ms]; NaN = none yet. The readings are filed a
     * fiftieth of a second apart, but FMP7 moves on a whole window at a time, so most of them say
     * the same thing - the position moving is what tells a new window from a copy of the last.
     */
    private double lastPlayMillis = Double.NaN;

    /** how much sound one reading stands for [frames] */
    private long window = DEFAULT_WINDOW;

    /** per meter: key-ons a reading held that have still to be shown, and when the next one is */
    private final int[] pendingStrikes = new int[RHYTHM_METER + 1];
    private final long[] nextStrikeAt = new long[RHYTHM_METER + 1];
    private final long[] strikeSpacing = new long[RHYTHM_METER + 1];

    /** per meter: when it was last struck [frames], -1 never, and the level it was struck at */
    private final long[] struckAt = new long[RHYTHM_METER + 1];
    private final double[] peaks = new double[RHYTHM_METER + 1];

    /** per meter: what it shows, worked out by {@link #poll} */
    private final double[] levels = new double[RHYTHM_METER + 1];

    private boolean fmActive, ssgActive, pcmActive, rhythmActive;

    /** the key-on counter each rhythm part was last seen at; they share one meter, not rows */
    private final int[] rhythmKeyOn = new int[Fmp7Work.MAX_PART];

    /** a rhythm part was struck since the last snapshot, and how loud the loudest one is */
    private boolean rhythmStruck;
    private double rhythmVolume;

    @Override
    public String chipName() {
        Fmp7Work work = work();
        if (work == null) {
            return "FMP7";
        }
        // what the song is actually being played on, which FMP7 says part by part
        for (int p = 0; p < Fmp7Work.MAX_PART; p++) {
            if (work.mode(p) != Fmp7Work.MODE_NONE && work.device(p) == Fmp7Work.DEVICE_OPM) {
                return "OPM";
            }
        }
        return "OPNA";
    }

    @Override
    public void bind(ChipRegister chipRegister) {
    }

    @Override
    public void bind(Supplier<BaseDriver> driver) {
        this.driver = driver;
    }

    @Override
    public void reset() {
        Arrays.fill(fmParts, -1);
        Arrays.fill(ssgParts, -1);
        Arrays.fill(pcmParts, -1);
        Arrays.fill(fmKeyOn, -1);
        Arrays.fill(ssgKeyOn, -1);
        Arrays.fill(pcmKeyOn, -1);
        Arrays.fill(struck, false);
        Arrays.fill(rhythmKeyOn, -1);
        lastPlayMillis = Double.NaN;
        window = DEFAULT_WINDOW;
        Arrays.fill(pendingStrikes, 0);
        Arrays.fill(struckAt, -1);
        Arrays.fill(peaks, 0);
        Arrays.fill(levels, 0);
        fmActive = ssgActive = pcmActive = rhythmActive = false;
        rhythmStruck = false;
        rhythmVolume = 0;
    }

    /**
     * Where the listener has got to [frames]. Not the wall clock: the source is polled from the
     * audio thread as the sound is rendered, which happens in bursts well ahead of it being
     * heard, so it is the sound handed over that the meters have to keep time with.
     */
    private long now() {
        return driver != null && driver.get() instanceof Fmp7Driver d ? d.getRenderedFrames() : 0;
    }

    private Fmp7Work work() {
        return driver != null && driver.get() instanceof Fmp7Driver d ? d.getWork() : null;
    }

    @Override
    public Set<Group> groups() {
        return EnumSet.of(Group.FM, Group.SSG, Group.PCM, Group.RHYTHM);
    }

    @Override
    public int priority() {
        return 44;
    }

    @Override
    public boolean ready() {
        return work() != null;
    }

    /**
     * Puts the parts on the rows and works out which of them were struck since the last snapshot.
     * <p>
     * A part keeps the row it is first seen on: FMP7 numbers its parts within each kind and does
     * not move them, so the map is made once and then stands for the song. The key-on edge has
     * to be found here rather than in {@link #read}, which the source may call more than once.
     */
    @Override
    public void poll() {
        Fmp7Work work = work();
        if (work == null) {
            return;
        }
        long now = now();
        // the source polls many times for each window, and a key-on counter that has moved is
        // only news once; how far the song moved is how long the window it stands for is
        double playMillis = work.playMillis();
        boolean fresh = playMillis != lastPlayMillis;
        if (fresh) {
            if (playMillis > lastPlayMillis) {
                // bounded, so a stall or a seek does not spread the next notes over seconds
                long span = (long) ((playMillis - lastPlayMillis) * FRAME_RATE / 1000);
                window = Math.clamp(span, (long) (FRAME_RATE / 50), (long) (FRAME_RATE / 2));
            }
            lastPlayMillis = playMillis;
        }

        Arrays.fill(struck, false);
        rhythmStruck = false;
        rhythmVolume = 0;
        int rhythmStrikes = 0;
        double rhythmPeak = 0;

        for (int p = 0; p < Fmp7Work.MAX_PART; p++) {
            if (work.mode(p) == Fmp7Work.MODE_NONE) {
                continue;
            }
            if (work.device(p) == Fmp7Work.DEVICE_RHYTHM) {
                // the drums get the meter the visualizer keeps for them, not a row, the same way
                // an OPNA's rhythm generator does
                rhythmActive = true;
                int count = work.keyOn(p);
                if (fresh && rhythmKeyOn[p] >= 0) {
                    int hits = (count - rhythmKeyOn[p]) & 0xff;
                    if (hits > 0) {
                        // the drums are struck together, so the window holds as many strikes
                        // as the busiest drum, not the sum of them
                        rhythmStrikes = Math.max(rhythmStrikes, hits);
                        rhythmPeak = Math.max(rhythmPeak, peakOf(work.volume(p)));
                    }
                }
                rhythmKeyOn[p] = count;
                continue;
            }
            switch (work.mode(p)) {
                case Fmp7Work.MODE_FM -> place(work, p, fmParts, fmKeyOn, 0);
                case Fmp7Work.MODE_SSG -> place(work, p, ssgParts, ssgKeyOn, FM_ROWS);
                case Fmp7Work.MODE_PCM -> place(work, p, pcmParts, pcmKeyOn, FM_ROWS + SSG_ROWS);
                default -> { }
            }
        }

        if (rhythmStrikes > 0) {
            schedule(RHYTHM_METER, rhythmStrikes, rhythmPeak, now);
        }
        rhythmStruck = advance(RHYTHM_METER, now);
        // a drum is all attack: it is shown as struck and then left to the meter's release
        rhythmVolume = rhythmStruck ? peaks[RHYTHM_METER] : 0;

        for (int i = 0; i < RHYTHM_METER; i++) {
            if (advance(i, now)) {
                struck[i] = true;
            }
        }
        for (Group g : new Group[] {Group.FM, Group.SSG, Group.PCM}) {
            int[] rows = rowsOf(g);
            int base = strikeBase(g);
            for (int slot = 0; slot < rows.length; slot++) {
                levels[base + slot] = rows[slot] < 0 ? 0 : levelOf(base + slot, work, rows[slot], now);
            }
        }
    }

    /** the level a part at {@code volume} is struck at, 0 to 1 */
    private static double peakOf(int volume) {
        return Math.pow(10, -(VOLUME_MAX - Math.min(volume, VOLUME_MAX)) * DB_PER_STEP / 20);
    }

    /**
     * Notes that meter {@code m} was struck {@code hits} times in the window the newest reading
     * stands for. The first is shown now; the others are spread over the rest of the window,
     * which is when - give or take - they were heard.
     */
    private void schedule(int m, int hits, double peak, long now) {
        peaks[m] = peak;
        pendingStrikes[m] = hits;
        strikeSpacing[m] = window / hits;
        nextStrikeAt[m] = now;
    }

    /** strikes meter {@code m} if one of its key-ons is due; true if it was struck */
    private boolean advance(int m, long now) {
        if (pendingStrikes[m] <= 0 || now < nextStrikeAt[m]) {
            return false;
        }
        pendingStrikes[m]--;
        nextStrikeAt[m] = now + strikeSpacing[m];
        struckAt[m] = now;
        return true;
    }

    /**
     * What meter {@code m} shows now: the peak it was struck at, falling while the key is held.
     * A part the reading finds resting may still have been struck within the window - a short
     * note followed by a rest - and is shown for the stretch of the window that note had.
     */
    private double levelOf(int m, Fmp7Work work, int part, long now) {
        long since = now - struckAt[m];
        boolean held = sounding(work, part) || pendingStrikes[m] > 0 || since < strikeSpacing[m];
        if (!held || struckAt[m] < 0) {
            return 0;
        }
        if (sounding(work, part)) {
            peaks[m] = peakOf(work.volume(part)); // a volume change on a held note shows at once
        }
        double fall = Math.min(SUSTAIN_DB, DECAY_DB_PER_SECOND * since / FRAME_RATE);
        return peaks[m] * Math.pow(10, -fall / 20);
    }

    /**
     * Gives the part a row if it has not got one, and notes a key-on on the row it has.
     * <p>
     * A row is only given to a part that is actually sounding, and they are given out in the
     * order the parts first sound. A song may declare more parts of a kind than the visualizer
     * has rows - one here uses sixteen FM parts - and several of them may be there for a section
     * that has not arrived yet; handed out by part number instead, the rows would go to those
     * and the parts carrying the tune would have none.
     */
    private void place(Fmp7Work work, int part, int[] rows, int[] keyOn, int strikeBase) {
        int slot = -1;
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] == part) {
                slot = i;
                break;
            }
            if (rows[i] < 0) {
                if (!sounding(work, part)) {
                    return; // nothing to show yet; the row may be wanted by a part that has
                }
                rows[i] = part;
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return; // more parts of this kind than the visualizer has rows for
        }
        int count = work.keyOn(part);
        if (keyOn[slot] >= 0 && count != keyOn[slot]) {
            schedule(strikeBase + slot, (count - keyOn[slot]) & 0xff, peakOf(work.volume(part)), now());
        } else if (keyOn[slot] < 0 && sounding(work, part)) {
            // the first note the row is given; there was no count before it to have moved
            schedule(strikeBase + slot, 1, peakOf(work.volume(part)), now());
        }
        keyOn[slot] = count;
        if (sounding(work, part)) {
            switch (work.mode(part)) {
                case Fmp7Work.MODE_FM -> fmActive = true;
                case Fmp7Work.MODE_SSG -> ssgActive = true;
                case Fmp7Work.MODE_PCM -> pcmActive = true;
                default -> { }
            }
        }
    }

    private static boolean sounding(Fmp7Work work, int part) {
        return work.note(part) != Fmp7Work.REST && (work.state(part) & Fmp7Work.PART_PLAY) != 0;
    }

    @Override
    public boolean active(Group group) {
        return switch (group) {
            case FM -> fmActive;
            case SSG -> ssgActive;
            case PCM -> pcmActive;
            case RHYTHM -> rhythmActive;
        };
    }

    @Override
    public int channels(Group group) {
        return switch (group) {
            case FM -> FM_ROWS;
            case SSG -> SSG_ROWS;
            case PCM -> PCM_ROWS;
            case RHYTHM -> 1; // one drum meter, whatever the song hits
        };
    }

    private int[] rowsOf(Group group) {
        return switch (group) {
            case FM -> fmParts;
            case SSG -> ssgParts;
            case PCM -> pcmParts;
            case RHYTHM -> null;
        };
    }

    private int strikeBase(Group group) {
        return switch (group) {
            case FM -> 0;
            case SSG -> FM_ROWS;
            case PCM -> FM_ROWS + SSG_ROWS;
            case RHYTHM -> 0;
        };
    }

    @Override
    public void read(Group group, int slot, FmDspChannel out) {
        Fmp7Work work = work();
        if (group == Group.RHYTHM) {
            out.name = "RHY";
            out.keyOn = rhythmStruck;
            out.sounding = rhythmVolume > 0;
            out.amplitude = rhythmVolume;
            return;
        }
        int[] rows = rowsOf(group);
        if (work == null || rows == null || slot >= rows.length || rows[slot] < 0) {
            return;
        }
        int part = rows[slot];

        out.num = work.partNo(part); // the part number FMP7 itself uses
        out.name = nameOf(work.device(part));
        out.sounding = sounding(work, part);
        out.keyOn = struck[strikeBase(group) + slot];
        out.toneNum = work.tone(part);
        out.volume = work.volume(part);
        out.pan = panOf(work.pan(part));
        out.lfoPitch = work.vibrato(part);
        out.lfoVolume = work.tremolo(part);

        if (group == Group.SSG) {
            out.ssgTone = (work.state(part) & Fmp7Work.PART_TONE) != 0;
            out.ssgNoise = (work.state(part) & Fmp7Work.PART_NOISE) != 0;
            out.ssgNoiseFreq = work.noise(part);
        }

        // made here rather than by the source's own envelope, which would take the volume for a
        // level and hold it there - see the class comment
        out.measured = true;
        out.amplitude = levels[strikeBase(group) + slot];

        if (!out.sounding) {
            out.note = -1;
            return;
        }
        out.note = work.note(part);
        // the pitch is counted in sixty-fourths of a semitone and reads one semitone high; what
        // it sits away from the note it was asked to play is the bend and the vibrato in it
        double cents = ((double) work.freq(part) / Fmp7Work.SEMITONE - 1 - out.note) * 100;
        out.detune = (int) Math.round(Math.clamp(cents, -50, 50));
    }

    @Override
    public boolean masked(Group group, int slot) {
        Fmp7Work work = work();
        int[] rows = rowsOf(group);
        return work != null && rows != null && slot < rows.length && rows[slot] >= 0 && work.masked(rows[slot]);
    }

    /** the sound source the part goes to, short enough for the column it is shown in */
    private static String nameOf(int device) {
        return switch (device) {
            case Fmp7Work.DEVICE_OPNA -> "OPNA";
            case Fmp7Work.DEVICE_OPM -> "OPM";
            case Fmp7Work.DEVICE_SSG -> "SSG";
            case Fmp7Work.DEVICE_PCM -> "PCM";
            case Fmp7Work.DEVICE_ADPCM -> "ADPCM";
            case Fmp7Work.DEVICE_RHYTHM -> "RHY";
            default -> null;
        };
    }

    /** FMP7 pans the other way round from MIDI: 1 is hard right, 128 centre, 255 hard left */
    private static Pan panOf(int pan) {
        if (pan < 32) return Pan.RIGHT;
        if (pan < 112) return Pan.MID_RIGHT;
        if (pan <= 144) return Pan.CENTER;
        if (pan <= 224) return Pan.MID_LEFT;
        return Pan.LEFT;
    }

    /**
     * The right half, which for a part that is only ever described - never read back - is what
     * FMP7 last said about it.
     */
    @Override
    public boolean readDetail(Group group, int slot, TrackDetail out) {
        Fmp7Work work = work();
        int[] rows = rowsOf(group);
        if (work == null || rows == null || slot >= rows.length || rows[slot] < 0) {
            return false;
        }
        int part = rows[slot];
        int state = work.state(part);

        out.header = " PT TONE  VOL  PAN  KT   DT  ENV  LFO  GATE";
        out.text = " %2d  %3d  %3d  %3d %+3d %+4d  %3d %s %5d".formatted(
                work.partNo(part), work.tone(part), work.volume(part), work.pan(part),
                work.keyTranspose(part), work.detune(part), work.envNo(part),
                "%s%s%s%s".formatted(
                        (state & Fmp7Work.PART_LFO0) != 0 ? "1" : "-",
                        (state & Fmp7Work.PART_LFO0 << 1) != 0 ? "2" : "-",
                        (state & Fmp7Work.PART_LFO0 << 2) != 0 ? "3" : "-",
                        (state & Fmp7Work.PART_LFO0 << 3) != 0 ? "4" : "-"),
                work.noteCount(part));
        return true;
    }
}
