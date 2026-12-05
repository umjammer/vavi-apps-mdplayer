/*
 * AmiJa - a cycle-exact Amiga emulator in Java.
 * Copyright (C) 2026 zolfrik
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package mdplayer.lib.amiga;

import java.util.Arrays;
import java.util.function.IntConsumer;


/**
 * Paula's four audio channels, from AmiJa's {@code hardware/custom/Paula}
 * (https://github.com/zolfrik/amija-amiga-emulator).
 * <p>
 * Only the audio is kept: the channel state machine ({@link AudioChannel}) is AmiJa's as it is, the
 * registers, DMACON, ADKCON, the DMAL latch and the DMA word around it are cut down to what it uses.
 * The disk, the UART, the pots and the CPU's interrupt pipeline are gone, and with them Agnus: the
 * caller is the bus ({@link AmigaAudio}), which clocks Paula, latches its requests and runs its DMA
 * slots.
 * <p>
 * What changed
 * <ul>
 * <li>there is no CPU to answer an audio interrupt: a channel with its DMA on has it answered at once
 * (its INTREQ bit never stays set), one with its DMA off leaves it set, so a channel left playing in
 * interrupt mode stops at the second word, as it would with nobody to refill it</li>
 * <li>{@link #setReloadListener}: told when a channel's DMA pointer has been loaded from AUDxLC, the
 * moment a replayer may write the location of the next block</li>
 * <li>the output stage (ring buffer, rate correction, filters) is the caller's: {@link #output}</li>
 * </ul>
 */
public final class Paula {

    /** Master cycles from a DMA slot to the processing of its word: one CCK. */
    private static final int DMA_WORD_DELAY_MC = 2;

    private static final boolean AUDIO_VERIFY = false;

    private int adkcon;
    private int intreq;

    private final int[] audLCH = new int[4];
    private final int[] audLCL = new int[4];
    private final int[] audLEN = new int[4];
    private final int[] audPER = new int[4];
    private final int[] audVOL = new int[4];
    private final int[] audDAT = new int[4];
    private final AudioChannel[] audioChannels = new AudioChannel[4];
    private int activeAudioMask;
    /** Cycles accumulated and not yet applied to the period counters (see {@link #tick(int)}). */
    private int pendingAudioCycles;
    /** min(periodCounter) over the active channels; -1 = to be recomputed. */
    private int audioMinCounter = -1;
    /** Band-limits the channels' output edges into output samples (output state only). */
    private final BlepMixer blep = new BlepMixer();
    /** Pending cycles past which an idle Paula syncs anyway, so the count cannot overflow. */
    private static final int IDLE_SYNC_CYCLES = 1 << 30;

    private IntConsumer reloadListener;

    public Paula() {
        for (int i = 0; i < audioChannels.length; i++) {
            audioChannels[i] = new AudioChannel(i);
        }
        reset();
    }

    /** @param listener told the channel whose DMA pointer was just loaded from AUDxLC */
    public void setReloadListener(IntConsumer listener) {
        this.reloadListener = listener;
    }

    public void reset() {
        intreq = 0;
        adkcon = 0;
        Arrays.fill(audLCH, 0); Arrays.fill(audLCL, 0);
        Arrays.fill(audLEN, 0); Arrays.fill(audPER, 0);
        Arrays.fill(audVOL, 0); Arrays.fill(audDAT, 0);
        for (AudioChannel ch : audioChannels) ch.reset();
        activeAudioMask = 0;
        pendingAudioCycles = 0;
        audioMinCounter = -1;
    }

    /** Master cycles elapsed. */
    public long now() {
        return blep.now();
    }

    /**
     * Advances the period counters of the ACTIVE audio channels by {@code cycles} master
     * cycles. Gating on {@link #activeAudioMask} makes this method almost free when there is no
     * audio.
     */
    public void tick(int cycles) {
        blep.advance(cycles);
        if (activeAudioMask == 0) {
            int idle = pendingAudioCycles + cycles;
            audioMinCounter = -1;
            if (idle >= IDLE_SYNC_CYCLES) {
                syncAudioChannels();
            } else {
                pendingAudioCycles = idle;
            }
            return;
        }
        int min = audioMinCounter;
        if (min < 0) {
            min = audioMinCounter = computeAudioMinCounter();
        }
        int pending = pendingAudioCycles + cycles;
        if (pending < min) {
            // No channel can expire before `min`: nothing observable changes.
            pendingAudioCycles = pending;
            return;
        }
        pendingAudioCycles = 0;
        applyAudioCycles(pending);
        audioMinCounter = -1;
    }

    /**
     * Applies {@code cycles} master cycles to the period counters of the active channels.
     * Every channel's output span starts where the previous sync left it: a level that
     * differs from the recorded one changed there, at the mutation that followed that sync.
     */
    private void applyAudioCycles(int cycles) {
        long start = blep.now() - cycles;
        for (AudioChannel ch : audioChannels) {
            blep.beginSpan(ch.index, start, ch.level());
        }
        int mask = activeAudioMask;
        while (mask != 0) {
            int chan = Integer.numberOfTrailingZeros(mask);
            audioChannels[chan].tick(cycles);
            mask &= ~(1 << chan);
        }
    }

