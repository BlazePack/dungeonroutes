package com.github.blazepack.dungeonroutes.mixin;

import com.github.blazepack.dungeonroutes.DungeonRoutes;
import com.github.synnerz.devonian.Devonian;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Devonian.class, remap = false)
public class DevonianMixin {
    @Inject(method = "onInitializeClient", at = @At("HEAD"), remap = false)
    private void dungeonroutes$preInit(CallbackInfo ci) {
        DungeonRoutes.INSTANCE.preInit();
    }
}
