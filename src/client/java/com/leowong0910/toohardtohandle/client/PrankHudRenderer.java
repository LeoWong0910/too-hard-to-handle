package com.leowong0910.toohardtohandle.client;

import com.leowong0910.toohardtohandle.config.PrankConfig;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/**
 * Pure procedural pixel-art HUD & fullscreen foam overlay renderer.
 * Uses DeltaTracker partialTick interpolation for smooth 60/144+ FPS motion and zero external texture dependencies.
 */
public final class PrankHudRenderer {
    private static final int BAR_WIDTH = 56;
    private static final int BAR_HEIGHT = 5;
    private static final int CD_WIDTH = 44;
    private static final int CD_HEIGHT = 3;

    private static final int COLOR_ICE_BLUE = 0x7DD3FC;
    private static final int COLOR_FOAM_WHITE = 0xF1F5F9;
    private static final int COLOR_PRESSURE_GOLD = 0xFEF08A;

    private PrankHudRenderer() {}

    public static void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();

        renderHitOverlay(graphics, width, height, partialTick);
        renderChargeAndStatus(graphics, width, height, partialTick);
    }

    // =========================================================================
    // Below-crosshair compact bubble charge bar, cooldown bar & daily pips
    // =========================================================================
    private static void renderChargeAndStatus(GuiGraphicsExtractor graphics, int width, int height, float partialTick) {
        PrankConfig cfg = PrankConfig.get();
        int barX = (width - BAR_WIDTH) / 2;
        int barY = cfg.hudBelowCrosshair ? (height / 2 + 19) : (height - 62);
        float time = TooHardToHandleClient.getRenderTime(partialTick);

        boolean charging = TooHardToHandleClient.isChargingHudVisible();
        float smoothCd = TooHardToHandleClient.getSmoothCooldownTicks(partialTick);
        int maxCd = TooHardToHandleClient.getMaxCooldownTicks();
        float readyFlash = TooHardToHandleClient.getSmoothReadyFlash(partialTick);

        if (charging) {
            float ratio = TooHardToHandleClient.getSmoothChargeRatio(partialTick);
            int jitterX = 0;
            int jitterY = 0;
            if (ratio > 0.72f) {
                float pressure = (ratio - 0.72f) / 0.28f;
                float sx = Mth.sin(time * 3.7f) * pressure;
                float sy = Mth.cos(time * 4.9f) * pressure;
                if (sx > 0.45f) jitterX = 1;
                else if (sx < -0.45f) jitterX = -1;
                if (sy > 0.55f) jitterY = 1;
                else if (sy < -0.55f) jitterY = -1;
            }
            int x = barX + jitterX;
            int y = barY + jitterY;

            // High-pressure pulsing outer glow border above 72%
            if (ratio > 0.72f) {
                float pressure = (ratio - 0.72f) / 0.28f;
                float pulse = 0.5f + 0.5f * Mth.sin(time * 0.95f);
                int glowAlpha = (int) (pressure * (75.0f + 95.0f * pulse));
                drawChamferedBorder(graphics, x - 2, y - 2, BAR_WIDTH + 4, BAR_HEIGHT + 4, (glowAlpha << 24) | 0xFEF9C3);
            }

            // Drop shadow + chamfered dark frame + frosted backing
            graphics.fill(x, y + BAR_HEIGHT + 1, x + BAR_WIDTH, y + BAR_HEIGHT + 2, 0x55000000);
            drawChamferedBorder(graphics, x - 1, y - 1, BAR_WIDTH + 2, BAR_HEIGHT + 2, 0xCC090D16);
            graphics.fill(x, y, x + BAR_WIDTH, y + BAR_HEIGHT, 0xAA0F172A);

            int filled = Math.round(BAR_WIDTH * ratio);
            if (filled > 0) {
                // Multi-stop horizontal gradient (2px columns)
                for (int px = 0; px < filled; px += 2) {
                    int segW = Math.min(2, filled - px);
                    float u = (px + segW * 0.5f) / (float) BAR_WIDTH;
                    int rgb = sampleChargeGradient(u);
                    graphics.fill(x + px, y, x + px + segW, y + BAR_HEIGHT, 0xFF000000 | rgb);
                }

                // 1px top gloss & 1px bottom depth shade
                graphics.fill(x, y, x + filled, y + 1, 0x58FFFFFF);
                graphics.fill(x, y + BAR_HEIGHT - 1, x + filled, y + BAR_HEIGHT, 0x360F172A);

                // Animated drifting foam bubbles inside the filled bar
                for (int b = 0; b < 4; b++) {
                    float speed = 0.45f + b * 0.23f;
                    int bx = (int) (((time * speed + b * 17.0f) % Math.max(4.0f, filled - 1.0f)));
                    int by = 1 + ((b * 7) % Math.max(1, BAR_HEIGHT - 2));
                    if (bx >= 1 && bx < filled - 1) {
                        graphics.fill(x + bx, y + by, x + bx + 1, y + by + 1, 0xCCFFFFFF);
                    }
                }

                // Glowing leading tip
                int tipStart = Math.max(0, filled - 2);
                int tipColor = ratio > 0.72f ? 0xFFFEF9C3 : 0xF0FFFFFF;
                graphics.fill(x + tipStart, y, x + filled, y + BAR_HEIGHT, tipColor);
            }

            renderDailyPips(graphics, width / 2, y + BAR_HEIGHT + 4, time);
        } else if (maxCd > 0 && smoothCd > 0.01f) {
            int cx = (width - CD_WIDTH) / 2;
            int cy = barY + 1;
            drawChamferedBorder(graphics, cx - 1, cy - 1, CD_WIDTH + 2, CD_HEIGHT + 2, 0xB8090D16);
            graphics.fill(cx, cy, cx + CD_WIDTH, cy + CD_HEIGHT, 0x990F172A);

            float ready = Mth.clamp(1.0f - smoothCd / (float) maxCd, 0.0f, 1.0f);
            int w = Math.round(CD_WIDTH * ready);
            if (w > 0) {
                for (int px = 0; px < w; px += 2) {
                    int segW = Math.min(2, w - px);
                    float u = (px + segW * 0.5f) / (float) CD_WIDTH;
                    int rgb = lerpRgb(0x64748B, 0xCBD5E1, u);
                    graphics.fill(cx + px, cy, cx + px + segW, cy + CD_HEIGHT, 0xEE000000 | rgb);
                }
                graphics.fill(cx, cy, cx + w, cy + 1, 0x38FFFFFF);
            }

            renderDailyPips(graphics, width / 2, cy + CD_HEIGHT + 4, time);
        } else if (readyFlash > 0.01f) {
            int flashW = Math.round(CD_WIDTH + (1.0f - readyFlash) * 18.0f);
            int fx = (width - flashW) / 2;
            int fy = barY + 2;
            int alpha = (int) (readyFlash * readyFlash * 190.0f);
            if (alpha > 2) {
                graphics.fill(fx, fy, fx + flashW, fy + 1, (alpha << 24) | 0xF8FAFC);
                int coreW = Math.max(4, flashW / 3);
                int coreX = (width - coreW) / 2;
                graphics.fill(coreX, fy - 1, coreX + coreW, fy + 2, ((alpha / 2) << 24) | 0xFFFFFF);
            }
        }
    }

    private static void renderDailyPips(GuiGraphicsExtractor graphics, int centerX, int y, float time) {
        int limit = TooHardToHandleClient.getDailyLimit();
        if (limit < 1 || limit > 10) {
            return;
        }
        int used = TooHardToHandleClient.getUsedToday();
        int remaining = Math.max(0, limit - used);

        int pipW = 4;
        int pipH = 3;
        int gap = 3;
        int totalW = limit * pipW + (limit - 1) * gap;
        int startX = centerX - totalW / 2;

        boolean emptyAlert = remaining == 0;
        int alertAlpha = emptyAlert ? (int) (135.0f + 95.0f * (0.5f + 0.5f * Mth.sin(time * 0.45f))) : 0;

        for (int i = 0; i < limit; i++) {
            int px = startX + i * (pipW + gap);
            int borderColor = emptyAlert ? ((alertAlpha << 24) | 0xF87171) : 0xB0090D16;
            graphics.fill(px - 1, y, px + pipW + 1, y + pipH, borderColor);
            graphics.fill(px, y - 1, px + pipW, y + pipH + 1, borderColor);

            if (i < remaining) {
                graphics.fill(px, y, px + pipW, y + pipH, 0xFFF8FAFC);
                graphics.fill(px, y, px + pipW, y + 1, 0xFFFFFFFF);
            } else {
                graphics.fill(px, y, px + pipW, y + pipH, 0xCC475569);
            }
        }
    }

    // =========================================================================
    // Procedural pixel-art foam overlay (vignette, organic blobs, teardrop drips)
    // =========================================================================
    private static void renderHitOverlay(GuiGraphicsExtractor graphics, int width, int height, float partialTick) {
        float smoothHit = TooHardToHandleClient.getSmoothHitTicks(partialTick);
        if (smoothHit <= 0.001f) {
            return;
        }

        int total = Math.max(1, TooHardToHandleClient.getHitTotalTicks());
        float elapsed = Mth.clamp(1.0f - (smoothHit / (float) total), 0.0f, 1.0f);

        float flashSpan = Math.min(5.0f, total * 0.25f);
        float flashFactor = Mth.clamp((smoothHit - (total - flashSpan)) / Math.max(1.0f, flashSpan), 0.0f, 1.0f);
        float fade = Mth.clamp(1.0f - (float) Math.pow(elapsed, 1.65), 0.0f, 1.0f);
        float maxOp = TooHardToHandleClient.getHitOpacity();
        float masterAlpha = Math.max(fade, flashFactor) * maxOp;
        if (masterAlpha <= 0.004f) {
            return;
        }

        int seedBase = TooHardToHandleClient.getHitSeed();
        int step = Mth.clamp(Math.min(width, height) / 150, 2, 4);

        // Layer 1: Creamy center veil + multi-band radial edge vignette (stronger periphery, softer center)
        int centerAlpha = (int) (masterAlpha * (78.0f + 150.0f * flashFactor));
        if (centerAlpha > 1) {
            graphics.fill(0, 0, width, height, (centerAlpha << 24) | 0xF8FAFC);
        }

        int bands = 6;
        int maxEdgeX = Math.max(12, Math.round(width * 0.24f));
        int maxEdgeY = Math.max(12, Math.round(height * 0.24f));
        for (int b = 0; b < bands; b++) {
            float tOuter = b / (float) bands;
            float tInner = (b + 1) / (float) bands;
            int bx0 = Math.round(maxEdgeX * tOuter);
            int bx1 = Math.round(maxEdgeX * tInner);
            int by0 = Math.round(maxEdgeY * tOuter);
            int by1 = Math.round(maxEdgeY * tInner);

            float bandWeight = (1.0f - tOuter) * (1.0f - tOuter);
            int bandAlpha = Math.min(245, (int) (masterAlpha * bandWeight * 48.0f));
            if (bandAlpha <= 1) {
                continue;
            }
            int col = (bandAlpha << 24) | 0xFFFFFF;
            // Non-overlapping top, bottom, left, right strips so corners don't double-darken/brighten
            graphics.fill(bx0, by0, width - bx0, by1, col);
            graphics.fill(bx0, height - by1, width - bx0, height - by0, col);
            graphics.fill(bx0, by1, bx1, height - by1, col);
            graphics.fill(width - bx1, by1, width - bx0, height - by1, col);
        }

        // Layer 2: 10 organic pixel-circle foam blobs sliding with sticky gravity & shrinking gently
        float blobFade = elapsed > 0.65f ? Mth.clamp(1.0f - (elapsed - 0.65f) / 0.35f * 0.45f, 0.4f, 1.0f) : 1.0f;
        int blobCount = 10;
        for (int i = 0; i < blobCount; i++) {
            float hx = hash01(seedBase, i * 17 + 1);
            float hy = hash01(seedBase, i * 17 + 2);
            float hr = hash01(seedBase, i * 17 + 3);
            float hs = hash01(seedBase, i * 17 + 4);

            // Bias slightly away from exact center, favoring top/sides
            float nx = (hx < 0.5f) ? (0.06f + hx * 0.56f) : (0.66f + (hx - 0.5f) * 0.56f);
            float ny = 0.05f + hy * 0.58f;
            int cx = Math.round(nx * width);
            float slide = elapsed * elapsed * (0.20f + hs * 0.25f) * height;
            int cy = Math.round(ny * height + slide);

            int baseR = Math.round((Math.min(width, height) * (0.055f + hr * 0.055f)) * blobFade);
            if (baseR < step * 2 || cy - baseR > height) {
                continue;
            }

            int haloA = Math.min(255, (int) (fade * maxOp * 95.0f));
            int bodyA = Math.min(255, (int) (fade * maxOp * 225.0f));
            int hiA = Math.min(255, (int) (fade * maxOp * 245.0f));
            int shA = Math.min(255, (int) (fade * maxOp * 110.0f));

            drawPixelCircle(graphics, cx, cy, baseR + step, step, (haloA << 24) | 0xE2E8F0);
            drawPixelCircle(graphics, cx, cy + step, baseR, step, (shA << 24) | 0xCBD5E1);
            drawPixelCircle(graphics, cx, cy, baseR, step, (bodyA << 24) | 0xF8FAFC);
            drawPixelCircle(graphics, cx - Math.max(step, baseR / 4), cy - Math.max(step, baseR / 4),
                    Math.max(step, baseR / 2), step, (hiA << 24) | 0xFFFFFF);
        }

        // Layer 3: 14 stratified teardrop gravity drips
        int drips = 14;
        for (int i = 0; i < drips; i++) {
            float hPos = hash01(seedBase, i * 31 + 11);
            float hW = hash01(seedBase, i * 31 + 12);
            float hDelay = hash01(seedBase, i * 31 + 13);
            float hSpeed = hash01(seedBase, i * 31 + 14);
            float hLen = hash01(seedBase, i * 31 + 15);

            float delay = 0.02f + hDelay * 0.16f;
            float localT = Mth.clamp((elapsed - delay) / (1.0f - delay), 0.0f, 1.0f);
            float travel = localT * (0.35f + 0.65f * localT);

            int dripW = quantize(6 + Math.round(hW * 10), 2);
            int dripX = Math.round(((i + 0.15f + hPos * 0.70f) / (float) drips) * width) - dripW / 2;
            dripX = Mth.clamp(dripX, 4, Math.max(4, width - dripW - 4));

            float maxLen = height * (0.16f + hLen * 0.22f);
            float speedScale = 0.95f + hSpeed * 0.65f;
            int tipY = Math.round(travel * speedScale * height * 1.18f);
            int topY = Math.max(0, Math.round(tipY - maxLen));
            if (topY >= height || tipY <= 0) {
                continue;
            }

            int dripAlpha = Math.min(255, (int) (fade * maxOp * 215.0f));
            int hiAlpha = Math.min(255, (int) (fade * maxOp * 245.0f));
            if (dripAlpha <= 2) {
                continue;
            }

            int len = tipY - topY;
            if (len > 4) {
                // Tapered upper neck + main drip body
                int neckEnd = Math.min(height, topY + Math.max(2, len / 3));
                int neckW = Math.max(2, dripW / 2);
                int neckX = dripX + (dripW - neckW) / 2;
                graphics.fill(neckX, topY, neckX + neckW, neckEnd, (dripAlpha << 24) | 0xF8FAFC);

                int bodyTop = Math.min(height, neckEnd);
                int bodyBot = Math.min(height, tipY);
                if (bodyBot > bodyTop) {
                    graphics.fill(dripX, bodyTop, dripX + dripW, bodyBot, (dripAlpha << 24) | 0xF8FAFC);
                    graphics.fill(dripX + 1, bodyTop, dripX + 2, bodyBot, (hiAlpha << 24) | 0xFFFFFF);
                }
            }

            // Plump teardrop bulb at the bottom tip
            int bulbR = Math.max(step, dripW / 2 + 1);
            int bulbCy = tipY - Math.max(1, bulbR / 2);
            if (bulbCy - bulbR < height) {
                drawPixelCircle(graphics, dripX + dripW / 2, bulbCy + 1, bulbR, 2, ((dripAlpha / 2) << 24) | 0xCBD5E1);
                drawPixelCircle(graphics, dripX + dripW / 2, bulbCy, bulbR, 2, (dripAlpha << 24) | 0xF8FAFC);
                drawPixelCircle(graphics, dripX + dripW / 2 - 1, bulbCy - 1, Math.max(2, bulbR / 2), 2,
                        (hiAlpha << 24) | 0xFFFFFF);
            }
        }

        // Layer 4: 20 micro-splatter pixel droplets drifting down
        int specks = 20;
        for (int i = 0; i < specks; i++) {
            float hx = hash01(seedBase, i * 47 + 21);
            float hy = hash01(seedBase, i * 47 + 22);
            float hs = hash01(seedBase, i * 47 + 23);
            float hv = hash01(seedBase, i * 47 + 24);

            int size = 2 + Math.round(hs * 2.0f);
            int sx = Math.round((0.03f + hx * 0.94f) * width);
            int sy = Math.round((0.04f + hy * 0.80f) * height + elapsed * (0.12f + hv * 0.20f) * height);
            if (sy >= height) {
                continue;
            }
            int sa = Math.min(255, (int) (fade * maxOp * 195.0f));
            if (sa > 2) {
                graphics.fill(sx, sy, sx + size, sy + size, (sa << 24) | 0xFFFFFF);
            }
        }
    }

    // =========================================================================
    // Drawing & math helpers
    // =========================================================================

    /** Draws a 1px chamfered border (corners trimmed cleanly for crisp pixel-art aesthetic). */
    private static void drawChamferedBorder(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int color) {
        if (w <= 2 || h <= 2) {
            return;
        }
        graphics.fill(x + 1, y, x + w - 1, y + 1, color);
        graphics.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
        graphics.fill(x, y + 1, x + 1, y + h - 1, color);
        graphics.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /** Rasterizes a crisp pixel-art circle quantized on {@code step} increments. */
    private static void drawPixelCircle(GuiGraphicsExtractor graphics, int cx, int cy, int radius, int step, int color) {
        if (radius <= 0 || ((color >>> 24) & 0xFF) == 0) {
            return;
        }
        int rSq = radius * radius;
        for (int dy = -radius; dy < radius; dy += step) {
            int sampleY = dy + step / 2;
            int remSq = rSq - sampleY * sampleY;
            if (remSq <= 0) {
                continue;
            }
            int halfW = quantize((int) Math.sqrt(remSq), step);
            if (halfW <= 0) {
                halfW = step;
            }
            graphics.fill(cx - halfW, cy + dy, cx + halfW, cy + dy + step, color);
        }
    }

    private static int quantize(int val, int step) {
        return Math.max(step, (val / step) * step);
    }

    private static int sampleChargeGradient(float u) {
        float clamped = Mth.clamp(u, 0.0f, 1.0f);
        if (clamped < 0.55f) {
            return lerpRgb(COLOR_ICE_BLUE, COLOR_FOAM_WHITE, clamped / 0.55f);
        }
        return lerpRgb(COLOR_FOAM_WHITE, COLOR_PRESSURE_GOLD, (clamped - 0.55f) / 0.45f);
    }

    private static int lerpRgb(int rgbA, int rgbB, float t) {
        float u = Mth.clamp(t, 0.0f, 1.0f);
        int rA = (rgbA >> 16) & 0xFF;
        int gA = (rgbA >> 8) & 0xFF;
        int bA = rgbA & 0xFF;
        int rB = (rgbB >> 16) & 0xFF;
        int gB = (rgbB >> 8) & 0xFF;
        int bB = rgbB & 0xFF;
        int r = Math.round(rA + (rB - rA) * u);
        int g = Math.round(gA + (gB - gA) * u);
        int b = Math.round(bA + (bB - bA) * u);
        return (r << 16) | (g << 8) | b;
    }

    private static float hash01(int seed, int salt) {
        int x = seed * 0x27D4EB2D ^ salt * 0x165667B1;
        x ^= x >>> 15;
        x *= 0x85EBCA6B;
        x ^= x >>> 13;
        return (x & 0x00FFFFFF) / (float) 0x01000000;
    }
}
