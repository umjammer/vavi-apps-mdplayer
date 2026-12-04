/*
 * NDS sound emulator by cam900, modified by tildearrow (furnace's nds_unopt).
 * zlib License
 * (C) 2024-present cam900 and contributors
 *
 * This software is provided 'as-is', without any express or implied warranty. In no event will the
 * authors be held liable for any damages arising from the use of this software.
 * Permission is granted to anyone to use this software for any purpose, including commercial
 * applications, and to alter it and redistribute it freely, subject to the following restrictions:
 * 1. The origin of this software must not be misrepresented; you must not claim that you wrote the
 *    original software. If you use this software in a product, an acknowledgment in the product
 *    documentation would be appreciated but is not required.
 * 2. Altered source versions must be plainly marked as such, and must not be misrepresented as being
 *    the original software.
 * 3. This notice may not be removed or altered from any source distribution.
 *
 * ALTERED: ported to java for mdplayer.
 */

package mdplayer.lib.nds;

/**
 * Nintendo DS sound (furnace's sound/nds_unopt, a java port). Its memory is the host's
 * ({@link Memory}).
 */
public class NdsSound {

    /** the memory the channels read and the captures write */
    public interface Memory {
        int readByte(int addr);

        default void writeByte(int addr, int data) {}

        default int readWord(int addr) {
            return readByte(addr) | (readByte(addr + 1) << 8);
        }

        default void writeWord(int addr, int data) {
            writeByte(addr, data & 0xff);
            writeByte(addr + 1, (data >> 8) & 0xff);
        }

        default void writeDword(int addr, int data) {
            writeWord(addr, data & 0xffff);
            writeWord(addr + 2, (data >>> 16) & 0xffff);
        }
    }

    private static final int[] ADPCM_INDEX_TABLE = {-1, -1, -1, -1, 2, 4, 6, 8};
    private static final int[] ADPCM_DIFF_TABLE = {
            0x0007, 0x0008, 0x0009, 0x000a, 0x000b, 0x000c, 0x000d, 0x000e, 0x0010,
            0x0011, 0x0013, 0x0015, 0x0017, 0x0019, 0x001c, 0x001f, 0x0022, 0x0025,
            0x0029, 0x002d, 0x0032, 0x0037, 0x003c, 0x0042, 0x0049, 0x0050, 0x0058,
            0x0061, 0x006b, 0x0076, 0x0082, 0x008f, 0x009d, 0x00ad, 0x00be, 0x00d1,
            0x00e6, 0x00fd, 0x0117, 0x0133, 0x0151, 0x0173, 0x0198, 0x01c1, 0x01ee,
            0x0220, 0x0256, 0x0292, 0x02d4, 0x031c, 0x036c, 0x03c3, 0x0424, 0x048e,
            0x0502, 0x0583, 0x0610, 0x06ab, 0x0756, 0x0812, 0x08e0, 0x09c3, 0x0abd,
            0x0bd0, 0x0cff, 0x0e4c, 0x0fba, 0x114c, 0x1307, 0x14ee, 0x1706, 0x1954,
            0x1bdc, 0x1ea5, 0x21b6, 0x2515, 0x28ca, 0x2cdf, 0x315b, 0x364b, 0x3bb9,
            0x41b2, 0x4844, 0x4f7e, 0x5771, 0x602f, 0x69ce, 0x7462, 0x7fff
    };
    private static final int STATE_ADPCM_LOAD = 0, STATE_PRE_LOOP = 1, STATE_POST_LOOP = 2;
    private static final int[] VOLDIV_SHIFT = {0, 1, 2, 4};

    private static int bit(int in, int pos) {
        return (in >>> pos) & 1;
    }

    private static int bits(int in, int pos, int len) {
        return (in >>> pos) & ((1 << len) - 1);
    }

    private static int clamp(int in, int min, int max) {
        return in < min ? min : Math.min(in, max);
    }

    private final Memory mem;

    /** where furnace's default core puts its output: a change of an output's level at a clock */
    public interface DeltaSink {
        /** @param out 0 left, 1 right */
        void delta(int out, int time, int delta);
    }

    /**
     * non null: furnace's default core (nds.cpp, "MODIFIED BY TILDEARROW", its acquireDirect), the channels
     * reporting their level changes here, the mixer, bias and captures gone. null: the original core
     * ({@link #tick}, furnace's ORIG_NDS_CORE).
     */
    private DeltaSink sink;

