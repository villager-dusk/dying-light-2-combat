package mods.dyinglight2execution.mixin;

import mods.dyinglight2execution.client.KnifePreview;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class LocalPlayerMovementMixin {
    // Suppress physical displacement, including pushes. Keep normal ticks, look,
    // damage, server corrections and the animation's independent camera dolly.
    @Inject(method = {"move", "m_6478_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void dl2$hold(MoverType type, Vec3 movement, CallbackInfo ci) {
        if (KnifePreview.movementLocked((LocalPlayer) (Object) this)) ci.cancel();
    }
}
