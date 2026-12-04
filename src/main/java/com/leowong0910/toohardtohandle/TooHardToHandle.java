package com.leowong0910.toohardtohandle;

import com.leowong0910.toohardtohandle.config.PrankConfig;
import com.leowong0910.toohardtohandle.network.PrankPayloads;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Too Hard To Handle - a multiplayer prank mod.
 *
 * Flow: the client holds a key to charge -> sends BlastPayload when full -> the server fires a cone of white particles
 * -> anyone hit gets a foam overlay (client HUD) + face foam particles (server) + nausea / slowness.
 */
public class TooHardToHandle implements ModInitializer {
    public static final String MOD_ID = "toohardtohandle";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // ==================== Default tuning constants (overridden at runtime by PrankConfig) ====================
    public static final int CHARGE_TICKS = 40;
    public static final int COOLDOWN_TICKS = 60;
    public static final double BLAST_RANGE = 6.5;
    public static final double CONE_COS = 0.90;
    public static final int BURST_PARTICLES = 60;
    public static final int HIT_BLUR_TICKS = 100;
    public static final float HIT_BLUR_OPACITY = 0.92f;
    public static final int HIT_NAUSEA_TICKS = 140;
    public static final int HIT_NAUSEA_AMPLIFIER = 1;
    public static final int HIT_SLOWNESS_TICKS = 70;
    public static final int CLOUD_DURATION_TICKS = 60;
    public static final float CLOUD_RADIUS = 2.2f;
    public static final float THIRD_PERSON_ARM_XROT = -0.40f;
    public static final float THIRD_PERSON_ARM_ZROT = -0.22f;
    public static final float HAND_DROP_BASE = 0.38f;
    public static final float HAND_DROP_EXTRA = 0.26f;
    public static final int HIT_FOAM_TICKS = 80;
    public static final int DAILY_LIMIT = 3;

    // ==================== Sounds (custom .ogg files in assets/toohardtohandle/sounds) ====================
    public static final Identifier FIZZ_ID = id("charge_fizz");
    public static final Identifier SPRAY_ID = id("spray_burst");
    public static final Identifier SPLAT_ID = id("splat_hit");
    public static final Identifier READY_ID = id("ready_chime");

    public static final SoundEvent FIZZ_SOUND = SoundEvent.createVariableRangeEvent(FIZZ_ID);
    public static final SoundEvent SPRAY_SOUND = SoundEvent.createVariableRangeEvent(SPRAY_ID);
    public static final SoundEvent SPLAT_SOUND = SoundEvent.createVariableRangeEvent(SPLAT_ID);
    public static final SoundEvent READY_SOUND = SoundEvent.createVariableRangeEvent(READY_ID);

    /** Delayed sounds (used for the multi-stage blast burst and rapid-fire squish chain). */
    private record PendingSound(ServerLevel level, Vec3 pos, SoundEvent sound, float volume, float pitch, int ticks) {}

    private static final List<PendingSound> PENDING_SOUNDS = new ArrayList<>();

    /** Cooldown expiry (overworld game time). */
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();

    /** How many times each player has pranked on a given overworld day (24000 ticks/day, advances on sleep). */
    private record DayUsage(long day, int count) {}

    private static final Map<UUID, DayUsage> DAILY_USE = new HashMap<>();

    /** Player victim -> remaining face-foam ticks. */
    private static final Map<UUID, Integer> FOAM_TICKS = new HashMap<>();

    /** Non-player living entity lingering white foam + flee tracker. */
    private record FoamEntity(ServerLevel level, int entityId, int remaining, Vec3 fleeFrom) {}

    private static final Map<UUID, FoamEntity> ENTITY_FOAM = new HashMap<>();

    /** Per-player pulse throttling for audio/particles so 10 Hz steps stay crisp and non-spammy. */
    private static final Map<UUID, Long> LAST_PULSE_TICK = new HashMap<>();
    private static final Map<UUID, Long> LAST_FIZZ_TICK = new HashMap<>();
    private static final Map<UUID, Boolean> STEP_ALT = new HashMap<>();

    private static long lastTrackedDay = Long.MIN_VALUE;

    @Override
    public void onInitialize() {
        PrankConfig.load();

        Registry.register(BuiltInRegistries.SOUND_EVENT, FIZZ_ID, FIZZ_SOUND);
        Registry.register(BuiltInRegistries.SOUND_EVENT, SPRAY_ID, SPRAY_SOUND);
        Registry.register(BuiltInRegistries.SOUND_EVENT, SPLAT_ID, SPLAT_SOUND);
        Registry.register(BuiltInRegistries.SOUND_EVENT, READY_ID, READY_SOUND);

        PayloadTypeRegistry.serverboundPlay().register(PrankPayloads.ChargePulsePayload.TYPE, PrankPayloads.ChargePulsePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PrankPayloads.BlastPayload.TYPE, PrankPayloads.BlastPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PrankPayloads.HitPayload.TYPE, PrankPayloads.HitPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PrankPayloads.ChargeStatePayload.TYPE, PrankPayloads.ChargeStatePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PrankPayloads.SyncStatePayload.TYPE, PrankPayloads.SyncStatePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(PrankPayloads.ChargePulsePayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleChargePulse(player, payload.ratio()));
        });

