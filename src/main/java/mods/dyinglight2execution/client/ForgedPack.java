package mods.dyinglight2execution.client;

import mods.dyinglight2execution.DyingLight2Execution;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = DyingLight2Execution.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ForgedPack {
    public static final String ID = "dyinglight2_execution:forged";

    @SubscribeEvent
    public static void register(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        var root = ModList.get().getModFileById(DyingLight2Execution.MOD_ID).getFile()
                .findResource("resourcepacks", "execution_3d");
        event.addRepositorySource(output -> {
            Pack pack = Pack.readMetaAndCreate(ID, Component.literal("处决武器 3D · Forged"), false,
                    name -> new PathPackResources(name, root, true), PackType.CLIENT_RESOURCES,
                    Pack.Position.TOP, PackSource.BUILT_IN);
            if (pack != null) output.accept(pack);
        });
    }
}