    public final class Channel {
        final boolean psg, noise;
        int control, sourceAddr, freq, loopStart, length;
        boolean playing;
        int adpcmOut, adpcmIndex, prevAdpcmOut, prevAdpcmIndex;
        int curAddr, curState, curBitAddr, delay;
        short sample;
        int lfsr = 0x7fff;
        short lfsrOut = 0x7fff;
        int counter = 0x10000;
        int output, loutput, routput;
        /** the direct core: the volume times the master volume, the running timestamp */
        int finalVolume, masterVolume, lastTs;

        Channel(boolean psg, boolean noise) {
            this.psg = psg;
            this.noise = noise;
        }

        int volume() { return bits(control, 0, 7); }
        int voldiv() { return VOLDIV_SHIFT[bits(control, 8, 2)]; }
        boolean hold() { return bit(control, 15) != 0; }
        int pan() { return bits(control, 16, 7); }
        int duty() { return bits(control, 24, 3); }
        int repeat() { return bits(control, 27, 2); }
        int format() { return bits(control, 29, 2); }
        boolean busy() { return bit(control, 31) != 0; }
        int lvol() { return pan() == 0x7f ? 0 : 128 - pan(); }
        int rvol() { return pan() == 0x7f ? 128 : pan(); }

        int addr() {
            return (sourceAddr & ~3) + (curBitAddr >> 3) + (curState == STATE_POST_LOOP ? ((loopStart + curAddr) << 2) : (curAddr << 2));
        }

        public int loutput() { return loutput; }
        public int routput() { return routput; }

        void reset() {
            control = sourceAddr = freq = loopStart = length = 0;
            playing = false;
            adpcmOut = adpcmIndex = prevAdpcmOut = prevAdpcmIndex = 0;
            curAddr = curState = curBitAddr = delay = 0;
            sample = 0;
            lfsr = 0x7fff;
            lfsrOut = 0x7fff;
            counter = 0x10000;
            output = loutput = routput = 0;
            finalVolume = 0;
            lastTs = 0;
        }

        /** the direct core: the output falls to 0 now */
        private void silence() {
            if (sink != null) {
                sink.delta(0, lastTs, -loutput);
                sink.delta(1, lastTs, -routput);
            }
            output = loutput = routput = 0;
        }

        void computeVol() {
            finalVolume = volume() * masterVolume;
        }

        void setMasterVol(int masterVol) {
            masterVolume = masterVol;
            computeVol();
        }

        void write(int offset, int data, int mask) {
            int old = control;
            switch (offset & 3) {
                case 0 -> {
                    control = (control & ~mask) | (data & mask);
                    computeVol();
                    if (bit(old ^ control, 31) != 0) {
                        if (busy()) keyOn();
                        else keyOff();
                    }
                    if (!playing && !hold()) {
                        sample = lfsrOut = 0;
                        silence();
                    }
                }
                case 1 -> {
                    mask &= 0x7ffffff;
                    sourceAddr = (sourceAddr & ~mask) | (data & mask);
                }
                case 2 -> {
                    if (bits(mask, 0, 16) != 0) freq = (freq & bits(~mask, 0, 16)) | bits(data & mask, 0, 16);
                    if (bits(mask, 16, 16) != 0) loopStart = (loopStart & bits(~mask, 16, 16)) | bits(data & mask, 16, 16);
                }
                case 3 -> {
                    mask &= 0x3fffff;
                    length = (length & ~mask) | (data & mask);
                }
            }
        }

        void keyOn() {
            if (!playing) {
                playing = true;
                delay = format() == 2 ? 11 : 3;
                curBitAddr = curAddr = 0;
                curState = format() == 2 ? STATE_ADPCM_LOAD : (loopStart == 0 ? STATE_POST_LOOP : STATE_PRE_LOOP);
                counter = 0x10000;
                sample = 0;
                lfsrOut = 0x7fff;
                lfsr = 0x7fff;
            }
        }

        void keyOff() {
            if (playing) {
                if (busy()) control &= ~(1 << 31);
                if (!hold()) {
                    sample = lfsrOut = 0;
                    silence();
                }
                playing = false;
            }
        }

        void update(int cycle) {
            if (playing) {
                fetch();
                counter -= cycle;
                while (counter <= freq) {
                    advance();
                    counter += 0x10000 - freq;
                }
                output = (sample * volume()) >> (7 + voldiv());
                loutput = (output * lvol()) >> 7;
                routput = (output * rvol()) >> 7;
            }
        }

