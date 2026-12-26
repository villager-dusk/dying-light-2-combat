package mods.dyinglight2execution.mixin;

import mods.dyinglight2execution.Melee;
import mods.dyinglight2execution.SpartanWeapon;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Gui.class)
abstract class AttackIndicatorMixin {
    // These enum constants are used only as the RHS of identity comparisons. No options are written.
    private static boolean dl2$usesMelee() {
        var p = Minecraft.getInstance().player;
        return p != null && !p.isSpectator() && Melee.style(p.getMainHandItem()) != null
                && !SpartanWeapon.ranged(p.getMainHandItem());
    }

    @Redirect(method = {"renderCrosshair", "m_280130_"}, remap = false, require = 0,
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/AttackIndicatorStatus;CROSSHAIR:Lnet/minecraft/client/AttackIndicatorStatus;"))
    private AttackIndicatorStatus dl2$crosshair() {
        return dl2$usesMelee() ? null : AttackIndicatorStatus.CROSSHAIR;
    }

    @Redirect(method = {"renderHotbar", "m_280518_"}, remap = false, require = 0,
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/AttackIndicatorStatus;HOTBAR:Lnet/minecraft/client/AttackIndicatorStatus;"))
    private AttackIndicatorStatus dl2$hotbar() {
        return dl2$usesMelee() ? null : AttackIndicatorStatus.HOTBAR;
    }
}
