package com.project.dmzhud.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.project.dmzhud.mixin.LivingEntityAccessor;
import net.minecraft.block.BlockState;
import net.minecraft.block.MapColor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.EntityEffectParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.List;

public final class MinimapRenderer {
    // Zoomed out ~33% (0.75 screen px per world block => ~117 blocks wide inside 88x88 box)
    // Odd size 177 pins player on exact center pixel (88, 88) and covers full diagonal + drift
    private static final float MAP_SCALE = 0.75f;
    private static final int TEX_SIZE = 177;
    private static final int TEX_HALF = TEX_SIZE / 2;
    private static final int UPDATE_INTERVAL_TICKS = 4;
    private static final double LUCK_RADAR_RANGE = 120.0;

    private static final int[][] HEIGHTS = new int[TEX_SIZE][TEX_SIZE];

    private static NativeImage image = null;
    private static NativeImageBackedTexture texture = null;
    private static Identifier textureId = null;

    private static boolean needsReset = false;
    private static RegistryKey<World> lastWorldKey = null;
    private static int tickCounter = 0;
    private static int lastCenterX = Integer.MIN_VALUE;
    private static int lastCenterZ = Integer.MIN_VALUE;

    private MinimapRenderer() {}

    public static void reset() {
        needsReset = true;
    }

    public static void tick(MinecraftClient client) {
        if (needsReset) {
            cleanupTexture(client);
            needsReset = false;
        }
        if (client == null || client.player == null || client.world == null) return;

        ClientWorld world = client.world;
        ClientPlayerEntity player = client.player;

        if (!world.getRegistryKey().equals(lastWorldKey)) {
            lastWorldKey = world.getRegistryKey();
            lastCenterX = Integer.MIN_VALUE;
            lastCenterZ = Integer.MIN_VALUE;
            tickCounter = UPDATE_INTERVAL_TICKS;
        }

        ensureTexture(client);
        tickCounter++;

        int px = MathHelper.floor(player.getX());
        int pz = MathHelper.floor(player.getZ());
        boolean moved = lastCenterX == Integer.MIN_VALUE
                || Math.abs(px - lastCenterX) >= 2
                || Math.abs(pz - lastCenterZ) >= 2;

        if (tickCounter >= UPDATE_INTERVAL_TICKS || moved) {
            tickCounter = 0;
            lastCenterX = px;
            lastCenterZ = pz;
            rebuildTerrain(world, px, pz);
        }
    }

    private static void ensureTexture(MinecraftClient client) {
        if (texture != null && image != null && textureId != null) return;
        try {
            image = new NativeImage(NativeImage.Format.RGBA, TEX_SIZE, TEX_SIZE, false);
            texture = new NativeImageBackedTexture(image);
            try {
                // Bilinear filtering prevents block shimmer at 0.75x zoom-out
                texture.setFilter(true, false);
            } catch (Throwable ignored) {}
            textureId = client.getTextureManager().registerDynamicTexture("dmzhud_minimap", texture);
        } catch (Throwable t) {
            cleanupTexture(client);
        }
    }

    private static void cleanupTexture(MinecraftClient client) {
        if (client != null && textureId != null) {
            try {
                client.getTextureManager().destroyTexture(textureId);
            } catch (Throwable ignored) {}
        }
        if (texture != null) {
            try {
                texture.close();
            } catch (Throwable ignored) {}
        }
        texture = null;
        image = null;
        textureId = null;
        lastWorldKey = null;
        lastCenterX = Integer.MIN_VALUE;
        lastCenterZ = Integer.MIN_VALUE;
    }