        /** the direct core's update: steps to {@code timestamp}, reporting each change of level */
        void updateDirect(int timestamp) {
            if (playing) {
                for (int i = lastTs; i < timestamp; i++) {
                    int cycle = counter - freq;
                    if (cycle > timestamp - i) cycle = timestamp - i;
                    if (cycle < 1) cycle = 1;

                    counter -= cycle;
                    while (counter <= freq) {
                        fetch();
                        advance();
                        counter += 0x10000 - freq;
                    }
                    output = (sample * finalVolume) >> (14 + voldiv());
                    int lo = (output * lvol()) >> 8;
                    int ro = (output * rvol()) >> 8;

                    i += cycle - 1;

                    if (loutput != lo) {
                        sink.delta(0, i, lo - loutput);
                        loutput = lo;
                    }
                    if (routput != ro) {
                        sink.delta(1, i, ro - routput);
                        routput = ro;
                    }
                }
            }
            lastTs = timestamp;
        }

        void fetch() {
            if (playing) {
                switch (format()) {
                    case 0 -> sample = (short) (mem.readByte(addr()) << 8);
                    case 1 -> sample = (short) mem.readWord(addr());
                    case 2 -> sample = (short) (curState == STATE_ADPCM_LOAD ? 0 : adpcmOut);
                    case 3 -> {
                        sample = 0;
                        if (psg) sample = (short) (duty() == 7 ? -0x7fff : (curBitAddr < 7 - duty() ? -0x7fff : 0x7fff));
                        else if (noise) sample = lfsrOut;
                    }
                }
            }
            if (format() != 3 && delay > 0) sample = 0;
        }

        void advance() {
            if (!playing) return;
            switch (format()) {
                case 0 -> curBitAddr += 8;
                case 1 -> curBitAddr += 16;
                case 2 -> {
                    if (curState == STATE_ADPCM_LOAD) {
                        if (curBitAddr == 0) prevAdpcmOut = adpcmOut = (short) mem.readWord(addr());
                        if (curBitAddr == 16) prevAdpcmIndex = adpcmIndex = clamp(mem.readByte(addr()) & 0x7f, 0, 88);
                    } else {
                        int input = bits(mem.readByte(addr()), curBitAddr & 4, 4);
                        int diff = (bits(input, 0, 3) * 2 + 1) * ADPCM_DIFF_TABLE[adpcmIndex] / 8;
                        if (bit(input, 3) != 0) diff = -diff;
                        adpcmOut = clamp(adpcmOut + diff, -0x8000, 0x7fff);
                        adpcmIndex = clamp(adpcmIndex + ADPCM_INDEX_TABLE[bits(input, 0, 3)], 0, 88);
                    }
                    curBitAddr += 4;
                }
                case 3 -> {
                    if (psg) {
                        curBitAddr = (curBitAddr + 1) & 7;
                    } else if (noise) {
                        if ((lfsr & 1) != 0) {
                            lfsr = (lfsr >>> 1) ^ 0x6000;
                            lfsrOut = -0x7fff;
                        } else {
                            lfsr >>>= 1;
                            lfsrOut = 0x7fff;
                        }
                    }
                }
            }
            if (format() != 3) {
                delay--;
                while (curBitAddr >= 32) {
                    if (format() == 2 && curState == STATE_ADPCM_LOAD) {
                        curState = loopStart == 0 ? STATE_POST_LOOP : STATE_PRE_LOOP;
                    }
                    curAddr++;
                    if (curState == STATE_PRE_LOOP && Integer.compareUnsigned(curAddr, loopStart) >= 0) {
                        curState = STATE_POST_LOOP;
                        curAddr = 0;
                        if (format() == 2) {
                            prevAdpcmOut = adpcmOut;
                            prevAdpcmIndex = adpcmIndex;
                        }
                    } else if (curState == STATE_POST_LOOP && Integer.compareUnsigned(curAddr, length) >= 0) {
                        switch (repeat()) {
                            case 0, 2, 3 -> keyOff();
                            case 1 -> {
                                if (format() == 2) {
                                    if (loopStart == 0) {
                                        curState = STATE_ADPCM_LOAD;
                                    } else {
                                        adpcmOut = prevAdpcmOut;
                                        adpcmIndex = prevAdpcmIndex;
                                    }
                                }
                                curAddr = 0;
                            }
                        }
                    }
                    curBitAddr -= 32;
                }
            }
        }
    }

