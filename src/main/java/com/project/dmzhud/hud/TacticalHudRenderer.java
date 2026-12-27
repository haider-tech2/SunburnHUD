package com.project.dmzhud.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.scoreboard.ReadableScoreboardScore;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.util.math.MathHelper;

public class TacticalHudRenderer {
    private static final String COMPASS_TAPE = "N···NE···E···SE···S···SW···W···NW···";
    private static final int COMPASS_HALF_WIDTH = 14;

    private static float damageAlpha = 0.0f;
    private static float lastKnownHp = -1.0f;

    // Hitmarker state
    private static int lastHitSeq = -1;
    private static int hitmarkerType = 0; // 1=flesh, 2=armor, 3=tempered/armored, 4=crack, 5=kill/down
    private static float hitmarkerAlpha = 0.0f;

    // Directional damage arc state
    private static int lastDmgSeq = -1;
    private static float dmgArcAngleDeg = 0.0f;
    private static float dmgArcAlpha = 0.0f;

    public static void triggerDamageFlash(float intensity) {
        damageAlpha = Math.max(damageAlpha, MathHelper.clamp(intensity, 0.0f, 1.0f));
    }

    public static void tick() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null && client.world != null) {
            float hp = client.player.getHealth();
            if (lastKnownHp > 0.0f && hp < lastKnownHp) {
                float drop = lastKnownHp - hp;
                triggerDamageFlash(MathHelper.clamp(0.45f + (drop / 8.0f), 0.45f, 1.0f));
            }
            lastKnownHp = hp;

            Scoreboard sb = client.world.getScoreboard();
            int hitSeq = getScore(sb, client.player, "dmz_hit_seq", 0);
            if (lastHitSeq == -1) {
                lastHitSeq = hitSeq;
            } else if (hitSeq != lastHitSeq) {
                lastHitSeq = hitSeq;
                hitmarkerType = getScore(sb, client.player, "dmz_hit_type", 1);
                hitmarkerAlpha = 1.0f;
            }

            int dmgSeq = getScore(sb, client.player, "dmz_dmg_seq", 0);
            if (lastDmgSeq == -1) {
                lastDmgSeq = dmgSeq;
            } else if (dmgSeq != lastDmgSeq) {
                lastDmgSeq = dmgSeq;
                int ang = getScore(sb, client.player, "dmz_dmg_angle", -1);
                if (ang >= 0) {
                    dmgArcAngleDeg = ang;
                    dmgArcAlpha = 1.0f;
                }
            }
        }

        if (damageAlpha > 0.0f) damageAlpha = Math.max(0.0f, damageAlpha - 0.035f);
        if (hitmarkerAlpha > 0.0f) hitmarkerAlpha = Math.max(0.0f, hitmarkerAlpha - 0.09f);
        if (dmgArcAlpha > 0.0f) dmgArcAlpha = Math.max(0.0f, dmgArcAlpha - 0.028f);
    }

    public static void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null || client.options.hudHidden) return;

        int screenW = context.getScaledWindowWidth();
        int screenH = context.getScaledWindowHeight();
        PlayerEntity player = client.player;
        TextRenderer tr = client.textRenderer;
        Scoreboard sb = client.world.getScoreboard();

        renderDamageVignette(context, screenW, screenH, player);
        renderDirectionalDamageArc(context, screenW, screenH);
        renderCrosshairHitmarker(context, screenW, screenH);
        renderTopCompass(context, tr, screenW, player);
        renderCodPlatesAndHealth(context, tr, sb, screenW, screenH, player);
        renderDownedBar(context, tr, sb, screenW, screenH, player);
        renderCodWeaponPanel(context, tr, screenW, screenH, player);
    }

    private static int getScore(Scoreboard sb, PlayerEntity player, String objectiveName, int fallback) {
        ScoreboardObjective obj = sb.getNullableObjective(objectiveName);
        if (obj == null) return fallback;
        ReadableScoreboardScore score = sb.getScore(player, obj);
        return score != null ? score.getScore() : fallback;
    }

    private static void drawSlantedRect(DrawContext ctx, int x, int y, int w, int h, int skew, int color) {
        if (w <= 0 || h <= 0) return;
        for (int row = 0; row < h; row++) {
            float t = (h <= 1) ? 0.0f : (float) (h - 1 - row) / (h - 1);
            int shift = Math.round(t * skew);
            ctx.fill(x + shift, y + row, x + shift + w, y + row + 1, color);
        }
    }

    private static void drawCornerBrackets(DrawContext ctx, int x, int y, int w, int h, int len, int color) {
        ctx.fill(x, y, x + len, y + 1, color);
        ctx.fill(x, y, x + 1, y + len, color);
        ctx.fill(x + w - len, y, x + w, y + 1, color);
        ctx.fill(x + w - 1, y, x + w, y + len, color);
        ctx.fill(x, y + h - 1, x + len, y + h, color);
        ctx.fill(x, y + h - len, x + 1, y + h, color);
        ctx.fill(x + w - len, y + h - 1, x + w, y + h, color);
        ctx.fill(x + w - 1, y + h - len, x + w, y + h, color);
    }

    private static void drawMiniPlateIcon(DrawContext ctx, int x, int y, int color) {
        ctx.fill(x + 1, y, x + 6, y + 1, color);
        ctx.fill(x, y + 1, x + 7, y + 6, color);
        ctx.fill(x + 1, y + 6, x + 6, y + 7, color);
        ctx.fill(x + 2, y, x + 5, y + 1, 0x66000000);
    }

    private static void renderDamageVignette(DrawContext context, int w, int h, PlayerEntity player) {
        float lowHpPulse = 0.0f;
        float hpRatio = player.getHealth() / Math.max(1.0f, player.getMaxHealth());
        if (hpRatio <= 0.35f && !player.isDead()) {
            lowHpPulse = 0.35f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 150.0);
        }

        float totalAlpha = MathHelper.clamp(damageAlpha + lowHpPulse, 0.0f, 0.95f);
        if (totalAlpha <= 0.01f) return;

        int baseAlpha = (int) (totalAlpha * 215);
        int edgeThickness = 68;
        for (int i = 0; i < edgeThickness; i += 3) {
            float ratio = 1.0f - ((float) i / edgeThickness);
            int a = (int) (baseAlpha * ratio * ratio);
            if (a <= 0) continue;
            int color = (a << 24) | 0xDD0000;
            context.fill(0, i, w, i + 3, color);
            context.fill(0, h - i - 3, w, h - i, color);
            context.fill(i, 0, i + 3, h, color);
            context.fill(w - i - 3, 0, w - i, h, color);
        }
    }

    private static void renderDirectionalDamageArc(DrawContext ctx, int screenW, int screenH) {
        if (dmgArcAlpha <= 0.02f) return;
        int cx = screenW / 2;
        int cy = screenH / 2;
        float radius = 38.0f;
        int alpha = (int) (dmgArcAlpha * 235);
        int coreColor = (alpha << 24) | 0xFF1A1A;
        int glowColor = ((alpha / 2) << 24) | 0xAA0000;

        for (int offset = -24; offset <= 24; offset += 2) {
            double rad = Math.toRadians(dmgArcAngleDeg + offset - 90.0);
            int px = cx + (int) Math.round(Math.cos(rad) * radius);
            int py = cy + (int) Math.round(Math.sin(rad) * radius);
            int size = Math.abs(offset) <= 8 ? 3 : 2;
            ctx.fill(px - 1, py - 1, px + size, py + size, glowColor);
            ctx.fill(px, py, px + size - 1, py + size - 1, coreColor);
        }
    }

    private static void renderCrosshairHitmarker(DrawContext ctx, int screenW, int screenH) {
        if (hitmarkerAlpha <= 0.02f || hitmarkerType <= 0) return;
        int cx = screenW / 2;
        int cy = screenH / 2;
        int alpha = (int) (hitmarkerAlpha * 255);

        int rgb = switch (hitmarkerType) {
            case 2 -> 0x00CCFF; // Armor plate hit (Cyan)
            case 3 -> 0xFFAA00; // Tempered / Armored (Gold)
            case 4 -> 0xFF2222; // Armor crack (Red)
            case 5 -> 0xFF0000; // Kill / Down (Deep Red)
            default -> 0xFFFFFF; // Flesh (White)
        };
        int color = (alpha << 24) | rgb;

        int inner = (hitmarkerType >= 4) ? 5 : 4;
        int len = (hitmarkerType >= 4) ? 7 : 5;

        for (int i = 0; i < len; i++) {
            int d = inner + i;
            ctx.fill(cx - d, cy - d, cx - d + 2, cy - d + 2, color);
            ctx.fill(cx + d - 1, cy - d, cx + d + 1, cy - d + 2, color);
            ctx.fill(cx - d, cy + d - 1, cx - d + 2, cy + d + 1, color);
            ctx.fill(cx + d - 1, cy + d - 1, cx + d + 1, cy + d + 1, color);
        }
    }

    private static void renderTopCompass(DrawContext context, TextRenderer tr, int screenW, PlayerEntity player) {
        float yaw = MathHelper.wrapDegrees(player.getYaw());
        float deg = (yaw + 180.0f) % 360.0f;
        if (deg < 0.0f) deg += 360.0f;
        int degInt = Math.round(deg) % 360;

        String tape = COMPASS_TAPE + COMPASS_TAPE + COMPASS_TAPE;
        int unitLen = COMPASS_TAPE.length();
        int centerIdx = unitLen + (int) Math.floor((deg / 360.0f) * unitLen);

        String left = tape.substring(centerIdx - COMPASS_HALF_WIDTH, centerIdx);
        String mid = tape.substring(centerIdx, centerIdx + 1);
        String right = tape.substring(centerIdx + 1, centerIdx + 1 + COMPASS_HALF_WIDTH);

        String degTxt = String.format("%03d°", degInt);
        String display = left + "§e§l[" + mid + "]§7" + right;

        int barW = 190;
        int barH = 14;
        int x = (screenW - barW) / 2;
        int y = 6;

        context.fill(x, y, x + barW, y + barH, 0x880A0D0B);
        context.fill(x, y + barH, x + barW, y + barH + 1, 0xCC00FF88);

        int textW = tr.getWidth(display);
        context.drawTextWithShadow(tr, "§7" + display, (screenW - textW) / 2, y + 3, 0xFFFFFF);

        int degW = tr.getWidth(degTxt);
        context.drawTextWithShadow(tr, "§f§l" + degTxt, (screenW - degW) / 2, y + barH + 4, 0xFFFFFF);
    }

    /**
     * Call of Duty / Warzone / DMZ Bottom-Left Tactical Cluster:
     * - Fixed-size plate slots for 1/2/3-plate vests (Tempered stretches 2 wide plates)
     * - Health bar normalized to 20.0 base HP so tourniquet max-HP loss shows as locked crimson
     */
    private static void renderCodPlatesAndHealth(DrawContext ctx, TextRenderer tr, Scoreboard sb,
                                                 int screenW, int screenH, PlayerEntity player) {
        int barW = 138;
        int skew = 3;
        int startX = 16;
        int hpY = screenH - 22;
        int hpH = 6;

        // --- HEALTH BAR (Normalized to 20.0f base HP so tourniquet loss is visible) ---
        float hp = player.getHealth();
        float maxHp = Math.max(1.0f, player.getMaxHealth());
        float baseMaxHp = Math.max(20.0f, maxHp);

        float hpFill = MathHelper.clamp(hp / baseMaxHp, 0.0f, 1.0f);
        float maxHpRatio = MathHelper.clamp(maxHp / baseMaxHp, 0.0f, 1.0f);
        float currentRatio = MathHelper.clamp(hp / maxHp, 0.0f, 1.0f);

        // Dark track across full base bar
        drawSlantedRect(ctx, startX, hpY, barW, hpH, skew, 0x99080B09);

        // Locked tourniquet region (lost max hearts) in dark crimson
        int maxAllowedW = Math.round(barW * maxHpRatio);
        if (maxAllowedW < barW) {
            int lockedW = barW - maxAllowedW;
            drawSlantedRect(ctx, startX + maxAllowedW, hpY, lockedW, hpH, skew, 0x994A0B0B);
            drawSlantedRect(ctx, startX + maxAllowedW, hpY, 1, hpH, skew, 0xCCFF3333);
        }

        // Active health fluid
        int fluidW = Math.round(barW * hpFill);
        if (fluidW > 0) {
            int fluidColor = currentRatio <= 0.25f ? 0xFFFF2B2B : (currentRatio <= 0.5f ? 0xFFD9FF33 : 0xFF00E676);
            int topSheen = currentRatio <= 0.25f ? 0xFFFF8888 : (currentRatio <= 0.5f ? 0xFFEEFF99 : 0xFF88FFBB);
            drawSlantedRect(ctx, startX, hpY, fluidW, hpH, skew, fluidColor);
            ctx.fill(startX + skew, hpY, startX + skew + fluidW, hpY + 1, topSheen);
        }

        ctx.fill(startX, hpY + hpH + 1, startX + barW, hpY + hpH + 2, 0x55FFFFFF);

        // --- Floating Spare Plates & Self-Revive Stim ---
        int sparePlates = 0;
        boolean hasStim = false;
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack st = player.getInventory().getStack(i);
            if (st.isEmpty()) continue;
            if (st.isOf(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE)) {
                sparePlates += st.getCount();
            } else if (st.isOf(Items.BREEZE_ROD)) {
                String n = st.getName().getString().toLowerCase();
                if (n.contains("self-revive") || n.contains("stim")) {
                    hasStim = true;
                }
            }
        }

        int supX = startX + barW + 10;
        int iconColor = sparePlates > 0 ? 0xFF44CCFF : 0x66777777;
        drawMiniPlateIcon(ctx, supX, hpY - 1, iconColor);
        ctx.drawTextWithShadow(tr, (sparePlates > 0 ? "§f" : "§8") + sparePlates, supX + 10, hpY - 1, 0xFFFFFF);

        if (hasStim) {
            int stimX = supX + 26;
            ctx.drawTextWithShadow(tr, "§6✚", stimX, hpY - 1, 0xFFAA00);
        }

        // --- CoD SLANTED ARMOR PLATES ---
        int vestType = getScore(sb, player, "dmz_arm_type", 0);
        int maxPlates = getScore(sb, player, "dmz_arm_max", 0);
        float armorHp = getScore(sb, player, "dmz_arm_hp", 0) / 10.0f;
        boolean gelRegen = getScore(sb, player, "dmz_gel_regen", 0) == 1;

        if (vestType <= 0 || maxPlates <= 0) return;

        boolean isTempered = (vestType == 7);
        boolean is35 = (vestType == 8);

        int baseColor = switch (vestType) {
            case 1 -> 0xFFF2F5F7; // 1-Plate White
            case 2 -> 0xFF3AD8FF; // 2-Plate CoD Blue/Aqua
            case 3, 6 -> 0xFF00F080; // Gel Neon Green
            case 4 -> 0xFF4F7CFF; // Armored Blue
            case 5 -> 0xFFB84DFF; // 3-Plate Purple
            case 7 -> 0xFFFFB700; // Tempered Gold
            case 8 -> 0xFFE66BFF; // 3.5-Plate Light Purple
            default -> 0xFF3AD8FF;
        };

        String traitTag = switch (vestType) {
            case 3, 6 -> gelRegen ? "§a§l+GEL" : "§aGEL";
            case 4 -> "§9ARM";
            case 7 -> "§6TEMP";
            case 8 -> "§d3.5P";
            default -> "";
        };

        int plateY = hpY - 9;
        int plateH = 5;
        int gap = 3;

        // Fixed standard plate width based on a 3-plate carrier (44px each).
        // Only Tempered (2 wide plates) and 3.5-Plate (1 : 1 : 1.5) stretch across full barW.
        int standardPlateW = (barW - gap * 2) / 3;
        int curX = startX + 2;
        float remHp = armorHp;

        int gelPulseGlow = 0;
        if (gelRegen) {
            float wave = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 160.0);
            gelPulseGlow = ((int) (wave * 155) << 24) | 0x00FF88;
        }

        for (int i = 0; i < maxPlates; i++) {
            boolean reinforced = (is35 && i == 2);
            float slotCap = (isTempered || reinforced) ? 10.5f : 7.0f;

            int plateW;
            if (isTempered) {
                plateW = (barW - gap) / 2;
            } else if (is35) {
                float weight = reinforced ? 1.5f : 1.0f;
                plateW = Math.round((weight / 3.5f) * (barW - gap * 2));
            } else {
                plateW = standardPlateW;
            }

            int slotColor = reinforced ? 0xFFFFB700 : baseColor;
            int sheenColor = reinforced ? 0xFFFFE082 : (slotColor | 0x444444);

            float fill = MathHelper.clamp(remHp / slotCap, 0.0f, 1.0f);
            remHp = Math.max(0.0f, remHp - slotCap);

            if (gelPulseGlow != 0) {
                drawSlantedRect(ctx, curX - 1, plateY - 1, plateW + 2, plateH + 2, skew, gelPulseGlow);
            }

            drawSlantedRect(ctx, curX, plateY, plateW, plateH, skew, 0x880B0F12);

            if (fill > 0.0f) {
                int fillW = Math.max(1, Math.round(plateW * fill));
                drawSlantedRect(ctx, curX, plateY, fillW, plateH, skew, slotColor);
                ctx.fill(curX + skew, plateY, curX + skew + fillW, plateY + 1, sheenColor);
            }

            curX += plateW + gap;
        }

        if (!traitTag.isEmpty()) {
            ctx.drawTextWithShadow(tr, traitTag, startX + barW + 10, plateY - 2, 0xFFFFFF);
        }
    }

    private static void renderDownedBar(DrawContext ctx, TextRenderer tr, Scoreboard sb,
                                        int screenW, int screenH, PlayerEntity player) {
        int bleedSec = getScore(sb, player, "dmz_downed", 0);
        if (bleedSec <= 0) return;

        int downedHpPct = getScore(sb, player, "dmz_downed_hp", 100);
        float fill = MathHelper.clamp(downedHpPct / 100.0f, 0.0f, 1.0f);

        int barW = 160;
        int barH = 8;
        int x = (screenW - barW) / 2;
        int y = screenH - 72;

        float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 180.0);
        int border = ((int) (140 + pulse * 115) << 24) | 0xFF2222;

        String timerTxt = bleedSec >= 999 ? "§d∞" : "§c" + bleedSec + "s";
        String label = "§4§lDOWNED  " + timerTxt;
        ctx.drawTextWithShadow(tr, label, x + (barW - tr.getWidth(label)) / 2, y - 12, 0xFFFFFF);

        drawSlantedRect(ctx, x, y, barW, barH, 3, 0xCC1A0707);
        int fw = Math.round(barW * fill);
        if (fw > 0) {
            drawSlantedRect(ctx, x, y, fw, barH, 3, 0xFFEE2222);
            ctx.fill(x + 3, y, x + 3 + fw, y + 1, 0xFFFF8888);
        }
        drawCornerBrackets(ctx, x - 3, y - 15, barW + 9, barH + 18, 5, border);
    }

    private static void renderCodWeaponPanel(DrawContext context, TextRenderer tr, int screenW, int screenH, PlayerEntity player) {
        int selected = player.getInventory().selectedSlot;
        ItemStack held = player.getInventory().getStack(selected);

        int cardW = 104;
        int cardH = 38;
        int slotSize = 24;
        int gap = 4;

        int totalW = cardW + gap + slotSize + gap + slotSize;
        int baseX = screenW - totalW - 14;
        int baseY = screenH - cardH - 42; // Lifted above the gun mod's bottom-right ammo readout

        context.fill(baseX, baseY, baseX + cardW, baseY + cardH, 0x88101412);
        drawCornerBrackets(context, baseX, baseY, cardW, cardH, 5, 0xEEFFFFFF);

        for (int p = 0; p < 5; p++) {
            int px = baseX + 8 + p * 8;
            int pipColor = !held.isEmpty() ? 0xFFFFC107 : 0x55555555;
            context.fill(px, baseY + 4, px + 5, baseY + 7, pipColor);
        }

        if (!held.isEmpty()) {
            context.drawItem(held, baseX + 10, baseY + 13);
            String rawName = held.getName().getString();
            String shortName = rawName.length() > 11 ? rawName.substring(0, 10) + "…" : rawName;
            context.drawTextWithShadow(tr, "§f" + shortName, baseX + 32, baseY + 14, 0xFFFFFF);
            String countTxt = held.getCount() > 1 ? String.format("§l%02d", held.getCount()) : "§701";
            context.drawTextWithShadow(tr, countTxt, baseX + 32, baseY + 25, 0xFFFFFF);
        } else {
            context.drawTextWithShadow(tr, "§7UNARMED", baseX + 10, baseY + 18, 0xAAAAAA);
        }

        for (int i = 0; i < 2; i++) {
            int slotIdx = (selected + 1 + i) % 9;
            ItemStack st = player.getInventory().getStack(slotIdx);
            int sx = baseX + cardW + gap + i * (slotSize + gap);
            int sy = baseY + (cardH - slotSize);

            context.fill(sx, sy, sx + slotSize, sy + slotSize, 0x88101412);
            drawCornerBrackets(context, sx, sy, slotSize, slotSize, 4, 0xCCFFFFFF);

            if (!st.isEmpty()) {
                context.drawItem(st, sx + 4, sy + 4);
                String c = String.format("%02d", st.getCount());
                context.drawTextWithShadow(tr, c, sx + slotSize - tr.getWidth(c) - 1, sy + slotSize - 8, 0xFFFFFF);
            } else {
                context.drawTextWithShadow(tr, "§8" + (slotIdx + 1), sx + 9, sy + 8, 0x888888);
            }
        }

        int pipStripY = baseY + cardH + 3;
        for (int s = 0; s < 9; s++) {
            int px = baseX + s * 11;
            int color = (s == selected) ? 0xFF00FF88 : (!player.getInventory().getStack(s).isEmpty() ? 0xAAFFFFFF : 0x44888888);
            context.fill(px, pipStripY, px + 8, pipStripY + 2, color);
        }
    }
}