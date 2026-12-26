package mods.dyinglight2execution;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(DyingLight2Execution.MOD_ID)
public final class DyingLight2Execution {
    public static final String MOD_ID = "dyinglight2_execution";

    public DyingLight2Execution() {
        Arsenal.register(FMLJavaModLoadingContext.get().getModEventBus());
        ExecutionSync.register();
    }
}
