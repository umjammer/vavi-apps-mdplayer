// FmDriverFmp.java — direct translation of fmdriver/fmdriver_fmp.c
// (FMP/PLAY6 music driver for PC-98 OPNA + PPZ8/PDZF).
// C structs become nested static classes; u8/u16 arithmetic is emulated with
// int fields masked through u8()/u16() where C would wrap around.

package mdplayer.lib.fmp.fmplayer98;


public class FmDriverFmp {

    //
    // external device callbacks (C: fmdriver_work function pointers)
    //

    public interface OpnaWriteReg {

        void opna_writereg(int addr, int data);
    }

    public interface OpnaReadReg {

        int opna_readreg(int addr);
    }

    public interface OpnaStatus {

        int opna_status(int flag);
    }

    public interface DriverInterrupt {

        void opna_interrupt();
    }

    public interface GetComment {

        String get_comment(int line);
    }

    // C: struct ppz8_functbl (ppz8.h)
    public interface Ppz8FuncTbl {

        void channel_play(int ch, int voice);

        void channel_stop(int ch);

        void channel_volume(int ch, int vol);

        void channel_freq(int ch, long freq);

        void channel_loopoffset(int ch, long startoff, long endoff); // C: uint32_t

        void channel_pan(int ch, int pan);
    }

    // C: struct fmdriver_work (only the parts fmp uses are modelled)
    public static class Work {

        public OpnaWriteReg opna_writereg;
        public OpnaReadReg opna_readreg;
        public OpnaStatus opna_status;
        public Object opna;
        public Ppz8FuncTbl ppz8_functbl;
        public Object ppz8;
        public Object driver;                    // C: struct driver_fmp *
        public DriverInterrupt driver_opna_interrupt;
        public GetComment get_comment;
        public boolean comment_mode_pmd;
        public char[][] pcmtype = new char[4][5];
        public char[][] pcmname = new char[4][9];
        public int ssg_noise_freq;
        public TrackStatus[] track_status = new TrackStatus[FMDRIVER_TRACK_NUM];
        public int loop_cnt;
        public int timerb;
        public int timerb_cnt;
        public int timerb_cnt_loop;
        public int loop_timerb_cnt;
        public boolean playing;
        public boolean paused;

        public Work() {
            // C: struct fmdriver_work embeds track_status[21] by value
            for (int i = 0; i < FMDRIVER_TRACK_NUM; i++) {
                track_status[i] = new TrackStatus();
            }
        }
    }

    // C: struct fmdriver_work_track_status
    public static class TrackStatus {

        public boolean playing;
        public int info;                        // FMDRIVER_TRACK_INFO_*
        public int ticks;
        public int ticks_left;
        public int key;
        public int actual_key;
        public int tonenum;
        public int volume;
        public int gate;
        public int detune;                      // int8
        public char[] status = new char[9];
        public boolean[] fmslotmask = new boolean[4];
        public int ppz8_ch;
        public boolean ssg_tone;
        public boolean ssg_noise;
    }

    //
    // C enums / constants
    //

    public static final int FMDRIVER_TRACK_FM_1 = 0;
    public static final int FMDRIVER_TRACK_FM_2 = 1;
    public static final int FMDRIVER_TRACK_FM_3 = 2;
    public static final int FMDRIVER_TRACK_FM_3_EX_1 = 3;
    public static final int FMDRIVER_TRACK_FM_3_EX_2 = 4;
    public static final int FMDRIVER_TRACK_FM_3_EX_3 = 5;
    public static final int FMDRIVER_TRACK_FM_4 = 6;
    public static final int FMDRIVER_TRACK_FM_5 = 7;
    public static final int FMDRIVER_TRACK_FM_6 = 8;
    public static final int FMDRIVER_TRACK_SSG_1 = 9;
    public static final int FMDRIVER_TRACK_SSG_2 = 10;
    public static final int FMDRIVER_TRACK_SSG_3 = 11;
    public static final int FMDRIVER_TRACK_ADPCM = 12;
    public static final int FMDRIVER_TRACK_PPZ8_1 = 13;
    public static final int FMDRIVER_TRACK_NUM = 21;

    public static final int FMDRIVER_TRACK_INFO_NORMAL = 0;
    public static final int FMDRIVER_TRACK_INFO_SSG = 1;
    public static final int FMDRIVER_TRACK_INFO_FM3EX = 2;
    public static final int FMDRIVER_TRACK_INFO_PPZ8 = 3;
    public static final int FMDRIVER_TRACK_INFO_PDZF = 4;
    public static final int FMDRIVER_TRACK_INFO_SSGEFF = 5;

    public static final int FMP_PART_FM_1 = 0;
    public static final int FMP_PART_FM_2 = 1;
    public static final int FMP_PART_FM_3 = 2;
    public static final int FMP_PART_FM_4 = 3;
    public static final int FMP_PART_FM_5 = 4;
    public static final int FMP_PART_FM_6 = 5;
    public static final int FMP_PART_FM_EX1 = 6;
    public static final int FMP_PART_FM_EX2 = 7;
    public static final int FMP_PART_FM_EX3 = 8;
    public static final int FMP_PART_PPZ8_1 = 9;
    public static final int FMP_PART_PPZ8_2 = 10;
    public static final int FMP_PART_PPZ8_3 = 11;
    public static final int FMP_PART_PPZ8_4 = 12;
    public static final int FMP_PART_PPZ8_5 = 13;
    public static final int FMP_PART_PPZ8_6 = 14;
    public static final int FMP_PART_PPZ8_7 = 15;
    public static final int FMP_PART_PPZ8_8 = 16;
    public static final int FMP_PART_RESERVED = 17;
    public static final int FMP_PART_SSG_1 = 18;
    public static final int FMP_PART_SSG_2 = 19;
    public static final int FMP_PART_SSG_3 = 20;
    public static final int FMP_PART_ADPCM = 21;
    public static final int FMP_PART_NUM = 22;

    public static final int FMP_RHYTHM_NUM = 6;

    public static final int FMP_DATA_FM_1 = 0;
    public static final int FMP_DATA_FM_2 = 1;
    public static final int FMP_DATA_FM_3 = 2;
    public static final int FMP_DATA_FM_4 = 3;
    public static final int FMP_DATA_FM_5 = 4;
    public static final int FMP_DATA_FM_6 = 5;
    public static final int FMP_DATA_SSG_1 = 6;
    public static final int FMP_DATA_SSG_2 = 7;
    public static final int FMP_DATA_SSG_3 = 8;
    public static final int FMP_DATA_RHYTHM = 9;
    public static final int FMP_DATA_ADPCM = 10;
    public static final int FMP_DATA_FM_EX1 = 11;
    public static final int FMP_DATA_FM_EX2 = 12;
    public static final int FMP_DATA_FM_EX3 = 13;
    public static final int FMP_DATA_NUM = 14;

    public static final int FMP_LFO_P = 0;
    public static final int FMP_LFO_Q = 1;
    public static final int FMP_LFO_R = 2;

    public static final int FMP_LFOWF_TRIANGLE = 0;
    public static final int FMP_LFOWF_SAWTOOTH = 1;
    public static final int FMP_LFOWF_SQUARE = 2;
    public static final int FMP_LFOWF_LINEAR = 3;
    public static final int FMP_LFOWF_STAIRCASE = 4;
    public static final int FMP_LFOWF_TRIANGLE2 = 5;
    public static final int FMP_LFOWF_RANDOM = 6;

    public static final int PDZF_ENV_ATT = 0;
    public static final int PDZF_ENV_DEC = 1;
    public static final int PDZF_ENV_REL = 2;
    public static final int PDZF_ENV_OFF = 3;
    public static final int PDZF_ENV_VOL_MIN = -15;

    public static final int FMP_COMMENT_BUFLEN = 256;

    static final class OPNA {

        static final int DTMUL = 0x30;
        static final int TL = 0x40;
        static final int KSAR = 0x50;
        static final int AMDR = 0x60;
        static final int SR = 0x70;
        static final int SLRR = 0x80;
        static final int SSGEG = 0x90;
        static final int FNUM1 = 0xa0;
        static final int BLKFNUM2 = 0xa4;
        static final int FBALG = 0xb0;
        static final int LRAMSPMS = 0xb4;
    }

    //
    // C structs (fmdriver_fmp.h)
    //

    static final class FmpLfo {

        int delay, speed, delay_cnt, speed_cnt, depth, depth_cnt;
        int rate, rate2;
        int waveform;
    }

    static final class FmpSsgEnv {

        int startvol, attack_rate, decay_rate, sustain_lv, sustain_rate, release_rate;
    }

    static final class FmpPartPit {

        int rate, delay, speed, speed_cnt;
        int target_freq, target_note;
    }

    static final class FmpPitPdzf {

        boolean on;
        int rate, delay, speed, speed_cnt;
        long target_freq;                       // uint32
        int target_note;
        long pitchdiff;                         // int32
    }

    static final class FmpPdzfEnvParam {

        int al;                                 // uint8
        int dd;                                 // int8
        int sr, rr;                             // uint8
    }

    static final class FmpPdzfEnvState {

        int status;                             // PDZF_ENV_*
        int cnt;                                // uint8
        int vol;                                // int8
    }

    static final class FmpPdzf {

        long loopstart32, loopend32;            // uint32
        int mode, ppz8_channel, voice, vol, prev_note;
        int pan;                                // int8
        FmpPdzfEnvParam env_param = new FmpPdzfEnvParam();
        FmpPdzfEnvState env_state = new FmpPdzfEnvState();
        boolean keyon;
        FmpPitPdzf pit = new FmpPitPdzf();
        long lfodiff;                           // int32
        long lastfreq;                          // uint32
    }

    static final class FmpPartFmAlfo {

        int delay, speed, delay_cnt, speed_cnt, depth, depth_cnt;
        int rate, rate_orig;
    }

    static final class FmpPartFmWlfo {

        int delay, speed, delay_cnt, speed_cnt, depth, depth_cnt;
        int rate, rate_orig;
        int rate_curr;
        int sync;
    }

    static final class FmpPartFm {

        int[] tone_tl = new int[4];
        FmpPartFmAlfo alfo = new FmpPartFmAlfo();
        FmpPartFmWlfo wlfo = new FmpPartFmWlfo();
        int hlfo_delay, hlfo_delay_cnt, hlfo_freq, hlfo_apms;
        int slot_mask;
        int[] slot_rel_vol = new int[4];
    }

    static final class FmpSsgEnvF {

        boolean ppz, noise, portamento, release, sustain, decay, attack;
    }

    static final class FmpPartSsg {

        int curr_vol;
        FmpSsgEnvF env_f = new FmpSsgEnvF();
        int octave;
        int vol;
        FmpSsgEnv env = new FmpSsgEnv();
        FmpSsgEnv envbak = new FmpSsgEnv();
    }

    static final class FmpPartAdpcm {

        int startaddr, endaddr, deltat;
    }

    static final class FmpLfoF {

        boolean mask, lfo, e, w, a, r, q, p;
    }

    static final class FmpPartStatus {

        boolean keyon, slur, tie_cont, off, lfo_sync, pitchbend, rest, tie;
    }

    static final class FmpPartType {

        boolean fm, fm_3, ssg, rhythm, adpcm;
    }

    static final class FmpPart {

        FmpLfoF lfo_f = new FmpLfoF();
        int default_len, current_vol, gate_cmp, tonelen_cnt, gate_cnt, actual_vol;
        int keyon_delay, keyon_delay_cnt, prev_note;
        FmpPartStatus status = new FmpPartStatus();
        int sync;
        int detune;                             // uint16
        FmpPartPit pit = new FmpPartPit();
        FmpLfo[] lfo = {new FmpLfo(), new FmpLfo(), new FmpLfo()};
        int actual_freq, prev_freq;
        int note_diff, tone;
        int ext_keyon;                          // uint16
        int pan_ams_pms, slot_vol_mask;
        int current_ptr, loop_ptr;              // uint16
        FmpPartType type = new FmpPartType();
        int part_bit;                           // uint16
        int opna_keyon_out, eff_chan;
        // C: union u
        FmpPartFm fm = new FmpPartFm();
        FmpPartSsg ssg = new FmpPartSsg();
        FmpPartAdpcm adpcm = new FmpPartAdpcm();
        int tonelen;
        FmpPdzf pdzf = new FmpPdzf();
        int index;                              // not in C: replaces pointer subtraction (part - &parts[0])
    }

    static final class FmpRhythm {

        int mask, len_cnt, default_len, tl_volume;
        int[] volumes = new int[6];
        int[] pans = new int[6];
        int sync;
        boolean status;
        FmpPart part = new FmpPart();
    }

    static final class FmpDataInfo {

        int[] partptr = new int[FMP_DATA_NUM];
        int[] loopptr = new int[FMP_DATA_NUM];
        int bar;
        int fmtoneptr, ssgtoneptr, adpcmptr;
        FmpDataInfoFlags flags = new FmpDataInfoFlags();
    }

    static final class FmpDataInfoFlags {

        boolean q, ppz, lfo_octave_fix;
    }

    static final class FmpStatus {

        boolean looped, stopped;
    }

    static final class FmpSync {

        int data, cnt;
    }

    static final class FmpPdzfGlobal {

        int mode;

        static final class Rhythm {

            int[] voice = new int[2];
            int pan;                              // int8
            int note;
            boolean enabled;
        }

        Rhythm[] rhythm = {new Rhythm(), new Rhythm()};
        int rhythm_current_note;
    }

    // C: struct driver_fmp
    public static final class DriverFmp {

        byte[] data;
        int datalen;
        int timerb;
        FmpSync sync = new FmpSync();
        FmpStatus status = new FmpStatus();
        int total_clocks;
        int clock_divider, fm_vol, loop_cnt, timerb_bak, ssg_mix, timer_ch3;
        int ssg_noise_freq, ssg_mix_se, se_proc;
        int loop_dec, loop_times, data_version, bar_tickcnt, fm3_slot_keyon, fm3_alg;
        int part_playing_bit, part_loop_bit;
        int[] ch3_se_freqdiff = new int[4];     // int16
        int adpcm_deltat, adpcm_c1;
        int[] adpcm_startaddr = new int[0x80];
        int[] adpcm_endaddr = new int[0x80];
        char[] ppz_name = new char[9];
        char[] pvi_name = new char[9];
        FmpPart[] parts = new FmpPart[FMP_PART_NUM];
        FmpRhythm rhythm = new FmpRhythm();
        FmpDataInfo datainfo = new FmpDataInfo();
        int rand71;
        FmpPdzfGlobal pdzf = new FmpPdzfGlobal();
        byte[][] comment = new byte[3][FMP_COMMENT_BUFLEN]; // C: uint8_t[3][256]

        public DriverFmp() {
            for (int i = 0; i < FMP_PART_NUM; i++) {
                parts[i] = new FmpPart();
                parts[i].index = i;                 // not in C: replaces pointer subtraction (part - &parts[0])
            }
        }
    }

    //
    // helpers (fmdriver_common.h equivalents)
    //

    static int u8(int v) {
        return v & 0xff;
    }

    static int u16(int v) {
        return v & 0xffff;
    }

    static long u32(long v) {
        return v & 0xffffffffL;
    }

    static int u8s8(int v) {
        return (v & 0x80) != 0 ? (v & 0xff) - 0x100 : (v & 0xff);
    }

    static int u16s16(int v) {
        return (v & 0x8000) != 0 ? (v & 0xffff) - 0x10000 : (v & 0xffff);
    }

    static int read16le(byte[] d, int off) {
        return u16(d[off] & 0xff | (d[off + 1] & 0xff) << 8);
    }

    static int data(DriverFmp fmp, int idx) {
        return fmp.data[idx] & 0xff;
    }

    static void data_set(DriverFmp fmp, int idx, int v) {
        fmp.data[idx] = (byte) u8(v);
    }

    // C: void fmdriver_fillpcmname(char name[9], const char *src)
    static void fillpcmname(char[] name, String src) {
        int i = 0;
        for (; i < 8 && i < src.length(); i++) name[i] = src.charAt(i);
        if (name[7] != 0) {
            i = 0;
            for (; i < 8; i++) name[i] = ' ';
        }
        name[i] = 0;
    }

    //
    // low level (fmdriver_fmp.c:5-815)
    //

    static int fmp_rand71(DriverFmp fmp) {
        // on real PC-98, read from I/O port 0x71 (8253 Timer)
        int val = fmp.rand71;
        fmp.rand71 = u8(val >> 1 | ((((val >> 7) ^ (val >> 5) ^ (val >> 4) ^ (val >> 3) ^ 1) & 1) << 7));
        return fmp.rand71;
    }

    static int fmp_part_cmdload(DriverFmp fmp, FmpPart part) {
        if (part.current_ptr >= fmp.datalen) {
            //exit(2);
            part.current_ptr = 0xffff;
            return 0x74;
        }
        return data(fmp, part.current_ptr++);
    }

    static int fmp_part_cmdload_rhythm(DriverFmp fmp, FmpPart part) {
        if (part.current_ptr >= fmp.datalen) {
            part.current_ptr = 0xffff;
            return 0x93;
        }
        return data(fmp, part.current_ptr++);
    }

    static int fmp_part_cmdload16(DriverFmp fmp, FmpPart part) {
        int val = fmp_part_cmdload(fmp, part);
        val |= fmp_part_cmdload(fmp, part) << 8;
        return u16(val);
    }

    static void fmp_part_fm_reg_write(Work work, FmpPart part, int addr, int data_) {
        int outaddr = part.opna_keyon_out & 0x3;
        if ((part.opna_keyon_out & 0x4) != 0) outaddr += 0x100;
        outaddr += addr;
        work.opna_writereg.opna_writereg(outaddr, data_);
    }

    // 30ec
    static int fmp_fm_freq(int note) {
        // 3106
        final int[] freqtab = {
                0x026a, 0x028f, 0x02b6, 0x02df, 0x030b, 0x0339,
                0x036a, 0x039e, 0x03d5, 0x0410, 0x044e, 0x048f,
        };
        return u16(freqtab[note % 0xc] + ((note / 0xc) << (3 + 8)));
    }

    static int fmp_ssg_octave(int note) {
        return note / 0xc;
    }

    static int fmp_ppz_freq(int note) {
        final int[] freqtab = {
                0x8000, 0x87a6, 0x8fb3, 0x9838, 0xa146, 0xaade,
                0xb4ff, 0xbfcc, 0xcb34, 0xd747, 0xe418, 0xf1a5,
        };
        return freqtab[note % 0xc];
    }

    // 311e
    static int fmp_part_ssg_freq(FmpPart part, int note) {
        // 315a
        final int[] freqtab = {
                0x0ee8, 0x0e12, 0x0d48, 0x0c89, 0x0bd5, 0x0b2b,
                0x0a8a, 0x09f3, 0x0964, 0x08dd, 0x085e, 0x07e6,
        };
        int freq = part.ssg.env_f.ppz ? fmp_ppz_freq(note) : freqtab[note % 0xc];
        return u16(part.detune + freq);
    }

    // 3172
    static int fmp_adpcm_freq(int note) {
        int[][] freqtab = {
                {0xdb22, 0xdd53, 0xdfa6, 0xe21c, 0xe4b7, 0xe777,
                        0xea65, 0xed7f, 0xf0c8, 0xf443, 0xf7f4, 0xfbdc},
                {0x0000, 0x0463, 0x0909, 0x0df6, 0x132d, 0x1864,
                        0x1e8a, 0x24bd, 0x2b4e, 0x3244, 0x39a3, 0x4173},
                {0x49ba, 0x527e, 0x5bc8, 0x65a0, 0x700d, 0x7b19,
                        0x86cc, 0x9336, 0xa057, 0xae42, 0xbd01, 0xcca2},
                {0xc8b4, 0xc9cc, 0xcaf5, 0xcc30, 0xcd7e, 0xcedf,
                        0xd056, 0xd1e3, 0xd387, 0xd544, 0xd71c, 0xd911},
        };
        int octave = note / 0xc;
        octave = (octave - 3) & 3;
        return freqtab[octave][note % 0xc];
    }

