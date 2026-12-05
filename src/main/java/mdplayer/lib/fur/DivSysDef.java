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

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;


/**
 * A system definition (port of sysDef.h), the tables live in {@link SysDefs}.
 */
public class DivSysDef {

    /** thrown by an effect value conversion that refuses the effect (DivDoNotHandleEffect) */
    public static class DoNotHandleEffect extends RuntimeException {
        public DoNotHandleEffect() {
            super(null, null, false, false);
        }
    }

    /** EffectValConversion */
    @FunctionalInterface
    public interface EffectValConversion {
        int apply(int cmd, int val);
    }

    public static class EffectHandler {
        public final DivCmd dispatchCmd;
        public final String description;
        public final EffectValConversion val;
        public final EffectValConversion val2;

        public EffectHandler(DivCmd dispatchCmd, String description) {
            this(dispatchCmd, description, null, null);
        }

        public EffectHandler(DivCmd dispatchCmd, String description, EffectValConversion val) {
            this(dispatchCmd, description, val, null);
        }

        public EffectHandler(DivCmd dispatchCmd, String description, EffectValConversion val, EffectValConversion val2) {
            this.dispatchCmd = dispatchCmd;
            this.description = description;
            this.val = val;
            this.val2 = val2;
        }
    }

    /** std::unordered_map semantics: insert never replaces an existing key */
    public static class EffectHandlerMap extends HashMap<Integer, EffectHandler> {
        public EffectHandlerMap() {
        }

        public EffectHandlerMap(EffectHandlerMap other) {
            super(other);
        }

        @SafeVarargs
        final void insert(Map.Entry<Integer, EffectHandler>... entries) {
            for (Map.Entry<Integer, EffectHandler> e : entries) putIfAbsent(e.getKey(), e.getValue());
        }

        void insertFrom(EffectHandlerMap other) {
            other.forEach(this::putIfAbsent);
        }

        void emplace(int key, EffectHandler h) {
            putIfAbsent(key, h);
        }
    }

    // effect handler helpers

    static Map.Entry<Integer, EffectHandler> e(int effect, EffectHandler h) {
        return Map.entry(effect, h);
    }

    @SafeVarargs
    static EffectHandlerMap map(Map.Entry<Integer, EffectHandler>... entries) {
        EffectHandlerMap m = new EffectHandlerMap();
        m.insert(entries);
        return m;
    }

    static EffectValConversion constVal(int v) {
        return (c, val) -> v;
    }

    static final EffectValConversion effectVal = (c, val) -> val;

    static final EffectValConversion negEffectVal = (c, val) -> -val;

    static EffectValConversion effectValAnd(int mask) {
        return (c, val) -> val & mask;
    }

    static EffectValConversion effectValShift(int shift) {
        return (c, val) -> val << shift;
    }

    static EffectValConversion effectOpVal(int maxOp) {
        return (c, val) -> {
            if ((val >> 4) > maxOp) throw new DoNotHandleEffect();
            return (val >> 4) - 1;
        };
    }

    static EffectValConversion effectOpValNoZero(int maxOp) {
        return (c, val) -> {
            if ((val >> 4) < 1 || (val >> 4) > maxOp) throw new DoNotHandleEffect();
            return (val >> 4) - 1;
        };
    }

    static EffectValConversion effectValLong(int bits) {
        return (c, val) -> ((c & ((1 << (bits - 8)) - 1)) << 8) | val;
    }

    static EffectValConversion effectValLongShift(int bits, int shift) {
        return (c, val) -> (((c & ((1 << (bits - 8)) - 1)) << 8) | val) << shift;
    }

    public final String name;
    public final String nameJ;
    public final String description;
    public final int id;
    public final int idDMF;
    public final int channels, minChans, maxChans;
    public final boolean isFM, isSTD, isCompound;
    public final int waveWidth, waveHeight;
    public final int vgmVersion;
    public final int sampleFormatMask;
    public final EffectHandlerMap effectHandlers;
    public final EffectHandlerMap postEffectHandlers;
    public final EffectHandlerMap preEffectHandlers;

    private DivSysDef(String name, String nameJ, int id, int idDMF, int channels, int minChans, int maxChans,
                      boolean isFM, boolean isSTD, int vgmVersion, boolean isCompound, int sampleFormatMask, int waveWidth, int waveHeight,
                      String description,
                      EffectHandlerMap effectHandlers, EffectHandlerMap postEffectHandlers, EffectHandlerMap preEffectHandlers) {
        this.name = name;
        this.nameJ = nameJ;
        this.description = description;
        this.id = id;
        this.idDMF = idDMF;
        this.channels = channels;
        this.minChans = minChans;
        this.maxChans = maxChans;
        this.isFM = isFM;
        this.isSTD = isSTD;
        this.isCompound = isCompound;
        this.waveWidth = waveWidth;
        this.waveHeight = waveHeight;
        this.vgmVersion = vgmVersion;
        this.sampleFormatMask = sampleFormatMask;
        this.effectHandlers = effectHandlers != null ? effectHandlers : new EffectHandlerMap();
        this.postEffectHandlers = postEffectHandlers != null ? postEffectHandlers : new EffectHandlerMap();
        this.preEffectHandlers = preEffectHandlers != null ? preEffectHandlers : new EffectHandlerMap();
    }

    private static final Map<DivSystem, DivSysDef> sysDefs = new EnumMap<>(DivSystem.class);
    private static final Map<Integer, DivSystem> sysFileMapFur = new HashMap<>();
    private static final Map<Integer, DivSystem> sysFileMapDMF = new HashMap<>();

    static void def(DivSystem sys, String name, String nameJ, int id, int idDMF, int channels, int minChans, int maxChans,
                    boolean isFM, boolean isSTD, int vgmVersion, boolean isCompound, int sampleFormatMask, int waveWidth, int waveHeight,
                    String description, Object chanDef, EffectHandlerMap... maps) {
        DivSysDef d = new DivSysDef(name, nameJ, id, idDMF, channels, minChans, maxChans, isFM, isSTD, vgmVersion, isCompound,
                sampleFormatMask, waveWidth, waveHeight, description,
                maps.length > 0 ? maps[0] : null, maps.length > 1 ? maps[1] : null, maps.length > 2 ? maps[2] : null);
        sysDefs.put(sys, d);
    }

    static {
        SysDefs.register();
        sysDefs.forEach((s, d) -> {
            if (d.id != 0) sysFileMapFur.put(d.id, s);
            if (d.idDMF != 0) sysFileMapDMF.put(d.idDMF, s);
        });
    }

    public static DivSysDef get(DivSystem sys) {
        return sysDefs.get(sys);
    }

    public static DivSystem systemFromFileFur(int id) {
        return sysFileMapFur.getOrDefault(id, DivSystem.NULL);
    }

    public static DivSystem systemFromFileDMF(int id) {
        return sysFileMapDMF.getOrDefault(id, DivSystem.NULL);
    }

    public static int getChannelCount(DivSystem sys) {
        DivSysDef d = get(sys);
        return d == null ? 0 : d.channels;
    }
}
