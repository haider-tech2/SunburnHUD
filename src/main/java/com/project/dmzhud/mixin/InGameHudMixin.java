package com.project.dmzhud.mixin;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameHud.class)
public class InGameHudMixin {

    // Removes the entire vanilla hotbar
    @Inject(method = "renderHotbar", at = @At("HEAD"), cancellable = true)
    private void dmzhud_hideHotbar(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        ci.cancel();
    }

    // Removes vanilla health hearts
    @Inject(method = "renderHealthBar", at = @At("HEAD"), cancellable = true)
    private void dmzhud_hideHealthBar(DrawContext context, PlayerEntity player, int x, int y, int lines,
                                      int regeneratingHeartIndex, float maxHealth, int lastHealth,
                                      int health, int absorption, boolean blinking, CallbackInfo ci) {
        ci.cancel();
    }

    // Removes vanilla armor shirt icons
    @Inject(method = "renderArmor", at = @At("HEAD"), cancellable = true)
    private static void dmzhud_hideArmorBar(DrawContext context, PlayerEntity player, int i, int j,
                                            int k, int x, CallbackInfo ci) {
        ci.cancel();
    }

    // Removes vanilla hunger drumsticks
    @Inject(method = "renderFood", at = @At("HEAD"), cancellable = true)
    private void dmzhud_hideFoodBar(DrawContext context, PlayerEntity player, int top, int right, CallbackInfo ci) {
        ci.cancel();
    }

    // Removes vanilla green XP bar
    @Inject(method = "renderExperienceBar", at = @At("HEAD"), cancellable = true)
    private void dmzhud_hideXpBar(DrawContext context, int x, CallbackInfo ci) {
        ci.cancel();
    }

    // Removes vanilla XP level number
    @Inject(method = "renderExperienceLevel", at = @At("HEAD"), cancellable = true)
    private void dmzhud_hideXpLevel(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        ci.cancel();
    }
}