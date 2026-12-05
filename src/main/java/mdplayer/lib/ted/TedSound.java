/*
 * ted-sound.c - Implementation of the TED built-in sound generator.
 *
 * Written by
 *  Tibor Biczo <crown@axelero.hu>
 *  Andreas Boose <viceteam@t-online.de>
 *
 * This file is part of VICE, the Versatile Commodore Emulator (GPL 2 or later), as furnace
 * carries it.
 */

package mdplayer.lib.ted;

/**
 * The Commodore Plus/4's TED sound (port of VICE's ted-sound.c as furnace carries it).
 */
public class TedSound {

    private static final int[] VOLUME_TAB = {
        0x0000, 0x0800, 0x1000, 0x1800, 0x2000, 0x2800, 0x3000, 0x3800,
        0x3fff, 0x3fff, 0x3fff, 0x3fff, 0x3fff, 0x3fff, 0x3fff, 0x3fff
    };

    private int voice0Accu, voice0Reload, voice0Sign, voice0OutputEnabled;
    private int voice1Accu, voice1Reload, voice1Sign, voice1OutputEnabled;
    private int volume;
    private int speed;
    private int samplePositionInteger, samplePositionRemainder, sampleLengthInteger, sampleLengthRemainder;
    private boolean digital, noise;
    private int noiseShiftRegister; // uint8
    private final int[] data = new int[5];

    private void noiseStep() {
        int n = noiseShiftRegister;
        noiseShiftRegister = ((n << 1) + (1 ^ ((n >> 7) & 1) ^ ((n >> 5) & 1) ^ ((n >> 4) & 1) ^ ((n >> 1) & 1))) & 0xff;
    }

    public short calculateSample() {
        if (digital) {
            return (short) (volume * (voice0OutputEnabled + voice1OutputEnabled));
        }
        samplePositionRemainder += sampleLengthRemainder;
        if (samplePositionRemainder >= speed) {
            samplePositionRemainder -= speed;
            samplePositionInteger++;
        }
        samplePositionInteger += sampleLengthInteger;
        if (samplePositionInteger >= 8) {
            int ticks = samplePositionInteger >>> 3;
            if (voice0Accu <= ticks) {
                int delay = ticks - voice0Accu;
                voice0Sign ^= 1;
                voice0Accu = 1023 - voice0Reload;
                if (voice0Accu == 0) voice0Accu = 1024;
                if (delay >= voice0Accu) {
                    voice0Sign = ((delay / voice0Accu) & 1) != 0 ? voice0Sign ^ 1 : voice0Sign;
                    voice0Accu = voice0Accu - (delay % voice0Accu);
                } else {
                    voice0Accu -= delay;
                }
            } else {
                voice0Accu -= ticks;
            }
            if (voice1Accu <= ticks) {
                int delay = ticks - voice1Accu;
                voice1Sign ^= 1;
                noiseStep();
                voice1Accu = 1023 - voice1Reload;
                if (voice1Accu == 0) voice1Accu = 1024;
                if (delay >= voice1Accu) {
                    voice1Sign = ((delay / voice1Accu) & 1) != 0 ? voice1Sign ^ 1 : voice1Sign;
                    for (int j = 0; j < delay / voice1Accu; j++) noiseStep();
                    voice1Accu = voice1Accu - (delay % voice1Accu);
                } else {
                    voice1Accu -= delay;
                }
            } else {
                voice1Accu -= ticks;
            }
        }
        samplePositionInteger &= 7;
        int v = 0;
        if (voice0OutputEnabled != 0 && voice0Sign != 0) v += volume;
        if (voice1OutputEnabled != 0 && !noise && voice1Sign != 0) v += volume;
        if (voice1OutputEnabled != 0 && noise && (noiseShiftRegister & 1) == 0) v += volume;
        return (short) v;
    }

    public void init(int speed, int cyclesPerSec) {
        java.util.Arrays.fill(data, 0);
        voice0Accu = voice0Sign = voice1Accu = voice1Sign = 0;
        this.speed = speed;
        sampleLengthInteger = cyclesPerSec / speed;
        sampleLengthRemainder = cyclesPerSec % speed;
        samplePositionInteger = samplePositionRemainder = 0;
        noiseShiftRegister = 0;
        voice0Reload = data[0] | (data[4] << 8);
        voice1Reload = data[1] | (data[2] << 8);
        ctrl(data[3]);
    }

    private void ctrl(int val) {
        volume = VOLUME_TAB[val & 0x0f];
        voice0OutputEnabled = (val & 0x10) != 0 ? 1 : 0;
        voice1OutputEnabled = (val & 0x60) != 0 ? 1 : 0;
        noise = (val & 0x60) == 0x40;
        digital = (val & 0x80) != 0;
        if (digital) {
            voice0Sign = 1;
            voice0Accu = 0;
            voice1Sign = 1;
            voice1Accu = 0;
            noiseShiftRegister = 0;
        }
    }

    public void store(int addr, int val) {
        val &= 0xff;
        switch (addr) {
            case 0x0e -> {
                data[0] = val;
                voice0Reload = data[0] | (data[4] << 8);
            }
            case 0x0f -> {
                data[1] = val;
                voice1Reload = data[1] | (data[2] << 8);
            }
            case 0x10 -> {
                data[2] = val & 3;
                voice1Reload = data[1] | (data[2] << 8);
            }
            case 0x11 -> {
                ctrl(val);
                data[3] = val;
            }
            case 0x12 -> {
                data[4] = val & 3;
                voice0Reload = data[0] | (data[4] << 8);
            }
        }
    }
}
