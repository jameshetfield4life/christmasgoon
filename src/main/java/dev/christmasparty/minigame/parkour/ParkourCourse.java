package dev.christmasparty.minigame.parkour;

import java.util.ArrayList;
import java.util.List;

/**
 * Santa's Parkour rota verisi (Minecraft bagimliligi yok; zıplama mesafeleri yerelde dogrulanabilir).
 * Koordinatlar parkur orijinine gore GORECELIdir: x ileri yon (+x), y yukseklik, z yan.
 *
 * Tasarim kurallari (orta zorluk, "pixel-perfect" yok):
 *  - Normal platform 3x3; arada 2 blokluk bosluk (kosmadan atlanir), bazen 3 (kosarak).
 *  - Yukari cikis (+1) yalnizca 2 bosluklu atlayislarda; 3 bosluklu atlayis hep ayni yukseklikte veya asagi.
 *  - Yanal kayma en fazla 2 blok (platformlar yanlamasina en az 1 blok ortusur).
 */
public final class ParkourCourse {
    public static final int KIND_NORMAL = 0;
    public static final int KIND_CHECKPOINT = 1;
    public static final int KIND_FINISH = 2;
    public static final int KIND_START = 3;

    public static final int SECTION_START = -1;
    public static final int SECTION_ROOFS = 0;
    public static final int SECTION_FOREST = 1;
    public static final int SECTION_CAVE = 2;
    public static final int SECTION_AURORA = 3;
    public static final int SECTION_FINISH = 4;

    /** Merkez (cx,cy,cz), yaricap (half), tur ve bolum. Ust yuzey blogu y = cy. */
    public record Platform(int cx, int cy, int cz, int half, int kind, int section) {
        public int minX() {
            return cx - half;
        }

        public int maxX() {
            return cx + half;
        }

        public int minZ() {
            return cz - half;
        }

        public int maxZ() {
            return cz + half;
        }
    }

    // {bosluk, dz, dy, yaricap, tur, bolum}
    private static final int N = KIND_NORMAL;
    private static final int C = KIND_CHECKPOINT;
    private static final int F = KIND_FINISH;
    private static final int[][] MOVES = {
            // A: Koy catilari
            {2, 0, 0, 1, N, 0}, {2, 1, 0, 1, N, 0}, {3, 0, 0, 1, N, 0}, {2, 1, 1, 1, N, 0}, {2, -1, 0, 1, N, 0},
            {3, -1, 0, 1, N, 0}, {2, 0, 1, 1, N, 0}, {2, 2, 0, 1, N, 0}, {3, -1, 0, 1, N, 0}, {2, 0, 1, 1, N, 0},
            {2, -2, 0, 1, N, 0}, {3, 0, 0, 1, N, 0},
            {2, 0, 0, 2, C, 0},
            // B: Dev agaclar (1x1 direkler dahil)
            {2, 0, 1, 1, N, 1}, {3, 2, 0, 1, N, 1}, {2, 0, 1, 1, N, 1}, {2, -1, 0, 0, N, 1}, {2, 1, 0, 1, N, 1},
            {3, 0, 0, 1, N, 1}, {2, -2, 1, 1, N, 1}, {2, 1, 0, 0, N, 1}, {2, -1, 1, 1, N, 1}, {3, 2, 0, 1, N, 1},
            {2, 0, 1, 1, N, 1}, {2, -1, 0, 0, N, 1}, {2, 0, 0, 1, N, 1},
            {2, 0, 0, 2, C, 1},
            // C: Buz magarasi (kaygan buz)
            {2, 0, 0, 1, N, 2}, {3, -1, 0, 1, N, 2}, {2, 0, -1, 1, N, 2}, {3, 1, 0, 1, N, 2}, {2, 0, 0, 0, N, 2},
            {2, 0, 0, 1, N, 2}, {3, 1, 1, 1, N, 2},
            {2, 0, 0, 2, C, 2},
            {2, 0, 0, 1, N, 2}, {3, -2, 0, 1, N, 2}, {3, 0, 0, 1, N, 2}, {2, 2, -1, 1, N, 2}, {2, -1, 0, 0, N, 2},
            {2, 0, 0, 1, N, 2}, {3, -1, 0, 1, N, 2}, {2, 1, 1, 1, N, 2}, {3, 0, 0, 1, N, 2},
            {2, 0, 0, 2, C, 2},
            // D: Kuzey isiklari (4 bosluklu atlayislar)
            {2, 0, 1, 1, N, 3}, {3, 2, 0, 1, N, 3}, {4, 0, 0, 1, N, 3}, {2, -2, 0, 1, N, 3}, {3, 0, 1, 1, N, 3},
            {2, 1, 0, 0, N, 3}, {2, -1, 0, 1, N, 3}, {3, 2, 0, 1, N, 3}, {4, -2, -1, 1, N, 3}, {2, 1, 0, 0, N, 3},
            {2, 0, 0, 1, N, 3}, {3, -1, 1, 1, N, 3}, {4, 1, 0, 1, N, 3}, {2, 0, 0, 1, N, 3},
            // Bitis: Santa'nin atolyesi cati
            {3, 0, 0, 4, F, 4},
    };


    private static final List<Platform> PLATFORMS = build();

    private ParkourCourse() {
    }

    public static List<Platform> platforms() {
        return PLATFORMS;
    }

    private static List<Platform> build() {
        List<Platform> list = new ArrayList<>();
        Platform prev = new Platform(0, 0, 0, 7, KIND_START, SECTION_START);
        list.add(prev);
        for (int[] m : MOVES) {
            int gap = m[0];
            int half = m[3];
            int cx = prev.maxX() + gap + 1 + half;
            Platform next = new Platform(cx, prev.cy() + m[2], prev.cz() + m[1], half, m[4], m[5]);
            list.add(next);
            prev = next;
        }
        return List.copyOf(list);
    }

    /** Baslangic platformu (spawn ve koy meydani). */
    public static Platform start() {
        return PLATFORMS.get(0);
    }

    public static Platform finish() {
        return PLATFORMS.get(PLATFORMS.size() - 1);
    }

    /** Checkpoint platformlari sirayla (1., 2., 3.). */
    public static List<Platform> checkpoints() {
        List<Platform> list = new ArrayList<>();
        for (Platform p : PLATFORMS) {
            if (p.kind() == KIND_CHECKPOINT) {
                list.add(p);
            }
        }
        return list;
    }

    public static int minX() {
        return PLATFORMS.get(0).minX();
    }

    public static int maxX() {
        return finish().maxX();
    }

    public static int minY() {
        int m = Integer.MAX_VALUE;
        for (Platform p : PLATFORMS) {
            m = Math.min(m, p.cy());
        }
        return m;
    }

    public static int maxY() {
        int m = Integer.MIN_VALUE;
        for (Platform p : PLATFORMS) {
            m = Math.max(m, p.cy());
        }
        return m;
    }
}
