package com.project.dmzhud.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import java.util.Locale;

public final class TacticalHudRenderer {
    private static final int MINIMAP_SIZE = 88;
    private static final int CARD_W = 156;
    private static final int CARD_H = 42;
    private static final int GEAR_SLOT_W = 24;
    private static final int GEAR_SLOT_H = 30;
    private static final int GEAR_SLOT_GAP = 3;

    private static final float[] CARDINAL_YAWS = {0f, 45f, 90f, 135f, 180f, -135f, -90f, -45f};
    private static final String[] CARDINAL_LABELS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    private static final String[] AMMO_KEYS = {
            "GunCurrentAmmoCount", "CurrentAmmo", "ammoCount", "ammo", "Ammo", "Bullets", "bullets", "mag"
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

    private TacticalHudRenderer() {}

    public static void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null) return;
        if (client.options.hudHidden) return;

        ClientPlayerEntity player = client.player;
        TextRenderer tr = client.textRenderer;
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

        renderDamageVignette(context, sw, sh);
        MinimapRenderer.render(context, client, 10, 10, MINIMAP_SIZE, tickDelta);
        renderCompass(context, tr, player, sw / 2, 10, tickDelta);

        int cardX = 10;
        int cardY = sh - CARD_H - 10;
        renderOperatorPanel(context, tr, player, cardX, cardY);
        renderGearStrip(context, tr, player, cardX + CARD_W + 6, cardY + CARD_H - GEAR_SLOT_H);

        renderWeaponPanel(context, tr, player, sw - 10, sh - 10);
        renderDirectionalDamageArcs(context, player, sw / 2.0f, sh / 2.0f);
        renderHitmarker(context, sw / 2, sh / 2);
        renderStatusBanner(context, tr, sw / 2, sh / 2);

        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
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

    private static void renderCompass(DrawContext context, TextRenderer tr, ClientPlayerEntity player, int cx, int y, float tickDelta) {
        int barW = 196;
        int barH = 14;
        int x = cx - barW / 2;

        context.fill(x, y, x + barW, y + barH, COL_BG);
        context.fill(x, y + barH - 1, x + barW, y + barH, COL_BORDER);

        float yaw = player.getYaw(tickDelta);
        int heading = Math.round(((yaw + 180.0f) % 360.0f + 360.0f) % 360.0f) % 360;
        float pxPerDeg = barW / 120.0f;

        context.enableScissor(x + 2, y, x + barW - 2, y + barH);
        try {
            for (int deg = -180; deg <= 180; deg += 15) {
                float diff = MathHelper.wrapDegrees(deg - yaw);
                if (Math.abs(diff) > 65.0f) continue;
                int tx = Math.round(cx + diff * pxPerDeg);
                context.fill(tx, y + barH - 4, tx + 1, y + barH - 1, 0x668AA0A8);
            }
            for (int i = 0; i < CARDINAL_YAWS.length; i++) {
                float diff = MathHelper.wrapDegrees(CARDINAL_YAWS[i] - yaw);
                if (Math.abs(diff) > 65.0f) continue;
                int tx = Math.round(cx + diff * pxPerDeg);
                String lbl = CARDINAL_LABELS[i];
                int lw = tr.getWidth(lbl);
                int col = lbl.equals("N") ? COL_ACCENT : 0xFFE6EEF2;
                context.drawText(tr, lbl, tx - lw / 2, y + 3, col, false);
            }
        } finally {
            context.disableScissor();
        }

        context.fill(cx - 1, y, cx + 1, y + 3, COL_ACCENT);
        String hStr = String.format(Locale.ROOT, "%03d", heading);
        int hw = tr.getWidth(hStr);
        context.fill(cx - hw / 2 - 4, y + barH + 1, cx + hw / 2 + 4, y + barH + 11, COL_BG);
        context.drawText(tr, hStr, cx - hw / 2, y + barH + 2, COL_ACCENT, false);
    }

