/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.fur.platform;

import java.util.ArrayDeque;

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.klattsch.ParamUpdate;
import mdplayer.lib.klattsch.Params;
import mdplayer.lib.klattsch.PhonemeBanks;
import mdplayer.lib.klattsch.PhonemeRecord;
import mdplayer.lib.klattsch.Synth;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * Klattsch, a formant speech synthesizer (port of platform/klattsch.cpp over klattsch-cpp). It has no
 * chip and no VGM form: it plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformKlattsch extends DivDispatch {

    private static final int RATE = 48000;
    /** leave headroom for four-voice unisons */
    private static final float OUT_SCALE = 0.26f;
    private static final float MIX_CLIP_THRESHOLD = 0.85f;
    private static final int MAX_CHANS = 16;

    private enum QueuedEventKind {NONE, GLIDE, STOP}

    static class Channel extends SharedChannel {
        Synth synth;
        final Synth.ScheduleEvent queuedEvent = new Synth.ScheduleEvent();
        final Synth.ScheduleEvent[] queuedView = {queuedEvent};
        QueuedEventKind queuedEventKind = QueuedEventKind.NONE;
        /** direct 12xx-17xx parameters dispatched during the current tracker tick */
        final ParamUpdate directUpdate = new ParamUpdate();
        /** transition-sensitive targets dispatched during the current tracker tick */
        final ParamUpdate pendingTransitionUpdate = new ParamUpdate();
        /** FixedQueue&lt;int,16&gt; */
        final ArrayDeque<Integer> phonemeQueue = new ArrayDeque<>();
        int phonemeIndex = 6; // AH by default
        boolean phonemeChanged;
        int transitionTicks;
        boolean noteActive;
        int insTransitionTicks;
        /** -1 uses the selected bank record; tilt itself may be negative */
        float ovVoicing = -1f, ovAspiration = -1f, ovTilt = -1f, ovEffort = -1f, ovGain = -1f;
        float vibDepth = 0f, vibRate = 5f, tremDepth = 0f, tremRate = 5f;
        float bwScale = 1f, formantShift = 1f;
        float insVoicing = -1f, insAspiration = -1f, insTilt = -1f, insEffort = -1f, insGain = -1f;
        float insVibDepth = 0f, insVibRate = 5f, insTremDepth = 0f, insTremRate = 5f;
        float insBwScale = 1f, insFormantShift = 1f;
        boolean transitionOverridden;
        boolean voicingOverridden, aspirationOverridden, tiltOverridden, effortOverridden;
        boolean vibratoOverridden, tremoloOverridden, gainOverridden;
        boolean bwScaleOverridden, formantShiftOverridden;
        final boolean[] formantOverridden = new boolean[3];
        float panL = 1f, panR = 1f;

        Channel(boolean linear) {
            super(255, linear);
        }
    }

    private final Channel[] chan = new Channel[MAX_CHANS];
    private final boolean[] isMuted = new boolean[MAX_CHANS];
    private int chans;
    private PhonemeRecord[] bank;
    private float[] renderScratch = new float[0], mixScratch = new float[0], mixScratchR = new float[0];

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private static float furnaceNoteToHz(float note, float tuning) {
        // dispatch notes are offset by 60 from the note shown in the GUI.
        return tuning * (float) Math.pow(2.0f, (note - 117.0f) / 12.0f);
    }

    private static float softClipMix(float x) {
        float magnitude = Math.abs(x);
        if (magnitude <= MIX_CLIP_THRESHOLD) return x;
        float excess = magnitude - MIX_CLIP_THRESHOLD;
        float clipped = MIX_CLIP_THRESHOLD + (1.0f - MIX_CLIP_THRESHOLD) * excess / (excess + 1.0f);
        return Math.copySign(clipped, x);
    }

    private static float normalizedTilt(int tilt) {
        return 0.95f * (float) tilt / (float) (tilt < 0 ? 128 : 127);
    }

    private static void changedParams(float[] from, float[] to, ParamUpdate changed) {
        changed.clear();
        for (int i = 0; i < Params.NUM; i++) {
            if (from[i] != to[i]) {
                changed.mask |= 1 << i;
                changed.values[i] = to[i];
            }
        }
    }

    private PhonemeRecord phonemeAt(int idx) {
        if (bank == null || idx < 0 || idx >= bank.length) return null;
        return bank[idx];
    }

    private static void loadInstrumentDefaults(Channel ch, DivInstrument ins) {
        // Standard instruments were accepted before Klattsch had a dedicated type.
        // Keep their original instant, bank-derived profile for song compatibility.
        boolean legacy = ins.type != DivInstrument.INS_KLATTSCH;
        DivInstrument.Klattsch profile = ins.klattsch;
        ch.insTransitionTicks = legacy ? 0 : profile.transition & 0xff;
        ch.insVoicing = (legacy || (profile.voicing & 0xff) == 0xff) ? -1f : (float) (profile.voicing & 0xff) / 255f;
        ch.insAspiration = (legacy || (profile.aspiration & 0xff) == 0xff) ? -1f : (float) (profile.aspiration & 0xff) / 255f;
        if (legacy || (profile.tilt & 0xff) == 0xff) {
            ch.insTilt = -1f;
        } else {
            int t = profile.tilt & 0xff;
            ch.insTilt = normalizedTilt(t < 0x80 ? t : t - 0x100);
        }
        ch.insEffort = (legacy || (profile.effort & 0xff) == 0xff) ? -1f : (float) (profile.effort & 0xff) / 255f;
        ch.insVibRate = legacy ? 5f : (float) ((profile.vibrato >> 4) & 15);
        ch.insVibDepth = legacy ? 0f : (float) (profile.vibrato & 15) * 4f;
        ch.insTremRate = legacy ? 5f : (float) ((profile.tremolo >> 4) & 15);
        ch.insTremDepth = legacy ? 0f : (float) (profile.tremolo & 15) / 15f;
        ch.insGain = (legacy || (profile.gain & 0xff) == 0) ? -1f : (float) (profile.gain & 0xff) / 16f;
        ch.insBwScale = (legacy || (profile.bandwidth & 0xff) == 0) ? 1f : (float) (profile.bandwidth & 0xff) / 64f;
        ch.insFormantShift = (legacy || (profile.formantShift & 0xff) == 0) ? 1f : (float) (profile.formantShift & 0xff) / 64f;

        if (!ch.transitionOverridden) ch.transitionTicks = ch.insTransitionTicks;
        if (!ch.voicingOverridden) ch.ovVoicing = ch.insVoicing;
        if (!ch.aspirationOverridden) ch.ovAspiration = ch.insAspiration;
        if (!ch.tiltOverridden) ch.ovTilt = ch.insTilt;
        if (!ch.effortOverridden) ch.ovEffort = ch.insEffort;
        if (!ch.vibratoOverridden) {
            ch.vibRate = ch.insVibRate;
            ch.vibDepth = ch.insVibDepth;
        }
        if (!ch.tremoloOverridden) {
            ch.tremRate = ch.insTremRate;
            ch.tremDepth = ch.insTremDepth;
        }
        if (!ch.gainOverridden) ch.ovGain = ch.insGain;
        if (!ch.bwScaleOverridden) ch.bwScale = ch.insBwScale;
        if (!ch.formantShiftOverridden) ch.formantShift = ch.insFormantShift;
    }

    private static float[] shapedParams(float[] src, Channel ch, float f0Hz) {
        float[] p = src.clone();
        p[Params.F0] = f0Hz;
        p[Params.F1] *= ch.formantShift;
        p[Params.F2] *= ch.formantShift;
        p[Params.F3] *= ch.formantShift;
        p[Params.BW1] *= ch.formantShift * ch.bwScale;
        p[Params.BW2] *= ch.formantShift * ch.bwScale;
        p[Params.BW3] *= ch.formantShift * ch.bwScale;
        if (ch.ovVoicing >= 0f) p[Params.VOICING] = ch.ovVoicing;
        if (ch.ovAspiration >= 0f) p[Params.ASPIRATION] = ch.ovAspiration;
        if (ch.ovTilt > -1f) p[Params.TILT] = ch.ovTilt;
        if (ch.ovEffort >= 0f) p[Params.EFFORT] = ch.ovEffort;
        if (ch.ovGain >= 0f) p[Params.GAIN] = ch.ovGain;
        p[Params.VIBRATO_DEPTH] = ch.vibDepth;
        p[Params.VIBRATO_RATE] = ch.vibRate;
        p[Params.TREMOLO_DEPTH] = ch.tremDepth;
        p[Params.TREMOLO_RATE] = ch.tremRate;
        return p;
    }

    private static void applyPhoneme(Channel ch, PhonemeRecord rec, float f0Hz, int txnSamples) {
        ch.formantOverridden[0] = false;
        ch.formantOverridden[1] = false;
        ch.formantOverridden[2] = false;
        if (ch.synth == null) return;
        ch.synth.clearSchedule();
        ch.queuedEventKind = QueuedEventKind.NONE;
        // glide records use Txx for both the onset and terminal target.
        // Txx=0 applies only the onset.
        if (rec.hasGlide() && txnSamples > 1) {
            float[] onset = shapedParams(rec.params(), ch, f0Hz);
            float[] terminal = shapedParams(rec.glideTo(), ch, f0Hz);
            ch.synth.setTarget(ParamUpdate.full(onset), txnSamples);
            ch.queuedEvent.atSample = txnSamples;
            ch.queuedEvent.transitionSamples = txnSamples;
            changedParams(onset, terminal, ch.queuedEvent.target);
            if (ch.queuedEvent.target.mask != 0) {
                ch.queuedEventKind = QueuedEventKind.GLIDE;
                ch.synth.setScheduleView(ch.queuedView, 1);
            }
        } else {
            ch.synth.setTarget(ParamUpdate.full(shapedParams(rec.params(), ch, f0Hz)), Math.max(txnSamples, 1));
        }
    }

    private static int baseFreqForNote(int note) {
        return (note & NOTE_RAW_FLAG) != 0 ? note & ~NOTE_RAW_FLAG : note << 7;
    }

    private static void setBaseNote(Channel ch, int note) {
        ch.rawFreq = (note & NOTE_RAW_FLAG) != 0;
        ch.baseFreq = baseFreqForNote(note);
    }

    private float effectiveF0(Channel ch) {
        if (ch.rawFreq) return (float) (ch.baseFreq + ch.pitch2);
        float n;
        if (ch.fixedArp) {
            n = (float) ch.baseNoteOverride;
        } else {
            n = (float) ch.baseFreq / 128.0f + (float) ch.arpOff;
        }
        n += (float) (ch.pitch + ch.pitch2) / 128.0f;
        return furnaceNoteToHz(n, parent.song.tuning);
    }

    private void convertBaseFreqMode(Channel ch, boolean raw) {
        if (ch.rawFreq == raw) return;
        float currentHz = effectiveF0(ch);
        if (raw) {
            // raw mode applies pitch2 as a linear-Hz offset.
            ch.baseFreq = (int) Math.round((double) currentHz) - ch.pitch2;
            ch.rawFreq = true;
            return;
        }
        // Normal mode uses 1/128-semitone base units. Preserve the current audible
        // pitch while changing domains, accounting for the offsets effectiveF0 adds.
        if (currentHz > 0f && parent.song.tuning > 0f) {
            float note = 117.0f + 12.0f * (float) (Math.log(currentHz / parent.song.tuning) / Math.log(2));
            ch.baseFreq = (int) Math.round((double) (note * 128.0f)) - (ch.arpOff << 7) - ch.pitch - ch.pitch2;
        } else {
            ch.baseFreq = 0;
        }
        ch.rawFreq = false;
    }

    private float samplesPerTick() {
        float tempoN = (float) Math.max(parent.getVirtualTempoN(), 1);
        float tempoD = (float) Math.max(parent.getVirtualTempoD(), 1);
        float ticksPerSec = Math.max(1.0f, (float) parent.divider * tempoN / tempoD);
        return (float) RATE / ticksPerSec;
    }

    private int transitionSamples(Channel ch) {
        return Math.max((int) (ch.transitionTicks * samplesPerTick()), 1);
    }

    private static void setTarget(Channel ch, ParamUpdate update, int txnSamples, boolean sticky) {
        if (ch.synth == null) return;
        ch.synth.setTarget(update, txnSamples);
        if (ch.queuedEventKind == QueuedEventKind.GLIDE) {
            ch.queuedEvent.target.mask &= ~update.mask;
            if (ch.queuedEvent.target.mask == 0) {
                ch.synth.clearSchedule();
                ch.queuedEventKind = QueuedEventKind.NONE;
            }
        } else if (sticky && ch.queuedEventKind == QueuedEventKind.STOP) {
            for (int i = 0; i < Params.NUM; i++) {
                int bit = 1 << i;
                if ((update.mask & bit) != 0) {
                    ch.queuedEvent.target.mask |= bit;
                    ch.queuedEvent.target.values[i] = update.values[i];
                }
            }
        }
    }

    private static void rememberTransitionUpdate(Channel ch, ParamUpdate update) {
        for (int i = 0; i < Params.NUM; i++) {
            int bit = 1 << i;
            if ((update.mask & bit) != 0) {
                ch.pendingTransitionUpdate.mask |= bit;
                ch.pendingTransitionUpdate.values[i] = update.values[i];
            }
        }
    }

    private void setEffectTarget(Channel ch, ParamUpdate update, boolean sticky) {
        rememberTransitionUpdate(ch, update);
        setTarget(ch, update, transitionSamples(ch), sticky);
    }

    private void scaleTargets(Channel ch, int[] ids, int count, float ratio) {
        if (ch.synth == null) return;
        ParamUpdate u = new ParamUpdate();
        for (int i = 0; i < count; i++) {
            int id = ids[i];
            u.set(id, ch.synth.target(id) * ratio);
            if (ch.queuedEventKind != QueuedEventKind.NONE && ch.queuedEvent.target.has(id)) {
                ch.queuedEvent.target.values[id] *= ratio;
            }
        }
        rememberTransitionUpdate(ch, u);
        ch.synth.setTarget(u, transitionSamples(ch));
    }

    private void setFormantShift(Channel ch, float shift) {
        float oldShift = ch.formantShift;
        ch.formantShift = shift;
        if (ch.synth == null || !ch.noteActive) return;
        int[] ids = new int[6];
        int count = 0;
        if (!ch.formantOverridden[0]) ids[count++] = Params.F1;
        if (!ch.formantOverridden[1]) ids[count++] = Params.F2;
        if (!ch.formantOverridden[2]) ids[count++] = Params.F3;
        ids[count++] = Params.BW1;
        ids[count++] = Params.BW2;
        ids[count++] = Params.BW3;
        scaleTargets(ch, ids, count, ch.formantShift / oldShift);
    }

    private void pushImmediate(Channel ch, int id, float value, boolean sticky) {
        ParamUpdate u = new ParamUpdate();
        u.set(id, value);
        setEffectTarget(ch, u, sticky);
    }

    private void pushDirect(Channel ch, int id, float value) {
        ch.directUpdate.set(id, value);
        pushImmediate(ch, id, value, true);
    }

    private static void applyDirectUpdate(Channel ch, ParamUpdate update, int txnSamples) {
        if (update.has(Params.F1)) ch.formantOverridden[0] = true;
        if (update.has(Params.F2)) ch.formantOverridden[1] = true;
        if (update.has(Params.F3)) ch.formantOverridden[2] = true;
        setTarget(ch, update, txnSamples, true);
    }

    private void pushVoiceParam(Channel ch, int id, float overrideValue) {
        float value = overrideValue;
        if (value <= -1f) {
            if (!ch.noteActive) return;
            PhonemeRecord rec = phonemeAt(ch.phonemeIndex);
            if (rec == null) return;
            switch (id) {
                case Params.VOICING, Params.ASPIRATION, Params.TILT, Params.EFFORT, Params.GAIN -> value = rec.params()[id];
                default -> {
                    return;
                }
            }
        }
        pushImmediate(ch, id, value, true);
    }

    @Override
    public void acquire(short[][] buf, int len) {
        if (renderScratch.length < len) renderScratch = new float[len];
        if (mixScratch.length < len) mixScratch = new float[len];
        if (mixScratchR.length < len) mixScratchR = new float[len];
        java.util.Arrays.fill(mixScratch, 0, len, 0f);
        java.util.Arrays.fill(mixScratchR, 0, len, 0f);
        for (int c = 0; c < chans; c++) {
            Channel ch = chan[c];
            if (ch.synth == null) continue;
            ch.synth.process(renderScratch, len);
            if (isMuted[c]) continue;
            float volScale = ((float) ch.outVol / 255.0f) * OUT_SCALE;
            float pl = ch.panL, pr = ch.panR;
            for (int i = 0; i < len; i++) {
                float s = renderScratch[i] * volScale;
                mixScratch[i] += s * pl;
                mixScratchR[i] += s * pr;
            }
        }
        for (int i = 0; i < len; i++) {
            buf[0][i] = (short) Math.clamp((int) (softClipMix(mixScratch[i]) * 32767.0f), -32768, 32767);
            buf[1][i] = (short) Math.clamp((int) (softClipMix(mixScratchR[i]) * 32767.0f), -32768, 32767);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < chans; i++) {
            Channel ch = chan[i];
            ch.std.next();
            if (ch.std.vol.had) {
                ch.outVol = (ch.vol * Math.min(ch.std.vol.val, 255)) / 255;
            }
            if (!ch.rawFreq) {
                if (newArpStrat()) {
                    ch.handleArp();
                } else if (ch.std.arp.had) {
                    if (!ch.inPorta) {
                        ch.baseFreq = parent.calcArp(ch.note, ch.std.arp.val) << 7;
                        ch.freqChanged = true;
                    }
                }
            }
            if (ch.std.pitch.had) {
                if (ch.std.pitch.mode != 0) {
                    ch.pitch2 += ch.std.pitch.val;
                    ch.pitch2 = Math.clamp(ch.pitch2, -32768, 32767);
                } else {
                    ch.pitch2 = ch.std.pitch.val;
                }
                ch.freqChanged = true;
            }
            if (ch.std.panL.had) ch.panL = (float) ((ch.std.panL.val & 0x7f) * 2) / 255.0f;
            if (ch.std.panR.had) ch.panR = (float) ((ch.std.panR.val & 0x7f) * 2) / 255.0f;
            if (ch.std.ex1.had) {
                ch.ovVoicing = (float) Math.clamp(ch.std.ex1.val, 0, 255) / 255.0f;
                pushVoiceParam(ch, Params.VOICING, ch.ovVoicing);
            }
            if (ch.std.ex2.had) {
                ch.ovAspiration = (float) Math.clamp(ch.std.ex2.val, 0, 255) / 255.0f;
                pushVoiceParam(ch, Params.ASPIRATION, ch.ovAspiration);
            }
            if (ch.std.ex3.had) {
                ch.ovTilt = normalizedTilt(Math.clamp(ch.std.ex3.val, -128, 127));
                pushVoiceParam(ch, Params.TILT, ch.ovTilt);
            }
            if (ch.std.ex4.had) {
                ch.ovEffort = (float) Math.clamp(ch.std.ex4.val, 0, 255) / 255.0f;
                pushVoiceParam(ch, Params.EFFORT, ch.ovEffort);
            }
            if (ch.std.ex5.had) {
                setFormantShift(ch, (float) Math.clamp(ch.std.ex5.val, 1, 255) / 64.0f);
            }
            if (sysTick && !ch.phonemeQueue.isEmpty()) {
                ch.phonemeIndex = ch.phonemeQueue.poll();
                ch.phonemeChanged = true;
            }
            if (ch.freqChanged || ch.keyOn || ch.keyOff || ch.phonemeChanged) {
                int txnSamples = transitionSamples(ch);
                // use a fixed short release so Txx cannot make note-off sluggish.
                int releaseSamples = (int) (RATE * 0.030f);
                float f0Hz = effectiveF0(ch);

                boolean applyDirect = !ch.keyOff && (ch.keyOn || ch.phonemeChanged);
                if (ch.keyOn) {
                    PhonemeRecord rec = phonemeAt(ch.phonemeIndex);
                    if (rec != null) applyPhoneme(ch, rec, f0Hz, txnSamples);
                    ch.noteActive = true;
                    ch.keyOn = false;
                } else if (ch.keyOff) {
                    if (ch.synth != null) {
                        ch.synth.clearSchedule();
                        ch.queuedEventKind = QueuedEventKind.NONE;
                        ParamUpdate u = new ParamUpdate();
                        u.set(Params.VOICING, 0f);
                        u.set(Params.A1, 0f);
                        u.set(Params.A2, 0f);
                        u.set(Params.A3, 0f);
                        u.set(Params.ASPIRATION, 0f);
                        ch.synth.setTarget(u, Math.max(releaseSamples, 1));
                    }
                    ch.noteActive = false;
                    ch.keyOff = false;
                } else if (ch.noteActive && ch.synth != null) {
                    if (ch.phonemeChanged) {
                        PhonemeRecord rec = phonemeAt(ch.phonemeIndex);
                        if (rec != null) applyPhoneme(ch, rec, f0Hz, txnSamples);
                    } else {
                        ParamUpdate u = new ParamUpdate();
                        u.set(Params.F0, f0Hz);
                        setTarget(ch, u, txnSamples, true);
                    }
                }
                if (applyDirect && ch.directUpdate.mask != 0) {
                    applyDirectUpdate(ch, ch.directUpdate, txnSamples);
                }
                ch.freqChanged = false;
                ch.phonemeChanged = false;
            }
            ch.directUpdate.clear();
            ch.pendingTransitionUpdate.clear();
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                if (c.value != NOTE_NULL) {
                    setBaseNote(ch, c.value);
                    ch.note = c.value;
                    ch.freqChanged = true;
                }
                ch.active = true;
                ch.keyOff = false;
                ch.keyOn = true;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_KLATTSCH);
                loadInstrumentDefaults(ch, ins);
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) ch.outVol = ch.vol;
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOn = false;
                ch.keyOff = true;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) ch.ins = c.value;
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) ch.outVol = c.value;
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                boolean targetRaw = (c.value2 & NOTE_RAW_FLAG) != 0;
                boolean modeChanged = ch.rawFreq != targetRaw;
                convertBaseFreqMode(ch, targetRaw);
                if (modeChanged) ch.note = c.value2;
                int destFreq = baseFreqForNote(c.value2);
                boolean return2 = false;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += c.value;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= c.value;
                    if (ch.baseFreq <= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                }
                ch.freqChanged = true;
                if (return2) {
                    ch.inPorta = false;
                    return 2;
                }
                break;
            }
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_KLATTSCH));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    setBaseNote(ch, ch.note);
                ch.inPorta = c.value != 0;
                break;
            case LEGATO:
                ch.note = c.value;
                setBaseNote(ch, c.value);
                ch.freqChanged = true;
                break;
            case PANNING:
                ch.panL = (float) c.value / 255.0f;
                ch.panR = (float) c.value2 / 255.0f;
                break;
            case GET_VOLMAX:
                return 255;
            case MACRO_OFF:
                ch.std.mask(c.value, true);
                break;
            case MACRO_ON:
                ch.std.mask(c.value, false);
                break;
            case MACRO_RESTART:
                ch.std.restart(c.value);
                break;
            case KLATTSCH_PHONEME:
                if (phonemeAt(c.value) != null) {
                    if (ch.phonemeQueue.size() < 16) ch.phonemeQueue.add(c.value);
                    // Defer application until tick(), after every effect column on the row
                    // has supplied its transition time and direct parameter overrides.
                    ch.phonemeChanged = true;
                }
                break;
            case KLATTSCH_TRANSITION:
                ch.transitionOverridden = true;
                ch.transitionTicks = c.value & 0xff;
                if (ch.synth != null && ch.pendingTransitionUpdate.mask != 0) {
                    // No audio is rendered between row effects, so setting the same targets
                    // again replaces their stale ramp without producing an intermediate one.
                    ch.synth.setTarget(ch.pendingTransitionUpdate, transitionSamples(ch));
                }
                break;
            case KLATTSCH_FORMANT: {
                // F1 has 10 Hz resolution (max 2550 Hz); F2/F3 have 16 Hz (max 4080 Hz).
                float freq = c.value == 0 ? c.value2 * 10.0f : c.value2 * 16.0f;
                int[] ids = {Params.F1, Params.F2, Params.F3};
                if (c.value >= 0 && c.value < 3) {
                    ch.formantOverridden[c.value] = true;
                    pushDirect(ch, ids[c.value], freq);
                }
                break;
            }
            case KLATTSCH_AMP: {
                int[] ids = {Params.A1, Params.A2, Params.A3};
                if (c.value >= 0 && c.value < 3) pushDirect(ch, ids[c.value], (float) (c.value2 & 0xff) / 255.0f);
                break;
            }
            case KLATTSCH_VOICING:
                ch.voicingOverridden = c.value != 0xff;
                ch.ovVoicing = c.value == 0xff ? ch.insVoicing : (float) c.value / 255.0f;
                pushVoiceParam(ch, Params.VOICING, ch.ovVoicing);
                break;
            case KLATTSCH_ASPIRATION:
                ch.aspirationOverridden = c.value != 0xff;
                ch.ovAspiration = c.value == 0xff ? ch.insAspiration : (float) c.value / 255.0f;
                pushVoiceParam(ch, Params.ASPIRATION, ch.ovAspiration);
                break;
            case KLATTSCH_TILT:
                if ((c.value & 0xff) == 0xff) {
                    ch.tiltOverridden = false;
                    ch.ovTilt = ch.insTilt;
                } else {
                    ch.tiltOverridden = true;
                    int byteValue = c.value & 0xff;
                    ch.ovTilt = normalizedTilt(byteValue < 0x80 ? byteValue : byteValue - 0x100);
                }
                pushVoiceParam(ch, Params.TILT, ch.ovTilt);
                break;
            case KLATTSCH_EFFORT:
                ch.effortOverridden = c.value != 0xff;
                ch.ovEffort = c.value == 0xff ? ch.insEffort : (float) c.value / 255.0f;
                pushVoiceParam(ch, Params.EFFORT, ch.ovEffort);
                break;
            case KLATTSCH_VIBRATO:
                ch.vibratoOverridden = true;
                ch.vibRate = (float) ((c.value >> 4) & 15);
                ch.vibDepth = (float) (c.value & 15) * 4.0f;
                if (ch.synth != null) {
                    ParamUpdate u = new ParamUpdate();
                    u.set(Params.VIBRATO_RATE, ch.vibRate);
                    u.set(Params.VIBRATO_DEPTH, ch.vibDepth);
                    setEffectTarget(ch, u, true);
                }
                break;
            case KLATTSCH_TREMOLO:
                ch.tremoloOverridden = true;
                ch.tremRate = (float) ((c.value >> 4) & 15);
                ch.tremDepth = (float) (c.value & 15) / 15.0f;
                if (ch.synth != null) {
                    ParamUpdate u = new ParamUpdate();
                    u.set(Params.TREMOLO_RATE, ch.tremRate);
                    u.set(Params.TREMOLO_DEPTH, ch.tremDepth);
                    setEffectTarget(ch, u, true);
                }
                break;
            case KLATTSCH_GAIN:
                ch.gainOverridden = c.value != 0;
                ch.ovGain = c.value == 0 ? ch.insGain : (float) c.value / 16.0f;
                pushVoiceParam(ch, Params.GAIN, ch.ovGain);
                break;
            case KLATTSCH_BW_SCALE: {
                float oldScale = ch.bwScale;
                ch.bwScaleOverridden = c.value != 0;
                ch.bwScale = c.value == 0 ? ch.insBwScale : (float) c.value / 64.0f;
                if (ch.synth != null && ch.noteActive) {
                    scaleTargets(ch, new int[] {Params.BW1, Params.BW2, Params.BW3}, 3, ch.bwScale / oldScale);
                }
                break;
            }
            case KLATTSCH_FORMANT_SHIFT:
                ch.formantShiftOverridden = c.value != 0;
                setFormantShift(ch, c.value == 0 ? ch.insFormantShift : (float) c.value / 64.0f);
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < chans; i++) {
            if (chan[i].synth != null) chan[i].synth.finishPending();
            chan[i].queuedEventKind = QueuedEventKind.NONE;
        }
    }

    @Override
    public SharedChannel getChanState(int ch) {
        return chan[ch];
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        return chan[ch].std;
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void reset() {
        for (int i = 0; i < chans; i++) {
            Synth synth = chan[i] != null ? chan[i].synth : null;
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].std.setEngine(parent);
            if (synth != null) {
                synth.reset();
            } else {
                synth = new Synth(RATE);
            }
            chan[i].synth = synth;
        }
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = RATE;
        rate = RATE;
        bank = PhonemeBanks.resolve(flags.getString("bank", "ja-mokhtari-2000"));
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < chans; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        for (int i = 0; i < chans; i++) {
            if (!chan[i].rawFreq) chan[i].freqChanged = true;
        }
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        chans = Math.clamp(channels, 1, MAX_CHANS);
        for (int i = 0; i < chans; i++) isMuted[i] = false;
        setFlags(flags);
        reset();
        return chans;
    }
}
