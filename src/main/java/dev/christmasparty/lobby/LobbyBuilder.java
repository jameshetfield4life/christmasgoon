package dev.christmasparty.lobby;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CarvedPumpkinBlock;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Kompakt Christmas koyu lobisini kodla uretir. Lobi overworld'un yuksek bir noktasinda (0, 220, 0) yer alir;
 * ayri dimension kullanilmaz (datapack gerektirmez, kurulum ve kaldirma temiz kalir).
 * Yapi bir kez uretilir. Merkezin altindaki bedrock (y-2) + obsidyen (y-3) bloklari "v2 uretildi" isaretidir;
 * eski (v1) lobi sadece bedrock icerdigi icin otomatik olarak yeniden uretilir.
 */
public final class LobbyBuilder {
    public static final int FLOOR_Y = 220;
    public static final int RADIUS = 22;
    public static final BlockPos CENTER = new BlockPos(0, FLOOR_Y, 0);
    public static final int SPAWN_COUNT = 8;
    private static final int SPAWN_RING = 5;
    private static final int STRIPES = 96;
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
        // Yapi x/z -25..25 araligini kaplar: chunk -2..1
        for (int cx = -2; cx <= 1; cx++) {
            for (int cz = -2; cz <= 1; cz++) {
                world.setChunkForced(cx, cz, true);
                world.getChunk(cx, cz); // chunk'i yukle/uret
            }
        }
        if (world.getBlockState(CENTER.down(2)).isOf(Blocks.BEDROCK)
                && world.getBlockState(CENTER.down(3)).isOf(Blocks.OBSIDIAN)) {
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
        return (int) Math.floor(Math.atan2(dz, dx) / (2 * Math.PI / STRIPES));
    }

    private static int hash(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        return Math.floorMod(h, 1_000_003);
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
        BlockState gravel = Blocks.GRAVEL.getDefaultState();
        BlockState seaLantern = Blocks.SEA_LANTERN.getDefaultState();
        BlockState leaves = Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);

        // 1) Alani temizle (dag/agac gibi dogal olusumlar veya eski lobi bozmasin)
        for (int dx = -RADIUS - 3; dx <= RADIUS + 3; dx++) {
            for (int dz = -RADIUS - 3; dz <= RADIUS + 3; dz++) {
                if (dx * dx + dz * dz > (RADIUS + 3) * (RADIUS + 3)) continue;
                for (int dy = -1; dy <= 24; dy++) {
                    BlockPos pos = new BlockPos(cx + dx, y + dy, cz + dz);
                    if (!w.getBlockState(pos).isAir()) {
                        w.setBlockState(pos, air, FLAGS);
                    }
                }
            }
        }

