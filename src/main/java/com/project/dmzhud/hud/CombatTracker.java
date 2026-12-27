package com.project.dmzhud.hud;

import com.project.dmzhud.audio.CombatAudio;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.scoreboard.ReadableScoreboardScore;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

public final class CombatTracker {
    public enum HitType {
        NONE,
        NORMAL,
        ARMOR,
        TEMPERED_OR_ARMORED,
        ARMOR_CRACK,
        KILL
    }

    public static final class DamageArc {
        public final double worldDirX;
        public final double worldDirZ;
        public final boolean directional;
        public final long startMs;
        public final long durationMs;

        public DamageArc(double worldDirX, double worldDirZ, boolean directional, long startMs, long durationMs) {
            this.worldDirX = worldDirX;
            this.worldDirZ = worldDirZ;
            this.directional = directional;
            this.startMs = startMs;
            this.durationMs = durationMs;
        }
    }

    private static final String OBJ_ARM_HP = "dmz_arm_hp";
    private static final String OBJ_ARM_MAX = "dmz_arm_max";
    private static final String OBJ_ARM_TYPE = "dmz_arm_type";
    private static final String OBJ_DOWNED = "dmz_downed";
    private static final String OBJ_DOWNED_HP = "dmz_downed_hp";
    private static final String OBJ_GEL_REGEN = "dmz_gel_regen";
    private static final String OBJ_HIT_TYPE = "dmz_hit_type";
    private static final String OBJ_HIT_SEQ = "dmz_hit_seq";
    private static final String OBJ_DMG_ANGLE = "dmz_dmg_angle";
    private static final String OBJ_DMG_SEQ = "dmz_dmg_seq";

    // New authoritative Helmet & Boots objectives synced from combatcore.sk
    private static final String OBJ_HELM_TIER = "dmz_helm_tier";
    private static final String OBJ_HELM_DUR = "dmz_helm_dur";
    private static final String OBJ_BOOT_TIER = "dmz_boot_tier";
    private static final String OBJ_BOOT_DUR = "dmz_boot_dur";

    private static final float STANDARD_PLATE_HP = 7.0f;
    private static final float TEMPERED_PLATE_HP = 10.5f;
    private static final long DAMAGE_ARC_DURATION_MS = 1400L;
    private static final long HITMARKER_DURATION_MS = 220L;
    private static final long KILL_HITMARKER_DURATION_MS = 380L;
    private static final long CRACK_FLASH_DURATION_MS = 1350L;

    private static final List<DamageArc> DAMAGE_ARCS = new ArrayList<>();

    // Authoritative CombatCore scoreboard mirror
    private static boolean serverArmorSynced = false;
    private static float armorHp = 0.0f;
    private static float prevArmorHp = 0.0f;
    private static float trailingArmor = 0.0f;
    private static int maxPlates = 0;
    private static int armorType = 0;
    private static boolean gelRegenActive = false;

    // Authoritative CombatCore Helmet & Boots mirror (no vanilla fallback)
    private static boolean serverGearSynced = false;
    private static int helmetTier = 0;    // 0=none, 1=leather, 2=chain/gold, 3=iron, 4=diamond, 5=netherite, 6=special/modded
    private static int helmetDurPct = -1; // -1=unbreakable/no bar, 0..100=remaining %
    private static int bootsTier = 0;
    private static int bootsDurPct = -1;

    private static boolean downed = false;
    private static boolean prevDowned = false;
    private static int downedTimerSeconds = 0;
    private static int downedHpPercent = 0;

    private static int lastHitSeq = Integer.MIN_VALUE;
    private static int lastDmgSeq = Integer.MIN_VALUE;

    private static HitType activeHitType = HitType.NONE;
    private static long hitStartMs = 0L;
    private static long recentDamageFlashMs = 0L;
    private static long armorCrackFlashMs = 0L;

    private static float trailingHealth = 20.0f;
    private static float lastSeenHealth = 20.0f;
    private static float noiseLevel = 0.0f;

    private static UUID lastAttackedUuid = null;
    private static long lastAttackMs = 0L;
    private static long lastTickMs = 0L;

    private CombatTracker() {}

