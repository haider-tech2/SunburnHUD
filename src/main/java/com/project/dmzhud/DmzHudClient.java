package com.project.dmzhud;

import com.project.dmzhud.hud.TacticalHudRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;

public class DmzHudClient implements ClientModInitializer {
    public static final String MOD_ID = "dmzhud";
    private static int lastHurtTime = 0;

    @Override
    public void onInitializeClient() {
        HudRenderCallback.EVENT.register(TacticalHudRenderer::render);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) {
                lastHurtTime = 0;
                return;
            }
            int currentHurt = client.player.hurtTime;
            if (currentHurt > lastHurtTime && currentHurt > 0) {
                boolean heavy = client.player.getHealth() <= 6.0f;
                TacticalHudRenderer.triggerDamageFlash(heavy ? 1.0f : 0.65f);
            }
            lastHurtTime = currentHurt;
            TacticalHudRenderer.tick();
        });
    }
}