    static int fmp_pdzf_vol_clamp(int v, int ev) {
        int ret = v + u8s8(ev);
        if (ret < 0) ret = 0;
        if (ret > 0xf) ret = 0xf;
        return ret;
    }

    static void fmp_part_pdzf_vol_update(Work work, FmpPart part) {
        part.pdzf.vol = part.type.fm ? u8((0x7f - part.current_vol) & 0xf) : u8(part.current_vol - 1);
        if (part.pdzf.mode != 0) {
            int envvol = part.lfo_f.q ? u8s8(part.pdzf.env_state.vol) : 0;
            if (work.ppz8_functbl != null) {
                work.ppz8_functbl.channel_volume(
                        part.pdzf.ppz8_channel,
                        fmp_pdzf_vol_clamp(part.pdzf.vol, envvol)
                );
            }
        }
    }

    // 29e7
    static void fmp_part_fm_vol(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_pdzf_vol_update(work, part);
        int pvol = u8(part.actual_vol + u8(fmp.fm_vol));
        if ((pvol & 0x80) != 0) {
            if ((u8(fmp.fm_vol) & 0x80) != 0) {
                pvol = 0;
            } else {
                pvol = 0x7f;
            }
        }
        for (int s = 0; s < 4; s++) {
            // 2a16
            if ((part.slot_vol_mask & (1 << s)) == 0) continue;
            int svol = u8(pvol - u8(part.fm.slot_rel_vol[s]));
            if ((svol & 0x80) != 0) {
                if ((u8(part.fm.slot_rel_vol[s]) & 0x80) != 0) {
                    svol = 0x7f;
                } else {
                    svol = 0;
                }
            }
            // 2a31

            if (fmp.data_version >= 6) {
                svol = u8(svol + part.fm.tone_tl[s]);
                if ((svol & 0x80) != 0) svol = 0x7f;
            }

            if ((part.fm.slot_mask & (1 << s)) == 0) {
                fmp_part_fm_reg_write(work, part, OPNA.TL + 4 * s, svol);
            }
        }
    }

    // 3273
    static void fmp_set_timer_ch3(Work work, DriverFmp fmp) {
        work.opna_writereg.opna_writereg(0x27, fmp.timer_ch3 | 0x2a);
    }

    // 326a
    static void fmp_set_tempo(Work work, DriverFmp fmp) {
        work.opna_writereg.opna_writereg(0x26, fmp.timerb);
        fmp_set_timer_ch3(work, fmp);
    }

    // 2979
    static void fmp_part_keyoff_fm(Work work, DriverFmp fmp, FmpPart part) {
        // 2979
        int out = part.opna_keyon_out;
        if (part.type.fm_3) {
            fmp.fm3_slot_keyon &= (part.fm.slot_mask | 0x0f);
            out |= fmp.fm3_slot_keyon;
        }
        work.opna_writereg.opna_writereg(0x28, out);
    }

    // 2961
    static void fmp_part_keyoff(Work work, DriverFmp fmp, FmpPart part) {
        part.ext_keyon = 0;
        part.status.tie_cont = false;
        if (part.type.adpcm) return;
        if (!part.type.ssg) {
            fmp_part_keyoff_fm(work, fmp, part);
        } else {
            // 29a9
            part.ssg.curr_vol = 0xff;
            if (part.ssg.env.release_rate == 0) part.actual_vol = 0;
            part.ssg.env_f.portamento = true;
            part.ssg.env_f.attack = false;
        }
        if (part.pdzf.mode != 0) {
            part.pdzf.keyon = false;
            if (part.lfo_f.q && part.pdzf.env_param.rr != 0) {
                part.pdzf.env_state.status = PDZF_ENV_REL;
                part.pdzf.env_state.cnt = part.pdzf.env_param.rr;
            } else {
                part.pdzf.env_state.status = PDZF_ENV_OFF;
                if (work.ppz8_functbl != null) {
                    work.ppz8_functbl.channel_stop(part.pdzf.ppz8_channel);
                }
            }
        }
    }

    // 1fc8
    static boolean fmp_cmd62_tempo(Work work, DriverFmp fmp, FmpPart part) {
        int tempo = fmp_part_cmdload(fmp, part);
        fmp.timerb_bak = tempo;
        fmp.timerb = tempo;
        work.timerb = fmp.timerb;
        fmp_set_tempo(work, fmp);
        return true;
    }

    // 2067
    static boolean fmp_cmd63_vol_d_fm(Work work, DriverFmp fmp, FmpPart part) {
        int vol = fmp_part_cmdload(fmp, part);
        part.current_vol = vol;
        part.actual_vol = vol;
        fmp_part_fm_vol(work, fmp, part);
        return true;
    }

    static void fmp_ssg_ppz8_pdzf_mode_update(Work work, DriverFmp fmp, FmpPart part) {
        int prev_mode = part.pdzf.mode;
        int mask = 9 << part.opna_keyon_out;
        if ((fmp.ssg_mix & mask) == mask) {
            part.ssg.env_f.ppz = true;
            part.pdzf.mode = 0;
        } else {
            part.ssg.env_f.ppz = false;
            if (fmp.pdzf.mode == 2) {
                part.pdzf.mode =
                        (part.ssg.envbak.startvol != 0 || part.ssg.envbak.attack_rate != 0)
                                ? 0 : 2;
            }
        }
        if (prev_mode != 0 && part.pdzf.mode == 0) {
            part.pdzf.keyon = false;
            if (work.ppz8_functbl != null) {
                work.ppz8_functbl.channel_stop(part.pdzf.ppz8_channel);
            }
        }
    }

    // 23a2
    static boolean fmp_cmd63_mix_ssg(Work work, DriverFmp fmp, FmpPart part) {
        int val = fmp_part_cmdload(fmp, part);
        if ((val & 0x80) != 0) {
            // 23a6
            fmp.ssg_mix &= val;
            //fmp.ssg_mix_se &= val;
            val = fmp_part_cmdload(fmp, part);
            fmp.ssg_mix |= val;
            //fmp.ssg_mix_se |= val;

            fmp_ssg_ppz8_pdzf_mode_update(work, fmp, part);
            // 23e4
            work.opna_writereg.opna_writereg(0x07, fmp.ssg_mix);
            // 23ec
        } else {
            // 23f7
            fmp_part_cmdload(fmp, part);
            fmp_part_cmdload16(fmp, part);
            // TODO: PPZ
        }
        return true;
    }

