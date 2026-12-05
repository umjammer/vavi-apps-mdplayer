/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.fmdsp;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import mdplayer.chips.VsuChip;
import vavi.sound.visualizer.fmdsp.TrackInfo;


/**
 * Nintendo Virtual Boy VSU: five wavetable channels and a noise one.
 * <p>
 * A wave channel steps through the 32 samples of its wave once every {@code 2048 - freq} clocks, so
 * it plays {@code clock / (32 * (2048 - freq))} Hz. The noise channel clocks a shift register instead
 * and has no note. A channel sounds while it is enabled (bit 7 of its control register) and its
 * envelope is above 0; its stereo levels are four bits each.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class VsuReader extends ChipReader {

    private static final int CHANNELS = VsuChip.CHANNELS;

    /** the noise channel */
    private static final int NOISE = 5;

    /** the Virtual Boy's clock */
    private static final int defaultClock = 5_000_000;

    /** the envelope and the stereo levels are four bits each */
    private static final double volumeMax = 15;

    private final boolean[] prevSoundings = new boolean[CHANNELS];
    private final int[] prevFreqs = new int[CHANNELS];
    private boolean active;

    private Map<String, Object> info = Collections.emptyMap();

    @Override
    protected VsuChip chip() {
        return chipRegister.chip(VsuChip.class);
    }

    @Override
    public String chipName() {
        return "VSU";
    }

    @Override
    public void reset() {
        Arrays.fill(prevSoundings, false);
        Arrays.fill(prevFreqs, -1);
        active = false;
        info = Collections.emptyMap();
    }

    @Override
    public Set<Group> groups() {
        return EnumSet.of(Group.FM);
    }

    @Override
    public int priority() {
        return 88;
    }

    @Override
    public void poll() {
        try {
            info = chip().getInfo(chipId);
        } catch (RuntimeException ignore) {
            // the chip exists but the song never loaded it
            info = Collections.emptyMap();
        }
    }

    /** the frequency a wave channel plays at a {@code freq} (0..2047) */
    static double frequencyOf(int freq, int clock) {
        return clock / (32.0 * (2048 - freq));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> voice(int ch) {
        Object voices = info.get("voices");
        return voices instanceof List<?> list && ch < list.size() ? (Map<String, Object>) list.get(ch) : Collections.emptyMap();
    }

    private static int intOf(Map<String, Object> map, String key, int defaultValue) {
        return map.get(key) instanceof Integer i ? i : defaultValue;
    }

    private boolean sounding(int ch) {
        Map<String, Object> v = voice(ch);
        return v.get("keyOn") instanceof Boolean b && b
                && intOf(v, "envelope", 0) > 0
                && (intOf(v, "left", 0) > 0 || intOf(v, "right", 0) > 0);
    }

    @Override
    public boolean active(Group group) {
        if (!active) {
            for (int ch = 0; ch < CHANNELS && !active; ch++) active = sounding(ch);
        }
        return active;
    }

    @Override
    public int channels(Group group) {
        return CHANNELS;
    }

    @Override
    public void read(Group group, int ch, FmDspChannel out) {
        out.name = "VSU";
        out.num = ch + 1;
        out.info = TrackInfo.SSG;
        if (info.isEmpty()) return;

        Map<String, Object> v = voice(ch);
        boolean sounding = sounding(ch);
        int freq = intOf(v, "freq", 0);
        int envelope = intOf(v, "envelope", 0);
        int left = intOf(v, "left", 0);
        int right = intOf(v, "right", 0);

        out.sounding = sounding;
        out.keyOn = sounding && (!prevSoundings[ch] || freq != prevFreqs[ch]);
        prevSoundings[ch] = sounding;
        prevFreqs[ch] = freq;

        out.volume = envelope;
        out.amplitude = sounding ? envelope / volumeMax * Math.max(left, right) / volumeMax : 0;
        out.ssgTone = ch != NOISE;
        out.ssgNoise = ch == NOISE;
        out.pan = PcmSlotReader.panOf(left, right);
        out.note = ch == NOISE || !sounding ? -1 : Notes.noteOf(frequencyOf(freq, intOf(info, "clock", defaultClock)));
    }
}
