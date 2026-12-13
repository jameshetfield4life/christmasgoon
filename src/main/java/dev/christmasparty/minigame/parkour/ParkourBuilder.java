package dev.christmasparty.minigame.parkour;

import dev.christmasparty.minigame.parkour.ParkourCourse.Platform;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Santa's Parkour haritasi: Koy meydani (baslangic) -> A catilar -> B dev agaclar -> C buz magarasi ->
 * D kuzey isiklari -> Santa'nin atolyesi (bitis). Tum yapi {@link ParkourCourse} verisinden uretilir.
 * Isaret: (PX, PY-30) bedrock + (PY-31) obsidyen + (PY-32) altin blok = temiz/guncel harita.
 */
public final class ParkourBuilder {
    public static final int PX = 300;
    public static final int PY = 200;
    public static final int PZ = 0;
    private static final int FLAGS = 2;

    private static final BlockState[] AURORA = {
            Blocks.LIME_CONCRETE.getDefaultState(), Blocks.CYAN_CONCRETE.getDefaultState(),
            Blocks.LIGHT_BLUE_CONCRETE.getDefaultState(), Blocks.MAGENTA_CONCRETE.getDefaultState()
    };
    private static final BlockState[] AURORA_GLASS = {
            Blocks.LIME_STAINED_GLASS.getDefaultState(), Blocks.CYAN_STAINED_GLASS.getDefaultState(),
            Blocks.LIGHT_BLUE_STAINED_GLASS.getDefaultState(), Blocks.PURPLE_STAINED_GLASS.getDefaultState(),
            Blocks.MAGENTA_STAINED_GLASS.getDefaultState()
    };
    private static final BlockState[] GIFTS = {
            Blocks.RED_CONCRETE.getDefaultState(), Blocks.GREEN_CONCRETE.getDefaultState(),
            Blocks.BLUE_CONCRETE.getDefaultState(), Blocks.PURPLE_CONCRETE.getDefaultState(),
            Blocks.ORANGE_CONCRETE.getDefaultState(), Blocks.YELLOW_CONCRETE.getDefaultState()
    };

    private ParkourBuilder() {
    }

    /** Ejderha yikim yaptiktan sonra haritayi bastan kurar. */
    public static void rebuild(ServerWorld w) {
        ensureBuilt(w, true);
    }

    /** Harita "kirli" isaretlenir (ejderha yikmaya basladi); cokme olursa sonraki hazirlikta yeniden kurulur. */
    public static void markDirty(ServerWorld w) {
        w.setBlockState(new BlockPos(PX, PY - 30, PZ), Blocks.REDSTONE_BLOCK.getDefaultState(), FLAGS);
    }

    public static void ensureBuilt(ServerWorld w) {
        ensureBuilt(w, false);
    }