    private static void rebuildTerrain(ClientWorld world, int centerX, int centerZ) {
        if (image == null || texture == null) return;

        BlockPos.Mutable pos = new BlockPos.Mutable();
        int bottomY = world.getBottomY();
        int maxY = world.getTopY() - 1;

        for (int tz = 0; tz < TEX_SIZE; tz++) {
            int wz = centerZ + (tz - TEX_HALF);
            for (int tx = 0; tx < TEX_SIZE; tx++) {
                int wx = centerX + (tx - TEX_HALF);
                if (!world.isChunkLoaded(wx >> 4, wz >> 4)) {
                    HEIGHTS[tz][tx] = Integer.MIN_VALUE;
                } else {
                    HEIGHTS[tz][tx] = MathHelper.clamp(
                            world.getTopY(Heightmap.Type.WORLD_SURFACE, wx, wz) - 1,
                            bottomY, maxY
                    );
                }
            }
        }

        for (int tz = 0; tz < TEX_SIZE; tz++) {
            int wz = centerZ + (tz - TEX_HALF);
            for (int tx = 0; tx < TEX_SIZE; tx++) {
                int h = HEIGHTS[tz][tx];
                if (h == Integer.MIN_VALUE) {
                    image.setColor(tx, tz, abgr(255, 16, 20, 22));
                    continue;
                }

                int wx = centerX + (tx - TEX_HALF);
                MapColor mapColor = MapColor.CLEAR;
                for (int y = h; y >= Math.max(bottomY, h - 8); y--) {
                    pos.set(wx, y, wz);
                    BlockState state = world.getBlockState(pos);
                    if (!state.isAir()) {
                        MapColor mc = state.getMapColor(world, pos);
                        if (mc != null && mc != MapColor.CLEAR) {
                            mapColor = mc;
                            break;
                        }
                    }
                }

                int rgb = (mapColor == MapColor.CLEAR) ? 0x161B1E : mapColor.color;
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;

                float shade = 0.88f;
                if (tz > 0 && HEIGHTS[tz - 1][tx] != Integer.MIN_VALUE) {
                    int diff = h - HEIGHTS[tz - 1][tx];
                    if (diff > 0) shade = 1.06f;
                    else if (diff < 0) shade = 0.72f;
                }

                float gray = r * 0.299f + g * 0.587f + b * 0.114f;
                r = MathHelper.clamp(Math.round((r * 0.78f + gray * 0.22f) * shade * 0.90f), 8, 235);
                g = MathHelper.clamp(Math.round((g * 0.80f + gray * 0.20f) * shade * 0.95f), 10, 240);
                b = MathHelper.clamp(Math.round((b * 0.76f + gray * 0.24f) * shade * 0.94f), 10, 240);

                image.setColor(tx, tz, abgr(255, r, g, b));
            }
        }

        try {
            texture.upload();
        } catch (Throwable ignored) {}
    }

    public static void render(DrawContext context, MinecraftClient client, int x, int y, int size, float tickDelta) {
        if (needsReset || size <= 0 || textureId == null || texture == null || client == null
                || client.player == null || client.world == null) {
            return;
        }
        ClientWorld world = client.world;
        if (!world.getRegistryKey().equals(lastWorldKey) || lastCenterX == Integer.MIN_VALUE) {
            return;
        }

        ClientPlayerEntity player = client.player;
        float cx = x + size * 0.5f;
        float cy = y + size * 0.5f;
        float half = size * 0.5f;
        float playerYaw = player.getYaw(tickDelta);

        float rotDeg = 180.0f - playerYaw;
        double rotRad = Math.toRadians(rotDeg);
        double cosR = Math.cos(rotRad);
        double sinR = Math.sin(rotRad);

        // Backdrop & tactical border
        context.fill(x - 2, y - 2, x + size + 2, y + size + 2, 0xCC06090A);
        context.fill(x - 1, y - 1, x + size + 1, y + size + 1, 0x99263136);

        context.enableScissor(x, y, x + size, y + size);
        try {
            MatrixStack matrices = context.getMatrices();
            matrices.push();
            try {
                matrices.translate(cx, cy, 0.0f);
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rotDeg));
                matrices.scale(MAP_SCALE, MAP_SCALE, 1.0f);

                float offX = MathHelper.clamp((float) (player.getX() - lastCenterX), -TEX_HALF, TEX_HALF);
                float offZ = MathHelper.clamp((float) (player.getZ() - lastCenterZ), -TEX_HALF, TEX_HALF);
                matrices.translate(-offX, -offZ, 0.0f);

                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
                context.drawTexture(textureId, -TEX_HALF, -TEX_HALF, 0.0f, 0.0f, TEX_SIZE, TEX_SIZE, TEX_SIZE, TEX_SIZE);
            } finally {
                matrices.pop();
            }

            // Inner edge vignette
            context.fill(x, y, x + size, y + 3, 0x55000000);
            context.fill(x, y + size - 3, x + size, y + size, 0x55000000);
            context.fill(x, y, x + 3, y + size, 0x55000000);
            context.fill(x + size - 3, y, x + size, y + size, 0x55000000);

            // Luck-affected players as radar dots (projected with MAP_SCALE)
            long now = System.currentTimeMillis();
            float pulse = (float) ((now % 1200L) / 1200.0);
            int luckRgb = StatusEffects.LUCK.value().getColor() & 0x00FFFFFF;
            int luckR = (luckRgb >> 16) & 0xFF;
            int luckG = (luckRgb >> 8) & 0xFF;
            int luckB = luckRgb & 0xFF;

