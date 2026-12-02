package com.leowong0910.toohardtohandle;

import com.leowong0910.toohardtohandle.network.PrankPayloads;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.UUID;

/**
 * Too Hard To Handle - a multiplayer prank mod.
 *
 * Flow: the client holds a key to charge -> sends BlastPayload when full -> the server fires a cone of white particles
 * -> anyone hit gets a white overlay (client HUD) + foam particles on their face (server) + nausea / slowness.
 */
public class TooHardToHandle implements ModInitializer {
    public static final String MOD_ID = "toohardtohandle";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // ==================== Gameplay tuning (change these numbers to taste) ====================
    /** Ticks of holding needed for a full charge (20 ticks = 1 second). */
    public static final int CHARGE_TICKS = 40;
    /** Cooldown ticks after a blast. */
    public static final int COOLDOWN_TICKS = 60;
    /** Range in blocks. */
    public static final double BLAST_RANGE = 6.5;
    /** Cosine of the cone half-angle: 0.90 ~ 25 degrees, higher = more accurate. */
    public static final double CONE_COS = 0.90;
    /** Number of white particles in the burst. */
    public static final int BURST_PARTICLES = 60;
    /** Ticks the victim's screen stays white. */
    public static final int HIT_BLUR_TICKS = 100;
    /** Maximum opacity of the white overlay. */
    public static final float HIT_BLUR_OPACITY = 0.92f;
    /** Nausea duration in ticks and amplifier (1 = Nausea II). */
    public static final int HIT_NAUSEA_TICKS = 140;
    public static final int HIT_NAUSEA_AMPLIFIER = 1;
    /** Slowness duration in ticks (amplifier 0). */
    public static final int HIT_SLOWNESS_TICKS = 70;
    /** Foam cloud left on the ground: duration in ticks (20 = 1 second). */
    public static final int CLOUD_DURATION_TICKS = 60;
    /** Foam cloud radius in blocks. */
    public static final float CLOUD_RADIUS = 2.2f;
    /** Third person: forward pitch of the right arm while charging (0 = hanging down, -1.57 = horizontal). */
    public static final float THIRD_PERSON_ARM_XROT = -0.40f;
    /** Third person: how far the arm is pulled towards the body centre line (negative = inwards for the right arm). */
    public static final float THIRD_PERSON_ARM_ZROT = -0.22f;
    /** Base amount the hand sinks while charging (larger = hand closer to the bottom of the screen). */
    public static final float HAND_DROP_BASE = 0.40f;
    /** Extra sink at full charge. */
    public static final float HAND_DROP_EXTRA = 0.28f;
    /** Ticks the foam particles keep spawning on the victim's face. */
    public static final int HIT_FOAM_TICKS = 80;

    // ==================== Sounds (custom .ogg files in assets/toohardtohandle/sounds) ====================
    public static final Identifier FIZZ_ID = id("charge_fizz");
    public static final Identifier SPRAY_ID = id("spray_burst");
    public static final Identifier SPLAT_ID = id("splat_hit");
    public static final Identifier READY_ID = id("ready_chime");

    public static final SoundEvent FIZZ_SOUND = SoundEvent.createVariableRangeEvent(FIZZ_ID);
    public static final SoundEvent SPRAY_SOUND = SoundEvent.createVariableRangeEvent(SPRAY_ID);
    public static final SoundEvent SPLAT_SOUND = SoundEvent.createVariableRangeEvent(SPLAT_ID);
    public static final SoundEvent READY_SOUND = SoundEvent.createVariableRangeEvent(READY_ID);

    /** Maximum number of pranks per in-game day. */
    public static final int DAILY_LIMIT = 3;

    /** Delayed sounds (used for the rapid-fire squish chain). */
    private record PendingSound(ServerLevel level, Vec3 pos, SoundEvent sound, float volume, float pitch, int ticks) {}

    private static final List<PendingSound> PENDING_SOUNDS = new ArrayList<>();

    /** Cooldown expiry (world time). */
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();
    /** How many times each player has pranked today (in-game day = 24000 ticks). */
    private record DayUsage(long day, int count) {}

    private static final Map<UUID, DayUsage> DAILY_USE = new HashMap<>();

