/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.fur;


/**
 * An engine command (port of DivCommand in dispatch.h).
 * <p>
 * {@link #chan} is relative to the song when the engine creates the command and is remapped
 * to the dispatch's channel before the dispatch sees it; {@link #dis} keeps the song channel.
 */
public final class DivCommand {

    public final DivCmd cmd;
    public int chan;
    public final int dis;
    public final int value, value2;

    public DivCommand(DivCmd cmd, int chan, int value, int value2) {
        this.cmd = cmd;
        this.chan = chan & 0xff;
        this.dis = chan & 0xff;
        this.value = value;
        this.value2 = value2;
    }

    public DivCommand(DivCmd cmd, int chan, int value) {
        this(cmd, chan, value, 0);
    }

    public DivCommand(DivCmd cmd, int chan) {
        this(cmd, chan, 0, 0);
    }

    public DivCommand(DivCmd cmd, int chan, boolean value, int value2) {
        this(cmd, chan, value ? 1 : 0, value2);
    }

    @Override
    public String toString() {
        return cmd + "(" + chan + ", " + value + ", " + value2 + ")";
    }
}
