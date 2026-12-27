package com.project.dmzhud.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.VertexSorter;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.ComponentType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class TacticalHudRenderer {
    private static boolean pbApiInit = false;
    private static Method pbGetFireModeType = null;

    private static String extractPointBlankFireMode(ItemStack stack) {
        try {
            if (!pbApiInit) {
                pbApiInit = true;
                Class<?> gunItemCls = Class.forName("com.vicmatskiv.pointblank.item.GunItem");
                pbGetFireModeType = gunItemCls.getMethod("getSelectedFireModeType", ItemStack.class);
            }
            if (pbGetFireModeType == null) return null;
            Object modeEnum = pbGetFireModeType.invoke(null, stack);
            if (modeEnum == null) return null;
            String raw = modeEnum.toString().toUpperCase(Locale.ROOT).trim();
            if (raw.contains("AUTO")) return "AUTO";
            if (raw.contains("SEMI") || raw.contains("SINGLE")) return "SEMI";
            if (raw.contains("BURST")) return "BURST";
            return raw.length() > 5 ? raw.substring(0, 5) : raw;
        } catch (Throwable ignored) {
            return null;
        }
    }
    // --- 3D CURVED VISOR TUNING KNOBS ---
    private static final boolean VISOR_CURVE_ENABLED = true;
    private static final float VISOR_SIDE_YAW = 7.5f;      // inward wrap angle on left/right bottom rigs
    private static final float VISOR_MINIMAP_YAW = 5.5f;   // subtle wrap on top-left minimap
    private static final float VISOR_TOP_PITCH = -5.5f;    // concave top tilt on compass
    private static final float VISOR_BOT_PITCH = 3.5f;     // concave floor tilt on bottom rigs
    private static final float VISOR_SWAY_STRENGTH = 1.0f; // set 0.0f to lock HUD completely still

    // --- LAYOUT CONSTANTS ---
    private static final int MINIMAP_SIZE = 88;
    private static final int CARD_W = 166;
    private static final int CARD_H = 42;
    private static final int GEAR_SLOT_W = 24;
    private static final int GEAR_SLOT_H = 30;
    private static final int GEAR_SLOT_GAP = 2;

    // Bottom-right mini hotbar strip (exact 1:1 16x16 native icons = razor sharp)
    private static final int HOTBAR_SLOTS = 9;
    private static final int HB_SLOT_SIZE = 16;
    private static final int HB_SLOT_GAP = 2;
    private static final int HOTBAR_W = HOTBAR_SLOTS * HB_SLOT_SIZE + (HOTBAR_SLOTS - 1) * HB_SLOT_GAP; // 160px
    private static final int HOTBAR_H = 19;
    private static final int WEAPON_W = HOTBAR_W;

    private static final float[] CARDINAL_YAWS = {0f, 45f, 90f, 135f, 180f, -135f, -90f, -45f};
    private static final String[] CARDINAL_LABELS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    private static final Identifier PB_CUSTOM_TAG_ID = Identifier.of("pointblank", "custom_tag");

    private static final String[] AMMO_KEYS = {
            "ammo", "GunCurrentAmmoCount", "CurrentAmmo", "ammoCount", "Ammo", "Bullets", "bullets", "mag"
    };
    private static final String[] MAX_AMMO_KEYS = {
            "GunMaxAmmo", "MaxAmmo", "maxAmmo", "magSize", "MagSize", "max_ammo"
    };
    private static final String[] RESERVE_AMMO_KEYS = {
            "GunReserveAmmo", "ReserveAmmo", "reserveAmmo", "AmmoReserve", "reserve", "Reserve"
    };
    private static final String[] FIRE_MODE_KEYS = {
            "GunFireMode", "FireMode", "fireMode", "fire_mode"
    };

    private static final int COL_BG = 0xB8070B0D;
    private static final int COL_BORDER = 0x80263338;
    private static final int COL_ACCENT = 0xFF2EFF7A;
    private static final int COL_DMZ_LIME = 0xFFA6F028;
    private static final int COL_CYAN = 0xFF27B2FF;
    private static final int COL_GOLD = 0xFFFFC826;
    private static final int COL_AMBER = 0xFFFF9900;
    private static final int COL_BLUE = 0xFF3A7EFF;
    private static final int COL_PURPLE = 0xFF9B5CFF;
    private static final int COL_LIGHT_PURPLE = 0xFFC084FC;
    private static final int COL_RED = 0xFFFF3636;
    private static final int COL_EMPTY_ICON = 0x7762737D;
    private static final int COL_HP_TRAIL = 0xBBFF4D4D;

    // Hotbar swap micro-animation state
    private static int lastSelectedSlot = -1;
    private static long lastSwapMs = 0L;
    private static int lastSwapDir = 1;

    // Smooth 3D visor inertia state
    private static long prevFrameMs = 0L;
    private static float prevYaw = 0.0f;
    private static float prevPitch = 0.0f;
    private static float swayX = 0.0f;
    private static float swayY = 0.0f;
    private static float bobPhase = 0.0f;
    private static boolean swayInit = false;

    // Cached dynamic lookup for Point Blank's custom_tag component (zero hard mod dependency)
    private static boolean pbLookupDone = false;
    private static ComponentType<?> pbCustomTagType = null;

    // Auto-calibrated peak magazine capacity per gun instance ("lid") or item ID
    private static final Map<String, Integer> PEAK_MAG_CACHE = new HashMap<>();

    private record AmmoInfo(int current, Integer max, Integer reserve, String fireMode,
                            boolean hasSuppressor, boolean hasLaser) {}

    private TacticalHudRenderer() {}

    public static void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null) return;
        if (client.options.hudHidden) return;

        ClientPlayerEntity player = client.player;
        TextRenderer tr = client.textRenderer;
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();

        updateVisorSway(player, tickDelta);

        float bobY = 0.0f;
        if (VISOR_CURVE_ENABLED && VISOR_SWAY_STRENGTH > 0.0f && player.isOnGround() && !CombatTracker.isDowned()) {
            double hSpeed = Math.hypot(player.getVelocity().x, player.getVelocity().z);
            float moveAmt = MathHelper.clamp((float) (hSpeed * 4.5), 0.0f, 1.0f);
            bobY = (float) Math.sin(bobPhase) * 0.65f * moveAmt * VISOR_SWAY_STRENGTH;
        }

        float offX = VISOR_CURVE_ENABLED ? swayX : 0.0f;
        float offY = VISOR_CURVE_ENABLED ? (swayY + bobY) : 0.0f;
        float dynYaw = MathHelper.clamp(offX * 0.30f, -2.0f, 2.0f);
        float dynPitch = MathHelper.clamp(-offY * 0.25f, -1.5f, 1.5f);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

        // Fullscreen vignette & center combat feedback stay strictly flat/pixel-locked
        renderDamageVignette(context, sw, sh);

        // Top-left minimap
        int mapX = 10 + Math.round(offX * 0.5f);
        int mapY = 10 + Math.round(offY * 0.5f);
        renderInVisorPlane(context, sw, sh,
                mapX + MINIMAP_SIZE * 0.5f, mapY + MINIMAP_SIZE * 0.5f,
                VISOR_MINIMAP_YAW + dynYaw * 0.6f, -3.0f + dynPitch * 0.6f,
                0.0f, 0.0f,
                () -> MinimapRenderer.render(context, client, mapX, mapY, MINIMAP_SIZE, tickDelta));

        // Top-center compass (curves gently along top visor rim)
        int compCx = sw / 2 + Math.round(offX * 0.6f);
        int compY = 10 + Math.round(offY * 0.4f);
        renderInVisorPlane(context, sw, sh,
                compCx, compY + 7.0f,
                dynYaw * 0.45f, VISOR_TOP_PITCH + dynPitch * 0.6f,
                0.0f, 0.0f,
                () -> renderCompass(context, tr, player, compCx, compY, tickDelta));

        // Bottom-left operator rig + gear strip (wraps inward around left margin)
        int cardX = 10;
        int cardY = sh - CARD_H - 10;
        renderInVisorPlane(context, sw, sh,
                cardX, cardY + CARD_H * 0.5f,
                6.5f + dynYaw, VISOR_BOT_PITCH + dynPitch,
                offX, offY,
                () -> {
                    renderOperatorPanel(context, tr, player, cardX, cardY);
                    renderGearStrip(context, tr, player, cardX + CARD_W + 6, cardY + CARD_H - GEAR_SLOT_H);
                });

        // Bottom-right weapon block + offhand pill + mini hotbar (wraps inward around right margin)
        int rightX = sw - 10;
        int bottomY = sh - 10;
        renderInVisorPlane(context, sw, sh,
                rightX, bottomY - 24.0f,
                -VISOR_SIDE_YAW + dynYaw, VISOR_BOT_PITCH + dynPitch,
                offX, offY,
                () -> renderWeaponAndHotbar(context, tr, player, rightX, bottomY, tickDelta));

        // Dead-center aim feedback stays locked to exact crosshair pixels
        renderDirectionalDamageArcs(context, player, sw / 2.0f, sh / 2.0f);
        renderHitmarker(context, sw / 2, sh / 2);
        renderStatusBanner(context, tr, sw / 2, sh / 2);

        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    // --- 3D CURVED VISOR PROJECTION + PARALLAX INERTIA + Z-FIGHTING ELIMINATION ---
    private static void updateVisorSway(ClientPlayerEntity player, float tickDelta) {
        long now = System.currentTimeMillis();
        float yaw = player.getYaw(tickDelta);
        float pitch = player.getPitch(tickDelta);

        if (!swayInit || player.age < 5 || prevFrameMs == 0L) {
            swayInit = true;
            prevFrameMs = now;
            prevYaw = yaw;
            prevPitch = pitch;
            swayX = 0.0f;
            swayY = 0.0f;
            return;
        }

        float dt = (now - prevFrameMs) / 1000.0f;
        prevFrameMs = now;
        if (dt <= 0.0f || dt > 0.25f) {
            prevYaw = yaw;
            prevPitch = pitch;
            return;
        }

        float dYaw = MathHelper.wrapDegrees(yaw - prevYaw);
        float dPitch = pitch - prevPitch;
        prevYaw = yaw;
        prevPitch = pitch;

        float targetX = MathHelper.clamp(-dYaw * 0.42f, -4.5f, 4.5f) * VISOR_SWAY_STRENGTH;
        float targetY = MathHelper.clamp(-dPitch * 0.34f, -3.2f, 3.2f) * VISOR_SWAY_STRENGTH;

        float damp = 1.0f - (float) Math.exp(-dt * 11.0f);
        swayX = MathHelper.lerp(damp, swayX, targetX);
        swayY = MathHelper.lerp(damp, swayY, targetY);

        float bobRate = player.isSprinting() ? 11.5f : 7.2f;
        bobPhase += dt * bobRate;
        if (bobPhase > 628.3f) bobPhase -= 628.3f;
    }

    private static void renderInVisorPlane(DrawContext context, int sw, int sh,
                                           float pivotX, float pivotY,
                                           float yawDeg, float pitchDeg,
                                           float offsetX, float offsetY,
                                           Runnable drawAction) {
        if (!VISOR_CURVE_ENABLED) {
            drawAction.run();
            return;
        }

        // Flush previous orthographic batch before switching projection matrix
        context.draw();
        Matrix4f prevProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorter prevSorter = RenderSystem.getVertexSorting();
        float mvZ = RenderSystem.getModelViewMatrix().m32();

        float cx = Math.max(1.0f, sw * 0.5f);
        float cy = Math.max(1.0f, sh * 0.5f);
        float dist = Math.max(620.0f, sw * 1.42f);

        // Column-major perspective projection matching GUI screen coordinates 1:1 at z = 0
        // Uses vanilla 10000f depth span and handles mvZ = 0 or mvZ = -11000 cleanly.
        Matrix4f persp = new Matrix4f().set(
                1.0f / cx, 0.0f,        0.0f,            0.0f,
                0.0f,      -1.0f / cy,  0.0f,            0.0f,
                0.0f,      0.0f,        -1.0f / 10000f,  -1.0f / dist,
                -1.0f,     1.0f,        mvZ / 10000f,    (mvZ + dist) / dist
        );

        MatrixStack matrices = context.getMatrices();
        RenderSystem.setProjectionMatrix(persp, VertexSorter.BY_Z);
        // Pin all coplanar 2D quads/text/minimap layers to exact depth 0.5 so tilted planes NEVER Z-fight.
        GL11.glDepthRange(0.5, 0.5);
        matrices.push();
        try {
            matrices.translate(pivotX + offsetX, pivotY + offsetY, 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yawDeg));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitchDeg));
            matrices.translate(-pivotX, -pivotY, 0.0f);
            drawAction.run();
            context.draw();
        } finally {
            matrices.pop();
            GL11.glDepthRange(0.0, 1.0);
            RenderSystem.setProjectionMatrix(prevProj, prevSorter);
        }
    }

    // Soft floating depth shadow drawn behind panels on the visor plane
    private static void drawVisorShadow(DrawContext context, int x0, int y0, int x1, int y1, int color) {
        MatrixStack m = context.getMatrices();
        m.push();
        try {
            m.translate(0.0f, 0.0f, -3.0f);
            context.fill(x0 + 2, y0 + 2, x1 + 2, y1 + 2, color);
        } finally {
            m.pop();
        }
    }

    // Renders 3D items in depth band [0.1, 0.45] (strictly in front of 2D panel at 0.5)
    // while keeping full internal 3D self-occlusion and compensating drawItem's +150 Z push.
    private static void drawItemCurved(DrawContext context, ItemStack stack, int x, int y) {
        if (!VISOR_CURVE_ENABLED) {
            context.drawItem(stack, x, y);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            return;
        }

        context.draw();
        GL11.glDepthRange(0.1, 0.45);
        MatrixStack m = context.getMatrices();
        m.push();
        try {
            m.translate(0.0f, 0.0f, -136.0f);
            context.drawItem(stack, x, y);
            context.draw();
        } finally {
            m.pop();
            GL11.glDepthRange(0.5, 0.5);
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    // Renders flat overlays (cooldowns, durability bars, stack counts) at depth 0.0 (strictly in front of 3D items)
    private static void drawInFrontLayer(DrawContext context, Runnable drawAction) {
        if (!VISOR_CURVE_ENABLED) {
            drawAction.run();
            return;
        }
        context.draw();
        GL11.glDepthRange(0.0, 0.0);
        try {
            drawAction.run();
            context.draw();
        } finally {
            GL11.glDepthRange(0.5, 0.5);
        }
    }

    private static void renderDamageVignette(DrawContext context, int sw, int sh) {
        long elapsed = System.currentTimeMillis() - CombatTracker.getRecentDamageFlashMs();
        if (elapsed < 0 || elapsed >= 420L) return;
        float alpha = (1.0f - elapsed / 420.0f) * 0.42f;
        int col = (Math.round(alpha * 255.0f) << 24) | 0xCC1111;
        int edge = Math.max(12, Math.min(sw, sh) / 14);
        context.fill(0, 0, sw, edge, col);
        context.fill(0, sh - edge, sw, sh, col);
        context.fill(0, edge, edge, sh - edge, col);
        context.fill(sw - edge, edge, sw, sh - edge, col);
    }

    // --- COMPASS WITH SMOOTH EDGE FADES (ZERO CHOPPED LETTERS) ---
    private static void renderCompass(DrawContext context, TextRenderer tr, ClientPlayerEntity player, int cx, int y, float tickDelta) {
        int barW = 196;
        int barH = 14;
        int x = cx - barW / 2;

        drawVisorShadow(context, x, y, x + barW, y + barH, 0x44000000);
        context.fill(x, y, x + barW, y + barH, COL_BG);
        context.fill(x, y, x + barW, y + 1, 0x33FFFFFF);
        context.fill(x, y + barH - 1, x + barW, y + barH, COL_BORDER);

        float yaw = player.getYaw(tickDelta);
        int heading = Math.round(((yaw + 180.0f) % 360.0f + 360.0f) % 360.0f) % 360;
        float pxPerDeg = barW / 120.0f;

        context.enableScissor(x + 2, y - 6, x + barW - 2, y + barH + 6);
        try {
            for (int deg = -180; deg <= 180; deg += 15) {
                float diff = MathHelper.wrapDegrees(deg - yaw);
                float absDiff = Math.abs(diff);
                if (absDiff > 58.0f) continue;
                float edgeFade = MathHelper.clamp((58.0f - absDiff) / 18.0f, 0.0f, 1.0f);
                int tAlpha = Math.round(edgeFade * 102.0f);
                if (tAlpha < 10) continue;
                int tx = Math.round(cx + diff * pxPerDeg);
                context.fill(tx, y + barH - 4, tx + 1, y + barH - 1, (tAlpha << 24) | 0x8AA0A8);
            }
            for (int i = 0; i < CARDINAL_YAWS.length; i++) {
                float diff = MathHelper.wrapDegrees(CARDINAL_YAWS[i] - yaw);
                float absDiff = Math.abs(diff);
                if (absDiff > 56.0f) continue;
                float edgeFade = MathHelper.clamp((56.0f - absDiff) / 18.0f, 0.0f, 1.0f);
                int alpha = Math.round(edgeFade * 255.0f);
                if (alpha < 14) continue;
                int tx = Math.round(cx + diff * pxPerDeg);
                String lbl = CARDINAL_LABELS[i];
                int lw = tr.getWidth(lbl);
                int rgb = lbl.equals("N") ? 0x2EFF7A : 0xE6EEF2;
                context.drawText(tr, lbl, tx - lw / 2, y + 3, (alpha << 24) | rgb, false);
            }
        } finally {
            context.disableScissor();
        }

        // Edge fades drawn after scissor flush so they blend cleanly over labels
        int fadeW = 14;
        for (int i = 0; i < fadeW; i++) {
            float t = 1.0f - (i / (float) fadeW);
            int a = Math.round(t * 210.0f);
            int c = (a << 24) | 0x070B0D;
            context.fill(x + i, y, x + i + 1, y + barH - 1, c);
            context.fill(x + barW - 1 - i, y, x + barW - i, y + barH - 1, c);
        }

        context.fill(cx - 1, y, cx + 1, y + 3, COL_ACCENT);
        String hStr = String.format(Locale.ROOT, "%03d", heading);
        int hw = tr.getWidth(hStr);
        drawVisorShadow(context, cx - hw / 2 - 4, y + barH + 1, cx + hw / 2 + 4, y + barH + 11, 0x3D000000);
        context.fill(cx - hw / 2 - 4, y + barH + 1, cx + hw / 2 + 4, y + barH + 11, COL_BG);
        context.drawText(tr, hStr, cx - hw / 2, y + barH + 2, COL_ACCENT, false);
    }

    // --- DMZ BOTTOM-LEFT SINGLE OPERATOR CARD ---
    private static void renderOperatorPanel(DrawContext context, TextRenderer tr, ClientPlayerEntity player, int x, int y) {
        int armorType = CombatTracker.getArmorType();
        int accentCol = armorType > 0 ? getVestPrimaryColor(armorType) : COL_ACCENT;

        drawVisorShadow(context, x, y, x + CARD_W, y + CARD_H, 0x55000000);

        int slices = 20;
        for (int i = 0; i < slices; i++) {
            int sx0 = x + (CARD_W * i) / slices;
            int sx1 = x + (CARD_W * (i + 1)) / slices;
            float t = i / (float) (slices - 1);
            int alpha = Math.round(MathHelper.lerp(t, 214.0f, 88.0f));
            int topAlpha = Math.round(MathHelper.lerp(t, 128.0f, 18.0f));
            context.fill(sx0, y, sx1, y + CARD_H, (alpha << 24) | 0x070B0E);
            context.fill(sx0, y, sx1, y + 1, (topAlpha << 24) | 0x526B78);
        }

        context.fill(x + 2, y + 1, x + 64, y + 2, 0x1EFFFFFF);
        context.fill(x, y, x + 2, y + CARD_H, accentCol);
        context.fill(x + 2, y + CARD_H - 1, x + CARD_W, y + CARD_H, 0x881A252B);

        if (armorType == 7) {
            context.fill(x + 2, y + 1, x + 48, y + CARD_H - 1, 0x18FFA800);
        }

        int px = x + 5;
        int py = y + 6;
        context.fill(px - 1, py - 1, px + 27, py + 27, 0xDD030608);
        SkinTextures skin = player.getSkinTextures();
        if (skin != null) {
            PlayerSkinDrawer.draw(context, skin, px, py, 26);
        } else {
            context.fill(px, py, px + 26, py + 26, 0xFF1A2226);
        }

        context.fill(px - 1, py - 1, px + 4, py, accentCol);
        context.fill(px - 1, py - 1, px, py + 4, accentCol);

        drawSelfReviveBadge(context, px + 19, py + 19, hasSelfRevive(player), CombatTracker.isDowned());

        float noise = CombatTracker.getNoiseLevel(player);
        int nx = px;
        int ny = py + 29;
        int nw = 26;
        context.fill(nx, ny, nx + nw, ny + 2, 0xCC0E1519);
        int nFill = Math.round(nw * noise);
        int nCol = noise > 0.72f ? COL_RED : (noise > 0.42f ? COL_GOLD : COL_ACCENT);
        if (nFill > 0) context.fill(nx, ny, nx + nFill, ny + 2, nCol);

        int rx = x + 36;
        int rEnd = x + CARD_W - 6;

        drawRoundedBadgeOne(context, rx, y + 6, COL_DMZ_LIME, 0xFF0A1205);

        String tagStr = "";
        int tagColor = 0xFF7D8C93;
        if (CombatTracker.isGelRegenActive()) {
            float pulse = 0.60f + 0.40f * (float) Math.sin(System.currentTimeMillis() * 0.009);
            tagStr = "▲ REGEN";
            tagColor = (Math.round(pulse * 255.0f) << 24) | 0x2EFF7A;
        } else if (armorType > 0) {
            tagStr = formatShortVestTag(CombatTracker.getVestLabel());
            tagColor = getVestPrimaryColor(armorType);
        }

        int tagW = tagStr.isEmpty() ? 0 : tr.getWidth(tagStr);
        if (!tagStr.isEmpty()) {
            context.drawText(tr, tagStr, rEnd - tagW, y + 7, tagColor, true);
        }

        int nameX = rx + 12;
        int maxNameW = Math.max(24, (tagStr.isEmpty() ? rEnd : (rEnd - tagW - 5)) - nameX);
        String name = trimToWidth(tr, player.getName().getString(), maxNameW);
        context.drawText(tr, name, nameX, y + 7, 0xFFFFFFFF, true);

        drawMiniVestIcon(context, rx, y + 19, armorType, armorType > 0 ? getVestPrimaryColor(armorType) : COL_EMPTY_ICON);
        int barX = rx + 12;
        int barW = rEnd - barX;
        renderArmorPlateRow(context, barX, y + 20, barW);

        float maxHp = Math.max(1.0f, player.getMaxHealth());
        float curHp = MathHelper.clamp(player.getHealth(), 0.0f, maxHp);
        float trailHp = MathHelper.clamp(CombatTracker.getTrailingHealth(), curHp, maxHp);
        boolean lowHp = (curHp / maxHp <= 0.30f);
        float hpPulse = lowHp ? (0.68f + 0.32f * (float) Math.sin(System.currentTimeMillis() * 0.012)) : 1.0f;

        drawMedCrossIcon(context, rx + 1, y + 29, lowHp ? modulateRgb(COL_RED, hpPulse) : 0xFFDCE6EC);

        int hpY = y + 30;
        int hpH = 5;
        context.fill(barX - 1, hpY - 1, barX + barW + 1, hpY + hpH + 1, 0xAA040709);
        context.fill(barX, hpY, barX + barW, hpY + hpH, 0xC810161B);

        int trailW = Math.round(barW * (trailHp / maxHp));
        int fillW = Math.round(barW * (curHp / maxHp));
        if (trailW > fillW) {
            context.fill(barX + fillW, hpY, barX + trailW, hpY + hpH, COL_HP_TRAIL);
        }
        if (fillW > 0) {
            int hpBody = lowHp ? modulateRgb(COL_RED, hpPulse) : 0xFFF2F5F7;
            int hpShade = lowHp ? modulateRgb(0xFFB51818, hpPulse) : 0xFFD0D8DC;
            context.fill(barX, hpY, barX + fillW, hpY + hpH, hpBody);
            context.fill(barX, hpY + hpH - 1, barX + fillW, hpY + hpH, hpShade);
        }
    }

    private static String formatShortVestTag(String raw) {
        if (raw == null) return "";
        String s = safeStrip(raw).trim().toUpperCase(Locale.ROOT);
        if (s.isEmpty() || s.equals("NO VEST") || s.equals("NONE")) return "";
        return switch (s) {
            case "TEMPERED" -> "TEMP";
            case "3.5-PLATE", "3.5 PLATE" -> "3.5P";
            case "3-PLATE", "3 PLATE" -> "3P";
            case "2-PLATE", "2 PLATE" -> "2P";
            case "1-PLATE", "1 PLATE" -> "1P";
            case "STEALTH" -> "STLTH";
            case "STANDARD" -> "STD";
            default -> (s.length() > 6 ? s.substring(0, 6) : s);
        };
    }

    // --- WARZONE/DMZ ARCHED ARMOR PLATES (COMPACT REGULAR 1P/2P VS FULL TEMPERED/3.5P) ---
    private static void renderArmorPlateRow(DrawContext context, int x, int y, int totalW) {
        int maxPlates = CombatTracker.getMaxPlates();
        int armorType = CombatTracker.getArmorType();
        if (maxPlates <= 0 || armorType <= 0) {
            context.fill(x, y + 4, x + totalW, y + 6, 0x550E161B);
            context.fill(x, y + 4, x + totalW, y + 5, 0x22FFFFFF);
            return;
        }

        int gap = 2;
        boolean isTempered = CombatTracker.isTempered();
        boolean is35 = CombatTracker.isThreePointFive();
        boolean gelPulse = CombatTracker.isGelRegenActive();
        long now = System.currentTimeMillis();
        float pulse = gelPulse ? (0.76f + 0.24f * (float) Math.sin(now * 0.01)) : 1.0f;

        boolean compactRegular = !isTempered && !is35 && maxPlates < 3;
        int unitSlotW = (totalW - gap * 2) / 3;
        int usableW = totalW - gap * (maxPlates - 1);

        float totalCap = Math.max(1.0f, CombatTracker.getArmorMaxHp());
        float remHp = CombatTracker.getArmorHp();
        float remTrail = CombatTracker.getTrailingArmor();

        int curX = x;
        for (int i = 0; i < maxPlates; i++) {
            float slotCap = Math.max(0.01f, CombatTracker.getSlotCapacity(i));
            int slotW;
            if (compactRegular) {
                slotW = unitSlotW;
            } else {
                slotW = (i == maxPlates - 1)
                        ? (x + totalW - curX)
                        : Math.round(usableW * (slotCap / totalCap));
            }

            boolean reinforcedGold = isTempered || (is35 && i == 2);
            int legW = MathHelper.clamp((slotW - 2) / 8, 2, 5);
            int innerX = curX + 1;
            int innerW = Math.max(1, slotW - 2);

            float slotTrail = MathHelper.clamp(remTrail, 0.0f, slotCap);
            float slotHp = MathHelper.clamp(remHp, 0.0f, slotCap);
            remTrail -= slotTrail;
            remHp -= slotHp;

            int trailW = Math.round(innerW * (slotTrail / slotCap));
            int fillW = Math.round(innerW * (slotHp / slotCap));

            if (slotW >= 12) {
                drawArchedPlateFill(context, curX, y, slotW, legW, innerX, innerX + innerW,
                        0x33FFFFFF, 0xBA0C1319, 0xCC090F14);
            } else {
                context.fill(curX + 1, y + 1, curX + slotW - 1, y + 6, 0xBA0C1319);
            }

            if (trailW > fillW) {
                int tL = innerX + fillW;
                int tR = innerX + trailW;
                if (slotW >= 12) {
                    drawArchedPlateFill(context, curX, y, slotW, legW, tL, tR,
                            0xE0FFFFFF, 0xC8FFFFFF, 0xA8FFFFFF);
                } else {
                    context.fill(tL, y + 1, tR, y + 6, 0xC8FFFFFF);
                }
            }

            if (fillW > 0) {
                int fL = innerX;
                int fR = innerX + fillW;

                if (reinforcedGold) {
                    fillClipped(context, curX + 1, y - 1, curX + slotW - 1, y, fL, fR, 0x44FFA800);
                    fillClipped(context, curX, y + 4, curX + 1 + legW, y + 7, fL, fR, 0x33FFA800);
                    fillClipped(context, curX + slotW - 1 - legW, y + 4, curX + slotW, y + 7, fL, fR, 0x33FFA800);

                    if (slotW >= 12) {
                        drawArchedPlateFill(context, curX, y, slotW, legW, fL, fR,
                                0xFFFFF3B0, COL_GOLD, COL_AMBER);
                    } else {
                        context.fill(fL, y + 1, fR, y + 6, COL_GOLD);
                    }
                } else {
                    int base = getVestPrimaryColor(armorType);
                    int body = gelPulse ? modulateRgb(base, pulse) : base;
                    int topSheen = lerpColor(body, 0xFFFFFFFF, 0.48f);
                    int botShade = modulateRgb(body, 0.68f);

                    if (slotW >= 12) {
                        drawArchedPlateFill(context, curX, y, slotW, legW, fL, fR,
                                topSheen, body, botShade);
                        if (gelPulse && slotHp < slotCap && fillW >= 4) {
                            float sweep = (now % 900L) / 900.0f;
                            int sx = fL + Math.round(sweep * (fillW - 3));
                            drawArchedPlateFill(context, curX, y, slotW, legW, sx, sx + 3,
                                    0x99E8FFF2, 0x88E8FFF2, 0x77E8FFF2);
                        }
                    } else {
                        context.fill(fL, y + 1, fR, y + 6, body);
                    }
                }
            }

            int borderCol = reinforcedGold ? 0xE6331D00 : 0xDD04070A;
            if (slotW >= 12) {
                drawArchedPlateBorder(context, curX, y, slotW, legW, borderCol);
            } else {
                context.fill(curX, y, curX + slotW, y + 7, borderCol);
            }

            curX += slotW + gap;
        }
    }

    private static void drawArchedPlateFill(DrawContext ctx, int ox, int sy, int sw, int legW,
                                            int clipL, int clipR, int topCol, int midCol, int botCol) {
        fillClipped(ctx, ox + 2, sy + 1, ox + sw - 2, sy + 2, clipL, clipR, topCol);
        fillClipped(ctx, ox + 1, sy + 2, ox + sw - 1, sy + 3, clipL, clipR, midCol);
        fillClipped(ctx, ox + 1, sy + 3, ox + sw - 1, sy + 4, clipL, clipR, botCol);
        fillClipped(ctx, ox + 1, sy + 4, ox + 1 + legW, sy + 6, clipL, clipR, botCol);
        fillClipped(ctx, ox + sw - 1 - legW, sy + 4, ox + sw - 1, sy + 6, clipL, clipR, botCol);
    }

    private static void drawArchedPlateBorder(DrawContext ctx, int ox, int sy, int sw, int legW, int col) {
        ctx.fill(ox + 2, sy, ox + sw - 2, sy + 1, col);
        ctx.fill(ox + 1, sy + 1, ox + 2, sy + 2, col);
        ctx.fill(ox + sw - 2, sy + 1, ox + sw - 1, sy + 2, col);
        ctx.fill(ox, sy + 2, ox + 1, sy + 6, col);
        ctx.fill(ox + sw - 1, sy + 2, ox + sw, sy + 6, col);
        ctx.fill(ox + 1 + legW, sy + 4, ox + sw - 1 - legW, sy + 5, col);
        ctx.fill(ox + 1 + legW, sy + 5, ox + 2 + legW, sy + 6, col);
        ctx.fill(ox + sw - 2 - legW, sy + 5, ox + sw - 1 - legW, sy + 6, col);
        ctx.fill(ox + 1, sy + 6, ox + 1 + legW, sy + 7, col);
        ctx.fill(ox + sw - 1 - legW, sy + 6, ox + sw - 1, sy + 7, col);
    }

    private static void fillClipped(DrawContext ctx, int x0, int y0, int x1, int y1,
                                    int clipL, int clipR, int color) {
        int cx0 = Math.max(x0, clipL);
        int cx1 = Math.min(x1, clipR);
        if (cx1 > cx0 && y1 > y0) {
            ctx.fill(cx0, y0, cx1, y1, color);
        }
    }

    // --- DMZ BOTTOM-LEFT EQUIPMENT STRIP: [HELMET | VEST | BOOTS | PLATES] ---
    private static void renderGearStrip(DrawContext context, TextRenderer tr, ClientPlayerEntity player, int startX, int y) {
        int slotCount = 4;
        int totalW = slotCount * GEAR_SLOT_W + (slotCount - 1) * GEAR_SLOT_GAP;

        drawVisorShadow(context, startX - 2, y - 2, startX + totalW + 2, y + GEAR_SLOT_H + 2, 0x4E000000);
        context.fill(startX - 2, y - 2, startX + totalW + 2, y + GEAR_SLOT_H + 2, 0x7A060A0D);

        renderEquipSlot(
                context, player, EquipmentSlot.HEAD, startX, y,
                CombatTracker.getHelmetTier(), CombatTracker.getHelmetDurPct(), true
        );
        renderVestSlot(context, startX + (GEAR_SLOT_W + GEAR_SLOT_GAP), y);
        renderEquipSlot(
                context, player, EquipmentSlot.FEET, startX + 2 * (GEAR_SLOT_W + GEAR_SLOT_GAP), y,
                CombatTracker.getBootsTier(), CombatTracker.getBootsDurPct(), false
        );
        renderPlateReserveSlot(context, tr, player, startX + 3 * (GEAR_SLOT_W + GEAR_SLOT_GAP), y);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    private static void renderEquipSlot(DrawContext context, ClientPlayerEntity player, EquipmentSlot slot,
                                        int sx, int sy, int tier, int durPct, boolean isHelmet) {
        boolean equipped = tier > 0;
        int tierCol = equipped ? getGearTierColor(tier) : COL_EMPTY_ICON;

        context.fill(sx, sy, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0xBB070C10);
        context.fill(sx, sy, sx + GEAR_SLOT_W, sy + 1, equipped ? tierCol : 0x552A3942);
        context.fill(sx, sy + GEAR_SLOT_H - 1, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0x771E2A30);

        if (equipped) {
            ItemStack stack = player.getEquippedStack(slot);
            if (stack != null && !stack.isEmpty()) {
                drawItemCurved(context, stack, sx + 4, sy + 4);
            } else if (isHelmet) {
                drawEmptyHelmetIcon(context, sx + 6, sy + 8, tierCol);
            } else {
                drawEmptyBootsIcon(context, sx + 6, sy + 8, tierCol);
            }

            if (durPct >= 0) {
                drawInFrontLayer(context, () -> {
                    int barX = sx + 3;
                    int barY = sy + GEAR_SLOT_H - 5;
                    int barW = GEAR_SLOT_W - 6;
                    context.fill(barX, barY, barX + barW, barY + 2, 0xCC0D1418);
                    int fillW = Math.round(barW * (durPct / 100.0f));
                    int dCol = durPct <= 25 ? COL_RED : (durPct <= 55 ? COL_GOLD : COL_ACCENT);
                    if (fillW > 0) context.fill(barX, barY, barX + fillW, barY + 2, dCol);
                });
            }
        } else if (isHelmet) {
            drawEmptyHelmetIcon(context, sx + 6, sy + 9, COL_EMPTY_ICON);
        } else {
            drawEmptyBootsIcon(context, sx + 6, sy + 9, COL_EMPTY_ICON);
        }
    }

    private static void renderVestSlot(DrawContext context, int sx, int sy) {
        int armType = CombatTracker.getArmorType();
        boolean hasVest = armType > 0;
        int vestCol = hasVest ? getVestPrimaryColor(armType) : COL_EMPTY_ICON;

        context.fill(sx, sy, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0xBB070C10);
        if (armType == 7) {
            context.fill(sx, sy, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0x1AFFA800);
        }
        context.fill(sx, sy, sx + GEAR_SLOT_W, sy + 1, hasVest ? vestCol : 0x552A3942);
        context.fill(sx, sy + GEAR_SLOT_H - 1, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0x771E2A30);

        drawLargeVestIcon(context, sx + 6, sy + 6, armType, vestCol);

        if (hasVest) {
            float maxHp = Math.max(1.0f, CombatTracker.getArmorMaxHp());
            float pct = MathHelper.clamp(CombatTracker.getArmorHp() / maxHp, 0.0f, 1.0f);
            int barX = sx + 3;
            int barY = sy + GEAR_SLOT_H - 5;
            int barW = GEAR_SLOT_W - 6;
            context.fill(barX, barY, barX + barW, barY + 2, 0xCC0D1418);
            int fillW = Math.round(barW * pct);
            if (fillW > 0) context.fill(barX, barY, barX + fillW, barY + 2, vestCol);
        }
    }

    private static void renderPlateReserveSlot(DrawContext context, TextRenderer tr, ClientPlayerEntity player, int sx, int sy) {
        int plates = countPlates(player);
        boolean hasAny = plates > 0;
        boolean lowPlateAlert = !hasAny && CombatTracker.getArmorType() > 0;

        int iconCol = hasAny ? COL_CYAN : (lowPlateAlert ? 0x99FF5555 : COL_EMPTY_ICON);
        int topCol = hasAny ? COL_CYAN : (lowPlateAlert ? 0xCCFF4444 : 0x552A3942);

        context.fill(sx, sy, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0xBB070C10);
        context.fill(sx, sy, sx + GEAR_SLOT_W, sy + 1, topCol);
        context.fill(sx, sy + GEAR_SLOT_H - 1, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0x771E2A30);

        drawPlateStackIcon(context, sx + 6, sy + 4, iconCol);

        int textCol;
        if (hasAny) {
            textCol = 0xFFFFFFFF;
        } else if (lowPlateAlert) {
            float p = 0.72f + 0.28f * (float) Math.sin(System.currentTimeMillis() * 0.006);
            textCol = modulateRgb(0xFFFF5555, p);
        } else {
            textCol = 0xFF6B7C86;
        }

        String cnt = String.valueOf(plates);
        int cw = tr.getWidth(cnt);
        context.drawText(tr, cnt, sx + (GEAR_SLOT_W - cw) / 2, sy + 18, textCol, true);
    }

    // --- BOTTOM-RIGHT: DMZ WEAPON PANEL + OFFHAND PEEK + MINI HOTBAR STRIP ---
    private static void renderWeaponAndHotbar(DrawContext context, TextRenderer tr, ClientPlayerEntity player,
                                              int rightX, int bottomY, float tickDelta) {
        long now = System.currentTimeMillis();
        int selected = MathHelper.clamp(player.getInventory().selectedSlot, 0, HOTBAR_SLOTS - 1);

        if (lastSelectedSlot == -1 || player.age < 5) {
            lastSelectedSlot = selected;
        } else if (selected != lastSelectedSlot) {
            lastSwapDir = (selected > lastSelectedSlot) ? 1 : -1;
            lastSelectedSlot = selected;
            lastSwapMs = now;
        }

        float swapT = MathHelper.clamp((now - lastSwapMs) / 150.0f, 0.0f, 1.0f);
        float easeOut = 1.0f - (1.0f - swapT) * (1.0f - swapT);
        int slideX = Math.round((1.0f - easeOut) * lastSwapDir * 6.0f);
        float flashAlpha = (1.0f - swapT);

        int hbX = rightX - HOTBAR_W;
        int hbY = bottomY - HOTBAR_H;
        int wpBottom = hbY - 5;

        renderWeaponPanel(context, tr, player, rightX + slideX, wpBottom, flashAlpha, tickDelta);

        ItemStack offhand = player.getOffHandStack();
        if (!offhand.isEmpty()) {
            renderOffhandPill(context, tr, player, offhand, (rightX - WEAPON_W) - 26, wpBottom - 22, tickDelta);
        }

        renderHotbarStrip(context, tr, player, hbX, hbY, selected, tickDelta);
    }

    private static void renderWeaponPanel(DrawContext context, TextRenderer tr, ClientPlayerEntity player,
                                          int rightX, int bottomY, float flashAlpha, float tickDelta) {
        ItemStack main = player.getMainHandStack();
        AmmoInfo ammo = extractAmmoInfo(main);
        long now = System.currentTimeMillis();

        int h;
        int railColor;
        String subLabel = null;
        int subColor = 0xFF8AA0AA;
        float barRatio = -1.0f;
        int barColor = COL_ACCENT;
        boolean emptyMag = false;
        boolean lowMag = false;
        int totalCount = 0;

        if (main.isEmpty()) {
            h = 24;
            railColor = 0xCC7B99A6;
        } else if (ammo != null) {
            h = 38;
            emptyMag = ammo.current <= 0;
            lowMag = emptyMag || (ammo.max != null && ammo.max > 0
                    ? ammo.current <= Math.max(1, Math.round(ammo.max * 0.25f))
                    : ammo.current <= 5);
            boolean warn = !lowMag && ammo.max != null && ammo.max > 0
                    && ammo.current <= Math.round(ammo.max * 0.45f);
            if (lowMag) {
                float p = 0.65f + 0.35f * (float) Math.sin(now * 0.014);
                railColor = modulateRgb(COL_RED, p);
                barColor = railColor;
            } else if (warn) {
                railColor = COL_GOLD;
                barColor = COL_GOLD;
            } else {
                railColor = COL_ACCENT;
                barColor = COL_ACCENT;
            }
            barRatio = emptyMag ? 0.0f
                    : (ammo.max != null && ammo.max > 0
                    ? MathHelper.clamp(ammo.current / (float) ammo.max, 0.0f, 1.0f)
                    : 1.0f);
        } else {
            h = 30;
            String lowName = safeStrip(main.getName().getString()).toLowerCase(Locale.ROOT);
            totalCount = countMatchingItems(player, main);

            if (main.isOf(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE) || lowName.contains("armor plate")) {
                railColor = COL_CYAN;
                subLabel = "BALLISTIC PLATE";
                subColor = COL_CYAN;
            } else if (main.isOf(Items.BREEZE_ROD) && lowName.contains("self-revive")) {
                railColor = COL_GOLD;
                subLabel = "ADRENALINE STIM";
                subColor = COL_GOLD;
            } else if (lowName.contains("medkit") || lowName.contains("bandage")
                    || lowName.contains("ifak") || lowName.contains("first aid")) {
                railColor = COL_ACCENT;
                subLabel = "FIELD MEDICAL";
                subColor = COL_ACCENT;
            } else if (main.isDamageable()) {
                int maxD = Math.max(1, main.getMaxDamage());
                float pct = MathHelper.clamp(1.0f - main.getDamage() / (float) maxD, 0.0f, 1.0f);
                int pctInt = Math.round(pct * 100.0f);
                barRatio = pct;
                barColor = pctInt <= 25 ? COL_RED : (pctInt <= 55 ? COL_GOLD : COL_ACCENT);
                railColor = pctInt <= 25 ? COL_RED : COL_ACCENT;
                subLabel = "CONDITION " + pctInt + "%";
                subColor = barColor;
            } else {
                railColor = COL_ACCENT;
                subLabel = main.getMaxCount() > 1 ? "UTILITY KIT" : "EQUIPPED";
                subColor = 0xFF8AA0AA;
            }

            float cd = player.getItemCooldownManager().getCooldownProgress(main.getItem(), tickDelta);
            if (cd > 0.0f) {
                barRatio = 1.0f - MathHelper.clamp(cd, 0.0f, 1.0f);
                barColor = COL_CYAN;
                railColor = COL_CYAN;
            }
        }

        int x = rightX - WEAPON_W;
        int y = bottomY - h;

        drawVisorShadow(context, x + 28, y, rightX, y + h, 0x4A000000);

        int slices = 20;
        for (int i = 0; i < slices; i++) {
            int sx0 = x + (WEAPON_W * i) / slices;
            int sx1 = x + (WEAPON_W * (i + 1)) / slices;
            float t = i / (float) (slices - 1);
            int alpha = Math.round(MathHelper.lerp(t, 36.0f, 220.0f));
            int topAlpha = Math.round(MathHelper.lerp(t, 0.0f, 128.0f));
            int botAlpha = Math.round(MathHelper.lerp(t, 0.0f, 152.0f));
            context.fill(sx0, y, sx1, y + h, (alpha << 24) | 0x070B0E);
            if (topAlpha > 4) context.fill(sx0, y, sx1, y + 1, (topAlpha << 24) | 0x486270);
            if (botAlpha > 4) context.fill(sx0, y + h - 1, sx1, y + h, (botAlpha << 24) | 0x1A252B);
        }

        context.fill(rightX - 66, y + 1, rightX - 2, y + 2, 0x1CFFFFFF);
        int sheenCol = (Math.round(24.0f + flashAlpha * 38.0f) << 24) | (railColor & 0x00FFFFFF);
        context.fill(rightX - 38, y + 1, rightX - 2, y + h - 1, sheenCol);
        context.fill(rightX - 2, y, rightX, y + h, railColor);

        // --- STATE 1: SLIM UNARMED STRIP ---
        if (main.isEmpty()) {
            drawUnarmedFistIcon(context, rightX - 17, y + 7, 0xFFDCE6EC);

            String stanceStr;
            int stanceCol;
            if (CombatTracker.isDowned()) {
                stanceStr = "DOWNED";
                stanceCol = COL_RED;
            } else if (player.isCrawling() || player.isInSwimmingPose()) {
                stanceStr = "PRONE";
                stanceCol = COL_GOLD;
            } else if (player.isSneaking()) {
                stanceStr = "CROUCH";
                stanceCol = COL_ACCENT;
            } else if (player.isSprinting()) {
                stanceStr = "SPRINT";
                stanceCol = COL_CYAN;
            } else {
                stanceStr = "STAND";
                stanceCol = 0xFF93AAB5;
            }

            drawStanceIcon(context, rightX - 32, y + 7, player, stanceCol);
            context.drawText(tr, "UNARMED", x + 10, y + 8, 0xFFE6EEF2, true);
            int sw = tr.getWidth(stanceStr);
            context.drawText(tr, stanceStr, rightX - 38 - sw, y + 8, stanceCol, false);
            return;
        }

        // Lifted-slate framed 20x20 live item icon box
        int iconBoxX = rightX - 25;
        int iconBoxY = y + (h - 20) / 2;
        context.fill(iconBoxX, iconBoxY, iconBoxX + 20, iconBoxY + 20, 0xCC1B262D);
        context.fill(iconBoxX, iconBoxY, iconBoxX + 20, iconBoxY + 10, 0x16FFFFFF);
        context.fill(iconBoxX, iconBoxY, iconBoxX + 20, iconBoxY + 1, 0x66405561);
        context.fill(iconBoxX, iconBoxY + 19, iconBoxX + 20, iconBoxY + 20, 0x66405561);
        context.fill(iconBoxX, iconBoxY, iconBoxX + 1, iconBoxY + 20, 0x66405561);
        context.fill(iconBoxX + 19, iconBoxY, iconBoxX + 20, iconBoxY + 20, 0x66405561);
        context.fill(iconBoxX, iconBoxY, iconBoxX + 4, iconBoxY + 1, railColor);
        context.fill(iconBoxX, iconBoxY, iconBoxX + 1, iconBoxY + 4, railColor);
        context.fill(iconBoxX + 16, iconBoxY + 19, iconBoxX + 20, iconBoxY + 20, railColor);
        context.fill(iconBoxX + 19, iconBoxY + 16, iconBoxX + 20, iconBoxY + 20, railColor);

        drawItemCurved(context, main, iconBoxX + 2, iconBoxY + 2);

        int leftX = x + 10;
        int textRight = iconBoxX - 6;
        String itemName = safeStrip(main.getName().getString()).toUpperCase(Locale.ROOT);

        // --- STATE 2: WEAPON WITH AMMO DATA (POINT BLANK OR GENERIC NBT) ---
        if (ammo != null) {
            int pillW = 0;
            String badgeTxt = emptyMag ? "EMPTY" : (lowMag ? "RELOAD" : ammo.fireMode);
            if (badgeTxt != null && !badgeTxt.isEmpty()) {
                int bw = tr.getWidth(badgeTxt);
                pillW = bw + 8;
                int mx = textRight - bw - 5;
                int my = y + 5;
                int pillBg = lowMag ? 0xDD280707 : 0xAA0D1519;
                int pillFg = lowMag ? 0xFFFFE5E5 : 0xFFEAF2F5;
                context.fill(mx, my, mx + bw + 5, my + 10, pillBg);
                context.fill(mx, my + 9, mx + bw + 5, my + 10, railColor);
                context.drawText(tr, badgeTxt, mx + 3, my + 1, pillFg, false);
            }

            int maxNameW = Math.max(30, (textRight - pillW) - leftX);
            context.drawText(tr, trimToWidth(tr, itemName, maxNameW), leftX, y + 6, 0xFFEAF2F5, true);

            drawAmmoTicks(context, leftX, y + 21, lowMag ? railColor : 0xFF9FB8C4);
            int attX = leftX + 12;
            if (ammo.hasSuppressor) {
                attX += drawMicroTag(context, tr, "SUPP", attX, y + 21, 0xFF7AD4B4, 0xAA0B1816) + 3;
            }
            if (ammo.hasLaser) {
                drawMicroTag(context, tr, "LSR", attX, y + 21, COL_ACCENT, 0xAA0A1912);
            }

            int baseBottom = y + h - 7;
            int reserveEnd = textRight;
            if (ammo.reserve != null) {
                String resStr = "/" + ammo.reserve;
                int rw = tr.getWidth(resStr);
                context.drawText(tr, resStr, reserveEnd - rw, baseBottom - 7, 0xFF8AA0AA, true);
                reserveEnd -= (rw + 2);
            }

            String magStr = String.valueOf(ammo.current);
            float magScale = 1.5f;
            int magW = Math.round(tr.getWidth(magStr) * magScale);
            int magCol = lowMag ? railColor : 0xFFFFFFFF;
            MatrixStack matrices = context.getMatrices();
            matrices.push();
            try {
                matrices.translate(reserveEnd - magW, baseBottom - 7.0f * magScale, 0.0f);
                matrices.scale(magScale, magScale, 1.0f);
                context.drawText(tr, magStr, 0, 0, magCol, true);
            } finally {
                matrices.pop();
            }

            if (barRatio >= 0.0f) {
                int bw = textRight - leftX;
                int by = y + h - 4;
                context.fill(leftX, by, leftX + bw, by + 2, 0xAA0C1317);
                int fillW = Math.round(bw * barRatio);
                if (fillW > 0) context.fill(leftX, by, leftX + fillW, by + 2, barColor);
            }
            return;
        }

        // --- STATE 3: NON-GUN UTILITY / PLATE / STIM / MELEE ---
        String countStr = (totalCount > 1) ? ("×" + totalCount) : null;
        int countW = (countStr != null) ? tr.getWidth(countStr) : 0;
        int maxNameW = Math.max(30, textRight - leftX - (countW > 0 ? countW + 6 : 0));
        context.drawText(tr, trimToWidth(tr, itemName, maxNameW), leftX, y + 6, 0xFFEAF2F5, true);
        if (countStr != null) {
            context.drawText(tr, countStr, textRight - countW, y + 6, 0xFFFFFFFF, true);
        }
        if (subLabel != null) {
            context.drawText(tr, subLabel, leftX, y + 17, subColor, false);
        }

        if (barRatio >= 0.0f) {
            int bw = textRight - leftX;
            int by = y + h - 4;
            context.fill(leftX, by, leftX + bw, by + 2, 0xAA0C1317);
            int fillW = Math.round(bw * barRatio);
            if (fillW > 0) context.fill(leftX, by, leftX + fillW, by + 2, barColor);
        }
    }

    private static int drawMicroTag(DrawContext context, TextRenderer tr, String label, int x, int y, int fg, int bg) {
        float scale = 0.625f;
        int rawW = tr.getWidth(label);
        int boxW = Math.round(rawW * scale) + 4;
        context.fill(x, y, x + boxW, y + 7, bg);
        context.fill(x, y + 6, x + boxW, y + 7, modulateRgb(fg, 0.7f));
        MatrixStack m = context.getMatrices();
        m.push();
        try {
            m.translate(x + 2, y + 1.0f, 0.0f);
            m.scale(scale, scale, 1.0f);
            context.drawText(tr, label, 0, 0, fg, false);
        } finally {
            m.pop();
        }
        return boxW;
    }

    private static void renderOffhandPill(DrawContext context, TextRenderer tr, ClientPlayerEntity player,
                                          ItemStack offhand, int x, int y, float tickDelta) {
        drawVisorShadow(context, x, y, x + 22, y + 22, 0x4A000000);
        context.fill(x, y, x + 22, y + 22, 0xCC182228);
        context.fill(x, y, x + 1, y + 22, COL_ACCENT);
        context.fill(x + 1, y, x + 22, y + 1, 0x663A4E59);
        context.fill(x + 1, y + 21, x + 22, y + 22, 0x77233138);

        drawItemCurved(context, offhand, x + 3, y + 3);

        float cd = player.getItemCooldownManager().getCooldownProgress(offhand.getItem(), tickDelta);
        if (cd > 0.0f || offhand.getCount() > 1) {
            drawInFrontLayer(context, () -> {
                if (cd > 0.0f) {
                    int cdH = Math.max(1, Math.round(16 * MathHelper.clamp(cd, 0.0f, 1.0f)));
                    context.fill(x + 3, y + 3 + (16 - cdH), x + 19, y + 19, 0x8827B2FF);
                }
                if (offhand.getCount() > 1) {
                    drawMiniCount(context, tr, offhand.getCount(), x + 20, y + 20, 0xFFFFFFFF);
                }
            });
        }
    }

    private static void renderHotbarStrip(DrawContext context, TextRenderer tr, ClientPlayerEntity player,
                                          int startX, int y, int selected, float tickDelta) {
        drawVisorShadow(context, startX - 2, y - 3, startX + HOTBAR_W + 2, y + HOTBAR_H + 1, 0x4E000000);
        context.fill(startX - 2, y - 3, startX + HOTBAR_W + 2, y + HOTBAR_H + 1, 0x84060A0D);

        for (int i = 0; i < HOTBAR_SLOTS; i++) {
            int sx = startX + i * (HB_SLOT_SIZE + HB_SLOT_GAP);
            ItemStack st = player.getInventory().getStack(i);
            boolean active = (i == selected);
            boolean occupied = !st.isEmpty();

            int tileY = active ? (y - 2) : y;
            int bgCol = active ? 0xE212231B : (occupied ? 0xB8111A20 : 0x7A091015);

            context.fill(sx, tileY, sx + HB_SLOT_SIZE, tileY + HB_SLOT_SIZE, bgCol);
            if (active) {
                context.fill(sx, tileY, sx + HB_SLOT_SIZE, tileY + HB_SLOT_SIZE, 0x242EFF7A);
                context.fill(sx, tileY, sx + HB_SLOT_SIZE, tileY + 1, COL_ACCENT);
                context.fill(sx, tileY + HB_SLOT_SIZE - 1, sx + HB_SLOT_SIZE, tileY + HB_SLOT_SIZE, 0x662EFF7A);
                context.fill(sx, tileY, sx + 1, tileY + HB_SLOT_SIZE, 0x442EFF7A);
                context.fill(sx + HB_SLOT_SIZE - 1, tileY, sx + HB_SLOT_SIZE, tileY + HB_SLOT_SIZE, 0x442EFF7A);
            } else {
                int topBorder = occupied ? 0x66405561 : 0x443A4E59;
                int sideBorder = occupied ? 0x4033444E : 0x2E2E404A;
                context.fill(sx, tileY, sx + HB_SLOT_SIZE, tileY + 1, topBorder);
                context.fill(sx, tileY + HB_SLOT_SIZE - 1, sx + HB_SLOT_SIZE, tileY + HB_SLOT_SIZE, sideBorder);
                context.fill(sx, tileY, sx + 1, tileY + HB_SLOT_SIZE, sideBorder);
                context.fill(sx + HB_SLOT_SIZE - 1, tileY, sx + HB_SLOT_SIZE, tileY + HB_SLOT_SIZE, sideBorder);
            }

            if (occupied) {
                drawItemCurved(context, st, sx, tileY);

                float cd = player.getItemCooldownManager().getCooldownProgress(st.getItem(), tickDelta);
                boolean showDur = st.isDamageable() && st.getDamage() > 0;
                boolean needOverlay = !active || cd > 0.0f || showDur || st.getCount() > 1;

                if (needOverlay) {
                    drawInFrontLayer(context, () -> {
                        if (!active) {
                            context.fill(sx, tileY, sx + HB_SLOT_SIZE, tileY + HB_SLOT_SIZE, 0x3805090C);
                        }
                        if (cd > 0.0f) {
                            int cdH = Math.max(1, Math.round(HB_SLOT_SIZE * MathHelper.clamp(cd, 0.0f, 1.0f)));
                            context.fill(sx, tileY + (HB_SLOT_SIZE - cdH), sx + HB_SLOT_SIZE, tileY + HB_SLOT_SIZE, 0x8827B2FF);
                        }
                        if (showDur) {
                            float pct = MathHelper.clamp(1.0f - st.getDamage() / (float) Math.max(1, st.getMaxDamage()), 0.0f, 1.0f);
                            int barW = HB_SLOT_SIZE - 2;
                            int fillW = Math.round(barW * pct);
                            int dCol = pct <= 0.25f ? COL_RED : (pct <= 0.55f ? COL_GOLD : COL_ACCENT);
                            context.fill(sx + 1, tileY + HB_SLOT_SIZE - 2, sx + 1 + barW, tileY + HB_SLOT_SIZE - 1, 0xCC060A0D);
                            if (fillW > 0) {
                                context.fill(sx + 1, tileY + HB_SLOT_SIZE - 2, sx + 1 + fillW, tileY + HB_SLOT_SIZE - 1, dCol);
                            }
                        }
                        if (st.getCount() > 1) {
                            drawMiniCount(context, tr, st.getCount(), sx + HB_SLOT_SIZE,
                                    tileY + HB_SLOT_SIZE - (showDur ? 2 : 0),
                                    active ? 0xFFFFFFFF : 0xFFC6D4DB);
                        }
                    });
                }
            }

            int railY = y + HB_SLOT_SIZE + 1;
            if (active) {
                context.fill(sx, railY - 1, sx + HB_SLOT_SIZE, railY, 0x382EFF7A);
                context.fill(sx, railY, sx + HB_SLOT_SIZE, railY + 2, COL_ACCENT);
            } else {
                context.fill(sx, railY, sx + HB_SLOT_SIZE, railY + 2, occupied ? 0x997B909C : 0x52364750);
            }
        }

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    private static void drawMiniCount(DrawContext context, TextRenderer tr, int count, int rightX, int bottomY, int color) {
        String txt = count > 99 ? "99+" : String.valueOf(count);
        float scale = 0.625f;
        int tw = tr.getWidth(txt);
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        try {
            matrices.translate(rightX - tw * scale, bottomY - 7.5f * scale, VISOR_CURVE_ENABLED ? 0.0f : 30.0f);
            matrices.scale(scale, scale, 1.0f);
            context.drawText(tr, txt, 0, 0, color, true);
        } finally {
            matrices.pop();
        }
    }

    // --- PIXEL-ART TACTICAL ICONS ---
    private static void drawUnarmedFistIcon(DrawContext ctx, int x, int y, int col) {
        int shade = modulateRgb(col, 0.65f);
        ctx.fill(x + 1, y + 1, x + 9, y + 5, col);
        ctx.fill(x + 3, y + 1, x + 4, y + 3, 0xAA070B0E);
        ctx.fill(x + 5, y + 1, x + 6, y + 3, 0xAA070B0E);
        ctx.fill(x + 7, y + 1, x + 8, y + 3, 0xAA070B0E);
        ctx.fill(x, y + 3, x + 2, y + 6, col);
        ctx.fill(x + 2, y + 5, x + 8, y + 8, shade);
        ctx.fill(x + 2, y + 8, x + 8, y + 9, COL_ACCENT);
    }

    private static void drawStanceIcon(DrawContext ctx, int x, int y, ClientPlayerEntity player, int col) {
        if (CombatTracker.isDowned() || player.isCrawling() || player.isInSwimmingPose()) {
            ctx.fill(x + 7, y + 5, x + 9, y + 7, col);
            ctx.fill(x + 2, y + 6, x + 7, y + 8, col);
            ctx.fill(x, y + 7, x + 2, y + 8, col);
        } else if (player.isSneaking()) {
            ctx.fill(x + 3, y + 2, x + 5, y + 4, col);
            ctx.fill(x + 2, y + 4, x + 6, y + 7, col);
            ctx.fill(x + 2, y + 7, x + 4, y + 9, col);
            ctx.fill(x + 5, y + 7, x + 7, y + 9, col);
        } else if (player.isSprinting()) {
            ctx.fill(x + 5, y, x + 7, y + 2, col);
            ctx.fill(x + 3, y + 2, x + 7, y + 5, col);
            ctx.fill(x + 1, y + 5, x + 3, y + 8, col);
            ctx.fill(x + 5, y + 5, x + 8, y + 9, col);
        } else {
            ctx.fill(x + 3, y, x + 5, y + 2, col);
            ctx.fill(x + 2, y + 2, x + 6, y + 6, col);
            ctx.fill(x + 2, y + 6, x + 3, y + 9, col);
            ctx.fill(x + 5, y + 6, x + 6, y + 9, col);
        }
    }

    private static void drawRoundedBadgeOne(DrawContext ctx, int x, int y, int bgCol, int fgCol) {
        ctx.fill(x + 1, y, x + 8, y + 9, bgCol);
        ctx.fill(x, y + 1, x + 9, y + 8, bgCol);
        ctx.fill(x + 4, y + 2, x + 5, y + 7, fgCol);
        ctx.fill(x + 3, y + 3, x + 4, y + 4, fgCol);
        ctx.fill(x + 3, y + 6, x + 6, y + 7, fgCol);
    }

    private static void drawSelfReviveBadge(DrawContext ctx, int x, int y, boolean hasStim, boolean downed) {
        int ring = downed ? COL_RED : (hasStim ? COL_GOLD : 0x8835454E);
        int fill = downed ? 0xEE240707 : (hasStim ? 0xEE1C1404 : 0xCC0D1418);
        int cross = downed ? 0xFFFF6666 : (hasStim ? 0xFFFFE066 : 0x8852636C);

        ctx.fill(x + 1, y, x + 8, y + 9, ring);
        ctx.fill(x, y + 1, x + 9, y + 8, ring);
        ctx.fill(x + 2, y + 1, x + 7, y + 8, fill);
        ctx.fill(x + 1, y + 2, x + 8, y + 7, fill);
        ctx.fill(x + 4, y + 2, x + 5, y + 7, cross);
        ctx.fill(x + 2, y + 4, x + 7, y + 5, cross);
    }

    private static void drawMedCrossIcon(DrawContext ctx, int x, int y, int col) {
        ctx.fill(x + 2, y, x + 5, y + 7, col);
        ctx.fill(x, y + 2, x + 7, y + 5, col);
    }

    private static void drawMiniVestIcon(DrawContext ctx, int x, int y, int armorType, int col) {
        if (armorType == 7) {
            ctx.fill(x, y, x + 9, y + 8, 0x33FFA800);
        }
        ctx.fill(x + 1, y, x + 3, y + 2, col);
        ctx.fill(x + 6, y, x + 8, y + 2, col);
        ctx.fill(x + 1, y + 1, x + 8, y + 7, col);
        ctx.fill(x + 2, y + 7, x + 7, y + 8, col);
        ctx.fill(x + 3, y, x + 6, y + 2, 0xCC06090B);
        if (armorType > 0) {
            int centerCol = lerpColor(col, 0xFFFFFFFF, 0.35f);
            ctx.fill(x + 2, y + 3, x + 7, y + 6, centerCol);
            if (armorType == 7) {
                ctx.fill(x + 3, y + 4, x + 6, y + 5, 0xFFFFF3B0);
            } else if (armorType == 3 || armorType == 6) {
                ctx.fill(x + 4, y + 4, x + 5, y + 5, 0xFF0A2414);
            } else if (armorType == 4) {
                ctx.fill(x + 2, y + 2, x + 7, y + 3, 0xFFFFFFFF);
            }
        }
    }

    private static void drawLargeVestIcon(DrawContext ctx, int x, int y, int armorType, int col) {
        if (armorType == 7) {
            ctx.fill(x - 1, y + 1, x + 13, y + 12, 0x33FFA800);
        }
        int shell = armorType > 0 ? modulateRgb(col, 0.55f) : col;
        ctx.fill(x + 1, y, x + 4, y + 3, shell);
        ctx.fill(x + 8, y, x + 11, y + 3, shell);
        ctx.fill(x + 1, y + 2, x + 11, y + 11, shell);
        ctx.fill(x + 2, y + 11, x + 10, y + 12, shell);
        ctx.fill(x, y + 6, x + 1, y + 9, shell);
        ctx.fill(x + 11, y + 6, x + 12, y + 9, shell);
        ctx.fill(x + 4, y + 2, x + 8, y + 3, 0xDD070C10);

        if (armorType > 0) {
            if (armorType == 8) {
                ctx.fill(x + 3, y + 4, x + 6, y + 9, COL_LIGHT_PURPLE);
                ctx.fill(x + 6, y + 4, x + 9, y + 9, COL_GOLD);
            } else {
                ctx.fill(x + 3, y + 4, x + 9, y + 9, col);
                ctx.fill(x + 3, y + 4, x + 9, y + 5, lerpColor(col, 0xFFFFFFFF, 0.45f));
            }
            if (armorType == 7) {
                ctx.fill(x + 4, y + 6, x + 8, y + 7, 0xFFFFF3B0);
            } else if (armorType == 3 || armorType == 6) {
                ctx.fill(x + 5, y + 5, x + 7, y + 8, 0xFFE8FFF2);
                ctx.fill(x + 4, y + 6, x + 8, y + 7, 0xFFE8FFF2);
            } else if (armorType == 4) {
                ctx.fill(x + 2, y + 3, x + 10, y + 4, 0xFFFFFFFF);
            }
        }
    }

    private static void drawEmptyHelmetIcon(DrawContext ctx, int x, int y, int col) {
        ctx.fill(x + 3, y, x + 9, y + 1, col);
        ctx.fill(x + 2, y + 1, x + 10, y + 2, col);
        ctx.fill(x + 1, y + 2, x + 11, y + 7, col);
        ctx.fill(x + 1, y + 7, x + 4, y + 9, col);
        ctx.fill(x + 8, y + 5, x + 12, y + 6, lerpColor(col, 0xFFFFFFFF, 0.2f));
        ctx.fill(x + 6, y + 4, x + 10, y + 6, 0xCC070C10);
    }

    private static void drawEmptyBootsIcon(DrawContext ctx, int x, int y, int col) {
        ctx.fill(x + 2, y, x + 6, y + 6, col);
        ctx.fill(x + 2, y + 6, x + 10, y + 9, col);
        ctx.fill(x + 9, y + 7, x + 11, y + 9, col);
        ctx.fill(x + 1, y + 9, x + 11, y + 10, modulateRgb(col, 0.65f));
        ctx.fill(x + 5, y + 2, x + 6, y + 3, 0xCC070C10);
        ctx.fill(x + 5, y + 4, x + 6, y + 5, 0xCC070C10);
    }

    private static void drawPlateStackIcon(DrawContext ctx, int x, int y, int col) {
        int back = modulateRgb(col, 0.62f);
        ctx.fill(x + 2, y, x + 7, y + 1, back);
        ctx.fill(x + 1, y + 1, x + 8, y + 7, back);
        ctx.fill(x + 5, y + 2, x + 10, y + 3, col);
        ctx.fill(x + 4, y + 3, x + 11, y + 9, col);
        ctx.fill(x + 5, y + 3, x + 10, y + 4, lerpColor(col, 0xFFFFFFFF, 0.45f));
        ctx.fill(x + 7, y + 5, x + 8, y + 7, 0x99070C10);
    }

    private static void drawAmmoTicks(DrawContext ctx, int x, int y, int col) {
        for (int i = 0; i < 3; i++) {
            int bx = x + i * 3;
            ctx.fill(bx, y + 1, bx + 2, y + 6, col);
            ctx.fill(bx, y, bx + 1, y + 1, 0xFFFFFFFF);
        }
    }

    // --- CENTER COMBAT FEEDBACK (FLAT, PIXEL-LOCKED TO CROSSHAIR) ---
    private static void renderDirectionalDamageArcs(DrawContext context, ClientPlayerEntity player, float cx, float cy) {
        long now = System.currentTimeMillis();
        double yawRad = Math.toRadians(player.getYaw());
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double rx = -Math.cos(yawRad);
        double rz = -Math.sin(yawRad);

        for (CombatTracker.DamageArc arc : CombatTracker.getDamageArcs()) {
            if (!arc.directional) continue;
            float progress = (now - arc.startMs) / (float) arc.durationMs;
            if (progress < 0.0f || progress >= 1.0f) continue;

            float alpha = (1.0f - progress);
            int col = (Math.round(alpha * 225.0f) << 24) | 0xFF2B2B;

            double forwardDot = arc.worldDirX * fx + arc.worldDirZ * fz;
            double rightDot = arc.worldDirX * rx + arc.worldDirZ * rz;
            float deg = (float) Math.toDegrees(Math.atan2(rightDot, forwardDot));

            MatrixStack matrices = context.getMatrices();
            matrices.push();
            try {
                matrices.translate(cx, cy, 0.0f);
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(deg));
                context.fill(-12, -46, 12, -43, col);
                context.fill(-6, -48, 6, -46, col);
            } finally {
                matrices.pop();
            }
        }
    }

    private static void renderHitmarker(DrawContext context, int cx, int cy) {
        CombatTracker.HitType type = CombatTracker.getActiveHitType();
        if (type == CombatTracker.HitType.NONE) return;

        long elapsed = System.currentTimeMillis() - CombatTracker.getHitStartMs();
        long dur = (type == CombatTracker.HitType.KILL) ? 380L : 220L;
        if (elapsed < 0 || elapsed >= dur) return;

        float t = elapsed / (float) dur;
        int alpha = Math.round((1.0f - t) * 255.0f);
        int rgb = switch (type) {
            case ARMOR -> 0x3CD6FF;
            case TEMPERED_OR_ARMORED -> 0xFFC940;
            case ARMOR_CRACK -> 0x4CE8FF;
            case KILL -> 0xFF2E2E;
            default -> 0xFFFFFF;
        };
        int col = (alpha << 24) | rgb;
        int outline = (Math.round(alpha * 0.65f) << 24);

        int gap = (type == CombatTracker.HitType.ARMOR_CRACK) ? 5 : 4;
        int len = (type == CombatTracker.HitType.KILL || type == CombatTracker.HitType.ARMOR_CRACK) ? 6 : 4;

        MatrixStack matrices = context.getMatrices();
        matrices.push();
        try {
            matrices.translate(cx, cy, 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(45.0f));
            drawSymArm(context, -(gap + len), -gap, true, col, outline);
            drawSymArm(context, gap, gap + len, true, col, outline);
            drawSymArm(context, -(gap + len), -gap, false, col, outline);
            drawSymArm(context, gap, gap + len, false, col, outline);

            if (type == CombatTracker.HitType.KILL || type == CombatTracker.HitType.ARMOR_CRACK) {
                int g2 = gap + len + 2;
                int l2 = 2;
                drawSymArm(context, -(g2 + l2), -g2, true, col, outline);
                drawSymArm(context, g2, g2 + l2, true, col, outline);
                drawSymArm(context, -(g2 + l2), -g2, false, col, outline);
                drawSymArm(context, g2, g2 + l2, false, col, outline);
            }
        } finally {
            matrices.pop();
        }
    }

    private static void drawSymArm(DrawContext context, int start, int end, boolean vertical, int col, int outline) {
        if (vertical) {
            context.fill(-1, start - 1, 2, end + 1, outline);
            context.fill(0, start, 1, end, col);
        } else {
            context.fill(start - 1, -1, end + 1, 2, outline);
            context.fill(start, 0, end, 1, col);
        }
    }

    private static void renderStatusBanner(DrawContext context, TextRenderer tr, int cx, int cy) {
        if (CombatTracker.isDowned()) {
            int timer = CombatTracker.getDownedTimerSeconds();
            int hpPct = CombatTracker.getDownedHpPercent();
            String tStr = (timer >= 999) ? "∞" : (timer + "s");
            String msg = "DOWNED  " + tStr + "  |  HP " + hpPct + "%";
            int mw = tr.getWidth(msg);
            int bx = cx - mw / 2 - 8;
            int by = cy + 32;
            context.fill(bx, by, bx + mw + 16, by + 18, 0xCC180606);
            context.fill(bx, by, bx + mw + 16, by + 1, COL_RED);
            context.drawText(tr, msg, cx - mw / 2, by + 4, 0xFFFFE5E5, false);

            int barW = mw + 16;
            context.fill(bx, by + 15, bx + barW, by + 18, 0xFF280A0A);
            int fillW = Math.round(barW * (hpPct / 100.0f));
            if (fillW > 0) context.fill(bx, by + 15, bx + fillW, by + 18, COL_RED);
            return;
        }

        if (CombatTracker.isArmorCrackActive()) {
            String msg = "ARMOR CRACKED";
            int mw = tr.getWidth(msg);
            int bx = cx - mw / 2 - 6;
            int by = cy + 34;
            context.fill(bx, by, bx + mw + 12, by + 13, 0xBB07161C);
            context.fill(bx, by + 12, bx + mw + 12, by + 13, COL_CYAN);
            context.drawText(tr, msg, cx - mw / 2, by + 3, COL_CYAN, false);
        }
    }

    // --- POINT BLANK + GENERIC AMMO EXTRACTION (ZERO HARD DEPENDENCY) ---
    private static AmmoInfo extractAmmoInfo(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        try {
            NbtCompound nbt = extractPointBlankNbt(stack);
            boolean isPointBlank = (nbt != null);

            if (nbt == null) {
                NbtComponent custom = stack.get(DataComponentTypes.CUSTOM_DATA);
                if (custom != null) nbt = custom.copyNbt();
            }
            if (nbt == null) return null;

            Integer cur = findIntKey(nbt, AMMO_KEYS);
            if (cur == null) return null;
            int ammoVal = Math.max(0, cur);

            Integer max = findIntKey(nbt, MAX_AMMO_KEYS);
            if (max == null || max <= 0) {
                String key = (isPointBlank && nbt.contains("lid", NbtElement.LONG_TYPE))
                        ? ("lid:" + nbt.getLong("lid"))
                        : ("item:" + Registries.ITEM.getId(stack.getItem()));
                if (PEAK_MAG_CACHE.size() > 256) PEAK_MAG_CACHE.clear();
                max = PEAK_MAG_CACHE.merge(key, ammoVal, Math::max);
                if (max <= 0) max = null;
            }

            Integer reserve = findIntKey(nbt, RESERVE_AMMO_KEYS);
            String mode = findStringKey(nbt, FIRE_MODE_KEYS);
            if ((mode == null || mode.isEmpty()) && isPointBlank) {
                mode = extractPointBlankFireMode(stack);
            }
            if (mode != null && !mode.isEmpty()) {
                mode = mode.toUpperCase(Locale.ROOT).trim();
                if (mode.length() > 5) mode = mode.substring(0, 5);
            }

            boolean hasSuppressor = isPointBlank && hasAttachmentRecursive(nbt, "suppressor", "silencer");
            boolean hasLaser = isPointBlank && hasAttachmentRecursive(nbt, "laser");

            return new AmmoInfo(ammoVal, max, reserve, mode, hasSuppressor, hasLaser);
        } catch (Throwable ignored) {}
        return null;
    }

    private static NbtCompound extractPointBlankNbt(ItemStack stack) {
        if (!pbLookupDone) {
            pbLookupDone = true;
            pbCustomTagType = Registries.DATA_COMPONENT_TYPE.get(PB_CUSTOM_TAG_ID);
        }
        if (pbCustomTagType == null) return null;

        Object raw = getDynamicComponent(stack, pbCustomTagType);
        if (raw == null) return null;
        if (raw instanceof NbtComponent nc) return nc.copyNbt();
        if (raw instanceof NbtCompound compound) return compound;

        for (String name : new String[]{"copyNbt", "getNbt", "nbt", "tag"}) {
            try {
                Method m = raw.getClass().getMethod(name);
                if (m.getParameterCount() == 0 && NbtCompound.class.isAssignableFrom(m.getReturnType())) {
                    return (NbtCompound) m.invoke(raw);
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object getDynamicComponent(ItemStack stack, ComponentType type) {
        return stack.get(type);
    }

    private static boolean hasAttachmentRecursive(NbtCompound tag, String... needles) {
        if (tag == null || !tag.contains("as", NbtElement.LIST_TYPE)) return false;
        NbtList list = tag.getList("as", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) {
            NbtCompound entry = list.getCompound(i);
            if (entry.contains("id", NbtElement.STRING_TYPE)) {
                String id = entry.getString("id").toLowerCase(Locale.ROOT);
                for (String needle : needles) {
                    if (id.contains(needle)) return true;
                }
            }
            if (hasAttachmentRecursive(entry, needles)) return true;
        }
        return false;
    }

    private static Integer findIntKey(NbtCompound nbt, String[] keys) {
        for (String key : keys) {
            if (nbt.contains(key, NbtElement.NUMBER_TYPE)) {
                return nbt.getInt(key);
            }
        }
        return null;
    }

    private static String findStringKey(NbtCompound nbt, String[] keys) {
        for (String key : keys) {
            if (nbt.contains(key, NbtElement.STRING_TYPE)) {
                return nbt.getString(key);
            }
        }
        return null;
    }

    // --- COLOR & INVENTORY HELPERS ---
    private static int getVestPrimaryColor(int armorType) {
        return switch (armorType) {
            case 1 -> 0xFFDCE6EC;
            case 2 -> COL_CYAN;
            case 3, 6 -> 0xFF1FE672;
            case 4 -> COL_BLUE;
            case 5 -> COL_PURPLE;
            case 7 -> COL_GOLD;
            case 8 -> COL_LIGHT_PURPLE;
            default -> 0xFF7D8C93;
        };
    }

    private static int getGearTierColor(int tier) {
        return switch (tier) {
            case 1 -> 0xFFD08D5B;
            case 2 -> 0xFFF5C542;
            case 3 -> 0xFFD0DCE3;
            case 4 -> 0xFF3CD6FF;
            case 5 -> 0xFFA864FF;
            case 6 -> COL_ACCENT;
            default -> COL_EMPTY_ICON;
        };
    }

    private static int modulateRgb(int argb, float factor) {
        int a = (argb >>> 24) & 0xFF;
        int r = MathHelper.clamp(Math.round(((argb >> 16) & 0xFF) * factor), 0, 255);
        int g = MathHelper.clamp(Math.round(((argb >> 8) & 0xFF) * factor), 0, 255);
        int b = MathHelper.clamp(Math.round((argb & 0xFF) * factor), 0, 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int lerpColor(int a, int b, float t) {
        t = MathHelper.clamp(t, 0.0f, 1.0f);
        int aa = (a >>> 24) & 0xFF, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24)
                | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }

    private static boolean hasSelfRevive(ClientPlayerEntity player) {
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack st = player.getInventory().getStack(i);
            if (st.isEmpty()) continue;
            if (st.isOf(Items.BREEZE_ROD)) {
                String stripped = safeStrip(st.getName().getString()).toLowerCase(Locale.ROOT);
                if (stripped.contains("self-revive")) return true;
            }
        }
        return false;
    }

    private static int countPlates(ClientPlayerEntity player) {
        int total = 0;
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack st = player.getInventory().getStack(i);
            if (st.isEmpty()) continue;
            if (st.isOf(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE)) {
                total += st.getCount();
                continue;
            }
            String stripped = safeStrip(st.getName().getString()).toLowerCase(Locale.ROOT);
            if (stripped.contains("armor plate")) {
                total += st.getCount();
            }
        }
        return total;
    }

    private static int countMatchingItems(ClientPlayerEntity player, ItemStack target) {
        int total = 0;
        String targetName = safeStrip(target.getName().getString()).toLowerCase(Locale.ROOT);
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack st = player.getInventory().getStack(i);
            if (st.isEmpty() || !st.isOf(target.getItem())) continue;
            String name = safeStrip(st.getName().getString()).toLowerCase(Locale.ROOT);
            if (name.equals(targetName)) {
                total += st.getCount();
            }
        }
        return total;
    }

    private static String safeStrip(String s) {
        if (s == null) return "";
        String stripped = Formatting.strip(s);
        return stripped != null ? stripped : s;
    }

    private static String trimToWidth(TextRenderer tr, String s, int maxWidth) {
        if (s == null) return "";
        if (tr.getWidth(s) <= maxWidth) return s;
        return tr.trimToWidth(s, Math.max(8, maxWidth - tr.getWidth(".."))) + "..";
    }
}