    final class Capture {
        final Channel input, output;
        int control, dstAddr, length;
        int counter = 0x10000;
        int curAddr, curWaddr, curBitAddr;
        boolean enable;
        final int[] fifo = new int[8];
        int fifoHead, fifoTail;
        boolean fifoEmpty = true, fifoFull;

        Capture(Channel input, Channel output) {
            this.input = input;
            this.output = output;
        }

        boolean addMode() { return bit(control, 0) != 0; }
        boolean getSource() { return bit(control, 1) != 0; }
        boolean repeat() { return bit(control, 2) != 0; }
        boolean format() { return bit(control, 3) != 0; }
        boolean busy() { return bit(control, 7) != 0; }
        int fifoMask() { return format() ? 7 : 3; }
        int waddr() { return (dstAddr & ~3) + (curWaddr << 2); }

        void reset() {
            control = dstAddr = length = 0;
            counter = 0x10000;
            curAddr = curWaddr = curBitAddr = 0;
            enable = false;
        }

        void controlW(int data) {
            int old = control;
            control = data & 0xff;
            if (bit(old ^ control, 7) != 0) {
                if (busy()) captureOn();
                else captureOff();
            }
        }

        void addrLenW(int offset, int data, int mask) {
            if ((offset & 1) == 0) {
                mask &= 0x7ffffff;
                dstAddr = (dstAddr & ~mask) | (data & mask);
            } else {
                mask &= 0xffff;
                length = (length & ~mask) | (data & mask);
            }
        }

        void update(int mix, int cycle) {
            if (!enable) return;
            int inval;
            if (addMode()) inval = getSource() ? input.output + output.output : mix;
            else inval = getSource() ? input.output : mix;
            inval = clamp(inval, -0x8000, 0x7fff);
            counter -= cycle;
            while (Integer.compareUnsigned(counter, output.freq) <= 0) {
                int f = fifoHead & 7;
                if (format()) {
                    int b = curBitAddr & 0x18;
                    fifo[f] = (fifo[f] & ~(0xff << b)) | (((inval >> 8) & 0xff) << b);
                    curBitAddr += 8;
                } else {
                    int b = curBitAddr & 0x10;
                    fifo[f] = (fifo[f] & ~(0xffff << b)) | ((inval & 0xffff) << b);
                    curBitAddr += 16;
                }
                while (curBitAddr >= 32) {
                    fifoEmpty = false;
                    fifoHead = (fifoHead + 1) & 7;
                    if ((fifoHead & fifoMask()) == (fifoTail & fifoMask())) fifoFull = true;
                    if (Integer.compareUnsigned(++curAddr, length) >= 0) {
                        if (repeat()) curAddr = 0;
                        else captureOff();
                    }
                    if (fifoFull) {
                        fifoWrite();
                        if (Integer.compareUnsigned(curWaddr, length) >= 0 && repeat()) curWaddr = 0;
                    }
                    curBitAddr -= 32;
                }
                counter += 0x10000 - output.freq;
            }
        }

        boolean fifoWrite() {
            if (fifoEmpty) return true;
            fifoFull = false;
            mem.writeDword(waddr(), fifo[fifoTail]);
            curWaddr++;
            fifoTail = (fifoTail + 1) & 7;
            if ((fifoHead & fifoMask()) == (fifoTail & fifoMask())) fifoEmpty = true;
            return fifoEmpty;
        }

        void captureOn() {
            if (!enable) {
                enable = true;
                curBitAddr = 0;
                curAddr = curWaddr = 0;
                counter = 0x10000;
                fifoHead = fifoTail = 0;
                fifoEmpty = true;
                fifoFull = false;
            }
        }

        void captureOff() {
            if (enable) {
                while (Integer.compareUnsigned(curWaddr, length) < 0) {
                    if (fifoWrite()) break;
                }
                enable = false;
                if (busy()) control &= ~(1 << 7);
            }
        }
    }

    public final Channel[] channel = new Channel[16];
    private final Capture[] capture;
    private int control, bias;
    private int loutput, routput;

    public NdsSound(Memory mem) {
        this.mem = mem;
        for (int i = 0; i < 16; i++) channel[i] = new Channel(i >= 8 && i < 14, i >= 14);
        capture = new Capture[] {new Capture(channel[0], channel[1]), new Capture(channel[2], channel[3])};
    }

