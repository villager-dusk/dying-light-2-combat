package mods.dyinglight2execution.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import mods.dyinglight2execution.client.KnifePreview;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional GeckoLib 4 support. Never mutate its shared baked bones. */
@Pseudo
@Mixin(targets = "software.bernie.geckolib.renderer.GeoEntityRenderer", remap = false)
abstract class GeoRendererMixin {
    @Inject(method = "applyRotations", at = @At("HEAD"), cancellable = true, require = 0)
    private void dl2$orient(Entity entity, PoseStack pose, float age, float yaw, float partial, CallbackInfo ci) {
        if (entity instanceof LivingEntity living && KnifePreview.beginGeo(living, pose, partial)) ci.cancel();
    }

    @Inject(method = "renderRecursively(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/Entity;Lsoftware/bernie/geckolib/cache/object/GeoBone;Lnet/minecraft/client/renderer/RenderType;Lnet/minecraft/client/renderer/MultiBufferSource;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZFIIFFFF)V",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lsoftware/bernie/geckolib/util/RenderUtils;translateAwayFromPivotPoint(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/core/animatable/model/CoreGeoBone;)V"),
            require = 0)
    private void dl2$bone(PoseStack pose, Entity entity, @Coerce Object bone, RenderType type,
                           MultiBufferSource source, VertexConsumer vertices, boolean rerender,
                           float partial, int light, int overlay, float red, float green, float blue,
                           float alpha, CallbackInfo ci) {
        if (KnifePreview.isVictim(entity) && bone instanceof GeoBoneAccess b)
            KnifePreview.geoBone(pose, b.dl2$name(), b.dl2$pivotX(), b.dl2$pivotY(), b.dl2$pivotZ());
    }
}
