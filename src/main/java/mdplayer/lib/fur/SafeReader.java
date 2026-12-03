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

import java.io.EOFException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;


/**
 * Little-endian reader over a byte array (port of safeReader.cpp).
 * <p>
 * Reading past the end throws an {@link UncheckedIOException} wrapping an {@link EOFException},
 * the equivalent of furnace's EndOfFileException.
 */
public class SafeReader {

    private final byte[] buf;
    private int pos;

    public SafeReader(byte[] buf) {
        this.buf = buf;
    }

    public int size() {
        return buf.length;
    }

    public int tell() {
        return pos;
    }

    public boolean seek(long where) {
        if (where < 0 || where > buf.length) return false;
        pos = (int) where;
        return true;
    }

    public boolean isEOF() {
        return pos >= buf.length;
    }

    private void need(int n) {
        if (pos + n > buf.length) throw new UncheckedIOException(new EOFException("at " + pos));
    }

    /** signed char */
    public int readC() {
        need(1);
        return buf[pos++];
    }

    /** unsigned char */
    public int readUC() {
        return readC() & 0xff;
    }

    /** signed short */
    public int readS() {
        need(2);
        int v = (buf[pos] & 0xff) | (buf[pos + 1] << 8);
        pos += 2;
        return (short) v;
    }

    /** unsigned short */
    public int readUS() {
        return readS() & 0xffff;
    }

    public int readI() {
        need(4);
        int v = (buf[pos] & 0xff) | ((buf[pos + 1] & 0xff) << 8) | ((buf[pos + 2] & 0xff) << 16) | (buf[pos + 3] << 24);
        pos += 4;
        return v;
    }

    public long readL() {
        long lo = readI() & 0xffffffffL;
        long hi = readI() & 0xffffffffL;
        return lo | (hi << 32);
    }

    public float readF() {
        return Float.intBitsToFloat(readI());
    }

    public double readD() {
        return Double.longBitsToDouble(readL());
    }

    public void read(byte[] dst, int off, int len) {
        need(len);
        System.arraycopy(buf, pos, dst, off, len);
        pos += len;
    }

    /** 4 character magic */
    public String readMagic() {
        return readMagic(4);
    }

    /** n character magic */
    public String readMagic(int n) {
        need(n);
        String s = new String(buf, pos, n, StandardCharsets.ISO_8859_1);
        pos += n;
        return s;
    }

    /** NUL terminated UTF-8 string */
    public String readString() {
        int start = pos;
        while (true) {
            need(1);
            if (buf[pos++] == 0) break;
        }
        return new String(buf, start, pos - start - 1, StandardCharsets.UTF_8);
    }

    /** fixed length string, stops at NUL */
    public String readString(int len) {
        need(len);
        int end = pos;
        while (end < pos + len && buf[end] != 0) end++;
        String s = new String(buf, pos, end - pos, StandardCharsets.UTF_8);
        pos += len;
        return s;
    }
}
