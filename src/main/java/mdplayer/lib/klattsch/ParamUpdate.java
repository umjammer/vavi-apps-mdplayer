/*
 * klattsch-cpp (MIT License, Copyright (c) 2026 Tony Gies), ported.
 */

package mdplayer.lib.klattsch;


/** klattsch::ParamUpdate: the parameters (by {@link Params} index) a target sets */
public final class ParamUpdate {

    public int mask;
    public final float[] values = new float[Params.NUM];

    public void set(int id, float value) {
        mask |= 1 << id;
        values[id] = value;
    }

    public boolean has(int id) {
        return (mask & (1 << id)) != 0;
    }

    public float get(int id) {
        return values[id];
    }

    public void clear() {
        mask = 0;
        java.util.Arrays.fill(values, 0f);
    }

    public void copyFrom(ParamUpdate o) {
        mask = o.mask;
        System.arraycopy(o.values, 0, values, 0, Params.NUM);
    }

    /** paramsToFullUpdate */
    public static ParamUpdate full(float[] p) {
        ParamUpdate u = new ParamUpdate();
        for (int i = 0; i < Params.NUM; i++) u.set(i, p[i]);
        return u;
    }
}
