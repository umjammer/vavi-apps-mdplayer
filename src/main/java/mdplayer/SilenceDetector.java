/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer;

/**
 * Tells when a song has gone quiet for good, from the samples it renders alone, whatever driver made
 * them.
 * <p>
 * Every driver used to need its own end detection for songs that stop making sound but keep running
 * (an AY/ZX player that fades out and then idles, a sid that stops writing, an nsf jingle...), and
 * each one that lacked it played silence until its own give-up timeout. Fixing them one by one was a
 * game of whack-a-mole, so {@link Audio} runs this over the output of every chip-rendered song: a
 * driver's own detection still decides first, this is the net under all of them.
 * <p>
 * "Silent" means flat, not zero: a chip whose volumes are all 0 may still put out a constant DC level.
 * Silence before the first sound does not count, so a song that renders nothing here at all (MIDI
 * played by a synth outside this mix, a real chip) is never ended by this.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
public class SilenceDetector {

    /**
     * Seconds of flat output that end a song, 0 to never end one. 10 s like {@code SidMdDriver}'s: songs
     * pause for several seconds between phrases (Nazora Land #15 is ~4 s of nothing between blips).
     */
    static final double defaultSeconds = Double.parseDouble(System.getProperty("mdplayer.silenceEnd", "10"));

    /** peak to peak within a window that still counts as flat, ~ -72 dBFS */
    private static final int tolerance = 8;

    /** windows per second */
    private static final int windowsPerSecond = 10;

    private final double seconds;

    private int windowFrames;
    private int frames;
    private final int[] min = new int[2], max = new int[2];
    private boolean heard;
    private int silentWindows;

    public SilenceDetector() {
        this(defaultSeconds);
    }

    public SilenceDetector(double seconds) {
        this.seconds = seconds;
    }

    /** Starts over for a new song played at sampleRate frames per second. */
    public void reset(int sampleRate) {
        windowFrames = Math.max(1, sampleRate / windowsPerSecond);
        frames = 0;
        heard = false;
        silentWindows = 0;
        resetWindow();
    }

    private void resetWindow() {
        min[0] = min[1] = Integer.MAX_VALUE;
        max[0] = max[1] = Integer.MIN_VALUE;
    }

    /**
     * Feeds interleaved stereo samples.
     *
     * @return true once the song has been silent for long enough to end it
     */
    public boolean update(short[] buffer, int offset, int sampleCount) {
        if (seconds <= 0 || windowFrames == 0) return false;
        for (int i = offset; i + 1 < offset + sampleCount; i += 2) {
            for (int c = 0; c < 2; c++) {
                int s = buffer[i + c];
                if (s < min[c]) min[c] = s;
                if (s > max[c]) max[c] = s;
            }
            if (++frames < windowFrames) continue;

            boolean flat = max[0] - min[0] <= tolerance && max[1] - min[1] <= tolerance;
            if (!flat) {
                heard = true;
                silentWindows = 0;
            } else if (heard) {
                silentWindows++;
            }
            frames = 0;
            resetWindow();
        }
        return isSilent();
    }

    /** true once the song has been silent for long enough to end it */
    public boolean isSilent() {
        return heard && silentWindows >= seconds * windowsPerSecond;
    }
}
