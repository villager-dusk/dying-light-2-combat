package mods.dyinglight2execution.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.dyinglight2execution.client.KnifePreview;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class CorpseRenderMixin {
    @Inject(method={"render","m_114384_"},at=@At("HEAD"),cancellable=true,remap=false)
    private void dl2$body(Entity actor,double x,double y,double z,float yaw,float partial,
                          PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci) {
        if (mods.dyinglight2execution.client.MeshRagdoll.replace(actor,x,y,z,partial,pose,buffers,light))
            ci.cancel();
    }

    // These passes use the standing hitbox, which no longer follows the ragdoll.
    @Unique
    private static boolean dl2$fallen(Entity entity) {
        return entity instanceof LivingEntity z && (z.isRemoved() || z.isDeadOrDying()) && KnifePreview.isVictim(z);
    }

    @Inject(method = {"renderFlame", "m_114453_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void dl2$flame(PoseStack pose, MultiBufferSource source, Entity entity, CallbackInfo ci) {
        if (dl2$fallen(entity)) ci.cancel();
    }

    @Inject(method = {"renderShadow", "m_114457_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private static void dl2$shadow(PoseStack pose, MultiBufferSource source, Entity entity, float strength,
                                   float partial, LevelReader level, float radius, CallbackInfo ci) {
        if (dl2$fallen(entity)) ci.cancel();
    }
}
