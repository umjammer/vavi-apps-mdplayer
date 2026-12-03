/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.organya;

import java.io.BufferedInputStream;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import mdplayer.Common;
import mdplayer.PlayList;
import mdplayer.Setting;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.driver.FileFormat;
import mdplayer.fmdsp.FmDspChannel;
import mdplayer.fmdsp.FmDspChipReader.Group;
import mdplayer.fmdsp.OrganyaReader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * The organya driver through mdplayer's spi, headless.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-02 nsano initial version <br>
 */
class OrganyaDriverTest {

    /** wait 100ms, loop 0..64: one pass is 6.4 s */
    static final Path CHARGE = Path.of(System.getProperty("user.home"), "Public/np2/orgs/Charge.org");

    static boolean sampleExists() {
        return Files.exists(CHARGE);
    }

    @Test
    @EnabledIf("sampleExists")
    @SuppressWarnings("unchecked")
    void play() throws Exception {
        Setting setting = Setting.getInstance();
        setting.getOutputDevice().setDeviceType(Common.DEV_Null);
        int rate = setting.getOutputDevice().getSampleRate();

        String file = CHARGE.toString();
        FileFormat format = FileFormat.getFileFormat(new BufferedInputStream(new FileInputStream(file)));
        assertInstanceOf(OrganyaFormat.class, format);
        format.load(new BufferedInputStream(new FileInputStream(file)), file);

        List<PlayList.Music> musics = format.getMusic(file, null, null, null, null);
        assertEquals(1, musics.size());
        assertEquals("Charge", musics.get(0).title);

        var plugin = (BasePlugin<? extends BaseDriver>) format.getPlugin();
        assertInstanceOf(OrganyaPlugin.class, plugin);
        plugin.setParams(format, Map.of("fileName", file, "midiMode", 0, "songNo", 0));
        plugin.prepare();
        try {
            BaseDriver driver = plugin.getDriver();
            assertInstanceOf(OrganyaDriver.class, driver);

            OrganyaReader reader = new OrganyaReader();
            reader.bind(() -> driver);
            reader.reset();

            short[] buf = new short[rate / 10 * 2];
            long squares = 0, n = 0;
            int keyOns = 0;
            boolean fm = false, pcm = false;
            FmDspChannel ch = new FmDspChannel();
            // through the latency, then a little past one loop
            for (int i = 0; i < 80; i++) {
                int r = driver.render(buf, 0, buf.length);
                assertEquals(buf.length, r);
                for (short v : buf) { squares += (long) v * v; n++; }
                if (reader.ready()) {
                    fm |= reader.active(Group.FM);
                    pcm |= reader.active(Group.PCM);
                    for (Group g : new Group[] {Group.FM, Group.PCM}) {
                        for (int c = 0; c < reader.channels(g); c++) {
                            ch.keyOn = false;
                            reader.read(g, c, ch);
                            if (ch.keyOn) keyOns++;
                        }
                    }
                }
            }
            double rms = Math.sqrt(squares / (double) n);
            System.out.printf("rms %.1f, loop %d, wave %s, drum %s, key ons %d%n", rms, driver.curLoop, fm, pcm, keyOns);
            assertTrue(rms > 100);
            assertTrue(fm);
            assertTrue(pcm);
            assertTrue(keyOns > 10);
            assertEquals(1, driver.curLoop);
        } finally {
            try { plugin.stop(); } catch (Exception ignore) {}
            try { plugin.close(); } catch (Exception ignore) {}
        }
    }
}
