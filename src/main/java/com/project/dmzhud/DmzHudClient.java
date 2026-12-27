package com.project.dmzhud;

import com.project.dmzhud.audio.CombatAudio;
import com.project.dmzhud.hud.CombatTracker;
import com.project.dmzhud.hud.MinimapRenderer;
import com.project.dmzhud.hud.TacticalHudRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.util.ActionResult;

public class DmzHudClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        CombatAudio.init();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            CombatTracker.tick(client);
            MinimapRenderer.tick(client);
        });

        HudRenderCallback.EVENT.register((drawContext, renderTickCounter) ->
                TacticalHudRenderer.render(drawContext, renderTickCounter.getTickDelta(true))
        );

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient()) {
                CombatTracker.onLocalAttack(entity);
            }
            return ActionResult.PASS;
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            CombatTracker.reset();
            MinimapRenderer.reset();
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            CombatTracker.reset();
            MinimapRenderer.reset();
        });
    }
}