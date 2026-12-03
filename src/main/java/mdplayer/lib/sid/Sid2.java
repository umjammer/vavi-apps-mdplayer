/*
 * Copyright (c) 2025 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.lib.sid;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Arrays;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.LinkedBlockingDeque;

import libsidplay.common.EventScheduler;
import libsidplay.common.SamplingRate;
import libsidplay.config.IConfig;
import libsidplay.sidtune.SidTune;
import libsidplay.sidtune.SidTuneError;
import libsidplay.sidtune.SidTuneInfo;
import mdplayer.lib.sid.PlayerUtil.PcmSink;
import sidplay.Player;
import sidplay.audio.exceptions.SongEndException;
import sidplay.ini.IniConfig;
import vavi.util.ByteUtil;

import static java.lang.System.getLogger;
import static mdplayer.lib.sid.PlayerUtil.playerOpen;
import static sidplay.player.State.OPEN;
import static sidplay.player.State.PLAY;
import static sidplay.player.State.START;


/**
 * Sid2.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2025-02-16 nsano initial version <br>
 */
public class Sid2 {

    private static final Logger logger = getLogger(Sid2.class.getName());

    public static final int FCC_PSID = 0x44495350;
    public static final int FCC_RSID = 0x44495352;
    public int songs;
    public int song;

    private SidTune sidTune;
    private Player sidPlayer;
    private IConfig sidConfig;
    private SidTuneInfo tuneInfo;

    public final BlockingDeque<Short> deque = new LinkedBlockingDeque<>(Integer.MAX_VALUE);

    /** passive PCM latch the reSID mixer renders into; pulled in {@link #pull(int)} */
    private PcmSink sink;

    private static SamplingRate getByFrequency(int frequency) {
        return Arrays.stream(SamplingRate.values()).filter(e -> e.getFrequency() == frequency).findFirst().orElse(SamplingRate.LOW);
    }

    // TODO apply single thread playing
    public void init(byte[] data, int sampleRate) {
        try {
            if (sidPlayer != null) {
                PlayerUtil.playerClose(sidPlayer);
            }
            deque.clear();

            sidTune = SidTune.load("mdsound", new ByteArrayInputStream(data));

            sidConfig = new IniConfig();
            SamplingRate samplingRate = getByFrequency(sampleRate);
logger.log(Level.TRACE, "sampleRate: " + sampleRate);
            sidConfig.getAudioSection().setSamplingRate(samplingRate);

            sidPlayer = new Player(sidConfig);
            sidPlayer.setTune(sidTune);

            // Pull, don't push: install a passive PCM latch the reSID mixer renders into
            // (no I/O, no callbacks) and clock the emulation from this thread, so neither
            // the Player thread nor the WAV/stream driver is used.
            sink = new PcmSink();
            sidPlayer.setAudioDriver(sink);

            // Replicate Player#playerRunnable's start sequence on *this* thread (no Player
            // thread is started), so the emulation can be clocked from pull().
            sidPlayer.stopC64();
            sidPlayer.setTune(sidTune);
            sidPlayer.stateProperty().set(OPEN);
            playerOpen(sidPlayer, sidConfig, sidTune); // private Player#open() + playList
            sidPlayer.stateProperty().set(START);
            sidPlayer.stateProperty().set(PLAY);
logger.log(Level.DEBUG, "play: " + sidPlayer.stateProperty().get());

            // Get tune details
            tuneInfo = sidTune.getInfo();
        } catch (IOException | SidTuneError e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Single-threaded pull decoding: advances the C64 emulation on the caller's thread
     * until at least {@code sampleCount} 16-bit samples are available in {@link #deque}
     * (or the tune finishes).
     */
    public void pull(int sampleCount) {
        if (sidPlayer == null || sink == null) return;
        EventScheduler scheduler = sidPlayer.getC64().getEventScheduler();
        try {
            while (deque.size() < sampleCount && sidPlayer.stateProperty().get() == PLAY) {
                // 1. advance: clock the C64 until the reSID mixer has rendered a chunk
                while (sink.available() == 0 && sidPlayer.stateProperty().get() == PLAY) {
                    scheduler.clock();
                }

                // 2. get the chunked audio data, 3. enqueue samples
                drainToDeque(sink.drain());
            }
        } catch (SongEndException e) {
            sidPlayer.getTimer().end();
            drainToDeque(sink.drain()); // flush whatever was rendered before the end
        } catch (InterruptedException e) {
            logger.log(Level.ERROR, e.getMessage(), e);
        }
    }

    private void drainToDeque(byte[] chunk) {
        for (int i = 0; i < chunk.length / 4; i++) {
            deque.offer(ByteUtil.readLeShort(chunk, i * 4 + 0));
            deque.offer(ByteUtil.readLeShort(chunk, i * 4 + 2));
        }
    }

    public void close() {
        if (sidPlayer != null) {
            PlayerUtil.playerClose(sidPlayer);
        }
    }
}
