package dev.christmasparty.minigame;

import dev.christmasparty.game.Minigame;
import dev.christmasparty.game.Round;
import net.minecraft.block.Blocks;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Christmas Spleef: oyuncular kar kureginin iki katmaninda birbirlerinin altindaki kari kirar, kartopuyla iter.
 * Blok kirma vanilla'dir (sunucu-istemci senkronu motordan gelir): macera modunda yalnizca "CanDestroy: snow_block"
 * etiketli kurekle kar kirilabilir; kirilan blok dusmez (doTileDrops kapali). Elenen oyuncu geri donmez.
 * Belirli bir sureden sonra zemin kendiliginden cokmeye baslar ki round uzamasin.
 */
public final class ChristmasSpleef implements Minigame {
    private static final int DURATION_TICKS = 150 * 20;
    private static final int CRUMBLE_START = 40 * 20;
    private static final int MAX_SNOWBALLS = 6;
    private static final int KILL_CREDIT_TICKS = 5 * 20;
    private static final double KB_BASE = 0.35;
    private static final double KB_PER_HIT = 0.04;
    private static final int KB_MAX_HITS = 8;

    private final SpleefArena arena = new SpleefArena();
    private final Random random = new Random();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final List<UUID> eliminated = new ArrayList<>();
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, Integer> hitsTaken = new HashMap<>();
    private final Map<UUID, UUID> lastAttacker = new HashMap<>();
    private final Map<UUID, Integer> lastAttackTick = new HashMap<>();

    @Override
    public String id() {
        return "christmas_spleef";
    }

    @Override
    public String displayName() {
        return "Christmas Spleef";
    }

    @Override
    public String description() {
        return "Küreğinle rakiplerinin altındaki karı kır, kartopuyla it! 3 katmanın hepsinden düşen elenir. Son kalan kazanır.";
    }

