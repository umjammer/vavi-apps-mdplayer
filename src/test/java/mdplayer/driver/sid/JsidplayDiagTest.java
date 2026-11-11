/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 */

package mdplayer.driver.sid;

import java.io.ByteArrayInputStream;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;

import libsidplay.common.EventScheduler;
import libsidplay.common.SamplingRate;
import libsidplay.config.IConfig;
import libsidplay.sidtune.SidTune;
import mdplayer.lib.sid.PlayerUtil;
import mdplayer.lib.sid.PlayerUtil.PcmSink;
import sidplay.Player;
import sidplay.audio.exceptions.SongEndException;
import sidplay.ini.IniConfig;

import static mdplayer.lib.sid.PlayerUtil.playerOpen;
import static sidplay.player.State.OPEN;
import static sidplay.player.State.PLAY;
import static sidplay.player.State.START;


/**
 * Reference: render same SID file via JSIDPlay2 with voice 1 and 2 muted,
 * capturing voice 0 only. Compare with our Java port output to find the bug.
 */
class JsidplayDiagTest {

    static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("Usage: JsidplayDiagTest <sid_file> <muteMode 0=all|1=v0|2=v1|3=v2> [outRaw]");
            return;
        }
        String filename = args[0];
        int muteMode = Integer.parseInt(args[1]);
        String outRaw = args.length > 2 ? args[2] : null;
        int durationMs = 3000;

        byte[] data = Files.readAllBytes(Paths.get(filename));

        SidTune sidTune = SidTune.load("ref", new ByteArrayInputStream(data));
        IConfig sidConfig = new IniConfig();
//        sidConfig.getAudioSection().setAudio(Audio.STREAM);
        sidConfig.getAudioSection().setSamplingRate(SamplingRate.LOW); // 44100

        Player sidPlayer = new Player(sidConfig);
        sidPlayer.setTune(sidTune);

        PcmSink sink = new PcmSink();
        sidPlayer.setAudioDriver(sink);

        sidPlayer.stopC64();
        sidPlayer.setTune(sidTune);
        sidPlayer.stateProperty().set(OPEN);
        playerOpen(sidPlayer, sidConfig, sidTune);
        sidPlayer.stateProperty().set(START);
        sidPlayer.stateProperty().set(PLAY);

        // mute voices for chip 0
        if (muteMode == 1) { // only v0 -> mute v1, v2
            sidPlayer.configureSID(0, sid -> sid.setVoiceMute(1, true));
            sidPlayer.configureSID(0, sid -> sid.setVoiceMute(2, true));
        } else if (muteMode == 2) {
            sidPlayer.configureSID(0, sid -> sid.setVoiceMute(0, true));
            sidPlayer.configureSID(0, sid -> sid.setVoiceMute(2, true));
        } else if (muteMode == 3) {
            sidPlayer.configureSID(0, sid -> sid.setVoiceMute(0, true));
            sidPlayer.configureSID(0, sid -> sid.setVoiceMute(1, true));
        }

        int targetBytes = 44100 * 4 * durationMs / 1000;
        int written = 0;
        EventScheduler scheduler = sidPlayer.getC64().getEventScheduler();
        try (FileOutputStream rawOut = outRaw != null ? new FileOutputStream(outRaw) : null) {
            try {
                while (written < targetBytes && sidPlayer.stateProperty().get() == PLAY) {
                    while (sink.available() == 0 && sidPlayer.stateProperty().get() == PLAY) {
                        scheduler.clock();
                    }
                    byte[] chunk = sink.drain();
                    if (chunk.length > 0) {
                        if (rawOut != null) rawOut.write(chunk);
                        written += chunk.length;
                    }
                }
            } catch (SongEndException e) {
                sidPlayer.getTimer().end();
                byte[] chunk = sink.drain();
                if (chunk.length > 0 && rawOut != null) rawOut.write(chunk);
            }
        } finally {
            PlayerUtil.playerClose(sidPlayer);
        }
        System.out.println("done");
        System.exit(0);
    }
}
