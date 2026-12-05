/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.fmdsp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import mdplayer.ChipRegister;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.fur.FurDriver;
import mdplayer.lib.fur.ChanDefs;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivSong;
import mdplayer.lib.fur.VgmExport.Timeline;
import vavi.sound.visualizer.fmdsp.LevelDataSource.Pan;


/**
 * A Furnace module, shown by its own channels rather than by the chips it plays on.
 * <p>
 * {@link FurDriver} plays a VGM the module was turned into, and while it does the chip readers
 * stand aside (see {@link DriverChannelsSource}): the tracker's channels are what the song is
 * written in, and a channel of a chip no reader knows still has its notes. What each channel did
 * on every tick was recorded as the VGM was made ({@link Timeline}), and this reads the tick
 * the driver is at.
 * <p>
 * The rows: FM channels (and OPL operator ones) take the FM rows, sampled ones the PCM rows, and
 * the rest - pulse, noise and wave channels - the three SSG rows, then whatever the FM and PCM
 * rows leave free. A channel that finds no row is not shown.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-03 nsano initial version <br>
 */
public class FurReader implements FmDspChipReader {

    /** the rows the source has for each group */
    private static final Map<Group, Integer> ROWS = new EnumMap<>(Map.of(Group.FM, 9, Group.SSG, 3, Group.PCM, 9));

    /** furnace's note 60 is C-0 */
    private static final int C0 = 60;

    private Supplier<BaseDriver> driver;

    /** the timeline {@link #layout} was made for */
    private Timeline laidOut;

    /** song channels shown on each group's rows, in row order */
    private final Map<Group, int[]> rows = new EnumMap<>(Group.class);

    /** the short names of the song channels */
    private String[] shortNames = new String[0];

    private final Map<Group, boolean[]> active = new EnumMap<>(Group.class);

    /** the tick read at the previous snapshot, for key ons that fell between two */
    private int prevTick = -1;
    private int tick = -1;

    public FurReader() {
        for (Group g : Group.values()) {
            rows.put(g, new int[0]);
            active.put(g, new boolean[1]);
        }
    }

    @Override
    public String chipName() {
        return "FUR";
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
        laidOut = null;
        prevTick = -1;
        tick = -1;
        active.values().forEach(a -> a[0] = false);
    }

    @Override
    public Set<Group> groups() {
        return EnumSet.of(Group.FM, Group.SSG, Group.PCM);
    }

    @Override
    public int priority() {
        return 40;
    }

    private FurDriver furDriver() {
        return driver != null && driver.get() instanceof FurDriver d ? d : null;
    }

    @Override
    public boolean ready() {
        FurDriver d = furDriver();
        return d != null && d.getTimeline() != null && d.getSong() != null;
    }

    /** which rows the song's channels take */
    private void layout(DivSong song, Timeline timeline) {
        List<Integer> fm = new ArrayList<>(), ssg = new ArrayList<>(), pcm = new ArrayList<>(), rest = new ArrayList<>();
        int chans = Math.min(song.chans, timeline.chans);
        shortNames = new String[chans];
        for (int i = 0; i < chans; i++) {
            ChanDefs.Def def = ChanDefs.get(song.sysOfChan[i], song.dispatchChanOfChan[i]);
            shortNames[i] = def.shortName();
            switch (def.type()) {
            case FM, OP -> fm.add(i);
            case PCM -> pcm.add(i);
            case TIMER -> {}
            default -> rest.add(i);
            }
        }
        for (int i : rest) {
            if (ssg.size() < ROWS.get(Group.SSG)) ssg.add(i);
            else if (fm.size() < ROWS.get(Group.FM)) fm.add(i);
            else if (pcm.size() < ROWS.get(Group.PCM)) pcm.add(i);
        }
        rows.put(Group.FM, fm.stream().limit(ROWS.get(Group.FM)).mapToInt(Integer::intValue).toArray());
        rows.put(Group.SSG, ssg.stream().mapToInt(Integer::intValue).toArray());
        rows.put(Group.PCM, pcm.stream().limit(ROWS.get(Group.PCM)).mapToInt(Integer::intValue).toArray());
        laidOut = timeline;
    }

    @Override
    public void poll() {
        FurDriver d = furDriver();
        if (d == null) return;
        Timeline timeline = d.getTimeline();
        DivSong song = d.getSong();
        if (timeline == null || song == null || timeline.size() == 0) return;
        if (laidOut != timeline) {
            layout(song, timeline);
            prevTick = -1;
        }
        prevTick = tick;
        tick = timeline.tickAt(d.getPosition());
        // a loop goes back, and nothing between then and now was played since
        if (prevTick > tick) prevTick = tick - 1;
    }

    /** whether the channel's key went on in the ticks since the previous snapshot */
    private boolean hit(Timeline timeline, int chan) {
        for (int t = Math.max(prevTick + 1, 0); t <= tick; t++) {
            if ((timeline.get(t, chan, 3) & 2) != 0) return true;
        }
        return false;
    }

    @Override
    public boolean active(Group group) {
        boolean[] a = active.get(group);
        FurDriver d = furDriver();
        if (!a[0] && d != null && laidOut != null && tick >= 0) {
            for (int chan : rows.get(group)) {
                if ((laidOut.get(tick, chan, 3) & 1) != 0 || hit(laidOut, chan)) {
                    a[0] = true;
                    break;
                }
            }
        }
        return a[0];
    }

    @Override
    public int channels(Group group) {
        int[] r = rows.get(group);
        return r != null ? r.length : 0;
    }

    private static Pan pan(int l, int r) {
        if (l == r) return Pan.CENTER;
        if (r == 0) return Pan.LEFT;
        if (l == 0) return Pan.RIGHT;
        return l > r ? Pan.MID_LEFT : Pan.MID_RIGHT;
    }

    @Override
    public void read(Group group, int ch, FmDspChannel out) {
        int[] r = rows.get(group);
        if (laidOut == null || tick < 0 || ch >= r.length) return;
        int chan = r[ch];
        Timeline t = laidOut;

        out.name = shortNames[chan];
        out.num = ch + 1;
        if (group == Group.PCM) out.pcmCh = ch + 1;

        int note = t.get(tick, chan, 0);
        int vol = t.get(tick, chan, 1);
        int volMax = Math.max(1, t.get(tick, chan, 2));
        int flags = t.get(tick, chan, 3);
        out.toneNum = Math.max(0, t.get(tick, chan, 6));
        out.pan = pan(t.get(tick, chan, 4), t.get(tick, chan, 5));
        out.volume = vol;

        boolean sounding = (flags & 1) != 0;
        out.sounding = sounding;
        out.keyOn = hit(t, chan);
        out.sampled = group == Group.PCM;
        if (!sounding || (note & DivEngine.NOTE_RAW_FLAG) != 0) {
            // a raw frequency has no note to show
            out.note = sounding ? 0 : -1;
            out.amplitude = sounding ? Math.min(1.0, vol / (double) volMax) : 0;
            return;
        }
        out.note = Math.max(0, note - C0);
        out.amplitude = Math.min(1.0, vol / (double) volMax);
    }
}
