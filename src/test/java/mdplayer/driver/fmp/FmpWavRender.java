/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fmp;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import mdplayer.Common;
import mdplayer.Setting;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.driver.FileFormat;
import vavi.util.archive.Archives;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;


/**
 * Headless diagnostic: renders an fmp song to a wav through whichever driver
 * {@code mdplayer.fmp.driver} picks, without audio. Not a regression test.
 * <p>
 * Run with {@code -Dvavi.test=wav -Dfmp.file=<in> -Dfmp.out=<out.wav> [-Dfmp.seconds=30]}.
 */
class FmpWavRender {

    @Test
    @EnabledIfSystemProperty(named = "vavi.test", matches = "wav")
    @SuppressWarnings("unchecked")
    void render() throws Exception {
        String file = System.getProperty("fmp.file");
        Path outPath = Path.of(System.getProperty("fmp.out"));
        int seconds = Integer.parseInt(System.getProperty("fmp.seconds", "30"));

        Setting setting = Setting.getInstance();
        setting.getOutputDevice().setDeviceType(Common.DEV_Null);

        FileFormat format = FileFormat.getFileFormat(file);
        format.load(Archives.getInputStream(new BufferedInputStream(Files.newInputStream(Path.of(file)))), file);
        var plugin = (BasePlugin<? extends BaseDriver>) format.getPlugin();
        plugin.setParams(format, Map.of("fileName", file, "midiMode", 0, "songNo", 0));
        plugin.prepare();
        try {
            BaseDriver driver = plugin.getDriver();
            System.err.println("driver: " + driver.getClass().getName() + ", pcm: " + driver.pcmFilename(0) + "/" + driver.pcmError(0) + ", " + driver.pcmFilename(1) + "/" + driver.pcmError(1));
            int rate = setting.getOutputDevice().getSampleRate();
            long max = (long) rate * seconds;
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            short[] buf = new short[4096];
            ByteBuffer bb = ByteBuffer.allocate(buf.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            long frames = 0;
            long t0 = System.nanoTime();
            while (frames < max) {
                int r = driver.render(buf, 0, buf.length);
                if (r <= 0) break;
                bb.clear();
                for (int i = 0; i < r; i++) bb.putShort(buf[i]);
                pcm.write(bb.array(), 0, r * 2);
                frames += r / 2;
                if (plugin.driverVirtual != null && plugin.driverVirtual.stopped) break;
            }
            byte[] data = pcm.toByteArray();
            AudioFormat af = new AudioFormat(rate, 16, 2, true, false);
            try (AudioInputStream ais = new AudioInputStream(new ByteArrayInputStream(data), af, data.length / 4)) {
                AudioSystem.write(ais, AudioFileFormat.Type.WAVE, new File(outPath.toString()));
            }
            System.err.printf("wrote %s: %.2f sec in %.2f sec, loop %d, stopped %s%n", outPath, frames / (double) rate,
                    (System.nanoTime() - t0) / 1e9, plugin.driverVirtual.curLoop, plugin.driverVirtual.stopped);
        } finally {
            try { plugin.stop(); } catch (Exception ignore) {}
            try { plugin.close(); } catch (Exception ignore) {}
            try { plugin.chipRegister.close(); } catch (Exception ignore) {}
        }
    }
}
