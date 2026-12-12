package dev.christmasparty.lobby;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Kompakt Christmas lobisini kodla uretir. Lobi overworld'un yuksek bir noktasinda (0, 220, 0) yer alir;
 * ayri dimension kullanilmaz (datapack gerektirmez, kurulum ve kaldirma temiz kalir).
 * Yapi bir kez uretilir; merkezin altindaki bedrock bloku "uretildi" isareti olarak kullanilir.
 */
public final class LobbyBuilder {
    public static final int FLOOR_Y = 220;
    public static final int RADIUS = 13;
    public static final BlockPos CENTER = new BlockPos(0, FLOOR_Y, 0);
    public static final int SPAWN_COUNT = 8;
    private static final int SPAWN_RING = 9;
    private static final int FLAGS = 2; // NOTIFY_LISTENERS: komsu guncellemesi yok, bloklar oldugu gibi kalir

    private static final BlockState[] PRESENT_BODIES = {
            Blocks.RED_CONCRETE.getDefaultState(), Blocks.GREEN_CONCRETE.getDefaultState(),
            Blocks.BLUE_CONCRETE.getDefaultState(), Blocks.PURPLE_CONCRETE.getDefaultState(),
            Blocks.ORANGE_CONCRETE.getDefaultState(), Blocks.LIGHT_BLUE_CONCRETE.getDefaultState(),
            Blocks.MAGENTA_CONCRETE.getDefaultState(), Blocks.LIME_CONCRETE.getDefaultState()
    };

    private LobbyBuilder() {
    }

    public static void ensureBuilt(ServerWorld world) {
        for (int cx = -1; cx <= 0; cx++) {
            for (int cz = -1; cz <= 0; cz++) {
                world.setChunkForced(cx, cz, true);
                world.getChunk(cx, cz); // chunk'i yukle/uret
            }
        }
        if (world.getBlockState(CENTER.down(2)).isOf(Blocks.BEDROCK)) {
            return;
        }
        build(world);
    }

    // ---------------------------------------------------------------- konum yardimcilari

    public static Vec3d spawnPos(int index) {
        int k = Math.floorMod(index, SPAWN_COUNT);
        double a = k * (2 * Math.PI / SPAWN_COUNT);
        long ox = Math.round(SPAWN_RING * Math.cos(a));
        long oz = Math.round(SPAWN_RING * Math.sin(a));
        return new Vec3d(CENTER.getX() + 0.5 + ox, FLOOR_Y + 1, CENTER.getZ() + 0.5 + oz);
    }

    /** Oyuncuyu lobi merkezine (agaca) bakacak sekilde cevirir. */
    public static float spawnYaw(int index) {
        Vec3d p = spawnPos(index);
        double px = p.x - (CENTER.getX() + 0.5);
        double pz = p.z - (CENTER.getZ() + 0.5);
        return (float) Math.toDegrees(Math.atan2(px, -pz));
    }

    public static boolean isInLobby(ServerPlayerEntity player) {
        return player.getWorld().getRegistryKey() == World.OVERWORLD
                && Math.abs(player.getX() - 0.5) <= RADIUS + 3
                && Math.abs(player.getZ() - 0.5) <= RADIUS + 3
                && player.getY() > FLOOR_Y - 30;
    }

    // ---------------------------------------------------------------- uretim

    private static void set(ServerWorld w, int x, int y, int z, BlockState s) {
        w.setBlockState(new BlockPos(x, y, z), s, FLAGS);
    }

    private static int stripeIndex(int dx, int dz) {
        return (int) Math.floor(Math.atan2(dz, dx) / (2 * Math.PI / 48));
    }

    private static void build(ServerWorld w) {
        final int cx = CENTER.getX();
        final int cz = CENTER.getZ();
        final int y = FLOOR_Y;

        BlockState snow = Blocks.SNOW_BLOCK.getDefaultState();
        BlockState ice = Blocks.PACKED_ICE.getDefaultState();
        BlockState red = Blocks.RED_CONCRETE.getDefaultState();
        BlockState white = Blocks.WHITE_CONCRETE.getDefaultState();
        BlockState planks = Blocks.SPRUCE_PLANKS.getDefaultState();
        BlockState fence = Blocks.SPRUCE_FENCE.getDefaultState();
        BlockState log = Blocks.SPRUCE_LOG.getDefaultState();
        BlockState lantern = Blocks.LANTERN.getDefaultState();
        BlockState barrier = Blocks.BARRIER.getDefaultState();
        BlockState air = Blocks.AIR.getDefaultState();
        BlockState snowLayer = Blocks.SNOW.getDefaultState();
        BlockState leaves = Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);