    private int computeAudioMinCounter() {
        int min = Integer.MAX_VALUE;
        int mask = activeAudioMask;
        while (mask != 0) {
            int chan = Integer.numberOfTrailingZeros(mask);
            AudioChannel ch = audioChannels[chan];
            int counter = ch.repeatsLastWord() ? Integer.MAX_VALUE : ch.periodCounter;
            if (counter < min) min = counter;
            if (ch.dmaWordDelay > 0 && ch.dmaWordDelay < min) min = ch.dmaWordDelay;
            if (ch.reloadRequestDelay > 0 && ch.reloadRequestDelay < min) min = ch.reloadRequestDelay;
            mask &= ~(1 << chan);
        }
        return min;
    }

    /**
     * Brings the period counters to the current cycle and invalidates the deadline. Called
     * before EVERY mutation that can shorten a counter or change the set of active channels.
     */
    private void syncAudioChannels() {
        int pending = pendingAudioCycles;
        pendingAudioCycles = 0;
        audioMinCounter = -1;
        applyAudioCycles(pending);
    }

    /**
     * The band-limited output of channel {@code chan}, {@code lag} master cycles before now, for
     * an output rate of {@code rate}: sample x latched volume, 1.0 a full-scale byte at volume 64.
     */
    public float output(int chan, int rate, double lag) {
        syncAudioChannels();
        int t = adkcon | (adkcon >> 4);
        float v = blep.output(chan, rate, lag);
        return (t & (1 << chan)) != 0 ? 0 : v; // a modulator is masked
    }

    // ---- DMAL and the audio DMA slots (Agnus) ----

    /**
     * Agnus loads the DMAL: the requests raised so far get this line's slots. A request raised
     * later waits for the next load.
     */
    public void latchDmaRequests() {
        syncAudioChannels();
        for (AudioChannel ch : audioChannels) {
            ch.dmalRequest = ch.dmaRequest;
            ch.dmalReload = ch.dmaRequest && ch.dmaReloadRequest;
            ch.dmaRequest = false;
            ch.dmaReloadRequest = false;
            ch.refreshActiveMask();
        }
    }

    /** Whether the DMAL in force gives channel {@code chan} its audio slot in this line. */
    public boolean isAudioDmaRequest(int chan) {
        return chan >= 0 && chan < 4 && audioChannels[chan].dmalRequest;
    }

    public int getAudioDmaAddress(int chan) {
        return chan >= 0 && chan < 4 ? audioChannels[chan].dmaPointer : 0;
    }

    /**
     * The word of an audio DMA slot. The slot is allocated one CCK before it runs, so a
     * DMACON write in between can turn the channel's DMA off while its cycle still happens:
     * the pointer moves on and the word reaches the channel as a CPU write to AUDxDAT would.
     */
    public void receiveAudioDmaWord(int chan, int value) {
        if (chan >= 0 && chan < 4) {
            syncAudioChannels();
            AudioChannel ch = audioChannels[chan];
            if (ch.dmaEnabled) {
                ch.receiveDmaWord(value);
            } else {
                ch.stepDmaPointer();
                audDAT[chan] = value & 0xFFFF;
                ch.writeData(value);
            }
        }
    }

    // ---- registers ----

    /** DMACON as it stands: DMAEN (bit 9) and AUDxEN (bits 0..3). */
    public void setAudioDmaEnabledMask(int dmacon) {
        syncAudioChannels();
        boolean master = (dmacon & 0x0200) != 0;
        for (int i = 0; i < audioChannels.length; i++) {
            boolean on = master && (dmacon & (1 << i)) != 0;
            if (on) intreq &= ~(0x0080 << i); // answered: see raiseAudioInterrupt
            audioChannels[i].setDmaEnabled(on);
        }
    }

    /** ADKCON, the audio bits (modulation). */
    public void setADKCON(int value) {
        boolean set = (value & 0x8000) != 0;
        int bits = value & 0x7FFF;
        syncAudioChannels();
        if (set) adkcon |= bits; else adkcon &= ~bits;
    }

    /** INTREQ: a write clearing (bit 15 off) a channel's request answers it. */
    public void setINTREQ(int value) {
        syncAudioChannels();
        if ((value & 0x8000) != 0) intreq |= value & 0x0780;
        else intreq &= ~(value & 0x0780);
    }

    /** A write to AUD0LCH..AUD3DAT ($0A0..$0DA). */
    public void writeAudioRegister(int address, int value) {
        int chan = (address - 0x0A0) >> 4;
        if (chan < 0 || chan > 3) return;
        syncAudioChannels();
        switch (address & 0xF) {
            case 0x0:
                audLCH[chan] = value & 0x001F;
                break;
            case 0x2:
                audLCL[chan] = value & 0xFFFE;
                break;
            case 0x4:
                audLEN[chan] = value & 0xFFFF;
                break;
            case 0x6:
                audPER[chan] = value & 0xFFFF;
                audioChannels[chan].reloadPeriodClocks();
                break;
            case 0x8:
                // The register only: it enters the mixer at the next period boundary, when
                // loadPeriod() latches the mixer volume. See AudioChannel.mixVolume.
                audVOL[chan] = Math.min(value & 0x7F, 64);
                break;
            case 0xA:
                audDAT[chan] = value & 0xFFFF;
                audioChannels[chan].writeData(value);
                break;
        }
    }

    /**
     * A channel requests its interrupt. AmiJa sets the INTREQ bit 2 CCK later and the CPU's handler
     * answers it; here no CPU runs, so a channel playing by DMA has it answered at once, and one in
     * interrupt mode keeps it set: nobody refills it, and it stops at the next request.
     */
    private void raiseAudioInterrupt(int channel) {
        if (!audioChannels[channel].dmaEnabled) {
            intreq |= 0x0080 << channel;
        }
    }