        ServerPlayNetworking.registerGlobalReceiver(PrankPayloads.BlastPayload.TYPE, (payload, context) -> {
            ServerPlayer attacker = context.player();
            context.server().execute(() -> handleBlast(attacker, payload.power(), false));
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> clearAllServerState());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                server.execute(() -> syncState(server, handler.getPlayer())));

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID uuid = handler.getPlayer().getUUID();
            FOAM_TICKS.remove(uuid);
            LAST_PULSE_TICK.remove(uuid);
            LAST_FIZZ_TICK.remove(uuid);
            STEP_ALT.remove(uuid);
        });

        registerCommands();

        ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);

        PrankConfig cfg = PrankConfig.get();
        LOGGER.info("Too Hard To Handle loaded (charge={}t, range={} blocks, dailyLimit={})",
                cfg.chargeTicks, cfg.blastRange, cfg.dailyLimit);
    }

    private static void clearAllServerState() {
        COOLDOWN_UNTIL.clear();
        DAILY_USE.clear();
        FOAM_TICKS.clear();
        ENTITY_FOAM.clear();
        PENDING_SOUNDS.clear();
        LAST_PULSE_TICK.clear();
        LAST_FIZZ_TICK.clear();
        STEP_ALT.clear();
        lastTrackedDay = Long.MIN_VALUE;
    }

    private static void registerCommands() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("thth")
                        .then(Commands.literal("status")
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    sendStatusMessage(ctx.getSource().getServer(), player);
                                    return 1;
                                }))
                        .then(Commands.literal("stress")
                                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                .then(Commands.argument("times", IntegerArgumentType.integer(1, 10))
                                        .executes(ctx -> {
                                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                                            int times = IntegerArgumentType.getInteger(ctx, "times");
                                            for (int i = 0; i < times; i++) {
                                                handleBlast(player, 1.0f, true);
                                            }
                                            return 1;
                                        })))
                        .then(Commands.literal("blast")
                                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    handleBlast(player, 1.0f, true);
                                    return 1;
                                }))
                        .then(Commands.literal("demo")
                                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    demoOnSelf((ServerLevel) player.level(), player);
                                    return 1;
                                }))
                        .then(Commands.literal("reset")
                                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                .executes(ctx -> {
                                    ServerPlayer target = ctx.getSource().getPlayerOrException();
                                    resetPlayerLimits(ctx.getSource().getServer(), target);
                                    ctx.getSource().sendSuccess(() ->
                                            Component.translatable("message." + MOD_ID + ".reset_self")
                                                    .withStyle(ChatFormatting.GREEN), false);
                                    return 1;
                                })
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> {
                                            ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
                                            resetPlayerLimits(ctx.getSource().getServer(), target);
                                            ctx.getSource().sendSuccess(() ->
                                                    Component.translatable("message." + MOD_ID + ".reset_other",
                                                            target.getDisplayName()).withStyle(ChatFormatting.GREEN), true);
                                            return 1;
                                        })))
                        .then(Commands.literal("reload")
                                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                .executes(ctx -> {
                                    boolean ok = PrankConfig.reload();
                                    if (ok) {
                                        MinecraftServer server = ctx.getSource().getServer();
                                        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                                            syncState(server, player);
                                        }
                                        ctx.getSource().sendSuccess(() ->
                                                Component.translatable("message." + MOD_ID + ".reload_ok")
                                                        .withStyle(ChatFormatting.GREEN), true);
                                        return 1;
                                    }
                                    ctx.getSource().sendFailure(
                                            Component.translatable("message." + MOD_ID + ".reload_fail")
                                                    .withStyle(ChatFormatting.RED));
                                    return 0;
                                }))));
    }

    private void onServerTick(MinecraftServer server) {
        tickPendingSounds(server);

        long day = getCurrentDay(server);
        if (day != lastTrackedDay) {
            boolean rolledOver = lastTrackedDay != Long.MIN_VALUE;
            lastTrackedDay = day;
            if (rolledOver) {
                LOGGER.debug("Overworld day rolled over to {} -> syncing player prank states", day);
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    syncState(server, player);
                }
            }
        }

        tickFoam(server);
    }

    private static long getCurrentDay(MinecraftServer server) {
        return Math.floorDiv(server.overworld().getOverworldClockTime(), 24000L);
    }

    private static int getUsedToday(MinecraftServer server, UUID uuid) {
        long day = getCurrentDay(server);
        DayUsage usage = DAILY_USE.get(uuid);
        return (usage == null || usage.day() != day) ? 0 : usage.count();
    }

    private static int getRemainingCooldownTicks(MinecraftServer server, UUID uuid) {
        long now = server.overworld().getGameTime();
        long readyAt = COOLDOWN_UNTIL.getOrDefault(uuid, 0L);
        return (int) Math.max(0L, readyAt - now);
    }

    private static void syncState(MinecraftServer server, ServerPlayer player) {
        PrankConfig cfg = PrankConfig.get();
        int used = getUsedToday(server, player.getUUID());
        int cd = getRemainingCooldownTicks(server, player.getUUID());
        ServerPlayNetworking.send(player, new PrankPayloads.SyncStatePayload(
                cfg.chargeTicks, cfg.cooldownTicks, cfg.dailyLimit, used, cd));
    }

    private static void resetPlayerLimits(MinecraftServer server, ServerPlayer target) {
        UUID uuid = target.getUUID();
        COOLDOWN_UNTIL.remove(uuid);
        DAILY_USE.remove(uuid);
        syncState(server, target);
        LOGGER.info("Reset prank limits/cooldown for {}", target.getName().getString());
    }

    private static void sendStatusMessage(MinecraftServer server, ServerPlayer player) {
        PrankConfig cfg = PrankConfig.get();
        int used = getUsedToday(server, player.getUUID());
        int cdTicks = getRemainingCooldownTicks(server, player.getUUID());
        String cdStr = cdTicks > 0 ? String.format("%.1fs", cdTicks / 20.0) : "0s";
        if (cfg.dailyLimit > 0) {
            int left = Math.max(0, cfg.dailyLimit - used);
            player.sendSystemMessage(Component.translatable(
                    "message." + MOD_ID + ".status", left, cfg.dailyLimit, cdStr)
                    .withStyle(ChatFormatting.AQUA), true);
        } else {
            player.sendSystemMessage(Component.translatable(
                    "message." + MOD_ID + ".status_unlimited", used, cdStr)
                    .withStyle(ChatFormatting.AQUA), true);
        }
        syncState(server, player);
    }

    private static void handleChargePulse(ServerPlayer player, float rawRatio) {
        ServerLevel level = (ServerLevel) player.level();
        if (rawRatio <= 0.0f) {
            broadcastChargeState(level, player, 0.0f);
            return;
        }
        if (!player.isAlive() || player.isSpectator()) {
            return;
        }

        float clamp = Math.max(0.01f, Math.min(1.0f, rawRatio));
        long now = level.getGameTime();
        UUID uuid = player.getUUID();

        // Server-side 2-tick throttle protects against rapid packet floods while allowing 10 Hz slime steps
        if (now - LAST_PULSE_TICK.getOrDefault(uuid, -999L) < 2L) {
            return;
        }
        LAST_PULSE_TICK.put(uuid, now);

        // High-frequency, high-pitched slime walking sound that speeds up and pitches up with charge
        float pitchJitter = (level.getRandom().nextFloat() - 0.5f) * 0.12f;
        float stepVol = 0.40f + clamp * 0.32f;
        float stepPitch = Math.min(2.0f, 1.55f + clamp * 0.45f + pitchJitter);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.SLIME_BLOCK_STEP, SoundSource.PLAYERS, stepVol, stepPitch);

        // Subtle wet slime accent alternating at medium/high charge
        boolean alt = !STEP_ALT.getOrDefault(uuid, false);
        STEP_ALT.put(uuid, alt);
        if (clamp >= 0.50f && alt) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS,
                    0.18f + clamp * 0.16f, Math.min(2.0f, 1.65f + clamp * 0.35f));
        }

        // Periodic custom fizz layer (gated >= 6 ticks so high-frequency steps stay crisp)
        if (now - LAST_FIZZ_TICK.getOrDefault(uuid, -999L) >= 6L) {
            LAST_FIZZ_TICK.put(uuid, now);
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    FIZZ_SOUND, SoundSource.PLAYERS,
                    0.16f + clamp * 0.16f, 1.05f + clamp * 0.45f);
        }

        // Subtle hand preview foam particles above 35% charge
        if (clamp >= 0.35f) {
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle().normalize();
            Vec3 hand = getHandOrigin(player, eye, look);
            int count = clamp >= 0.78f ? 2 : 1;
            var pType = (clamp >= 0.72f && level.getRandom().nextBoolean())
                    ? ParticleTypes.WHITE_SMOKE
                    : ParticleTypes.SNOWFLAKE;
            level.sendParticles(pType, hand.x, hand.y, hand.z, count,
                    0.06, 0.06, 0.06, 0.015);
        }

        broadcastChargeState(level, player, clamp);
    }

    private static void broadcastChargeState(ServerLevel level, ServerPlayer source, float ratio) {
        PrankPayloads.ChargeStatePayload packet = new PrankPayloads.ChargeStatePayload(source.getId(), ratio);
        for (ServerPlayer other : level.getPlayers(p -> p != source && p.distanceToSqr(source) < 48.0 * 48.0)) {
            ServerPlayNetworking.send(other, packet);
        }
    }

    private void tickFoam(MinecraftServer server) {
        if (FOAM_TICKS.isEmpty() && ENTITY_FOAM.isEmpty()) {
            return;
        }
        int totalFoam = Math.max(1, PrankConfig.get().hitFoamTicks);

        if (!FOAM_TICKS.isEmpty()) {
            Iterator<Map.Entry<UUID, Integer>> it = FOAM_TICKS.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, Integer> entry = it.next();
                ServerPlayer victim = server.getPlayerList().getPlayer(entry.getKey());
                int remaining = entry.getValue() - 1;
                if (victim == null || remaining <= 0 || !victim.isAlive()) {
                    it.remove();
                    continue;
                }
                entry.setValue(remaining);

                Vec3 eye = victim.getEyePosition();
                Vec3 forward = victim.getLookAngle().scale(0.4);
                ServerLevel vLevel = (ServerLevel) victim.level();
                int count = remaining > totalFoam / 2 ? 3 : 1;
                vLevel.sendParticles(ParticleTypes.SNOWFLAKE,
                        eye.x + forward.x, eye.y + forward.y, eye.z + forward.z, count,
                        0.18, 0.18, 0.18, 0.02);
                if (remaining % 4 == 0) {
                    vLevel.sendParticles(ParticleTypes.SPIT,
                            eye.x + forward.x, eye.y + forward.y, eye.z + forward.z, 1,
                            0.16, 0.14, 0.16, 0.02);
                    vLevel.sendParticles(ParticleTypes.WHITE_SMOKE,
                            eye.x + forward.x, eye.y + forward.y, eye.z + forward.z, 1,
                            0.14, 0.14, 0.14, 0.015);
                }
            }
        }

        if (!ENTITY_FOAM.isEmpty()) {
            Iterator<Map.Entry<UUID, FoamEntity>> it = ENTITY_FOAM.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, FoamEntity> entry = it.next();
                FoamEntity fe = entry.getValue();
                Entity entity = fe.level().getEntity(fe.entityId());
                int remaining = fe.remaining() - 1;
                if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isRemoved() || remaining <= 0) {
                    it.remove();
                    continue;
                }
                entry.setValue(new FoamEntity(fe.level(), fe.entityId(), remaining, fe.fleeFrom()));

                Vec3 eye = living.getEyePosition();
                Vec3 center = living.getBoundingBox().getCenter();
                Vec3 foamPos = eye.lerp(center, 0.35);
                int count = remaining > totalFoam / 2 ? 3 : 2;
                fe.level().sendParticles(ParticleTypes.SNOWFLAKE,
                        foamPos.x, foamPos.y, foamPos.z, count,
                        0.22, 0.20, 0.22, 0.025);
                if (remaining % 3 == 0) {
                    fe.level().sendParticles(ParticleTypes.SPIT,
                            foamPos.x, foamPos.y, foamPos.z, 1,
                            0.18, 0.15, 0.18, 0.02);
                    fe.level().sendParticles(ParticleTypes.WHITE_SMOKE,
                            foamPos.x, foamPos.y, foamPos.z, 1,
                            0.16, 0.14, 0.16, 0.015);
                }

                if (living instanceof PathfinderMob pathMob && !(living instanceof Enemy)
                        && remaining == Math.max(1, totalFoam - 22)
                        && pathMob.getNavigation().isDone()) {
                    Vec3 fleePos = DefaultRandomPos.getPosAway(pathMob, 12, 5, fe.fleeFrom());
                    if (fleePos != null) {
                        pathMob.getNavigation().moveTo(fleePos.x, fleePos.y, fleePos.z, 1.55);
                    }
                }
            }
        }
    }

    private static void handleBlast(ServerPlayer attacker, float power, boolean ignoreCooldown) {
        PrankConfig cfg = PrankConfig.get();
        ServerLevel level = (ServerLevel) attacker.level();
        MinecraftServer server = level.getServer();
        long now = server.overworld().getGameTime();

        // Always stop the third-person charging arm immediately on blast attempt
        broadcastChargeState(level, attacker, 0.0f);

        // Reject dead / spectator attackers (matches charge-pulse guard; client may still send BlastPayload)
        if (!attacker.isAlive() || attacker.isSpectator()) {
            return;
        }

        long readyAt = COOLDOWN_UNTIL.getOrDefault(attacker.getUUID(), 0L);
        if (!ignoreCooldown && now < readyAt) {
            attacker.sendSystemMessage(Component.translatable("message." + MOD_ID + ".cooldown")
                    .withStyle(ChatFormatting.GRAY), true);
            syncState(server, attacker);
            return;
        }

        // ---- Daily limit (overworld dayTime; sleeping resets) ----
        long day = getCurrentDay(server);
        int usedToday = getUsedToday(server, attacker.getUUID());
        int left = 0;

        if (cfg.dailyLimit > 0) {
            if (usedToday >= cfg.dailyLimit) {
                punishOveruse(level, attacker, cfg);
                COOLDOWN_UNTIL.put(attacker.getUUID(), now + cfg.cooldownTicks);
                syncState(server, attacker);
                return;
            }
            DAILY_USE.put(attacker.getUUID(), new DayUsage(day, usedToday + 1));
            left = Math.max(0, cfg.dailyLimit - (usedToday + 1));
        } else {
            DAILY_USE.put(attacker.getUUID(), new DayUsage(day, usedToday + 1));
        }

        COOLDOWN_UNTIL.put(attacker.getUUID(), now + cfg.cooldownTicks);

        Vec3 eye = attacker.getEyePosition();
        Vec3 look = attacker.getLookAngle().normalize();
        Vec3 muzzle = getHandOrigin(attacker, eye, look);
        float strength = Math.max(0.2f, Math.min(1.0f, power));

        playBlastBurst(level, muzzle, strength);
        LOGGER.debug("Blast from {} (power {})", attacker.getName().getString(), strength);

        // Collision raycast (ignores grass/flowers/torches, stops at solid blocks)
        Vec3 impact = findBlockImpact(level, attacker, eye, look, cfg.blastRange);
        double effectiveRange = impact != null ? Math.max(0.6, eye.distanceTo(impact)) : cfg.blastRange;
        Vec3 targetTip = eye.add(look.scale(effectiveRange));

        // Spray white particles from the hand muzzle converging toward the crosshair ray
        int particles = cfg.burstParticles;
        for (int i = 0; i < particles; i++) {
            double t = particles <= 1 ? 0.5 : i / (double) (particles - 1);
            Vec3 base = muzzle.lerp(targetTip, 0.08 + t * 0.92);
            double dist = effectiveRange * t;
            double spread = 0.16 + dist * 0.10;
            double px = base.x + (level.getRandom().nextDouble() - 0.5) * spread;
            double py = base.y + (level.getRandom().nextDouble() - 0.5) * spread * 0.85;
            double pz = base.z + (level.getRandom().nextDouble() - 0.5) * spread;

            var particle = ParticleTypes.SNOWFLAKE;
            if (i % 7 == 3) {
                particle = ParticleTypes.WHITE_SMOKE;
            } else if (i % 11 == 5) {
                particle = ParticleTypes.POOF;
            }
            level.sendParticles(particle, px, py, pz, 1,
                    look.x * 0.18, look.y * 0.12 + 0.02, look.z * 0.18, 0.05);
        }

        // Denser foam puff near the muzzle
        Vec3 puffPos = muzzle.lerp(targetTip, Math.min(0.35, 0.9 / effectiveRange));
        level.sendParticles(ParticleTypes.CLOUD,
                puffPos.x, puffPos.y, puffPos.z,
                10, 0.28, 0.25, 0.28, 0.03);

        // Hit a solid block -> splash + lingering ground dragon's-breath style foam cloud
        if (impact != null) {
            level.sendParticles(ParticleTypes.SPLASH, impact.x, impact.y, impact.z, 14, 0.45, 0.25, 0.45, 0.08);
            level.sendParticles(ParticleTypes.POOF, impact.x, impact.y, impact.z, 8, 0.35, 0.25, 0.35, 0.02);
            if (cfg.cloudDurationTicks > 0) {
                spawnFoamCloud(level, attacker, impact, cfg);
            }
        }

        // Cone hit detection (players + animals/mobs) with line-of-sight clip (cannot hit through walls)
        double rangeSq = cfg.blastRange * cfg.blastRange;
        List<ServerPlayer> playerHits = new ArrayList<>();
        for (ServerPlayer victim : level.getPlayers(p ->
                p != attacker && p.isAlive() && !p.isSpectator() && p.distanceToSqr(attacker) <= rangeSq)) {
            Vec3 victimEye = victim.getEyePosition();
            Vec3 toVictim = victimEye.subtract(eye);
            double lenSq = toVictim.lengthSqr();
            if (lenSq < 1e-4) {
                continue;
            }
            double alignment = look.dot(toVictim.scale(1.0 / Math.sqrt(lenSq)));
            if (alignment < cfg.coneCos) {
                continue;
            }
            if (!hasClearLineOfSight(level, eye, victimEye, attacker)) {
                continue;
            }
            playerHits.add(victim);
        }

        List<LivingEntity> mobHits = new ArrayList<>();
        for (LivingEntity target : level.getEntitiesOfClass(
                LivingEntity.class,
                attacker.getBoundingBox().inflate(cfg.blastRange),
                e -> e != attacker && !(e instanceof ServerPlayer) && !(e instanceof ArmorStand)
                        && e.isAlive() && !e.isSpectator() && e.distanceToSqr(attacker) <= rangeSq)) {
            Vec3 tEye = target.getEyePosition();
            Vec3 tCenter = target.getBoundingBox().getCenter();
            double alignEye = coneAlignment(eye, look, tEye);
            double alignCenter = coneAlignment(eye, look, tCenter);
            if (Math.max(alignEye, alignCenter) < cfg.coneCos) {
                continue;
            }
            // Prefer any in-cone aim point with clear LOS (eye or body), not only the best-aligned one
            boolean clearLos = (alignEye >= cfg.coneCos && hasClearLineOfSight(level, eye, tEye, attacker))
                    || (alignCenter >= cfg.coneCos && hasClearLineOfSight(level, eye, tCenter, attacker));
            if (!clearLos) {
                continue;
            }
            mobHits.add(target);
        }

        int audioCount = 0;
        for (ServerPlayer victim : playerHits) {
            applyHit(level, attacker, victim, cfg, audioCount++ < 3);
        }
        for (LivingEntity mob : mobHits) {
            applyMobHit(level, attacker, mob, cfg, audioCount++ < 3);
        }

        int totalHits = playerHits.size() + mobHits.size();
        // Single merged Action Bar feedback (avoids remaining count being overwritten on the same tick)
        if (totalHits == 0) {
            Component msg = cfg.dailyLimit > 0
                    ? Component.translatable("message." + MOD_ID + ".miss_rem", left)
                    : Component.translatable("message." + MOD_ID + ".miss");
            attacker.sendSystemMessage(msg.copy().withStyle(ChatFormatting.GRAY), true);
        } else if (totalHits == 1) {
            LivingEntity first = !playerHits.isEmpty() ? playerHits.getFirst() : mobHits.getFirst();
            Component msg = cfg.dailyLimit > 0
                    ? Component.translatable("message." + MOD_ID + ".hit_target_rem", first.getDisplayName(), left)
                    : Component.translatable("message." + MOD_ID + ".hit_target", first.getDisplayName());
            attacker.sendSystemMessage(msg.copy().withStyle(ChatFormatting.WHITE), true);
        } else {
            Component msg = cfg.dailyLimit > 0
                    ? Component.translatable("message." + MOD_ID + ".hit_multi_rem", totalHits, left)
                    : Component.translatable("message." + MOD_ID + ".hit_multi", totalHits);
            attacker.sendSystemMessage(msg.copy().withStyle(ChatFormatting.WHITE), true);
        }

        syncState(server, attacker);
    }

    private static double coneAlignment(Vec3 origin, Vec3 look, Vec3 target) {
        Vec3 delta = target.subtract(origin);
        double lenSq = delta.lengthSqr();
        if (lenSq < 1e-4) {
            return 1.0;
        }
        return look.dot(delta.scale(1.0 / Math.sqrt(lenSq)));
    }

    private static boolean hasClearLineOfSight(ServerLevel level, Vec3 from, Vec3 to, Entity attacker) {
        BlockHitResult los = level.clip(new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, attacker));
        return los.getType() != HitResult.Type.BLOCK;
    }

    /**
     * Multi-stage comical pressurized blast audio:
     * t=0: crisp cork pop + pressurized spray + wet slime burst
     * t=2: frothy spray follow-through + sticky slap
     * t=4: bubbly foam sputter tail
     */
    private static void playBlastBurst(ServerLevel level, Vec3 at, float strength) {
        float jitter = level.getRandom().nextFloat() * 0.10f;
        level.playSound(null, at.x, at.y, at.z, SPRAY_SOUND, SoundSource.PLAYERS,
                1.15f + strength * 0.25f, 0.96f + jitter);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS,
                0.72f, 1.32f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.LLAMA_SPIT, SoundSource.PLAYERS,
                0.85f, 1.18f);

        PENDING_SOUNDS.add(new PendingSound(level, at, SoundEvents.GENERIC_SPLASH, 0.50f, 1.48f, 2));
        PENDING_SOUNDS.add(new PendingSound(level, at, SoundEvents.SLIME_BLOCK_STEP, 0.55f, 1.15f, 2));
        PENDING_SOUNDS.add(new PendingSound(level, at, SoundEvents.SLIME_SQUISH_SMALL, 0.42f, 0.85f, 4));
        PENDING_SOUNDS.add(new PendingSound(level, at, SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 0.55f, 1.25f, 4));
    }

    /**
     * Over-the-top hit sound: the wet splat sits underneath, then 6 randomly pitched slime sounds
     * spread over 0~9 ticks, so it sounds like something sticky just exploded over the target.
     */
    private static void playSquishBurst(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, SPLAT_SOUND, SoundSource.PLAYERS, 1.1f, 1.0f);

        SoundEvent[] pool = {
                SoundEvents.SLIME_SQUISH,
                SoundEvents.SLIME_SQUISH_SMALL,
                SoundEvents.SLIME_ATTACK,
                SoundEvents.SLIME_JUMP_SMALL,
                SoundEvents.SLIME_HURT_SMALL,
                SoundEvents.SLIME_SQUISH
        };
        int[] delays = {0, 1, 2, 4, 6, 9};
        float[] pitches = {0.55f, 1.25f, 0.72f, 1.55f, 0.90f, 1.35f};

        for (int i = 0; i < pool.length; i++) {
            PENDING_SOUNDS.add(new PendingSound(level, at, pool[i],
                    0.55f + level.getRandom().nextFloat() * 0.35f, pitches[i], delays[i]));
        }
        LOGGER.debug("Squish burst: {} layers at ({}, {}, {})", pool.length,
                String.format("%.1f", at.x), String.format("%.1f", at.y), String.format("%.1f", at.z));
    }

    /** Plays any pending delayed sounds. */
    private static void tickPendingSounds(MinecraftServer server) {
        if (PENDING_SOUNDS.isEmpty()) {
            return;
        }
        ListIterator<PendingSound> it = PENDING_SOUNDS.listIterator();
        while (it.hasNext()) {
            PendingSound p = it.next();
            if (p.ticks() > 0) {
                it.set(new PendingSound(p.level(), p.pos(), p.sound(), p.volume(), p.pitch(), p.ticks() - 1));
                continue;
            }
            p.level().playSound(null, p.pos().x, p.pos().y, p.pos().z,
                    p.sound(), SoundSource.PLAYERS, p.volume(), p.pitch());
            it.remove();
        }
    }

    /** Fired more often than the daily limit: big red title + failure sound + configured damage. */
    private static void punishOveruse(ServerLevel level, ServerPlayer player, PrankConfig cfg) {
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ITEM_BREAK.value(), SoundSource.PLAYERS, 0.85f, 0.80f);
        player.connection.send(new ClientboundSetTitlesAnimationPacket(5, 45, 12));
        player.connection.send(new ClientboundSetTitleTextPacket(
                Component.translatable("message." + MOD_ID + ".overuse_title").withStyle(ChatFormatting.RED)));
        Component subtitle = cfg.overuseDamage > 0.0f
                ? Component.translatable("message." + MOD_ID + ".overuse_sub",
                        cfg.dailyLimit, formatHearts(cfg.overuseDamage))
                : Component.translatable("message." + MOD_ID + ".overuse_sub_nodmg", cfg.dailyLimit);
        player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
        if (cfg.overuseDamage > 0.0f) {
            player.hurtServer(level, level.damageSources().generic(), cfg.overuseDamage);
        }
        LOGGER.debug("Daily prank limit reached for {} (damage={})", player.getName().getString(), cfg.overuseDamage);
    }

    /** Formats damage points as hearts (2.0 damage = 1 heart) for overuse subtitles. */
    private static String formatHearts(float damage) {
        float hearts = damage / 2.0f;
        if (Math.abs(hearts - Math.rint(hearts)) < 1e-4f) {
            return Integer.toString(Math.round(hearts));
        }
        return String.format(Locale.ROOT, "%.1f", hearts);
    }

    /** Computes a muzzle point slightly offset to the player's main hand so particles don't blind the center crosshair. */
    private static Vec3 getHandOrigin(ServerPlayer player, Vec3 eye, Vec3 look) {
        Vec3 right = look.cross(new Vec3(0.0, 1.0, 0.0));
        if (right.lengthSqr() < 1e-4) {
            right = new Vec3(1.0, 0.0, 0.0);
        } else {
            right = right.normalize();
        }
        double side = player.getMainArm() == HumanoidArm.LEFT ? -1.0 : 1.0;
        return eye.add(right.scale(0.28 * side))
                .add(0.0, -0.22, 0.0)
                .add(look.scale(0.35));
    }

    /** Raycasts along the look vector using block colliders; returns stepped-back impact point or null. */
    private static Vec3 findBlockImpact(ServerLevel level, ServerPlayer attacker, Vec3 eye, Vec3 look, double range) {
        Vec3 end = eye.add(look.scale(range));
        BlockHitResult hit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, attacker));
        if (hit.getType() == HitResult.Type.BLOCK) {
            return hit.getLocation().subtract(look.scale(0.20));
        }
        return null;
    }

    /** White foam cloud: lingers like dragon's breath, shrinks away, and makes you queasy inside it. */
    private static void spawnFoamCloud(ServerLevel level, ServerPlayer attacker, Vec3 at, PrankConfig cfg) {
        AreaEffectCloud cloud = new AreaEffectCloud(level, at.x, at.y, at.z);
        cloud.setOwner(attacker);
        cloud.setRadius(cfg.cloudRadius);
        cloud.setDuration(cfg.cloudDurationTicks);
        cloud.setWaitTime(0);
        cloud.setRadiusPerTick(-cfg.cloudRadius / Math.max(1, cfg.cloudDurationTicks));
        cloud.setRadiusOnUse(-0.1f);
        cloud.setCustomParticle(ParticleTypes.SNOWFLAKE);
        cloud.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 60, 0, false, true, true));
        cloud.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 0, false, true, true));
        level.addFreshEntity(cloud);
        LOGGER.debug("Foam cloud spawned at ({}, {}, {}) for {} ticks",
                String.format("%.1f", at.x), String.format("%.1f", at.y), String.format("%.1f", at.z),
                cfg.cloudDurationTicks);
    }

    private static void applyHit(ServerLevel level, ServerPlayer attacker, ServerPlayer victim, PrankConfig cfg, boolean playAudio) {
        if (cfg.hitNauseaTicks > 0) {
            victim.addEffect(new MobEffectInstance(MobEffects.NAUSEA, cfg.hitNauseaTicks, cfg.hitNauseaAmplifier, false, true, true));
        }
        if (cfg.hitSlownessTicks > 0) {
            victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, cfg.hitSlownessTicks, 0, false, true, true));
        }
        if (cfg.hitFoamTicks > 0) {
            FOAM_TICKS.merge(victim.getUUID(), cfg.hitFoamTicks, Math::max);
        }

        // Visible gross white splash burst around victim's head for all onlookers
        Vec3 vEye = victim.getEyePosition();
        level.sendParticles(ParticleTypes.SPIT, vEye.x, vEye.y, vEye.z, 8, 0.30, 0.20, 0.30, 0.06);
        level.sendParticles(ParticleTypes.SPLASH, vEye.x, vEye.y, vEye.z, 12, 0.32, 0.20, 0.32, 0.08);
        level.sendParticles(ParticleTypes.SNOWFLAKE, vEye.x, vEye.y, vEye.z, 14, 0.35, 0.25, 0.35, 0.05);
        level.sendParticles(ParticleTypes.WHITE_SMOKE, vEye.x, vEye.y, vEye.z, 6, 0.24, 0.18, 0.24, 0.02);
        level.sendParticles(ParticleTypes.CLOUD, vEye.x, vEye.y, vEye.z, 6, 0.22, 0.16, 0.22, 0.02);

        if (playAudio) {
            playSquishBurst(level, new Vec3(victim.getX(), victim.getY() + 1.2, victim.getZ()));
        }

        ServerPlayNetworking.send(victim, new PrankPayloads.HitPayload(cfg.hitBlurTicks, cfg.hitBlurOpacity));

        victim.sendSystemMessage(Component.translatable("message." + MOD_ID + ".got_hit", attacker.getDisplayName())
                .withStyle(ChatFormatting.WHITE), true);
    }

    private static void applyMobHit(ServerLevel level, ServerPlayer attacker, LivingEntity target, PrankConfig cfg, boolean playAudio) {
        if (cfg.mobHitDamage > 0.0f) {
            target.hurtServer(level, level.damageSources().playerAttack(attacker), cfg.mobHitDamage);
        }

        Vec3 tEye = target.getEyePosition();
        Vec3 tBurst = tEye.lerp(target.getBoundingBox().getCenter(), 0.35);
        level.sendParticles(ParticleTypes.SPIT, tBurst.x, tBurst.y, tBurst.z, 10, 0.32, 0.22, 0.32, 0.06);
        level.sendParticles(ParticleTypes.SNOWFLAKE, tBurst.x, tBurst.y, tBurst.z, 18, 0.38, 0.26, 0.38, 0.05);
        level.sendParticles(ParticleTypes.WHITE_SMOKE, tBurst.x, tBurst.y, tBurst.z, 8, 0.28, 0.20, 0.28, 0.03);
        level.sendParticles(ParticleTypes.CLOUD, tBurst.x, tBurst.y, tBurst.z, 6, 0.24, 0.16, 0.24, 0.02);
        level.sendParticles(ParticleTypes.SPLASH, tBurst.x, tBurst.y, tBurst.z, 12, 0.34, 0.20, 0.34, 0.08);

        if (playAudio) {
            playSquishBurst(level, tEye);
        }

        if (!target.isAlive()) {
            return;
        }

        if (cfg.hitNauseaTicks > 0) {
            target.addEffect(new MobEffectInstance(MobEffects.NAUSEA, cfg.hitNauseaTicks, cfg.hitNauseaAmplifier, false, true, true));
        }
        if (cfg.hitSlownessTicks > 0) {
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, cfg.hitSlownessTicks, 0, false, true, true));
        }
        if (cfg.hitFoamTicks > 0) {
            ENTITY_FOAM.put(target.getUUID(), new FoamEntity(level, target.getId(), cfg.hitFoamTicks, attacker.position()));
        }

        Vec3 away = target.position().subtract(attacker.position());
        Vec3 horiz = new Vec3(away.x, 0.0, away.z);
        if (horiz.lengthSqr() > 1e-4) {
            horiz = horiz.normalize();
            target.push(horiz.x * 0.30, 0.14, horiz.z * 0.30);
        }

        if (target instanceof PathfinderMob pathMob && !(target instanceof Enemy)) {
            Vec3 fleePos = DefaultRandomPos.getPosAway(pathMob, 14, 6, attacker.position());
            if (fleePos != null) {
                pathMob.getNavigation().moveTo(fleePos.x, fleePos.y, fleePos.z, 1.65);
            }
        }
    }

    /** /thth demo: applies the full "got hit" effects to yourself (including the foam overlay), even in single player. */
    private static void demoOnSelf(ServerLevel level, ServerPlayer player) {
        PrankConfig cfg = PrankConfig.get();
        if (cfg.hitFoamTicks > 0) {
            FOAM_TICKS.merge(player.getUUID(), cfg.hitFoamTicks, Math::max);
        }
        if (cfg.hitNauseaTicks > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, cfg.hitNauseaTicks, cfg.hitNauseaAmplifier, false, true, true));
        }
        if (cfg.hitSlownessTicks > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, cfg.hitSlownessTicks, 0, false, true, true));
        }
        Vec3 vEye = player.getEyePosition();
        level.sendParticles(ParticleTypes.SPIT, vEye.x, vEye.y, vEye.z, 8, 0.28, 0.18, 0.28, 0.05);
        level.sendParticles(ParticleTypes.SPLASH, vEye.x, vEye.y, vEye.z, 10, 0.30, 0.20, 0.30, 0.08);
        level.sendParticles(ParticleTypes.WHITE_SMOKE, vEye.x, vEye.y, vEye.z, 6, 0.22, 0.16, 0.22, 0.02);
        ServerPlayNetworking.send(player, new PrankPayloads.HitPayload(cfg.hitBlurTicks, cfg.hitBlurOpacity));
        playSquishBurst(level, new Vec3(player.getX(), player.getY() + 1.2, player.getZ()));
        player.sendSystemMessage(Component.translatable("message." + MOD_ID + ".demo").withStyle(ChatFormatting.GRAY), true);
    }

    /** Small id helper used by other classes. */
    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