    public static void reset() {
        DAMAGE_ARCS.clear();
        serverArmorSynced = false;
        armorHp = 0.0f;
        prevArmorHp = 0.0f;
        trailingArmor = 0.0f;
        maxPlates = 0;
        armorType = 0;
        gelRegenActive = false;
        serverGearSynced = false;
        helmetTier = 0;
        helmetDurPct = -1;
        bootsTier = 0;
        bootsDurPct = -1;
        downed = false;
        prevDowned = false;
        downedTimerSeconds = 0;
        downedHpPercent = 0;
        lastHitSeq = Integer.MIN_VALUE;
        lastDmgSeq = Integer.MIN_VALUE;
        activeHitType = HitType.NONE;
        hitStartMs = 0L;
        recentDamageFlashMs = 0L;
        armorCrackFlashMs = 0L;
        trailingHealth = 20.0f;
        lastSeenHealth = 20.0f;
        noiseLevel = 0.0f;
        lastAttackedUuid = null;
        lastAttackMs = 0L;
        lastTickMs = 0L;
    }

    public static void onLocalAttack(Entity entity) {
        if (entity instanceof LivingEntity) {
            lastAttackedUuid = entity.getUuid();
            lastAttackMs = System.currentTimeMillis();
            noiseLevel = Math.min(1.0f, noiseLevel + 0.35f);
        }
    }

    public static void tick(MinecraftClient client) {
        long now = System.currentTimeMillis();
        float dt = (lastTickMs == 0L) ? 0.05f : Math.min(0.25f, (now - lastTickMs) / 1000.0f);
        lastTickMs = now;

        if (client == null || client.player == null || client.world == null) {
            return;
        }

        ClientPlayerEntity player = client.player;
        Scoreboard sb = client.world.getScoreboard();

        // 1. Read authoritative CombatCore armor & vest objectives (no vanilla armor fallback)
        Integer sArmHp = readScore(sb, player, OBJ_ARM_HP);
        Integer sArmMax = readScore(sb, player, OBJ_ARM_MAX);
        Integer sArmType = readScore(sb, player, OBJ_ARM_TYPE);
        Integer sGelRegen = readScore(sb, player, OBJ_GEL_REGEN);

        serverArmorSynced = (sArmType != null || sArmMax != null || sArmHp != null);
        if (serverArmorSynced) {
            prevArmorHp = armorHp;
            armorType = MathHelper.clamp(sArmType != null ? sArmType : 0, 0, 8);
            maxPlates = MathHelper.clamp(sArmMax != null ? sArmMax : defaultPlatesForType(armorType), 0, 3);
            float maxCap = getArmorMaxHp();
            armorHp = MathHelper.clamp((sArmHp != null ? sArmHp : 0) / 10.0f, 0.0f, Math.max(0.0f, maxCap));
            gelRegenActive = (sGelRegen != null && sGelRegen == 1);

            if (prevArmorHp > 0.0f && armorHp <= 0.0f && maxCap > 0.0f) {
                armorCrackFlashMs = now;
            }
        } else {
            armorType = 0;
            maxPlates = 0;
            armorHp = 0.0f;
            gelRegenActive = false;
        }

        // 1b. Read authoritative CombatCore Helmet & Boots objectives (no vanilla fallback)
        Integer sHelmTier = readScore(sb, player, OBJ_HELM_TIER);
        Integer sHelmDur = readScore(sb, player, OBJ_HELM_DUR);
        Integer sBootTier = readScore(sb, player, OBJ_BOOT_TIER);
        Integer sBootDur = readScore(sb, player, OBJ_BOOT_DUR);

        serverGearSynced = (sHelmTier != null || sHelmDur != null || sBootTier != null || sBootDur != null);
        if (serverGearSynced) {
            helmetTier = MathHelper.clamp(sHelmTier != null ? sHelmTier : 0, 0, 6);
            helmetDurPct = clampGearDur(sHelmDur);
            bootsTier = MathHelper.clamp(sBootTier != null ? sBootTier : 0, 0, 6);
            bootsDurPct = clampGearDur(sBootDur);
        } else {
            helmetTier = 0;
            helmetDurPct = -1;
            bootsTier = 0;
            bootsDurPct = -1;
        }

        // 2. Smooth trailing armor bar
        if (armorHp >= trailingArmor) {
            trailingArmor = armorHp;
        } else {
            trailingArmor = Math.max(armorHp, trailingArmor - dt * 11.0f);
        }

        // 3. Downed state & edge-triggered audio
        Integer sDowned = readScore(sb, player, OBJ_DOWNED);
        Integer sDownedHp = readScore(sb, player, OBJ_DOWNED_HP);
        prevDowned = downed;
        downedTimerSeconds = (sDowned != null) ? Math.max(0, sDowned) : 0;
        downed = downedTimerSeconds > 0;
        downedHpPercent = MathHelper.clamp(sDownedHp != null ? sDownedHp : (downed ? 100 : 0), 0, 100);
        if (downed && !prevDowned) {
            CombatAudio.playDowned();
            recentDamageFlashMs = now;
        }

        // 4. Authoritative hitmarker events (5 types matching combatcore.sk)
        Integer sHitSeq = readScore(sb, player, OBJ_HIT_SEQ);
        if (sHitSeq != null) {
            if (lastHitSeq == Integer.MIN_VALUE) {
                lastHitSeq = sHitSeq;
            } else if (sHitSeq != lastHitSeq) {
                lastHitSeq = sHitSeq;
                int code = readScoreOrDefault(sb, player, OBJ_HIT_TYPE, 1);
                triggerHitmarker(decodeHitType(code), now);
            }
        }

        // 5. Authoritative directional damage arcs
        Integer sDmgSeq = readScore(sb, player, OBJ_DMG_SEQ);
        boolean dmgSeqAvailable = (sDmgSeq != null);
        if (dmgSeqAvailable) {
            if (lastDmgSeq == Integer.MIN_VALUE) {
                lastDmgSeq = sDmgSeq;
            } else if (sDmgSeq != lastDmgSeq) {
                lastDmgSeq = sDmgSeq;
                int angle = readScoreOrDefault(sb, player, OBJ_DMG_ANGLE, -1);
                pushDamageArcFromAngle(player, angle, now);
                recentDamageFlashMs = now;
                CombatAudio.playIncomingHit(0.85f);
            }
        }

        // 6. Smooth trailing health + fallback incoming damage flash when server objective absent
        float curHp = Math.max(0.0f, player.getHealth());
        if (curHp < lastSeenHealth - 0.1f && !dmgSeqAvailable && !downed) {
            recentDamageFlashMs = now;
            pushDamageArcFromAngle(player, -1, now);
            CombatAudio.playIncomingHit(MathHelper.clamp((lastSeenHealth - curHp) / 8.0f, 0.45f, 1.0f));
        }
        lastSeenHealth = curHp;

        if (curHp >= trailingHealth) {
            trailingHealth = curHp;
        } else {
            trailingHealth = Math.max(curHp, trailingHealth - dt * 10.0f);
        }

        // 7. Expire old arcs & hitmarker
        Iterator<DamageArc> it = DAMAGE_ARCS.iterator();
        while (it.hasNext()) {
            DamageArc arc = it.next();
            if (now - arc.startMs > arc.durationMs) {
                it.remove();
            }
        }
        if (activeHitType != HitType.NONE) {
            long dur = (activeHitType == HitType.KILL) ? KILL_HITMARKER_DURATION_MS : HITMARKER_DURATION_MS;
            if (now - hitStartMs > dur) {
                activeHitType = HitType.NONE;
            }
        }

        // 8. Smooth stealth/noise estimate
        float targetNoise = 0.0f;
        if (player.isSprinting()) targetNoise = 0.85f;
        else if (player.getVelocity().horizontalLengthSquared() > 0.0025) {
            targetNoise = player.isSneaking() ? 0.15f : 0.48f;
        }
        if (!player.isOnGround() && player.getVelocity().y > 0.1) targetNoise = Math.max(targetNoise, 0.72f);
        if (player.handSwinging) targetNoise = Math.max(targetNoise, 0.65f);
        noiseLevel += (targetNoise - noiseLevel) * Math.min(1.0f, dt * 8.0f);
        noiseLevel = MathHelper.clamp(noiseLevel, 0.0f, 1.0f);
    }