    // 2574
    static boolean fmp_cmd63_vol_d_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        int vol = fmp_part_cmdload(fmp, part);
        part.current_vol = vol;
        part.actual_vol = vol;
        work.opna_writereg.opna_writereg(0x10b, vol);
        return true;
    }

    // 1fd9
    static boolean fmp_cmd64_loop(Work work, DriverFmp fmp, FmpPart part) {
        int loop = fmp_part_cmdload(fmp, part);
        loop = u8(loop - 1);
        if (loop != 0) {
            data_set(fmp, part.current_ptr - 1, loop);
            int ptr_diff = fmp_part_cmdload16(fmp, part);
            part.current_ptr = u16(part.current_ptr - ptr_diff);
        } else {
            part.current_ptr = u16(part.current_ptr + 3);
            if (part.current_ptr < fmp.datalen) {
                data_set(fmp, part.current_ptr - 4, data(fmp, part.current_ptr - 1));
            }
        }
        return true;
    }

    // 1fee
    static boolean fmp_cmd65_loopend(Work work, DriverFmp fmp, FmpPart part) {
        int ptr_diff = fmp_part_cmdload16(fmp, part);
        if ((part.current_ptr + ptr_diff - 4) >= fmp.datalen) {
            part.current_ptr = 0xffff;
        } else if (data(fmp, part.current_ptr + ptr_diff - 4) == 1) {
            part.current_ptr = u16(part.current_ptr + ptr_diff);
            data_set(fmp, part.current_ptr - 4, data(fmp, part.current_ptr - 1));
        }
        return true;
    }

    // 1fff
    static boolean fmp_cmd66_tie(Work work, DriverFmp fmp, FmpPart part) {
        part.status.tie = true;
        part.status.slur = false;
        return true;
    }

    // 200f
    static boolean fmp_cmd67_q(Work work, DriverFmp fmp, FmpPart part) {
        //TODO
        if (fmp.datainfo.flags.q) {
            part.gate_cnt = fmp_part_cmdload(fmp, part);
        } else {
            part.gate_cmp = fmp_part_cmdload(fmp, part);
        }
        return true;
    }

    static long fmp_ppz8_note_freq(int note) {
        long freq = fmp_ppz_freq(note);
        int octave = note / 0xc;
        if (octave > 4) {
            freq = u32(freq << (octave - 4));
        } else {
            freq >>= (4 - octave);
        }
        return freq;
    }

    // 201e
    static boolean fmp_cmd68_pitchbend(Work work, DriverFmp fmp, FmpPart part) {
        int note = fmp_part_cmdload(fmp, part);
        note = u8(note + part.note_diff);
        if (note > 0x60) note = 0;
        part.pit.target_note = note;
        int freq;
        if (!part.type.ssg) {
            freq = fmp_fm_freq(note);
        } else {
            freq = fmp_part_ssg_freq(part, note) >> fmp_ssg_octave(note);
        }
        part.pit.target_freq = freq;
        part.pit.delay = fmp_part_cmdload(fmp, part);
        part.pit.speed = fmp_part_cmdload(fmp, part);
        part.pit.speed_cnt = part.pit.speed;

        part.pdzf.pit.target_note = note;
        part.pdzf.pit.target_freq = fmp_ppz8_note_freq(note);
        part.pdzf.pit.delay = part.pit.delay;
        part.pdzf.pit.speed = part.pit.speed;
        part.pdzf.pit.speed_cnt = part.pit.speed_cnt;
        int rate = fmp_part_cmdload(fmp, part);
        part.pdzf.pit.rate = rate;
        if (!part.type.fm) rate = u8(-rate);
        part.pit.rate = rate;
        part.status.pitchbend = true;
        part.pdzf.pit.on = true;
        part.pdzf.pit.pitchdiff = 0;
        return true;
    }

    // 25e3
    static boolean fmp_cmd68_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_cmdload(fmp, part);
        return true;
    }

    // 205d
    static boolean fmp_cmd69_vol_fm(Work work, DriverFmp fmp, FmpPart part) {
        final int[] voltbl = {
                64, 59, 56, 52, 48, 42, 40, 37,
                34, 32, 29, 26, 24, 21, 18, 16,
        };
        int index = fmp_part_cmdload(fmp, part);
        int vol = (index < 16) ? voltbl[index] : 0x7f;
        part.current_vol = vol;
        part.actual_vol = vol;
        fmp_part_fm_vol(work, fmp, part);
        return true;
    }

    // 2362
    static void fmp_part_ppz8_vol(Work work, FmpPart part) {
        int vol = u8(part.current_vol - 1);
        if (vol > 0xf) vol = 0xf;
        if (work.ppz8_functbl != null) {
            work.ppz8_functbl.channel_volume(part.opna_keyon_out, vol);
        }
    }

    // 234d
    static void fmp_part_ssg_vol(Work work, FmpPart part) {
        fmp_part_pdzf_vol_update(work, part);
        if (!part.ssg.env_f.ppz) {
            // 2353
            int vol = part.current_vol;
            part.ssg.vol = ((vol - 1) << 8) / vol;
        } else {
            fmp_part_ppz8_vol(work, part);
        }
    }

    // 2348
    static boolean fmp_cmd69_vol_ssg(Work work, DriverFmp fmp, FmpPart part) {
        part.current_vol = u8(fmp_part_cmdload(fmp, part) + 1);
        // added to prevent zero division
        if (part.current_vol == 0) part.current_vol = 1;
        fmp_part_ssg_vol(work, part);
        return true;
    }

    static boolean fmp_cmd69_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        // 205d: invalid command for adpcm part
        fmp_part_cmdload(fmp, part);
        return true;
    }

    static void fmp_part_fm_relvol(Work work, DriverFmp fmp, FmpPart part, int vol) {
        int newvol = u8(part.current_vol - vol);
        if ((newvol & 0x80) != 0) {
            newvol = ((u8(vol) & 0x80) != 0) ? 0x7f : 0;
        }
        part.current_vol = newvol;
        part.actual_vol = newvol;
        fmp_part_fm_vol(work, fmp, part);
    }

    // 2080
    static boolean fmp_cmd6a_voldec_fm(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_fm_relvol(work, fmp, part, -3);
        return true;
    }

    // 2086
    static boolean fmp_cmd6b_volinc_fm(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_fm_relvol(work, fmp, part, 3);
        return true;
    }

    // 238a
    static boolean fmp_cmd6a_voldec_ssg(Work work, DriverFmp fmp, FmpPart part) {
        if (part.current_vol > 1) part.current_vol--;
        if (part.current_vol == 0) part.current_vol = 1;
        fmp_part_ssg_vol(work, part);
        return true;
    }

    // 2396
    static boolean fmp_cmd6b_volinc_ssg(Work work, DriverFmp fmp, FmpPart part) {
        if (part.current_vol < 0x10) part.current_vol++;
        fmp_part_ssg_vol(work, part);
        return true;
    }

    // 25f5
    static void fmp_part_adpcm_relvol(Work work, FmpPart part, int vol) {
        int relvol = u8(vol);
        if ((u8(vol) & 0x80) != 0) relvol |= 0xff00;
        int newvol = u16(part.current_vol + relvol);
        if ((newvol & 0x100) != 0) {
            newvol = ((u8(vol) & 0x80) != 0) ? 0 : 0xff;
        }
        part.current_vol = u8(newvol);
        part.actual_vol = u8(newvol);
        work.opna_writereg.opna_writereg(0x10b, newvol);
    }

    // 259e
    static boolean fmp_cmd6a_voldec_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_adpcm_relvol(work, part, -3);
        return true;
    }

    // 259e
    static boolean fmp_cmd6b_volinc_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_adpcm_relvol(work, part, 3);
        return true;
    }

    // 208c
    static boolean fmp_cmd6c_kondelay(Work work, DriverFmp fmp, FmpPart part) {
        part.keyon_delay = fmp_part_cmdload(fmp, part);
        return true;
    }

    // 2090
    static boolean fmp_cmd6d_detune(Work work, DriverFmp fmp, FmpPart part) {
        int detune = fmp_part_cmdload(fmp, part);
        if ((detune & 0x80) != 0) detune |= 0xff00;
        part.detune = detune;
        return true;
    }

    // 2095
    static boolean fmp_cmd6e_poke(Work work, DriverFmp fmp, FmpPart part) {
        int port = fmp_part_cmdload(fmp, part);
        int data_ = fmp_part_cmdload(fmp, part);
        // 3222?
        if ((part.opna_keyon_out & 0x04) != 0) port |= 0x100;
        work.opna_writereg.opna_writereg(port, data_);
        return true;
    }

    // 20b7
    static void fmp_part_sync(FmpPart part) {
        if (part.sync != 1) part.sync = 0;
    }

    // 209e
    static boolean fmp_cmd6f_sync(Work work, DriverFmp fmp, FmpPart part) {
        // sync
        // command S{channels}
        int val = fmp_part_cmdload(fmp, part);
        if ((val & 0x80) == 0) {
            for (int i = 0; i < 3; i++) {
                if ((val & (1 << i)) != 0) fmp_part_sync(fmp.parts[FMP_PART_FM_1 + i]);
            }
            for (int i = 0; i < 3; i++) {
                if ((val & (1 << (i + 3))) != 0) fmp_part_sync(fmp.parts[FMP_PART_SSG_1 + i]);
            }
        } else {
            for (int i = 0; i < 3; i++) {
                if ((val & (1 << i)) != 0) fmp_part_sync(fmp.parts[FMP_PART_FM_4 + i]);
            }
            if ((val & (1 << 3)) != 0) fmp_part_sync(fmp.parts[FMP_PART_ADPCM]);
            if ((val & (1 << 4)) != 0) {
                if (fmp.rhythm.sync != 1) fmp.rhythm.sync = 0;
            }
        }
        return true;
    }

    // 20eb
    static boolean fmp_cmd70_wait(Work work, DriverFmp fmp, FmpPart part) {
        // command W
        part.sync = 2;
        return false;
    }

    // 20f6
    static boolean fmp_cmd71_tone_fm(Work work, DriverFmp fmp, FmpPart part) {
        int tone = fmp_part_cmdload(fmp, part);
        part.tone = tone;
        for (int i = 0; i < 4; i++) {
            if ((part.fm.slot_mask & (1 << i)) != 0) continue;
            fmp_part_fm_reg_write(work, part, OPNA.SLRR + 4 * i, 0x0f);
        }
        for (int i = 0; i < 4; i++) {
            part.fm.slot_rel_vol[i] = 0;
        }
        // 211b
        int fmtoneptr = u16(fmp.datainfo.fmtoneptr + (tone * 25));
        for (int i = 0; i < 4; i++) {
            part.fm.tone_tl[i] = data(fmp, fmtoneptr + 4 + i);
        }
        for (int p = 0; p < 6; p++) {
            for (int s = 0; s < 4; s++) {
                if ((part.fm.slot_mask & (1 << s)) != 0) continue;
                fmp_part_fm_reg_write(work, part,
                        OPNA.DTMUL + (p * 0x10) + 4 * s,
                        data(fmp, fmtoneptr + (p * 4) + s));
            }
        }
        int fbalg = data(fmp, fmtoneptr + 0x18);
        // 2160
        if (part.type.fm_3) {
            if ((part.fm.slot_mask & 1) != 0) {
                fbalg = (fbalg & 0x38) | (fmp.fm3_alg & 0x07);
            }
        }
        fmp_part_fm_reg_write(work, part, OPNA.FBALG, fbalg);
        if (part.type.fm_3) {
            fmp.fm3_alg = fbalg & 0x07;
        }
        int alg = fbalg & 0x7;
        final int[] alg_vol_tbl = {
                0x8, 0x8, 0x8, 0x8, 0xc, 0xe, 0xe, 0xf,
        };
        part.slot_vol_mask = alg_vol_tbl[alg];
        fmp_part_fm_vol(work, fmp, part);
        return true;
    }

    // 2458
    static void fmp_envreset_ssg(FmpPart part) {
        part.ssg.env.startvol = part.ssg.envbak.startvol;
        part.ssg.env.attack_rate = part.ssg.envbak.attack_rate;
        part.ssg.env.decay_rate = part.ssg.envbak.decay_rate;
        part.ssg.env.sustain_lv = part.ssg.envbak.sustain_lv;
        part.ssg.env.sustain_rate = part.ssg.envbak.sustain_rate;
        part.ssg.env.release_rate = part.ssg.envbak.release_rate;
    }

    // 2458
    static boolean fmp_cmd71_envreset_ssg(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_cmdload(fmp, part);
        fmp_envreset_ssg(part);
        return true;
    }

    // 25a8
    static boolean fmp_cmd71_tone_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        int tone = fmp_part_cmdload(fmp, part);
        part.tone = tone;
        if ((tone & 0x80) == 0) {
            // 25b4
            int adpcmptr = u16(fmp.datainfo.adpcmptr + 6 * tone);
            if (adpcmptr + 6 <= fmp.datalen) {
                part.adpcm.startaddr = read16le(fmp.data, adpcmptr + 0);
                part.adpcm.endaddr = read16le(fmp.data, adpcmptr + 2);
                part.adpcm.deltat = read16le(fmp.data, adpcmptr + 4);
            }
        } else {
            // 25cc
            tone &= 0x7f;
            part.adpcm.startaddr = fmp.adpcm_startaddr[tone];
            part.adpcm.endaddr = fmp.adpcm_endaddr[tone];
            part.adpcm.deltat = fmp.adpcm_deltat;
        }
        return true;
    }

    // 1fbc
    static boolean fmp_cmd72_deflen(Work work, DriverFmp fmp, FmpPart part) {
        part.default_len = fmp_part_cmdload(fmp, part);
        return true;
    }

    // 1fac
    static boolean fmp_cmd73_relvol_fm(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_fm_relvol(work, fmp, part, fmp_part_cmdload(fmp, part));
        return true;
    }

    // 2424
    static boolean fmp_cmd73_noise_ssg(Work work, DriverFmp fmp, FmpPart part) {
        // TODO: ignoring se flag
        int val = fmp_part_cmdload(fmp, part);
        part.ssg.env_f.noise = true;
        if ((val & 0x80) != 0) {
            part.ssg.env_f.noise = false;
        } else {
            fmp.ssg_noise_freq = val;
            work.opna_writereg.opna_writereg(0x06, val);
        }
        return true;
    }

    // 25f5
    static boolean fmp_cmd73_relvol_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        fmp_part_adpcm_relvol(work, part, fmp_part_cmdload(fmp, part));
        return true;
    }

    // 2466
    static boolean fmp_cmd74_loop(Work work, DriverFmp fmp, FmpPart part) {
        // TODO: se flag
        fmp.part_loop_bit = u16(fmp.part_loop_bit & ~part.part_bit);
        if (fmp.part_loop_bit == 0) {
            fmp.loop_dec = u8(fmp.loop_dec - 1);
            if (fmp.loop_dec == 0) {
                fmp.status.looped = true;
                // al=2; 1b64();
            }
            // 248c
            fmp.loop_cnt = u8(fmp.loop_cnt + 1);
            work.loop_cnt = fmp.loop_cnt;
            work.timerb_cnt_loop = 0;
            fmp.part_loop_bit = fmp.part_playing_bit;
            // al=2; 1b64();
        }
        // 24a2
        int ptr = part.loop_ptr;
        if (ptr != 0xffff) {
            part.current_ptr = ptr;
            return true;
        } else {
            fmp.part_loop_bit = u16(fmp.part_loop_bit & ~part.part_bit);
            fmp.part_playing_bit = u16(fmp.part_playing_bit & ~part.part_bit);
            if (fmp.part_playing_bit == 0) {
                // 24bc
                // 3e16();
                fmp.status.stopped = true;
                fmp.status.looped = true;
                work.loop_cnt = 0xff; // C: work->loop_cnt = -1 (uint8)
            }
            // 24f0
            if (!part.type.rhythm) {
                part.prev_note = 0x61; // rest
                part.pdzf.prev_note = 0x61;
                part.status.off = true;
                if (part.type.ssg) {
                    part.actual_vol = 0;
                    // 0x6a?
                }
                fmp_part_keyoff(work, fmp, part);
            } else {
                // 2512
                fmp.rhythm.status = true; // C: fmp->rhythm.status = 1 (bool)
            }
            return false;
        }
    }

    // 22e0
    static boolean fmp_cmd75_lfo(Work work, DriverFmp fmp, FmpPart part) {
        int val = fmp_part_cmdload(fmp, part);
        if ((val & 0x80) != 0) {
            // LFO on/off
            // MD/S command
            // 2313
            boolean set = (val & 0x40) != 0;
            if ((val & (1 << 0)) != 0) part.lfo_f.e = set;
            if ((val & (1 << 1)) != 0) part.lfo_f.w = set;
            if ((val & (1 << 2)) != 0) part.lfo_f.a = set;
            if ((val & (1 << 3)) != 0) part.lfo_f.r = set;
            if ((val & (1 << 4)) != 0) part.lfo_f.q = set;
            if ((val & (1 << 5)) != 0) part.lfo_f.p = set;
            if (!set) {
                part.pdzf.lfodiff = 0;
                if (!part.type.fm) {
                    part.actual_freq = fmp_part_ssg_freq(part, part.prev_note);
                    part.prev_freq = 0;
                } else {
                    part.actual_freq = fmp_fm_freq(part.prev_note);
                    part.prev_freq = 0;
                }
            } else {
                if (part.lfo_f.e) part.lfo_f.a = false;
            }
        } else {
            // 22e4
            // EON/EOFF (FM3)
            if ((val & 0x40) != 0) {
                // 22f1
                fmp.timer_ch3 = u8(fmp.timer_ch3 | 0x40);
                if ((val & 0x20) != 0) {
                    fmp.ch3_se_freqdiff[0] = u8s8(fmp_part_cmdload(fmp, part));
                    fmp.ch3_se_freqdiff[1] = u8s8(fmp_part_cmdload(fmp, part));
                    fmp.ch3_se_freqdiff[2] = u8s8(fmp_part_cmdload(fmp, part));
                    fmp.ch3_se_freqdiff[3] = u8s8(fmp_part_cmdload(fmp, part));
                }
            } else {
                // 22e9
                fmp.timer_ch3 = u8(fmp.timer_ch3 & 0x3f);
            }
            fmp_set_timer_ch3(work, fmp);
        }
        return true;
    }

    // 2fa2
    static void fmp_init_lfo(FmpLfo lfo) {
        lfo.delay_cnt = lfo.delay;
        lfo.speed_cnt = 1;
        lfo.depth_cnt = lfo.depth >> 1;
        int rate2 = u16s16(lfo.rate);
        if (lfo.waveform != FMP_LFOWF_TRIANGLE) {
            rate2 = u16s16(rate2 * lfo.depth); // C: int16 wrap
            // 2fc4
            if (lfo.waveform == FMP_LFOWF_STAIRCASE) {
                rate2 >>= 1;
                lfo.depth_cnt = 1;
            }
        }
        // 2fd0
        if (lfo.waveform == FMP_LFOWF_RANDOM) {
            rate2 = 0;
        }
        // 2fd8
        lfo.rate2 = u16(rate2);
    }

    // 2f84
    static void fmp_part_init_lfo_pqr(FmpPart part) {
        if (part.lfo_f.p) fmp_init_lfo(part.lfo[FMP_LFO_P]);
        if (part.lfo_f.q) fmp_init_lfo(part.lfo[FMP_LFO_Q]);
        if (part.lfo_f.r) fmp_init_lfo(part.lfo[FMP_LFO_R]);
    }

    // 21a6
    static void fmp_cmd_lfo(DriverFmp fmp, FmpPart part, FmpLfo lfo) {
        lfo.delay = fmp_part_cmdload(fmp, part);
        lfo.speed = fmp_part_cmdload(fmp, part);
        int rate = fmp_part_cmdload(fmp, part);
        if ((rate & 0x80) != 0) rate |= 0xff00;
        lfo.rate = u16(rate);
        lfo.rate2 = u16(rate);
        lfo.depth = fmp_part_cmdload(fmp, part);
        lfo.waveform = fmp_part_cmdload(fmp, part);
        if (lfo.waveform == 6) {
            lfo.rate = u16((lfo.rate & 0xff) * lfo.depth);
        }
        part.lfo_f.lfo = true;
        fmp_part_init_lfo_pqr(part);
    }

    // 21a1
    static boolean fmp_cmd76_lfo_p(Work work, DriverFmp fmp, FmpPart part) {
        part.lfo_f.p = true;
        fmp_cmd_lfo(fmp, part, part.lfo[FMP_LFO_P]);
        return true;
    }

    // 21d0
    static boolean fmp_cmd77_lfo_q(Work work, DriverFmp fmp, FmpPart part) {
        part.lfo_f.q = true;
        FmpLfo lfo = part.lfo[FMP_LFO_Q];
        fmp_cmd_lfo(fmp, part, lfo);
        part.pdzf.env_param.rr = u8(lfo.delay - 2);
        part.pdzf.env_param.sr = lfo.speed;
        part.pdzf.env_param.dd = u8s8(lfo.rate); // C: int8 dd = u16s16(lfo->rate)
        part.pdzf.env_param.al = lfo.depth;
        return true;
    }

    // 21da
    static boolean fmp_cmd78_lfo_r(Work work, DriverFmp fmp, FmpPart part) {
        part.lfo_f.r = true;
        FmpLfo lfo = part.lfo[FMP_LFO_R];
        fmp_cmd_lfo(fmp, part, lfo);
        if (part.pdzf.mode != 2 || lfo.depth == 0) {
            part.pdzf.voice = lfo.speed;
            if (part.pdzf.mode == 2 && lfo.delay != 2) {
                int upan = u8(lfo.delay - 2);
                if (upan < 10) {
                    part.pdzf.pan = u8s8(upan - 5);
                }
            } else {
                int pan = u8s8(lfo.rate);
                if (pan < -4) pan = -4;
                if (pan > 4) pan = 4;
                part.pdzf.pan = pan;
            }
        }
        return true;
    }

    static void fmp_pdzf_loop_freq(Work work, DriverFmp fmp, FmpPart part,
                                   int d0, int d1, int d2, int d3) {
        if (part.pdzf.mode == 0) return;
        if (part.pdzf.mode != 2 || part.lfo[2].depth == 0) {
            long start = ((long) d0 << 8) | d1;
            long end = ((long) d2 << 8) | d3;
            if (start == 0xffff) start = 0xffffffffL; // C: (uint32_t)-1
            if (end == 0xffff) end = 0xffffffffL;
            if (start != 0xffffffffL && end != 0xffffffffL) {
                if (start >= end) {
                    start = 0xffffffffL;
                    end = 0xffffffffL;
                }
            }
            if (work.ppz8_functbl != null) {
                work.ppz8_functbl.channel_loopoffset(
                        part.pdzf.ppz8_channel, start, end);
            }
        }
        if (part.pdzf.mode == 2) {
            if (part.lfo[2].depth == 1 || part.lfo[2].depth == 2) {
                long addr = ((long) d0) << 24;
                addr |= ((long) d1) << 16;
                addr |= ((long) d2) << 8;
                addr |= d3;
                if (part.lfo[2].depth == 1) {
                    part.pdzf.loopstart32 = u32(addr);
                } else {
                    part.pdzf.loopend32 = u32(addr);
                }
                if (work.ppz8_functbl != null) {
                    work.ppz8_functbl.channel_loopoffset(
                            part.pdzf.ppz8_channel,
                            part.pdzf.loopstart32, part.pdzf.loopend32);
                }
            }
        }
    }

    static boolean fmp_cmd79_lfo_a_fm(Work work, DriverFmp fmp, FmpPart part) {
        part.lfo_f.a = true;
        part.lfo_f.e = false;
        int v = fmp_part_cmdload(fmp, part);
        part.fm.alfo.delay = v;
        part.fm.alfo.delay_cnt = v;
        v = fmp_part_cmdload(fmp, part);
        part.fm.alfo.speed = v;
        part.fm.alfo.speed_cnt = v;
        v = fmp_part_cmdload(fmp, part);
        part.fm.alfo.rate = v;
        part.fm.alfo.rate_orig = v;
        v = fmp_part_cmdload(fmp, part);
        part.fm.alfo.depth = v;
        part.fm.alfo.depth_cnt = v;
        fmp_pdzf_loop_freq(work, fmp, part,
                part.fm.alfo.delay, part.fm.alfo.speed,
                part.fm.alfo.rate, part.fm.alfo.depth);
        return true;
    }

    // 244f
    static boolean fmp_cmd79_env_ssg(Work work, DriverFmp fmp, FmpPart part) {
        part.ssg.envbak.startvol = fmp_part_cmdload(fmp, part);
        part.ssg.envbak.attack_rate = fmp_part_cmdload(fmp, part);
        part.ssg.envbak.decay_rate = fmp_part_cmdload(fmp, part);
        part.ssg.envbak.sustain_lv = fmp_part_cmdload(fmp, part);
        part.ssg.envbak.sustain_rate = fmp_part_cmdload(fmp, part);
        part.ssg.envbak.release_rate = fmp_part_cmdload(fmp, part);
        fmp_envreset_ssg(part);
        fmp_ssg_ppz8_pdzf_mode_update(work, fmp, part);
        fmp_pdzf_loop_freq(work, fmp, part,
                part.ssg.envbak.decay_rate,
                part.ssg.envbak.sustain_lv,
                part.ssg.envbak.sustain_rate,
                part.ssg.envbak.release_rate);
        return true;
    }

    // 2009
    static boolean fmp_cmd7a_tie(Work work, DriverFmp fmp, FmpPart part) {
        part.status.tie = true;
        part.status.slur = true;
        return true;
    }

    // 1f9e
    static boolean fmp_cmd7b_transpose(Work work, DriverFmp fmp, FmpPart part) {
        int val = fmp_part_cmdload(fmp, part);
        if (val != 0) part.note_diff = u8(part.note_diff + val);
        else part.note_diff = 0;
        return true;
    }

    // 2229
    static void fmp_part_write_pan(Work work, FmpPart part) {
        fmp_part_fm_reg_write(work, part, OPNA.LRAMSPMS, part.pan_ams_pms);
    }

    static void fmp_fm_pdzf_mode_update(Work work, DriverFmp fmp, FmpPart part) {
        int prev_mode = part.pdzf.mode;
        part.pdzf.mode = (part.fm.slot_mask == 0xff) ? fmp.pdzf.mode : 0;
        if (prev_mode != 0 && part.pdzf.mode == 0) {
            part.pdzf.keyon = false;
            if (work.ppz8_functbl != null) {
                work.ppz8_functbl.channel_stop(part.pdzf.ppz8_channel);
            }
        }
    }

    // 2206
    static boolean fmp_cmd7c_lfo_pan_fm(Work work, DriverFmp fmp, FmpPart part) {
        int val1 = fmp_part_cmdload(fmp, part);
        if ((val1 & 0x01) != 0) {
            int val2 = fmp_part_cmdload(fmp, part);
            int val3 = fmp_part_cmdload(fmp, part);
            if ((val3 & 0x80) != 0) {
                if ((val3 & 0x20) != 0) {
                    // 229b
                    // HLFO delay
                    // 7c 01 val a0: DH
                    part.fm.hlfo_delay = val2;
                } else {
                    // 227c
                    // HLFO on/off
                    // 7c 01 00 c0: SH1/MDH1: HLFO ON
                    // 7c 01 00 80: SH0/MDH0: HLFO OFF
                    val3 &= 0x7f;
                    val3 >>= 3;
                    part.fm.hlfo_freq = u8((part.fm.hlfo_freq & 0xf7) | val3);
                    work.opna_writereg.opna_writereg(0x22, part.fm.hlfo_freq);
                    if (val3 == 0) {
                        part.pan_ams_pms = u8(part.pan_ams_pms & 0xc0);
                        fmp_part_write_pan(work, part);
                    }
                }
            } else {
                // 226b
                // HLFO parameters
                // 7c 01 val2 val3 val4: MH
                part.fm.hlfo_delay = val2;
                part.fm.hlfo_freq = u8(val3 | 0x08);
                part.fm.hlfo_apms = fmp_part_cmdload(fmp, part);
            }
        } else {
            // 220a
            if ((val1 & 0x02) != 0) {
                // 229f
                // LFO W settings
                // 7c 02 xx xx xx xx xx: MW
                part.lfo_f.w = true;
                int val = fmp_part_cmdload(fmp, part);
                part.fm.wlfo.delay = val;
                part.fm.wlfo.delay_cnt = val;
                val = fmp_part_cmdload(fmp, part);
                part.fm.wlfo.speed = val;
                part.fm.wlfo.speed_cnt = val;
                val = fmp_part_cmdload(fmp, part);
                part.fm.wlfo.rate = val;
                part.fm.wlfo.rate_orig = val;
                part.fm.wlfo.rate_curr = 0;
                val = fmp_part_cmdload(fmp, part);
                part.fm.wlfo.depth = val;
                part.fm.wlfo.depth_cnt = val;
                val = fmp_part_cmdload(fmp, part);
                part.fm.wlfo.sync = val;

                int pdzf_i = part.index - FMP_PART_FM_EX1; // C: pointer subtraction
                if (pdzf_i == 1 || pdzf_i == 2) {
                    FmpPdzfGlobal.Rhythm pr = fmp.pdzf.rhythm[pdzf_i - 1];
                    pr.voice[0] = part.fm.wlfo.delay;
                    pr.voice[1] = part.fm.wlfo.speed;
                    int panpot = u8s8(part.fm.wlfo.rate);
                    if (panpot < -4) panpot = -4;
                    if (panpot > 4) panpot = 4;
                    pr.pan = panpot;
                    pr.note = part.fm.wlfo.depth;
                    pr.enabled = true;
                }
            } else {
                // 2211
                if ((val1 & 0x04) != 0) {
                    // 22c7
                    // mask slot
                    // 7c 04 val: EX
                    int val = fmp_part_cmdload(fmp, part);
                    fmp.timer_ch3 = u8(fmp.timer_ch3 | 0x40);
                    if (val == 0xff) {
                        fmp_part_keyoff(work, fmp, part);
                        fmp.timer_ch3 = u8(fmp.timer_ch3 & 0x3f);
                    }
                    part.fm.slot_mask = val;
                    fmp_fm_pdzf_mode_update(work, fmp, part);
                } else {
                    // 2218
                    // PAN
                    // 7c val1: P
                    part.pan_ams_pms = u8((part.pan_ams_pms & 0x3f) | val1);
                    if (part.type.fm_3) {
                        // 2236
                        fmp.parts[FMP_PART_FM_3].pan_ams_pms =
                                u8(fmp.parts[FMP_PART_FM_3].pan_ams_pms & 0x3f) | val1;
                        fmp.parts[FMP_PART_FM_EX1].pan_ams_pms =
                                u8(fmp.parts[FMP_PART_FM_EX1].pan_ams_pms & 0x3f) | val1;
                        fmp.parts[FMP_PART_FM_EX2].pan_ams_pms =
                                u8(fmp.parts[FMP_PART_FM_EX2].pan_ams_pms & 0x3f) | val1;
                        fmp.parts[FMP_PART_FM_EX3].pan_ams_pms =
                                u8(fmp.parts[FMP_PART_FM_EX3].pan_ams_pms & 0x3f) | val1;
                    }
                    fmp_part_write_pan(work, part);
                }
            }
        }
        return true;
    }

    // 1f78
    static boolean fmp_cmd7c_tone_ssg(Work work, DriverFmp fmp, FmpPart part) {
        part.tone = fmp_part_cmdload(fmp, part);
        int toneptr = u16(fmp.datainfo.ssgtoneptr + part.tone * 6);
        if (fmp.datainfo.ssgtoneptr != 0xffff && fmp.datalen >= (toneptr + 6)) {
            byte[] d = fmp.data;
            part.ssg.envbak.startvol = u8(d[toneptr + 0]);
            part.ssg.envbak.attack_rate = u8(d[toneptr + 1]);
            part.ssg.envbak.decay_rate = u8(d[toneptr + 2]);
            part.ssg.envbak.sustain_lv = u8(d[toneptr + 3]);
            part.ssg.envbak.sustain_rate = u8(d[toneptr + 4]);
            part.ssg.envbak.release_rate = u8(d[toneptr + 5]);
        }
        fmp_ssg_ppz8_pdzf_mode_update(work, fmp, part);
        fmp_pdzf_loop_freq(work, fmp, part,
                part.ssg.envbak.decay_rate,
                part.ssg.envbak.sustain_lv,
                part.ssg.envbak.sustain_rate,
                part.ssg.envbak.release_rate);
        fmp_envreset_ssg(part);
        return true;
    }

    // 25e4
    static void fmp_adpcm_pan(Work work, DriverFmp fmp, FmpPart part, int val) {
        val &= 0xc0;
        part.pan_ams_pms = val;
        work.opna_writereg.opna_writereg(0x101, val | fmp.adpcm_c1);
    }

    // 25e4
    static boolean fmp_cmd7c_pan_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        fmp_adpcm_pan(work, fmp, part, fmp_part_cmdload(fmp, part));
        return true;
    }

    // 1f70
    static boolean fmp_cmd7d_sync(Work work, DriverFmp fmp, FmpPart part) {
        // unknown MML
        fmp.sync.data = fmp_part_cmdload(fmp, part);
        fmp.sync.cnt = u16(fmp.sync.cnt + 1);
        return true;
    }

    // 1f46
    static boolean fmp_cmd7e_loop_det(Work work, DriverFmp fmp, FmpPart part) {
        int val1 = fmp_part_cmdload(fmp, part);
        if (val1 != 0) {
            fmp.loop_dec = val1;
            fmp.loop_times = val1;
            // Fadeout not implemented
        } else {
            // detune relative
            // DX
            int det = u8s8(fmp_part_cmdload(fmp, part));
            part.detune = u16(part.detune + det);
        }
        return true;
    }

    // 1f2c
    static boolean fmp_cmd7f_lfo_delay(Work work, DriverFmp fmp, FmpPart part) {
        int val1 = fmp_part_cmdload(fmp, part);
        int delay = fmp_part_cmdload(fmp, part);
        if (val1 < 3) {
            part.lfo[val1].delay = delay;
        } else if (val1 == 3) {
            // 1f40
            part.fm.alfo.delay = delay;
        }
        return true;
    }

    // 1eaf
    static void fmp_update_slot_rel_vol(Work work, DriverFmp fmp, FmpPart part) {
        int pvol = u8(part.actual_vol + u8(fmp.fm_vol));
        if ((pvol & 0x80) != 0) {
            pvol = (u8(fmp.fm_vol) & 0x80) != 0 ? 0 : 0x7f;
        }
        // 1ed4
        for (int s = 0; s < 4; s++) {
            int svol;
            if ((part.slot_vol_mask & (1 << s)) == 0) {
                // 1ee2
                svol = u8(part.fm.tone_tl[s] - u8(part.fm.slot_rel_vol[s]));
                if ((svol & 0x80) != 0) {
                    svol = (u8(part.fm.slot_rel_vol[s]) & 0x80) != 0 ? 0x7f : 0;
                }
            } else {
                // 1f00
                svol = u8(pvol - u8(part.fm.slot_rel_vol[s]));
                if ((svol & 0x80) != 0) {
                    svol = (u8(part.fm.slot_rel_vol[s]) & 0x80) != 0 ? 0x7f : 0;
                }
                svol = u8(svol + part.fm.tone_tl[s]);
                if ((svol & 0x80) != 0) svol = 0x7f;
            }
            if ((part.fm.slot_mask & (1 << s)) == 0) {
                fmp_part_fm_reg_write(work, part, OPNA.TL + 4 * s, svol);
            }
            // 1f20
        }
    }

    // 1e68
    static boolean fmp_cmde2_slotrelvol_set_fm(Work work, DriverFmp fmp, FmpPart part) {
        int val = fmp_part_cmdload(fmp, part);
        int mask = fmp_part_cmdload(fmp, part);
        for (int i = 0; i < 4; i++) {
            if ((mask & (1 << i)) != 0) {
                part.fm.slot_rel_vol[i] = val;
            }
        }
        fmp_update_slot_rel_vol(work, fmp, part);
        return true;
    }

    // 1e7d
    static boolean fmp_cmde3_slotrelvol_add_fm(Work work, DriverFmp fmp, FmpPart part) {
        int val = fmp_part_cmdload(fmp, part);
        int mask = fmp_part_cmdload(fmp, part);
        for (int i = 0; i < 4; i++) {
            if ((mask & (1 << i)) == 0) continue;
            int svol = part.fm.slot_rel_vol[i] + val;
            if (svol > 0x7f) {
                svol = (val & 0x80) != 0 ? 0 : 0x7f;
            }
            part.fm.slot_rel_vol[i] = u8(svol);
        }
        fmp_update_slot_rel_vol(work, fmp, part);
        return true;
    }

    // 2c5b
    static void fmp_part_lfo_calc(DriverFmp fmp, FmpPart part, int num) {
        FmpLfo lfo = part.lfo[num];
        int waveform = lfo.waveform;
        if (waveform > 6) waveform = 0;
        switch (waveform) {
            case FMP_LFOWF_TRIANGLE:
            case FMP_LFOWF_TRIANGLE2:
                // 2c7f
                if (lfo.delay == 0) return;
                lfo.delay_cnt = u8(lfo.delay_cnt - 1);
                if (lfo.delay_cnt != 0) return;
                lfo.delay_cnt = 1;
                lfo.speed_cnt = u8(lfo.speed_cnt - 1);
                if (lfo.speed_cnt != 0) return;
                lfo.speed_cnt = lfo.speed;
                part.actual_freq = u16(part.actual_freq + lfo.rate2);
                if (num == 0) part.pdzf.lfodiff = (int) (part.pdzf.lfodiff + u16s16(lfo.rate2));
                lfo.depth_cnt = u8(lfo.depth_cnt - 1);
                if (lfo.depth_cnt != 0) return;
                lfo.depth_cnt = lfo.depth;
                lfo.rate2 = u16(-lfo.rate2);
                return;
            case FMP_LFOWF_SAWTOOTH:
                // 2cae
                if (lfo.delay == 0) return;
                lfo.delay_cnt = u8(lfo.delay_cnt - 1);
                if (lfo.delay_cnt != 0) return;
                lfo.delay_cnt = 1;
                lfo.speed_cnt = u8(lfo.speed_cnt - 1);
                if (lfo.speed_cnt != 0) return;
                lfo.speed_cnt = lfo.speed;
                part.actual_freq = u16(part.actual_freq + lfo.rate);
                if (num == 0) part.pdzf.lfodiff = (int) (part.pdzf.lfodiff + u16s16(lfo.rate));
                lfo.depth_cnt = u8(lfo.depth_cnt - 1);
                if (lfo.depth_cnt != 0) return;
                lfo.depth_cnt = lfo.depth;
                part.actual_freq = u16(part.actual_freq - lfo.rate2);
                if (num == 0) part.pdzf.lfodiff = (int) (part.pdzf.lfodiff - u16s16(lfo.rate2));
                return;
            case FMP_LFOWF_SQUARE: {
                // 2ce0
                if (lfo.delay == 0) return;
                lfo.delay_cnt = u8(lfo.delay_cnt - 1);
                if (lfo.delay_cnt != 0) return;
                lfo.delay_cnt = 1;
                lfo.speed_cnt = u8(lfo.speed_cnt - 1);
                if (lfo.speed_cnt != 0) return;
                lfo.speed_cnt = lfo.speed;
                int add = u16s16(lfo.rate2) >> (lfo.depth_cnt != 0 ? 1 : 0);
                part.actual_freq = u16(part.actual_freq + add);
                if (num == 0) part.pdzf.lfodiff = (int) (part.pdzf.lfodiff + add);
                if (lfo.depth_cnt != 0) lfo.depth_cnt = 0;
                lfo.rate2 = u16(-lfo.rate2);
                return;
            }
            case FMP_LFOWF_LINEAR:
                // 2d10
                if (lfo.delay == 0) return;
                if (lfo.depth_cnt == 0) return;
                lfo.delay_cnt = u8(lfo.delay_cnt - 1);
                if (lfo.delay_cnt != 0) return;
                lfo.delay_cnt = 1;
                lfo.speed_cnt = u8(lfo.speed_cnt - 1);
                if (lfo.speed_cnt != 0) return;
                lfo.speed_cnt = lfo.speed;
                part.actual_freq = u16(part.actual_freq + lfo.rate);
                if (num == 0) part.pdzf.lfodiff = (int) (part.pdzf.lfodiff + u16s16(lfo.rate));
                lfo.depth_cnt = u8(lfo.depth_cnt - 1);
                return;
            case FMP_LFOWF_STAIRCASE:
                // 2d3a
                if (lfo.delay == 0) return;
                lfo.delay_cnt = u8(lfo.delay_cnt - 1);
                if (lfo.delay_cnt != 0) return;
                lfo.delay_cnt = 1;
                lfo.speed_cnt = u8(lfo.speed_cnt - 1);
                if (lfo.speed_cnt != 0) return;
                lfo.speed_cnt = lfo.speed;
                part.actual_freq = u16(part.actual_freq + lfo.rate2);
                if (num == 0) part.pdzf.lfodiff = (int) (part.pdzf.lfodiff + u16s16(lfo.rate2));
                lfo.depth_cnt = u8(lfo.depth_cnt - 1);
                if (lfo.depth_cnt != 0) return;
                lfo.depth_cnt = 2;
                lfo.rate2 = u16(-lfo.rate2);
                return;
            case FMP_LFOWF_RANDOM: {
                if (lfo.delay == 0) return;
                lfo.delay_cnt = u8(lfo.delay_cnt - 1);
                if (lfo.delay_cnt != 0) return;
                lfo.delay_cnt = 1;
                lfo.speed_cnt = u8(lfo.speed_cnt - 1);
                if (lfo.speed_cnt != 0) return;
                lfo.speed_cnt = lfo.speed;
                int rand = fmp_rand71(fmp);
                // C: uint16_t a = (lfo->rate>>1) - (rand*lfo->depth_cnt)%lfo->rate;
                int a = u16((lfo.rate >> 1) - (rand * lfo.depth_cnt) % lfo.rate);
                lfo.depth_cnt = rand;
                part.actual_freq = u16(part.actual_freq - lfo.rate2);
                part.actual_freq = u16(part.actual_freq + a);
                if (num == 0) part.pdzf.lfodiff = (int) (part.pdzf.lfodiff - u16s16(lfo.rate2));
                if (num == 0) part.pdzf.lfodiff = (int) (part.pdzf.lfodiff + u16s16(a));
                lfo.rate2 = a;
                return;
            }
            default:
                break;
        }
    }

    // 27c9
    static void fmp_part_keyon_fm(Work work, DriverFmp fmp, FmpPart part) {
        if (part.lfo_f.mask) return;
        // 27df
        int out = part.opna_keyon_out;
        if (part.type.fm_3) {
            fmp.fm3_slot_keyon = u8(fmp.fm3_slot_keyon | ((~part.fm.slot_mask) & 0xf0));
            out = u8(out | fmp.fm3_slot_keyon);
        } else {
            // 27fb
            out = u8(out | 0xf0);
        }
        work.opna_writereg.opna_writereg(0x28, out);
    }

    // 2b1c-2b79
    static void fmp_part_wlfo(Work work, FmpPart part) {
        FmpPartFmWlfo wlfo = part.fm.wlfo;
        // 2b1c
        if (wlfo.delay == 0) return;
        wlfo.delay_cnt = u8(wlfo.delay_cnt - 1);
        if (wlfo.delay_cnt != 0) return;
        wlfo.delay_cnt = 1;
        wlfo.speed_cnt = u8(wlfo.speed_cnt - 1);
        if (wlfo.speed_cnt != 0) return;
        wlfo.speed_cnt = wlfo.speed;
        // 2b36
        wlfo.rate_curr = u8(wlfo.rate_curr + wlfo.rate);
        for (int i = 0; i < 4; i++) {
            // 2b4e
            if ((wlfo.sync & (1 << i)) == 0) continue;
            int tl = u8(part.fm.tone_tl[i] + wlfo.rate_curr);
            if ((tl & 0x80) != 0) {
                tl = (u8(wlfo.rate_curr) & 0x80) != 0 ? 0 : 0x7f;
            }
            fmp_part_fm_reg_write(work, part, OPNA.TL + 4 * i, tl);
        }
        wlfo.depth_cnt = u8(wlfo.depth_cnt - 1);
        if (wlfo.depth_cnt == 0) {
            wlfo.depth_cnt = wlfo.depth;
            wlfo.rate = u8(-wlfo.rate);
        }
        // 2b79
    }

    // 2e0c
    static void fmp_part_freq_ppz8(Work work, FmpPart part) {
        long freq = u32(part.actual_freq);
        int octave = part.ssg.octave;
        if (octave == 0) return;
        if (octave != 4) {
            if (octave > 4) {
                // 2e22
                freq <<= (octave - 4);
            } else {
                freq >>= (4 - octave);
            }
        }
        // 2e3b
        int detune = u16s16(part.detune);
        freq = u32(freq + ((long) detune << 6));
        if (work.ppz8_functbl != null) {
            work.ppz8_functbl.channel_freq(part.opna_keyon_out, u32(freq));
        }
    }

    static long fmp_pdzf_extended_freqdiff(FmpPart part, long diff) {
        long freq = fmp_ppz8_note_freq(part.pdzf.prev_note);
        freq = u32(freq + (diff << 6));
        int coeff = (part.pdzf.prev_note / 0xc) - 5;
        if (coeff > 0) {
            freq = u32(freq + (diff << coeff));
        } else {
            freq = u32(freq + (((int) diff) >> (-coeff))); // C: int32 arithmetic shift
        }
        return freq;
    }

    static long fmp_pdzf_extended_freq(FmpPart part) {
        return fmp_pdzf_extended_freqdiff(
                part,
                (int) (u16s16(part.detune) + part.pdzf.pit.pitchdiff + part.pdzf.lfodiff));
    }

    static void fmp_part_keyon_pdzf(Work work, FmpPart part) {
        int voice = part.pdzf.voice;
        int pan = u8(part.pdzf.pan + 5);
        part.pdzf.pit.pitchdiff = 0;
        part.pdzf.lfodiff = 0;
        long freq;
        if (part.pdzf.mode == 2) {
            freq = fmp_pdzf_extended_freq(part);
        } else {
            freq = fmp_ppz8_note_freq(part.prev_note);
            freq = u32(freq + ((long) u16s16(part.detune) << 3));
        }

        if (!part.pdzf.keyon) {
            if (work.ppz8_functbl != null) {
                work.ppz8_functbl.channel_play(part.pdzf.ppz8_channel, voice);
            }
            part.pdzf.env_state.status = PDZF_ENV_ATT;
            part.pdzf.env_state.vol = 0;
            part.pdzf.env_state.cnt = part.pdzf.env_param.al;
            part.pdzf.keyon = true;
        }

        if (work.ppz8_functbl != null) {
            work.ppz8_functbl.channel_pan(part.pdzf.ppz8_channel, pan);
            work.ppz8_functbl.channel_freq(part.pdzf.ppz8_channel, u32(freq));
            work.ppz8_functbl.channel_volume(
                    part.pdzf.ppz8_channel,
                    fmp_pdzf_vol_clamp(part.pdzf.vol, part.pdzf.env_state.vol));
        }
        part.pdzf.lastfreq = u32(freq);
    }

    // 27a3
    static void fmp_part_keyon(Work work, DriverFmp fmp, FmpPart part) {
        part.ext_keyon = 0xffff;
        part.status.keyon = false;
        if (part.pdzf.mode != 0) {
            fmp_part_keyon_pdzf(work, part);
        }
        if (!part.type.ssg) {
            if (part.lfo_f.lfo) {
                part.actual_freq = fmp_fm_freq(part.prev_note);
                part.prev_freq = 0;
                part.lfo_f.lfo = false;
            }
            fmp_part_keyon_fm(work, fmp, part);
        } else {
            // 2805
            if (part.lfo_f.lfo) {
                int note = part.prev_note;
                part.ssg.octave = fmp_ssg_octave(note);
                part.actual_freq = fmp_part_ssg_freq(part, note);
                part.prev_freq = 0;
                part.lfo_f.lfo = false;
            }
            // 281e
            if (part.lfo_f.mask) {
                part.ssg.env_f.attack = false;
                part.ssg.env_f.portamento = true;
                return;
            }
            // 2823
            if (part.ssg.env_f.ppz) {
                if (work.ppz8_functbl != null) {
                    work.ppz8_functbl.channel_play(part.opna_keyon_out, part.tone);
                }
                fmp_part_ppz8_vol(work, part);
                fmp_part_freq_ppz8(work, part);
                return;
            }
            part.ssg.env_f.attack = true;
        }
    }

    // 30b1
    static void fmp_part_init_wlfo(Work work, FmpPart part) {
        if ((part.fm.wlfo.sync & 0x80) == 0) return;
        for (int s = 0; s < 4; s++) {
            if ((part.fm.wlfo.sync & (1 << s)) == 0) continue;
            fmp_part_fm_reg_write(work, part, OPNA.TL + 4 * s, part.fm.tone_tl[s]);
        }
        // 30d5
        part.fm.wlfo.delay_cnt = part.fm.wlfo.delay;
        part.fm.wlfo.depth_cnt = part.fm.wlfo.depth;
        part.fm.wlfo.rate_curr = 0;
        part.fm.wlfo.rate = part.fm.wlfo.rate_orig;
    }

    // 309b
    static void fmp_part_hlfo(Work work, FmpPart part) {
        work.opna_writereg.opna_writereg(0x22, part.fm.hlfo_freq);
        part.pan_ams_pms = u8(part.pan_ams_pms & 0xc0);
        part.pan_ams_pms = u8(part.pan_ams_pms | part.fm.hlfo_apms);
        fmp_part_write_pan(work, part);
    }

    // 2fdc
    static void fmp_part_init_lfo_awe(Work work, DriverFmp fmp, FmpPart part) {
        if (part.lfo_f.w) {
            fmp_part_init_wlfo(work, part);
        }
        if (part.lfo_f.a || part.lfo_f.e || (part.current_vol != part.actual_vol)) {
            part.actual_vol = part.current_vol;
            int pvol = u8(part.actual_vol + u8(fmp.fm_vol));
            if ((pvol & 0x80) != 0) {
                pvol = (u8(fmp.fm_vol) & 0x80) != 0 ? 0 : 0x7f;
            }
            for (int s = 0; s < 4; s++) {
                if ((part.slot_vol_mask & (1 << s)) == 0) {
                    // 3024
                    int vol = u8(part.fm.tone_tl[s] - u8(part.fm.slot_rel_vol[s]));
                    if ((vol & 0x80) != 0) {
                        vol = (u8(part.fm.slot_rel_vol[s]) & 0x80) != 0 ? 0x7f : 0x00;
                    }
                    // 3039
                    if ((part.fm.slot_mask & (1 << s)) == 0) {
                        fmp_part_fm_reg_write(work, part, OPNA.TL + 4 * s, vol);
                    }
                } else {
                    // 3042
                    int svol = pvol;
                    if (fmp.data_version >= 0x06) {
                        svol = u8(svol - u8(part.fm.slot_rel_vol[s]));
                        if ((svol & 0x80) != 0) {
                            svol = (u8(part.fm.slot_rel_vol[s]) & 0x80) != 0 ? 0x7f : 0x00;
                        }
                        // 305c
                        svol = u8(svol + part.fm.tone_tl[s]);
                        if ((svol & 0x80) != 0) svol = 0x7f;
                    }
                    // 3062
                    if ((part.fm.slot_mask & (1 << s)) == 0) {
                        fmp_part_fm_reg_write(work, part, OPNA.TL + 4 * s, svol);
                    }
                }
                // 3069
            }
        }
        // 3073
        part.fm.alfo.delay_cnt = part.fm.alfo.delay;
        part.fm.alfo.depth_cnt = part.fm.alfo.depth;
        // this line not found in fmp but should be there somewhere
        // without this, when LFO E, delay would be random every keyon
        part.fm.alfo.speed_cnt = part.fm.alfo.speed;

        part.fm.alfo.rate = part.fm.alfo.rate_orig;
        if ((part.fm.hlfo_freq & 0x80) != 0) {
            work.opna_writereg.opna_writereg(0x22, 0x00);
            part.fm.hlfo_delay_cnt = part.fm.hlfo_delay;
            if (part.fm.hlfo_delay_cnt == 0) {
                // 309b
                work.opna_writereg.opna_writereg(0x22, part.fm.hlfo_freq);
                part.pan_ams_pms = u8(part.pan_ams_pms & 0xc0);
                part.pan_ams_pms = u8(part.pan_ams_pms | part.fm.hlfo_apms);
                fmp_part_write_pan(work, part);
            }
        }
        // 30b0
    }

    static void fmp_part_pdzf_env(Work work, DriverFmp fmp, FmpPart part) {
        switch (part.pdzf.env_state.status) {
            case PDZF_ENV_ATT: {
                int c = part.pdzf.env_state.cnt;
                part.pdzf.env_state.cnt = u8(c - 1); // C: post-decrement cnt--
                if (c == 0) {
                    part.pdzf.env_state.vol = part.pdzf.env_param.dd;
                    part.pdzf.env_state.status = PDZF_ENV_DEC;
                    if (part.pdzf.env_state.vol > PDZF_ENV_VOL_MIN) {
                        part.pdzf.env_state.cnt = part.pdzf.env_param.sr;
                        if (work.ppz8_functbl != null) {
                            work.ppz8_functbl.channel_volume(
                                    part.pdzf.ppz8_channel,
                                    fmp_pdzf_vol_clamp(part.pdzf.vol, part.pdzf.env_state.vol));
                        }
                    } else {
                        part.pdzf.env_state.vol = PDZF_ENV_VOL_MIN;
                        part.pdzf.env_state.status = PDZF_ENV_OFF;
                        if (work.ppz8_functbl != null) {
                            work.ppz8_functbl.channel_stop(part.pdzf.ppz8_channel);
                        }
                    }
                }
                break;
            }
            case PDZF_ENV_DEC:
                if (part.pdzf.env_param.sr == 0) {
                    //part->pdzf.env_state.vol = PDZF_ENV_VOL_MIN;
                } else {
                    part.pdzf.env_state.cnt = u8(part.pdzf.env_state.cnt - 1); // --cnt
                    if (part.pdzf.env_state.cnt == 0) {
                        part.pdzf.env_state.vol = u8s8(part.pdzf.env_state.vol - 1); // int8 vol--
                        if (part.pdzf.env_state.vol > PDZF_ENV_VOL_MIN) {
                            part.pdzf.env_state.cnt = part.pdzf.env_param.sr;
                            if (work.ppz8_functbl != null) {
                                work.ppz8_functbl.channel_volume(
                                        part.pdzf.ppz8_channel,
                                        fmp_pdzf_vol_clamp(part.pdzf.vol, part.pdzf.env_state.vol));
                            }
                        }
                    }
                }
                if (part.pdzf.env_state.vol <= PDZF_ENV_VOL_MIN) {
                    part.pdzf.env_state.vol = PDZF_ENV_VOL_MIN;
                    part.pdzf.env_state.status = PDZF_ENV_OFF;
                    if (work.ppz8_functbl != null) {
                        work.ppz8_functbl.channel_stop(part.pdzf.ppz8_channel);
                    }
                }
                break;
            case PDZF_ENV_REL: {
                part.pdzf.env_state.cnt = u8(part.pdzf.env_state.cnt - 1); // --cnt
                if (part.pdzf.env_state.cnt == 0) {
                    part.pdzf.env_state.vol = u8s8(part.pdzf.env_state.vol - 1); // int8 vol--
                    if (part.pdzf.env_state.vol > PDZF_ENV_VOL_MIN) {
                        part.pdzf.env_state.cnt = part.pdzf.env_param.rr;
                        if (work.ppz8_functbl != null) {
                            work.ppz8_functbl.channel_volume(
                                    part.pdzf.ppz8_channel,
                                    fmp_pdzf_vol_clamp(part.pdzf.vol, part.pdzf.env_state.vol));
                        }
                    } else {
                        part.pdzf.env_state.vol = PDZF_ENV_VOL_MIN;
                        part.pdzf.env_state.status = PDZF_ENV_OFF;
                        if (work.ppz8_functbl != null) {
                            work.ppz8_functbl.channel_stop(part.pdzf.ppz8_channel);
                        }
                    }
                }
                break;
            }
            case PDZF_ENV_OFF:
                break;
            default:
                break;
        }
    }

    // 2ad9
    static void fmp_part_lfo(Work work, DriverFmp fmp, FmpPart part) {
        // 2ad9
        if (part.lfo_f.p) fmp_part_lfo_calc(fmp, part, 0);
        if (part.lfo_f.q) fmp_part_lfo_calc(fmp, part, 1);
        if (part.lfo_f.r) fmp_part_lfo_calc(fmp, part, 2);
        if (part.type.fm) {
            // 2b03
            if ((part.fm.hlfo_freq & 0x04) != 0 && part.fm.hlfo_delay_cnt != 0) {
                part.fm.hlfo_delay_cnt = u8(part.fm.hlfo_delay_cnt - 1); // --cnt
                if (part.fm.hlfo_delay_cnt == 0) {
                    fmp_part_hlfo(work, part);
                }
            }
            // 2b17
            if (part.lfo_f.w) {
                fmp_part_wlfo(work, part);
            }
            // 2b79
            if (part.lfo_f.a || part.lfo_f.e) {
                // 2b7e
                if (part.fm.alfo.delay == 0) return;
                part.fm.alfo.delay_cnt = u8(part.fm.alfo.delay_cnt - 1);
                if (part.fm.alfo.delay_cnt != 0) return;
                part.fm.alfo.delay_cnt = 1;
                part.fm.alfo.speed_cnt = u8(part.fm.alfo.speed_cnt - 1);
                if (part.fm.alfo.speed_cnt != 0) return;
                part.fm.alfo.speed_cnt = part.fm.alfo.speed;
                int vol = u8(part.actual_vol + part.fm.alfo.rate);
                if ((vol & 0x80) != 0) {
                    vol = (u8(part.fm.alfo.rate) & 0x80) != 0 ? 0x00 : 0x7f;
                }
                part.actual_vol = vol;
                if (!part.lfo_f.e) {
                    // 2bb3
                    fmp_part_fm_vol(work, fmp, part);
                    part.fm.alfo.depth_cnt = u8(part.fm.alfo.depth_cnt - 1);
                    if (part.fm.alfo.depth_cnt != 0) return;
                    part.fm.alfo.depth_cnt = part.fm.alfo.depth;
                    part.fm.alfo.rate = u8(-part.fm.alfo.rate);
                } else {
                    // 2bc5
                    fmp_part_keyoff_fm(work, fmp, part);
                    fmp_part_fm_vol(work, fmp, part);
                    fmp_part_keyon_fm(work, fmp, part);
                    part.fm.alfo.speed_cnt = part.fm.alfo.depth_cnt;
                    if (part.fm.alfo.speed == part.fm.alfo.speed_cnt) {
                        part.fm.alfo.depth_cnt = part.fm.alfo.depth;
                    } else {
                        part.fm.alfo.depth_cnt = part.fm.alfo.speed;
                    }
                }
            }
        }
    }

    // 2a6a
    static void fmp_part_fm(Work work, DriverFmp fmp, FmpPart part) {
        if (part.status.lfo_sync) {
            fmp_part_init_lfo_pqr(part);
            fmp_part_init_lfo_awe(work, fmp, part);
            part.actual_freq = fmp_fm_freq(part.prev_note);
            part.status.lfo_sync = false;
            part.pdzf.lfodiff = 0;
        }
        // 2a6a
        if (part.status.pitchbend || fmp.datainfo.flags.lfo_octave_fix) {
            int fnum = part.actual_freq & 0x7ff;
            if (fnum > 0x4d3) {
                part.actual_freq = u16(part.actual_freq + 0x800);
                part.actual_freq = u16(part.actual_freq - 0x269);
            } else if (fnum < 0x26a) {
                part.actual_freq = u16(part.actual_freq - 0x800);
                part.actual_freq = u16(part.actual_freq + 0x269);
                if ((part.actual_freq & 0x8000) != 0) {
                    part.actual_freq = 0x200;
                }
            }
        }
        // 2aa3
        if (u16(part.actual_freq + part.detune) != part.prev_freq) {
            part.prev_freq = u16(part.actual_freq + part.detune);
            if (part.type.fm_3 && (fmp.timer_ch3 & 0x40) != 0) {
                // 2be7
                final int[] ch3_fnum_addr = {0xad, 0xac, 0xae, 0xa6};
                final int[] ch3_index = {0, 2, 1, 3};
                for (int i = 0; i < 4; i++) {
                    if ((part.fm.slot_mask & (1 << i)) != 0) continue;
                    int freq = u16(part.prev_freq + fmp.ch3_se_freqdiff[ch3_index[i]]);
                    work.opna_writereg.opna_writereg(ch3_fnum_addr[i], freq >> 8);
                    work.opna_writereg.opna_writereg(ch3_fnum_addr[i] - 4, freq & 0xff);
                }
            } else {
                fmp_part_fm_reg_write(work, part, OPNA.BLKFNUM2, part.prev_freq >> 8);
                fmp_part_fm_reg_write(work, part, OPNA.FNUM1, part.prev_freq & 0xff);
            }
        }
        // 2ad0
        if (part.status.keyon) {
            fmp_part_keyon(work, fmp, part);
        }
        fmp_part_lfo(work, fmp, part);
    }

    // 2e80-2ed6
    static void fmp_part_ssg_env_adsr(FmpPart part) {
        // 2e80
        if (!part.ssg.env_f.decay) {
            int newvol = part.actual_vol + part.ssg.env.attack_rate;
            if ((newvol & 0x100) == 0 && part.ssg.vol > newvol) {
                part.actual_vol = newvol;
                return;
            }
            // 2e96
            part.actual_vol = part.ssg.vol;
            part.ssg.env_f.decay = true;
        }
        // 2e9d
        if (!part.ssg.env_f.sustain) {
            int newvol = part.actual_vol - part.ssg.env.decay_rate;
            if ((newvol & 0x100) == 0 && part.ssg.env.sustain_lv < newvol) {
                part.actual_vol = newvol;
                return;
            }
            // 2eb3
            part.actual_vol = part.ssg.env.sustain_lv;
            part.ssg.env_f.sustain = true;
        }
        // 2eba
        if (part.ssg.env_f.release) return;
        int newvol = part.actual_vol - part.ssg.env.sustain_rate;
        if ((newvol & 0x100) == 0) {
            part.actual_vol = newvol;
            return;
        }
        // 2ec8
        part.actual_vol = 0;
        part.ssg.env_f.release = true;
        part.ssg.env_f.attack = false;
    }

    // 2e7a
    static void fmp_part_ssg_env(Work work, FmpPart part) {
        if (part.ssg.env_f.attack) {
            fmp_part_ssg_env_adsr(part);
        } else {
            // 2ed6
            if (!part.ssg.env_f.portamento) {
                //part.ssg.curr_vol = dh
                return;
            } else {
                // 2edc
                if (!part.ssg.env_f.release) {
                    // 2ee2
                    int newvol = part.actual_vol - part.ssg.env.release_rate;
                    if ((newvol & 0x100) == 0) {
                        part.actual_vol = newvol;
                    } else {
                        part.actual_vol = 0;
                        part.ssg.env_f.release = true;
                        part.ssg.env_f.portamento = false;
                    }
                }
            }
        }
        // 2ef6
        int outvol = ((part.actual_vol * part.current_vol) >> 8);
        if (outvol == part.ssg.curr_vol) {
            //part.ssg.curr_vol = dh
            return;
        }
        // 2f03
        work.opna_writereg.opna_writereg(0x8 + part.opna_keyon_out, outvol);
    }

    // 2db0
    static void fmp_part_ssg(Work work, DriverFmp fmp, FmpPart part) {
        if (part.status.lfo_sync) {
            fmp_part_init_lfo_pqr(part);
            part.ssg.octave = fmp_ssg_octave(part.prev_note);
            part.actual_freq = fmp_part_ssg_freq(part, part.prev_note);
            part.status.lfo_sync = false;
            part.pdzf.lfodiff = 0;
        }
        // 2dc9
        if (part.status.keyon) {
            fmp_part_keyon(work, fmp, part);
        }
        // 2dd2
        if (part.ssg.env_f.ppz) return;
        fmp_part_ssg_env(work, part);
        int freq = part.actual_freq >> part.ssg.octave;
        if (freq == part.prev_freq) {
            // 2ad0
            if (part.status.keyon) {
                fmp_part_keyon(work, fmp, part);
            }
        } else {
            part.prev_freq = freq;
            if (part.eff_chan == 0) {
                // 2df8
                int reg = part.opna_keyon_out * 2;
                work.opna_writereg.opna_writereg(reg, freq & 0xff);
                work.opna_writereg.opna_writereg(reg | 1, freq >> 8);
            }
        }
        fmp_part_lfo(work, fmp, part);
    }

    // 2f61
    static void fmp_part_ssg_env_reset(FmpPart part) {
        part.ssg.env_f.decay = false;
        part.ssg.env_f.sustain = false;
        part.ssg.env_f.release = false;
        int vol = part.ssg.env.startvol;
        if (vol >= part.ssg.vol) {
            part.ssg.env_f.decay = true;
            vol = part.ssg.vol;
        }
        part.actual_vol = vol;
        if (part.ssg.env.sustain_lv >= part.ssg.vol) {
            part.ssg.env_f.sustain = true;
        }
    }

    // 28b3
    static void fmp_adpcm_addr_set(Work work, DriverFmp fmp, FmpPart part) {
        if (part.lfo_f.mask) return;
        work.opna_writereg.opna_writereg(0x100, 0x00);
        work.opna_writereg.opna_writereg(0x100, 0x01);
        //work.opna_writereg(0x110, 0x08);
        //work.opna_writereg(0x110, 0x80);
        work.opna_writereg.opna_writereg(0x101, part.pan_ams_pms | fmp.adpcm_c1);
        work.opna_writereg.opna_writereg(0x102, part.adpcm.startaddr & 0xff);
        work.opna_writereg.opna_writereg(0x103, part.adpcm.startaddr >> 8);
        work.opna_writereg.opna_writereg(0x104, part.adpcm.endaddr & 0xff);
        work.opna_writereg.opna_writereg(0x105, part.adpcm.endaddr >> 8);
    }

    // 2853
    static void fmp_part_adpcm(Work work, DriverFmp fmp, FmpPart part) {
        if (!part.status.keyon) return;
        part.ext_keyon = 0xffff;
        part.status.keyon = false;
        if (part.status.tie_cont) return;
        fmp_adpcm_addr_set(work, fmp, part);
        part.actual_freq = fmp_adpcm_freq(part.prev_note);
        int freq = part.actual_freq;
        // why does the detune byte has to be swapped??
        freq = u16(freq + ((part.detune >> 8) | ((part.detune << 8) & 0xff00)));
        freq = u16(freq + part.adpcm.deltat);
        work.opna_writereg.opna_writereg(0x109, freq & 0xff);
        work.opna_writereg.opna_writereg(0x10a, freq >> 8);
        work.opna_writereg.opna_writereg(0x100, 0xa0);
    }

    // 2750
    static void fmp_part_keyon_pre(DriverFmp fmp, FmpPart part) {
        // TODO: seproc
        if (fmp.datainfo.flags.q) {
            // 275e
            int tonelen = part.tonelen_cnt;
            int shift = 0;
            if (tonelen < 0x10) shift = 3;
            tonelen = u8(tonelen << shift);
            tonelen = u8(tonelen >> 3);
            tonelen = u8(tonelen * part.gate_cnt);
            tonelen = u8(tonelen >> shift);
            part.gate_cmp = u8(part.tonelen_cnt - tonelen);
        }
        // 277f
        part.status.keyon = true;
        if (part.type.ssg && !part.status.tie_cont && !part.ssg.env_f.ppz) {
            part.ssg.env_f.portamento = false;
            if (!part.lfo_f.mask) {
                fmp_part_ssg_env_reset(part);
            }
        }
    }

    // 1cde
    static void fmp_part_pit_end_ssg(FmpPart part) {
        part.ssg.octave = fmp_ssg_octave(part.pit.target_note);
        part.actual_freq = fmp_part_ssg_freq(part, part.pit.target_note);
        part.pit.rate = 0;
        part.status.pitchbend = false;
        part.prev_note = part.pit.target_note;
    }

    // 1cc4
    static void fmp_part_pit_end_fm(FmpPart part) {
        int p_delay_cnt = part.lfo[0].delay_cnt;
        int q_delay_cnt = part.lfo[1].delay_cnt;
        int r_delay_cnt = part.lfo[2].delay_cnt;
        fmp_part_init_lfo_pqr(part);
        part.lfo[0].delay_cnt = p_delay_cnt;
        part.lfo[1].delay_cnt = q_delay_cnt;
        part.lfo[2].delay_cnt = r_delay_cnt;
        // 1cdb
        part.actual_freq = part.pit.target_freq;
        part.pit.rate = 0;
        part.status.pitchbend = false;
        part.prev_note = part.pit.target_note;
    }

    static void fmp_part_pit_pdzf(Work work, FmpPart part) {
        if (part.pdzf.mode != 2) return;
        part.pdzf.pit.delay = u8(part.pdzf.pit.delay - 1); // --delay
        if (part.pdzf.pit.delay != 0) return;
        part.pdzf.pit.delay = 1;
        part.pdzf.pit.speed_cnt = u8(part.pdzf.pit.speed_cnt - 1);
        if (part.pdzf.pit.speed_cnt != 0) return;
        part.pdzf.pit.speed_cnt = part.pdzf.pit.speed;
        int rate = u8s8(part.pdzf.pit.rate);
        if (rate == 0) return;
        part.pdzf.pit.pitchdiff += rate;
        long freq = fmp_pdzf_extended_freqdiff(part, part.pdzf.pit.pitchdiff);
        if (((rate > 0) && (freq > part.pdzf.pit.target_freq)) ||
                ((rate < 0) && (freq < part.pdzf.pit.target_freq))) {
            part.pdzf.pit.on = false;
            part.pdzf.prev_note = part.pdzf.pit.target_note;
            part.pdzf.pit.pitchdiff = 0;
        }
    }

    // 1c4b
    static void fmp_part_pit(FmpPart part) {
        if (part.type.adpcm) return;
        part.pit.delay = u8(part.pit.delay - 1); // --delay
        if (part.pit.delay != 0) return;
        part.pit.delay = 1;
        part.pit.speed_cnt = u8(part.pit.speed_cnt - 1);
        if (part.pit.speed_cnt != 0) return;
        part.pit.speed_cnt = part.pit.speed;
        int rate = part.pit.rate;
        if ((rate & 0x80) != 0) rate |= 0xff00;
        if (rate == 0) return;
        // 1c77
        int freq = u16(part.actual_freq + rate);
        if ((rate & 0x8000) == 0) {
            // rate positive
            // 1c79
            if (!part.type.fm) {
                // 1c83
                if ((freq >> part.ssg.octave) <= part.pit.target_freq) {
                    part.actual_freq = freq;
                } else {
                    fmp_part_pit_end_ssg(part);
                }
            } else {
                // 1c93
                if (freq < part.pit.target_freq) {
                    part.actual_freq = freq;
                } else {
                    fmp_part_pit_end_fm(part);
                }
            }
        } else {
            // rate negative
            // 1ca5
            if (!part.type.fm) {
                if ((freq >> part.ssg.octave) >= part.pit.target_freq) {
                    part.actual_freq = freq;
                } else {
                    fmp_part_pit_end_ssg(part);
                }
            } else {
                // 1cbf
                if (freq > part.pit.target_freq) {
                    part.actual_freq = freq;
                } else {
                    fmp_part_pit_end_fm(part);
                }
            }
        }
        // 1cef
    }

    interface CmdFunc {

        boolean call(Work work, DriverFmp fmp, FmpPart part);
    }

    // 1d81
    static final CmdFunc[] FM_JMPTBL = {
            FmDriverFmp::fmp_cmd62_tempo,
            FmDriverFmp::fmp_cmd63_vol_d_fm,
            FmDriverFmp::fmp_cmd64_loop,
            FmDriverFmp::fmp_cmd65_loopend,
            FmDriverFmp::fmp_cmd66_tie,
            FmDriverFmp::fmp_cmd67_q,
            FmDriverFmp::fmp_cmd68_pitchbend,
            FmDriverFmp::fmp_cmd69_vol_fm,
            FmDriverFmp::fmp_cmd6a_voldec_fm,
            FmDriverFmp::fmp_cmd6b_volinc_fm,
            FmDriverFmp::fmp_cmd6c_kondelay,
            FmDriverFmp::fmp_cmd6d_detune,
            FmDriverFmp::fmp_cmd6e_poke,
            FmDriverFmp::fmp_cmd6f_sync,
            FmDriverFmp::fmp_cmd70_wait,
            FmDriverFmp::fmp_cmd71_tone_fm,
            FmDriverFmp::fmp_cmd72_deflen,
            FmDriverFmp::fmp_cmd73_relvol_fm,
            FmDriverFmp::fmp_cmd74_loop,
            FmDriverFmp::fmp_cmd75_lfo,
            FmDriverFmp::fmp_cmd76_lfo_p,
            FmDriverFmp::fmp_cmd77_lfo_q,
            FmDriverFmp::fmp_cmd78_lfo_r,
            FmDriverFmp::fmp_cmd79_lfo_a_fm,
            FmDriverFmp::fmp_cmd7a_tie,
            FmDriverFmp::fmp_cmd7b_transpose,
            FmDriverFmp::fmp_cmd7c_lfo_pan_fm,
            FmDriverFmp::fmp_cmd7d_sync,
            FmDriverFmp::fmp_cmd7e_loop_det,
            FmDriverFmp::fmp_cmd7f_lfo_delay
    };

    static final CmdFunc[] SSG_JMPTBL = {
            FmDriverFmp::fmp_cmd62_tempo,
            FmDriverFmp::fmp_cmd63_mix_ssg,
            FmDriverFmp::fmp_cmd64_loop,
            FmDriverFmp::fmp_cmd65_loopend,
            FmDriverFmp::fmp_cmd66_tie,
            FmDriverFmp::fmp_cmd67_q,
            FmDriverFmp::fmp_cmd68_pitchbend,
            FmDriverFmp::fmp_cmd69_vol_ssg,
            FmDriverFmp::fmp_cmd6a_voldec_ssg,
            FmDriverFmp::fmp_cmd6b_volinc_ssg,
            FmDriverFmp::fmp_cmd6c_kondelay,
            FmDriverFmp::fmp_cmd6d_detune,
            FmDriverFmp::fmp_cmd6e_poke,
            FmDriverFmp::fmp_cmd6f_sync,
            FmDriverFmp::fmp_cmd70_wait,
            FmDriverFmp::fmp_cmd71_envreset_ssg,
            FmDriverFmp::fmp_cmd72_deflen,
            FmDriverFmp::fmp_cmd73_noise_ssg,
            FmDriverFmp::fmp_cmd74_loop,
            FmDriverFmp::fmp_cmd75_lfo,
            FmDriverFmp::fmp_cmd76_lfo_p,
            FmDriverFmp::fmp_cmd77_lfo_q,
            FmDriverFmp::fmp_cmd78_lfo_r,
            FmDriverFmp::fmp_cmd79_env_ssg,
            FmDriverFmp::fmp_cmd7a_tie,
            FmDriverFmp::fmp_cmd7b_transpose,
            FmDriverFmp::fmp_cmd7c_tone_ssg,
            FmDriverFmp::fmp_cmd7d_sync,
            FmDriverFmp::fmp_cmd7e_loop_det,
            FmDriverFmp::fmp_cmd7f_lfo_delay
    };

    static final CmdFunc[] ADPCM_JMPTBL = {
            FmDriverFmp::fmp_cmd62_tempo,
            FmDriverFmp::fmp_cmd63_vol_d_adpcm,
            FmDriverFmp::fmp_cmd64_loop,
            FmDriverFmp::fmp_cmd65_loopend,
            FmDriverFmp::fmp_cmd66_tie,
            FmDriverFmp::fmp_cmd67_q,
            FmDriverFmp::fmp_cmd68_adpcm,
            FmDriverFmp::fmp_cmd69_adpcm,
            FmDriverFmp::fmp_cmd6a_voldec_adpcm,
            FmDriverFmp::fmp_cmd6b_volinc_adpcm,
            FmDriverFmp::fmp_cmd6c_kondelay,
            FmDriverFmp::fmp_cmd6d_detune,
            FmDriverFmp::fmp_cmd6e_poke,
            FmDriverFmp::fmp_cmd6f_sync,
            FmDriverFmp::fmp_cmd70_wait,
            FmDriverFmp::fmp_cmd71_tone_adpcm,
            FmDriverFmp::fmp_cmd72_deflen,
            FmDriverFmp::fmp_cmd73_relvol_adpcm,
            FmDriverFmp::fmp_cmd74_loop,
            FmDriverFmp::fmp_cmd75_lfo,
            FmDriverFmp::fmp_cmd76_lfo_p,
            FmDriverFmp::fmp_cmd77_lfo_q,
            FmDriverFmp::fmp_cmd78_lfo_r,
            FmDriverFmp::fmp_cmd79_lfo_a_fm,
            FmDriverFmp::fmp_cmd7a_tie,
            FmDriverFmp::fmp_cmd7b_transpose,
            FmDriverFmp::fmp_cmd7c_pan_adpcm,
            FmDriverFmp::fmp_cmd7d_sync,
            FmDriverFmp::fmp_cmd7e_loop_det,
            FmDriverFmp::fmp_cmd7f_lfo_delay
    };

    static boolean fmp_part_cmd_exec(Work work, DriverFmp fmp, FmpPart part, int cmd) {
        CmdFunc[] functable;
        if (part.type.adpcm) {
            functable = ADPCM_JMPTBL;
        } else {
            functable = part.type.ssg ? SSG_JMPTBL : FM_JMPTBL;
        }
        return functable[cmd - 0x62].call(work, fmp, part);
    }

    static final CmdFunc[] FM_JMPTBL2 = {
            FmDriverFmp::fmp_cmde2_slotrelvol_set_fm,
            FmDriverFmp::fmp_cmde3_slotrelvol_add_fm,
    };

    static boolean fmp_part_cmd_exec2(Work work, DriverFmp fmp, FmpPart part, int cmd) {
        if (!part.type.fm || (cmd > 0xe3)) {
            part.current_ptr = 0xffff;
            return false;
        }
        return FM_JMPTBL2[cmd - 0xe2].call(work, fmp, part);
    }

    // 2936
    static void fmp_part_keyoff_q(Work work, DriverFmp fmp, FmpPart part) {
        if (part.type.adpcm) {
            part.ext_keyon = 0;
            part.status.tie_cont = false;
            work.opna_writereg.opna_writereg(0x100, 0x00);
            work.opna_writereg.opna_writereg(0x100, 0x01);
            return;
        }
        if (part.type.fm || !part.ssg.env_f.ppz) {
            // 2961
            part.ext_keyon = 0;
            part.status.tie_cont = false;
            if (part.type.adpcm) return;
            if (!part.type.ssg) {
                // 2979
                int keyon = part.opna_keyon_out;
                if (part.type.fm_3) {
                    // 2994
                    fmp.fm3_slot_keyon = u8(fmp.fm3_slot_keyon & (part.fm.slot_mask | 0x0f));
                    keyon = u8(keyon | fmp.fm3_slot_keyon);
                }
                work.opna_writereg.opna_writereg(0x28, keyon);
                // 29a2
            } else {
                // 29a9
                part.ssg.curr_vol = 0xff;
                if (part.ssg.env.release_rate == 0) {
                    part.actual_vol = 0;
                }
                part.ssg.env_f.portamento = true;
                part.ssg.env_f.attack = false;
            }
        } else {
            // 294d
            if (work.ppz8_functbl != null) {
                work.ppz8_functbl.channel_volume(part.opna_keyon_out, 0);
            }
        }
        if (part.pdzf.mode != 0) {
            part.pdzf.keyon = false;
            if (part.lfo_f.q && part.pdzf.env_param.rr != 0) {
                part.pdzf.env_state.status = PDZF_ENV_REL;
                part.pdzf.env_state.cnt = part.pdzf.env_param.rr;
            } else {
                part.pdzf.env_state.status = PDZF_ENV_OFF;
                if (work.ppz8_functbl != null) {
                    work.ppz8_functbl.channel_stop(part.pdzf.ppz8_channel);
                }
            }
        }
    }

    // 1c0d
    static void fmp_part_cmd(Work work, DriverFmp fmp, FmpPart part) {
        if (part.sync > 1) return;
        if (part.sync == 1) {
            // 1c19
            if (part.keyon_delay_cnt != 0) {
                part.keyon_delay_cnt = u8(part.keyon_delay_cnt - 1); // --cnt
                if (part.keyon_delay_cnt == 0) {
                    fmp_part_keyon_pre(fmp, part);
                }
            }
            // 1c27
            if (!part.status.tie && !part.status.rest) {
                if (part.tonelen_cnt != 0 && part.tonelen_cnt == part.gate_cmp) {
                    fmp_part_keyoff_q(work, fmp, part);
                }
            }
            // 1c42
            if (part.status.pitchbend) {
                fmp_part_pit(part);
            }
            if (part.pdzf.pit.on) {
                fmp_part_pit_pdzf(work, part);
            }
            // 1cef
            part.tonelen_cnt = u8(part.tonelen_cnt - 1); // --tonelen_cnt
            if (part.tonelen_cnt != 0) return;
            // 1cf5
            if (!part.status.tie) {
                fmp_part_keyoff(work, fmp, part);
                part.status.pitchbend = false;
                part.pdzf.pit.on = false;
            } else {
                // 1d04
                part.status.slur = false;
                part.status.tie = false;
                part.status.tie_cont = true;
            }
        }
        // 1d0c
        part.sync = 1;
        // 1d10
        for (; ; ) {
            int cmd = fmp_part_cmdload(fmp, part);
            int len;
            if ((cmd & 0x80) == 0) {
                // 1d1a
                if (cmd >= 0x62) {
                    if (!fmp_part_cmd_exec(work, fmp, part, cmd)) return;
                    continue;
                } else {
                    // 1d23
                    len = fmp_part_cmdload(fmp, part);
                }
            } else {
                // 1d26
                cmd &= 0x7f;
                if (cmd >= 0x62) {
                    if (!fmp_part_cmd_exec2(work, fmp, part, cmd | 0x80)) return;
                    continue;
                } else {
                    // 1d33
                    len = part.default_len;
                }
            }
            // 1d36
            // note
            part.tonelen_cnt = len;
            part.tonelen = len;
            if (cmd == 0x61) {
                // 1d3e
                part.status.tie = false;
                part.status.pitchbend = false;
                part.pdzf.pit.on = false;
                part.status.tie_cont = false;
                part.status.rest = true;
                fmp_part_keyoff(work, fmp, part);
                break;
            } else {
                // 1d4d
                cmd = u8(cmd + part.note_diff);
                part.status.rest = false;
                part.keyon_delay_cnt = part.keyon_delay;
                if (part.keyon_delay == 0) {
                    fmp_part_keyon_pre(fmp, part);
                }
                // 1d61
                if (!part.status.tie_cont || cmd != part.prev_note) {
                    // 1d6c
                    part.status.lfo_sync = true;
                    part.status.tie_cont = false;
                    if (part.status.slur) {
                        fmp_part_keyoff(work, fmp, part);
                    }
                }
                // 1d7d
                part.prev_note = cmd;
                part.pdzf.prev_note = cmd;
                break;
            }
        }
    }

    // 269b
    static void fmp_part_pan_vol_rhythm(Work work, FmpRhythm rhythm, int part) {
        work.opna_writereg.opna_writereg(0x18 + part,
                rhythm.pans[part] | rhythm.volumes[part]);
    }

    // 2619
    static void fmp_part_cmd_rhythm(Work work, DriverFmp fmp) {
        FmpRhythm rhythm = fmp.rhythm;
        FmpPart part = rhythm.part;
        if (rhythm.sync > 1) return;
        if (rhythm.sync == 1) {
            // 2623
            rhythm.len_cnt = u8(rhythm.len_cnt - 1); // --len_cnt
            if (rhythm.len_cnt != 0) return;
        }
        // 262a
        for (; ; ) {
            rhythm.sync = 1;
            int cmd = fmp_part_cmdload_rhythm(fmp, part);
            if ((cmd & 0x80) != 0) {
                if ((cmd & 0x40) != 0) {
                    // 26a5
                    rhythm.tl_volume = cmd & 0x3f;
                    work.opna_writereg.opna_writereg(0x11, rhythm.tl_volume);
                } else if ((cmd & 0x20) != 0) {
                    // 26be
                    int pan = (cmd & 0x18) << 3;
                    rhythm.pans[cmd & 0x07] = pan;
                    fmp_part_pan_vol_rhythm(work, rhythm, cmd & 0x7);
                } else if (cmd == 0x90) {
                    // 26d4
                    rhythm.default_len = fmp_part_cmdload(fmp, part);
                } else if (cmd == 0x91) {
                    // 26db
                    fmp_cmd64_loop(work, fmp, part);
                } else if (cmd == 0x92) {
                    // 26e2
                    fmp_cmd65_loopend(work, fmp, part);
                } else if (cmd == 0x93) {
                    // 26e9
                    if (!fmp_cmd74_loop(work, fmp, part)) return;
                } else if (cmd == 0x94) {
                    // 26ef
                    if (rhythm.tl_volume < 0x3f) {
                        rhythm.tl_volume = u8(rhythm.tl_volume + 1);
                        work.opna_writereg.opna_writereg(0x11, rhythm.tl_volume);
                    }
                } else if (cmd == 0x95) {
                    // 26fb
                    if (rhythm.tl_volume != 0) {
                        rhythm.tl_volume = u8(rhythm.tl_volume - 1);
                        work.opna_writereg.opna_writereg(0x11, rhythm.tl_volume);
                    }
                } else {
                    switch (cmd & 0xf8) {
                        case 0x80:
                        default:
                            rhythm.volumes[cmd & 0x7] = fmp_part_cmdload(fmp, part);
                            fmp_part_pan_vol_rhythm(work, rhythm, cmd & 0x7);
                            break;
                        case 0x88:
                            // 2707
                        {
                            int vol = u8(rhythm.volumes[cmd & 0x7] + 1);
                            if ((vol & 0xe0) != 0) vol = 0x1f;
                            rhythm.volumes[cmd & 0x7] = vol;
                        }
                        fmp_part_pan_vol_rhythm(work, rhythm, cmd & 0x7);
                        break;
                        case 0x98:
                            // 2719
                        {
                            int vol = u8(rhythm.volumes[cmd & 0x7] - 1);
                            if ((vol & 0xe0) != 0) vol = 0;
                            rhythm.volumes[cmd & 0x7] = vol;
                        }
                        fmp_part_pan_vol_rhythm(work, rhythm, cmd & 0x7);
                        break;
                    }
                }
            } else {
                work.opna_writereg.opna_writereg(0x10, cmd & rhythm.mask);
                if (fmp.pdzf.mode == 2) {
                    int pdzf_keyon = (cmd & 0x3f) & rhythm.mask;
                    boolean do_keyon = false;
                    int p;
                    for (p = 0; p < 6; p++) {
                        if ((pdzf_keyon & (1 << p)) != 0 && rhythm.pans[p] == 0
                                && fmp.pdzf.rhythm[p & 1].enabled) {
                            do_keyon = true;
                            break;
                        }
                    }
                    if (do_keyon) {
                        if (work.ppz8_functbl != null) {
                            int volume = u8(rhythm.volumes[p] & 0x0f);
                            int voice = fmp.pdzf.rhythm[p & 1].voice
                                    [((rhythm.volumes[p] & 0x10) >> 4)];
                            int pan = u8(fmp.pdzf.rhythm[p & 1].pan + 5);
                            long freq = fmp_ppz8_note_freq(fmp.pdzf.rhythm[p & 1].note);
                            fmp.pdzf.rhythm_current_note = fmp.pdzf.rhythm[p & 1].note;
                            int channel = 6;
                            work.ppz8_functbl.channel_play(channel, voice);
                            work.ppz8_functbl.channel_volume(channel, volume);
                            work.ppz8_functbl.channel_pan(channel, pan);
                            work.ppz8_functbl.channel_freq(channel, u32(freq));
                        }
                    }
                }
                rhythm.len_cnt = ((cmd & 0x40) != 0)
                        ? rhythm.default_len : fmp_part_cmdload(fmp, part);
                return;
            }
        }
    }

    static int fmp_note2key(int note) {
        int octave = note / 0xc;
        int key = note % 0xc;
        key = u8(key | (octave << 4));
        return key;
    }

    static final int[] FMP_TRACK_MAP = {
            FMP_PART_FM_1,
            FMP_PART_FM_2,
            FMP_PART_FM_3,
            FMP_PART_FM_EX1,
            FMP_PART_FM_EX2,
            FMP_PART_FM_EX3,
            FMP_PART_FM_4,
            FMP_PART_FM_5,
            FMP_PART_FM_6,
            FMP_PART_SSG_1,
            FMP_PART_SSG_2,
            FMP_PART_SSG_3,
            FMP_PART_ADPCM,
            FMP_PART_PPZ8_1,
            FMP_PART_PPZ8_2,
            FMP_PART_PPZ8_3,
            FMP_PART_PPZ8_4,
            FMP_PART_PPZ8_5,
            FMP_PART_PPZ8_6,
            FMP_PART_PPZ8_7,
            FMP_PART_PPZ8_8,
    };

    static void fmp_work_status_init(Work work, DriverFmp fmp) {
        for (int t = 0; t < FMDRIVER_TRACK_NUM; t++) {
            TrackStatus track = work.track_status[t];
            FmpPart part = fmp.parts[FMP_TRACK_MAP[t]];
            track.playing = !part.status.off;
            track.info = FMDRIVER_TRACK_INFO_NORMAL;
        }
        for (int i = 0; i < 3; i++) {
            work.track_status[FMDRIVER_TRACK_SSG_1 + i].ppz8_ch = 1 + i;
            work.track_status[FMDRIVER_TRACK_FM_3_EX_1 + i].ppz8_ch = 4 + i;
        }
    }

    static void fmp_work_status_update(Work work, DriverFmp fmp) {
        work.ssg_noise_freq = fmp.ssg_noise_freq;
        for (int t = 0; t < FMDRIVER_TRACK_PPZ8_1; t++) {
            TrackStatus track = work.track_status[t];
            FmpPart part = fmp.parts[FMP_TRACK_MAP[t]];
            track.playing = !part.status.off;
            track.info = FMDRIVER_TRACK_INFO_NORMAL;
            track.ticks = part.status.off ? 0 : part.tonelen - 1;
            track.ticks_left = part.tonelen_cnt;
            // not in C (98fmplayer leaves it 0): the key comes up once tonelen_cnt reaches gate_cmp
            track.gate = part.status.off ? 0 : Math.max(0, part.tonelen - part.gate_cmp);
            track.key = part.status.rest ? 0xff : fmp_note2key(part.prev_note);
            track.tonenum = part.tone;
            track.detune = part.detune - ((part.detune & 0x8000) != 0 ? 0x10000 : 0);
            track.status[0] = part.lfo_f.p ? 'P' : '-';
            track.status[1] = part.lfo_f.q ? 'Q' : '-';
            track.status[2] = part.lfo_f.r ? 'R' : '-';
            track.status[3] = part.lfo_f.a ? 'A' : '-';
            track.status[4] = '-';
            track.status[5] = part.lfo_f.e ? 'e' : '-';
            track.status[6] = (part.type.fm && part.fm.hlfo_apms != 0) ? 'H' : '-';
            track.status[7] = part.status.pitchbend ? 'P' : '-';
            if (part.type.adpcm) {
                track.actual_key = 0xff;
                track.volume = part.actual_vol;
            } else if (part.type.ssg) {
                TrackStatus ppztrack =
                        work.track_status[FMDRIVER_TRACK_PPZ8_1 - 1 + track.ppz8_ch];
                ppztrack.actual_key = 0xff;
                if (part.pdzf.mode != 0 || part.ssg.env_f.ppz) {
                    ppztrack.playing = !part.status.off;
                    ppztrack.key = track.key;
                    ppztrack.tonenum = track.tonenum;
                    ppztrack.info = FMDRIVER_TRACK_INFO_NORMAL;
                } else {
                    ppztrack.playing = false;
                    ppztrack.key = 0xff;
                }
                if (part.pdzf.mode != 0) {
                    track.info = FMDRIVER_TRACK_INFO_PDZF;
                    track.actual_key = part.status.rest
                            ? 0xff : fmdriver_ppz8_freq2key(part.pdzf.lastfreq);
                    ppztrack.actual_key = track.actual_key;
                } else if (part.ssg.env_f.ppz) {
                    track.info = FMDRIVER_TRACK_INFO_PPZ8;
                    track.actual_key = 0xff;
                } else {
                    track.info = FMDRIVER_TRACK_INFO_SSG;
                    track.actual_key = part.status.rest
                            ? 0xff : fmdriver_ssg_freq2key(part.prev_freq);
                    track.ssg_tone = ((fmp.ssg_mix >> part.opna_keyon_out) & 1) == 0;
                    track.ssg_noise = ((fmp.ssg_mix >> part.opna_keyon_out) & 8) == 0;
                }
                track.volume = u8(part.current_vol - 1);
            } else {
                if (part.pdzf.mode != 0) {
                    TrackStatus ppztrack =
                            work.track_status[FMDRIVER_TRACK_PPZ8_1 - 1 + track.ppz8_ch];
                    track.info = FMDRIVER_TRACK_INFO_PDZF;
                    track.actual_key = part.status.rest
                            ? 0xff : fmdriver_ppz8_freq2key(part.pdzf.lastfreq);
                    ppztrack.actual_key = track.actual_key;
                    ppztrack.playing = !part.status.off;
                    ppztrack.key = track.key;
                    ppztrack.tonenum = (work.ppz8 instanceof Ppz8Status)
                            ? ((Ppz8Status) work.ppz8).voice(track.ppz8_ch - 1) : 0;
                    ppztrack.info = FMDRIVER_TRACK_INFO_NORMAL;
                } else {
                    if ((part.fm.slot_mask & 0xf0) != 0) {
                        track.info = FMDRIVER_TRACK_INFO_FM3EX;
                        for (int s = 0; s < 4; s++) {
                            track.fmslotmask[s] = (part.fm.slot_mask & (1 << (4 + s))) != 0;
                        }
                    }
                    track.actual_key = part.status.rest
                            ? 0xff : fmdriver_fm_freq2key(part.prev_freq);
                }
                track.volume = 0x7f - part.actual_vol;
            }
        }
        work.track_status[FMDRIVER_TRACK_PPZ8_7].playing =
                fmp.pdzf.rhythm[0].enabled || fmp.pdzf.rhythm[1].enabled;
        work.track_status[FMDRIVER_TRACK_PPZ8_7].tonenum =
                (work.ppz8 instanceof Ppz8Status)
                        ? ((Ppz8Status) work.ppz8).voice(6) : 0;
        int key = 0xff;
        if (work.ppz8 instanceof Ppz8Status
                && ((Ppz8Status) work.ppz8).playing(6)) {
            key = fmp.pdzf.rhythm_current_note;
        }
        work.track_status[FMDRIVER_TRACK_PPZ8_7].key = key;
        work.track_status[FMDRIVER_TRACK_PPZ8_7].actual_key = key;
    }

    static void fmp_part_pdzf_freq_update(Work work, FmpPart part) {
        long newfreq = fmp_pdzf_extended_freq(part);
        if (newfreq != part.pdzf.lastfreq) {
            part.pdzf.lastfreq = newfreq;
            if (work.ppz8_functbl != null) {
                work.ppz8_functbl.channel_freq(part.pdzf.ppz8_channel, u32(newfreq));
            }
        }
    }

    // 17f8-1903
    static void fmp_timerb(Work work, DriverFmp fmp) {
        // 1805
        fmp_set_tempo(work, fmp);

        // 1813
        if (fmp.status.stopped) {
            // TODO: stopped
            // jmp 18c7
            work.playing = false;
        }
        // 1829
        fmp.clock_divider = u8(fmp.clock_divider - 1); // --clock_divider
        if (fmp.clock_divider == 0) {
            fmp.total_clocks = u16(fmp.total_clocks + 1);
            fmp.clock_divider = 10;
        }
        // 1840
        for (int p = 0; p < 6; p++) {
            FmpPart part = fmp.parts[FMP_PART_FM_1 + p];
            if (part.status.off) continue;
            fmp_part_cmd(work, fmp, part);
            fmp_part_fm(work, fmp, part);
        }
        {
            FmpPart part = fmp.parts[FMP_PART_ADPCM];
            if (!part.status.off) {
                fmp_part_cmd(work, fmp, part);
                fmp_part_adpcm(work, fmp, part);
            }
        }
        for (int p = 0; p < 3; p++) {
            FmpPart part = fmp.parts[FMP_PART_SSG_1 + p];
            if (part.status.off) continue;
            fmp_part_cmd(work, fmp, part);
            fmp_part_ssg(work, fmp, part);
            if (part.pdzf.mode == 2) {
                fmp_part_pdzf_freq_update(work, part);
            }
            if (part.pdzf.mode != 0 && part.lfo_f.q) {
                fmp_part_pdzf_env(work, fmp, part);
            }
        }
        // 187d
        for (int p = 0; p < 3; p++) {
            FmpPart part = fmp.parts[FMP_PART_FM_EX1 + p];
            if (part.status.off) continue;
            fmp_part_cmd(work, fmp, part);
            if (part.status.off) continue;
            fmp_part_fm(work, fmp, part);
            if (part.pdzf.mode == 2) {
                fmp_part_pdzf_freq_update(work, part);
            }
            if (part.pdzf.mode != 0 && part.lfo_f.q) {
                fmp_part_pdzf_env(work, fmp, part);
            }
        }
        if (!fmp.rhythm.status) {
            fmp_part_cmd_rhythm(work, fmp);
        }
        fmp_work_status_update(work, fmp);
    }

    static void fmp_init_parts(Work work, DriverFmp fmp) {
        int deflen = fmp.datainfo.bar >> 2;
        // 3ae7
        // FM1, 2, 3, SSG1, 2, 3
        for (int i = 0; i < 3; i++) {
            FmpPart fpart = fmp.parts[FMP_PART_FM_1 + i];
            FmpPart spart = fmp.parts[FMP_PART_SSG_1 + i];
            spart.default_len = deflen;
            fpart.default_len = deflen;
            spart.gate_cmp = 1;
            fpart.gate_cmp = 1;
            spart.gate_cnt = 8;
            fpart.gate_cnt = 8;
            spart.ssg.env.startvol = 0xff;
            spart.ssg.env.attack_rate = 0xff;
            spart.ssg.env.decay_rate = 0xff;
            spart.ssg.env.sustain_lv = 0xff;
            spart.ssg.env.release_rate = 0x0a;
            // not in original
            spart.ssg.envbak.startvol = 0xff;
            spart.ssg.envbak.attack_rate = 0xff;
            spart.ssg.envbak.decay_rate = 0xff;
            spart.ssg.envbak.sustain_lv = 0xff;
            spart.ssg.envbak.release_rate = 0x0a;
            // end
            fpart.current_vol = 0x1a;
            fpart.actual_vol = 0x1a;
            spart.current_vol = 0x0e;
            // not in C: FMP.COM starts every FM part panned to the centre, as it does the chip
            // (0xb4-0xb6 = 0xc0 at its init). 98fmplayer only does the extended ones, so a song
            // switching the hardware LFO off before it ever pans (MDH0) wrote pan 0, i.e. silence
            fmp.parts[FMP_PART_FM_1 + i].pan_ams_pms = 0xc0;
            fmp.parts[FMP_PART_FM_4 + i].pan_ams_pms = 0xc0;
        }
        // FM4, 5, 6, ADPCM
        for (int i = 0; i < 4; i++) {
            FmpPart part = fmp.parts[FMP_PART_FM_4 + i];
            part.default_len = deflen;
            part.gate_cmp = 1;
            part.gate_cnt = 8;
            part.current_vol = 0x1a;
            part.actual_vol = 0x1a;
        }
        {
            FmpPart part = fmp.parts[FMP_PART_ADPCM];
            part.default_len = deflen;
            part.gate_cmp = 1;
            part.gate_cnt = 8;
            part.current_vol = 0x1a;
            part.actual_vol = 0x1a;
        }
        // FMEX1, 2, 3
        for (int i = 0; i < 3; i++) {
            FmpPart part = fmp.parts[FMP_PART_FM_EX1 + i];
            part.default_len = deflen;
            part.gate_cmp = 1;
            part.gate_cnt = 8;
            part.current_vol = 0x1a;
            part.actual_vol = 0x1a;
            part.fm.slot_mask = 0xff;
            part.pan_ams_pms = 0xc0;
        }
        // 3b5f
        fmp.rhythm.status = false;
        fmp.rhythm.len_cnt = 1;
        fmp.rhythm.default_len = deflen;
        //fmp->rhythm.loop_now
        fmp.rhythm.mask = 0x3f;
        fmp.rhythm.tl_volume = 0x3c;
        for (int i = 0; i < 6; i++) {
            fmp.rhythm.volumes[i] = 0x1c;
            fmp.rhythm.pans[i] = 0xc0;
        }
        // couldn't find where this is written,
        // but this must be necessary
        work.opna_writereg.opna_writereg(0x11, fmp.rhythm.tl_volume);
        for (int i = 0; i < 6; i++) {
            fmp_part_pan_vol_rhythm(work, fmp.rhythm, i);
        }

        {
            // 3b86
            FmpPart part = fmp.parts[FMP_PART_ADPCM];
            part.current_vol = 0x80;
            part.actual_vol = 0x80;
            part.gate_cmp = 0;
            work.opna_writereg.opna_writereg(0x10b, 0x80);
            fmp_adpcm_pan(work, fmp, part, 0xc0);
        }
        // opna flag mask, reset
        // work->opna_writereg(work, 0x110, 0x1c);
        // work->opna_writereg(work, 0x110, 0x80);

        fmp.timerb = 0xca;
        work.timerb = fmp.timerb;
        fmp.timerb_bak = 0xca;

        // 3c79
        for (int i = 0; i < 6; i++) {
            fmp.parts[FMP_PART_FM_1 + i].current_ptr
                    = fmp.datainfo.partptr[FMP_DATA_FM_1 + i];
            fmp.parts[FMP_PART_FM_1 + i].loop_ptr
                    = fmp.datainfo.loopptr[FMP_DATA_FM_1 + i];
        }
        // 3ca3
        for (int i = 0; i < 3; i++) {
            fmp.parts[FMP_PART_SSG_1 + i].current_ptr
                    = fmp.datainfo.partptr[FMP_DATA_SSG_1 + i];
            fmp.parts[FMP_PART_SSG_1 + i].loop_ptr
                    = fmp.datainfo.loopptr[FMP_DATA_SSG_1 + i];
        }
        fmp.rhythm.part.current_ptr = fmp.datainfo.partptr[FMP_DATA_RHYTHM];
        fmp.rhythm.part.loop_ptr = fmp.datainfo.loopptr[FMP_DATA_RHYTHM];

        fmp.parts[FMP_PART_ADPCM].current_ptr
                = fmp.datainfo.partptr[FMP_DATA_ADPCM];
        fmp.parts[FMP_PART_ADPCM].loop_ptr
                = fmp.datainfo.loopptr[FMP_DATA_ADPCM];

        // 3d06
        for (int i = 0; i < 3; i++) {
            fmp.parts[FMP_PART_FM_EX1 + i].current_ptr
                    = fmp.datainfo.partptr[FMP_DATA_FM_EX1 + i];
            fmp.parts[FMP_PART_FM_EX1 + i].loop_ptr
                    = fmp.datainfo.loopptr[FMP_DATA_FM_EX1 + i];
        }

        // 3d2d
        fmp.part_playing_bit = 0x07ff;
        fmp.part_loop_bit = 0x07ff;
        // TODO: other status bit
        fmp.status.looped = false;
        fmp.status.stopped = false;
        fmp.total_clocks = 0;
        fmp.clock_divider = 10;
        //  1b64

        // 3c36
    /*
    if (work->ppz8_functbl) {
      work->ppz8_functbl->total_volume(work->ppz8,
    }
    */
        fmp_fm_pdzf_mode_update(work, fmp, fmp.parts[FMP_PART_FM_EX1]);
        fmp_fm_pdzf_mode_update(work, fmp, fmp.parts[FMP_PART_FM_EX2]);
        fmp_fm_pdzf_mode_update(work, fmp, fmp.parts[FMP_PART_FM_EX3]);
        fmp_ssg_ppz8_pdzf_mode_update(work, fmp, fmp.parts[FMP_PART_SSG_1]);
        fmp_ssg_ppz8_pdzf_mode_update(work, fmp, fmp.parts[FMP_PART_SSG_2]);
        fmp_ssg_ppz8_pdzf_mode_update(work, fmp, fmp.parts[FMP_PART_SSG_3]);
    }

    // extra track constants (C fmdriver.h enum continuation) + ppz8 status view
    public static final int FMDRIVER_TRACK_PPZ8_2 = 14;
    public static final int FMDRIVER_TRACK_PPZ8_3 = 15;
    public static final int FMDRIVER_TRACK_PPZ8_4 = 16;
    public static final int FMDRIVER_TRACK_PPZ8_5 = 17;
    public static final int FMDRIVER_TRACK_PPZ8_6 = 18;
    public static final int FMDRIVER_TRACK_PPZ8_7 = 19;
    public static final int FMDRIVER_TRACK_PPZ8_8 = 20;

    // read-only view of struct ppz8 channel state (ppz8.h:43-51) for status display
    public interface Ppz8Status {

        int voice(int ch);

        boolean playing(int ch);
    }

    //
    // fmdriver_common.c helpers
    //

    static int fmdriver_fm_freq2key(int freq) {
        int block = freq >> (8 + 3);
        int f_num = freq & ((1 << (8 + 3)) - 1);
        if (f_num == 0) return 0x00;
        while ((f_num & (1 << (8 + 3 - 1))) == 0) {
            f_num <<= 1;
            block--;
        }
        final int[] freqtab = {
                0x042e, // < 9 (a)
                0x046e, 0x04b1, 0x04f9, 0x0544, 0x0595,
                0x05ea, 0x0644, 0x06a3, 0x0708, 0x0773, 0x07e4,
        };
        int note = 0;
        for (; note < 12; note++) {
            if (f_num < freqtab[note]) break;
        }
        note += 9;
        block += (note / 12);
        note %= 12;

        if (block < 0) return 0x00;
        if (block > 8) return 0x8b;
        return (block << 4) | note;
    }

    static int fmdriver_ssg_freq2key(int freq) {
        if (freq == 0) return 0x00;
        int octave = -5;
        while ((freq & 0x8000) == 0) {
            freq <<= 1;
            octave++;
        }
        // 7987200.0 / (64*440*(2**((i+2+0.5)/12))/(1<<8))
        final int[] freqtab = {
                0xf57f, // > 0 (c)
                0xe7b8, 0xdab7, 0xce70, 0xc2da, 0xb7ea,
                0xad98, 0xa3da, 0x9aa7, 0x91f9, 0x89c8, 0x820c,
        };
        int note = 0;
        for (; note < 12; note++) {
            if (freq > freqtab[note]) break;
        }
        note += 11;
        octave += (note / 12);
        note %= 12;

        if (octave < 0) return 0x00;
        if (octave > 8) return 0x8b;
        return (octave << 4) | note;
    }

    static int fmdriver_ppz8_freq2key(long freq) {
        if (freq == 0) return 0x00;
        int octave = 16 + 4;
        while ((freq & 0x80000000L) == 0) {
            freq <<= 1;
            octave--;
        }
        if (octave < 0) return 0x00;
        if (octave > 8) return 0x8b;
        // round(0x8000*(2**((i+0.5)/12)))
        final int[] freqtab = {
                0x83c0, 0x8b96, 0x93e3, 0x9cae, 0xa5ff, 0xafde,
                0xba53, 0xc567, 0xd124, 0xdd94, 0xeac1, 0xf8b6,
        };
        int freqhigh = (int) ((freq >> 16) & 0xffff);
        int note = 0;
        for (; note < 12; note++) {
            if (freqhigh < freqtab[note]) break;
        }
        return (octave << 4) | note;
    }

    //
    // init / load (fmdriver_fmp.c:3090-3636)
    //

    static void fmp_struct_init(Work work, DriverFmp fmp) {
        fmp.ssg_mix = 0x38;
        work.opna_writereg.opna_writereg(0x07, fmp.ssg_mix);
        work.opna_writereg.opna_writereg(0x29, 0x83);
        work.opna_writereg.opna_writereg(0x10, 0xbf);
        work.opna_writereg.opna_writereg(0x100, 0x21);
        work.opna_writereg.opna_writereg(0x101, 0x02);
        fmp.adpcm_c1 = 0x02;
        fmp.fm_vol = -8;
        fmp.parts[FMP_PART_SSG_1].type.ssg = true;
        fmp.parts[FMP_PART_SSG_1].opna_keyon_out = 0;
        fmp.parts[FMP_PART_SSG_1].part_bit = 0x0040;
        fmp.parts[FMP_PART_SSG_2].type.ssg = true;
        fmp.parts[FMP_PART_SSG_2].opna_keyon_out = 1;
        fmp.parts[FMP_PART_SSG_2].part_bit = 0x0080;
        fmp.parts[FMP_PART_SSG_3].type.ssg = true;
        fmp.parts[FMP_PART_SSG_3].opna_keyon_out = 2;
        fmp.parts[FMP_PART_SSG_3].part_bit = 0x0100;
        fmp.parts[FMP_PART_FM_1].type.fm = true;
        fmp.parts[FMP_PART_FM_1].opna_keyon_out = 0;
        fmp.parts[FMP_PART_FM_1].part_bit = 0x0001;
        fmp.parts[FMP_PART_FM_2].type.fm = true;
        fmp.parts[FMP_PART_FM_2].opna_keyon_out = 1;
        fmp.parts[FMP_PART_FM_2].part_bit = 0x0002;
        fmp.parts[FMP_PART_FM_3].type.fm = true;
        fmp.parts[FMP_PART_FM_3].type.fm_3 = true;
        fmp.parts[FMP_PART_FM_3].opna_keyon_out = 2;
        fmp.parts[FMP_PART_FM_3].part_bit = 0x0004;
        fmp.parts[FMP_PART_FM_4].type.fm = true;
        fmp.parts[FMP_PART_FM_4].opna_keyon_out = 4;
        fmp.parts[FMP_PART_FM_4].part_bit = 0x0008;
        fmp.parts[FMP_PART_FM_5].type.fm = true;
        fmp.parts[FMP_PART_FM_5].opna_keyon_out = 5;
        fmp.parts[FMP_PART_FM_5].part_bit = 0x0010;
        fmp.parts[FMP_PART_FM_6].type.fm = true;
        fmp.parts[FMP_PART_FM_6].opna_keyon_out = 6;
        fmp.parts[FMP_PART_FM_6].part_bit = 0x0020;
        fmp.parts[FMP_PART_ADPCM].type.adpcm = true;
        fmp.parts[FMP_PART_ADPCM].part_bit = 0x0400;
        fmp.parts[FMP_PART_FM_EX1].type.fm = true;
        fmp.parts[FMP_PART_FM_EX1].type.fm_3 = true;
        fmp.parts[FMP_PART_FM_EX1].opna_keyon_out = 2;
        fmp.parts[FMP_PART_FM_EX1].part_bit = 0x0800;
        fmp.parts[FMP_PART_FM_EX2].type.fm = true;
        fmp.parts[FMP_PART_FM_EX2].type.fm_3 = true;
        fmp.parts[FMP_PART_FM_EX2].opna_keyon_out = 2;
        fmp.parts[FMP_PART_FM_EX2].part_bit = 0x1000;
        fmp.parts[FMP_PART_FM_EX3].type.fm = true;
        fmp.parts[FMP_PART_FM_EX3].type.fm_3 = true;
        fmp.parts[FMP_PART_FM_EX3].opna_keyon_out = 2;
        fmp.parts[FMP_PART_FM_EX3].part_bit = 0x2000;
        fmp.rhythm.part.type.rhythm = true;
        fmp.rhythm.part.part_bit = 0x0200;
        work.opna_writereg.opna_writereg(0x27, 0x30);
        fmp.parts[FMP_PART_SSG_1].pdzf.ppz8_channel = 0;
        fmp.parts[FMP_PART_SSG_2].pdzf.ppz8_channel = 1;
        fmp.parts[FMP_PART_SSG_3].pdzf.ppz8_channel = 2;
        fmp.parts[FMP_PART_FM_EX1].pdzf.ppz8_channel = 3;
        fmp.parts[FMP_PART_FM_EX2].pdzf.ppz8_channel = 4;
        fmp.parts[FMP_PART_FM_EX3].pdzf.ppz8_channel = 5;
        fmp.parts[FMP_PART_SSG_1].pdzf.loopstart32 = -1;
        fmp.parts[FMP_PART_SSG_1].pdzf.loopend32 = -1;
        fmp.parts[FMP_PART_SSG_2].pdzf.loopstart32 = -1;
        fmp.parts[FMP_PART_SSG_2].pdzf.loopend32 = -1;
        fmp.parts[FMP_PART_SSG_3].pdzf.loopstart32 = -1;
        fmp.parts[FMP_PART_SSG_3].pdzf.loopend32 = -1;
        fmp.parts[FMP_PART_FM_EX1].pdzf.loopstart32 = -1;
        fmp.parts[FMP_PART_FM_EX1].pdzf.loopend32 = -1;
        fmp.parts[FMP_PART_FM_EX2].pdzf.loopstart32 = -1;
        fmp.parts[FMP_PART_FM_EX2].pdzf.loopend32 = -1;
        fmp.parts[FMP_PART_FM_EX3].pdzf.loopstart32 = -1;
        fmp.parts[FMP_PART_FM_EX3].pdzf.loopend32 = -1;
        for (int i = 0; i < 8; i++) {
            fmp.parts[FMP_PART_PPZ8_1 + i].status.off = true;
        }
    }

    // C: static void fmp_opna_interrupt(struct fmdriver_work *work)
    public static void fmp_opna_interrupt(Work work) {
        DriverFmp fmp = (DriverFmp) work.driver;
        if ((work.opna_status.opna_status(0) & 0x02) != 0) {
            fmp_timerb(work, fmp);
            if (work.playing) {
                work.timerb_cnt++;
                work.timerb_cnt_loop++;
            }
        }
    }

    static void fmp_title(Work work, DriverFmp fmp, int offset) {
        int l = 0;
        int li = 0;
        for (int si = 0; ; si++) {
            if ((offset + si) >= fmp.datalen) {
                if (l < 3) fmp.comment[l][0] = 0;
                return;
            }
            if (li >= FMP_COMMENT_BUFLEN) {
                if (l < 3) fmp.comment[l][0] = 0;
                return;
            }
            int c = data(fmp, offset + si);
            if (l >= 3) {
                if (c != 0) fmp.pdzf.mode = 1;
                return;
            }
            if (c == '\r') continue;
            if (c == '\n') {
                fmp.comment[l][li] = 0;
                li = 0;
                l++;
            } else {
                fmp.comment[l][li] = (byte) c;
                if (c == 0) return;
                li++;
            }
        }
    }

    static void fmp_check_pdzf(DriverFmp fmp) {
        for (int l = 0; l < 3; l++) {
            String s = new String(fmp.comment[l], java.nio.charset.StandardCharsets.ISO_8859_1);
            int z = s.indexOf('\0');
            if (z >= 0) s = s.substring(0, z);
            if (s.contains("using PDZF")) {
                fmp.pdzf.mode = 2;
                return;
            }
        }
    }

    // C: bool fmp_load(struct driver_fmp *fmp, uint8_t *data, uint16_t datalen)
    // warning: data will be overwritten during playback (cmd64/65 loop cmds)
    public static boolean fmp_load(DriverFmp fmp, byte[] data, int datalen) {
        int offset = read16le(data, 0);
        if ((offset + 4) > datalen) {
            return false;
        }
        int dataflags;
        boolean pviname_valid;
        if ((data[offset] == 'F') && (data[offset + 1] == 'M') &&
                (data[offset + 2] == 'C')) {
            int dataver = data[offset + 3] & 0xff;
            fmp.data_version = dataver & 0x0f;
            if (dataver <= 0x29) {
                // format:1
                if (datalen < 0x1a) {
                    return false;
                }
                fmp.datainfo.partptr[FMP_DATA_FM_1] = read16le(data, 0x02);
                fmp.datainfo.partptr[FMP_DATA_FM_2] = read16le(data, 0x04);
                fmp.datainfo.partptr[FMP_DATA_FM_3] = read16le(data, 0x06);
                fmp.datainfo.partptr[FMP_DATA_FM_4] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_FM_5] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_FM_6] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_SSG_1] = read16le(data, 0x08);
                fmp.datainfo.partptr[FMP_DATA_SSG_2] = read16le(data, 0x0a);
                fmp.datainfo.partptr[FMP_DATA_SSG_3] = read16le(data, 0x0c);
                fmp.datainfo.partptr[FMP_DATA_RHYTHM] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_ADPCM] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_FM_EX1] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_FM_EX2] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_FM_EX3] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_1] = read16le(data, 0x0e);
                fmp.datainfo.loopptr[FMP_DATA_FM_2] = read16le(data, 0x10);
                fmp.datainfo.loopptr[FMP_DATA_FM_3] = read16le(data, 0x12);
                fmp.datainfo.loopptr[FMP_DATA_FM_4] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_5] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_6] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_SSG_1] = read16le(data, 0x14);
                fmp.datainfo.loopptr[FMP_DATA_SSG_2] = read16le(data, 0x16);
                fmp.datainfo.loopptr[FMP_DATA_SSG_3] = read16le(data, 0x18);
                fmp.datainfo.loopptr[FMP_DATA_RHYTHM] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_ADPCM] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_EX1] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_EX2] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_EX3] = 0xffff;
                fmp.datainfo.bar = data[0x1a] & 0xff;
                dataflags = data[0x1b] & 0xff;
                fmp.datainfo.adpcmptr = 0xffff;
                fmp.datainfo.fmtoneptr = 0x1c;
                pviname_valid = false;
            } else if (dataver <= 0x49) {
                // format:2
                if (datalen < 0x2e) {
                    return false;
                }
                fmp.datainfo.partptr[FMP_DATA_FM_1] = read16le(data, 0x02);
                fmp.datainfo.partptr[FMP_DATA_FM_2] = read16le(data, 0x04);
                fmp.datainfo.partptr[FMP_DATA_FM_3] = read16le(data, 0x06);
                fmp.datainfo.partptr[FMP_DATA_FM_4] = read16le(data, 0x08);
                fmp.datainfo.partptr[FMP_DATA_FM_5] = read16le(data, 0x0a);
                fmp.datainfo.partptr[FMP_DATA_FM_6] = read16le(data, 0x0c);
                fmp.datainfo.partptr[FMP_DATA_SSG_1] = read16le(data, 0x0e);
                fmp.datainfo.partptr[FMP_DATA_SSG_2] = read16le(data, 0x10);
                fmp.datainfo.partptr[FMP_DATA_SSG_3] = read16le(data, 0x12);
                fmp.datainfo.partptr[FMP_DATA_RHYTHM] = read16le(data, 0x14);
                fmp.datainfo.partptr[FMP_DATA_ADPCM] = read16le(data, 0x16);
                fmp.datainfo.partptr[FMP_DATA_FM_EX1] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_FM_EX2] = 0xffff;
                fmp.datainfo.partptr[FMP_DATA_FM_EX3] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_1] = read16le(data, 0x18);
                fmp.datainfo.loopptr[FMP_DATA_FM_2] = read16le(data, 0x1a);
                fmp.datainfo.loopptr[FMP_DATA_FM_3] = read16le(data, 0x1c);
                fmp.datainfo.loopptr[FMP_DATA_FM_4] = read16le(data, 0x1e);
                fmp.datainfo.loopptr[FMP_DATA_FM_5] = read16le(data, 0x20);
                fmp.datainfo.loopptr[FMP_DATA_FM_6] = read16le(data, 0x22);
                fmp.datainfo.loopptr[FMP_DATA_SSG_1] = read16le(data, 0x24);
                fmp.datainfo.loopptr[FMP_DATA_SSG_2] = read16le(data, 0x26);
                fmp.datainfo.loopptr[FMP_DATA_SSG_3] = read16le(data, 0x28);
                fmp.datainfo.loopptr[FMP_DATA_RHYTHM] = read16le(data, 0x2a);
                fmp.datainfo.loopptr[FMP_DATA_ADPCM] = read16le(data, 0x2c);
                fmp.datainfo.loopptr[FMP_DATA_FM_EX1] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_EX2] = 0xffff;
                fmp.datainfo.loopptr[FMP_DATA_FM_EX3] = 0xffff;
                fmp.datainfo.bar = data[0x2e] & 0xff;
                dataflags = data[0x2f] & 0xff;
                fmp.datainfo.adpcmptr = read16le(data, 0x30);
                fmp.datainfo.fmtoneptr = 0x32;
                pviname_valid = true;
            } else if (dataver <= 0x69) {
                // format:3
                if (datalen < 0x5e) {
                    return false;
                }
                for (int i = 0; i < FMP_DATA_NUM; i++) {
                    fmp.datainfo.partptr[i] = read16le(data, 0x02 + i * 2);
                }
                for (int i = 0; i < FMP_DATA_NUM; i++) {
                    fmp.datainfo.loopptr[i] = read16le(data, 0x30 + i * 2);
                }
                fmp.datainfo.bar = data[0x5e] & 0xff;
                dataflags = data[0x5f] & 0xff;
                fmp.datainfo.adpcmptr = read16le(data, 0x60);
                fmp.datainfo.fmtoneptr = 0x66;
                pviname_valid = true;
            } else {
                return false;
            }
        } else if ((data[offset] == 'E') && (data[offset + 1] == 'L') &&
                (data[offset + 2] == 'F')) {
            // PLAY6 data
            if (datalen < 0x2a) {
                return false;
            }
            fmp.data_version = 7;
            fmp.datainfo.partptr[FMP_DATA_FM_1] = read16le(data, 0x02);
            fmp.datainfo.partptr[FMP_DATA_FM_2] = read16le(data, 0x04);
            fmp.datainfo.partptr[FMP_DATA_FM_3] = read16le(data, 0x06);
            fmp.datainfo.partptr[FMP_DATA_FM_4] = read16le(data, 0x08);
            fmp.datainfo.partptr[FMP_DATA_FM_5] = read16le(data, 0x0a);
            fmp.datainfo.partptr[FMP_DATA_FM_6] = read16le(data, 0x0c);
            fmp.datainfo.partptr[FMP_DATA_SSG_1] = read16le(data, 0x0e);
            fmp.datainfo.partptr[FMP_DATA_SSG_2] = read16le(data, 0x10);
            fmp.datainfo.partptr[FMP_DATA_SSG_3] = read16le(data, 0x12);
            fmp.datainfo.partptr[FMP_DATA_RHYTHM] = read16le(data, 0x14);
            fmp.datainfo.partptr[FMP_DATA_ADPCM] = 0xffff;
            fmp.datainfo.partptr[FMP_DATA_FM_EX1] = 0xffff;
            fmp.datainfo.partptr[FMP_DATA_FM_EX2] = 0xffff;
            fmp.datainfo.partptr[FMP_DATA_FM_EX3] = 0xffff;
            fmp.datainfo.loopptr[FMP_DATA_FM_1] = read16le(data, 0x16);
            fmp.datainfo.loopptr[FMP_DATA_FM_2] = read16le(data, 0x18);
            fmp.datainfo.loopptr[FMP_DATA_FM_3] = read16le(data, 0x1a);
            fmp.datainfo.loopptr[FMP_DATA_FM_4] = read16le(data, 0x1c);
            fmp.datainfo.loopptr[FMP_DATA_FM_5] = read16le(data, 0x1e);
            fmp.datainfo.loopptr[FMP_DATA_FM_6] = read16le(data, 0x20);
            fmp.datainfo.loopptr[FMP_DATA_SSG_1] = read16le(data, 0x22);
            fmp.datainfo.loopptr[FMP_DATA_SSG_2] = read16le(data, 0x24);
            fmp.datainfo.loopptr[FMP_DATA_SSG_3] = read16le(data, 0x26);
            fmp.datainfo.loopptr[FMP_DATA_RHYTHM] = read16le(data, 0x28);
            fmp.datainfo.loopptr[FMP_DATA_ADPCM] = 0xffff;
            fmp.datainfo.loopptr[FMP_DATA_FM_EX1] = 0xffff;
            fmp.datainfo.loopptr[FMP_DATA_FM_EX2] = 0xffff;
            fmp.datainfo.loopptr[FMP_DATA_FM_EX3] = 0xffff;
            fmp.datainfo.bar = data[0x2a] & 0xff;
            dataflags = data[0x2b] & 0xff;
            fmp.datainfo.adpcmptr = 0xffff;
            fmp.datainfo.fmtoneptr = 0x2e;
            pviname_valid = false;
        } else {
            return false;
        }
        fmp.datainfo.flags.q = (dataflags & 1) != 0;
        fmp.datainfo.flags.ppz = (dataflags & 2) != 0;
        fmp.datainfo.flags.lfo_octave_fix = (dataflags & 4) != 0;
        int ptr = read16le(data, 0) - 2;
        fmp.datainfo.ssgtoneptr = ((ptr + 2) > datalen) ? 0xffff : read16le(data, ptr);
        // pvi / ppz names
        int pcmptr = read16le(data, 0) - 0x12;
        if (pcmptr <= datalen && (pcmptr + 16) < datalen) {
            for (int i = 0; i < 8; i++) {
                if (pviname_valid) fmp.pvi_name[i] = (char) (data[pcmptr + 8 + i] & 0xff);
                if (pviname_valid && fmp.datainfo.flags.ppz) fmp.ppz_name[i] = (char) (data[pcmptr + 0 + i] & 0xff);
            }
        }
        fmp.bar_tickcnt = fmp.datainfo.bar;
        fmp.data = data;
        fmp.datalen = datalen;
        return true;
    }

    // C: static const char *fmp_get_comment(struct fmdriver_work *work, int line)
    // Java: returns null like C (no comment), else the comment string
    public static String fmp_get_comment(Work work, int line) {
        if (line < 0) return null;
        if (line >= 3) return null;
        DriverFmp fmp = (DriverFmp) work.driver;
        if (fmp.comment[line][0] == 0) return null;
        String s = new String(fmp.comment[line], java.nio.charset.StandardCharsets.ISO_8859_1);
        int z = s.indexOf('\0');
        if (z >= 0) s = s.substring(0, z);
        return s;
    }

    // C: void fmp_init(struct fmdriver_work *work, struct driver_fmp *fmp)
    public static void fmp_init(Work work, DriverFmp fmp) {
        fmp_title(work, fmp, read16le(fmp.data, 0) + 4);
        fmp_check_pdzf(fmp);
        work.comment_mode_pmd = false;
        work.get_comment = line -> fmp_get_comment(work, line);
        fmp_struct_init(work, fmp);
        fmp_init_parts(work, fmp);
        fmp_set_tempo(work, fmp);
        work.driver = fmp;
        work.driver_opna_interrupt = () -> fmp_opna_interrupt(work);
        fmp_work_status_init(work, fmp);
        fillpcmname(work.pcmname[0], cstr(fmp.pvi_name));
        fillpcmname(work.pcmname[1], cstr(fmp.ppz_name));
        work.pcmtype[0] = "PVI\0".toCharArray();
        work.pcmtype[1] = "PPZ\0".toCharArray();
        work.playing = true;
    }

    static String cstr(char[] name) {
        int len = 0;
        while (len < name.length && name[len] != 0) len++;
        return new String(name, 0, len);
    }

    // C: bool fmp_adpcm_load(struct fmdriver_work *work, uint8_t *data, size_t datalen)
    public static boolean fmp_adpcm_load(Work work, byte[] data, long datalen) {
        if (datalen < 0x210) return false;
        if (datalen > (0x210 + (1L << 18))) return false;
        DriverFmp fmp = (DriverFmp) work.driver;
        fmp.adpcm_deltat = read16le(data, 0x8);
        // fmp.adpcm_c1 = data[0x0a];
        for (int i = 0; i < 0x80; i++) {
            fmp.adpcm_startaddr[i] = read16le(data, 0x10 + i * 4 + 0);
            fmp.adpcm_endaddr[i] = read16le(data, 0x10 + i * 4 + 2);
        }
        work.opna_writereg.opna_writereg(0x100, 0x01);
        work.opna_writereg.opna_writereg(0x110, 0x13);
        work.opna_writereg.opna_writereg(0x110, 0x80);
        work.opna_writereg.opna_writereg(0x100, 0x60);
        work.opna_writereg.opna_writereg(0x101, fmp.adpcm_c1);
        work.opna_writereg.opna_writereg(0x102, 0x00);
        work.opna_writereg.opna_writereg(0x103, 0x00);
        work.opna_writereg.opna_writereg(0x104, 0xff);
        work.opna_writereg.opna_writereg(0x105, 0xff);
        work.opna_writereg.opna_writereg(0x10c, 0xff);
        work.opna_writereg.opna_writereg(0x10d, 0xff);
        for (int i = 0x210; i < datalen; i++) {
            work.opna_writereg.opna_writereg(0x108, data[i] & 0xff);
        }
        work.opna_writereg.opna_writereg(0x110, 0x0c);
        work.opna_writereg.opna_writereg(0x100, 0x01);
        return true;
    }
}
