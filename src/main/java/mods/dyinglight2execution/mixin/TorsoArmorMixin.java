package mods.dyinglight2execution.mixin;

import mods.dyinglight2execution.client.TorsoWound;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HumanoidArmorLayer.class)
abstract class TorsoArmorMixin {
    @Inject(method="getArmorModelHook",at=@At("RETURN"),cancellable=true,remap=false)
    private void dl2$armor(LivingEntity actor, ItemStack stack, EquipmentSlot slot, HumanoidModel<?> base,
                           CallbackInfoReturnable<Model> ci) {
        Model model=ci.getReturnValue();
        Model cut=TorsoWound.armor(actor,slot,model);
        if (cut!=model) ci.setReturnValue(cut);
    }
}
