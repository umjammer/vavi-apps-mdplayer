// license:BSD-3-Clause
// copyright-holders:Nicola Salmoria,Aaron Giles

package mdplayer.lib.namco;

import java.util.Arrays;


/**
 * Namco wavetable sound: the 3-voice PROM WSG (Pac-Man), the 8-voice quadraphonic Pole Position,
 * the 15XX and the CUS30 (port of MAME's namco.cpp as furnace carries it).
 */
public class NamcoWsg {

    public static final int MAX_VOICES = 8;
    public static final int MAX_VOLUME = 16;
    private static final int INTERNAL_RATE = 192000;
    private static final int MIXLEVEL = 1 << (16 - 4 - 4);

    /** furnace's device types */
    public static final int PACMAN = 1, POLEPOS = 2, NAMCO_15XX = 15, CUS30 = 30;

    public static final class Voice {
        int frequency;
        int counter;
        final int[] volume = new int[4];
        int noiseSw, noiseState, noiseSeed = 1, noiseCounter, noiseHold;
        int waveformSelect;
        public int lastOut;
    }

    private final int type;
    public final Voice[] voices = new Voice[MAX_VOICES];
    private int nVoices;
    private boolean stereo, quadraphonic, soundEnable = true;
    private int fracBits;
    /** the wave ram (and, on the CUS30, its sound registers at $100) */
    private final int[] wavedata = new int[0x400];
    /** the registers of the others */
    private final int[] soundregs = new int[0x400];
    private final short[][] waveform = new short[MAX_VOLUME][512];

    public NamcoWsg(int type) {
        this.type = type;
        for (int i = 0; i < MAX_VOICES; i++) voices[i] = new Voice();
    }

    public void setVoices(int n) {
        nVoices = n;
    }

    public void setStereo(boolean b) {
        stereo = b;
    }

    public void setQuadraphonic(boolean b) {
        quadraphonic = b;
    }

    private int outputLevel(int n) {
        return n * MIXLEVEL / nVoices;
    }

    private int position(int counter) {
        return (counter >>> fracBits) & 0x1f;
    }

    public void deviceStart() {
        Arrays.fill(soundregs, 0);
        Arrays.fill(wavedata, 0);
        for (int offset = 0; offset < 256; offset++) updateWaveform(offset, wavedata[offset]);
        soundEnable = true;
        for (int i = 0; i < nVoices; i++) {
            Voice v = voices[i];
            v.frequency = 0;
            Arrays.fill(v.volume, 0);
            v.waveformSelect = 0;
            v.counter = 0;
            v.noiseSw = 0;
            v.noiseState = 0;
            v.noiseSeed = 1;
            v.noiseCounter = 0;
            v.noiseHold = 0;
        }
    }

    public void clockChanged(int clk) {
        int clock = clk, mult;
        for (mult = 0; clock < INTERNAL_RATE; mult++) clock *= 2;
        fracBits = mult + 15;
    }

    public void updateWaveform(int offset, int data) {
        for (int v = 0; v < MAX_VOLUME; v++) {
            waveform[v][offset] = (short) outputLevel(((data & 0x0f) - 8) * v);
        }
    }

    /** pacman register map */
    public void pacmanWrite(int offset, int data) {
        data &= 0x0f;
        if (soundregs[offset] == data) return;
        soundregs[offset] = data;
        int ch;
        if (offset < 0x10) ch = (offset - 5) / 5;
        else if (offset == 0x10) ch = 0;
        else ch = (offset - 0x11) / 5;
        if (ch >= nVoices) return;
        Voice v = voices[ch];
        switch (offset - ch * 5) {
            case 0x05 -> v.waveformSelect = data & 7;
            case 0x10, 0x11, 0x12, 0x13, 0x14 -> {
                v.frequency = ch == 0 ? soundregs[0x10] : 0;
                v.frequency += soundregs[ch * 5 + 0x11] << 4;
                v.frequency += soundregs[ch * 5 + 0x12] << 8;
                v.frequency += soundregs[ch * 5 + 0x13] << 12;
                v.frequency += soundregs[ch * 5 + 0x14] << 16;
            }
            case 0x15 -> v.volume[0] = data;
        }
    }

    /** polepos register map */
    public void poleposWrite(int offset, int data) {
        if (soundregs[offset] == data) return;
        soundregs[offset] = data;
        int ch = (offset & 0x1f) / 4;
        Voice v = voices[ch];
        switch (offset & 0x23) {
            case 0x00, 0x01 -> {
                v.frequency = soundregs[ch * 4];
                v.frequency += soundregs[ch * 4 + 0x01] << 8;
            }
            case 0x23, 0x02, 0x03 -> {
                if ((offset & 0x23) == 0x23) v.waveformSelect = data & 7;
                v.volume[0] = soundregs[ch * 4 + 0x03] >> 4;
                v.volume[1] = soundregs[ch * 4 + 0x03] & 0x0f;
                v.volume[2] = soundregs[ch * 4 + 0x23] >> 4;
                v.volume[3] = soundregs[ch * 4 + 0x02] >> 4;
                if ((soundregs[ch * 4 + 0x23] & 8) != 0) Arrays.fill(v.volume, 0);
            }
        }
    }

