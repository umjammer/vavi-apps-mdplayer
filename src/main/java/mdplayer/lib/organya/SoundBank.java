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
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;


/**
 * The instruments: WAVE100 (100 single cycle waves, 256 signed 8 bit samples
 * each) followed by the drum samples as plain RIFF wave files.
 * <p>
 * The bundled {@code Samples.bnk} is organism's, which is Org Maker's
 * WAVE100 and its 12 drums (BASS01 BASS02 SNARE01 SNARE02 TOM01 HICLOSE
 * HIOPEN CRASH PER01 PER02 BASS03 TOM02).
 *
 * @author Luna Catkins (original rust bnk.rs, wav.rs)
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano) java port
 * @version 0.00 2026-12-02 nsano port from organism 0.5.0 <br>
 */
public class SoundBank {

    /** 8 bit unsigned mono pcm */
    public record WavSample(int sampleRate, byte[] data) {}

    private static final int WAVE100_SIZE = 100 * 256;

    /** signed 8 bit */
    public final byte[] wave100;

    public final List<WavSample> samples;

    private SoundBank(byte[] wave100, List<WavSample> samples) {
        this.wave100 = wave100;
        this.samples = samples;
    }

    private static SoundBank defaultBank;

    /** the bundled bank */
    public static synchronized SoundBank getDefault() {
        if (defaultBank == null) {
            try (InputStream is = SoundBank.class.getResourceAsStream("Samples.bnk")) {
                if (is == null) throw new IllegalStateException("Samples.bnk is not bundled");
                defaultBank = load(is.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return defaultBank;
    }

    public static SoundBank load(byte[] buf) throws IOException {
        if (buf.length < WAVE100_SIZE) throw new IOException("no WAVE100");
        byte[] wave100 = new byte[WAVE100_SIZE];
        System.arraycopy(buf, 0, wave100, 0, WAVE100_SIZE);

        List<WavSample> samples = new ArrayList<>(16);
        ByteBuffer bb = ByteBuffer.wrap(buf, WAVE100_SIZE, buf.length - WAVE100_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        while (bb.remaining() >= 12) {
            samples.add(readWav(bb));
        }
        return new SoundBank(wave100, samples);
    }

    /** a canonical RIFF/WAVE: "fmt " then "data", 8 bit mono */
    private static WavSample readWav(ByteBuffer bb) throws IOException {
        if (bb.getInt() != 0x46464952) throw new IOException("expected RIFF"); // "RIFF"
        bb.getInt();
        if (bb.getInt() != 0x45564157) throw new IOException("expected WAVE"); // "WAVE"
        if (bb.getInt() != 0x20746d66) throw new IOException("expected fmt "); // "fmt "
        int fmtLength = bb.getInt();
        int start = bb.position();
        bb.getShort(); // format, 1
        int channels = bb.getShort();
        int sampleRate = bb.getInt();
        bb.getInt();
        bb.getShort();
        int bits = bb.getShort();
        if (channels != 1 || bits != 8) throw new IOException("only 8 bit mono drums: " + channels + "ch " + bits + "bit");
        bb.position(start + fmtLength);
        if (bb.getInt() != 0x61746164) throw new IOException("expected data"); // "data"
        byte[] data = new byte[bb.getInt()];
        bb.get(data);
        return new WavSample(sampleRate, data);
    }

    /** @return the wave as 8 bit <em>unsigned</em>, the way the wave tracks play it */
    public byte[] getWave(int index) {
        byte[] wave = new byte[256];
        for (int i = 0; i < 256; i++) {
            // WAVE100 is signed, wav audio wants unsigned: flip the top bit
            wave[i] = (byte) (wave100[index * 256 + i] ^ 0x80);
        }
        return wave;
    }
}
