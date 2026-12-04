package com.leowong0910.toohardtohandle.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.leowong0910.toohardtohandle.TooHardToHandle;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * JSON configuration stored at {@code config/toohardtohandle.json}.
 * Uses Minecraft's bundled Gson with zero extra mod dependencies.
 */
public final class PrankConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE_NAME = "toohardtohandle.json";

    private static volatile PrankConfig instance = new PrankConfig();

    // ---- Gameplay & limits ----
    public int chargeTicks = 40;
    public int cooldownTicks = 60;
    public int dailyLimit = 3;
    public float overuseDamage = 1.0f;

    // ---- Range & particles ----
    public double blastRange = 6.5;
    public double coneCos = 0.90;
    public int burstParticles = 60;

    // ---- Hit effects ----
    public int hitBlurTicks = 100;
    public float hitBlurOpacity = 0.92f;
    public int hitNauseaTicks = 140;
    public int hitNauseaAmplifier = 1;
    public int hitSlownessTicks = 70;
    public int hitFoamTicks = 80;
    public float mobHitDamage = 1.0f;

    // ---- Ground foam cloud ----
    public int cloudDurationTicks = 60;
    public float cloudRadius = 2.2f;

    // ---- Hand pose & HUD ----
    public float handDropBase = 0.38f;
    public float handDropExtra = 0.26f;
    public float thirdPersonArmXRot = -0.40f;
    public float thirdPersonArmZRot = -0.22f;
    public boolean hudBelowCrosshair = true;

    public static PrankConfig get() {
        return instance;
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    /** Loads config on startup, writing defaults if the file does not exist yet. */
    public static void load() {
        Path path = configPath();
        if (!Files.exists(path)) {
            PrankConfig defaults = new PrankConfig();
            defaults.sanitize();
            instance = defaults;
            save(defaults, path);
            TooHardToHandle.LOGGER.info("Created default config at {}", path);
            return;
        }
        reload();
    }

    /** Reloads config from disk. Keeps the previous valid config if parsing fails. */
    public static boolean reload() {
        Path path = configPath();
        if (!Files.exists(path)) {
            PrankConfig defaults = new PrankConfig();
            defaults.sanitize();
            instance = defaults;
            save(defaults, path);
            return true;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            PrankConfig loaded = GSON.fromJson(reader, PrankConfig.class);
            if (loaded == null) {
                throw new JsonParseException("Empty config file");
            }
            loaded.sanitize();
            instance = loaded;
            // Re-save so newly added fields appear in existing user configs
            save(loaded, path);
            return true;
        } catch (IOException | JsonParseException e) {
            TooHardToHandle.LOGGER.warn("Failed to read {} ({}); keeping active config", path, e.getMessage());
            return false;
        }
    }

    public static void save() {
        save(instance, configPath());
    }

    private static void save(PrankConfig cfg, Path path) {
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(cfg, writer);
            }
        } catch (IOException e) {
            TooHardToHandle.LOGGER.warn("Failed to write config {}: {}", path, e.getMessage());
        }
    }

    /** Clamps all config fields to safe bounds (handles NaN / Infinity and zero-division edge cases). */
    public void sanitize() {
        chargeTicks = clampInt(chargeTicks, 5, 400);
        cooldownTicks = clampInt(cooldownTicks, 0, 1200);
        dailyLimit = clampInt(dailyLimit, 0, 100);
        overuseDamage = clampFloat(overuseDamage, 0.0f, 20.0f, 1.0f);

        blastRange = clampDouble(blastRange, 1.0, 32.0, 6.5);
        coneCos = clampDouble(coneCos, -1.0, 0.999, 0.90);
        burstParticles = clampInt(burstParticles, 0, 300);

        hitBlurTicks = clampInt(hitBlurTicks, 10, 600);
        hitBlurOpacity = clampFloat(hitBlurOpacity, 0.0f, 1.0f, 0.92f);
        hitNauseaTicks = clampInt(hitNauseaTicks, 0, 1200);
        hitNauseaAmplifier = clampInt(hitNauseaAmplifier, 0, 4);
        hitSlownessTicks = clampInt(hitSlownessTicks, 0, 1200);
        hitFoamTicks = clampInt(hitFoamTicks, 0, 600);
        mobHitDamage = clampFloat(mobHitDamage, 0.0f, 20.0f, 1.0f);

        cloudDurationTicks = clampInt(cloudDurationTicks, 0, 600);
        cloudRadius = clampFloat(cloudRadius, 0.5f, 8.0f, 2.2f);

        handDropBase = clampFloat(handDropBase, 0.0f, 1.0f, 0.38f);
        handDropExtra = clampFloat(handDropExtra, 0.0f, 1.0f, 0.26f);
        thirdPersonArmXRot = clampFloat(thirdPersonArmXRot, -1.57f, 0.5f, -0.40f);
        thirdPersonArmZRot = clampFloat(thirdPersonArmZRot, -1.0f, 1.0f, -0.22f);
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clampFloat(float value, float min, float max, float fallback) {
        if (!Float.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static double clampDouble(double value, double min, double max, double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }
}