    private static void triggerHitmarker(HitType type, long now) {
        activeHitType = type;
        hitStartMs = now;
        switch (type) {
            case NORMAL -> CombatAudio.playHitmarker();
            case ARMOR -> CombatAudio.playArmorHit(false);
            case TEMPERED_OR_ARMORED -> CombatAudio.playArmorHit(true);
            case ARMOR_CRACK -> CombatAudio.playCritOrArmorBreak();
            case KILL -> CombatAudio.playKillConfirm();
            case NONE -> {}
        }
    }

    private static void pushDamageArcFromAngle(ClientPlayerEntity player, int angleDeg, long now) {
        if (DAMAGE_ARCS.size() >= 6) {
            DAMAGE_ARCS.remove(0);
        }
        if (angleDeg < 0) {
            DAMAGE_ARCS.add(new DamageArc(0.0, 0.0, false, now, DAMAGE_ARC_DURATION_MS));
            return;
        }
        double yawRad = Math.toRadians(player.getYaw());
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double rx = -Math.cos(yawRad);
        double rz = -Math.sin(yawRad);

        double relRad = Math.toRadians(angleDeg);
        double wx = fx * Math.cos(relRad) + rx * Math.sin(relRad);
        double wz = fz * Math.cos(relRad) + rz * Math.sin(relRad);
        DAMAGE_ARCS.add(new DamageArc(wx, wz, true, now, DAMAGE_ARC_DURATION_MS));
    }