    // --- DMZ BOTTOM-LEFT SINGLE OPERATOR CARD ---
    private static void renderOperatorPanel(DrawContext context, TextRenderer tr, ClientPlayerEntity player, int x, int y) {
        int armorType = CombatTracker.getArmorType();
        int accentCol = armorType > 0 ? getVestPrimaryColor(armorType) : COL_ACCENT;

        // Horizontal fade backdrop matching DMZ operator strips (dense left, sleek fade right)
        int slices = 20;
        for (int i = 0; i < slices; i++) {
            int sx0 = x + (CARD_W * i) / slices;
            int sx1 = x + (CARD_W * (i + 1)) / slices;
            float t = i / (float) (slices - 1);
            int alpha = Math.round(MathHelper.lerp(t, 210.0f, 88.0f));
            context.fill(sx0, y, sx1, y + CARD_H, (alpha << 24) | 0x070B0E);
        }

        // Left vest-colored rail & subtle top/bottom hairlines
        context.fill(x, y, x + 2, y + CARD_H, accentCol);
        context.fill(x + 2, y, x + CARD_W, y + 1, 0x662B3A42);
        context.fill(x + 2, y + CARD_H - 1, x + CARD_W, y + CARD_H, 0x881A252B);

        // Tempered subtle left-side warm sheen
        if (armorType == 7) {
            context.fill(x + 2, y + 1, x + 48, y + CARD_H - 1, 0x18FFA800);
        }

        // Player portrait (26x26)
        int px = x + 5;
        int py = y + 6;
        context.fill(px - 1, py - 1, px + 27, py + 27, 0xDD030608);
        SkinTextures skin = player.getSkinTextures();
        if (skin != null) {
            PlayerSkinDrawer.draw(context, skin, px, py, 26);
        } else {
            context.fill(px, py, px + 26, py + 26, 0xFF1A2226);
        }

        // Corner accent ticks on portrait frame
        context.fill(px - 1, py - 1, px + 4, py, accentCol);
        context.fill(px - 1, py - 1, px, py + 4, accentCol);

        // Self-Revive circular '+' badge overlapping portrait bottom-right (matches DMZ ON1C badge)
        drawSelfReviveBadge(context, px + 19, py + 19, hasSelfRevive(player), CombatTracker.isDowned());

        // Stealth / noise micro-bar cleanly tucked below portrait
        float noise = CombatTracker.getNoiseLevel(player);
        int nx = px;
        int ny = py + 29;
        int nw = 26;
        context.fill(nx, ny, nx + nw, ny + 2, 0xCC0E1519);
        int nFill = Math.round(nw * noise);
        int nCol = noise > 0.72f ? COL_RED : (noise > 0.42f ? COL_GOLD : COL_ACCENT);
        if (nFill > 0) context.fill(nx, ny, nx + nFill, ny + 2, nCol);

        // Right content area
        int rx = x + 36;
        int rEnd = x + CARD_W - 6;

        // Row 1: Lime squad '1' badge + Name + Vest tag (or pulsing REGEN badge)
        drawRoundedBadgeOne(context, rx, y + 6, COL_DMZ_LIME, 0xFF0A1205);

        String tagStr;
        int tagColor;
        if (CombatTracker.isGelRegenActive()) {
            float pulse = 0.60f + 0.40f * (float) Math.sin(System.currentTimeMillis() * 0.009);
            tagStr = "▲ REGEN";
            tagColor = (Math.round(pulse * 255.0f) << 24) | 0x2EFF7A;
        } else {
            tagStr = CombatTracker.getVestLabel();
            tagColor = armorType > 0 ? getVestPrimaryColor(armorType) : 0xFF7D8C93;
        }
        int tagW = tr.getWidth(tagStr);
        context.drawText(tr, tagStr, rEnd - tagW, y + 7, tagColor, true);

        int nameX = rx + 12;
        int maxNameW = Math.max(24, (rEnd - tagW - 5) - nameX);
        String name = trimToWidth(tr, player.getName().getString(), maxNameW);
        context.drawText(tr, name, nameX, y + 7, 0xFFFFFFFF, true);

        // Row 2: Mini vest icon + DMZ layered segmented armor plate bar
        drawMiniVestIcon(context, rx, y + 18, armorType, armorType > 0 ? getVestPrimaryColor(armorType) : COL_EMPTY_ICON);
        int barX = rx + 12;
        int barW = rEnd - barX;
        renderArmorPlateRow(context, barX, y + 19, barW, 7);

        // Row 3: Medical cross icon + DMZ crisp white health bar w/ crimson damage trail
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

    private static void renderArmorPlateRow(DrawContext context, int x, int y, int totalW, int h) {
        int maxPlates = CombatTracker.getMaxPlates();
        int armorType = CombatTracker.getArmorType();
        if (maxPlates <= 0 || armorType <= 0) {
            // Subtle empty recessed rail when wearing no vest
            context.fill(x - 1, y - 1, x + totalW + 1, y + h + 1, 0x8804070A);
            context.fill(x, y, x + totalW, y + h, 0x9912191E);
            context.fill(x, y, x + totalW, y + 1, 0x22FFFFFF);
            return;
        }

        int gap = 2;
        int usableW = totalW - gap * (maxPlates - 1);
        float totalCap = Math.max(1.0f, CombatTracker.getArmorMaxHp());
        float remHp = CombatTracker.getArmorHp();
        float remTrail = CombatTracker.getTrailingArmor();
        boolean isTempered = CombatTracker.isTempered();
        boolean is35 = CombatTracker.isThreePointFive();
        boolean gelPulse = CombatTracker.isGelRegenActive();
        long now = System.currentTimeMillis();
        float pulse = gelPulse ? (0.76f + 0.24f * (float) Math.sin(now * 0.01)) : 1.0f;

        int curX = x;
        for (int i = 0; i < maxPlates; i++) {
            float slotCap = CombatTracker.getSlotCapacity(i);
            int slotW = (i == maxPlates - 1)
                    ? (x + totalW - curX)
                    : Math.round(usableW * (slotCap / totalCap));

            boolean reinforcedGold = isTempered || (is35 && i == 2);

            // Recessed plate frame + hollow backing
            context.fill(curX - 1, y - 1, curX + slotW + 1, y + h + 1, 0xCC04070A);
            context.fill(curX, y, curX + slotW, y + h, 0xBA0C1319);
            context.fill(curX, y, curX + slotW, y + 1, 0x22FFFFFF);

            float slotTrail = MathHelper.clamp(remTrail, 0.0f, slotCap);
            float slotHp = MathHelper.clamp(remHp, 0.0f, slotCap);
            remTrail -= slotTrail;
            remHp -= slotHp;

            int trailW = Math.round(slotW * (slotTrail / slotCap));
            int fillW = Math.round(slotW * (slotHp / slotCap));

            if (trailW > fillW) {
                context.fill(curX + fillW, y, curX + trailW, y + h, 0xC8FFFFFF);
            }

            if (fillW > 0) {
                if (reinforcedGold) {
                    // Glowing DMZ Tempered plate styling (matches ON1C sample screenshot)
                    context.fill(curX - 1, y - 1, curX + fillW + 1, y + h + 1, 0x44FFA800);
                    context.fill(curX, y, curX + fillW, y + h, COL_AMBER);
                    if (h >= 5) {
                        context.fill(curX, y + 1, curX + fillW, y + h - 1, COL_GOLD);
                    }
                    context.fill(curX, y + 1, curX + fillW, y + 2, 0xFFFFF3B0);
                    context.fill(curX, y + h - 1, curX + fillW, y + h, 0xFFB85E00);
                } else {
                    int base = getVestPrimaryColor(armorType);
                    int body = gelPulse ? modulateRgb(base, pulse) : base;
                    int topSheen = lerpColor(body, 0xFFFFFFFF, 0.50f);
                    int botShade = modulateRgb(body, 0.65f);

                    context.fill(curX, y, curX + fillW, y + h, body);
                    context.fill(curX, y, curX + fillW, y + 1, topSheen);
                    context.fill(curX, y + h - 1, curX + fillW, y + h, botShade);

                    // Subtle moving bio-gel shimmer on the actively regenerating plate
                    if (gelPulse && slotHp < slotCap && fillW >= 4) {
                        float sweep = (now % 900L) / 900.0f;
                        int sx = curX + Math.round(sweep * (fillW - 3));
                        context.fill(sx, y, sx + 3, y + h, 0x88E8FFF2);
                    }
                }
            }

            curX += slotW + gap;
        }
    }

    // --- DMZ BOTTOM-LEFT EQUIPMENT STRIP: [HELMET | VEST | BOOTS | PLATES] ---
    private static void renderGearStrip(DrawContext context, TextRenderer tr, ClientPlayerEntity player, int startX, int y) {
        int slotCount = 4;
        int totalW = slotCount * GEAR_SLOT_W + (slotCount - 1) * GEAR_SLOT_GAP;

        // Subtle backing under the whole gear row
        context.fill(startX - 2, y - 2, startX + totalW + 2, y + GEAR_SLOT_H + 2, 0x7A060A0D);

        // Slot 0: HELMET (replaces gas mask, synced to combatcore.sk)
        int s0x = startX;
        renderEquipSlot(
                context, player, EquipmentSlot.HEAD, s0x, y,
                CombatTracker.getHelmetTier(), CombatTracker.getHelmetDurPct(), true
        );

        // Slot 1: VEST (matches combatcore.sk 8-vest matrix)
        int s1x = startX + (GEAR_SLOT_W + GEAR_SLOT_GAP);
        renderVestSlot(context, s1x, y);

        // Slot 2: BOOTS (replaces parachute, synced to combatcore.sk)
        int s2x = startX + 2 * (GEAR_SLOT_W + GEAR_SLOT_GAP);
        renderEquipSlot(
                context, player, EquipmentSlot.FEET, s2x, y,
                CombatTracker.getBootsTier(), CombatTracker.getBootsDurPct(), false
        );

        // Slot 3: RESERVE PLATES
        int s3x = startX + 3 * (GEAR_SLOT_W + GEAR_SLOT_GAP);
        renderPlateReserveSlot(context, tr, player, s3x, y);

        // Restore GL state after drawItem() calls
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
                // 16x16 item centered above the durability bar
                context.drawItem(stack, sx + 4, sy + 4);
            } else if (isHelmet) {
                drawEmptyHelmetIcon(context, sx + 6, sy + 8, tierCol);
            } else {
                drawEmptyBootsIcon(context, sx + 6, sy + 8, tierCol);
            }

            if (durPct >= 0) {
                int barX = sx + 3;
                int barY = sy + GEAR_SLOT_H - 5;
                int barW = GEAR_SLOT_W - 6;
                context.fill(barX, barY, barX + barW, barY + 2, 0xCC0D1418);
                int fillW = Math.round(barW * (durPct / 100.0f));
                int dCol = durPct <= 25 ? COL_RED : (durPct <= 55 ? COL_GOLD : COL_ACCENT);
                if (fillW > 0) context.fill(barX, barY, barX + fillW, barY + 2, dCol);
            }
        } else {
            if (isHelmet) {
                drawEmptyHelmetIcon(context, sx + 6, sy + 9, COL_EMPTY_ICON);
            } else {
                drawEmptyBootsIcon(context, sx + 6, sy + 9, COL_EMPTY_ICON);
            }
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
        int col = hasAny ? COL_CYAN : COL_EMPTY_ICON;

        context.fill(sx, sy, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0xBB070C10);
        context.fill(sx, sy, sx + GEAR_SLOT_W, sy + 1, hasAny ? COL_CYAN : 0x552A3942);
        context.fill(sx, sy + GEAR_SLOT_H - 1, sx + GEAR_SLOT_W, sy + GEAR_SLOT_H, 0x771E2A30);

        drawPlateStackIcon(context, sx + 6, sy + 4, col);

        String cnt = String.valueOf(plates);
        int cw = tr.getWidth(cnt);
        context.drawText(tr, cnt, sx + (GEAR_SLOT_W - cw) / 2, sy + 18, hasAny ? 0xFFFFFFFF : 0xFF6B7C86, true);
    }

