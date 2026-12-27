package com.project.dmzhud.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.scoreboard.ReadableScoreboardScore;
import net.minecraft.scoreboard.ScoreHolder;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import java.util.List;
import java.util.Locale;

public final class TacticalHudRenderer {

    private static final int NEON_GREEN = 0xFF2EFF7A;
    private static final int NEON_GREEN_DIM = 0x991CD462;
    private static final int PLATE_CYAN = 0xFF3CD6FF;
    private static final int PLATE_BG = 0x9916232B;
    private static final int PANEL_DARK = 0xB8090C0E;
    private static final int PANEL_BORDER = 0x88323B40;
    private static final int TEXT_MUTED = 0xFF9EAAB0;

    private static final String[] CARDINAL_LABELS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
    private static final float[] CARDINAL_YAWS = {0f, 45f, 90f, 135f, 180f, -135f, -90f, -45f};

    private TacticalHudRenderer() {}

    public static void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null || client.options.hudHidden) {
            return;
        }

        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        ClientPlayerEntity player = client.player;
        TextRenderer tr = client.textRenderer;
        long now = System.currentTimeMillis();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        // 1. Subtle screen damage & downed vignettes
        renderVignettes(context, sw, sh, now);

        // 2. Top-left: Minimap (map only + Luck dots) + compact stealth bars below it
        int mapSize = 72;
        MinimapRenderer.render(context, client, 10, 10, mapSize, tickDelta);
        renderStealthMicroPanel(context, tr, client, player, 10, 10 + mapSize + 6, mapSize);

        // 3. Top-center: Tactical compass
        renderCompass(context, tr, player, sw, 8, tickDelta);

        // 4. Top-right: Circular-style Field Upgrade [X] badge (adapted from ref HUD)
        renderFieldUpgradeBadge(context, tr, player, sw - 40, 12);

        // 5. Bottom-left: MW2/DMZ Operator Card (player head, cash, 3 cyan plates, white HP, [G] plate slot)
        renderOperatorPanel(context, tr, client, player, 10, sh - 46);

        // 6. Bottom-right: MW2/DMZ Ammo Corner-Bracket Block + Weapon Card + [Q]/[E] slots
        renderWeaponAndAmmoPanel(context, tr, player, sw, sh);

        // 7. Center: Directional Damage Indicators + Razor-Sharp Hitmarkers
        float cx = sw * 0.5f;
        float cy = sh * 0.5f;
        renderDirectionalDamageArcs(context, player, cx, cy, tickDelta, now);
        renderHitmarker(context, cx, cy, now);

        // 8. Downed alert tag
        if (CombatTracker.isDowned()) {
            float pulse = 0.55f + 0.45f * (float) Math.sin(now * 0.012);
            int a = Math.round(pulse * 255.0f);
            String label = "DOWNED";
            int lw = tr.getWidth(label);
            int bx = Math.round(cx - lw * 0.5f) - 8;
            int by = Math.round(cy + 34);
            context.fill(bx, by, bx + lw + 16, by + 13, (Math.round(pulse * 150.0f) << 24) | 0x3A0505);
            context.drawText(tr, label, bx + 8, by + 3, (a << 24) | 0xFF3B30, true);
        }
    }

    private static void renderVignettes(DrawContext context, int sw, int sh, long now) {
        long sinceDmg = now - CombatTracker.getRecentDamageFlashMs();
        if (sinceDmg >= 0 && sinceDmg < 380L) {
            float alpha = (1.0f - sinceDmg / 380.0f) * 0.36f;
            drawEdgeVignette(context, sw, sh, Math.round(alpha * 255.0f), 0xB80000);
        } else if (CombatTracker.isDowned()) {
            float pulse = 0.20f + 0.16f * (float) Math.sin(now * 0.008);
            drawEdgeVignette(context, sw, sh, Math.round(pulse * 255.0f), 0x8F0000);
        }
    }

    private static void drawEdgeVignette(DrawContext context, int sw, int sh, int alpha, int rgb) {
        int band = 18;
        int outer = (alpha << 24) | rgb;
        int inner = ((alpha / 3) << 24) | rgb;
        context.fillGradient(0, 0, sw, band, outer, inner & 0x00FFFFFF);
        context.fillGradient(0, sh - band, sw, sh, inner & 0x00FFFFFF, outer);
        context.fill(0, 0, 5, sh, inner);
        context.fill(sw - 5, 0, sw, sh, inner);
    }

    private static void renderCompass(DrawContext context, TextRenderer tr, ClientPlayerEntity player,
                                      int sw, int y, float tickDelta) {
        int width = Math.min(200, Math.max(130, sw - 210));
        int height = 14;
        int x = (sw - width) / 2;
        int midX = sw / 2;

        float yaw = player.getYaw(tickDelta);
        float pxPerDeg = width / 120.0f;

        context.fill(x, y, x + width, y + height, PANEL_DARK);
        context.fill(x, y + height, x + width, y + height + 1, 0x552EFF7A);

        context.enableScissor(x + 2, y, x + width - 2, y + height);
        try {
            // Minor 15-degree tick marks
            for (int deg = -180; deg < 180; deg += 15) {
                float diff = MathHelper.wrapDegrees(deg - yaw);
                if (Math.abs(diff) > 65.0f) continue;
                int tx = Math.round(midX + diff * pxPerDeg);
                context.fill(tx, y + 1, tx + 1, y + (deg % 45 == 0 ? 5 : 3), 0x88CFD8DC);
            }

            // Cardinal labels
            for (int i = 0; i < CARDINAL_LABELS.length; i++) {
                float diff = MathHelper.wrapDegrees(CARDINAL_YAWS[i] - yaw);
                if (Math.abs(diff) > 65.0f) continue;
                String lbl = CARDINAL_LABELS[i];
                int tx = Math.round(midX + diff * pxPerDeg) - tr.getWidth(lbl) / 2;
                int col = lbl.length() == 1 ? 0xFFFFFFFF : TEXT_MUTED;
                if ("N".equals(lbl)) col = NEON_GREEN;
                context.drawText(tr, lbl, tx, y + 5, col, false);
            }
        } finally {
            context.disableScissor();
        }

        // Center notch + heading readout (0=N, 90=E, 180=S, 270=W)
        context.fill(midX, y - 1, midX + 1, y + height + 1, NEON_GREEN);
        int heading = Math.round(((yaw + 180.0f) % 360.0f + 360.0f) % 360.0f) % 360;
        String degText = String.format(Locale.ROOT, "%03d°", heading);
        int dw = tr.getWidth(degText);
        context.fill(midX - dw / 2 - 3, y + height + 1, midX + dw / 2 + 4, y + height + 11, 0xA8090C0E);
        context.drawText(tr, degText, midX - dw / 2 + 1, y + height + 2, 0xFFE6ECEF, false);
    }

    private static void renderStealthMicroPanel(DrawContext context, TextRenderer tr, MinecraftClient client,
                                                ClientPlayerEntity player, int x, int y, int w) {
        context.fill(x, y, x + w, y + 18, 0x99090C0E);
        context.fill(x, y, x + 2, y + 18, NEON_GREEN_DIM);

        float noise = CombatTracker.getNoiseLevel(player);
        float light = client.world.getLightLevel(player.getBlockPos()) / 15.0f;

        drawMiniBar(context, tr, "N", x + 5, y + 3, w - 18, noise, noise > 0.65f ? 0xFFFFB74D : NEON_GREEN);
        drawMiniBar(context, tr, "L", x + 5, y + 11, w - 18, light, light > 0.7f ? 0xFFFFD54F : 0xFF81D4FA);
    }

    private static void drawMiniBar(DrawContext context, TextRenderer tr, String label, int x, int y,
                                    int barW, float fill, int color) {
        context.drawText(tr, label, x, y - 1, TEXT_MUTED, false);
        int bx = x + 9;
        context.fill(bx, y + 1, bx + barW, y + 4, 0x661C2428);
        int fw = Math.round(barW * MathHelper.clamp(fill, 0.0f, 1.0f));
        if (fw > 0) context.fill(bx, y + 1, bx + fw, y + 4, color);
    }

    private static void renderFieldUpgradeBadge(DrawContext context, TextRenderer tr, ClientPlayerEntity player,
                                                int x, int y) {
        int s = 26;
        // Circular-beveled gold ring (no Twitch/watermark!)
        context.fill(x + 2, y, x + s - 2, y + s, PANEL_DARK);
        context.fill(x, y + 2, x + s, y + s - 2, PANEL_DARK);
        context.fill(x + 2, y, x + s - 2, y + 1, 0xFFE5A92E);
        context.fill(x + 2, y + s - 1, x + s - 2, y + s, 0xFFE5A92E);
        context.fill(x, y + 2, x + 1, y + s - 2, 0xFFE5A92E);
        context.fill(x + s - 1, y + 2, x + s, y + s - 2, 0xFFE5A92E);

        ItemStack fieldItem = player.getInventory().getStack(8);
        if (!fieldItem.isEmpty()) {
            context.drawItem(fieldItem, x + 5, y + 5);
        } else {
            // Minimal crate icon placeholder when slot 8 is empty
            context.fill(x + 7, y + 10, x + s - 7, y + s - 7, 0xCCDCE2E6);
            context.fill(x + 11, y + 7, x + s - 11, y + 10, 0xCC9EAAB0);
        }

        drawKeyCap(context, tr, "X", x + s / 2, y + s + 2);
    }

    private static void renderOperatorPanel(DrawContext context, TextRenderer tr, MinecraftClient client,
                                            ClientPlayerEntity player, int x, int y) {
        int cardW = 128;
        int cardH = 36;

        // Air bar only when submerged
        if (player.getAir() < player.getMaxAir()) {
            float airPct = MathHelper.clamp(player.getAir() / (float) player.getMaxAir(), 0.0f, 1.0f);
            context.fill(x, y - 6, x + cardW, y - 3, 0x990A0F14);
            context.fill(x, y - 6, x + Math.round(cardW * airPct), y - 3, 0xFF4FC3F7);
        }

        // Translucent gradient backing (adapted from DMZ squad plate)
        context.fill(x, y, x + cardW, y + cardH, PANEL_DARK);
        context.fill(x, y, x + 2, y + cardH, NEON_GREEN);

        // Player head portrait (replaces human face in ref HUD)
        int headX = x + 6;
        int headY = y + 7;
        context.fill(headX - 1, headY - 1, headX + 23, headY + 23, 0xAA1F292E);
        if (player instanceof AbstractClientPlayerEntity acpe && acpe.getSkinTextures() != null && acpe.getSkinTextures().texture() != null) {
            PlayerSkinDrawer.draw(context, acpe.getSkinTextures().texture(), headX, headY, 22);
        } else {
            context.fill(headX, headY, headX + 22, headY + 22, 0xFF28343A);
        }

        // Index badge '1' + username + cash
        int bx = x + 33;
        context.fill(bx, y + 6, bx + 9, y + 15, NEON_GREEN);
        context.drawText(tr, "1", bx + 2, y + 7, 0xFF0A0D0E, false);

        String name = player.getName().getString();
        if (name.length() > 10) name = name.substring(0, 10);
        context.drawText(tr, name, bx + 12, y + 7, 0xFFFFFFFF, true);

        int cash = readScoreboardValue(player, "dmz_cash", "cash", "money", "balance");
        String cashStr = "$" + cash;
        context.drawText(tr, cashStr, x + cardW - tr.getWidth(cashStr) - 5, y + 7, 0xFFB8FFC9, false);

        // 3 Segmented Cyan Armor Plate Bars (absorption first, vanilla armor fallback)
        int barsX = bx;
        int barsW = cardW - 38;
        float maxAbs = Math.max(12.0f, player.getMaxAbsorption());
        float plateVal = player.getAbsorptionAmount() > 0.0f
                ? player.getAbsorptionAmount()
                : (player.getArmor() / 20.0f) * maxAbs;
        float plateTrail = CombatTracker.getTrailingArmor();
        float segCap = maxAbs / 3.0f;
        int segGap = 2;
        int segW = (barsW - segGap * 2) / 3;

        for (int i = 0; i < 3; i++) {
            int sx = barsX + i * (segW + segGap);
            float segFill = MathHelper.clamp((plateVal - i * segCap) / segCap, 0.0f, 1.0f);
            float segTrail = MathHelper.clamp((plateTrail - i * segCap) / segCap, 0.0f, 1.0f);
            context.fill(sx, y + 19, sx + segW, y + 23, PLATE_BG);
            if (segTrail > segFill) {
                context.fill(sx, y + 19, sx + Math.round(segW * segTrail), y + 23, 0xAAFFFFFF);
            }
            if (segFill > 0.0f) {
                context.fill(sx, y + 19, sx + Math.round(segW * segFill), y + 23, PLATE_CYAN);
            }
        }

        // Crisp White Health Bar + Trailing Drain + End Cap
        float maxHp = Math.max(1.0f, player.getMaxHealth());
        float hpPct = MathHelper.clamp(player.getHealth() / maxHp, 0.0f, 1.0f);
        float trailPct = MathHelper.clamp(CombatTracker.getTrailingHealth() / maxHp, 0.0f, 1.0f);
        int hpColor = hpPct < 0.30f ? 0xFFFF453A : (hpPct < 0.55f ? 0xFFFFC145 : 0xFFF4F7F8);

        context.fill(barsX, y + 25, barsX + barsW, y + 30, 0x881B1F22);
        if (trailPct > hpPct) {
            context.fill(barsX, y + 25, barsX + Math.round(barsW * trailPct), y + 30, 0xAAFF453A);
        }
        if (hpPct > 0.0f) {
            context.fill(barsX, y + 25, barsX + Math.round(barsW * hpPct), y + 30, hpColor);
        }
        context.fill(barsX + barsW, y + 24, barsX + barsW + 1, y + 31, 0xCCFFFFFF);

        // Compact [G] Armor Plate Reserve Box beside operator card
        int slotX = x + cardW + 6;
        int slotY = y + 8;
        int plateCount = readPlateCount(player);
        context.fill(slotX, slotY, slotX + 20, slotY + 20, PANEL_DARK);
        context.fill(slotX, slotY, slotX + 20, slotY + 1, PANEL_BORDER);
        // Simple vest/plate icon
        context.fill(slotX + 6, slotY + 5, slotX + 14, slotY + 14, 0xFFE6EEF2);
        context.fill(slotX + 8, slotY + 3, slotX + 12, slotY + 5, 0xFFE6EEF2);
        String pStr = String.valueOf(plateCount);
        context.drawText(tr, pStr, slotX + 19 - tr.getWidth(pStr), slotY + 12, 0xFFFFFFFF, true);
        drawKeyCap(context, tr, "G", slotX + 10, slotY + 22);
    }

    private static void renderWeaponAndAmmoPanel(DrawContext context, TextRenderer tr, ClientPlayerEntity player,
                                                 int sw, int sh) {
        ItemStack main = player.getMainHandStack();
        ItemStack off = player.getOffHandStack();

        String weaponName = main.isEmpty()
                ? "UNARMED"
                : Formatting.strip(main.getName().getString()).toUpperCase(Locale.ROOT);
        if (weaponName.length() > 14) weaponName = weaponName.substring(0, 14);

        int[] ammo = extractAmmoInfo(main); // [mag, reserve], or [-1, -1] if non-gun
        boolean hasAmmo = ammo[0] >= 0;

        // Right-most weapon icon card + [Q] / [E] tactical slots
        int cardW = 54;
        int cardH = 38;
        int cardX = sw - cardW - 10;
        int cardY = sh - cardH - 12;

        context.fill(cardX, cardY, cardX + cardW, cardY + 22, PANEL_DARK);
        context.fill(cardX, cardY, cardX + cardW, cardY + 1, NEON_GREEN_DIM);
        if (!main.isEmpty()) {
            context.drawItem(main, cardX + 19, cardY + 3);
        }
        // Subtle rarity/tier pip
        context.fill(cardX + 3, cardY + 3, cardX + 6, cardY + 6, NEON_GREEN);

        // Tactical [Q] & Lethal [E] mini boxes under weapon card
        int boxW = 25;
        int boxH = 14;
        ItemStack qItem = player.getInventory().getStack(6);
        ItemStack eItem = player.getInventory().getStack(7);
        drawQuickSlot(context, tr, qItem, "Q", cardX, cardY + 24, boxW, boxH);
        drawQuickSlot(context, tr, eItem, "E", cardX + boxW + 4, cardY + 24, boxW, boxH);

        // Ammo corner-bracket block to the left of the weapon card
        int ammoW = 78;
        int ammoH = 38;
        int ammoX = cardX - ammoW - 6;
        int ammoY = cardY;

        context.fill(ammoX, ammoY, ammoX + ammoW, ammoY + ammoH, 0x7A09120D);
        // Subtle corner brackets matching ref HUD
        int brk = 5;
        int bc = 0xAA2EFF7A;
        context.fill(ammoX, ammoY, ammoX + brk, ammoY + 1, bc);
        context.fill(ammoX, ammoY, ammoX + 1, ammoY + brk, bc);
        context.fill(ammoX + ammoW - brk, ammoY, ammoX + ammoW, ammoY + 1, bc);
        context.fill(ammoX + ammoW - 1, ammoY, ammoX + ammoW, ammoY + brk, bc);
        context.fill(ammoX, ammoY + ammoH - 1, ammoX + brk, ammoY + ammoH, bc);
        context.fill(ammoX, ammoY + ammoH - brk, ammoX + 1, ammoY + ammoH, bc);
        context.fill(ammoX + ammoW - brk, ammoY + ammoH - 1, ammoX + ammoW, ammoY + ammoH, bc);
        context.fill(ammoX + ammoW - 1, ammoY + ammoH - brk, ammoX + ammoW, ammoY + ammoH, bc);

        // Big mag readout
        String magText = hasAmmo ? String.valueOf(ammo[0]) : (main.isEmpty() ? "--" : String.valueOf(main.getCount()));
        String resText = hasAmmo && ammo[1] >= 0 ? String.valueOf(ammo[1]) : (off.isEmpty() ? "" : "+" + off.getCount());

        MatrixStack ms = context.getMatrices();
        ms.push();
        ms.translate(ammoX + 8, ammoY + 6, 0.0f);
        ms.scale(1.65f, 1.65f, 1.0f);
        int magColor = (hasAmmo && ammo[0] <= 5) ? 0xFFFF5252 : 0xFFEAFCEB;
        context.drawText(tr, magText, 0, 0, magColor, true);
        ms.pop();

        if (!resText.isEmpty()) {
            context.drawText(tr, resText, ammoX + ammoW - tr.getWidth(resText) - 8, ammoY + 11, TEXT_MUTED, false);
        }

        // Weapon name + fire-mode indicator [B]
        context.drawText(tr, weaponName, ammoX + 8, ammoY + 26, 0xFFDCE4E8, false);
        drawKeyCap(context, tr, "B", ammoX + ammoW / 2, ammoY + ammoH + 2);
    }

    private static void drawQuickSlot(DrawContext context, TextRenderer tr, ItemStack stack,
                                      String key, int x, int y, int w, int h) {
        context.fill(x, y, x + w, y + h, PANEL_DARK);
        context.fill(x, y, x + w, y + 1, PANEL_BORDER);
        String count = stack.isEmpty() ? "00" : String.format(Locale.ROOT, "%02d", Math.min(99, stack.getCount()));
        context.drawText(tr, count, x + (w - tr.getWidth(count)) / 2, y + 3, stack.isEmpty() ? TEXT_MUTED : 0xFFFFFFFF, false);
        drawKeyCap(context, tr, key, x + w / 2, y + h + 2);
    }

    private static void drawKeyCap(DrawContext context, TextRenderer tr, String key, int centerX, int y) {
        int kw = Math.max(9, tr.getWidth(key) + 4);
        int x = centerX - kw / 2;
        context.fill(x, y, x + kw, y + 9, 0xEEEDF2F4);
        context.drawText(tr, key, centerX - tr.getWidth(key) / 2, y + 1, 0xFF0A0D0E, false);
    }

    private static void renderDirectionalDamageArcs(DrawContext context, ClientPlayerEntity player,
                                                    float cx, float cy, float tickDelta, long now) {
        List<CombatTracker.DamageArc> arcs = CombatTracker.getDamageArcs();
        if (arcs.isEmpty()) return;

        double yawRad = Math.toRadians(player.getYaw(tickDelta));
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double rx = -Math.cos(yawRad);
        double rz = -Math.sin(yawRad);

        float radius = 34.0f;
        MatrixStack matrices = context.getMatrices();

        for (CombatTracker.DamageArc arc : arcs) {
            long age = now - arc.startTimeMs;
            if (age < 0 || age >= arc.durationMs) continue;

            double forwardDot = arc.worldDirX * fx + arc.worldDirZ * fz;
            double rightDot = arc.worldDirX * rx + arc.worldDirZ * rz;
            if (!Double.isFinite(forwardDot) || !Double.isFinite(rightDot)) continue;

            float screenAngleRad = (float) Math.atan2(rightDot, forwardDot);
            float t = age / (float) arc.durationMs;
            float fade = (1.0f - t) * (1.0f - 0.15f * t);
            int alpha = Math.round(MathHelper.clamp(fade * arc.intensity, 0.0f, 1.0f) * 235.0f);
            if (alpha <= 4) continue;

            int color = (alpha << 24) | 0xFF2B2B;
            int core = (alpha << 24) | 0xFF8A80;

            matrices.push();
            matrices.translate(cx, cy, 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotation(screenAngleRad));

            // Crisp tapered directional chevron pointing toward threat source (0, -radius)
            int r = Math.round(radius);
            context.fill(-12, -r, 12, -r + 2, color);
            context.fill(-7, -r - 2, 7, -r, core);
            context.fill(-3, -r - 4, 3, -r - 2, core);
            matrices.pop();
        }
    }

    private static void renderHitmarker(DrawContext context, float cx, float cy, long now) {
        CombatTracker.HitType type = CombatTracker.getActiveHitType();
        if (type == null) return;

        long age = now - CombatTracker.getHitStartMs();
        if (age < 0 || age >= type.durationMs) return;

        float t = age / (float) type.durationMs;
        // Hold crisp at full brightness for the first 55%, then fade smoothly
        float alphaF = t < 0.55f ? 1.0f : (1.0f - (t - 0.55f) / 0.45f);
        int alpha = Math.round(MathHelper.clamp(alphaF, 0.0f, 1.0f) * 255.0f);
        if (alpha <= 6) return;

        int rgb = switch (type) {
            case KILL -> 0xFF2E2E;
            case CRIT_OR_ARMOR -> 0xFFD54F;
            case NORMAL -> 0xFFFFFF;
        };
        int col = (alpha << 24) | rgb;
        int outline = (Math.round(alpha * 0.75f) << 24) | 0x0A0A0A;

        // Sharp pop-in animation (1.35x -> 1.0x over first 65 ms)
        float pop = age < 65L ? 1.0f + 0.35f * (1.0f - age / 65.0f) : 1.0f;
        int gap = type == CombatTracker.HitType.KILL ? 4 : 3;
        int len = type == CombatTracker.HitType.KILL ? 8 : 6;

        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(cx, cy, 0.0f);
        matrices.scale(pop, pop, 1.0f);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(45.0f));

        // 1px sharp X-arms with dark backing outline (pops on desert sand AND dark halls)
        // Top, Bottom, Left, Right in 45-degree rotated space
        drawArm(context, -1, -(gap + len), 1, -gap, outline, col, true);
        drawArm(context, -1, gap, 1, gap + len, outline, col, true);
        drawArm(context, -(gap + len), -1, -gap, 1, outline, col, false);
        drawArm(context, gap, -1, gap + len, 1, outline, col, false);

        // Double-X echo lines for kills
        if (type == CombatTracker.HitType.KILL) {
            int g2 = gap + 4;
            int l2 = 4;
            context.fill(-1, -(g2 + l2), 1, -g2, col);
            context.fill(-1, g2, 1, g2 + l2, col);
            context.fill(-(g2 + l2), -1, -g2, 1, col);
            context.fill(g2, -1, g2 + l2, 1, col);
        }

        matrices.pop();
    }

    private static void drawArm(DrawContext context, int x1, int y1, int x2, int y2,
                                int outline, int color, boolean vertical) {
        context.fill(x1 - 1, y1 - 1, x2 + 1, y2 + 1, outline);
        if (vertical) {
            context.fill(0, y1, 1, y2, color);
        } else {
            context.fill(x1, 0, x2, 1, color);
        }
    }

    private static int readPlateCount(ClientPlayerEntity player) {
        int sb = readScoreboardValue(player, "dmz_plates", "plates", "armor_plates");
        if (sb > 0) return sb;
        int count = 0;
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack st = player.getInventory().getStack(i);
            if (!st.isEmpty()) {
                String n = Formatting.strip(st.getName().getString()).toLowerCase(Locale.ROOT);
                if (n.contains("plate")) count += st.getCount();
            }
        }
        return count;
    }

    private static int readScoreboardValue(ClientPlayerEntity player, String... candidates) {
        try {
            Scoreboard sb = player.getScoreboard();
            if (sb == null) return 0;
            ScoreHolder holder = ScoreHolder.fromName(player.getNameForScoreboard());
            for (ScoreboardObjective obj : sb.getObjectives()) {
                String name = obj.getName().toLowerCase(Locale.ROOT);
                for (String c : candidates) {
                    if (name.equals(c)) {
                        ReadableScoreboardScore score = sb.getScore(holder, obj);
                        if (score != null) return Math.max(0, score.getScore());
                    }
                }
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int[] extractAmmoInfo(ItemStack stack) {
        if (stack.isEmpty()) return new int[]{-1, -1};
        try {
            NbtComponent custom = stack.get(DataComponentTypes.CUSTOM_DATA);
            if (custom != null) {
                NbtCompound nbt = custom.copyNbt();
                int mag = firstInt(nbt, "ammo", "Ammo", "ammoCount", "Bullets", "bullets");
                int res = firstInt(nbt, "reserve", "Reserve", "maxAmmo", "MaxAmmo");
                if (mag >= 0) return new int[]{mag, res};
            }
        } catch (Throwable ignored) {}
        return new int[]{-1, -1};
    }

    private static int firstInt(NbtCompound nbt, String... keys) {
        for (String k : keys) {
            if (nbt.contains(k, 99)) { // 99 = any numeric NBT tag
                return Math.max(0, nbt.getInt(k));
            }
        }
        return -1;
    }
}