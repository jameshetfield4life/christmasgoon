package dev.christmasparty.minigame;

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
 * Christmas Spleef arenasi: "kar kuresi". UC katman kar blogu (SY, SY-6, SY-12), kar duvara kadar uzanir (bosluk yok);
 * etrafinda seker bastonu desenli yuksek duvar, altinda magma zemin. Yalnizca kar bloklari kirilabilir (CanDestroy).
 * En alt katmandan da dusen (SY-14'un altina inen) elenir. Reset: tum katman hucreleri tekrar kar blogu olur.
 */
public final class SpleefArena {
    public static final int SX = 200;
    public static final int SY = 200;
    public static final int SZ = 0;
    public static final int R = 12;
    public static final int LAYER_GAP = 6;
    public static final int LAYERS = 3;
    /** Bu yukseklikten asagi inen oyuncu elenir. */
    public static final int ELIMINATE_Y = SY - 14;
    private static final int MARKER_Y = SY - 24;
    private static final int FLAGS = 2;

    private final List<BlockPos> cells = new ArrayList<>();

    public SpleefArena() {
        // Kar, duvarin ic yuzune (d2 >= (R+1)^2) kadar uzanir: aradaki bosluk kalmaz.
        for (int dx = -R - 1; dx <= R + 1; dx++) {
            for (int dz = -R - 1; dz <= R + 1; dz++) {
                if (dx * dx + dz * dz >= (R + 1) * (R + 1)) continue;
                for (int l = 0; l < LAYERS; l++) {
                    cells.add(new BlockPos(SX + dx, SY - l * LAYER_GAP, SZ + dz));
                }
            }
        }
    }

    public List<BlockPos> cells() {
        return cells;
    }

    // ---------------------------------------------------------------- konumlar

    public static Vec3d spawn(int index) {
        int k = Math.floorMod(index, 8);
        double a = Math.toRadians(k * 45);
        long ox = Math.round(8 * Math.cos(a));
        long oz = Math.round(8 * Math.sin(a));
        return new Vec3d(SX + 0.5 + ox, SY + 1, SZ + 0.5 + oz);
    }

    public static float yaw(int index) {
        Vec3d p = spawn(index);
        double px = p.x - (SX + 0.5);
        double pz = p.z - (SZ + 0.5);
        return (float) Math.toDegrees(Math.atan2(px, -pz));
    }

    public static Vec3d spectatePos() {
        return new Vec3d(SX + 0.5, SY + 10, SZ + 0.5);
    }

    public static boolean contains(ServerPlayerEntity p) {
        return p.getWorld().getRegistryKey() == World.OVERWORLD
                && Math.abs(p.getX() - (SX + 0.5)) <= R + 14
                && Math.abs(p.getZ() - (SZ + 0.5)) <= R + 14
                && p.getY() >= SY - 32
                && p.getY() <= SY + 40;
    }

    // ---------------------------------------------------------------- uretim / sifirlama

    public void ensureBuilt(ServerWorld w) {
        // Yapi x 181..219, z -19..19 icinde: chunk x 11..13, z -2..1
        List<long[]> forced = new ArrayList<>();
        for (int cx = 11; cx <= 13; cx++) {
            for (int cz = -2; cz <= 1; cz++) {
                w.setChunkForced(cx, cz, true);
                w.getChunk(cx, cz);
                forced.add(new long[]{cx, cz});
            }
        }
        boolean clean = w.getBlockState(new BlockPos(SX, MARKER_Y, SZ)).isOf(Blocks.BEDROCK)
                && w.getBlockState(new BlockPos(SX, MARKER_Y - 1, SZ)).isOf(Blocks.OBSIDIAN);
        if (!clean) {
            build(w);
        }
        for (long[] c : forced) {
            w.setChunkForced((int) c[0], (int) c[1], false);
        }
    }

    public void markDirty(ServerWorld w) {
        w.setBlockState(new BlockPos(SX, MARKER_Y, SZ), Blocks.REDSTONE_BLOCK.getDefaultState(), FLAGS);
    }

    /** Tum kar hucrelerini geri koyar. */
    public void restore(ServerWorld w) {
        BlockState snow = Blocks.SNOW_BLOCK.getDefaultState();
        for (BlockPos pos : cells) {
            if (!w.getBlockState(pos).isOf(Blocks.SNOW_BLOCK)) {
                w.setBlockState(pos, snow, FLAGS);
            }
        }
        w.setBlockState(new BlockPos(SX, MARKER_Y, SZ), Blocks.BEDROCK.getDefaultState(), FLAGS);
    }

    private static void set(ServerWorld w, int x, int y, int z, BlockState s) {
        w.setBlockState(new BlockPos(x, y, z), s, FLAGS);
    }

    private static int hash(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        return Math.floorMod(h, 1_000_003);
    }

    private static int stripe(int dx, int dz) {
        return (int) Math.floor(Math.atan2(dz, dx) / (2 * Math.PI / 72));
    }

    private void build(ServerWorld w) {
        final int y = SY;
        BlockState air = Blocks.AIR.getDefaultState();
        BlockState snow = Blocks.SNOW_BLOCK.getDefaultState();
        BlockState red = Blocks.RED_CONCRETE.getDefaultState();
        BlockState white = Blocks.WHITE_CONCRETE.getDefaultState();
        BlockState ice = Blocks.PACKED_ICE.getDefaultState();
        BlockState lantern = Blocks.LANTERN.getDefaultState();
        BlockState seaLantern = Blocks.SEA_LANTERN.getDefaultState();
        BlockState barrier = Blocks.BARRIER.getDefaultState();
        BlockState leaves = Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);

        // 1) Alani temizle
        for (int dx = -R - 5; dx <= R + 5; dx++) {
            for (int dz = -R - 5; dz <= R + 5; dz++) {
                if (dx * dx + dz * dz > (R + 5) * (R + 5)) continue;
                for (int dy = -23; dy <= 14; dy++) {
                    BlockPos pos = new BlockPos(SX + dx, y + dy, SZ + dz);
                    if (!w.getBlockState(pos).isAir()) {
                        w.setBlockState(pos, air, FLAGS);
                    }
                }
            }
        }

        // 2) Iki kar katmani
        for (BlockPos pos : cells) {
            w.setBlockState(pos, snow, FLAGS);
        }

        // 3) Magma zemin (isikli, gorsel tehlike; elenme zaten SY-8'de olur) + etrafinda buz halka
        for (int dx = -R - 2; dx <= R + 2; dx++) {
            for (int dz = -R - 2; dz <= R + 2; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > (R + 2) * (R + 2)) continue;
                int x = SX + dx;
                int z = SZ + dz;
                set(w, x, y - 20, z, hash(x, 0, z) % 7 == 0 ? seaLantern : Blocks.MAGMA_BLOCK.getDefaultState());
                set(w, x, y - 21, z, ice);
            }
        }

        // 4) Yuksek duvar (r 13-14): altta beyaz beton + isik, ustte seker bastonu seridi, fener, gorunmez bariyer
        for (int dx = -R - 2; dx <= R + 2; dx++) {
            for (int dz = -R - 2; dz <= R + 2; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 < (R + 1) * (R + 1) || d2 > (R + 2) * (R + 2)) continue;
                int x = SX + dx;
                int z = SZ + dz;
                for (int h = -19; h <= 0; h++) {
                    boolean light = (h == -13 || h == -7 || h == -1) && hash(x, h, z) % 4 == 0;
                    set(w, x, y + h, z, light ? seaLantern : white);
                }
                for (int h = 1; h <= 3; h++) {
                    set(w, x, y + h, z, Math.floorMod(stripe(dx, dz), 2) == 0 ? red : white);
                }
                if (Math.floorMod(stripe(dx, dz), 9) == 0) {
                    set(w, x, y + 4, z, lantern);
                }
                for (int h = 5; h <= 12; h++) {
                    set(w, x, y + h, z, barrier);
                }
            }
        }

        // 5) Dekor: dis cevrede 4 isikli cam agaci
        int[][] trees = {{17, 17}, {-17, 17}, {17, -17}, {-17, -17}};
        int[] radii = {3, 3, 2, 2, 1, 0};
        for (int[] t : trees) {
            int tx = SX + t[0];
            int tz = SZ + t[1];
            for (int h = -12; h <= 8; h++) {
                set(w, tx, y + h, tz, Blocks.SPRUCE_LOG.getDefaultState());
            }
            for (int i = 0; i < radii.length; i++) {
                int r = radii[i];
                int h = 3 + i * 2;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        if (dx * dx + dz * dz > r * r + 1) continue;
                        BlockState s = leaves;
                        if (hash(tx + dx, y + h, tz + dz) % 5 == 0) {
                            s = hash(tx + dx, y + h, tz + dz) % 2 == 0
                                    ? Blocks.GLOWSTONE.getDefaultState() : seaLantern;
                        }
                        set(w, tx + dx, y + h, tz + dz, s);
                    }
                }
            }
            set(w, tx, y + 9, tz, Blocks.GLOWSTONE.getDefaultState());
        }

        // 6) Temiz arena isareti
        set(w, SX, MARKER_Y - 1, SZ, Blocks.OBSIDIAN.getDefaultState());
        set(w, SX, MARKER_Y, SZ, Blocks.BEDROCK.getDefaultState());
    }
}
