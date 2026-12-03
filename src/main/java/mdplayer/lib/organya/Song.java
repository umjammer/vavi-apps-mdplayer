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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.BufferUnderflowException;


/**
 * An Organya song (.org), as Org Maker saves it.
 * <p>
 * Little endian throughout: a 6 byte magic, the tick length, the display
 * grid, the loop range, then 16 instrument headers and the 16 tracks' notes.
 * A track stores its notes as five parallel columns (positions, keys,
 * lengths, volumes, pans) rather than one record per note. Tracks 0..7 are
 * the wave (melody) tracks, 8..15 the drum tracks.
 *
 * @author Luna Catkins (original rust org.rs)
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano) java port
 * @version 0.00 2026-12-02 nsano port from organism 0.5.0 <br>
 */
public class Song {

    /** a key, volume or pan of 255 leaves that property as it is */
    public static final int NONE = 255;

    public enum Version {
        /** can't find any files with this signature, but apparently these files had no pi flag */
        Beta,
        Main,
        /** OrgMaker 2.05 extended drums */
        Extended
    }

    public static class Instrument {
        /** pitch fine tune, 1000 is in tune */
        public int freq;
        /** wave (0..99) on a melody track, drum sample on a drum track */
        public int inst;
        /** "pizzicato": the wave plays a fixed number of cycles instead of the note's length */
        public int pipi;
        public int notes;
    }

    public static class Note {
        public int pos;
        public int key;
        public int len;
        public int vol;
        public int pan;

        @Override
        public String toString() {
            return "Note{pos=%d, key=%d, len=%d, vol=%d, pan=%d}".formatted(pos, key, len, vol, pan);
        }
    }

    public static class Track {
        public Instrument inst;
        public Note[] notes;
    }

    public Version version;
    /** milliseconds per tick */
    public int wait;
    /** beats per measure, steps per beat: only the editor's grid */
    public int beats, steps;
    /** inclusive */
    public int loopStart;
    /** exclusive */
    public int loopEnd;
    public final Track[] tracks = new Track[16];

    /** @return null when the magic is not an organya one */
    public static Version versionOf(byte[] buf) {
        if (buf == null || buf.length < 6) return null;
        if (buf[0] != 'O' || buf[1] != 'r' || buf[2] != 'g' || buf[3] != '-' || buf[4] != '0') return null;
        return switch (buf[5]) {
            case '1' -> Version.Beta;
            case '2' -> Version.Main;
            case '3' -> Version.Extended;
            default -> null;
        };
    }

    public static Song load(byte[] buf) throws IOException {
        Version version = versionOf(buf);
        if (version == null) {
            throw new IOException("Invalid magic number");
        }

        try {
            ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
            bb.position(6);

            Song song = new Song();
            song.version = version;
            song.wait = bb.getShort() & 0xffff;
            song.beats = bb.get() & 0xff;
            song.steps = bb.get() & 0xff;
            song.loopStart = bb.getInt();
            song.loopEnd = bb.getInt();

            Instrument[] insts = new Instrument[16];
            for (int i = 0; i < 16; i++) {
                Instrument inst = new Instrument();
                inst.freq = bb.getShort() & 0xffff;
                inst.inst = bb.get() & 0xff;
                inst.pipi = bb.get() & 0xff;
                inst.notes = bb.getShort() & 0xffff;
                insts[i] = inst;
            }

            for (int i = 0; i < 16; i++) {
                int count = insts[i].notes;
                Note[] notes = new Note[count];
                for (int n = 0; n < count; n++) notes[n] = new Note();
                for (Note note : notes) note.pos = bb.getInt();
                for (Note note : notes) note.key = bb.get() & 0xff;
                for (Note note : notes) note.len = bb.get() & 0xff;
                for (Note note : notes) note.vol = bb.get() & 0xff;
                for (Note note : notes) note.pan = bb.get() & 0xff;

                Track track = new Track();
                track.inst = insts[i];
                track.notes = notes;
                song.tracks[i] = track;
            }

            return song;
        } catch (BufferUnderflowException e) {
            throw new IOException("truncated organya file", e);
        }
    }
}
