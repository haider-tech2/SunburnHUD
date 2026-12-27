package com.project.dmzhud.audio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineEvent;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class CombatAudio {
    private static final float SAMPLE_RATE = 44100.0f;
    private static final AudioFormat FORMAT = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
    private static final int MAX_CONCURRENT_CLIPS = 6;

    private static final AtomicInteger ACTIVE_CLIPS = new AtomicInteger(0);
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "dmzhud-audio");
        t.setDaemon(true);
        return t;
    });

    private static volatile boolean initialized = false;
    private static byte[] hitmarkerPcm;
    private static byte[] armorHitPcm;
    private static byte[] temperedHitPcm;
    private static byte[] critBreakPcm;
    private static byte[] killConfirmPcm;
    private static byte[] incomingHitPcm;
    private static byte[] downedPcm;

    private CombatAudio() {}

    public static synchronized void init() {
        if (initialized) return;
        initialized = true;
        try {
            hitmarkerPcm = genHitmarker();
            armorHitPcm = genArmorHit(false);
            temperedHitPcm = genArmorHit(true);
            critBreakPcm = genCritOrArmorBreak();
            killConfirmPcm = genKillConfirm();
            incomingHitPcm = genIncomingHit();
            downedPcm = genDowned();
        } catch (Throwable ignored) {
            // Fall back safely to vanilla sound events on headless/broken audio systems.
        }
    }

    public static void playHitmarker() {
        play(hitmarkerPcm, 0.85f, SoundEvents.ENTITY_ARROW_HIT_PLAYER, 0.45f, 1.95f);
    }

    public static void playArmorHit(boolean tempered) {
        play(
                tempered ? temperedHitPcm : armorHitPcm,
                tempered ? 0.90f : 0.82f,
                SoundEvents.BLOCK_AMETHYST_BLOCK_HIT,
                tempered ? 0.55f : 0.45f,
                tempered ? 1.85f : 1.55f
        );
    }

    public static void playCritOrArmorBreak() {
        play(critBreakPcm, 0.92f, SoundEvents.ITEM_SHIELD_BREAK, 0.55f, 1.6f);
    }

    public static void playKillConfirm() {
        play(killConfirmPcm, 1.0f, SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 0.65f, 1.45f);
    }

    public static void playIncomingHit(float intensity) {
        float clamped = Math.max(0.45f, Math.min(1.0f, intensity));
        play(incomingHitPcm, clamped * 0.9f, SoundEvents.ENTITY_PLAYER_HURT, 0.7f * clamped, 0.85f);
    }

    public static void playDowned() {
        play(downedPcm, 0.95f, SoundEvents.BLOCK_GLASS_BREAK, 0.75f, 0.5f);
    }

    private static void play(byte[] basePcm, float gain, SoundEvent fallback, float fbVol, float fbPitch) {
        if (!initialized) init();
        float masterVol = getEffectiveVolume() * gain;
        if (masterVol <= 0.005f) return;

        // Reserve slot BEFORE submitting so rapid bursts cannot bypass MAX_CONCURRENT_CLIPS.
        if (basePcm == null) {
            playFallback(fallback, fbVol * gain, fbPitch);
            return;
        }
        int slot = ACTIVE_CLIPS.incrementAndGet();
        if (slot > MAX_CONCURRENT_CLIPS) {
            ACTIVE_CLIPS.decrementAndGet();
            playFallback(fallback, fbVol * gain, fbPitch);
            return;
        }

        final byte[] scaled = scalePcm(basePcm, Math.min(1.0f, masterVol));
        try {
            EXECUTOR.execute(() -> {
                Clip clip = null;
                final AtomicBoolean released = new AtomicBoolean(false);
                try {
                    clip = AudioSystem.getClip();
                    final Clip ref = clip;
                    ref.addLineListener(event -> {
                        if (event.getType() == LineEvent.Type.STOP) {
                            // Dispatch close off the audio mixer callback thread to avoid JVM deadlocks.
                            EXECUTOR.execute(() -> releaseClip(ref, released));
                        }
                    });
                    ref.open(FORMAT, scaled, 0, scaled.length);
                    ref.start();
                } catch (Throwable t) {
                    releaseClip(clip, released);
                    playFallback(fallback, fbVol * gain, fbPitch);
                }
            });
        } catch (Throwable t) {
            ACTIVE_CLIPS.decrementAndGet();
            playFallback(fallback, fbVol * gain, fbPitch);
        }
    }

    private static void releaseClip(Clip clip, AtomicBoolean released) {
        if (released.compareAndSet(false, true)) {
            ACTIVE_CLIPS.updateAndGet(v -> Math.max(0, v - 1));
            if (clip != null) {
                try {
                    clip.stop();
                } catch (Throwable ignored) {}
                try {
                    clip.close();
                } catch (Throwable ignored) {}
            }
        }
    }

    private static float getEffectiveVolume() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.options == null) return 0.7f;
        float master = client.options.getSoundVolume(SoundCategory.MASTER);
        float players = client.options.getSoundVolume(SoundCategory.PLAYERS);
        return Math.max(0.0f, Math.min(1.0f, master * players));
    }

    private static void playFallback(SoundEvent sound, float volume, float pitch) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || sound == null) return;
        client.execute(() -> {
            if (client.player != null) {
                // Do NOT pre-multiply by master/player slider; client.player.playSound applies them.
                client.player.playSound(sound, Math.max(0.05f, Math.min(1.0f, volume)), pitch);
            }
        });
    }

    private static byte[] scalePcm(byte[] src, float mult) {
        byte[] out = new byte[src.length];
        for (int i = 0; i + 1 < src.length; i += 2) {
            short sample = (short) ((src[i] & 0xFF) | (src[i + 1] << 8));
            int scaled = Math.round(sample * mult);
            if (scaled > 32767) scaled = 32767;
            if (scaled < -32768) scaled = -32768;
            out[i] = (byte) (scaled & 0xFF);
            out[i + 1] = (byte) ((scaled >> 8) & 0xFF);
        }
        return out;
    }

    private static byte[] toPcm16(double[] samples) {
        byte[] pcm = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            double v = Math.max(-1.0, Math.min(1.0, samples[i]));
            short s = (short) Math.round(v * 32767.0);
            pcm[i * 2] = (byte) (s & 0xFF);
            pcm[i * 2 + 1] = (byte) ((s >> 8) & 0xFF);
        }
        return pcm;
    }

    private static byte[] genHitmarker() {
        int len = (int) (SAMPLE_RATE * 0.055);
        double[] buf = new double[len];
        Random rng = new Random(1337L);
        for (int i = 0; i < len; i++) {
            double t = i / SAMPLE_RATE;
            double noise = (rng.nextDouble() * 2.0 - 1.0) * Math.exp(-t * 340.0) * 0.45;
            double tick = Math.sin(2.0 * Math.PI * 2280.0 * t) * Math.exp(-t * 115.0) * 0.42
                        + Math.sin(2.0 * Math.PI * 3360.0 * t) * Math.exp(-t * 145.0) * 0.25;
            buf[i] = noise + tick;
        }
        return toPcm16(buf);
    }

    private static byte[] genArmorHit(boolean tempered) {
        int len = (int) (SAMPLE_RATE * 0.075);
        double[] buf = new double[len];
        Random rng = new Random(tempered ? 5150L : 31337L);
        double f1 = tempered ? 2950.0 : 2100.0;
        double f2 = tempered ? 4120.0 : 3120.0;
        for (int i = 0; i < len; i++) {
            double t = i / SAMPLE_RATE;
            double click = (rng.nextDouble() * 2.0 - 1.0) * Math.exp(-t * 280.0) * 0.34;
            double plate = Math.sin(2.0 * Math.PI * f1 * t) * Math.exp(-t * 95.0) * 0.38
                         + Math.sin(2.0 * Math.PI * f2 * t) * Math.exp(-t * 125.0) * 0.26;
            buf[i] = click + plate;
        }
        return toPcm16(buf);
    }

    private static byte[] genCritOrArmorBreak() {
        int len = (int) (SAMPLE_RATE * 0.115);
        double[] buf = new double[len];
        Random rng = new Random(4207L);
        double prevNoise = 0.0;
        for (int i = 0; i < len; i++) {
            double t = i / SAMPLE_RATE;
            double raw = rng.nextDouble() * 2.0 - 1.0;
            double hp = raw - prevNoise;
            prevNoise = raw;

            double crack = hp * Math.exp(-t * 78.0) * 0.36;
            double ping1 = Math.sin(2.0 * Math.PI * 2450.0 * t) * Math.exp(-t * 85.0) * 0.36;
            double ping2 = (t > 0.028)
                    ? Math.sin(2.0 * Math.PI * 3650.0 * (t - 0.028)) * Math.exp(-(t - 0.028) * 70.0) * 0.32
                    : 0.0;
            buf[i] = crack + ping1 + ping2;
        }
        return toPcm16(buf);
    }

    private static byte[] genKillConfirm() {
        int len = (int) (SAMPLE_RATE * 0.165);
        double[] buf = new double[len];
        Random rng = new Random(9001L);
        for (int i = 0; i < len; i++) {
            double t = i / SAMPLE_RATE;
            double thump = Math.sin(2.0 * Math.PI * (145.0 - t * 320.0) * t) * Math.exp(-t * 42.0) * 0.45;
            double snap1 = (rng.nextDouble() * 2.0 - 1.0) * Math.exp(-t * 260.0) * 0.35;
            double ring = (t > 0.024)
                    ? (Math.sin(2.0 * Math.PI * 1820.0 * (t - 0.024)) * 0.34
                     + Math.sin(2.0 * Math.PI * 2730.0 * (t - 0.024)) * 0.24) * Math.exp(-(t - 0.024) * 34.0)
                    : 0.0;
            buf[i] = thump + snap1 + ring;
        }
        return toPcm16(buf);
    }

    private static byte[] genIncomingHit() {
        int len = (int) (SAMPLE_RATE * 0.14);
        double[] buf = new double[len];
        Random rng = new Random(7711L);
        double lp = 0.0;
        for (int i = 0; i < len; i++) {
            double t = i / SAMPLE_RATE;
            double freq = 160.0 * Math.exp(-t * 14.0) + 46.0;
            double sub = Math.sin(2.0 * Math.PI * freq * t) * Math.exp(-t * 24.0) * 0.65;
            double raw = rng.nextDouble() * 2.0 - 1.0;
            lp = lp * 0.84 + raw * 0.16;
            double thud = lp * Math.exp(-t * 36.0) * 0.85;
            double slap = raw * Math.exp(-t * 280.0) * 0.22;
            buf[i] = sub + thud + slap;
        }
        return toPcm16(buf);
    }

    private static byte[] genDowned() {
        int len = (int) (SAMPLE_RATE * 0.95);
        double[] buf = new double[len];
        Random rng = new Random(2026L);
        double lp = 0.0;
        for (int i = 0; i < len; i++) {
            double t = i / SAMPLE_RATE;
            double dropFreq = 105.0 * Math.exp(-t * 4.2) + 34.0;
            double drop = Math.sin(2.0 * Math.PI * dropFreq * t) * Math.exp(-t * 4.8) * 0.52;

            double b1 = (t >= 0.16) ? Math.sin(2.0 * Math.PI * 58.0 * (t - 0.16)) * Math.exp(-(t - 0.16) * 20.0) * 0.55 : 0.0;
            double b2 = (t >= 0.34) ? Math.sin(2.0 * Math.PI * 48.0 * (t - 0.34)) * Math.exp(-(t - 0.34) * 22.0) * 0.42 : 0.0;
            double b3 = (t >= 0.68) ? Math.sin(2.0 * Math.PI * 55.0 * (t - 0.68)) * Math.exp(-(t - 0.68) * 20.0) * 0.38 : 0.0;

            double raw = rng.nextDouble() * 2.0 - 1.0;
            lp = lp * 0.94 + raw * 0.06;
            double breath = lp * Math.exp(-t * 2.6) * 0.35;

            double ring = Math.sin(2.0 * Math.PI * 2920.0 * t) * Math.min(1.0, t * 8.0) * Math.exp(-t * 1.9) * 0.075;
            buf[i] = drop + b1 + b2 + b3 + breath + ring;
        }
        return toPcm16(buf);
    }
}