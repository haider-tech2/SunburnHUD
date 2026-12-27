package com.project.dmzhud.hud;

import com.project.dmzhud.audio.CombatAudio;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.scoreboard.ReadableScoreboardScore;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CombatTracker {

    public enum HitType {
        NORMAL(290L),
        CRIT_OR_ARMOR(330L),
        KILL(460L);

        public final long durationMs;

        HitType(long durationMs) {
            this.durationMs = durationMs;
        }
    }

    public static final class DamageArc {
        public final double worldDirX;
        public final double worldDirZ;
        public final long startTimeMs;
        public final long durationMs;
        public final float intensity;

        DamageArc(double worldDirX, double worldDirZ, long startTimeMs, long durationMs, float intensity) {
            this.worldDirX = worldDirX;
            this.worldDirZ = worldDirZ;
            this.startTimeMs = startTimeMs;
            this.durationMs = durationMs;
            this.intensity = intensity;
        }
    }

    private static final class EntitySnap {
        float health;
        float absorption;
        int hurtTime;
        long lastSeenMs;

        EntitySnap(float health, float absorption, int hurtTime, long lastSeenMs) {
            this.health = health;
            this.absorption = absorption;
            this.hurtTime = hurtTime;
            this.lastSeenMs = lastSeenMs;
        }
    }

    // Scoreboard objective names from combatcore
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

    private static final double TRACK_RANGE_SQ = 128.0 * 128.0;
    private static final int MAX_DAMAGE_ARCS = 6;
    private static final long MELEE_WINDOW_MS = 480L;

    private static final Map<UUID, EntitySnap> SNAPSHOTS = new HashMap<>();
    private static final List<DamageArc> DAMAGE_ARCS = new ArrayList<>();

    private static boolean initialized = false;
    private static float prevHealth = 20.0f;
    private static float prevArmorHp = 0.0f;
    private static int prevHurtTime = 0;
    private static float prevFallDistance = 0.0f;

    // Actual CombatCore armor state (zero vanilla armor mirroring)
    private static float armorHp = 0.0f;
    private static float armorMaxHp = 0.0f;
    private static int maxPlates = 0;
    private static int armorType = 0;
    private static boolean gelRegenActive = false;
    private static boolean serverArmorSynced = false;

    private static float trailingHealth = 20.0f;
    private static float trailingArmor = 0.0f;

    private static HitType activeHitType = null;
    private static long hitStartMs = 0L;

    private static boolean hitSeqInitialized = false;
    private static int prevHitSeq = 0;
    private static long lastServerHitMs = 0L;

    private static boolean dmgSeqInitialized = false;
    private static int prevDmgSeq = 0;
    private static long lastServerDmgMs = 0L;

    private static UUID lastAttackedUuid = null;
    private static long lastAttackMs = 0L;
    private static long lastActionNoiseMs = 0L;

    private static long recentDamageFlashMs = 0L;
    private static boolean downedState = false;
    private static boolean downedTriggered = false;
    private static long downedStartMs = 0L;
    private static int downedTimerSeconds = 0;
    private static int downedHpPercent = 0;

    private CombatTracker() {}

    public static void reset() {
        SNAPSHOTS.clear();
        DAMAGE_ARCS.clear();
        initialized = false;

        armorHp = 0.0f;
        armorMaxHp = 0.0f;
        maxPlates = 0;
        armorType = 0;
        gelRegenActive = false;
        serverArmorSynced = false;

        trailingHealth = 20.0f;
        trailingArmor = 0.0f;
        prevArmorHp = 0.0f;

        activeHitType = null;
        hitSeqInitialized = false;
        prevHitSeq = 0;
        lastServerHitMs = 0L;

        dmgSeqInitialized = false;
        prevDmgSeq = 0;
        lastServerDmgMs = 0L;

        lastAttackedUuid = null;
        downedState = false;
        downedTriggered = false;
        downedTimerSeconds = 0;
        downedHpPercent = 0;
        recentDamageFlashMs = 0L;
        lastActionNoiseMs = 0L;
    }

    public static void onLocalAttack(Entity entity) {
        if (entity instanceof LivingEntity) {
            lastAttackedUuid = entity.getUuid();
            lastAttackMs = System.currentTimeMillis();
            lastActionNoiseMs = lastAttackMs;
        }
    }

    public static void tick(MinecraftClient client) {
        if (client == null || client.player == null || client.world == null) {
            reset();
            return;
        }

        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        Scoreboard scoreboard = world.getScoreboard();
        long now = System.currentTimeMillis();

        float hp = player.getHealth();
        int hurt = player.hurtTime;

        // --- 0. Read authoritative CombatCore scoreboard objectives ---
        boolean hasArmorObj = hasObjective(scoreboard, OBJ_ARM_HP)
                || hasObjective(scoreboard, OBJ_ARM_MAX)
                || hasObjective(scoreboard, OBJ_ARM_TYPE);
        serverArmorSynced = hasArmorObj;

        if (hasArmorObj) {
            int rawArmHp = readScore(scoreboard, player, OBJ_ARM_HP, 0);
            int rawMaxPlates = readScore(scoreboard, player, OBJ_ARM_MAX, 0);
            int rawArmType = readScore(scoreboard, player, OBJ_ARM_TYPE, 0);
            int rawGel = readScore(scoreboard, player, OBJ_GEL_REGEN, 0);

            armorType = Math.max(0, rawArmType);
            maxPlates = Math.max(0, rawMaxPlates);
            armorMaxHp = resolveMaxArmorHp(armorType, maxPlates);
            armorHp = Math.max(0.0f, rawArmHp / 10.0f);
            if (armorMaxHp > 0.0f && armorHp > armorMaxHp) {
                armorHp = armorMaxHp;
            }
            gelRegenActive = rawGel > 0;
        } else {
            armorType = 0;
            maxPlates = 0;
            armorMaxHp = 0.0f;
            armorHp = 0.0f;
            gelRegenActive = false;
        }

        boolean hasDownedObj = hasObjective(scoreboard, OBJ_DOWNED);
        if (hasDownedObj) {
            downedTimerSeconds = Math.max(0, readScore(scoreboard, player, OBJ_DOWNED, 0));
            downedHpPercent = Math.max(0, readScore(scoreboard, player, OBJ_DOWNED_HP, 0));
        } else {
            downedTimerSeconds = 0;
            downedHpPercent = 0;
        }

        boolean hasDmgObj = hasObjective(scoreboard, OBJ_DMG_SEQ);
        int dmgSeq = hasDmgObj ? readScore(scoreboard, player, OBJ_DMG_SEQ, 0) : 0;
        int dmgAngle = hasDmgObj ? readScore(scoreboard, player, OBJ_DMG_ANGLE, -1) : -1;

        boolean hasHitObj = hasObjective(scoreboard, OBJ_HIT_SEQ);
        int hitSeq = hasHitObj ? readScore(scoreboard, player, OBJ_HIT_SEQ, 0) : 0;
        int hitTypeCode = hasHitObj ? readScore(scoreboard, player, OBJ_HIT_TYPE, 1) : 1;

        if (!initialized) {
            initialized = true;
            prevHealth = hp;
            prevArmorHp = armorHp;
            prevHurtTime = hurt;
            prevFallDistance = player.fallDistance;
            trailingHealth = hp;
            trailingArmor = armorHp;

            if (hasDmgObj) {
                dmgSeqInitialized = true;
                prevDmgSeq = dmgSeq;
            }
            if (hasHitObj) {
                hitSeqInitialized = true;
                prevHitSeq = hitSeq;
            }
            return;
        }

        // Smooth trailing drain bars (CoD damage decay)
        if (hp >= trailingHealth) {
            trailingHealth = hp;
        } else {
            trailingHealth = Math.max(hp, trailingHealth - 0.35f);
        }

        if (armorMaxHp <= 0.0f) {
            trailingArmor = 0.0f;
        } else if (armorHp >= trailingArmor) {
            trailingArmor = armorHp;
        } else {
            trailingArmor = Math.max(armorHp, trailingArmor - 0.35f);
        }

        // --- 1. Detect incoming damage (server dmg_seq catches canceled armor hits!) ---
        if (hasDmgObj) {
            if (!dmgSeqInitialized) {
                dmgSeqInitialized = true;
                prevDmgSeq = dmgSeq;
            } else if (dmgSeq != prevDmgSeq) {
                prevDmgSeq = dmgSeq;
                lastServerDmgMs = now;
                float totalLost = Math.max(0.0f, (prevHealth - hp) + (prevArmorHp - armorHp));
                float intensity = Math.max(0.55f, Math.min(1.0f, totalLost > 0.05f ? totalLost / 8.0f : 0.65f));
                recentDamageFlashMs = now;
                CombatAudio.playIncomingHit(intensity);

                if (dmgAngle >= 0) {
                    addRelativeAngleArc(player, dmgAngle, now, intensity);
                }
            }
        }

        boolean hpLost = hp < prevHealth - 0.05f;
        boolean hurtTick = hurt > prevHurtTime && hurt >= 7;
        if ((hpLost || hurtTick) && (now - lastServerDmgMs) > 250L) {
            float dmg = Math.max(0.0f, prevHealth - hp);
            float intensity = Math.max(0.55f, Math.min(1.0f, dmg / 8.0f));
            boolean looksLikeFallOnly = player.isOnGround() && prevFallDistance > 3.2f && player.getAttacker() == null;

            recentDamageFlashMs = now;
            CombatAudio.playIncomingHit(looksLikeFallOnly ? 0.55f : intensity);

            if (!looksLikeFallOnly) {
                addDirectionalArc(player, now, intensity);
            }
        }

        // --- 2. Detect downed state (authoritative dmz_downed objective) ---
        boolean isDownedNow = (hasDownedObj && downedTimerSeconds > 0) || player.isDead() || hp <= 0.0f;
        downedState = isDownedNow;

        if (isDownedNow && !downedTriggered) {
            downedTriggered = true;
            downedStartMs = now;
            CombatAudio.playDowned();
        } else if (!isDownedNow) {
            downedTriggered = false;
        }

        prevHealth = hp;
        prevArmorHp = armorHp;
        prevHurtTime = hurt;
        prevFallDistance = player.fallDistance;

        // --- 3. Detect outgoing hits (server dmz_hit_seq first, local fallback for AI/mobs) ---
        if (hasHitObj) {
            if (!hitSeqInitialized) {
                hitSeqInitialized = true;
                prevHitSeq = hitSeq;
            } else if (hitSeq != prevHitSeq) {
                prevHitSeq = hitSeq;
                lastServerHitMs = now;
                lastActionNoiseMs = now;

                if (hitTypeCode == 5) {
                    triggerHitmarker(HitType.KILL, now);
                    CombatAudio.playKillConfirm();
                } else if (hitTypeCode == 4 || hitTypeCode == 3) {
                    triggerHitmarker(HitType.CRIT_OR_ARMOR, now);
                    CombatAudio.playCritOrArmorBreak();
                } else {
                    triggerHitmarker(HitType.NORMAL, now);
                    CombatAudio.playHitmarker();
                }
            }
        }

        Vec3d eyePos = player.getEyePos();
        Vec3d lookVec = player.getRotationVec(1.0f);

        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof LivingEntity le)) continue;
            if (le == player || le instanceof ArmorStandEntity) continue;
            if (le.squaredDistanceTo(player) > TRACK_RANGE_SQ) continue;

            // Players and Target Dummies are driven authoritatively by dmz_hit_seq
            if (hasHitObj && (le instanceof PlayerEntity || le.getName().getString().contains("TARGET DUMMY"))) {
                continue;
            }

            UUID id = le.getUuid();
            float eHp = le.getHealth();
            float eAbs = le.getAbsorptionAmount();
            int eHurt = le.hurtTime;

            EntitySnap snap = SNAPSHOTS.get(id);
            if (snap == null) {
                SNAPSHOTS.put(id, new EntitySnap(eHp, eAbs, eHurt, now));
                continue;
            }

            boolean eHurtJump = eHurt > snap.hurtTime && eHurt >= 7;
            boolean eHpDrop = eHp < snap.health - 0.05f;
            boolean eAbsDrop = eAbs < snap.absorption - 0.05f;
            boolean eDied = (le.isDead() || eHp <= 0.0f) && snap.health > 0.0f;

            if ((eHurtJump || eHpDrop || eAbsDrop || eDied) && (now - lastServerHitMs) > 200L) {
                if (isLikelyLocalHit(player, eyePos, lookVec, le, id, now)) {
                    float chunk = Math.max(0.0f, (snap.health - eHp) + (snap.absorption - eAbs));
                    boolean brokeArmor = eAbsDrop && eAbs <= 0.05f;
                    if (eDied) {
                        triggerHitmarker(HitType.KILL, now);
                        CombatAudio.playKillConfirm();
                    } else if (brokeArmor || chunk >= 8.0f) {
                        triggerHitmarker(HitType.CRIT_OR_ARMOR, now);
                        CombatAudio.playCritOrArmorBreak();
                    } else {
                        triggerHitmarker(HitType.NORMAL, now);
                        CombatAudio.playHitmarker();
                    }
                    lastActionNoiseMs = now;
                }
            }

            snap.health = eHp;
            snap.absorption = eAbs;
            snap.hurtTime = eHurt;
            snap.lastSeenMs = now;
        }

        // --- 4. Prune stale snapshots & expired arcs ---
        SNAPSHOTS.values().removeIf(s -> now - s.lastSeenMs > 1500L);
        DAMAGE_ARCS.removeIf(arc -> now - arc.startTimeMs >= arc.durationMs);
        if (activeHitType != null && now - hitStartMs >= activeHitType.durationMs) {
            activeHitType = null;
        }
    }

    private static boolean hasObjective(Scoreboard scoreboard, String objectiveName) {
        return scoreboard.getNullableObjective(objectiveName) != null;
    }

    private static int readScore(Scoreboard scoreboard, ClientPlayerEntity player, String objectiveName, int fallback) {
        ScoreboardObjective obj = scoreboard.getNullableObjective(objectiveName);
        if (obj == null) return fallback;
        ReadableScoreboardScore score = scoreboard.getScore(player, obj);
        return score != null ? score.getScore() : fallback;
    }

    private static float resolveMaxArmorHp(int type, int plates) {
        return switch (type) {
            case 0 -> 0.0f;
            case 1 -> 7.0f;
            case 2, 3, 4 -> 14.0f;
            case 5, 6, 7 -> 21.0f;
            case 8 -> 24.5f;
            default -> Math.max(0, plates) * 7.0f;
        };
    }

    private static boolean isLikelyLocalHit(ClientPlayerEntity player, Vec3d eyePos, Vec3d lookVec,
                                            LivingEntity target, UUID id, long now) {
        if (id.equals(lastAttackedUuid) && (now - lastAttackMs) <= MELEE_WINDOW_MS) {
            return true;
        }

        Vec3d center = target.getBoundingBox().getCenter();
        Vec3d toTarget = center.subtract(eyePos);
        double dist = toTarget.length();
        if (dist < 0.01) return true;

        double dot = lookVec.dotProduct(toTarget.multiply(1.0 / dist));
        double halfAngle = Math.asin(Math.min(0.95, 1.35 / Math.max(1.0, dist))) + Math.toRadians(3.2);
        return dot >= Math.cos(halfAngle) && player.canSee(target);
    }

    private static void addRelativeAngleArc(ClientPlayerEntity player, int relAngleDeg, long now, float intensity) {
        double worldYawRad = Math.toRadians(player.getYaw() + relAngleDeg);
        pushArcVector(-Math.sin(worldYawRad), Math.cos(worldYawRad), now, intensity);
    }

    private static void addDirectionalArc(ClientPlayerEntity player, long now, float intensity) {
        double dirX;
        double dirZ;

        LivingEntity attacker = player.getAttacker();
        if (attacker != null && attacker != player && (player.age - player.getLastAttackedTime()) <= 20) {
            dirX = attacker.getX() - player.getX();
            dirZ = attacker.getZ() - player.getZ();
        } else {
            double worldYawDeg = player.getYaw() + (player.getDamageTiltYaw() - 90.0f);
            double rad = Math.toRadians(worldYawDeg);
            dirX = -Math.sin(rad);
            dirZ = Math.cos(rad);
        }

        pushArcVector(dirX, dirZ, now, intensity);
    }

    private static void pushArcVector(double dirX, double dirZ, long now, float intensity) {
        double len = Math.hypot(dirX, dirZ);
        if (!Double.isFinite(len) || len < 1e-4) return;
        dirX /= len;
        dirZ /= len;

        // Merge with an existing nearby arc so SMG hits refresh instead of stacking blobs
        for (int i = 0; i < DAMAGE_ARCS.size(); i++) {
            DamageArc existing = DAMAGE_ARCS.get(i);
            double dot = existing.worldDirX * dirX + existing.worldDirZ * dirZ;
            if (dot > 0.90) {
                DAMAGE_ARCS.set(i, new DamageArc(dirX, dirZ, now, 1350L, Math.max(existing.intensity, intensity)));
                return;
            }
        }

        if (DAMAGE_ARCS.size() >= MAX_DAMAGE_ARCS) {
            DAMAGE_ARCS.remove(0);
        }
        DAMAGE_ARCS.add(new DamageArc(dirX, dirZ, now, 1350L, intensity));
    }

    private static void triggerHitmarker(HitType type, long now) {
        if (activeHitType == HitType.KILL && type != HitType.KILL && (now - hitStartMs) < 220L) {
            return;
        }
        activeHitType = type;
        hitStartMs = now;
    }

    // --- Public getters (existing + new CombatCore plate API) ---
    public static HitType getActiveHitType() {
        return activeHitType;
    }

    public static long getHitStartMs() {
        return hitStartMs;
    }

    public static List<DamageArc> getDamageArcs() {
        return DAMAGE_ARCS;
    }

    public static float getTrailingHealth() {
        return trailingHealth;
    }

    public static float getTrailingArmor() {
        return trailingArmor;
    }

    public static float getArmorHp() {
        return armorHp;
    }

    public static float getArmorMaxHp() {
        return armorMaxHp;
    }

    public static float getArmorFraction() {
        return armorMaxHp > 0.0f ? Math.max(0.0f, Math.min(1.0f, armorHp / armorMaxHp)) : 0.0f;
    }

    public static float getTrailingArmorFraction() {
        return armorMaxHp > 0.0f ? Math.max(0.0f, Math.min(1.0f, trailingArmor / armorMaxHp)) : 0.0f;
    }

    public static int getMaxPlates() {
        return maxPlates;
    }

    public static int getArmorType() {
        return armorType;
    }

    public static boolean isTempered() {
        return armorType == 7;
    }

    public static boolean isThreePointFive() {
        return armorType == 8;
    }

    public static boolean isGelRegenActive() {
        return gelRegenActive;
    }

    public static boolean isServerArmorSynced() {
        return serverArmorSynced;
    }

    /** 0-based slot index -> max HP for that individual plate slot. */
    public static float getSlotCapacity(int slotIndex) {
        if (armorType == 7) return 10.5f;
        if (armorType == 8 && slotIndex == 2) return 10.5f;
        return 7.0f;
    }

    public static long getRecentDamageFlashMs() {
        return recentDamageFlashMs;
    }

    public static boolean isDowned() {
        return downedState;
    }

    public static long getDownedStartMs() {
        return downedStartMs;
    }

    public static int getDownedTimerSeconds() {
        return downedTimerSeconds;
    }

    public static int getDownedHpPercent() {
        return downedHpPercent;
    }

    public static float getNoiseLevel(ClientPlayerEntity player) {
        long sinceAction = System.currentTimeMillis() - lastActionNoiseMs;
        if (sinceAction < 600L) return 1.0f;
        if (player.isSprinting()) return 0.72f;
        if (player.isSneaking()) return 0.12f;
        double horiz = Math.hypot(player.getVelocity().x, player.getVelocity().z);
        if (horiz > 0.08) return 0.42f;
        return 0.08f;
    }
}