    private static HitType decodeHitType(int code) {
        return switch (code) {
            case 2 -> HitType.ARMOR;
            case 3 -> HitType.TEMPERED_OR_ARMORED;
            case 4 -> HitType.ARMOR_CRACK;
            case 5 -> HitType.KILL;
            default -> HitType.NORMAL;
        };
    }

    private static int defaultPlatesForType(int type) {
        return switch (type) {
            case 1 -> 1;
            case 2, 3, 4, 7 -> 2;
            case 5, 6, 8 -> 3;
            default -> 0;
        };
    }

    private static int clampGearDur(Integer raw) {
        if (raw == null || raw < 0) return -1;
        return MathHelper.clamp(raw, 0, 100);
    }

    private static Integer readScore(Scoreboard sb, ClientPlayerEntity player, String objectiveName) {
        if (sb == null || player == null) return null;
        try {
            ScoreboardObjective obj = sb.getNullableObjective(objectiveName);
            if (obj == null) return null;
            ReadableScoreboardScore score = sb.getScore(player, obj);
            if (score == null) return null;
            return score.getScore();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int readScoreOrDefault(Scoreboard sb, ClientPlayerEntity player, String objectiveName, int fallback) {
        Integer v = readScore(sb, player, objectiveName);
        return v != null ? v : fallback;
    }

    // --- PUBLIC GETTERS FOR HUD ---
    public static List<DamageArc> getDamageArcs() { return DAMAGE_ARCS; }
    public static HitType getActiveHitType() { return activeHitType; }
    public static long getHitStartMs() { return hitStartMs; }
    public static long getRecentDamageFlashMs() { return recentDamageFlashMs; }
    public static boolean isArmorCrackActive() { return System.currentTimeMillis() - armorCrackFlashMs < CRACK_FLASH_DURATION_MS; }

    public static boolean isServerArmorSynced() { return serverArmorSynced; }
    public static float getArmorHp() { return armorHp; }
    public static float getTrailingArmor() { return trailingArmor; }
    public static int getMaxPlates() { return maxPlates; }
    public static int getArmorType() { return armorType; }
    public static boolean isGelRegenActive() { return gelRegenActive; }
    public static boolean isGelVest() { return armorType == 3 || armorType == 6; }
    public static boolean isArmoredVest() { return armorType == 4; }
    public static boolean isTempered() { return armorType == 7; }
    public static boolean isThreePointFive() { return armorType == 8; }

    public static boolean isServerGearSynced() { return serverGearSynced; }
    public static int getHelmetTier() { return helmetTier; }
    public static int getHelmetDurPct() { return helmetDurPct; }
    public static int getBootsTier() { return bootsTier; }
    public static int getBootsDurPct() { return bootsDurPct; }

    public static float getArmorMaxHp() {
        return switch (armorType) {
            case 1 -> STANDARD_PLATE_HP;
            case 2, 3, 4 -> STANDARD_PLATE_HP * 2.0f;
            case 5, 6 -> STANDARD_PLATE_HP * 3.0f;
            case 7 -> TEMPERED_PLATE_HP * 2.0f;
            case 8 -> STANDARD_PLATE_HP * 2.0f + TEMPERED_PLATE_HP;
            default -> 0.0f;
        };
    }

    public static float getSlotCapacity(int slotIndex) {
        if (armorType == 7) return TEMPERED_PLATE_HP;
        if (armorType == 8 && slotIndex == 2) return TEMPERED_PLATE_HP;
        return STANDARD_PLATE_HP;
    }

    public static String getVestLabel() {
        return switch (armorType) {
            case 1 -> "1-PLATE";
            case 2 -> "2-PLATE";
            case 3 -> "GEL 2P";
            case 4 -> "ARMORED";
            case 5 -> "3-PLATE";
            case 6 -> "GEL 3P";
            case 7 -> "TEMPERED";
            case 8 -> "3.5-PLATE";
            default -> "NO VEST";
        };
    }

    public static boolean isDowned() { return downed; }
    public static int getDownedTimerSeconds() { return downedTimerSeconds; }
    public static int getDownedHpPercent() { return downedHpPercent; }
    public static float getTrailingHealth() { return trailingHealth; }
    public static float getNoiseLevel(ClientPlayerEntity player) { return noiseLevel; }
}