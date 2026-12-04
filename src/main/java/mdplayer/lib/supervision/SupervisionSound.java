/*
 * Watara Supervision sound, from the Potator emulator (GPL 2 or later) as furnace carries it.
 */

package mdplayer.lib.supervision;

/**
 * The Watara Supervision's sound: two pulses, a noise and a 4-bit DMA (port of furnace's
 * sound/supervision.c).
 */
public class SupervisionSound {

    private static final class Channel {
        final int[] reg = new int[4];
        boolean on;
        int waveform, volume;
        int pos, size; // uint16
        int count; // uint16

        void copyFrom(Channel o) {
            System.arraycopy(o.reg, 0, reg, 0, 4);
            on = o.on;
            waveform = o.waveform;
            volume = o.volume;
            pos = o.pos;
            size = o.size;
            count = o.count;
        }

        void clear() {
            java.util.Arrays.fill(reg, 0);
            on = false;
            waveform = volume = pos = size = count = 0;
        }
    }

    private final Channel[] mChannel = {new Channel(), new Channel()};
    private final Channel[] ch = {new Channel(), new Channel()};

    // noise
    private boolean nOn, nRight, nLeft, nPlay;
    private int nType, nState, nValue, nVolume, nCount;
    private float nPos, nStep;

    // dma
    private final int[] dReg = new int[5];
    private boolean dOn, dRight, dLeft;
    private int dCa14to16, dStart, dSize;
    private float dPos, dStep;
    private int dSample;

    public final byte[] dmaMem = new byte[65536];
    private int decrementTick;
    private int clock;
    private int chMask = 15, flags = 1;

    private int sampleRate() {
        return clock / 64;
    }

    public void setClock(int clock) {
        this.clock = clock;
    }

    public void setFlags(int f) {
        flags = f & 0xff;
    }

    public void setMuteMask(int mask) {
        chMask = mask & 0xff;
    }

    public void write(int addr, int value) {
        value &= 0xff;
        switch (addr & 0x1fff) {
            case 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17 -> waveWrite((addr & 4) >> 2, addr & 3, value);
            case 0x18, 0x19, 0x1a, 0x1b, 0x1c -> dmaWrite(addr & 7, value);
            case 0x28, 0x29, 0x2a -> noiseWrite(addr & 7, value);
        }
    }

    public void reset() {
        for (int i = 0; i < 2; i++) {
            mChannel[i].clear();
            ch[i].clear();
        }
        nOn = nRight = nLeft = nPlay = false;
        nType = nState = nValue = nVolume = nCount = 0;
        nPos = nStep = 0;
        java.util.Arrays.fill(dReg, 0);
        dOn = dRight = dLeft = false;
        dCa14to16 = dStart = dSize = 0;
        dPos = dStep = 0;
        decrementTick = 0;
        chMask = 15;
    }