    /** Victim -> remaining face-foam ticks. */
    private static final Map<UUID, Integer> FOAM_TICKS = new HashMap<>();

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.SOUND_EVENT, FIZZ_ID, FIZZ_SOUND);
        Registry.register(BuiltInRegistries.SOUND_EVENT, SPRAY_ID, SPRAY_SOUND);
        Registry.register(BuiltInRegistries.SOUND_EVENT, SPLAT_ID, SPLAT_SOUND);
        Registry.register(BuiltInRegistries.SOUND_EVENT, READY_ID, READY_SOUND);

        PayloadTypeRegistry.serverboundPlay().register(PrankPayloads.ChargePulsePayload.TYPE, PrankPayloads.ChargePulsePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PrankPayloads.BlastPayload.TYPE, PrankPayloads.BlastPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PrankPayloads.HitPayload.TYPE, PrankPayloads.HitPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(PrankPayloads.ChargeStatePayload.TYPE, PrankPayloads.ChargeStatePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(PrankPayloads.ChargePulsePayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> {
                float clamp = Math.max(0.0f, Math.min(1.0f, payload.ratio()));
                // Charge sound is slime-based and high pitched (two sounds alternate, like squeezing something sticky)
                SoundEvent squish = (player.tickCount % 10 < 5)
                        ? SoundEvents.SLIME_SQUISH_SMALL
                        : SoundEvents.SLIME_JUMP_SMALL;
                player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                        squish, SoundSource.PLAYERS,
                        0.30f + clamp * 0.25f,        // volume: louder as the charge builds
                        1.45f + clamp * 0.50f);       // pitch: 1.45 -> 1.95 (high)

                // Tell nearby clients that this player is charging, so their third-person arm drops too
                // Send it to ourselves as well, so our own arm drops in F5
                for (ServerPlayer other : player.level().getPlayers(p -> p.distanceToSqr(player) < 48.0 * 48.0)) {
                    ServerPlayNetworking.send(other, new PrankPayloads.ChargeStatePayload(player.getId(), clamp));
                }
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(PrankPayloads.BlastPayload.TYPE, (payload, context) -> {
            ServerPlayer attacker = context.player();
            context.server().execute(() -> handleBlast(attacker, payload.power(), false));
        });

        // /thth demo - prank yourself once; handy for testing the overlay and debuffs in single player
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("thth")
                        .then(Commands.literal("stress")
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
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    handleBlast(player, 1.0f, true);
                                    return 1;
                                }))
                        .then(Commands.literal("demo")
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    demoOnSelf((ServerLevel) player.level(), player);
                                    return 1;
                                }))));

        // Face particles: for HIT_FOAM_TICKS ticks spawn white particles in front of the victim's head (everyone sees them)
        ServerTickEvents.END_SERVER_TICK.register(this::tickFoam);

        LOGGER.info("Too Hard To Handle loaded (charge={}t, range={} blocks)", CHARGE_TICKS, BLAST_RANGE);
    }

    private void tickFoam(MinecraftServer server) {
        tickPendingSounds(server);
        if (FOAM_TICKS.isEmpty()) {
            return;
        }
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
            // Thinner towards the end
            int count = remaining > HIT_FOAM_TICKS / 2 ? 3 : 1;
            ((ServerLevel) victim.level()).sendParticles(ParticleTypes.SNOWFLAKE,
                    eye.x + forward.x, eye.y + forward.y, eye.z + forward.z, count,
                    0.18, 0.18, 0.18, 0.02);
        }
    }

    private static void handleBlast(ServerPlayer attacker, float power, boolean ignoreCooldown) {
        ServerLevel level = (ServerLevel) attacker.level();
        long now = level.getGameTime();

        long readyAt = COOLDOWN_UNTIL.getOrDefault(attacker.getUUID(), 0L);
        if (!ignoreCooldown && now < readyAt) {
            attacker.sendSystemMessage(Component.translatable("message." + MOD_ID + ".cooldown")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        // ---- Daily limit: at most 3 pranks per day; the 4th one is refused and hurts ----
        long day = now / 24000L;
        DayUsage usage = DAILY_USE.get(attacker.getUUID());
        int usedToday = (usage == null || usage.day() != day) ? 0 : usage.count();

        if (usedToday >= DAILY_LIMIT) {
            punishOveruse(level, attacker);
            COOLDOWN_UNTIL.put(attacker.getUUID(), now + COOLDOWN_TICKS);
            return;
        }
        DAILY_USE.put(attacker.getUUID(), new DayUsage(day, usedToday + 1));

        COOLDOWN_UNTIL.put(attacker.getUUID(), now + COOLDOWN_TICKS);

        int left = DAILY_LIMIT - (usedToday + 1);
        attacker.sendSystemMessage(Component.translatable("message." + MOD_ID + ".remaining", left)
                .withStyle(ChatFormatting.GRAY), true);

        Vec3 eye = attacker.getEyePosition();
        Vec3 look = attacker.getLookAngle().normalize();
        float strength = Math.max(0.2f, Math.min(1.0f, power));

        level.playSound(null, eye.x, eye.y, eye.z, SPRAY_SOUND, SoundSource.PLAYERS,
                1.2f + strength * 0.5f, 0.85f + strength * 0.35f);
        // The bright "pop" layered on top, to give the blast some punch
        level.playSound(null, eye.x, eye.y, eye.z, READY_SOUND, SoundSource.PLAYERS, 0.45f, 1.55f);
        LOGGER.info("Blast from {} (power {})", attacker.getName().getString(), strength);

        // Spray white particles along the look direction
        for (int i = 0; i < BURST_PARTICLES; i++) {
            double t = i / (double) BURST_PARTICLES;
            double dist = 0.5 + t * BLAST_RANGE * 0.9;
            double spread = 0.30 * (0.4 + dist * 0.35);
            double px = eye.x + look.x * dist + (level.getRandom().nextDouble() - 0.5) * spread;
            double py = eye.y + look.y * dist + (level.getRandom().nextDouble() - 0.5) * spread * 0.8 - 0.08;
            double pz = eye.z + look.z * dist + (level.getRandom().nextDouble() - 0.5) * spread;

            // Mostly white snowflakes, occasionally white smoke / poof, so it does not look like one texture flying
            var particle = ParticleTypes.SNOWFLAKE;
            if (i % 7 == 3) {
                particle = ParticleTypes.WHITE_SMOKE;
            } else if (i % 11 == 5) {
                particle = ParticleTypes.POOF;
            }
            level.sendParticles(particle, px, py, pz, 1,
                    look.x * 0.18, look.y * 0.12 + 0.02, look.z * 0.18, 0.05);
        }
        // A denser puff near the muzzle, for that "blob of white" look
        level.sendParticles(ParticleTypes.CLOUD,
                eye.x + look.x * 1.2, eye.y + look.y * 1.2, eye.z + look.z * 1.2,
                12, 0.35, 0.35, 0.35, 0.03);

        // Hit the ground / a block -> leave a dragon-breath-like foam cloud (1-3 seconds)
        Vec3 impact = findBlockImpact(level, eye, look);
        if (impact != null) {
            // Splash feel when it hits a wall
            level.sendParticles(ParticleTypes.SPLASH, impact.x, impact.y, impact.z, 14, 0.45, 0.25, 0.45, 0.08);
            level.sendParticles(ParticleTypes.POOF, impact.x, impact.y, impact.z, 8, 0.35, 0.25, 0.35, 0.02);
            spawnFoamCloud(level, attacker, impact);
        }

        // Cone hit detection
        double rangeSq = BLAST_RANGE * BLAST_RANGE;
        List<ServerPlayer> hits = new ArrayList<>();
        for (ServerPlayer victim : level.getPlayers(p ->
                p != attacker && p.isAlive() && !p.isSpectator() && p.distanceToSqr(attacker) <= rangeSq)) {
            Vec3 toVictim = victim.getEyePosition().subtract(eye);
            if (toVictim.lengthSqr() < 0.01) {
                continue;
            }
            double alignment = look.dot(toVictim.normalize());
            if (alignment >= CONE_COS) {
                hits.add(victim);
            }
        }

        for (ServerPlayer victim : hits) {
            applyHit(level, attacker, victim, strength);
        }

        if (hits.isEmpty()) {
            attacker.sendSystemMessage(Component.translatable("message." + MOD_ID + ".miss")
                    .withStyle(ChatFormatting.GRAY), true);
        }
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
        LOGGER.info("Squish burst: {} layers at ({}, {}, {})", pool.length,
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

    /** Fired more often than the daily limit: big red title + half a heart of damage. */
    private static void punishOveruse(ServerLevel level, ServerPlayer player) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(5, 45, 12));
        player.connection.send(new ClientboundSetTitleTextPacket(
                Component.translatable("message." + MOD_ID + ".overuse_title").withStyle(ChatFormatting.RED)));
        player.connection.send(new ClientboundSetSubtitleTextPacket(
                Component.translatable("message." + MOD_ID + ".overuse_sub", DAILY_LIMIT)));
        player.hurtServer(level, level.damageSources().generic(), 1.0f);   // 1 HP = half a heart
        LOGGER.info("Daily prank limit reached for {} -> -0.5 heart", player.getName().getString());
    }

    /** Walks along the look vector and returns the first block it hits; null if it hits nothing. */
    private static Vec3 findBlockImpact(ServerLevel level, Vec3 eye, Vec3 look) {
        for (double d = 0.5; d <= BLAST_RANGE; d += 0.4) {
            Vec3 point = eye.add(look.scale(d));
            BlockPos pos = BlockPos.containing(point);
            if (!level.getBlockState(pos).isAir()) {
                return point.subtract(look.scale(0.35));   // step back a little so it sits just outside the surface
            }
        }
        return null;
    }

    /** White foam cloud: lingers like dragon's breath, shrinks away, and makes you queasy inside it. */
    private static void spawnFoamCloud(ServerLevel level, ServerPlayer attacker, Vec3 at) {
        AreaEffectCloud cloud = new AreaEffectCloud(level, at.x, at.y, at.z);
        cloud.setOwner(attacker);
        cloud.setRadius(CLOUD_RADIUS);
        cloud.setDuration(CLOUD_DURATION_TICKS);
        cloud.setWaitTime(0);
        cloud.setRadiusPerTick(-CLOUD_RADIUS / CLOUD_DURATION_TICKS);
        cloud.setRadiusOnUse(-0.1f);
        cloud.setCustomParticle(ParticleTypes.SNOWFLAKE);
        cloud.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 60, 0, false, true, true));
        level.addFreshEntity(cloud);
        LOGGER.info("Foam cloud spawned at ({}, {}, {}) for {} ticks",
                String.format("%.1f", at.x), String.format("%.1f", at.y), String.format("%.1f", at.z),
                CLOUD_DURATION_TICKS);
    }

    private static void applyHit(ServerLevel level, ServerPlayer attacker, ServerPlayer victim, float strength) {
        victim.addEffect(new MobEffectInstance(MobEffects.NAUSEA, HIT_NAUSEA_TICKS, HIT_NAUSEA_AMPLIFIER, false, true, true));
        victim.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, HIT_SLOWNESS_TICKS, 0, false, true, true));

        FOAM_TICKS.merge(victim.getUUID(), HIT_FOAM_TICKS, Math::max);

        playSquishBurst(level, new Vec3(victim.getX(), victim.getY() + 1.2, victim.getZ()));

        ServerPlayNetworking.send(victim, new PrankPayloads.HitPayload(HIT_BLUR_TICKS, HIT_BLUR_OPACITY));

        attacker.sendSystemMessage(Component.translatable("message." + MOD_ID + ".hit_target", victim.getDisplayName())
                .withStyle(ChatFormatting.WHITE), true);
        victim.sendSystemMessage(Component.translatable("message." + MOD_ID + ".got_hit", attacker.getDisplayName())
                .withStyle(ChatFormatting.WHITE), true);
    }

    /** /thth demo: applies the full "got hit" effects to yourself (including the white overlay), even in single player. */
    private static void demoOnSelf(ServerLevel level, ServerPlayer player) {
        FOAM_TICKS.merge(player.getUUID(), HIT_FOAM_TICKS, Math::max);
        player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, HIT_NAUSEA_TICKS, HIT_NAUSEA_AMPLIFIER, false, true, true));
        ServerPlayNetworking.send(player, new PrankPayloads.HitPayload(HIT_BLUR_TICKS, HIT_BLUR_OPACITY));
        playSquishBurst(level, new Vec3(player.getX(), player.getY() + 1.2, player.getZ()));
        player.sendSystemMessage(Component.translatable("message." + MOD_ID + ".demo").withStyle(ChatFormatting.GRAY), true);
    }

    /** Small id helper used by other classes. */
    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
