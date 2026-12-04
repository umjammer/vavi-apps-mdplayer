/*
 * klattsch-cpp (MIT License, Copyright (c) 2026 Tony Gies), ported.
 */

package mdplayer.lib.klattsch;


/** klattsch::PhonemeRecord; params and glideTo are {@link Params} arrays (not to be changed) */
public record PhonemeRecord(String name, float[] params, float[] glideTo, boolean hasGlide, boolean isStop) {
}
