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
import mdplayer.driver.organya.OrganyaDriver;
import mdplayer.lib.organya.PlaybackEngine;
import mdplayer.lib.organya.RenderBuffer;
import vavi.sound.visualizer.fmdsp.LevelDataSource.Pan;


/**
 * Organya, which mixes its own wave tables and drum samples and registers no chip.
 * <p>
 * The 8 wave (melody) tracks take the FM rows, the 8 drum tracks the PCM rows. The state is the
 * player's DirectSound buffers: what is playing, at what rate, volume and pan. A wave track's pitch
 * is its buffer's rate over the points one cycle of its octave's wave has.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-02 nsano initial version <br>
 */
public class OrganyaReader implements FmDspChipReader {

    private static final int TRACKS = 8;

    /** an org note's volume runs 0..254 */
    private static final int VOLUME_MAX = 254;

    /** the lowest pan an org note gives, in hundredths of a decibel; past a third of it reads as hard */
    private static final int PAN_MAX = 2560;

    private Supplier<BaseDriver> driver;

    private final boolean[] fmActive = new boolean[1];
    private final boolean[] pcmActive = new boolean[1];
    private final int[] prevStrikes = new int[TRACKS * 2];

    @Override
    public String chipName() {
        return "ORG";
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
        fmActive[0] = false;
        pcmActive[0] = false;
        Arrays.fill(prevStrikes, 0);
    }

    @Override
    public Set<Group> groups() {
        return EnumSet.of(Group.FM, Group.PCM);
    }

    @Override
    public int priority() {
        return 45;
    }

    @Override
    public boolean ready() {
        return engine() != null;
    }

    private PlaybackEngine engine() {
        return driver != null && driver.get() instanceof OrganyaDriver d ? d.getEngine() : null;
    }

    private static int track(Group group, int ch) {
        return group == Group.PCM ? TRACKS + ch : ch;
    }

    private static boolean sounding(PlaybackEngine engine, int track) {
        if (track < TRACKS && engine.getKey(track) < 0) return false;
        RenderBuffer b = engine.getBuffer(track);
        return b != null && b.playing;
    }

    @Override
    public boolean active(Group group) {
        boolean[] active = group == Group.PCM ? pcmActive : fmActive;
        PlaybackEngine engine = engine();
        if (!active[0] && engine != null) {
            for (int ch = 0; ch < TRACKS && !active[0]; ch++) {
                active[0] = sounding(engine, track(group, ch));
            }
        }
        return active[0];
    }

    @Override
    public int channels(Group group) {
        return TRACKS;
    }

    private static Pan pan(int pan) {
        if (pan <= -PAN_MAX) return Pan.RIGHT;
        if (pan < -PAN_MAX / 3) return Pan.MID_RIGHT;
        if (pan >= PAN_MAX) return Pan.LEFT;
        if (pan > PAN_MAX / 3) return Pan.MID_LEFT;
        return Pan.CENTER;
    }

    @Override
    public void read(Group group, int ch, FmDspChannel out) {
        boolean drum = group == Group.PCM;
        out.name = drum ? "DRM" : "WAV";
        out.num = ch + 1;
        if (drum) out.pcmCh = ch + 1;

        PlaybackEngine engine = engine();
        if (engine == null || ch >= TRACKS) return;

        int track = track(group, ch);
        out.toneNum = engine.song.tracks[track].inst.inst;

        RenderBuffer b = engine.getBuffer(track);
        if (b == null) return;

        // a positive pan attenuates the left, i.e. the sound sits to the right
        out.pan = pan(-b.pan);

        boolean sounding = sounding(engine, track);
        int strikes = engine.getStrikes(track);
        out.sounding = sounding;
        out.keyOn = sounding && strikes != prevStrikes[track];
        prevStrikes[track] = strikes;

        // back from hundredths of a decibel to the note's 0..254
        out.volume = Math.max(0, b.volume / 8 + 255);
        out.amplitude = sounding ? Math.pow(10, b.volume / 2000.0) : 0;

        if (!sounding) {
            out.note = -1;
            return;
        }
        if (drum) {
            // a drum's key only sets the sample's rate, which says nothing about a pitch
            out.sampled = true;
            out.note = Math.max(engine.getDrumKey(ch), 0);
        } else {
            out.pitch(b.pitch());
        }
    }
}