    private int shadowAddress(int chan) {
        return (((audLCH[chan] & 0x001F) << 16) | (audLCL[chan] & 0xFFFE)) & 0x1FFFFE;
    }

    private final class AudioChannel {

        private final int index;
        private boolean dmaEnabled;
        private boolean dmaRequest;
        /**
         * The pending request reloads the pointer: its slot fetches the word at the pointer
         * and then loads the pointer from AUDxLC instead of stepping it. Set on the request
         * that starts the channel and on the one for the last word of a block.
         */
        private boolean dmaReloadRequest;
        /**
         * The channel's bits in the DMAL last loaded: the line has an audio slot for it, and
         * that slot reloads the pointer instead of stepping it. They stay until the next load,
         * whatever the slot does.
         */
        private boolean dmalRequest;
        private boolean dmalReload;
        private int dmaPointer;
        private int remainingWords;
        private int nextWord;
        private boolean nextWordValid;
        private boolean nextWordEndsBlock;
        private int currentWord;
        private boolean currentWordValid;
        private boolean currentWordEndsBlock;
        private boolean dmaPriming;
        /**
         * The priming word has arrived and the <b>next</b> one is the first to play. It
         * matters for one reason: that word <b>does not decrement the remaining length</b>.
         * The length drops by one for the discarded priming word and then once for every
         * word that arrives <i>while the channel is playing</i>; the arrival that starts it
         * playing is neither, so it does not count. Counting it played <b>LEN-1</b> words per
         * block instead of LEN.
         */
        private boolean dmaFirstWord;
        /**
         * The channel is playing a word the CPU wrote to AUDxDAT with the DMA off (playing in
         * interrupt mode, as opposed to idle). It tells the write that <i>starts</i> the
         * channel (which requests the interrupt) from all the later ones, which are only the
         * refill the previous interrupt asked for and must not request another. See
         * {@link #writeData}.
         */
        private boolean cpuDriven;
        private int bytePhase;
        private int periodCounter;
        private int periodClocks;
        /**
         * The <b>latched</b> volume, the one that actually enters the mixer. AUDxVOL (the
         * register) gets in only at the period boundary (see {@link #loadPeriod()}), so a
         * volume write takes effect at the <b>next period boundary</b>, not at once
         * (docs/vamigats-paula-audio-plan.md section 9.4).
         */
        private int mixVolume;
        private float mixVolumeScale;
        private int currentSample;
        /**
         * Master cycles left before {@link #processDmaWord()}: the one-CCK delay with which a
         * word delivered by the DMA is processed (see {@link #receiveDmaWord}). 0 = nothing
         * pending.
         */
        private int dmaWordDelay;

        /** Master cycles until a block's reload request is raised; 0 = none pending. */
        private int reloadRequestDelay;

        private AudioChannel(int index) {
            this.index = index;
        }

        private void reset() {
            dmaEnabled = false;
            dmaRequest = false;
            dmaReloadRequest = false;
            dmalRequest = false;
            dmalReload = false;
            dmaPointer = 0;
            remainingWords = 0;
            nextWord = 0;
            nextWordValid = false;
            nextWordEndsBlock = false;
            currentWord = 0;
            currentWordValid = false;
            currentWordEndsBlock = false;
            dmaPriming = false;
            dmaFirstWord = false;
            cpuDriven = false;
            bytePhase = 0;
            periodClocks = computePeriodClocks();
            periodCounter = periodClocks;
            latchMixVolume();
            currentSample = 0;
            dmaWordDelay = 0;
            reloadRequestDelay = 0;
            refreshActiveMask();
        }

