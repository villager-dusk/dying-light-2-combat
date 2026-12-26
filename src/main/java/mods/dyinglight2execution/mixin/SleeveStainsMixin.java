package mods.dyinglight2execution.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.dyinglight2execution.client.Residue;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
abstract class SleeveStainsMixin {
    @Inject(method={"renderRightHand","m_117770_"}, at=@At("RETURN"), remap=false)
    private void dl2$right(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, CallbackInfo ci) {
        Residue.emptyHand(pose,buffers,light,true);
    }
    @Inject(method={"renderLeftHand","m_117813_"}, at=@At("RETURN"), remap=false)
    private void dl2$left(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, CallbackInfo ci) {
        Residue.emptyHand(pose,buffers,light,false);
    }
}