    /** one stereo sample, unsigned 8 bit each: {left, right} */
    public void update(int[] lr) {
        int left = 0, right = 0;
        int s;
        for (int j = 0; j < 2; j++) {
            Channel c = ch[j];
            Channel channel = mChannel[j];
            if (c.size != 0) {
                if (c.on || channel.count != 0) {
                    boolean on = switch (c.waveform) {
                        case 0 -> c.pos < (28 * c.size) >> 5;
                        case 1 -> c.pos < (24 * c.size) >> 5;
                        case 2 -> c.pos < c.size / 2;
                        case 3 -> c.pos < c.size / 4;
                        default -> false;
                    };
                    s = on ? (c.volume << 2) & 0xff : 0;
                    s = ((chMask >> (3 - j)) & 1) != 0 ? s : 0;
                    if ((flags & 1) != 0) {
                        if (j == 0) right += s;
                        else left += s;
                    } else {
                        left += s;
                        right += s;
                    }
                }
                c.pos = (c.pos + 1) & 0xffff;
                if (c.pos >= c.size) {
                    c.pos = 0;
                    if (channel.on) {
                        c.copyFrom(channel);
                        channel.on = false;
                    }
                }
            }
        }
        if (nOn && (nPlay || nCount != 0)) {
            s = ((nValue * nVolume) << 2) & 0xff;
            s = (chMask & 1) != 0 ? s : 0;
            if (nLeft) left += s;
            if (nRight) right += s;
            nPos += nStep;
            while (nPos >= 1.0f) {
                nValue = nState & 1;
                int feedback = ((nState >> 1) ^ nState) & 1;
                feedback <<= nType;
                nState = ((nState >> 1) | feedback) & 0xffff;
                nPos -= 1.0f;
            }
        }
        if (dOn) {
            int addr = (dStart + ((int) dPos & 0xffff) / 2) & 0xffff;
            if (addr >= 0x8000 && addr < 0xc000) {
                dSample = dmaMem[(addr & 0x3fff) | dCa14to16] & 0xff;
            }
            if ((((int) dPos) & 1) != 0) s = dSample & 0xf;
            else s = (dSample & 0xf0) >> 4;
            s <<= 2;
            s = ((chMask >> 1) & 1) != 0 ? s : 0;
            if (dLeft) left += s;
            if (dRight) right += s;
            dPos += dStep;
            if (dPos >= dSize) dOn = false;
        }
        if (decrementTick > sampleRate() / 60) {
            decrementTick = 0;
            decrement();
        }
        decrementTick++;
        lr[0] = left & 0xff;
        lr[1] = right & 0xff;
    }

    private void decrement() {
        if (mChannel[0].count > 0) mChannel[0].count--;
        if (mChannel[1].count > 0) mChannel[1].count--;
        if (nCount > 0) nCount--;
    }

    private void waveWrite(int which, int offset, int data) {
        Channel channel = mChannel[which];
        channel.reg[offset] = data;
        switch (offset) {
            case 0, 1 -> {
                int size = channel.reg[0] | ((channel.reg[1] & 7) << 8);
                if (size != 0) {
                    channel.size = ((int) ((float) sampleRate() * (float) ((size + 1) << 5) / (float) clock)) & 0xffff;
                } else {
                    channel.size = 0;
                }
                channel.pos = 0;
                if (channel.count != 0 || ch[which].size == 0 || channel.size == 0) {
                    ch[which].size = channel.size;
                    if (channel.count == 0) ch[which].pos = 0;
                }
            }
            case 2 -> {
                channel.on = (data & 0x40) != 0;
                channel.waveform = (data & 0x30) >> 4;
                channel.volume = data & 0x0f;
                if (!channel.on || ch[which].size == 0 || channel.size == 0) {
                    int pos = ch[which].pos;
                    ch[which].copyFrom(channel);
                    if (channel.count != 0) ch[which].pos = pos;
                }
            }
            case 3 -> {
                channel.count = data + 1;
                ch[which].size = channel.size;
            }
        }
    }

    private void dmaWrite(int offset, int data) {
        dReg[offset] = data;
        switch (offset) {
            case 0, 1 -> dStart = dReg[0] | (dReg[1] << 8);
            case 2 -> dSize = (data != 0 ? data : 0x100) * 32;
            case 3 -> {
                dStep = (float) clock / ((float) sampleRate() * (256 << (data & 3)));
                dRight = (data & 4) != 0;
                dLeft = (data & 8) != 0;
                dCa14to16 = ((data & 0x70) >> 4) << 14;
            }
            case 4 -> {
                dOn = (data & 0x80) != 0;
                if (dOn) dPos = 0;
            }
        }
    }

    private void noiseWrite(int offset, int data) {
        switch (offset) {
            case 0 -> {
                int divisor = 8 << (data >> 4);
                nStep = (float) clock / ((float) sampleRate() * divisor);
                nVolume = data & 0xf;
            }
            case 1 -> nCount = data + 1;
            case 2 -> {
                nType = (data & 1) != 0 ? 14 : 6;
                nPlay = (data & 2) != 0;
                nRight = (data & 4) != 0;
                nLeft = (data & 8) != 0;
                nOn = (data & 0x10) != 0;
                nState = 1;
            }
        }
        nPos = 0;
    }
}
