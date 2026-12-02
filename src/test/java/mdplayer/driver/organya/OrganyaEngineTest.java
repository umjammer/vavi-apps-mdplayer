/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.organya;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import mdplayer.lib.organya.PlaybackEngine;
import mdplayer.lib.organya.Song;
import mdplayer.lib.organya.SoundBank;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * The organya player without mdplayer around it: no sound card, no settings.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-02 nsano initial version <br>
 */
class OrganyaEngineTest {

    static final Path ORGS = Path.of(System.getProperty("user.home"), "Public/np2/orgs");

    static boolean orgsExist() {
        return Files.isDirectory(ORGS);
    }

    @Test
    void bank() {
        SoundBank bank = SoundBank.getDefault();
        assertEquals(100 * 256, bank.wave100.length);
        assertEquals(12, bank.samples.size());
    }

    /** every sample parses, and a few seconds of each come out with sound in them */
    @Test
    @EnabledIf("orgsExist")
    void renderAll() throws Exception {
        List<Path> orgs;
        try (Stream<Path> s = Files.list(ORGS)) {
            orgs = s.filter(p -> p.toString().toLowerCase().endsWith(".org")).sorted().toList();
        }
        assertTrue(!orgs.isEmpty());
        short[] buf = new short[44100 * 2];
        for (Path path : orgs) {
            Song song = Song.load(Files.readAllBytes(path));
            assertNotNull(song.version);
            PlaybackEngine engine = new PlaybackEngine(song, SoundBank.getDefault(), 44100);
            long squares = 0;
            int n = 0;
            for (int sec = 0; sec < 5; sec++) {
                engine.renderTo(buf, 0, buf.length / 2);
                for (short v : buf) { squares += (long) v * v; n++; }
            }
            double rms = Math.sqrt(squares / (double) n);
            System.out.printf("%-48s %s wait %3d loop %4d..%4d rms %7.1f%n", path.getFileName(), song.version, song.wait, song.loopStart, song.loopEnd, rms);
            boolean hasNotes = java.util.Arrays.stream(song.tracks).anyMatch(t -> t.notes.length > 0);
            // Cave Story's XXXX.org is its "no music", it has no notes at all
            assertEquals(hasNotes, rms > 10, path + ": rms " + rms);
        }
    }

    /**
     * Renders what organism renders for {@code organism <file> 0 wav}: the intro and the loop once,
     * at 44.1kHz. Diagnostic, compare with organism's output.
     * <p>
     * {@code -Dvavi.test=wav -Dorg.file=<in> -Dorg.out=<out.wav>}
     */
    @Test
    @EnabledIfSystemProperty(named = "vavi.test", matches = "wav")
    void renderWav() throws Exception {
        Song song = Song.load(Files.readAllBytes(Path.of(System.getProperty("org.file"))));
        PlaybackEngine engine = new PlaybackEngine(song, SoundBank.getDefault(), 44100);
        int frames = (int) (engine.getIntroFrames() + engine.getLoopFrames());
        short[] buf = new short[frames * 2];
        engine.renderTo(buf, 0, frames);
        ByteBuffer bb = ByteBuffer.allocate(buf.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (short v : buf) bb.putShort(v);
        AudioFormat af = new AudioFormat(44100, 16, 2, true, false);
        try (AudioInputStream ais = new AudioInputStream(new ByteArrayInputStream(bb.array()), af, frames)) {
            AudioSystem.write(ais, AudioFileFormat.Type.WAVE, new File(System.getProperty("org.out")));
        }
    }
}