    private int mvol() { return bits(control, 0, 7); }
    private int loutFrom() { return bits(control, 8, 2); }
    private int routFrom() { return bits(control, 10, 2); }
    private boolean mixCh1() { return bit(control, 12) != 0; }
    private boolean mixCh3() { return bit(control, 13) != 0; }
    private boolean enable() { return bit(control, 15) != 0; }

    /** 10 bit, biased */
    public int loutput() { return loutput; }

    /** 10 bit, biased */
    public int routput() { return routput; }

    public void reset() {
        for (Channel c : channel) c.reset();
        for (Capture c : capture) c.reset();
        control = 0;
        bias = 0;
        loutput = 0;
        routput = 0;
    }

    /**
     * furnace's acquireDirect: the writes made since the last call took effect at clock 0, now renders
     * {@code len} clocks into {@code sink}.
     */
    public void tickDirect(DeltaSink sink, int len) {
        this.sink = sink;
        if (!enable()) return;
        for (Channel ch : channel) ch.updateDirect(len);
    }

    /** the direct core's resetTS: the next writes are at clock 0 of the next {@link #tickDirect} */
    public void resetTs(DeltaSink sink) {
        this.sink = sink;
        for (Channel ch : channel) ch.lastTs = 0;
    }

    public void tick(int cycle) {
        loutput = routput = bias & 0x3ff;
        if (!enable()) return;
        int lmix = 0, rmix = 0;
        for (int i = 0; i < 16; i++) {
            Channel ch = channel[i];
            ch.update(cycle);
            if ((i == 1 && mixCh1()) || (i == 3 && mixCh3())) continue;
            lmix += ch.loutput;
            rmix += ch.routput;
        }
        capture[0].update(lmix, cycle);
        capture[1].update(rmix, cycle);
        switch (loutFrom()) {
            case 1 -> lmix = channel[1].loutput;
            case 2 -> lmix = channel[3].loutput;
            case 3 -> lmix = channel[1].loutput + channel[3].loutput;
            default -> {}
        }
        switch (routFrom()) {
            case 1 -> rmix = channel[1].routput;
            case 2 -> rmix = channel[3].routput;
            case 3 -> rmix = channel[1].routput + channel[3].routput;
            default -> {}
        }
        lmix = (lmix * mvol()) >> 13;
        rmix = (rmix * mvol()) >> 13;
        loutput = clamp(lmix + (bias & 0x3ff), 0, 0x3ff);
        routput = clamp(rmix + (bias & 0x3ff), 0, 0x3ff);
    }

    public void write8(int addr, int data) {
        int b = bits(addr, 0, 2);
        write32(addr >>> 2, (data & 0xff) << (b << 3), 0xff << (b << 3));
    }

    public void write16(int addr, int data) {
        int b = bit(addr, 0);
        write32(addr >>> 1, (data & 0xffff) << (b << 4), 0xffff << (b << 4));
    }

    public void write32(int addr, int data) {
        write32(addr, data, ~0);
    }

    public void write32(int addr, int data, int mask) {
        addr <<= 2;
        if ((addr & 0x100) == 0) {
            channel[bits(addr, 4, 4)].write(bits(addr, 2, 2), data, mask);
        } else {
            switch (addr & 0xff) {
                case 0x00 -> {
                    control = (control & ~mask) | (data & mask);
                    for (Channel ch : channel) ch.setMasterVol(mvol());
                }
                case 0x04 -> {
                    mask &= 0x3ff;
                    bias = (bias & ~mask) | (data & mask);
                }
                case 0x08 -> {
                    if (bits(mask, 0, 8) != 0) capture[0].controlW(data & 0xff);
                    if (bits(mask, 8, 8) != 0) capture[1].controlW((data >> 8) & 0xff);
                }
                case 0x10, 0x14, 0x18, 0x1c -> capture[bit(addr, 3)].addrLenW(bit(addr, 2), data, mask);
                default -> {}
            }
        }
    }

    public int read8(int addr) {
        return bits(read32(addr >>> 2), bits(addr, 0, 2) << 3, 8);
    }

    public int read32(int addr) {
        addr <<= 2;
        if ((addr & 0x100) == 0) {
            if ((addr & 0xc) == 0) return channel[bits(addr, 4, 4)].control;
        } else {
            switch (addr & 0xff) {
                case 0x00: return control;
                case 0x04: return bias;
                case 0x08: return capture[0].control | (capture[1].control << 8);
                case 0x10, 0x18: return capture[bit(addr, 3)].dstAddr;
                default: break;
            }
        }
        return 0;
    }
}