        // 2) Zemin, kenar seridi (seker bastonu), cit/direkler, gorunmez bariyer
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
                        if (Math.floorMod(stripeIndex(dx, dz), 8) == 0) {
                            set(w, x, y + 1, z, log);
                            set(w, x, y + 2, z, log);
                            set(w, x, y + 3, z, log);
                            set(w, x, y + 4, z, lantern);
                        } else {
                            set(w, x, y + 1, z, fence);
                            set(w, x, y + 2, z, fence);
                        }
                    }
                } else if (d2 <= (RADIUS + 2) * (RADIUS + 2)) {
                    for (int dy = 1; dy <= 10; dy++) {
                        set(w, x, y + dy, z, barrier);
                    }
                }
            }
        }

        // 3) Ana yollar (4 yon, 3 blok genislik) + yol isiklari (zemine gomulu deniz fenerleri)
        for (int t = 8; t <= RADIUS - 2; t++) {
            for (int off = -1; off <= 1; off++) {
                BlockState s = (off == 0 && t % 5 == 0) ? seaLantern : gravel;
                set(w, cx + t, y, cz + off, s);
                set(w, cx - t, y, cz + off, s);
                set(w, cx + off, y, cz + t, s);
                set(w, cx + off, y, cz - t, s);
            }
        }

        // 4) Merkez Noel agaci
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

        // 5) Hediye kutulari agacin etrafinda
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            int px = cx + (int) Math.round(3 * Math.cos(a));
            int pz = cz + (int) Math.round(3 * Math.sin(a));
            set(w, px, y + 1, pz, PRESENT_BODIES[k]);
            set(w, px, y + 2, pz, (k % 2 == 0 ? Blocks.YELLOW_CARPET : Blocks.WHITE_CARPET).getDefaultState());
        }

        // 6) Evler (kose bolgelerinde), kardan adamlar, kucuk cam agaclari, seker bastonu lambalar
        int variant = 0;
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                house(w, cx + sx * 10, cz + sz * 10, sx, sz, variant++);
                snowman(w, cx + sx * 13, cz + sz * 4, sx);
            }
        }
        int[][] treeSpots = {{5, 16}, {-5, 16}, {5, -16}, {-5, -16}, {16, 5}, {-16, 5}, {16, -5}, {-16, -5}};
        for (int[] t : treeSpots) {
            miniTree(w, cx + t[0], cz + t[1]);
        }
        for (int k = 0; k < 8; k++) {
            double a = (k + 0.5) * Math.PI / 4;
            int lx = cx + (int) Math.round(17 * Math.cos(a));
            int lz = cz + (int) Math.round(17 * Math.sin(a));
            for (int h = 1; h <= 4; h++) {
                set(w, lx, y + h, lz, h % 2 == 1 ? red : white);
            }
            set(w, lx, y + 5, lz, lantern);
        }

        // 7) Rastgele kar katmanlari (yapilar bittikten sonra, yalnizca bos kar zemin uzerine)
        for (int dx = -RADIUS + 2; dx <= RADIUS - 2; dx++) {
            for (int dz = -RADIUS + 2; dz <= RADIUS - 2; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= 49 || d2 > (RADIUS - 2) * (RADIUS - 2)) continue;
                BlockPos floor = new BlockPos(cx + dx, y, cz + dz);
                if (w.getBlockState(floor).isOf(Blocks.SNOW_BLOCK)
                        && w.getBlockState(floor.up()).isAir()
                        && hash(cx + dx, 0, cz + dz) % 7 == 0) {
                    w.setBlockState(floor.up(), Blocks.SNOW.getDefaultState(), FLAGS);
                }
            }
        }

        // 8) "v2 uretildi" isareti en sona (yarim kalan uretim tekrar denensin)
        set(w, cx, y - 3, cz, Blocks.OBSIDIAN.getDefaultState());
        set(w, cx, y - 2, cz, Blocks.BEDROCK.getDefaultState());
    }

    /**
     * 7x7 govdeli, 9x9 catili, kapisi dunya eksenine (merkeze) bakan ev. (x0,z0) ev merkezi, sx/sz merkeze gore isaret.
     */
    private static void house(ServerWorld w, int x0, int z0, int sx, int sz, int variant) {
        final int y = FLOOR_Y;
        boolean even = variant % 2 == 0;
        BlockState wall = (even ? Blocks.SPRUCE_PLANKS : Blocks.DARK_OAK_PLANKS).getDefaultState();
        BlockState corner = (even ? Blocks.SPRUCE_LOG : Blocks.DARK_OAK_LOG).getDefaultState();
        BlockState roof = (even ? Blocks.RED_CONCRETE : Blocks.GREEN_CONCRETE).getDefaultState();
        BlockState snow = Blocks.SNOW_BLOCK.getDefaultState();
        BlockState glass = Blocks.GLASS.getDefaultState();
        BlockState air = Blocks.AIR.getDefaultState();
        BlockState lantern = Blocks.LANTERN.getDefaultState();
        BlockState bricks = Blocks.BRICKS.getDefaultState();
        BlockState campfire = Blocks.CAMPFIRE.getDefaultState();

        int frontDz = -sz * 3; // kapinin oldugu duvar (merkeze/eksene bakan)

        // Govde + ic zemin
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int x = x0 + dx;
                int z = z0 + dz;
                set(w, x, y, z, Blocks.SPRUCE_PLANKS.getDefaultState());
                boolean perimeter = Math.abs(dx) == 3 || Math.abs(dz) == 3;
                if (!perimeter) continue;
                boolean isCorner = Math.abs(dx) == 3 && Math.abs(dz) == 3;
                for (int h = 1; h <= 4; h++) {
                    BlockState s = isCorner ? corner : wall;
                    if (!isCorner && h == 2) {
                        boolean front = dz == frontDz;
                        boolean back = dz == -frontDz;
                        if ((front && Math.abs(dx) == 2) || (Math.abs(dx) == 3 && dz == 0) || (back && dx == 0)) {
                            s = glass;
                        }
                    }
                    set(w, x, y + h, z, s);
                }
            }
        }
        // Kapi acikligi
        set(w, x0, y + 1, z0 + frontDz, air);
        set(w, x0, y + 2, z0 + frontDz, air);

        // Cati: kirmizi/yesil taban + kar piramidi
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                set(w, x0 + dx, y + 5, z0 + dz, roof);
            }
        }
        for (int layer = 0; layer < 4; layer++) {
            int half = 3 - layer;
            for (int dx = -half; dx <= half; dx++) {
                for (int dz = -half; dz <= half; dz++) {
                    set(w, x0 + dx, y + 6 + layer, z0 + dz, snow);
                }
            }
        }

        // Baca: icte somine (campfire), catida duman cikaran campfire
        int chx = x0 + 2 * sx;
        int chz = z0 + 2 * sz;
        set(w, chx, y + 1, chz, campfire);
        for (int h = 2; h <= 8; h++) {
            set(w, chx, y + h, chz, bricks);
        }
        set(w, chx, y + 9, chz, campfire);

        // Ic dekor: kirmizi hali, asili fener, mini agac, masa/varil
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                set(w, x0 + dx, y + 1, z0 + dz, Blocks.RED_CARPET.getDefaultState());
            }
        }
        set(w, x0, y + 4, z0, lantern.with(LanternBlock.HANGING, true));
        int tx = x0 - 2 * sx;
        int tz = z0 + 2 * sz;
        BlockState leaves = Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);
        set(w, tx, y + 1, tz, leaves);
        set(w, tx, y + 2, tz, leaves);
        set(w, tx, y + 3, tz, Blocks.SEA_LANTERN.getDefaultState());
        set(w, x0 + 2 * sx, y + 1, z0 - 2 * sz, Blocks.BARREL.getDefaultState());
        set(w, x0 - 2 * sx, y + 1, z0 - 2 * sz, Blocks.CRAFTING_TABLE.getDefaultState());

        // Kapi onu: cit direkleri + fener, kapidan eksen yoluna cakil patika
        int doorZ = z0 + frontDz;
        int outZ = doorZ - sz; // kapinin hemen disi
        for (int side = -1; side <= 1; side += 2) {
            set(w, x0 + side, y + 1, outZ, Blocks.SPRUCE_FENCE.getDefaultState());
            set(w, x0 + side, y + 2, outZ, Blocks.SPRUCE_FENCE.getDefaultState());
            set(w, x0 + side, y + 3, outZ, lantern);
        }
        for (int z = outZ; Math.abs(z) >= 2; z -= sz) {
            set(w, x0, y, z, Blocks.GRAVEL.getDefaultState());
        }
    }

    private static void snowman(ServerWorld w, int x, int z, int sx) {
        int y = FLOOR_Y;
        set(w, x, y + 1, z, Blocks.SNOW_BLOCK.getDefaultState());
        set(w, x, y + 2, z, Blocks.SNOW_BLOCK.getDefaultState());
        Direction face = sx > 0 ? Direction.WEST : Direction.EAST;
        set(w, x, y + 3, z, Blocks.CARVED_PUMPKIN.getDefaultState().with(CarvedPumpkinBlock.FACING, face));
        set(w, x, y + 4, z, Blocks.LANTERN.getDefaultState());
    }

    private static void miniTree(ServerWorld w, int x, int z) {
        int y = FLOOR_Y;
        BlockState leaves = Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);
        int[] radii = {2, 2, 1, 1, 0};
        for (int h = 1; h <= 7; h++) {
            set(w, x, y + h, z, Blocks.SPRUCE_LOG.getDefaultState());
        }
        for (int i = 0; i < radii.length; i++) {
            int r = radii[i];
            int h = 3 + i;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    if (dx * dx + dz * dz > r * r + 1) continue;
                    BlockState s = leaves;
                    if (hash(x + dx, y + h, z + dz) % 6 == 0) {
                        s = hash(x + dx, y + h, z + dz) % 2 == 0
                                ? Blocks.GLOWSTONE.getDefaultState()
                                : Blocks.SEA_LANTERN.getDefaultState();
                    }
                    set(w, x + dx, y + h, z + dz, s);
                }
            }
        }
        set(w, x, y + 8, z, Blocks.GLOWSTONE.getDefaultState());
    }
}
