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

import java.util.LinkedHashMap;
import java.util.Map;


/**
 * key=value configuration, used for chip flags and compat flags (port of config.cpp).
 */
public class DivConfig {

    private final Map<String, String> conf = new LinkedHashMap<>();

    public void loadFromMemory(String buf) {
        for (String line : buf.split("\n")) {
            int eq = line.indexOf('=');
            if (eq < 0) continue;
            conf.put(line.substring(0, eq), line.substring(eq + 1));
        }
    }

    public void clear() {
        conf.clear();
    }

    public boolean has(String key) {
        return conf.containsKey(key);
    }

    public boolean getBool(String key, boolean fallback) {
        String v = conf.get(key);
        if (v == null) return fallback;
        if (v.equals("true")) return true;
        if (v.equals("false")) return false;
        try {
            return Integer.parseInt(v.trim()) != 0;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public int getInt(String key, int fallback) {
        String v = conf.get(key);
        if (v == null) return fallback;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            // std::stoi accepts a leading number
            String t = v.trim();
            int i = 0;
            if (i < t.length() && (t.charAt(i) == '-' || t.charAt(i) == '+')) i++;
            while (i < t.length() && Character.isDigit(t.charAt(i))) i++;
            try {
                return Integer.parseInt(t.substring(0, i));
            } catch (NumberFormatException f) {
                return fallback;
            }
        }
    }

    public float getFloat(String key, float fallback) {
        String v = conf.get(key);
        if (v == null) return fallback;
        try {
            return Float.parseFloat(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public double getDouble(String key, double fallback) {
        String v = conf.get(key);
        if (v == null) return fallback;
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public String getString(String key, String fallback) {
        String v = conf.get(key);
        return v == null ? fallback : v;
    }

    public void set(String key, boolean value) {
        conf.put(key, value ? "true" : "false");
    }

    public void set(String key, int value) {
        conf.put(key, String.valueOf(value));
    }

    public void set(String key, String value) {
        conf.put(key, value);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        conf.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
        return sb.toString();
    }
}