        // 1) Alani temizle (dag/agac gibi dogal olusumlar lobiyi bozmasin)
        for (int dx = -RADIUS - 3; dx <= RADIUS + 3; dx++) {
            for (int dz = -RADIUS - 3; dz <= RADIUS + 3; dz++) {
                if (dx * dx + dz * dz > (RADIUS + 3) * (RADIUS + 3)) continue;
                for (int dy = -1; dy <= 22; dy++) {
                    BlockPos pos = new BlockPos(cx + dx, y + dy, cz + dz);
                    if (!w.getBlockState(pos).isAir()) {
                        w.setBlockState(pos, air, FLAGS);
                    }
                }
            }
        }

        // 2) Zemin, kenar seridi (seker bastonu), yol halkasi, cit/direkler, gorunmez bariyer
        for (int dx = -RADIUS - 2; dx <= RADIUS + 2; dx++) {
            for (int dz = -RADIUS - 2; dz <= RADIUS + 2; dz++) {
                int d2 = dx * dx + dz * dz;
                int x = cx + dx;
                int z = cz + dz;

                if (d2 <= RADIUS * RADIUS) {
                    boolean edge = d2 > (RADIUS - 1) * (RADIUS - 1);
                    BlockState top;
                    if (edge) {
                        top = Math.floorMod(stripeIndex(dx, dz), 2) == 0 ? red : white;
                    } else if (d2 <= 16) {
                        top = ice;
                    } else if (d2 >= 36 && d2 <= 49) {
                        top = planks;
                    } else {
                        top = snow;
                    }
                    set(w, x, y, z, top);
                    set(w, x, y - 1, z, ice);

                    if (edge) {
                        if (Math.floorMod(stripeIndex(dx, dz), 6) == 0) {
                            set(w, x, y + 1, z, log);
                            set(w, x, y + 2, z, log);
                            set(w, x, y + 3, z, log);
                            set(w, x, y + 4, z, lantern);
                        } else {
                            set(w, x, y + 1, z, fence);
                            set(w, x, y + 2, z, fence);
                        }
                    } else if (d2 > 49 && d2 <= (RADIUS - 2) * (RADIUS - 2) && hash(x, 0, z) % 7 == 0) {
                        set(w, x, y + 1, z, snowLayer);
                    }
                } else if (d2 <= (RADIUS + 2) * (RADIUS + 2)) {
                    for (int dy = 1; dy <= 10; dy++) {
                        set(w, x, y + dy, z, barrier);
                    }
                }
            }
        }

        // 3) Merkez Noel agaci
        int trunkTop = 14;
        for (int h = 1; h <= trunkTop; h++) {
            set(w, cx, y + h, cz, log);
        }
        for (int h = 4; h <= 13; h++) {
            int r = 4 - (h - 4) / 2;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    if (dx * dx + dz * dz > r * r + 1) continue;
                    int x = cx + dx;
                    int z = cz + dz;
                    BlockState state = leaves;
                    if (hash(x, y + h, z) % 9 == 0) {
                        int k = hash(x, y + h, z) / 9 % 3;
                        state = k == 0 ? Blocks.SHROOMLIGHT.getDefaultState()
                                : k == 1 ? Blocks.GLOWSTONE.getDefaultState()
                                : Blocks.SEA_LANTERN.getDefaultState();
                    }
                    set(w, x, y + h, z, state);
                }
            }
        }
        set(w, cx, y + trunkTop + 1, cz, Blocks.GLOWSTONE.getDefaultState());
        set(w, cx, y + trunkTop + 2, cz, Blocks.END_ROD.getDefaultState());

        // 4) Hediye kutulari agacin etrafinda
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            int px = cx + (int) Math.round(3 * Math.cos(a));
            int pz = cz + (int) Math.round(3 * Math.sin(a));
            set(w, px, y + 1, pz, PRESENT_BODIES[k]);
            set(w, px, y + 2, pz, (k % 2 == 0 ? Blocks.YELLOW_CARPET : Blocks.WHITE_CARPET).getDefaultState());
        }

        // 5) Sokak lambalari
        for (int k = 0; k < 8; k++) {
            double a = (k + 0.5) * Math.PI / 4;
            int lx = cx + (int) Math.round(10 * Math.cos(a));
            int lz = cz + (int) Math.round(10 * Math.sin(a));
            set(w, lx, y + 1, lz, fence);
            set(w, lx, y + 2, lz, fence);
            set(w, lx, y + 3, lz, fence);
            set(w, lx, y + 4, lz, lantern);
        }

        // 6) "Uretildi" isareti en sona (yarim kalan uretim tekrar denensin)
        set(w, cx, y - 2, cz, Blocks.BEDROCK.getDefaultState());
    }

    private static int hash(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        return Math.floorMod(h, 1_000_003);
    }
}
