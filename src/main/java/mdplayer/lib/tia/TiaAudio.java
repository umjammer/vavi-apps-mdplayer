//============================================================================
//
//   SSSS    tt          lll  lll
//  SS  SS   tt           ll   ll
//  SS     tttttt  eeee   ll   ll   aaaa
//   SSSS    tt   ee  ee  ll   ll      aa
//      SS   tt   eeeeee  ll   ll   aaaaa  --  "An Atari 2600 VCS Emulator"
//  SS  SS   tt   ee      ll   ll  aa  aa
//   SSSS     ttt  eeeee llll llll  aaaaa
//
// Copyright (c) 1995-2021 by Bradford W. Mott, Stephen Anthony
// and the Stella Team
//
// GPL 2 or later (furnace's copy of Stella's TIA audio: Audio.cpp, AudioChannel.cpp)
//============================================================================

package mdplayer.lib.tia;

/**
 * The Atari TIA's audio, clocked at the color clock.
 */
public class TiaAudio {

    private static final int[] PHASE_COUNTERS = {9, 28, 44, 68, 79};
    private static final double R_MAX = 30, R = 1;

    private static short mixingTableEntry(int v, int vMax) {
        return (short) Math.floor(0x7fff * (double) v / vMax * (R_MAX + R * vMax) / (R_MAX + R * v));
    }

    private static final short[] MIX_SUM = new short[0x1f], MIX_ONE = new short[0x10];

    static {
        for (int i = 0; i <= 0x1e; i++) MIX_SUM[i] = mixingTableEntry(i, 0x1e);
        for (int i = 0; i <= 0x0f; i++) MIX_ONE[i] = mixingTableEntry(i, 0x0f);
    }

    static final class Channel {
        int audc, audv, audf;
        boolean clockEnable, noiseFeedback, noiseCounterBit4, pulseCounterHold;
        int divCounter, pulseCounter, noiseCounter;

        void reset() {
            audc = audv = audf = 0;
            clockEnable = noiseFeedback = noiseCounterBit4 = pulseCounterHold = false;
            divCounter = pulseCounter = noiseCounter = 0;
        }

        void phase0() {
            if (clockEnable) {
                noiseCounterBit4 = (noiseCounter & 0x01) != 0;
                switch (audc & 0x03) {
                    case 0x00, 0x01 -> pulseCounterHold = false;
                    case 0x02 -> pulseCounterHold = (noiseCounter & 0x1e) != 0x02;
                    case 0x03 -> pulseCounterHold = !noiseCounterBit4;
                }
                if ((audc & 0x03) == 0) {
                    noiseFeedback = ((pulseCounter ^ noiseCounter) & 0x01) != 0
                            || !(noiseCounter != 0 || pulseCounter != 0x0a)
                            || (audc & 0x0c) == 0;
                } else {
                    noiseFeedback = (((noiseCounter & 0x04) != 0 ? 1 : 0) ^ (noiseCounter & 0x01)) != 0
                            || noiseCounter == 0;
                }
            }
            clockEnable = divCounter == audf;
            if (divCounter == audf || divCounter == 0x1f) {
                divCounter = 0;
            } else {
                divCounter++;
            }
        }

        int phase1() {
            if (clockEnable) {
                boolean pulseFeedback = switch (audc >> 2) {
                    case 0x00 -> ((((pulseCounter & 0x02) != 0 ? 1 : 0) ^ (pulseCounter & 0x01)) != 0)
                            && pulseCounter != 0x0a && (audc & 0x03) != 0;
                    case 0x01 -> (pulseCounter & 0x08) == 0;
                    case 0x02 -> !noiseCounterBit4;
                    default -> !((pulseCounter & 0x02) != 0 || (pulseCounter & 0x0e) == 0);
                };
                noiseCounter >>= 1;
                if (noiseFeedback) noiseCounter |= 0x10;
                if (!pulseCounterHold) {
                    pulseCounter = ~(pulseCounter >> 1) & 0x07;
                    if (pulseFeedback) pulseCounter |= 0x08;
                }
            }
            return (pulseCounter & 0x01) * audv;
        }
    }

    public int counter;
    private int phase;
    private final Channel ch0 = new Channel(), ch1 = new Channel();
    private boolean stereo;
    public final short[] currentSample = new short[2];

    public TiaAudio() {
        reset(false);
    }

    public void reset(boolean st) {
        counter = 9;
        phase = 0;
        stereo = st;
        currentSample[0] = currentSample[1] = 0;
        ch0.reset();
        ch1.reset();
    }

    public void tick(int len) {
        counter -= len;
        while (counter <= 0) {
            switch (phase) {
                case 0, 2 -> {
                    ch0.phase0();
                    ch1.phase0();
                }
                case 1, 3 -> {
                    int s0 = ch0.phase1(), s1 = ch1.phase1();
                    if (stereo) {
                        currentSample[0] = MIX_ONE[s0];
                        currentSample[1] = MIX_ONE[s1];
                    } else {
                        currentSample[0] = MIX_SUM[s0 + s1];
                    }
                }
            }
            if (++phase > 4) phase = 0;
            counter += PHASE_COUNTERS[phase];
        }
    }

    public void write(int addr, int val) {
        switch (addr & 0x3f) {
            case 0x15 -> ch0.audc = val & 0x0f;
            case 0x16 -> ch1.audc = val & 0x0f;
            case 0x17 -> ch0.audf = val & 0x1f;
            case 0x18 -> ch1.audf = val & 0x1f;
            case 0x19 -> ch0.audv = val & 0x0f;
            case 0x1a -> ch1.audv = val & 0x0f;
        }
    }
}
