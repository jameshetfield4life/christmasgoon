package dev.christmasparty.minigame.hideseek;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * Christmas Hide & Seek arenasi: 61x61 kucuk bir Noel koyu, gokyuzunde (y=200). Etrafi seker bastonu desenli
 * yuksek duvar. Ortada seker bastonu zeminli meydan (arayicilar burada bekler). Saklanma yerleri: ici bos 6 ev
 * (odalar, mobilya), icinden girilen kar tepecikleri, kardan adamlar, hediye yiginlari, cam agaclari.
 *
 * Harita round sirasinda degismez; yalnizca sunucu cokerse/ilk acilista kurulur.
 * Butunluk isareti: (HX, HY-3) bedrock + (HY-4) obsidyen + (HY-5) altin blok.
 */
public final class HideSeekArena {
    public static final int HX = 100;
    public static final int HY = 200;
    public static final int HZ = 400;
    /** Yaricap: harita x,z = merkez +- S. */
    public static final int S = 30;
    private static final int FLAGS = 2;

    // Ev merkezleri (merkeze gore): 9x7 taban
    private static final int[][] HOUSES = {{-19, -17}, {1, -21}, {19, -16}, {-21, 8}, {-3, 19}, {20, 13}};
    // Kar tepecikleri: {x, z, yaricap}
    private static final int[][] MOUNDS = {{-12, 0, 5}, {12, -6, 5}, {9, 22, 5}, {-22, -4, 4}};
    private static final int[][] TREES = {{-26, -26}, {-10, -27}, {12, -27}, {26, -26}, {27, -6}, {26, 4},
            {-27, 18}, {-14, 26}, {8, 27}, {26, 26}, {-13, -13}, {14, 5}, {-26, 24}, {-8, 10}};
    private static final int[][] GIFTS = {{-7, -14}, {9, -13}, {-17, -9}, {6, 9}, {17, -1}, {-5, 25}, {23, 22}};
    private static final int[][] SNOWMEN = {{-9, 13}, {16, -9}, {-16, -12}};

    private static final BlockState[] GIFT_COLORS = {
            Blocks.RED_CONCRETE.getDefaultState(), Blocks.GREEN_CONCRETE.getDefaultState(),
            Blocks.BLUE_CONCRETE.getDefaultState(), Blocks.PURPLE_CONCRETE.getDefaultState(),
            Blocks.ORANGE_CONCRETE.getDefaultState(), Blocks.LIGHT_BLUE_CONCRETE.getDefaultState()
    };

    private HideSeekArena() {
    }

    // ---------------------------------------------------------------- konumlar

    /** Arayici bekleme noktasi (meydanin ortasi, sabit ve iceri dogru). */
    public static Vec3d seekerSpawn(int index) {
        int k = Math.floorMod(index, 2);
        return new Vec3d(HX + 0.5 + (k == 0 ? -1.5 : 1.5), HY + 1, HZ + 0.5);
    }

    /** Saklananlar meydanin kenarindan baslar ve dagilir. */
    public static Vec3d hiderSpawn(int index) {
        int k = Math.floorMod(index, 8);
        double a = Math.toRadians(k * 45 + 22.5);
        long ox = Math.round(5 * Math.cos(a));
        long oz = Math.round(5 * Math.sin(a));
        return new Vec3d(HX + 0.5 + ox, HY + 1, HZ + 0.5 + oz);
    }

    public static Vec3d plaza() {
        return new Vec3d(HX + 0.5, HY + 1, HZ + 3.5);
    }

    public static boolean contains(ServerPlayerEntity p) {
        return p.getWorld().getRegistryKey() == World.OVERWORLD
                && Math.abs(p.getX() - (HX + 0.5)) <= S + 8
                && Math.abs(p.getZ() - (HZ + 0.5)) <= S + 8
                && p.getY() >= HY - 8
                && p.getY() <= HY + 40;
    }

    // ---------------------------------------------------------------- uretim

