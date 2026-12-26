package mods.dyinglight2execution.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.dyinglight2execution.client.Residue;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
abstract class WeaponStainsMixin {
    @Inject(method = {"render", "m_115143_"}, at = @At("RETURN"), remap = false)
    private void dl2$stains(ItemStack stack, ItemDisplayContext context, boolean left, PoseStack pose,
                            MultiBufferSource source, int light, int overlay, BakedModel model, CallbackInfo ci) {
        Residue.equipped(stack,context,left,pose,source,light,model);
    }
}
