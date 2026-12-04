/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fur;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import mdplayer.Common;
import mdplayer.PlayList;
import mdplayer.Setting;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.driver.FileFormat;
import mdplayer.fmdsp.FmDspChannel;
import mdplayer.fmdsp.FmDspChipReader.Group;
import mdplayer.fmdsp.FurReader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * The furnace driver through mdplayer's spi, headless.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-03 nsano initial version <br>
 */
class FurDriverTest {

    static final Path DIR = Path.of(System.getProperty("user.home"), "Public/np2/fur/test");

    static boolean samplesExist() {
        return Files.isDirectory(DIR);
    }

    /** the samples whose systems are ported */
    static Stream<String> supported() {
        return Stream.of(System.getProperty("fur.files", "TI-SN76489.fur").split(","));
    }

    @SuppressWarnings("unchecked")
    private static BasePlugin<? extends BaseDriver> open(String file, int songNo) throws Exception {
        FileFormat format = FileFormat.getFileFormat(new BufferedInputStream(new FileInputStream(file)));
        assertInstanceOf(FurFormat.class, format);
        format.load(new BufferedInputStream(new FileInputStream(file)), file);
        var plugin = (BasePlugin<? extends BaseDriver>) format.getPlugin();
        assertInstanceOf(FurPlugin.class, plugin);
        plugin.setParams(format, Map.of("fileName", file, "midiMode", 0, "songNo", songNo));
        plugin.prepare();
        return plugin;
    }

    @Test
    @EnabledIf("samplesExist")
    void play() throws Exception {
        for (String name : supported().toList()) {
            play(name);
        }
    }

    private void play(String name) throws Exception {
        Setting setting = Setting.getInstance();
        setting.getOutputDevice().setDeviceType(Common.DEV_Null);
        int rate = setting.getOutputDevice().getSampleRate();

        String file = DIR.resolve(name).toString();
        FileFormat format = FileFormat.getFileFormat(new BufferedInputStream(new FileInputStream(file)));
        List<PlayList.Music> musics = format.getMusic(file, Files.readAllBytes(Path.of(file)), null, null, null);
        assertTrue(musics.size() >= 1);
        System.out.println(name + ": " + musics.get(0).title + " / " + musics.get(0).composer + ", " + musics.size() + " song(s)");

        var plugin = open(file, 0);
        try {
            BaseDriver driver = plugin.getDriver();
            assertInstanceOf(FurDriver.class, driver);

            FurReader reader = new FurReader();
            reader.bind(() -> driver);
            reader.reset();

            short[] buf = new short[rate / 10 * 2];
            long squares = 0, n = 0;
            int keyOns = 0;
            boolean active = false;
            FmDspChannel ch = new FmDspChannel();
            for (int i = 0; i < 50; i++) {
                int r = driver.render(buf, 0, buf.length);
                assertEquals(buf.length, r);
                for (short v : buf) { squares += (long) v * v; n++; }
                if (reader.ready()) {
                    reader.poll();
                    for (Group g : reader.groups()) {
                        active |= reader.active(g);
                        for (int c = 0; c < reader.channels(g); c++) {
                            ch.clear();
                            reader.read(g, c, ch);
                            if (ch.keyOn) keyOns++;
                        }
                    }
                }
            }
            double rms = Math.sqrt(squares / (double) n);
            System.out.printf("  rms %.1f, active %s, key ons %d, rows fm %d ssg %d pcm %d%n", rms, active, keyOns,
                    reader.channels(Group.FM), reader.channels(Group.SSG), reader.channels(Group.PCM));
            assertTrue(rms > 30, "silent: rms " + rms); // the calibrated preset leaves some chips near 80
            assertTrue(active);
            assertTrue(keyOns >= 3);
        } finally {
            try { plugin.stop(); } catch (Exception ignore) {}
            try { plugin.close(); } catch (Exception ignore) {}
        }
    }

    /**
     * Renders a module to a wav, to compare with furnace's own render. Run with
     * {@code -Dvavi.test=wav -Dfur.file=<in> -Dfur.out=<out.wav>}.
     */
    @Test
    @EnabledIfSystemProperty(named = "vavi.test", matches = "wav")
    void render() throws Exception {
        String file = System.getProperty("fur.file");
        Path outPath = Path.of(System.getProperty("fur.out"));

        Setting setting = Setting.getInstance();
        setting.getOutputDevice().setDeviceType(Common.DEV_Null);
        int rate = setting.getOutputDevice().getSampleRate();

        var plugin = open(file, Integer.getInteger("fur.song", 0));
        try {
            BaseDriver driver = plugin.getDriver();
            long max = (long) rate * 60 * 5;
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            short[] buf = new short[4096];
            ByteBuffer bb = ByteBuffer.allocate(buf.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            long frames = 0;
            while (frames < max && driver.curLoop == 0) {
                int r = driver.render(buf, 0, buf.length);
                if (r <= 0) break;
                bb.clear();
                for (int i = 0; i < r; i++) bb.putShort(buf[i]);
                pcm.write(bb.array(), 0, r * 2);
                frames += r / 2;
                if (driver.stopped) break;
            }
            byte[] data = pcm.toByteArray();
            AudioFormat af = new AudioFormat(rate, 16, 2, true, false);
            try (AudioInputStream ais = new AudioInputStream(new ByteArrayInputStream(data), af, data.length / 4)) {
                AudioSystem.write(ais, AudioFileFormat.Type.WAVE, new File(outPath.toString()));
            }
            System.err.printf("wrote %s: %.2f sec%n", outPath, frames / (double) rate);
        } finally {
            try { plugin.stop(); } catch (Exception ignore) {}
            try { plugin.close(); } catch (Exception ignore) {}
            try { plugin.chipRegister.close(); } catch (Exception ignore) {}
        }
    }
}
