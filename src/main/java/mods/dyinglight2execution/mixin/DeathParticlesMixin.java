package mods.dyinglight2execution.mixin;

import mods.dyinglight2execution.client.KnifePreview;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class DeathParticlesMixin {
    // Only the executing client moves the vanilla poof down to the resting pose.
    @Inject(method = {"makePoofParticles", "m_147246_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void dl2$delayPoof(CallbackInfo ci) {
        if (KnifePreview.hasRemains(this)) ci.cancel();
    }
}
