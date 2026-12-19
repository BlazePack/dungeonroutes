package com.github.blazepack.dungeonroutes.mixin;

import com.github.blazepack.dungeonroutes.features.MapOverlay;
import com.github.synnerz.devonian.features.dungeons.map.DungeonMapBaseRenderer;
import com.github.synnerz.devonian.features.dungeons.map.DungeonMapRenderData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.awt.image.BufferedImage;

/** Paints the class route split on top of Devonian's dungeon map image. */
@Mixin(value = DungeonMapBaseRenderer.class, remap = false)
public class DungeonMapBaseRendererMixin {
    @Inject(
        method = "drawImage(Ljava/awt/image/BufferedImage;Lcom/github/synnerz/devonian/features/dungeons/map/DungeonMapRenderData;)Ljava/awt/image/BufferedImage;",
        at = @At("RETURN"),
        remap = false,
        require = 0
    )
    private void dungeonroutes$paintRoutes(BufferedImage img, DungeonMapRenderData param, CallbackInfoReturnable<BufferedImage> cir) {
        try {
            MapOverlay.paint(cir.getReturnValue(), param);
        } catch (Throwable ignored) {
            // never break Devonian's map because of us
        }
    }
}
