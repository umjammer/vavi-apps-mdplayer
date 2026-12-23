/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.mfi.synth;

import java.io.IOException;
import java.util.EnumSet;
import java.util.Set;
import javax.sound.midi.Receiver;

import mdplayer.driver.mfi.MldSynth;
import vavi.sound.faith.FaithRom;
import vavi.sound.fuetrek.FuetrekRom;
import vavi.sound.fuetrek.UcsAudioEngine;
import vavi.sound.fuetrek.UcsWaveBank;
import vavi.sound.mfi.MfiChip;
import vavi.sound.mfi.fuetrek.FuetrekMfiSynthesizer.FuetrekMfiReceiver;


/**
 * The fuetrek sound source ({@link UcsAudioEngine}), the preset tones out of the authoring
 * tool's {@code rt_synth_4.dll}.
 * <p>
 * The sum of the voices is taken as it is, not cut to 16 bit: a dense song goes well over that,
 * and {@link mdplayer.driver.mfi.MldDriver} turns it down before it cuts.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-09-19 nsano initial version <br>
 *          0.01 2026-12-22 nsano renders uncut <br>
 */
public class FuetrekMldSynth implements MldSynth {

    private UcsAudioEngine engine;
    private Receiver receiver;

    @Override
    public String getName() {
        return "fuetrek";
    }

    @Override
    public String getDescription() {
        return "FueTrek UCS";
    }

    @Override
    public Set<MfiChip> getChips() {
        return EnumSet.of(MfiChip.FUETREK);
    }

    @Override
    public int getPriority() {
        return 100;
    }

    @Override
    public boolean isAvailable() {
        return FaithRom.isAvailable();
    }

    @Override
    public String getRequirement() {
        return "rt_synth_4.dll under " + FaithRom.toolsDirectory() + ", set -Dvavi.sound.faith.path=<dir>";
    }

    @Override
    public void open() throws IOException {
        UcsWaveBank.getInstance().clear();
        engine = new UcsAudioEngine(FuetrekRom.getInstance(), false);
        // it handles the vavi-sound exclusives (UCS waves, adpcm) itself
        receiver = new FuetrekMfiReceiver(engine);
    }

    @Override
    public Receiver getReceiver() {
        return receiver;
    }

    @Override
    public int getSampleRate() {
        return UcsAudioEngine.SAMPLE_RATE;
    }

    @Override
    public void render(int[] left, int[] right, int frames) {
        engine.render(left, right, frames);
    }

    @Override
    public void close() {
        if (receiver != null) receiver.close();
        if (engine != null) engine.close();
    }
}
