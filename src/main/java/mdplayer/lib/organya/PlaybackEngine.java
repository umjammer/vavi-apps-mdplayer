/*
 * Organism, an Organya to wave audio conversion program.
 *
 * Copyright (c) Luna Catkins
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package mdplayer.lib.organya;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import mdplayer.lib.organya.Song.Note;

import static mdplayer.lib.organya.Song.NONE;


/**
 * Plays an Organya song the way Org Maker does on DirectSound.
 * <p>
 * Every wave track owns 16 buffers: one per octave, and each of those twice
 * over, so a new note can start in a fresh buffer while the old one is let
 * go of ("swap"). Buffer index = swap(0/64) + octave * 8 + track; the 8 drum
 * tracks own one buffer each at 128..135.
 * <p>
 * Unlike organism, which renders a fixed number of loops to a file, this
 * plays on forever and counts the loops in {@link #loops}.
 *
 * @author Luna Catkins (original rust playback.rs, stuff.rs)
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano) java port
 * @version 0.00 2026-12-02 nsano port from organism 0.5.0 <br>
 */
public class PlaybackEngine {

    static final int[] FRQ_TBL = {261, 278, 294, 311, 329, 349, 371, 391, 414, 440, 466, 494};

    static final int[] PAN_TBL = {0, 43, 86, 129, 172, 215, 256, 297, 340, 383, 426, 469, 512};

    static final int[] OCT_TBL = {32, 64, 64, 128, 128, 128, 128, 128};

    /** the highest key a wave track can play, o7 b */
    public static final int MAX_KEY = 8 * 12 - 1;

    /** a key of 255 is "not playing" */
    private static final int NO_KEY = 255;

    static int orgKeyToFreq(int key, int fineTune) {
        int oct = key / 12;
        int pitch = key % 12;
        float freq = FRQ_TBL[pitch];
        float octScale = OCT_TBL[oct];
        return (int) (freq * octScale) + ((short) fineTune - 1000);
    }

    static int orgKeyToDrumFreq(int key) {
        return key * 800 + 100;
    }

    static int orgPanToPan(int pan) {
        return (PAN_TBL[Math.min(pan, PAN_TBL.length - 1)] - 256) * 10;
    }

    static int orgVolToVol(int vol) {
        return (vol - 255) * 8;
    }

    public final Song song;
    /** per track, true keeps the track silent */
    public final boolean[] mute = new boolean[16];
    private final int[] lengths = new int[8];
    private final int[] swaps = new int[8];
    /** the key each wave track is holding, 255 for none */
    private final int[] keys = new int[8];
    /** the key each drum track last struck */
    private final int[] drumKeys = new int[8];
    /** counts each track's key-ons, so a visualizer sees a note struck again on the same key */
    private final int[] strikes = new int[16];
    /** null for a drum the bank does not have */
    private final RenderBuffer[] trackBuffers = new RenderBuffer[136];
    /** first note at each position, per track */
    private final Map<Integer, Note>[] noteAt;

    private final int sampleRate;
    private int playPos;
    private int framesThisTick;
    private final int framesPerTick;
    private long framesDone;
    /** how many times the song wrapped from its loop end to its loop start */
    public int loops;

    private final short[] frame = new short[2];

    @SuppressWarnings("unchecked")
    public PlaybackEngine(Song song, SoundBank samples, int sampleRate) {
        this.song = song;
        this.sampleRate = sampleRate;

        for (int i = 0; i < 8; i++) {
            int soundIndex = Math.min(song.tracks[i].inst.inst, 99);
            RenderBuffer rbuf = RenderBuffer.ofOrganya(samples.getWave(soundIndex));
            // octave
            for (int j = 0; j < 8; j++) {
                // swap
                for (int k : new int[] {0, 64}) {
                    trackBuffers[i + (j * 8) + k] = rbuf.copy();
                }
            }
        }

        for (int i = 8; i < 16; i++) {
            int inst = song.tracks[i].inst.inst;
            // org-03 files can name drums beyond the bank's 12
            trackBuffers[120 + i] = inst < samples.samples.size() ? RenderBuffer.of(samples.samples.get(inst)) : null;
        }

        noteAt = new Map[16];
        for (int i = 0; i < 16; i++) {
            noteAt[i] = new HashMap<>();
            for (Note note : song.tracks[i].notes) {
                noteAt[i].putIfAbsent(note.pos, note);
            }
        }

        framesPerTick = (int) ((sampleRate / 1000.0f) * song.wait);

        Arrays.fill(keys, NO_KEY);
        Arrays.fill(drumKeys, NO_KEY);
    }

    public int getSampleRate() {
        return sampleRate;
    }

    public int getFramesPerTick() {
        return framesPerTick;
    }

    /** the intro and one pass of the loop */
    public long getIntroFrames() {
        return (long) framesPerTick * song.loopStart;
    }

    public long getLoopFrames() {
        return (long) framesPerTick * (song.loopEnd - song.loopStart);
    }

    public int getPosition() {
        return playPos;
    }