        /**
         * DMACON has switched the channel on or off.
         *
         * <p>Switching it <b>off does not stop the channel</b>. Only the DMA start-up, before
         * the first word plays, checks the enable and goes back to idle. A channel that is
         * playing only changes <i>who refills it</i>: it carries on in interrupt mode,
         * repeats the last AUDxDAT and stops only when the CPU stops acknowledging. That is
         * what {@code simple/dmaaud2} measures ("the frequency changes, because no samples
         * are fed into AUD0DAT any more") and what its twin {@code dmaaud1} shows, with the
         * level 4 handler still invoked seven seconds after the switch-off.
         *
         * <p>For the same reason <b>switching on depends on where the channel is</b>: the
         * start-up sequence (idle, priming, first word) belongs to an idle channel only. A
         * channel already playing sees the DMACON write only as a change of supplier.
         * {@code timing/dmatim2} is the idle channel (which must deliver the pending
         * end-of-block), {@code timing/dmatim3} the playing one (which must not start over).
         */
        private void setDmaEnabled(boolean enabled) {
            if (dmaEnabled == enabled) return;
            // The state BEFORE the DMACON write: with the DMA off, isPlaying() means playing
            // in interrupt mode, anything else is idle. The DMA start-up sequence belongs to
            // the idle case alone (see below).
            final boolean wasPlaying = isPlaying();
            dmaEnabled = enabled;
            if (enabled && wasPlaying) {
                // DMACON switches the DMA on for a channel that <b>is still playing</b>:
                // nothing happens. No priming, no immediate request: the DMA simply resumes
                // refilling at the next period boundary, the normal path of
                // advanceSampleByte()/loadCurrentWord().
                //
                // Starting from the priming again costs three errors in a row, all visible
                // on vAmigaTS timing/dmatim3 (plan section 23.3): an interrupt request of the
                // wrong kind (start instead of end-of-block), the remaining length out of
                // phase and so no end-of-block on the next line, and the pointer stepping
                // instead of reloading at every loop.
                cpuDriven = false;      // the DMA takes the place of interrupt mode
                refreshActiveMask();
                return;
            }
            if (enabled) {
                // Idle -> priming. If the channel was IDLE and carries an end-of-block not
                // yet delivered, switching the DMA on <b>delivers it at once</b>. It is the
                // only audio interrupt raised by a DMACON write rather than by a slot or a
                // period boundary; without it vAmigaTS timing/dmatim2 missed a whole
                // handler invocation at lines 112 and 160 (plan section 23). It exists only
                // because the pending end-of-block SURVIVES the switch-off: see
                // clearDmaPipeline().
                //
                // `cpuDriven` is already false here: this branch is taken only with
                // `wasPlaying` false, which with the DMA off is exactly `!cpuDriven`.
                // The start request fetches at the pointer the channel was left with, and its
                // slot then loads the pointer from AUDxLC.
                reloadDmaLength();
                dmaPriming = true;
                if (nextWordEndsBlock) {
                    nextWordEndsBlock = false;
                    raiseAudioInterrupt(index);
                }
                requestNextWord(true);
                dmaReloadRequest = true;
            } else if (dmaPriming || dmaFirstWord) {
                // Start-up (priming or first word): the channel has played nothing yet and
                // will not, it goes back to idle (dmaonoff1).
                clearDmaPipeline();
            } else {
                // Playing: the channel survives. Only the DMA pipeline drops; the queued
                // word is not really lost, since AUDxDAT holds it and the refill picks it
                // up from there (advanceSampleByte, fallback branch).
                // A word request already raised stays pending: the next DMAL hands it over
                // and, while any audio channel has DMA on, its slot still runs and delivers
                // the word as a CPU write to AUDxDAT (receiveAudioDmaWord).
                nextWord = 0;
                nextWordValid = false;
                // `nextWordEndsBlock` is NOT cleared: see clearDmaPipeline(). Keeping it is
                // inert while the DMA stays off (only loadCurrentWord() and
                // consumeQueuedWord() consume it, both behind `nextWordValid`) and becomes
                // observable when the DMA is switched on again.
                cpuDriven = true;
            }
            refreshActiveMask();
        }

        /**
         * The channel goes back to idle.
         *
         * <p><b>It does not clear the pending end-of-block.</b> The flag survives the DMA
         * switch-off and stays until switching it on again delivers it
         * ({@link #setDmaEnabled}). Only a real <b>reset</b> clears it, in {@link #reset()}.
         */
        private void clearDmaPipeline() {
            // The pending word and reload requests are not cleared: only the DMAL load
            // consumes them (see setDmaEnabled).
            remainingWords = 0;
            nextWord = 0;
            nextWordValid = false;
            currentWord = 0;
            currentWordValid = false;
            currentWordEndsBlock = false;
            dmaPriming = false;
            dmaFirstWord = false;
            cpuDriven = false;
            bytePhase = 0;
            // currentSample is NOT cleared: a channel that stops stays at the last value
            // it output, it does not return to zero (see advanceSampleByte()).
        }

        /**
         * The channel is playing: the only state in which the period counter runs.
         *
         * <p>The others: {@code dmaPriming}/{@code dmaFirstWord} are the DMA start-up (first
         * word not playing yet), and "neither DMA nor interrupt mode" is idle.
         */
        private boolean isPlaying() {
            if (dmaEnabled) {
                return !dmaPriming && !dmaFirstWord;
            }
            return cpuDriven;
        }

        /**
         * Advances the channel by {@code cycles} master cycles, <b>integrating</b> its output.
         *
         * <p>Between two expiries of the period counter the channel's output is constant, so
         * the integral over the interval is exact: each value is weighted by the number of
         * cycles it stayed at the output. The counter is decremented piecewise to know
         * <i>how long</i> each value lasted.
         */
        private void tick(int cycles) {
            if (reloadRequestDelay > 0) {
                reloadRequestDelay -= cycles;
                if (reloadRequestDelay <= 0) {
                    reloadRequestDelay = 0;
                    dmaRequest = true;
                    dmaReloadRequest = true;
                }
            }
            // The interval is split at the deadline of the pending DMA word, so the
            // deferred handler lands on the exact master cycle, not at the end of the
            // interval. computeAudioMinCounter() accounts for the same deadline, so there is
            // at most one split per call, but the loop handles more anyway.
            while (dmaWordDelay > 0 && dmaWordDelay <= cycles) {
                int step = dmaWordDelay;
                dmaWordDelay = 0;
                advancePeriod(step);
                cycles -= step;
                processDmaWord();
            }
            if (dmaWordDelay > 0) {
                dmaWordDelay -= cycles;
            }
            advancePeriod(cycles);
        }

        private void advancePeriod(int cycles) {
            if (cycles == 0) {
                return;
            }
            if (!isPlaying()) {
                // Idle or starting up: the period counter does NOT run. During the DMA
                // start-up, running it would give the channel premature period boundaries
                // that consume words: on dmamod3 that swapped volume and period for good,
                // since the table's words alternate. When idle, they would be boundaries
                // requesting refill interrupts from a channel that is not playing.
                //
                // The output still holds: the sample stays, and dropping it from the active
                // mask would count it as zero.
                hold(cycles);
                return;
            }
            int remaining = cycles;
            while (remaining >= periodCounter) {
                int step = periodCounter;
                hold(step);
                remaining -= step;
                // The boundary decides first and latches the volume after: a channel in
                // interrupt mode that stops here for want of a refill keeps the volume
                // it had, so a VOL written meanwhile does not reach the held sample.
                boolean latch = dmaEnabled || bytePhase == 0;
                periodCounter = periodClocks;   // periodClocks >= 2: the loop always ends
                advanceSampleByte();
                if (latch && isPlaying()) latchMixVolume();
                if (bytePhase == 0 && !currentWordValid && remaining >= 2 * periodClocks
                        && repeatsLastWord()) {
                    remaining = skipRepeatedWords(remaining);
                }
            }
            hold(remaining);
            periodCounter -= remaining;
        }