            for (AbstractClientPlayerEntity other : world.getPlayers()) {
                if (other == player || other.isRemoved() || !other.isAlive() || other.isSpectator()) continue;
                if (!hasLuckEffect(other, luckR, luckG, luckB)) continue;

                double dx = other.getX() - player.getX();
                double dz = other.getZ() - player.getZ();
                double dist = Math.hypot(dx, dz);
                if (dist > LUCK_RADAR_RANGE) continue;

                double sx = (dx * cosR - dz * sinR) * MAP_SCALE;
                double sy = (dx * sinR + dz * cosR) * MAP_SCALE;

                boolean clamped = false;
                double maxOff = half - 5.0;
                if (Math.abs(sx) > maxOff || Math.abs(sy) > maxOff) {
                    double scale = maxOff / Math.max(Math.abs(sx), Math.abs(sy));
                    sx *= scale;
                    sy *= scale;
                    clamped = true;
                }

                int dotX = Math.round(cx + (float) sx);
                int dotY = Math.round(cy + (float) sy);

                if (!clamped) {
                    int ringR = 3 + Math.round(pulse * 4.0f);
                    int ringA = Math.round((1.0f - pulse) * 140.0f);
                    int ringCol = (ringA << 24) | 0xFF2D2D;
                    context.fill(dotX - ringR, dotY - ringR, dotX + ringR, dotY - ringR + 1, ringCol);
                    context.fill(dotX - ringR, dotY + ringR - 1, dotX + ringR, dotY + ringR, ringCol);
                    context.fill(dotX - ringR, dotY - ringR, dotX - ringR + 1, dotY + ringR, ringCol);
                    context.fill(dotX + ringR - 1, dotY - ringR, dotX + ringR, dotY + ringR, ringCol);
                }

                int dotHalf = 2;
                context.fill(dotX - dotHalf - 1, dotY - dotHalf - 1, dotX + dotHalf + 1, dotY + dotHalf + 1, 0xCC0A0A0A);
                context.fill(dotX - dotHalf, dotY - dotHalf, dotX + dotHalf, dotY + dotHalf, 0xFFFF2E2E);
            }
        } finally {
            context.disableScissor();
        }

        // Neon green corner brackets
        int accent = 0xEE2EFF7A;
        int bl = 6;
        context.fill(x - 2, y - 2, x - 2 + bl, y - 1, accent);
        context.fill(x - 2, y - 2, x - 1, y - 2 + bl, accent);
        context.fill(x + size + 2 - bl, y - 2, x + size + 2, y - 1, accent);
        context.fill(x + size + 1, y - 2, x + size + 2, y - 2 + bl, accent);
        context.fill(x - 2, y + size + 1, x - 2 + bl, y + size + 2, accent);
        context.fill(x - 2, y + size + 2 - bl, x - 1, y + size + 2, accent);
        context.fill(x + size + 2 - bl, y + size + 1, x + size + 2, y + size + 2, accent);
        context.fill(x + size + 1, y + size + 2 - bl, x + size + 2, y + size + 2, accent);

        // Center player arrow
        int icx = Math.round(cx);
        int icy = Math.round(cy);
        context.fill(icx - 1, icy - 4, icx + 1, icy + 1, 0xFF0A0D0E);
        context.fill(icx - 3, icy + 1, icx + 3, icy + 3, 0xFF0A0D0E);
        context.fill(icx, icy - 3, icx + 1, icy + 1, 0xFF2EFF7A);
        context.fill(icx - 2, icy + 1, icx + 2, icy + 2, 0xFFFFFFFF);
        context.fill(icx - 1, icy - 1, icx + 1, icy + 1, 0xFF2EFF7A);

        // Minimal rim 'N' north pip
        double nx = 0.0 * cosR - (-1.0) * sinR;
        double ny = 0.0 * sinR + (-1.0) * cosR;
        double norm = Math.max(Math.abs(nx), Math.abs(ny));
        int pipX = Math.round(cx + (float) (nx / norm * (half + 1.0)));
        int pipY = Math.round(cy + (float) (ny / norm * (half + 1.0)));
        context.fill(pipX - 4, pipY - 4, pipX + 5, pipY + 5, 0xDD0A0D0F);
        context.drawText(client.textRenderer, "N", pipX - 2, pipY - 3, 0xFF2EFF7A, false);
    }

    private static boolean hasLuckEffect(AbstractClientPlayerEntity other, int luckR, int luckG, int luckB) {
        if (other.hasStatusEffect(StatusEffects.LUCK)) {
            return true;
        }
        try {
            List<ParticleEffect> swirls = other.getDataTracker().get(LivingEntityAccessor.dmzhud$getPotionSwirls());
            if (swirls != null) {
                for (ParticleEffect pe : swirls) {
                    if (pe instanceof EntityEffectParticleEffect eepe) {
                        int r = Math.round(eepe.getRed() * 255.0f);
                        int g = Math.round(eepe.getGreen() * 255.0f);
                        int b = Math.round(eepe.getBlue() * 255.0f);
                        if (Math.abs(r - luckR) <= 4 && Math.abs(g - luckG) <= 4 && Math.abs(b - luckB) <= 4) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static int abgr(int a, int r, int g, int b) {
        return ((a & 0xFF) << 24) | ((b & 0xFF) << 16) | ((g & 0xFF) << 8) | (r & 0xFF);
    }
}