    // --- BOTTOM-RIGHT WEAPON & AMMO PANEL (clean, no duplicate plate label, no field upgrade) ---
    private static void renderWeaponPanel(DrawContext context, TextRenderer tr, ClientPlayerEntity player, int rightX, int bottomY) {
        int panelW = 120;
        int panelH = 34;
        int x = rightX - panelW;
        int y = bottomY - panelH;

        context.fill(x, y, x + panelW, y + panelH, COL_BG);
        context.fill(x + panelW - 2, y, x + panelW, y + panelH, COL_CYAN);
        context.fill(x, y, x + panelW, y + 1, COL_BORDER);
        context.fill(x, y + panelH - 1, x + panelW, y + panelH, COL_BORDER);

        ItemStack main = player.getMainHandStack();
        String itemName = main.isEmpty() ? "UNARMED" : safeStrip(main.getName().getString());
        itemName = trimToWidth(tr, itemName.toUpperCase(Locale.ROOT), panelW - 14);
        context.drawText(tr, itemName, x + 7, y + 6, 0xFFEAF2F5, true);

        Integer ammo = extractAmmoInfo(main);
        if (ammo != null) {
            drawAmmoTicks(context, x + 7, y + 20, 0xFF8FB7CC);
            String ammoStr = String.valueOf(ammo);
            int aw = tr.getWidth(ammoStr);
            context.drawText(tr, ammoStr, rightX - aw - 8, y + 19, 0xFFFFFFFF, true);
        } else {
            context.drawText(tr, "READY", x + 7, y + 19, 0xFF6E828C, false);
        }
    }

