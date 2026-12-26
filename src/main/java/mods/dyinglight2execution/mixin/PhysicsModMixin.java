package mods.dyinglight2execution.mixin;

import mods.dyinglight2execution.client.KnifePreview;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.diebuddies.physics.PhysicsMod", remap = false)
abstract class PhysicsModMixin {
    // Both death and removal packets can trigger Physics Mod's conversion of the same victim.
    @Inject(method = "blockifyEntity(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void dl2$keepExecutionBody(Level level, LivingEntity entity, CallbackInfo ci) {
        if (level.isClientSide && KnifePreview.hasRemains(entity)) ci.cancel();
    }
}
