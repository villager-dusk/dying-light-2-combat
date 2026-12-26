package mods.dyinglight2execution.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "software.bernie.geckolib.cache.object.GeoBone", remap = false)
public interface GeoBoneAccess {
    @Invoker("getName") String dl2$name();
    @Invoker("getPivotX") float dl2$pivotX();
    @Invoker("getPivotY") float dl2$pivotY();
    @Invoker("getPivotZ") float dl2$pivotZ();
}