    // --- PIXEL-ART TACTICAL ICONS ---
    private static void drawRoundedBadgeOne(DrawContext ctx, int x, int y, int bgCol, int fgCol) {
        ctx.fill(x + 1, y, x + 8, y + 9, bgCol);
        ctx.fill(x, y + 1, x + 9, y + 8, bgCol);
        // Crisp '1'
        ctx.fill(x + 4, y + 2, x + 5, y + 7, fgCol);
        ctx.fill(x + 3, y + 3, x + 4, y + 4, fgCol);
        ctx.fill(x + 3, y + 6, x + 6, y + 7, fgCol);
    }

    private static void drawSelfReviveBadge(DrawContext ctx, int x, int y, boolean hasStim, boolean downed) {
        int ring = downed ? COL_RED : (hasStim ? COL_GOLD : 0x8835454E);
        int fill = downed ? 0xEE240707 : (hasStim ? 0xEE1C1404 : 0xCC0D1418);
        int cross = downed ? 0xFFFF6666 : (hasStim ? 0xFFFFE066 : 0x8852636C);

        // 9x9 circular badge
        ctx.fill(x + 1, y, x + 8, y + 9, ring);
        ctx.fill(x, y + 1, x + 9, y + 8, ring);
        ctx.fill(x + 2, y + 1, x + 7, y + 8, fill);
        ctx.fill(x + 1, y + 2, x + 8, y + 7, fill);
        // '+' cross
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
        // Neck cutout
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
        // Shoulder straps & main plate carrier body
        ctx.fill(x + 1, y, x + 4, y + 3, shell);
        ctx.fill(x + 8, y, x + 11, y + 3, shell);
        ctx.fill(x + 1, y + 2, x + 11, y + 11, shell);
        ctx.fill(x + 2, y + 11, x + 10, y + 12, shell);
        // Side cummerbund wings
        ctx.fill(x, y + 6, x + 1, y + 9, shell);
        ctx.fill(x + 11, y + 6, x + 12, y + 9, shell);
        // Neck cutout
        ctx.fill(x + 4, y + 2, x + 8, y + 3, 0xDD070C10);

        if (armorType > 0) {
            // Front inserted ballistic plate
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
                // Bio-gel '+' core
                ctx.fill(x + 5, y + 5, x + 7, y + 8, 0xFFE8FFF2);
                ctx.fill(x + 4, y + 6, x + 8, y + 7, 0xFFE8FFF2);
            } else if (armorType == 4) {
                // Reinforced upper rib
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
        // Visor cutout
        ctx.fill(x + 6, y + 4, x + 10, y + 6, 0xCC070C10);
    }

    private static void drawEmptyBootsIcon(DrawContext ctx, int x, int y, int col) {
        ctx.fill(x + 2, y, x + 6, y + 6, col);
        ctx.fill(x + 2, y + 6, x + 10, y + 9, col);
        ctx.fill(x + 9, y + 7, x + 11, y + 9, col);
        // Sole tread
        ctx.fill(x + 1, y + 9, x + 11, y + 10, modulateRgb(col, 0.65f));
        // Lace notches
        ctx.fill(x + 5, y + 2, x + 6, y + 3, 0xCC070C10);
        ctx.fill(x + 5, y + 4, x + 6, y + 5, 0xCC070C10);
    }

    private static void drawPlateStackIcon(DrawContext ctx, int x, int y, int col) {
        int back = modulateRgb(col, 0.62f);
        // Back offset plate
        ctx.fill(x + 2, y, x + 7, y + 1, back);
        ctx.fill(x + 1, y + 1, x + 8, y + 7, back);
        // Front chamfered DMZ plate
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

    // --- COMBAT FEEDBACK (UNCHANGED) ---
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
            case 1 -> 0xFFD08D5B; // Leather
            case 2 -> 0xFFF5C542; // Chainmail / Gold
            case 3 -> 0xFFD0DCE3; // Iron
            case 4 -> 0xFF3CD6FF; // Diamond
            case 5 -> 0xFFA864FF; // Netherite
            case 6 -> COL_ACCENT; // Special / Modded tactical gear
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

    private static Integer extractAmmoInfo(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        try {
            NbtComponent custom = stack.get(DataComponentTypes.CUSTOM_DATA);
            if (custom == null) return null;
            NbtCompound nbt = custom.copyNbt();
            for (String key : AMMO_KEYS) {
                if (nbt.contains(key)) {
                    return nbt.getInt(key);
                }
            }
        } catch (Throwable ignored) {}
        return null;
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