    private static void ensureBuilt(ServerWorld w, boolean force) {
        int cx0 = (PX + ParkourCourse.minX() - 12) >> 4;
        int cx1 = (PX + ParkourCourse.maxX() + 12) >> 4;
        List<int[]> forced = new ArrayList<>();
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = -2; cz <= 1; cz++) {
                w.setChunkForced(cx, cz, true);
                w.getChunk(cx, cz);
                forced.add(new int[]{cx, cz});
            }
        }
        boolean clean = w.getBlockState(new BlockPos(PX, PY - 30, PZ)).isOf(Blocks.BEDROCK)
                && w.getBlockState(new BlockPos(PX, PY - 31, PZ)).isOf(Blocks.OBSIDIAN)
                && w.getBlockState(new BlockPos(PX, PY - 32, PZ)).isOf(Blocks.GOLD_BLOCK);
        if (force || !clean) {
            build(w);
        }
        for (int[] c : forced) {
            w.setChunkForced(c[0], c[1], false);
        }
    }

    // ---------------------------------------------------------------- yardimcilar

    private static void set(ServerWorld w, int x, int y, int z, BlockState s) {
        w.setBlockState(new BlockPos(x, y, z), s, FLAGS);
    }

    private static int hash(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        return Math.floorMod(h, 1_000_003);
    }

    private static BlockState leaves() {
        return Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);
    }

    private static BlockState candy(int h) {
        return (h % 2 == 0 ? Blocks.RED_CONCRETE : Blocks.WHITE_CONCRETE).getDefaultState();
    }

    // ---------------------------------------------------------------- uretim

    private static void build(ServerWorld w) {
        clearIfNeeded(w);

        List<Platform> platforms = ParkourCourse.platforms();
        for (int i = 0; i < platforms.size(); i++) {
            Platform p = platforms.get(i);
            int x0 = PX + p.cx();
            int y = PY + p.cy();
            int z0 = PZ + p.cz();
            switch (p.kind()) {
                case ParkourCourse.KIND_START -> startVillage(w, x0, y, z0);
                case ParkourCourse.KIND_CHECKPOINT -> checkpoint(w, x0, y, z0);
                case ParkourCourse.KIND_FINISH -> finish(w, x0, y, z0);
                default -> normal(w, x0, y, z0, p.section(), i, p.half());
            }
        }

        iceCave(w, platforms);
        giantTrees(w);
        islands(w);
        aurora(w);

        set(w, PX, PY - 32, PZ, Blocks.GOLD_BLOCK.getDefaultState());
        set(w, PX, PY - 31, PZ, Blocks.OBSIDIAN.getDefaultState());
        set(w, PX, PY - 30, PZ, Blocks.BEDROCK.getDefaultState());
    }

    /** Alan cok nadir dogal dagla cakisiyorsa temizler (genelde gokyuzudur, bu yuzden once yukseklige bakilir). */
    private static void clearIfNeeded(ServerWorld w) {
        int minX = PX + ParkourCourse.minX() - 12;
        int maxX = PX + ParkourCourse.maxX() + 12;
        boolean needed = false;
        for (int x = minX; x <= maxX && !needed; x += 4) {
            for (int z = PZ - 32; z <= PZ + 32; z += 4) {
                if (w.getTopY(Heightmap.Type.WORLD_SURFACE, x, z) > PY - 40) {
                    needed = true;
                    break;
                }
            }
        }
        if (!needed) {
            return;
        }
        BlockState air = Blocks.AIR.getDefaultState();
        for (int x = minX; x <= maxX; x++) {
            for (int z = PZ - 32; z <= PZ + 32; z++) {
                for (int y = PY - 8; y <= PY + 56; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!w.getBlockState(pos).isAir()) {
                        w.setBlockState(pos, air, FLAGS);
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- platformlar

    private static void normal(ServerWorld w, int x0, int y, int z0, int section, int idx, int half) {
        BlockState aurora = AURORA[idx % AURORA.length];
        boolean slippery = section == ParkourCourse.SECTION_CAVE && idx % 2 == 1;
        if (half == 0) {
            // 1x1 direk: altinda sutun
            BlockState col = switch (section) {
                case ParkourCourse.SECTION_ROOFS -> Blocks.SPRUCE_LOG.getDefaultState();
                case ParkourCourse.SECTION_FOREST -> Blocks.SPRUCE_LOG.getDefaultState();
                case ParkourCourse.SECTION_CAVE -> Blocks.PACKED_ICE.getDefaultState();
                default -> Blocks.WHITE_CONCRETE.getDefaultState();
            };
            BlockState top = switch (section) {
                case ParkourCourse.SECTION_ROOFS -> Blocks.RED_CONCRETE.getDefaultState();
                case ParkourCourse.SECTION_FOREST -> Blocks.GOLD_BLOCK.getDefaultState();
                case ParkourCourse.SECTION_CAVE -> Blocks.BLUE_ICE.getDefaultState();
                default -> aurora;
            };
            set(w, x0, y, z0, top);
            for (int h = 1; h <= 6; h++) {
                set(w, x0, y - h, z0, col);
            }
            return;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = x0 + dx;
                int z = z0 + dz;
                switch (section) {
                    case ParkourCourse.SECTION_ROOFS -> {
                        set(w, x, y, z, (idx % 2 == 0 ? Blocks.RED_CONCRETE : Blocks.GREEN_CONCRETE).getDefaultState());
                        set(w, x, y - 1, z, Blocks.SPRUCE_PLANKS.getDefaultState());
                    }
                    case ParkourCourse.SECTION_FOREST -> {
                        set(w, x, y, z, leaves());
                        if (dx == 0 && dz == 0) {
                            for (int h = 1; h <= 4; h++) {
                                set(w, x, y - h, z, Blocks.SPRUCE_LOG.getDefaultState());
                            }
                        }
                    }
                    case ParkourCourse.SECTION_CAVE -> {
                        set(w, x, y, z, slippery ? Blocks.BLUE_ICE.getDefaultState() : Blocks.SNOW_BLOCK.getDefaultState());
                        set(w, x, y - 1, z, dx == 0 && dz == 0
                                ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.PACKED_ICE.getDefaultState());
                    }
                    default -> {
                        set(w, x, y, z, aurora);
                        set(w, x, y - 1, z, dx == 0 && dz == 0
                                ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState());
                    }
                }
            }
        }
        if (section == ParkourCourse.SECTION_ROOFS && idx % 2 == 0) {
            set(w, x0 + 1, y + 1, z0 + 1, Blocks.LANTERN.getDefaultState());
        }
        if (section == ParkourCourse.SECTION_FOREST && idx % 2 == 1) {
            set(w, x0 - 1, y, z0 - 1, Blocks.SHROOMLIGHT.getDefaultState());
        }
    }

    private static void checkpoint(ServerWorld w, int x0, int y, int z0) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean inner = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                BlockState top = inner ? Blocks.GREEN_CONCRETE.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState();
                if (dx == 0 && dz == 0) {
                    top = Blocks.GOLD_BLOCK.getDefaultState();
                }
                set(w, x0 + dx, y, z0 + dz, top);
                set(w, x0 + dx, y - 1, z0 + dz, Blocks.SPRUCE_PLANKS.getDefaultState());
            }
        }
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                for (int h = 1; h <= 3; h++) {
                    set(w, x0 + sx * 2, y + h, z0 + sz * 2, candy(h));
                }
                set(w, x0 + sx * 2, y + 4, z0 + sz * 2, Blocks.LANTERN.getDefaultState());
            }
        }
    }

    private static void finish(ServerWorld w, int x0, int y, int z0) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                set(w, x0 + dx, y, z0 + dz, candy(Math.abs(dx + dz)));
                set(w, x0 + dx, y - 1, z0 + dz, Blocks.SPRUCE_PLANKS.getDefaultState());
                set(w, x0 + dx, y - 2, z0 + dz, Blocks.SPRUCE_PLANKS.getDefaultState());
            }
        }
        // Giris takı: seker bastonu direkleri + yesil kiris + fenerler
        for (int sz = -1; sz <= 1; sz += 2) {
            for (int h = 1; h <= 5; h++) {
                set(w, x0 - 3, y + h, z0 + sz * 3, candy(h));
            }
        }
        for (int dz = -3; dz <= 3; dz++) {
            set(w, x0 - 3, y + 6, z0 + dz, (Math.abs(dz) % 2 == 0 ? Blocks.GREEN_CONCRETE : Blocks.RED_CONCRETE)
                    .getDefaultState());
        }
        for (int dz = -2; dz <= 2; dz += 2) {
            set(w, x0 - 3, y + 5, z0 + dz, Blocks.LANTERN.getDefaultState().with(
                    net.minecraft.block.LanternBlock.HANGING, true));
        }
        // Arkada Santa'nin bacasi ve hediye yigini
        for (int h = 1; h <= 5; h++) {
            set(w, x0 + 3, y + h, z0, Blocks.BRICKS.getDefaultState());
            set(w, x0 + 3, y + h, z0 + 1, Blocks.BRICKS.getDefaultState());
        }
        set(w, x0 + 3, y + 6, z0, Blocks.CAMPFIRE.getDefaultState());
        for (int i = 0; i < 6; i++) {
            int gx = x0 + 2 + (i % 2);
            int gz = z0 - 3 + (i / 2) * 2 - (i / 2 == 0 ? 0 : 0);
            set(w, gx, y + 1, gz, GIFTS[i % GIFTS.length]);
            if (i % 2 == 0) {
                set(w, gx, y + 2, gz, GIFTS[(i + 2) % GIFTS.length]);
            }
        }
        for (int sz = -1; sz <= 1; sz += 2) {
            set(w, x0 + 4, y + 1, z0 + sz * 4, Blocks.LANTERN.getDefaultState());
        }
    }

    private static void startVillage(ServerWorld w, int x0, int y, int z0) {
        // Zemin: kar + ortadan baslangica plank yolu, baslangic cizgisi x+6
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                int x = x0 + dx;
                int z = z0 + dz;
                BlockState top = Blocks.SNOW_BLOCK.getDefaultState();
                if (dx >= -2 && Math.abs(dz) <= 1) {
                    top = Blocks.SPRUCE_PLANKS.getDefaultState();
                }
                if (dx == 6) {
                    top = candy(dz + 8);
                }
                set(w, x, y, z, top);
                set(w, x, y - 1, z, Blocks.PACKED_ICE.getDefaultState());
                set(w, x, y - 2, z, hash(x, y, z) % 9 == 0
                        ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.PACKED_ICE.getDefaultState());
            }
        }
        // Cit: arka ve yanlar
        for (int i = -7; i <= 7; i++) {
            set(w, x0 - 7, y + 1, z0 + i, Blocks.SPRUCE_FENCE.getDefaultState());
            set(w, x0 + i, y + 1, z0 - 7, Blocks.SPRUCE_FENCE.getDefaultState());
            set(w, x0 + i, y + 1, z0 + 7, Blocks.SPRUCE_FENCE.getDefaultState());
        }
        // Iki ev (arka koseler) ve ortada Noel agaci
        house(w, x0 - 4, y, z0 + 5, z0 + 5 - 2, Blocks.SPRUCE_PLANKS.getDefaultState(),
                Blocks.RED_CONCRETE.getDefaultState());
        house(w, x0 - 4, y, z0 - 5, z0 - 5 + 2, Blocks.DARK_OAK_PLANKS.getDefaultState(),
                Blocks.GREEN_CONCRETE.getDefaultState());
        tree(w, x0 - 4, y, z0, 7, new int[]{2, 2, 1, 1, 0});
        // Sokak lambalari
        for (int sz = -1; sz <= 1; sz += 2) {
            for (int h = 1; h <= 3; h++) {
                set(w, x0 + 4, y + h, z0 + sz * 6, Blocks.SPRUCE_FENCE.getDefaultState());
            }
            set(w, x0 + 4, y + 4, z0 + sz * 6, Blocks.LANTERN.getDefaultState());
        }
    }

    /** 5x5 govdeli ev; kapi (doorZ duvarinda) merkeze bakar. */
    private static void house(ServerWorld w, int cx, int y, int cz, int doorZ, BlockState wall, BlockState roof) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean perimeter = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                set(w, cx + dx, y, cz + dz, Blocks.SPRUCE_PLANKS.getDefaultState());
                if (!perimeter) continue;
                for (int h = 1; h <= 3; h++) {
                    boolean window = h == 2 && ((Math.abs(dx) == 2 && dz == 0) || (dz == (doorZ > cz ? -2 : 2) && dx == 0));
                    set(w, cx + dx, y + h, cz + dz,
                            window ? Blocks.GLASS.getDefaultState() : wall);
                }
            }
        }
        // Kapi (merkeze bakan duvar)
        set(w, cx, y + 1, doorZ, Blocks.AIR.getDefaultState());
        set(w, cx, y + 2, doorZ, Blocks.AIR.getDefaultState());
        // Cati: kirmizi/yesil taban + kar
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                set(w, cx + dx, y + 4, cz + dz, roof);
            }
        }
        for (int layer = 0; layer < 3; layer++) {
            int half = 2 - layer;
            for (int dx = -half; dx <= half; dx++) {
                for (int dz = -half; dz <= half; dz++) {
                    set(w, cx + dx, y + 5 + layer, cz + dz, Blocks.SNOW_BLOCK.getDefaultState());
                }
            }
        }
        set(w, cx, y + 1, cz, Blocks.CAMPFIRE.getDefaultState());
        set(w, cx, y + 3, cz, Blocks.LANTERN.getDefaultState().with(net.minecraft.block.LanternBlock.HANGING, true));
    }

    private static void tree(ServerWorld w, int x, int y, int z, int trunk, int[] radii) {
        for (int h = 1; h <= trunk; h++) {
            set(w, x, y + h, z, Blocks.SPRUCE_LOG.getDefaultState());
        }
        for (int i = 0; i < radii.length; i++) {
            int r = radii[i];
            int h = 3 + i;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    if (dx * dx + dz * dz > r * r + 1) continue;
                    BlockState s = leaves();
                    int hs = hash(x + dx, y + h, z + dz);
                    if (hs % 6 == 0) {
                        s = hs % 2 == 0 ? Blocks.GLOWSTONE.getDefaultState() : Blocks.SEA_LANTERN.getDefaultState();
                    }
                    set(w, x + dx, y + h, z + dz, s);
                }
            }
        }
        set(w, x, y + trunk + 1, z, Blocks.GLOWSTONE.getDefaultState());
    }

    // ---------------------------------------------------------------- bolum dekorlari

    private static void iceCave(ServerWorld w, List<Platform> platforms) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (Platform p : platforms) {
            if (p.section() != ParkourCourse.SECTION_CAVE) continue;
            minX = Math.min(minX, p.minX());
            maxX = Math.max(maxX, p.maxX());
            minY = Math.min(minY, p.cy());
            maxY = Math.max(maxY, p.cy());
        }
        int x0 = PX + minX - 6;
        int x1 = PX + maxX + 6;
        int yLow = PY + minY - 6;
        int yHigh = PY + maxY + 9;
        for (int x = x0; x <= x1; x++) {
            for (int z = PZ - 10; z <= PZ + 10; z++) {
                for (int y = yLow; y <= yHigh; y++) {
                    boolean wall = Math.abs(z - PZ) == 10 || y == yHigh;
                    if (!wall) continue;
                    int hs = hash(x, y, z);
                    BlockState s = hs % 13 == 0 ? Blocks.SEA_LANTERN.getDefaultState()
                            : hs % 5 == 0 ? Blocks.BLUE_ICE.getDefaultState() : Blocks.PACKED_ICE.getDefaultState();
                    set(w, x, y, z, s);
                }
                // Sarkitlar (tavandan sarkan buz)
                int hs = hash(x, 7, z);
                if (Math.abs(z - PZ) <= 8 && hs % 29 == 0) {
                    int len = 1 + (hs / 29) % 3;
                    for (int k = 1; k <= len; k++) {
                        set(w, x, yHigh - k, z, Blocks.PACKED_ICE.getDefaultState());
                    }
                }
            }
        }
    }

    /** Bolumun x araligi {min,max} (goreli). */
    private static int[] sectionRange(int section) {
        int lo = Integer.MAX_VALUE;
        int hi = Integer.MIN_VALUE;
        for (Platform p : ParkourCourse.platforms()) {
            if (p.section() != section) continue;
            lo = Math.min(lo, p.minX());
            hi = Math.max(hi, p.maxX());
        }
        return new int[]{lo, hi};
    }

    private static void giantTrees(ServerWorld w) {
        int[] fr = sectionRange(ParkourCourse.SECTION_FOREST);
        int len = fr[1] - fr[0];
        int[][] spots = new int[5][];
        for (int i = 0; i < spots.length; i++) {
            spots[i] = new int[]{fr[0] + 10 + i * Math.max(1, (len - 20) / (spots.length - 1)), (i % 2 == 0 ? 13 : -13)};
        }
        for (int[] s : spots) {
            int tx = PX + s[0];
            int tz = PZ + s[1];
            int base = PY - 6;
            int top = PY + 16;
            for (int y = base; y <= top; y++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        set(w, tx + dx, y, tz + dz, Blocks.SPRUCE_LOG.getDefaultState());
                    }
                }
            }
            int layers = 16;
            for (int i = 0; i < layers; i++) {
                int r = 6 - i * 6 / layers;
                int y = PY + 1 + i;
                for (int dx = -r - 1; dx <= r + 1; dx++) {
                    for (int dz = -r - 1; dz <= r + 1; dz++) {
                        int d2 = dx * dx + dz * dz;
                        if (d2 > r * r + 2 || (Math.abs(dx) <= 1 && Math.abs(dz) <= 1)) continue;
                        int hs = hash(tx + dx, y, tz + dz);
                        BlockState st = leaves();
                        if (hs % 11 == 0) {
                            st = hs % 2 == 0 ? Blocks.SHROOMLIGHT.getDefaultState()
                                    : Blocks.SEA_LANTERN.getDefaultState();
                        }
                        set(w, tx + dx, y, tz + dz, st);
                    }
                }
            }
            set(w, tx, top + 1, tz, Blocks.GLOWSTONE.getDefaultState());
            set(w, tx, top + 2, tz, Blocks.END_ROD.getDefaultState());
        }
    }

    private static void islands(ServerWorld w) {
        int k = 0;
        int[] fr = sectionRange(ParkourCourse.SECTION_FOREST);
        int[] cv = sectionRange(ParkourCourse.SECTION_CAVE);
        for (int x = 14; x <= ParkourCourse.maxX() - 10; x += 20) {
            boolean forest = x >= fr[0] - 6 && x <= fr[1] + 6;
            boolean cave = x >= cv[0] - 6 && x <= cv[1] + 6;
            if (forest || cave) {
                continue;
            }
            int hs = hash(x, 3, k);
            int z = (k % 2 == 0 ? 1 : -1) * (17 + hs % 4);
            int y = PY + 2 + (x / 22) + hs % 5 - 6;
            island(w, PX + x, y, PZ + z, 3 + hs % 2);
            k++;
        }
    }

    private static void island(ServerWorld w, int x, int y, int z, int r) {
        for (int dy = 0; dy <= r; dy++) {
            int rad = Math.max(0, r - dy);
            for (int dx = -rad; dx <= rad; dx++) {
                for (int dz = -rad; dz <= rad; dz++) {
                    if (dx * dx + dz * dz > rad * rad + 1) continue;
                    BlockState s = dy == 0 ? Blocks.SNOW_BLOCK.getDefaultState()
                            : dy == r ? Blocks.BLUE_ICE.getDefaultState() : Blocks.PACKED_ICE.getDefaultState();
                    set(w, x + dx, y - dy, z + dz, s);
                }
            }
        }
        tree(w, x, y, z, 5, new int[]{1, 1, 1, 0});
        set(w, x + 1, y + 1, z + 1, Blocks.LANTERN.getDefaultState());
    }

    private static void aurora(ServerWorld w) {
        int x0 = PX + ParkourCourse.minX();
        int x1 = PX + ParkourCourse.maxX() + 10;
        int base = PY + ParkourCourse.maxY() + 24;
        for (int side = -1; side <= 1; side += 2) {
            for (int x = x0; x <= x1; x++) {
                int rel = x - PX;
                int z = PZ + side * 22 + (int) Math.round(6 * Math.sin(rel / 14.0 + side));
                int yBase = base + (int) Math.round(4 * Math.sin(rel / 9.0));
                for (int h = 0; h < 8; h++) {
                    int c = Math.floorMod(rel / 12 + h / 3, AURORA_GLASS.length);
                    set(w, x, yBase + h, z, AURORA_GLASS[c]);
                }
            }
        }
    }
}
