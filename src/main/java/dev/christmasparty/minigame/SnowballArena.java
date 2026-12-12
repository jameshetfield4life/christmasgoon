package dev.christmasparty.minigame;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CarvedPumpkinBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Snowball Fight arenasi: lobiden ayri, havada yuzen yuvarlak Noel platformu (yaricap 20).
 * Ortada siperli kar kalesi, hediye kutusu siperler, 4 bosluk (ucurum) cukuru ve acik kenarlar vardir.
 * Round boyunca dis halka halka yok olur (daralan arena); {@link #restore} her seyi geri getirir.
 *
 * Butunluk isareti: (AX, AY-3) bedrock + (AX, AY-4) obsidyen = temiz arena. Round basinda (AY-3) kirmizi
 * tas blogu olur ("kirli"); sunucu round ortasinda coker ise bir sonraki acilista arena bastan uretilir.
 */
public final class SnowballArena {
    public static final int AX = 96;
    public static final int AY = 200;
    public static final int AZ = 0;
    public static final int R = 20;
    public static final int MIN_R = 7;
    private static final int FLAGS = 2;
    private static final int STRIPES = 96;

    private static final int[][] HOLES = {{9, 9}, {-9, 9}, {9, -9}, {-9, -9}};
    private static final int[][] CLUMPS = {{12, 3}, {12, -5}, {-13, 3}, {-13, -5}, {3, 12}, {-5, 12}, {3, -13}, {-5, -13},
            {8, 0}, {-9, -1}, {0, 8}, {-1, -9}};
    private static final int[][] TREES = {{13, 13}, {-13, 13}, {13, -13}, {-13, -13}};

    private static final BlockState[] GIFT_COLORS = {
            Blocks.RED_CONCRETE.getDefaultState(), Blocks.GREEN_CONCRETE.getDefaultState(),
            Blocks.BLUE_CONCRETE.getDefaultState(), Blocks.PURPLE_CONCRETE.getDefaultState(),
            Blocks.ORANGE_CONCRETE.getDefaultState(), Blocks.LIGHT_BLUE_CONCRETE.getDefaultState(),
            Blocks.MAGENTA_CONCRETE.getDefaultState(), Blocks.LIME_CONCRETE.getDefaultState()
    };

    private final Map<BlockPos, BlockState> removed = new LinkedHashMap<>();
    private int radius = R;

    public int radius() {
        return radius;
    }

    // ---------------------------------------------------------------- konumlar

    public static Vec3d spawn(int index) {
        int k = Math.floorMod(index, 8);
        double a = Math.toRadians(k * 45 + 22.5);
        long ox = Math.round(16 * Math.cos(a));
        long oz = Math.round(16 * Math.sin(a));
        return new Vec3d(AX + 0.5 + ox, AY + 1, AZ + 0.5 + oz);
    }

    public static float yaw(int index) {
        Vec3d p = spawn(index);
        double px = p.x - (AX + 0.5);
        double pz = p.z - (AZ + 0.5);
        return (float) Math.toDegrees(Math.atan2(px, -pz));
    }

    /** Elenen oyuncularin izleme noktasi (arenanin ustunde). */
    public static Vec3d spectatePos() {
        return new Vec3d(AX + 0.5, AY + 12, AZ + 0.5);
    }

    /** Oyun alani: yatayda platform + pay, dikeyde platformun biraz altindan 40 blok yukariya. */
    public static boolean contains(ServerPlayerEntity p) {
        return p.getWorld().getRegistryKey() == World.OVERWORLD
                && Math.abs(p.getX() - (AX + 0.5)) <= R + 14
                && Math.abs(p.getZ() - (AZ + 0.5)) <= R + 14
                && p.getY() >= AY - 6
                && p.getY() <= AY + 40;
    }

    // ---------------------------------------------------------------- uretim / sifirlama

    public void ensureBuilt(ServerWorld w) {
        // Yapi x 79..113, z -17..17 araligini kaplar: chunk x 4..7, z -2..1
        for (int cx = 4; cx <= 7; cx++) {
            for (int cz = -2; cz <= 1; cz++) {
                w.setChunkForced(cx, cz, true);
                w.getChunk(cx, cz);
            }
        }
        removed.clear();
        radius = R;
        if (w.getBlockState(new BlockPos(AX, AY - 3, AZ)).isOf(Blocks.BEDROCK)
                && w.getBlockState(new BlockPos(AX, AY - 4, AZ)).isOf(Blocks.OBSIDIAN)
                && w.getBlockState(new BlockPos(AX, AY - 5, AZ)).isOf(Blocks.GOLD_BLOCK)) {
            return;
        }
        build(w);
    }

    public void markDirty(ServerWorld w) {
        w.setBlockState(new BlockPos(AX, AY - 3, AZ), Blocks.REDSTONE_BLOCK.getDefaultState(), FLAGS);
    }

    /** Daralan halkalari geri getirir. */
    public void restore(ServerWorld w) {
        for (Map.Entry<BlockPos, BlockState> e : removed.entrySet()) {
            w.setBlockState(e.getKey(), e.getValue(), FLAGS);
        }
        removed.clear();
        radius = R;
        w.setBlockState(new BlockPos(AX, AY - 3, AZ), Blocks.BEDROCK.getDefaultState(), FLAGS);
    }

    /** Dis halkayi yok eder. Daha fazla kuculemezse false. */
    public boolean shrink(ServerWorld w) {
        int newR = radius - 1;
        if (newR < MIN_R) {
            return false;
        }
        int old2 = radius * radius;
        int new2 = newR * newR;
        BlockState air = Blocks.AIR.getDefaultState();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= new2 || d2 > old2) continue;
                for (int y = AY - 2; y <= AY + 9; y++) {
                    BlockPos pos = new BlockPos(AX + dx, y, AZ + dz);
                    BlockState s = w.getBlockState(pos);
                    if (!s.isAir()) {
                        removed.put(pos, s);
                        w.setBlockState(pos, air, FLAGS);
                    }
                }
            }
        }
        radius = newR;
        return true;
    }

    private static void set(ServerWorld w, int x, int y, int z, BlockState s) {
        w.setBlockState(new BlockPos(x, y, z), s, FLAGS);
    }

    private static int hash(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        return Math.floorMod(h, 1_000_003);
    }

    private static int stripe(int dx, int dz) {
        return (int) Math.floor(Math.atan2(dz, dx) / (2 * Math.PI / STRIPES));
    }

    private void build(ServerWorld w) {
        final int y = AY;
        BlockState air = Blocks.AIR.getDefaultState();
        BlockState snow = Blocks.SNOW_BLOCK.getDefaultState();
        BlockState ice = Blocks.PACKED_ICE.getDefaultState();
        BlockState blueIce = Blocks.BLUE_ICE.getDefaultState();
        BlockState red = Blocks.RED_CONCRETE.getDefaultState();
        BlockState white = Blocks.WHITE_CONCRETE.getDefaultState();
        BlockState lantern = Blocks.LANTERN.getDefaultState();
        BlockState seaLantern = Blocks.SEA_LANTERN.getDefaultState();
        BlockState leaves = Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);

        // 1) Alani temizle
        for (int dx = -R - 3; dx <= R + 3; dx++) {
            for (int dz = -R - 3; dz <= R + 3; dz++) {
                if (dx * dx + dz * dz > (R + 3) * (R + 3)) continue;
                for (int dy = -2; dy <= 14; dy++) {
                    BlockPos pos = new BlockPos(AX + dx, y + dy, AZ + dz);
                    if (!w.getBlockState(pos).isAir()) {
                        w.setBlockState(pos, air, FLAGS);
                    }
                }
            }
        }

        // 2) Yuvarlak platform: seker bastonu kenar, buz yamalari, altta isikli buz
        for (int dx = -R; dx <= R; dx++) {
            for (int dz = -R; dz <= R; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > R * R) continue;
                int x = AX + dx;
                int z = AZ + dz;
                BlockState top;
                if (d2 > (R - 1) * (R - 1)) {
                    top = Math.floorMod(stripe(dx, dz), 2) == 0 ? red : white;
                } else if (hash(x, y, z) % 9 == 0) {
                    top = ice;
                } else {
                    top = snow;
                }
                set(w, x, y, z, top);
                set(w, x, y - 1, z, snow);
                set(w, x, y - 2, z, hash(x, y - 2, z) % 14 == 0 ? seaLantern : ice);
            }
        }

        // 3) Cukurlar (ucurum): 3x3 bosluk + etrafinda 5x5 mavi buz halka
        for (int[] h : HOLES) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    int x = AX + h[0] + dx;
                    int z = AZ + h[1] + dz;
                    if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                        set(w, x, y, z, air);
                        set(w, x, y - 1, z, air);
                        set(w, x, y - 2, z, air);
                    } else {
                        set(w, x, y, z, blueIce);
                    }
                }
            }
        }

        // 4) Merkez kale: 2 blok yuksek kar duvari, dort yonde gecit
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 < 25 || d2 > 36) continue;
                if (Math.abs(dx) <= 1 || Math.abs(dz) <= 1) continue;
                set(w, AX + dx, y + 1, AZ + dz, snow);
                set(w, AX + dx, y + 2, AZ + dz, snow);
            }
        }
        // Kale ici: kardan adam + seker bastonu direkler
        set(w, AX, y + 1, AZ, snow);
        set(w, AX, y + 2, AZ, snow);
        set(w, AX, y + 3, AZ, Blocks.CARVED_PUMPKIN.getDefaultState().with(CarvedPumpkinBlock.FACING, Direction.SOUTH));
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                int px = AX + sx * 3;
                int pz = AZ + sz * 3;
                set(w, px, y + 1, pz, red);
                set(w, px, y + 2, pz, white);
                set(w, px, y + 3, pz, red);
                set(w, px, y + 4, pz, lantern);
            }
        }

        // 5) Hediye kutusu siperler (2x2x2) + ustlerinde fener
        for (int i = 0; i < CLUMPS.length; i++) {
            int cx = AX + CLUMPS[i][0];
            int cz = AZ + CLUMPS[i][1];
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    set(w, cx + dx, y + 1, cz + dz, GIFT_COLORS[i % GIFT_COLORS.length]);
                    set(w, cx + dx, y + 2, cz + dz, GIFT_COLORS[i % GIFT_COLORS.length]);
                }
            }
            set(w, cx, y + 3, cz, lantern);
        }

        // 6) Isikli mini cam agaclari
        for (int[] t : TREES) {
            int tx = AX + t[0];
            int tz = AZ + t[1];
            int[] radii = {2, 2, 1, 1, 0};
            for (int h = 1; h <= 7; h++) {
                set(w, tx, y + h, tz, Blocks.SPRUCE_LOG.getDefaultState());
            }
            for (int i = 0; i < radii.length; i++) {
                int r = radii[i];
                int h = 3 + i;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        if (dx * dx + dz * dz > r * r + 1) continue;
                        BlockState s = leaves;
                        if (hash(tx + dx, y + h, tz + dz) % 6 == 0) {
                            s = hash(tx + dx, y + h, tz + dz) % 2 == 0
                                    ? Blocks.GLOWSTONE.getDefaultState() : seaLantern;
                        }
                        set(w, tx + dx, y + h, tz + dz, s);
                    }
                }
            }
            set(w, tx, y + 8, tz, Blocks.GLOWSTONE.getDefaultState());
        }

        // 7) Kenar fenerleri (8 nokta)
        for (int k = 0; k < 8; k++) {
            double a = Math.toRadians(k * 45 + 22.5);
            int lx = AX + (int) Math.round(19.5 * Math.cos(a));
            int lz = AZ + (int) Math.round(19.5 * Math.sin(a));
            set(w, lx, y + 1, lz, lantern);
        }

        // 8) Temiz arena isareti en sona
        set(w, AX, y - 5, AZ, Blocks.GOLD_BLOCK.getDefaultState());
        set(w, AX, y - 4, AZ, Blocks.OBSIDIAN.getDefaultState());
        set(w, AX, y - 3, AZ, Blocks.BEDROCK.getDefaultState());
    }
}