    @Override
    public int minPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return 8;
    }

    @Override
    public int durationTicks() {
        return DURATION_TICKS;
    }

    @Override
    public void prepare(ServerWorld world) {
        arena.ensureBuilt(world);
    }

    private static ItemStack shovel() {
        ItemStack s = new ItemStack(Items.IRON_SHOVEL);
        s.addEnchantment(Enchantments.EFFICIENCY, 5);
        s.getOrCreateNbt().putBoolean("Unbreakable", true);
        NbtList canDestroy = new NbtList();
        canDestroy.add(NbtString.of("minecraft:snow_block"));
        s.getOrCreateNbt().put("CanDestroy", canDestroy);
        s.setCustomName(Text.literal("Kar Küreği").formatted(Formatting.AQUA));
        return s;
    }

    @Override
    public void start(Round round) {
        ServerWorld w = round.world;
        arena.restore(w);
        arena.markDirty(w);
        resetState();

        int i = 0;
        for (ServerPlayerEntity p : round.onlinePlayers()) {
            UUID id = p.getUuid();
            alive.add(id);
            kills.put(id, 0);
            Vec3d s = SpleefArena.spawn(i);
            float yaw = SpleefArena.yaw(i);
            i++;
            p.changeGameMode(GameMode.ADVENTURE);
            p.getInventory().clear();
            p.clearStatusEffects();
            p.setHealth(p.getMaxHealth());
            p.getHungerManager().setFoodLevel(20);
            p.fallDistance = 0;
            p.setVelocity(Vec3d.ZERO);
            p.teleport(w, s.x, s.y, s.z, yaw, 0f);
            p.getInventory().setStack(0, shovel());
            p.getInventory().setStack(1, new ItemStack(Items.SNOWBALL, MAX_SNOWBALLS));
            p.getInventory().selectedSlot = 0;
            p.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 20 * 200, 0, false, false, false));
        }
        round.broadcast(Text.literal("Küreğinle (sol tık) karı kır, kartopunu sağ tıkla at. Zemin "
                + (CRUMBLE_START / 20) + ". saniyeden sonra çökmeye başlar!").formatted(Formatting.AQUA));
    }

    @Override
    public void preTick(Round round) {
        Box region = new Box(SpleefArena.SX - SpleefArena.R - 20, SpleefArena.SY - 25,
                SpleefArena.SZ - SpleefArena.R - 20, SpleefArena.SX + SpleefArena.R + 20,
                SpleefArena.SY + 40, SpleefArena.SZ + SpleefArena.R + 20);
        SnowballHits.process(round, region, alive::contains, KB_BASE, KB_PER_HIT, KB_MAX_HITS, hitsTaken,
                (attacker, victim) -> {
                    lastAttacker.put(victim, attacker);
                    lastAttackTick.put(victim, round.ticks);
                });
    }

    @Override
    public void tick(Round round) {
        int t = round.ticks;

        for (UUID id : new ArrayList<>(alive)) {
            ServerPlayerEntity p = round.player(id);
            if (p == null || !SpleefArena.contains(p) || p.getY() < SpleefArena.ELIMINATE_Y) {
                eliminate(round, id);
                continue;
            }
            if (t % 60 == 0 && p.getInventory().count(Items.SNOWBALL) < MAX_SNOWBALLS) {
                p.getInventory().insertStack(new ItemStack(Items.SNOWBALL, 1));
            }
        }

        for (UUID id : eliminated) {
            ServerPlayerEntity p = round.player(id);
            if (p != null && !SpleefArena.contains(p)) {
                Vec3d s = SpleefArena.spectatePos();
                p.teleport(round.world, s.x, s.y, s.z, 0f, 0f);
            }
        }

        // Zemin cokmesi: saniyede bir, zamanla artan sayida rastgele kar blogu kaybolur.
        if (t >= CRUMBLE_START && t % 20 == 0) {
            int count = 8 + (t - CRUMBLE_START) / 80;
            crumble(round.world, count);
        }

        int n = round.participants().size();
        if (alive.isEmpty()) {
            round.requestFinish("Herkes elendi");
        } else if (n > 1 && alive.size() == 1) {
            round.requestFinish("Son kalan oyuncu");
        }
    }

    private void crumble(ServerWorld w, int count) {
        List<BlockPos> cells = arena.cells();
        int removed = 0;
        for (int attempt = 0; attempt < count * 6 && removed < count; attempt++) {
            BlockPos pos = cells.get(random.nextInt(cells.size()));
            if (w.getBlockState(pos).isOf(Blocks.SNOW_BLOCK)) {
                w.setBlockState(pos, Blocks.AIR.getDefaultState(), 2);
                w.spawnParticles(ParticleTypes.SNOWFLAKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                        6, 0.3, 0.2, 0.3, 0.02);
                removed++;
                if (removed == 1) {
                    w.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            SoundEvents.BLOCK_SNOW_BREAK, SoundCategory.BLOCKS, 2.0f, 0.8f);
                }
            }
        }
    }

    /** Tum hasar iptal; itme {@link #preTick} icinde uygulanir. */
    @Override
    public boolean allowDamage(Round round, ServerPlayerEntity victim, DamageSource source, float amount) {
        return false;
    }

    @Override
    public void onPlayerLeave(Round round, UUID player) {
        eliminate(round, player);
    }

    private void eliminate(Round round, UUID id) {
        if (!alive.remove(id)) {
            return;
        }
        eliminated.add(id);

        UUID killer = lastAttacker.get(id);
        Integer at = lastAttackTick.get(id);
        boolean credited = killer != null && at != null && round.ticks - at <= KILL_CREDIT_TICKS;
        if (credited) {
            kills.merge(killer, 1, Integer::sum);
            round.broadcast(Text.literal(round.name(id)).formatted(Formatting.YELLOW)
                    .append(Text.literal(", ").formatted(Formatting.GRAY))
                    .append(Text.literal(round.name(killer)).formatted(Formatting.RED))
                    .append(Text.literal(" tarafından düşürüldü!").formatted(Formatting.GRAY)));
        } else {
            round.broadcast(Text.literal(round.name(id)).formatted(Formatting.YELLOW)
                    .append(Text.literal(" düştü!").formatted(Formatting.GRAY)));
        }

        ServerPlayerEntity p = round.player(id);
        if (p != null) {
            Vec3d s = SpleefArena.spectatePos();
            p.getInventory().clear();
            p.changeGameMode(GameMode.SPECTATOR);
            p.setVelocity(Vec3d.ZERO);
            p.fallDistance = 0;
            p.teleport(round.world, s.x, s.y, s.z, 0f, 30f);
            round.sendTitle(p, Text.literal("Elendin").formatted(Formatting.RED, Formatting.BOLD),
                    Text.literal("Kalan oyuncuları izliyorsun").formatted(Formatting.GRAY));
        }
        round.requestSync();
    }

    @Override
    public List<UUID> placements(Round round) {
        List<UUID> result = new ArrayList<>(alive);
        result.sort(Comparator.comparingInt((UUID u) -> kills.getOrDefault(u, 0)).reversed());
        for (int i = eliminated.size() - 1; i >= 0; i--) {
            result.add(eliminated.get(i));
        }
        for (UUID u : round.participants()) {
            if (!result.contains(u)) {
                result.add(u);
            }
        }
        return result;
    }

    @Override
    public String resultDetail(Round round, UUID player) {
        return kills.getOrDefault(player, 0) + " kill";
    }

    @Override
    public List<Text> scoreboard(Round round) {
        List<Text> lines = new ArrayList<>();
        lines.add(Text.literal("Hayatta: " + alive.size() + "/" + round.participants().size())
                .formatted(Formatting.YELLOW));
        if (round.ticks >= CRUMBLE_START) {
            lines.add(Text.literal("Zemin çöküyor!").formatted(Formatting.RED));
        }
        List<UUID> aliveSorted = new ArrayList<>(alive);
        aliveSorted.sort(Comparator.comparingInt((UUID u) -> kills.getOrDefault(u, 0)).reversed());
        for (UUID u : aliveSorted) {
            lines.add(Text.literal(round.name(u)).formatted(Formatting.GREEN)
                    .append(Text.literal("  " + kills.getOrDefault(u, 0)).formatted(Formatting.GRAY)));
        }
        for (UUID u : eliminated) {
            lines.add(Text.literal(round.name(u)).formatted(Formatting.DARK_GRAY, Formatting.STRIKETHROUGH));
        }
        return lines;
    }

    @Override
    public boolean contains(ServerPlayerEntity player) {
        return SpleefArena.contains(player);
    }

    @Override
    public void end(Round round) {
        arena.restore(round.world);
        resetState();
    }

    private void resetState() {
        alive.clear();
        eliminated.clear();
        kills.clear();
        hitsTaken.clear();
        lastAttacker.clear();
        lastAttackTick.clear();
    }
}
