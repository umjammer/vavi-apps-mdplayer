/*
 * klattsch-cpp phoneme banks (MIT License, Copyright (c) 2026 Tony Gies),
 * generated from furnace's extern/klattsch-cpp/src/phoneme_banks.cpp.
 */

package mdplayer.lib.klattsch;

import java.util.ArrayList;
import java.util.List;


/** the built-in phoneme banks, resolved (an extending bank: its parent's records, overlaid by its own) */
public final class PhonemeBanks {

    private PhonemeBanks() {}

    /** makeParams: voicing, f1, f2, f3, bw1, bw2, bw3, a1, a2, a3[, aspiration[, effort]] */
    private static float[] mk(float... a) {
        return Params.make(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9],
                a.length > 10 ? a[10] : 0f, a.length > 11 ? a[11] : 0.5f);
    }

    private static final PhonemeRecord[] KLATT1980_EN = {
            new PhonemeRecord("IY", mk(1.0f, 310.0f, 2020.0f, 2960.0f, 45.0f, 200.0f, 400.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 290.0f, 2070.0f, 2960.0f, 45.0f, 200.0f, 400.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("IH", mk(1.0f, 400.0f, 1800.0f, 2570.0f, 50.0f, 100.0f, 140.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 470.0f, 1600.0f, 2600.0f, 50.0f, 100.0f, 140.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("EH", mk(1.0f, 530.0f, 1680.0f, 2500.0f, 60.0f, 90.0f, 200.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 620.0f, 1530.0f, 2530.0f, 60.0f, 90.0f, 200.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("AE", mk(1.0f, 620.0f, 1660.0f, 2430.0f, 70.0f, 150.0f, 320.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 650.0f, 1490.0f, 2470.0f, 70.0f, 150.0f, 320.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("AA", mk(1.0f, 700.0f, 1220.0f, 2600.0f, 130.0f, 70.0f, 160.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 700.0f, 1220.0f, 2600.0f, 130.0f, 70.0f, 160.0f, 1.0f, 0.9f, 0.7f), false, false),
            new PhonemeRecord("AO", mk(1.0f, 600.0f, 990.0f, 2570.0f, 90.0f, 100.0f, 80.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 630.0f, 1040.0f, 2600.0f, 90.0f, 100.0f, 80.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("AH", mk(1.0f, 620.0f, 1220.0f, 2550.0f, 80.0f, 50.0f, 140.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 620.0f, 1220.0f, 2550.0f, 80.0f, 50.0f, 140.0f, 1.0f, 0.9f, 0.7f), false, false),
            new PhonemeRecord("UH", mk(1.0f, 450.0f, 1100.0f, 2350.0f, 80.0f, 100.0f, 80.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 500.0f, 1180.0f, 2390.0f, 80.0f, 100.0f, 80.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("UW", mk(1.0f, 350.0f, 1250.0f, 2200.0f, 65.0f, 110.0f, 140.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 320.0f, 900.0f, 2200.0f, 65.0f, 110.0f, 140.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("ER", mk(1.0f, 470.0f, 1270.0f, 1540.0f, 100.0f, 60.0f, 110.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 420.0f, 1310.0f, 1540.0f, 100.0f, 60.0f, 110.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("AY", mk(1.0f, 660.0f, 1200.0f, 2550.0f, 100.0f, 70.0f, 200.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 400.0f, 1880.0f, 2500.0f, 100.0f, 70.0f, 200.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("AW", mk(1.0f, 640.0f, 1230.0f, 2550.0f, 80.0f, 70.0f, 140.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 420.0f, 940.0f, 2350.0f, 80.0f, 70.0f, 140.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("EY", mk(1.0f, 480.0f, 1720.0f, 2520.0f, 70.0f, 100.0f, 200.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 330.0f, 2020.0f, 2600.0f, 70.0f, 100.0f, 200.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("OW", mk(1.0f, 540.0f, 1100.0f, 2300.0f, 80.0f, 70.0f, 70.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 450.0f, 900.0f, 2300.0f, 80.0f, 70.0f, 70.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("OY", mk(1.0f, 550.0f, 960.0f, 2400.0f, 80.0f, 50.0f, 130.0f, 1.0f, 0.9f, 0.7f), mk(1.0f, 360.0f, 1820.0f, 2450.0f, 80.0f, 50.0f, 130.0f, 1.0f, 0.9f, 0.7f), true, false),
            new PhonemeRecord("W", mk(1.0f, 290.0f, 610.0f, 2150.0f, 50.0f, 80.0f, 60.0f, 0.8f, 0.7f, 0.5f), mk(1.0f, 290.0f, 610.0f, 2150.0f, 50.0f, 80.0f, 60.0f, 0.8f, 0.7f, 0.5f), false, false),
            new PhonemeRecord("Y", mk(1.0f, 260.0f, 2070.0f, 3020.0f, 40.0f, 250.0f, 500.0f, 0.8f, 0.7f, 0.5f), mk(1.0f, 260.0f, 2070.0f, 3020.0f, 40.0f, 250.0f, 500.0f, 0.8f, 0.7f, 0.5f), false, false),
            new PhonemeRecord("R", mk(1.0f, 310.0f, 1060.0f, 1380.0f, 70.0f, 100.0f, 120.0f, 0.8f, 0.7f, 0.5f), mk(1.0f, 310.0f, 1060.0f, 1380.0f, 70.0f, 100.0f, 120.0f, 0.8f, 0.7f, 0.5f), false, false),
            new PhonemeRecord("L", mk(1.0f, 310.0f, 1050.0f, 2880.0f, 50.0f, 100.0f, 280.0f, 0.8f, 0.7f, 0.5f), mk(1.0f, 310.0f, 1050.0f, 2880.0f, 50.0f, 100.0f, 280.0f, 0.8f, 0.7f, 0.5f), false, false),
            new PhonemeRecord("M", mk(1.0f, 270.0f, 1270.0f, 2130.0f, 40.0f, 200.0f, 200.0f, 0.7f, 0.18f, 0.1f), mk(1.0f, 270.0f, 1270.0f, 2130.0f, 40.0f, 200.0f, 200.0f, 0.7f, 0.18f, 0.1f), false, false),
            new PhonemeRecord("N", mk(1.0f, 270.0f, 1340.0f, 2470.0f, 40.0f, 300.0f, 300.0f, 0.7f, 0.2f, 0.12f), mk(1.0f, 270.0f, 1340.0f, 2470.0f, 40.0f, 300.0f, 300.0f, 0.7f, 0.2f, 0.12f), false, false),
            new PhonemeRecord("NG", mk(1.0f, 270.0f, 2000.0f, 2700.0f, 40.0f, 300.0f, 300.0f, 0.7f, 0.2f, 0.12f), mk(1.0f, 270.0f, 2000.0f, 2700.0f, 40.0f, 300.0f, 300.0f, 0.7f, 0.2f, 0.12f), false, false),
            new PhonemeRecord("F", mk(0.0f, 340.0f, 1100.0f, 2080.0f, 200.0f, 200.0f, 1000.0f, 0.0f, 0.1f, 0.15f), mk(0.0f, 340.0f, 1100.0f, 2080.0f, 200.0f, 200.0f, 1000.0f, 0.0f, 0.1f, 0.15f), false, false),
            new PhonemeRecord("TH", mk(0.0f, 320.0f, 1290.0f, 2540.0f, 200.0f, 200.0f, 1000.0f, 0.0f, 0.08f, 0.18f), mk(0.0f, 320.0f, 1290.0f, 2540.0f, 200.0f, 200.0f, 1000.0f, 0.0f, 0.08f, 0.18f), false, false),
            new PhonemeRecord("S", mk(0.0f, 320.0f, 1390.0f, 5500.0f, 200.0f, 200.0f, 1000.0f, 0.0f, 0.0f, 0.95f), mk(0.0f, 320.0f, 1390.0f, 5500.0f, 200.0f, 200.0f, 1000.0f, 0.0f, 0.0f, 0.95f), false, false),
            new PhonemeRecord("SH", mk(0.0f, 300.0f, 1840.0f, 2750.0f, 200.0f, 200.0f, 1000.0f, 0.0f, 0.55f, 0.65f), mk(0.0f, 300.0f, 1840.0f, 2750.0f, 200.0f, 200.0f, 1000.0f, 0.0f, 0.55f, 0.65f), false, false),
            new PhonemeRecord("V", mk(0.45f, 220.0f, 1100.0f, 2080.0f, 80.0f, 100.0f, 800.0f, 0.4f, 0.12f, 0.18f), mk(0.45f, 220.0f, 1100.0f, 2080.0f, 80.0f, 100.0f, 800.0f, 0.4f, 0.12f, 0.18f), false, false),
            new PhonemeRecord("DH", mk(0.45f, 270.0f, 1290.0f, 2540.0f, 80.0f, 100.0f, 800.0f, 0.4f, 0.1f, 0.2f), mk(0.45f, 270.0f, 1290.0f, 2540.0f, 80.0f, 100.0f, 800.0f, 0.4f, 0.1f, 0.2f), false, false),
            new PhonemeRecord("Z", mk(0.45f, 240.0f, 1390.0f, 5500.0f, 80.0f, 100.0f, 800.0f, 0.4f, 0.0f, 0.65f), mk(0.45f, 240.0f, 1390.0f, 5500.0f, 80.0f, 100.0f, 800.0f, 0.4f, 0.0f, 0.65f), false, false),
            new PhonemeRecord("ZH", mk(0.45f, 270.0f, 1840.0f, 2750.0f, 80.0f, 100.0f, 800.0f, 0.4f, 0.45f, 0.55f), mk(0.45f, 270.0f, 1840.0f, 2750.0f, 80.0f, 100.0f, 800.0f, 0.4f, 0.45f, 0.55f), false, false),
            new PhonemeRecord("HH", mk(0.0f, 500.0f, 1500.0f, 2500.0f, 300.0f, 200.0f, 300.0f, 0.4f, 0.4f, 0.3f), mk(0.0f, 500.0f, 1500.0f, 2500.0f, 300.0f, 200.0f, 300.0f, 0.4f, 0.4f, 0.3f), false, false),
            new PhonemeRecord("P", mk(0.0f, 400.0f, 1100.0f, 2150.0f, 300.0f, 150.0f, 220.0f, 0.1f, 0.2f, 0.25f), mk(0.0f, 400.0f, 1100.0f, 2150.0f, 300.0f, 150.0f, 220.0f, 0.1f, 0.2f, 0.25f), false, true),
            new PhonemeRecord("B", mk(0.6f, 200.0f, 1100.0f, 2150.0f, 60.0f, 110.0f, 130.0f, 0.5f, 0.2f, 0.2f), mk(0.6f, 200.0f, 1100.0f, 2150.0f, 60.0f, 110.0f, 130.0f, 0.5f, 0.2f, 0.2f), false, true),
            new PhonemeRecord("T", mk(0.0f, 400.0f, 1600.0f, 2600.0f, 300.0f, 120.0f, 250.0f, 0.0f, 0.3f, 0.55f), mk(0.0f, 400.0f, 1600.0f, 2600.0f, 300.0f, 120.0f, 250.0f, 0.0f, 0.3f, 0.55f), false, true),
            new PhonemeRecord("D", mk(0.6f, 200.0f, 1600.0f, 2600.0f, 60.0f, 100.0f, 170.0f, 0.5f, 0.4f, 0.5f), mk(0.6f, 200.0f, 1600.0f, 2600.0f, 60.0f, 100.0f, 170.0f, 0.5f, 0.4f, 0.5f), false, true),
            new PhonemeRecord("K", mk(0.0f, 300.0f, 1990.0f, 2850.0f, 250.0f, 160.0f, 330.0f, 0.0f, 0.5f, 0.4f), mk(0.0f, 300.0f, 1990.0f, 2850.0f, 250.0f, 160.0f, 330.0f, 0.0f, 0.5f, 0.4f), false, true),
            new PhonemeRecord("G", mk(0.6f, 200.0f, 1990.0f, 2850.0f, 60.0f, 150.0f, 280.0f, 0.5f, 0.5f, 0.4f), mk(0.6f, 200.0f, 1990.0f, 2850.0f, 60.0f, 150.0f, 280.0f, 0.5f, 0.5f, 0.4f), false, true),
            new PhonemeRecord("CH", mk(0.0f, 350.0f, 1800.0f, 2820.0f, 200.0f, 90.0f, 300.0f, 0.0f, 0.4f, 0.55f), mk(0.0f, 350.0f, 1800.0f, 2820.0f, 200.0f, 90.0f, 300.0f, 0.0f, 0.4f, 0.55f), false, true),
            new PhonemeRecord("JH", mk(0.5f, 260.0f, 1800.0f, 2820.0f, 60.0f, 80.0f, 270.0f, 0.4f, 0.4f, 0.5f), mk(0.5f, 260.0f, 1800.0f, 2820.0f, 60.0f, 80.0f, 270.0f, 0.4f, 0.4f, 0.5f), false, true),
            new PhonemeRecord("_", mk(0.0f, 500.0f, 1500.0f, 2500.0f, 80.0f, 120.0f, 160.0f, 0.0f, 0.0f, 0.0f), mk(0.0f, 500.0f, 1500.0f, 2500.0f, 80.0f, 120.0f, 160.0f, 0.0f, 0.0f, 0.0f), false, false),
    };

    private static final PhonemeRecord[] JA_MOKHTARI_2000 = {
            new PhonemeRecord("A", mk(1.0f, 744.0f, 1240.0f, 2426.0f, 182.0f, 117.0f, 222.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("I", mk(1.0f, 298.0f, 2083.0f, 2954.0f, 67.0f, 130.0f, 145.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("U", mk(1.0f, 355.0f, 1282.0f, 2233.0f, 55.0f, 129.0f, 135.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("E", mk(1.0f, 480.0f, 1857.0f, 2437.0f, 65.0f, 97.0f, 257.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("O", mk(1.0f, 460.0f, 857.0f, 2405.0f, 61.0f, 114.0f, 134.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("DX", mk(0.6f, 255.0f, 1325.0f, 2740.0f, 55.0f, 100.0f, 225.0f, 0.65f, 0.55f, 0.5f), Params.DEFAULT, false, true),
    };

    /** the source bank's record order: 28-2D map to I E A O U DX */
    private static final PhonemeRecord[] JA_HECKO_2026 = {
            new PhonemeRecord("I", mk(1.0f, 350.0f, 2000.0f, 3000.0f, 60.0f, 130.0f, 140.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("E", mk(1.0f, 500.0f, 1700.0f, 2300.0f, 60.0f, 100.0f, 250.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("A", mk(1.0f, 750.0f, 1250.0f, 2250.0f, 180.0f, 110.0f, 220.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("O", mk(1.0f, 500.0f, 850.0f, 2250.0f, 60.0f, 110.0f, 130.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("U", mk(1.0f, 450.0f, 1250.0f, 2150.0f, 50.0f, 120.0f, 130.0f, 1.0f, 0.9f, 0.7f), Params.DEFAULT, false, false),
            new PhonemeRecord("DX", mk(0.6f, 255.0f, 1325.0f, 2740.0f, 55.0f, 100.0f, 225.0f, 0.65f, 0.55f, 0.5f), Params.DEFAULT, false, true),
    };

    private static PhonemeRecord[] extend(PhonemeRecord[] parent, PhonemeRecord[] own) {
        List<PhonemeRecord> l = new ArrayList<>(List.of(parent));
        outer:
        for (PhonemeRecord r : own) {
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i).name().equals(r.name())) {
                    l.set(i, r);
                    continue outer;
                }
            }
            l.add(r);
        }
        return l.toArray(PhonemeRecord[]::new);
    }

    private static final PhonemeRecord[] JA_MOKHTARI_2000_RESOLVED = extend(KLATT1980_EN, JA_MOKHTARI_2000);
    private static final PhonemeRecord[] JA_HECKO_2026_RESOLVED = extend(KLATT1980_EN, JA_HECKO_2026);

    /** BankRegistry.resolve: an unknown name gives the default, klatt1980-en */
    public static PhonemeRecord[] resolve(String name) {
        return switch (name) {
            case "ja-mokhtari-2000" -> JA_MOKHTARI_2000_RESOLVED;
            case "ja-hecko-2026" -> JA_HECKO_2026_RESOLVED;
            default -> KLATT1980_EN;
        };
    }
}