    /** 15XX register map */
    public void write15xx(int offset, int data) {
        if (offset >= 0x40) {
            soundregs[offset] = data;
            return;
        }
        if (soundregs[offset] == data) return;
        soundregs[offset] = data;
        int ch = offset / 8;
        if (ch >= nVoices) return;
        Voice v = voices[ch];
        switch (offset - ch * 8) {
            case 0x02 -> {
                v.counter &= (int) ((1L << fracBits) - 1);
                v.counter |= (data & 0x1f) << fracBits;
            }
            case 0x03 -> v.volume[0] = data & 0x0f;
            case 0x06, 0x04, 0x05 -> {
                if (offset - ch * 8 == 0x06) v.waveformSelect = (data >> 4) & 7;
                v.frequency = soundregs[ch * 8 + 0x04];
                v.frequency += soundregs[ch * 8 + 0x05] << 8;
                v.frequency += (soundregs[ch * 8 + 0x06] & 15) << 16;
            }
        }
    }

    /** namcos1 register map */
    private void namcos1Write(int offset, int data) {
        if (offset > 63) return;
        if (wavedata[0x100 + offset] == data) return;
        wavedata[0x100 + offset] = data;
        int ch = offset / 8;
        if (ch >= nVoices) return;
        Voice v = voices[ch];
        switch (offset - ch * 8) {
            case 0x00 -> v.volume[0] = data & 0x0f;
            case 0x01, 0x02, 0x03 -> {
                if (offset - ch * 8 == 0x01) v.waveformSelect = (data >> 4) & 15;
                v.frequency = (wavedata[0x100 + ch * 8 + 0x01] & 15) << 16;
                v.frequency += wavedata[0x100 + ch * 8 + 0x02] << 8;
                v.frequency += wavedata[0x100 + ch * 8 + 0x03];
            }
            case 0x04 -> {
                v.volume[1] = data & 0x0f;
                int next = ch + 1 == nVoices ? 0 : ch + 1;
                voices[next].noiseSw = (data & 0x80) >> 7;
            }
        }
    }

    /** CUS30: wave data, sound registers, ram */
    public void cus30Write(int offset, int data) {
        if (offset < 0x100) {
            if (wavedata[offset] != data) {
                wavedata[offset] = data;
                updateWaveform(offset, data);
            }
        } else if (offset < 0x140) {
            namcos1Write(offset - 0x100, data);
        } else {
            wavedata[offset & 0x3ff] = data;
        }
    }

    /** a write the way furnace's dispatch routes it for the device type */
    public void write(int addr, int data) {
        switch (type) {
            case PACMAN -> pacmanWrite(addr & 0x3ff, data & 0xff);
            case POLEPOS -> poleposWrite(addr & 0x3ff, data & 0xff);
            case NAMCO_15XX -> write15xx(addr & 0x3ff, data & 0xff);
            case CUS30 -> cus30Write(addr & 0x3ff, data & 0xff);
        }
    }

    /** one sample of a wave voice into {@code out}, @return the new counter */
    private int updateOne(short[] out, int o, short[] wave, int waveOff, int counter, int freq, Voice v) {
        short s = wave[waveOff + position(counter)];
        v.lastOut += s;
        out[o] += s;
        return counter + freq;
    }

    private void noise(Voice v, short[][] outputs, int o, int[] vols) {
        int f = v.frequency & 0xff;
        boolean any = false;
        for (int vol : vols) any |= vol != 0;
        if (!any) return;
        int holdTime = 1 << (fracBits - 16);
        int hold = v.noiseHold;
        int delta = f << 4;
        int c = v.noiseCounter;
        int sum = 0;
        for (int k = 0; k < vols.length; k++) {
            short d = (short) outputLevel(0x07 * (vols[k] >> 1));
            outputs[k][o] += v.noiseState != 0 ? d : (short) -d;
            sum += d;
        }
        // furnace's last_out, as it computes it per layout
        if (vols.length == 4) v.lastOut = v.noiseState != 0 ? sum >> 2 : -(sum >> 1);
        else if (vols.length == 2) v.lastOut = v.noiseState != 0 ? sum >> 1 : -(sum >> 1);
        else v.lastOut = v.noiseState != 0 ? sum : -sum;
        if (hold != 0) {
            hold--;
        } else {
            hold = holdTime;
            c += delta;
            int cnt = c >>> 12;
            c &= (1 << 12) - 1;
            for (; cnt > 0; cnt--) {
                if (((v.noiseSeed + 1) & 2) != 0) v.noiseState ^= 1;
                if ((v.noiseSeed & 1) != 0) v.noiseSeed ^= 0x28000;
                v.noiseSeed >>= 1;
            }
        }
        v.noiseCounter = c;
        v.noiseHold = hold;
    }

    /** renders one sample at index {@code o} of each output (1, 2 or 4 of them) */
    public void update(short[][] outputs, int o) {
        int outs = quadraphonic ? 4 : stereo ? 2 : 1;
        for (int k = 0; k < outs; k++) outputs[k][o] = 0;
        if (!soundEnable) return;
        for (int i = 0; i < nVoices; i++) {
            Voice v = voices[i];
            v.lastOut = 0;
            int[] vols = outs == 4 ? new int[] {v.volume[0], v.volume[1], v.volume[2], v.volume[3]}
                    : outs == 2 ? new int[] {v.volume[0], v.volume[1]} : new int[] {v.volume[0]};
            if (v.noiseSw != 0) {
                noise(v, outputs, o, vols);
            } else {
                int c = v.counter;
                for (int k = 0; k < outs; k++) {
                    if (vols[k] != 0) {
                        c = updateOne(outputs[k], o, waveform[vols[k]], v.waveformSelect * 32, v.counter, v.frequency, v);
                    }
                }
                if (outs == 4) v.lastOut >>= 2;
                else if (outs == 2) v.lastOut >>= 1;
                v.counter = c;
            }
        }
    }
}