        /**
         * The channel plays AUDxDAT over and over and its period boundaries change nothing
         * outside it: DMA on and playing, no word queued and no end-of-block pending, the
         * word request already raised (raising it again is idempotent), at least two words
         * left in the block (so no reload of the length and no delayed reload request), and
         * no modulation in either direction (ADKCON writes are synced). Every boundary then
         * reloads AUDxDAT as the current word, raises the same request again and latches the
         * same volume; the state repeats every two boundaries. Every mutation that can break
         * one of these conditions syncs the channels first, so the property holds for the
         * whole interval between two syncs.
         */
        private boolean repeatsLastWord() {
            return dmaEnabled && !dmaPriming && !dmaFirstWord
                    && !nextWordValid && !nextWordEndsBlock && dmaRequest
                    && remainingWords >= 2
                    && !isModulator()
                    && (index == 0 || (adkcon & (0x11 << (index - 1))) == 0);
        }

        /**
         * Plays the whole words of {@code remaining} cycles without stepping the channel,
         * from a word boundary (low byte just out, counter rearmed) of a channel that
         * {@link #repeatsLastWord() repeats its last word}: every word holds the byte on the
         * output for one period and the high byte of AUDxDAT for the next, then puts out the
         * low byte, and leaves the channel in the state it found it in. Returns the cycles
         * left, fewer than two periods.
         */
        private int skipRepeatedWords(int remaining) {
            final int wordCycles = 2 * periodClocks;
            final int words = remaining / wordCycles;
            final int word = audDAT[index] & 0xFFFF;
            final int hi = (byte) (word >>> 8);
            final int lo = (byte) word;
            if (AUDIO_VERIFY) {
                int left = remaining;
                while (left >= wordCycles) {
                    for (int b = 0; b < 2; b++) {
                        hold(periodClocks);
                        left -= periodClocks;
                        advanceSampleByte();
                        latchMixVolume();
                    }
                }
                if (currentSample != lo || currentWord != word
                        || bytePhase != 0 || currentWordValid || !repeatsLastWord()) {
                    System.out.printf("[PAULA] audioverify: closed form of channel %d differs"
                            + " (sample %d/%d)%n", index, currentSample, lo);
                }
                return left;
            }
            final float vol = mixVolumeScale;
            for (int w = 0; w < words; w++) {
                blep.hold(index, currentSample * vol, periodClocks);
                blep.hold(index, hi * vol, periodClocks);
                currentSample = lo;
            }
            currentWord = word;
            return remaining - words * wordCycles;
        }

        /**
         * Rearms the period counter <b>and latches the volume</b>. The two go together: the
         * volume the mixer uses for the sample about to come out is the one AUDxVOL had at
         * the period boundary. See {@link #mixVolume}.
         *
         * <p><b>With the DMA off the low-byte boundary does not latch</b>: it rearms the
         * counter without touching the volume. A channel in interrupt mode therefore latches
         * the volume <b>once per word</b>, at the high-byte boundary, not twice. It shows on
         * all manual volume modulation ({@code irqmod1}, {@code irqmod3}), where one latch
         * too many moves every step of the ramp half a period early.
         */
        private void loadPeriod() {
            periodCounter = periodClocks;
            if (dmaEnabled || bytePhase == 0) {
                latchMixVolume();
            }
        }

        private void latchMixVolume() {
            mixVolume = Math.min(audVOL[index] & 0x7F, 64);
            mixVolumeScale = mixVolume / (128.0f * 64.0f);
        }

        /** The current latched volume, for {@link Paula#getAudioMixerOutput(int)}. */
        private int mixVolume() {
            return mixVolume;
        }

        /** What the channel puts out now. */
        private float level() {
            return currentSample * mixVolumeScale;
        }

        /** The channel holds its current output for {@code cycles} master cycles. */
        private void hold(int cycles) {
            blep.hold(index, currentSample * mixVolumeScale, cycles);
        }

