package com.project.dmzhud.mixin;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.vicmatskiv.pointblank.client.gui.GunItemOverlay", remap = false)
public abstract class PointBlankHudSuppressMixin {

    @Inject(method = {"renderGunOverlay", "renderGunOverlay2"}, at = @At("HEAD"), cancellable = true, require = 0)
    private static void dmzhud$suppressNativeOverlay(DrawContext context, ItemStack stack, CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "renderGunOverlayAtPlacement", at = @At("HEAD"), cancellable = true, require = 0)
    private static void dmzhud$suppressPlacedOverlay(DrawContext context, ItemStack stack, @Coerce Object placement, CallbackInfo ci) {
        ci.cancel();
    }
}