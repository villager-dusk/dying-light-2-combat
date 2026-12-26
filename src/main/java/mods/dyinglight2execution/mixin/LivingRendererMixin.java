package mods.dyinglight2execution.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.dyinglight2execution.client.KnifePreview;
import mods.dyinglight2execution.client.CombatClient;
import mods.dyinglight2execution.client.ImpactEffects;
import mods.dyinglight2execution.client.CombatWounds;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
abstract class LivingRendererMixin {
    // Leave the initial hurt flash intact, but do not freeze the red tint on the fallen body.
    @Inject(method = {"getOverlayCoords", "m_115338_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private static void dl2$hurtFlash(LivingEntity entity, float white, CallbackInfoReturnable<Integer> ci) {
        if (CombatWounds.flashEnded(entity)
                || entity.deathTime > 0 && entity.hurtTime == 0 && KnifePreview.isVictim(entity)) {
            ci.setReturnValue(OverlayTexture.pack(OverlayTexture.u(white), OverlayTexture.v(false)));
        }
    }

    // Forge 1.20.1 named and SRG selectors. Leave the renderer, texture and all layers in place.
    @Inject(method = {"setupRotations", "m_7523_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void dl2$orientation(LivingEntity entity, PoseStack pose, float bob, float yaw, float partial,
                                 CallbackInfo ci) {
        if (KnifePreview.orient(entity, pose, partial)) ci.cancel();
        else ImpactEffects.react(entity, pose, partial);
    }

    // Hook the call site. The illusioner overrides isBodyVisible without calling super.
    @Inject(method = {
            "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            "m_7392_(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"
    }, at = {
            @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V"),
            @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/client/model/EntityModel;m_6973_(Lnet/minecraft/world/entity/Entity;FFFFF)V")
    }, remap = false)
    private void dl2$pose(LivingEntity entity, float yaw, float partial, PoseStack pose,
                          MultiBufferSource buffers, int light, CallbackInfo ci) {
        var model = ((LivingEntityRenderer<?, ?>) (Object) this).getModel();
        if (KnifePreview.isVictim(entity)) KnifePreview.animate(entity, model);
        else {
            if (entity instanceof net.minecraft.world.entity.player.Player player)
                CombatClient.pose(player, model, pose, partial);
            ImpactEffects.flinch(entity, model, partial);
        }
        CombatWounds.draw(entity,model,pose,buffers,light);
    }
}