        /**
         * CPU write to AUDxDAT. With the DMA on it only refills; with the DMA off it is
         * interrupt mode, and the only place a write can request an interrupt: <b>only</b>
         * the write that finds the channel idle, and only with no interrupt of the channel
         * already pending (then the channel stays idle).
         *
         * <p>Raising AUDxIR at <i>every</i> write would lock the machine: the level 4 handler
         * that refills the sample would rearm itself before its own RTE, re-enter at once,
         * and lower interrupts (VERTB first) would never be served again. In interrupt mode
         * the period sets the pace: {@link #advanceSampleByte()} asks for the next word when
         * both bytes have played.
         */
        private void writeData(int value) {
            nextWord = value & 0xFFFF;
            nextWordValid = true;
            nextWordEndsBlock = false;
            if (dmaEnabled) {
                // A modulator never plays its word: it reads it from audDAT at period
                // boundaries (see advanceModulator).
                if (!currentWordValid && !isModulator()) {
                    loadCurrentWord();
                }
                refreshActiveMask();
                return;
            }
            if (cpuDriven) {
                // Refill requested by the previous interrupt: the word waits,
                // advanceSampleByte() takes it at the end of the period.
                refreshActiveMask();
                return;
            }
            if ((intreq & (0x0080 << index)) != 0) {
                // The channel's interrupt is still pending: the channel does not restart.
                refreshActiveMask();
                return;
            }
            cpuDriven = true;
            raiseAudioInterrupt(index);
            if (isModulator()) {
                // Loading the word into a modulator plays nothing: it applies the VOLUME
                // modulation, and applies it HERE, as the channel starts playing, not at
                // the first period boundary. The first boundary is therefore the PERIOD
                // one: bytePhase starts from 1.
                //
                // Starting it from 0 shifts the whole modulation table by half a period,
                // and on a table alternating volume and period (irqmod3/4) swaps the two
                // for good: the volume words ended up in AUDxPER, the modulated channel
                // stopped at the first loop and the trace closed at 61 events instead of
                // 13995.
                if ((adkcon & (1 << index)) != 0) {
                    audioChannels[index + 1].setModulatedVolume(audDAT[index]);
                }
                consumeQueuedWord();
                loadPeriod();
                bytePhase = 1;
            } else {
                loadCurrentWord();
                loadPeriod();
                // ...and the high byte comes out at the SAME instant, at the AUDxDAT write,
                // not one period later. In a trace aligned on its own first event the shift
                // is invisible, but it moves the handler's yellow bands by a whole period
                // against the sound, which is what the screenshot sees.
                advanceSampleByte();
            }
            refreshActiveMask();
        }

        /**
         * The DMA slot has delivered the word. Only the data, and for a channel already
         * playing the end-of-block flag, take effect here; everything else is armed
         * {@link #DMA_WORD_DELAY_MC} master cycles later, <b>one CCK after</b> the slot.
         *
         * <p>Measured on {@code timing/dmalen0} (plan section 22): the slot falls at hpos 17
         * and the interrupt request follows exactly 1 CCK later, on every branch and on all
         * eight lines of the block. Without this CCK the handler takes the previous
         * instruction boundary and the band moves by 5 CCK = 20 px. The other half, that a
         * word reaching a channel already playing does not start playing at all, is section
         * 21.
         */
        private void receiveDmaWord(int value) {
            audDAT[index] = value & 0xFFFF;
            nextWord = value & 0xFFFF;
            nextWordValid = true;

            stepDmaPointer();
            if (!dmaPriming && !dmaFirstWord) {
                // The end-of-block flag is set AT ONCE, before the delay. The length
                // decrement that justifies it happens in the deferred handler, so its
                // result is anticipated here: `<= 1` and not `== 1`, because the decrement
                // is clamped at zero and the remaining length stays there until
                // `requestNextWord()` reloads the block. With `== 1` the word after the
                // end-of-block one lost its own interrupt (dmalen0: one request fewer per
                // block).
                nextWordEndsBlock = remainingWords <= 1;
            }
            dmaWordDelay = DMA_WORD_DELAY_MC;
            refreshActiveMask();
        }

        /** The deferred processing of a DMA word, one CCK after the slot. See {@link #receiveDmaWord}. */
        private void processDmaWord() {
            if (dmaPriming) {
                nextWord = 0;
                nextWordValid = false;
                nextWordEndsBlock = false;
                dmaPriming = false;
                dmaFirstWord = true;
                raiseAudioInterrupt(index);
                // The request is decided on the length before this word is counted.
                requestNextWord(true);
                if (remainingWords != 1) {
                    remainingWords = (remainingWords - 1) & 0xFFFF;
                }
                refreshActiveMask();
                return;
            }
            final boolean startsPlayback = dmaFirstWord;
            if (dmaFirstWord) {
                // First word -> playing: this word starts playing but does not decrement
                // LEN, and it is HERE that the period counter restarts.
                dmaFirstWord = false;
                loadPeriod();
                nextWordEndsBlock = remainingWords == 0;
            } else if (remainingWords == 1) {
                // The last word of the block reloads the length at once, from AUDxLEN as it
                // stands: a LEN written afterwards belongs to the block after next, and the
                // next request still sees one word left, so it reloads the pointer.
                reloadDmaLength();
            } else if (remainingWords > 0) {
                remainingWords--;
            }

            // A word reaching a channel ALREADY playing does not start playing at the DMA
            // slot: only the remaining length is updated. The word enters at the next period
            // boundary, and that is where the end-of-block interrupt is raised.
            //
            // Measured on vAmigaTS timing/dmatim5 (docs/vamigats-paula-audio-plan.md
            // section 21): channel 0's DMA slot falls at hpos 17, but the interrupt comes 1
            // or 2 CCK later depending on the byte phase of the channel. With AUD0PER=1
            // requesting it in the slot's own cycle made the level 4 handler miss the main
            // loop's `dbra` boundary, moving the yellow band by 6 CCK.
            //
            // Only the start (first word -> playing) is immediate. A modulator never plays
            // its word: it reads it from audDAT at period boundaries (advanceModulator).
            if (startsPlayback && !currentWordValid && !isModulator()) {
                loadCurrentWord();
            }
            if (startsPlayback) {
                // ...and the first byte comes out AT ONCE, not at the next period boundary.
                // Waiting a whole period is invisible in a trace aligned on its own first
                // event, but not when the channel is switched off early: dmaonoff2 keeps
                // the DMA on for two lines only, and then played nothing instead of 486
                // events.
                advanceSampleByte();
            }
            refreshActiveMask();
        }