    public void setPosition(int position) {
        this.playPos = position;
    }

    public long getFramesDone() {
        return framesDone;
    }

    // ---- for a visualizer

    /** the key a wave track is holding, -1 for none */
    public int getKey(int track) {
        return keys[track] == NO_KEY ? -1 : keys[track];
    }

    /** the buffer a wave track is sounding, or the one a drum track strikes */
    public RenderBuffer getBuffer(int track) {
        if (track >= 8) return trackBuffers[120 + track];
        if (keys[track] == NO_KEY) return null;
        return trackBuffers[getActiveBufferForTrack(track)];
    }

    /** the key a drum track (0..7) last struck, -1 for none */
    public int getDrumKey(int drum) {
        return drumKeys[drum] == NO_KEY ? -1 : drumKeys[drum];
    }

    /** how many notes the track (0..15) has started so far */
    public int getStrikes(int track) {
        return strikes[track];
    }

    // ----

    private int getActiveBufferForTrack(int track) {
        return (keys[track] / 12) * 8 + track + swaps[track];
    }

    private boolean trackIsPlaying(int track) {
        return keys[track] != NO_KEY;
    }

    private void trackKillNote(int track) {
        int j = getActiveBufferForTrack(track);
        if (song.tracks[track].inst.pipi == 0) {
            trackBuffers[j].looping = false;
        }
    }

    private void trackPlayNote(int track) {
        int j = getActiveBufferForTrack(track);
        trackBuffers[j].playing = true;
        trackBuffers[j].looping = true;
    }

    private void updatePlayState() {
        // for every wave track...
        for (int track = 0; track < 8; track++) {
            if (mute[track]) continue;

            // do we have a note for the current x pos?
            Note note = noteAt[track].get(playPos);
            if (note != null) {
                int fineTune = song.tracks[track].inst.freq;

                // new note (a key of 255 is a dummy value for volume/pan adjustments)
                if (note.key != NONE) {
                    int key = Math.min(note.key, MAX_KEY);
                    if (trackIsPlaying(track)) {
                        trackKillNote(track);

                        int oct = (keys[track] / 12) * 12;
                        int freq = orgKeyToFreq(key % 12 + oct, fineTune);
                        trackBuffers[getActiveBufferForTrack(track)].setFrequency(freq);

                        swaps[track] ^= 64;
                    }

                    // set last playing key
                    keys[track] = key;
                    trackPlayNote(track);

                    RenderBuffer l = trackBuffers[getActiveBufferForTrack(track)];
                    l.setFrequency(orgKeyToFreq(key, fineTune));
                    l.organyaSelectOctave(key / 12, song.tracks[track].inst.pipi != 0);

                    lengths[track] = note.len;
                    strikes[track]++;
                }

                // the effect is that a note event immediately following a note can affect
                // the last played note, but otherwise is ignored...
                if (trackIsPlaying(track)) {
                    RenderBuffer j = trackBuffers[getActiveBufferForTrack(track)];
                    if (note.vol != NONE) {
                        j.setVolume(orgVolToVol(note.vol));
                    }
                    if (note.pan != NONE) {
                        j.setPan(orgPanToPan(note.pan));
                    }
                }
            }

            // play lengths
            if (lengths[track] == 0) {
                if (trackIsPlaying(track)) {
                    trackKillNote(track);
                    keys[track] = NO_KEY;
                }
            }

            lengths[track] = Math.max(lengths[track] - 1, 0);
        }

        // drum notes
        for (int i = 8; i < 16; i++) {
            if (mute[i]) continue;

            RenderBuffer b = trackBuffers[i + 120];
            if (b == null) continue;

            // start a new note. drums are unaffected by length and pi values.
            Note note = noteAt[i].get(playPos);
            if (note != null) {
                if (note.key != NONE) {
                    b.setFrequency(orgKeyToDrumFreq(note.key));
                    b.setPosition(0);
                    b.playing = true;
                    drumKeys[i - 8] = note.key;
                    strikes[i]++;
                }
                if (note.vol != NONE) {
                    b.setVolume(orgVolToVol(note.vol));
                }
                if (note.pan != NONE) {
                    b.setPan(orgPanToPan(note.pan));
                }
            }
        }
    }

    /**
     * @param buf stereo interleaved
     * @param frames how many frames to render
     */
    public void renderTo(short[] buf, int offset, int frames) {
        for (int i = 0; i < frames; i++) {
            if (framesThisTick == 0) {
                updatePlayState();
            }

            frame[0] = 0;
            frame[1] = 0;
            for (RenderBuffer b : trackBuffers) {
                if (b != null) b.mixInto(frame, sampleRate);
            }
            buf[offset + i * 2] = frame[0];
            buf[offset + i * 2 + 1] = frame[1];

            framesDone++;
            framesThisTick++;

            if (framesThisTick >= framesPerTick) {
                playPos++;

                if (playPos == song.loopEnd) {
                    playPos = song.loopStart;
                    loops++;
                }

                framesThisTick = 0;
            }
        }
    }
}