    public static void ensureBuilt(ServerWorld w) {
        int cx0 = (HX - S - 2) >> 4;
        int cx1 = (HX + S + 2) >> 4;
        int cz0 = (HZ - S - 2) >> 4;
        int cz1 = (HZ + S + 2) >> 4;
        List<int[]> forced = new ArrayList<>();
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                w.setChunkForced(cx, cz, true);
                w.getChunk(cx, cz);
                forced.add(new int[]{cx, cz});
            }
        }
        boolean clean = w.getBlockState(new BlockPos(HX, HY - 3, HZ)).isOf(Blocks.BEDROCK)
                && w.getBlockState(new BlockPos(HX, HY - 4, HZ)).isOf(Blocks.OBSIDIAN)
                && w.getBlockState(new BlockPos(HX, HY - 5, HZ)).isOf(Blocks.GOLD_BLOCK);
        if (!clean) {
            build(w);
        }
        for (int[] c : forced) {
            w.setChunkForced(c[0], c[1], false);
        }
    }

    private static void set(ServerWorld w, int x, int y, int z, BlockState s) {
        w.setBlockState(new BlockPos(x, y, z), s, FLAGS);
    }

    private static void fill(ServerWorld w, int x1, int y1, int z1, int x2, int y2, int z2, BlockState s) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) {
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                    set(w, x, y, z, s);
                }
            }
        }
    }

    private static BlockState air() {
        return Blocks.AIR.getDefaultState();
    }

    private static BlockState leaves() {
        return Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);
    }

    private static void build(ServerWorld w) {
        // 1) temizle (onceki yarim kalmis yapi icin)
        fill(w, HX - S - 1, HY - 5, HZ - S - 1, HX + S + 1, HY - 1, HZ + S + 1, air());
        fill(w, HX - S - 1, HY + 1, HZ - S - 1, HX + S + 1, HY + 30, HZ + S + 1, air());

        // 2) zemin: 3 kat kar blogu
        fill(w, HX - S, HY - 2, HZ - S, HX + S, HY, HZ + S, Blocks.SNOW_BLOCK.getDefaultState());

        // 3) cevre duvari: seker bastonu cizgileri, 8 yuksek
        for (int i = -S; i <= S; i++) {
            for (int y = 1; y <= 8; y++) {
                BlockState s = (((i + S) / 2 + y) % 2 == 0 ? Blocks.RED_CONCRETE : Blocks.WHITE_CONCRETE).getDefaultState();
                set(w, HX + i, HY + y, HZ - S, s);
                set(w, HX + i, HY + y, HZ + S, s);
                set(w, HX - S, HY + y, HZ + i, s);
                set(w, HX + S, HY + y, HZ + i, s);
            }
        }
        for (int i = -S; i <= S; i += 6) {
            set(w, HX + i, HY + 9, HZ - S, Blocks.SEA_LANTERN.getDefaultState());
            set(w, HX + i, HY + 9, HZ + S, Blocks.SEA_LANTERN.getDefaultState());
            set(w, HX - S, HY + 9, HZ + i, Blocks.SEA_LANTERN.getDefaultState());
            set(w, HX + S, HY + 9, HZ + i, Blocks.SEA_LANTERN.getDefaultState());
        }

        // 4) agaclar, tepecikler, hediyeler, kardan adamlar, evler (sirayla; sonrakiler oncekini ezer)
        for (int[] t : TREES) {
            tree(w, HX + t[0], HZ + t[1], 7);
        }
        for (int[] m : MOUNDS) {
            mound(w, HX + m[0], HZ + m[1], m[2]);
        }
        for (int i = 0; i < GIFTS.length; i++) {
            gifts(w, HX + GIFTS[i][0], HZ + GIFTS[i][1], i);
        }
        for (int[] s : SNOWMEN) {
            snowman(w, HX + s[0], HZ + s[1]);
        }
        for (int[] h : HOUSES) {
            house(w, HX + h[0], HZ + h[1]);
        }

        // 5) merkez meydan: yaricap 6, seker bastonu zemin, ortada isik direkli
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                if (dx * dx + dz * dz > 40) continue;
                set(w, HX + dx, HY, HZ + dz,
                        ((dx + dz) % 2 == 0 ? Blocks.RED_CONCRETE : Blocks.WHITE_CONCRETE).getDefaultState());
                for (int y = 1; y <= 12; y++) {
                    set(w, HX + dx, HY + y, HZ + dz, air());
                }
            }
        }
        for (int y = 1; y <= 5; y++) {
            set(w, HX, HY + y, HZ + 3, Blocks.SPRUCE_LOG.getDefaultState());
        }
        set(w, HX, HY + 6, HZ + 3, Blocks.SEA_LANTERN.getDefaultState());

        // 6) butunluk isareti
        set(w, HX, HY - 5, HZ, Blocks.GOLD_BLOCK.getDefaultState());
        set(w, HX, HY - 4, HZ, Blocks.OBSIDIAN.getDefaultState());
        set(w, HX, HY - 3, HZ, Blocks.BEDROCK.getDefaultState());
    }

    private static void tree(ServerWorld w, int x, int z, int height) {
        for (int y = 1; y <= height; y++) {
            set(w, x, HY + y, z, Blocks.SPRUCE_LOG.getDefaultState());
        }
        for (int dy = 2; dy <= height + 1; dy++) {
            int r = Math.max(0, 3 - (dy - 2) / 2);
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dz == 0 && dy <= height) continue;
                    if (dx * dx + dz * dz > r * r + 1) continue;
                    set(w, x + dx, HY + dy, z + dz, leaves());
                }
            }
        }
        set(w, x, HY + height + 2, z, Blocks.SEA_LANTERN.getDefaultState());
    }

    /** Ici bos kar tepesi: merkeze bakan yonde girisi olan oda. */
    private static void mound(ServerWorld w, int mx, int mz, int r) {
        double chamber = r - 1.5;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = 0; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d > r + 0.5) continue;
                    set(w, mx + dx, HY + 1 + dy, mz + dz, d <= chamber ? air() : Blocks.SNOW_BLOCK.getDefaultState());
                }
            }
        }
        int cy = (int) Math.floor(chamber) + 1;
        set(w, mx, HY + 1 + cy, mz, Blocks.SEA_LANTERN.getDefaultState());
        // giris tuneli: merkeze (HX, HZ) dogru baskin eksende
        int ex = 0;
        int ez = 0;
        if (Math.abs(HX - mx) >= Math.abs(HZ - mz)) {
            ex = HX > mx ? 1 : -1;
        } else {
            ez = HZ > mz ? 1 : -1;
        }
        for (int k = 0; k <= r + 1; k++) {
            for (int h = 1; h <= 2; h++) {
                set(w, mx + ex * k, HY + h, mz + ez * k, air());
            }
        }
    }

    private static void gifts(ServerWorld w, int x, int z, int seed) {
        BlockState a = GIFT_COLORS[Math.floorMod(seed, GIFT_COLORS.length)];
        BlockState b = GIFT_COLORS[Math.floorMod(seed + 2, GIFT_COLORS.length)];
        BlockState c = GIFT_COLORS[Math.floorMod(seed + 4, GIFT_COLORS.length)];
        fill(w, x, HY + 1, z, x + 2, HY + 3, z + 2, a);
        set(w, x + 1, HY + 4, z + 1, Blocks.YELLOW_CONCRETE.getDefaultState());
        fill(w, x + 3, HY + 1, z, x + 4, HY + 2, z + 1, b);
        fill(w, x - 2, HY + 1, z + 1, x - 1, HY + 1, z + 2, c);
    }

    private static void snowman(ServerWorld w, int x, int z) {
        BlockState snow = Blocks.SNOW_BLOCK.getDefaultState();
        fill(w, x - 1, HY + 1, z - 1, x + 1, HY + 3, z + 1, snow);
        fill(w, x, HY + 4, z, x + 1, HY + 5, z + 1, snow);
        set(w, x, HY + 6, z, Blocks.CARVED_PUMPKIN.getDefaultState());
    }

    /** 9x7 tabanli, odalari ve kapilari olan ev. Merkez (cx, cz). */
    private static void house(ServerWorld w, int cx, int cz) {
        BlockState planks = Blocks.SPRUCE_PLANKS.getDefaultState();
        BlockState log = Blocks.SPRUCE_LOG.getDefaultState();
        // taban ici
        fill(w, cx - 4, HY, cz - 3, cx + 4, HY, cz + 3, planks);
        // duvarlar (4 yuksek)
        fill(w, cx - 4, HY + 1, cz - 3, cx + 4, HY + 4, cz + 3, planks);
        fill(w, cx - 3, HY + 1, cz - 2, cx + 3, HY + 4, cz + 2, air());
        // koseler
        for (int y = 1; y <= 4; y++) {
            set(w, cx - 4, HY + y, cz - 3, log);
            set(w, cx + 4, HY + y, cz - 3, log);
            set(w, cx - 4, HY + y, cz + 3, log);
            set(w, cx + 4, HY + y, cz + 3, log);
        }
        // kapilar (on ve arka)
        for (int y = 1; y <= 2; y++) {
            set(w, cx, HY + y, cz + 3, air());
            set(w, cx + 2, HY + y, cz - 3, air());
        }
        // pencereler
        BlockState glass = Blocks.GLASS.getDefaultState();
        set(w, cx - 4, HY + 2, cz - 1, glass);
        set(w, cx - 4, HY + 2, cz + 1, glass);
        set(w, cx + 4, HY + 2, cz - 1, glass);
        set(w, cx + 4, HY + 2, cz + 1, glass);
        set(w, cx - 2, HY + 2, cz + 3, glass);
        set(w, cx + 2, HY + 2, cz + 3, glass);
        set(w, cx - 2, HY + 2, cz - 3, glass);
        // ic bolme duvari (x = cx+1, z cz-2..cz): gecis icin cz+1 ve cz+2 bos
        for (int y = 1; y <= 4; y++) {
            for (int z = cz - 2; z <= cz; z++) {
                set(w, cx + 1, HY + y, z, planks);
            }
        }
        // mobilya
        set(w, cx - 3, HY + 1, cz - 2, Blocks.BOOKSHELF.getDefaultState());
        set(w, cx - 3, HY + 2, cz - 2, Blocks.BOOKSHELF.getDefaultState());
        set(w, cx - 2, HY + 1, cz - 2, Blocks.BOOKSHELF.getDefaultState());
        set(w, cx - 3, HY + 1, cz + 2, Blocks.CRAFTING_TABLE.getDefaultState());
        set(w, cx - 3, HY + 1, cz + 1, Blocks.BARREL.getDefaultState());
        set(w, cx + 3, HY + 1, cz + 2, Blocks.CHEST.getDefaultState());
        set(w, cx + 3, HY + 1, cz - 2, Blocks.FURNACE.getDefaultState());
        set(w, cx + 2, HY + 1, cz - 2, Blocks.BARREL.getDefaultState());
        set(w, cx, HY + 4, cz + 1, Blocks.SEA_LANTERN.getDefaultState());
        set(w, cx + 3, HY + 4, cz - 1, Blocks.SEA_LANTERN.getDefaultState());
        // cati: kirmizi/beyaz kademeli piramit, tepede kar
        for (int k = 0; k <= 4; k++) {
            BlockState roof = (k % 2 == 0 ? Blocks.RED_CONCRETE : Blocks.WHITE_CONCRETE).getDefaultState();
            fill(w, cx - 5 + k, HY + 5 + k, cz - 4 + Math.min(k, 3), cx + 5 - k, HY + 5 + k, cz + 4 - Math.min(k, 3), roof);
        }
        set(w, cx, HY + 10, cz, Blocks.SNOW_BLOCK.getDefaultState());
    }
}