        /**
         * The channel is <b>modulating</b> the next one: ADKCON gave it the volume (bit
         * {@code index}) or the period (bit {@code index+4}) of channel {@code index+1}.
         * Channel 3 modulates nobody, but its bits mute it all the same; that is done by
         * {@link Paula#getAudioMixerOutput(int)}, not by this method.
         */
        private boolean isModulator() {
            return index < 3 && (adkcon & (0x11 << index)) != 0;
        }

        private void advanceSampleByte() {
            if (isModulator()) {
                advanceModulator();
                return;
            }
            if (!currentWordValid && cpuDriven && !dmaEnabled) {
                // Both bytes of the word have played: HERE interrupt mode asks for the
                // refill, one period after the low byte. If the previous interrupt is still
                // pending the CPU did not refill in time and the channel stops.
                boolean stillPending = (intreq & (0x0080 << index)) != 0;
                raiseAudioInterrupt(index);
                if (stillPending) {
                    // The channel goes idle and the period counter stops (isPlaying()
                    // turns false). currentSample is NOT touched: the output stays frozen
                    // at the last byte played. Clearing it added a "-> 0" event per loop to
                    // dmaonoff2: 728 events instead of 486.
                    cpuDriven = false;
                    nextWordValid = false;
                    refreshActiveMask();
                    return;
                }
            }
            if (!currentWordValid && !loadCurrentWord()) {
                // The word is loaded unconditionally: without a refill the channel plays
                // the last word written again instead of going silent, and stops at the
                // first interrupt not served (the check above). That keeps the pace of one
                // interrupt every two periods.
                //
                // It holds with the DMA ON too: if the audio slot has not delivered the
                // word yet, Paula plays the content of AUDxDAT again, not silence. It is
                // the safety net behind the early request in loadCurrentWord(): a period
                // of zero is an audible hole, a repeated word is not.
                currentWord = audDAT[index] & 0xFFFF;
                currentWordValid = true;
                currentWordEndsBlock = false;
                bytePhase = 0;
                if (dmaEnabled && nextWordEndsBlock) {
                    // ...and the pending end-of-block is delivered HERE, even if the DMA has
                    // not delivered anything (yet): loading the word and checking the flag
                    // are separate. The flag travels with the queued word, so without this
                    // branch an end-of-block that survived a DMA switch-off (section 23.2)
                    // would never be delivered: on timing/dmatim3 the interrupt comes at
                    // vpos 144 and 160, the first period boundary after DMACON switched a
                    // still-playing channel back on.
                    nextWordEndsBlock = false;
                    raiseAudioInterrupt(index);
                }
            }

            int raw = bytePhase == 0 ? (currentWord >>> 8) & 0xFF : currentWord & 0xFF;
            currentSample = (byte) raw;
            bytePhase++;
            if (bytePhase >= 2) {
                bytePhase = 0;
                currentWordValid = false;
                currentWordEndsBlock = false;
            }
            // No request here: a channel asks for its next word only at a word boundary
            // (loadCurrentWord), so a word lost to a merged slot is asked for again one
            // word later, not one sample later.
            refreshActiveMask();
        }

        private boolean loadCurrentWord() {
            if (!nextWordValid) {
                if (dmaEnabled) requestNextWord(false);
                return false;
            }
            currentWord = nextWord;
            currentWordValid = true;
            currentWordEndsBlock = nextWordEndsBlock;
            nextWordValid = false;
            nextWordEndsBlock = false;
            bytePhase = 0;
            if (currentWordEndsBlock) {
                raiseAudioInterrupt(index);
            }
            // The request for the next word is ALWAYS raised when a word starts playing,
            // the last one of the block included, whatever the remaining length; the
            // request itself chooses between a normal request and one that reloads the
            // pointer (one word left).
            //
            // Skipping it at the block boundary takes a whole word of lead away from the
            // DMA: the request would start only after the last word had played in full,
            // and the audio slot comes once per line (454 cycles). With a short period the
            // word arrived late and the channel stayed at ZERO for a whole period: on a
            // 10 kHz square wave, 40 holes per second, sidebands ~39.5 Hz from the
            // fundamental and as strong as the fundamental itself.
            if (dmaEnabled) {
                requestNextWord(false);
            }
            refreshActiveMask();
            return true;
        }

        /**
         * A period boundary on a <b>modulator</b> channel.
         *
         * <p>A modulator runs the same state machine as a normal channel, but its two period
         * boundaries <b>do not do the same thing</b>:
         * <ul>
         *   <li><b>high-byte boundary</b>: sets the next channel's volume if ADKCON asks
         *       for volume modulation;</li>
         *   <li><b>low-byte boundary</b>: sets the next channel's period if ADKCON asks for
         *       period modulation.</li>
         * </ul>
         *
         * <p>The word is always <b>the last one arrived</b> ({@code audDAT[index]}): a
         * modulator plays nothing.
         *
         * <p>And the request for the next word starts at different boundaries: at the high
         * one only with volume modulation (or with neither), at the low one only with period
         * modulation. With <b>both</b> modulations on it starts at both, so the channel
         * consumes <b>one word per period</b> instead of one every two: one feeds the
         * volume, the next the period, alternating. That is how the table of
         * {@code dmamod3} is written ({@code 0,0, 1,0, 0,2, 2,0, ...}), and why
         * {@code dmamod4}, which has an odd number of them, "swaps volume and period on
         * alternate loops".
         *
         * <p>Taking volume <i>and</i> period from the same word puts words meant for the
         * volume into AUDxPER: {@code $0002} becomes a 2 CCK period and the channel explodes
         * (594169 events instead of 13996).
         */
        private void advanceModulator() {
            final boolean audav = (adkcon & (1 << index)) != 0;
            final boolean audap = (adkcon & (0x10 << index)) != 0;

            currentSample = 0;      // a modulator is silent
            if (bytePhase == 0) {
                if (audav) {
                    audioChannels[index + 1].setModulatedVolume(audDAT[index]);
                    consumeQueuedWord();
                    askForNextWord(true);
                }
            } else {
                if (audap) {
                    audioChannels[index + 1].setModulatedPeriod(audDAT[index]);
                    consumeQueuedWord();
                    askForNextWord(false);
                }
            }
            bytePhase ^= 1;
            refreshActiveMask();
        }

        /**
         * Releases the queued word. A modulator does not play it (it always reads AUDxDAT),
         * but the queue must be emptied all the same, since {@code nextWordValid} is what
         * keeps a second request from starting. The end-of-block interrupt fires here, next
         * to the request for the next word.
         */
        private void consumeQueuedWord() {
            if (!nextWordValid) return;
            nextWordValid = false;
            if (nextWordEndsBlock) {
                nextWordEndsBlock = false;
                raiseAudioInterrupt(index);
            }
        }

        /**
         * Asks for the next word: by DMA if the channel is in DMA, by interrupt if it runs
         * in manual mode ({@code irqmod*}).
         *
         * <p>{@code checkPendingIrq} tells the two period boundaries apart, and the
         * distinction is essential. The check "the previous interrupt is still pending, so
         * the CPU did not refill in time, so the channel stops" applies <b>only at the
         * high-byte boundary</b>; the low-byte one requests without checking. Applying it at
         * both stops the channel at the first loop when ADKCON asks for both modulations,
         * since the two interrupts fall half a period apart and the second always finds the
         * first pending: {@code irqmod3} went from 13995 events to 61.
         */
        private void askForNextWord(boolean checkPendingIrq) {
            if (dmaEnabled) {
                requestNextWord(false);
                return;
            }
            if (!cpuDriven) return;
            boolean stillPending = checkPendingIrq && (intreq & (0x0080 << index)) != 0;
            raiseAudioInterrupt(index);
            if (stillPending) {
                cpuDriven = false;
                nextWordValid = false;
            }
        }

        /**
         * Volume set by the previous channel. It sets the register, <b>not</b> the latched
         * volume: the value enters the mixer at the next period boundary, not at once. See
         * {@link #mixVolume}.
         */
        private void setModulatedVolume(int word) {
            audVOL[index] = Math.min(word & 0x7F, 64);
        }

        /**
         * Period set by the previous channel. The running counter is <b>not</b> rearmed: the
         * new period applies from the next period boundary. Rearming it at once would
         * shorten or lengthen the period in progress.
         */
        private void setModulatedPeriod(int word) {
            audPER[index] = word & 0xFFFF;
            periodClocks = computePeriodClocks();
        }

        /**
         * Raises the request for the next word. It is raised again while one is still pending,
         * since the next DMAL load hands over whatever is pending by then: with a single word
         * left in the block it adds the pointer reload to a request that did not have it.
         * At a period boundary, the request for the last word of a block is only the reload
         * request, and it is raised one CCK later: a DMAL loaded on the cycle of the boundary
         * does not see it, and switching DMA off meanwhile does not cancel it. A start-up
         * request (DMA switched on, first word) is raised at once.
         */
        private void requestNextWord(boolean startup) {
            if (!dmaEnabled || nextWordValid) return;
            if (remainingWords == 0) {
                reloadDmaLength();
            }
            if (!startup && remainingWords == 1) {
                if (reloadRequestDelay == 0) reloadRequestDelay = DMA_WORD_DELAY_MC;
                refreshActiveMask();
                return;
            }
            dmaReloadRequest = (dmaRequest && dmaReloadRequest) || remainingWords == 1;
            dmaRequest = true;
            refreshActiveMask();
        }

        private void reloadDmaLength() {
            remainingWords = audLEN[index] & 0xFFFF;
            if (remainingWords == 0) {
                remainingWords = 0x10000;
            }
        }

        /** The pointer after this channel's DMA slot: stepped, or reloaded from AUDxLC. */
        private void stepDmaPointer() {
            dmaPointer = dmalReload ? shadowAddress(index) : (dmaPointer + 2) & 0x1FFFFE;
            if (dmalReload && reloadListener != null) reloadListener.accept(index); // mdplayer
        }

        private int computePeriodClocks() {
            int per = audPER[index] & 0xFFFF;
            if (per == 0) per = 0x10000;
            return Math.max(2, per * 2);
        }

        /**
         * CPU write to AUDxPER. Like {@link #setModulatedPeriod}, it updates the period length
         * only: the period in progress ends with the old length.
         */
        private void reloadPeriodClocks() {
            periodClocks = computePeriodClocks();
        }

        private void refreshActiveMask() {
            // cpuDriven is part of the condition because interrupt mode lives on the period
            // counter: a channel leaving the mask would stop counting and never ask for the
            // next word again.
            boolean active = dmaEnabled || dmaRequest || nextWordValid || currentWordValid
                    || cpuDriven || currentSample != 0 || dmaWordDelay > 0 || reloadRequestDelay > 0;
            if (active) activeAudioMask |= (1 << index);
            else        activeAudioMask &= ~(1 << index);
        }
    }

}
