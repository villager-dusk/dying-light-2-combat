package mods.dyinglight2execution.client;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.List;
import mods.dyinglight2execution.DyingLight2Execution;
import mods.dyinglight2execution.SwordExecution;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

/** Project in the world pass, then draw at HUD resolution after the hand pass. */
final class ExecutionMarker {
    private static final ResourceLocation ICON = ResourceLocation.fromNamespaceAndPath(
            DyingLight2Execution.MOD_ID, "textures/gui/execution.png");
    // Screen-relative offsets from the crosshair. The art is sized for a 720p viewport.
    private record Mark(float x, float y, float scale) {}
    private static final List<Mark> visible = new ArrayList<>();

    static void clear() {
        visible.clear();
    }

    static void project(Minecraft mc, RenderLevelStageEvent event) {
        var player = mc.player;
        var held = player.getMainHandItem();
        if (!SwordExecution.sword(held) || player.getCooldowns().isOnCooldown(held.getItem())) return;
        Vec3 eye = event.getCamera().getPosition();
        for (LivingEntity z : mc.level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(3))) {
            if (!SwordExecution.weakened(z) || !SwordExecution.candidate(player, z)
                    || z.isInvisibleTo(player) || !SwordExecution.inReach(player, z)) continue;
            Vec3 chest = z.getPosition(event.getPartialTick()).add(0, z.getBbHeight() * .59, 0);
            Vec3 offset = chest.subtract(eye);
            Vector4f p = new Vector4f((float) offset.x, (float) offset.y, (float) offset.z, 1);
            p.mul(event.getPoseStack().last().pose()).mul(event.getProjectionMatrix());
            if (p.w <= 0 || Math.abs(p.z) > p.w || Math.abs(p.x) > p.w || Math.abs(p.y) > p.w) continue;

            // The interaction checks eye contact. A slab or another mob can still hide the chest.
            if (mc.level.clip(new ClipContext(eye, chest, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) continue;
            if (ProjectileUtil.getEntityHitResult(mc.level, player, eye, chest, new AABB(eye, chest),
                    e -> e != z && e instanceof LivingEntity && e.isPickable() && !e.isInvisibleTo(player), 0) != null) continue;

            float size = Mth.clamp(2.4f / p.w, .83f, 1.10f);
            visible.add(new Mark(.5f * p.x / p.w, -.5f * p.y / p.w, size / 720f));
        }
    }

    static boolean coversCrosshair() {
        if (visible.isEmpty()) return false;
        var window = Minecraft.getInstance().getWindow();
        for (Mark mark : visible) {
            float scale = mark.scale * window.getGuiScaledHeight();
            float x = mark.x * window.getGuiScaledWidth(), y = mark.y * window.getGuiScaledHeight();
            if (Math.abs(x) < 13 * scale + 3 && y < 16 * scale + 3 && y > -44 * scale - 3) return true;
        }
        return false;
    }

    static void draw(GuiGraphics gui) {
        if (visible.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        var pose = gui.pose();
        for (Mark mark : visible) {
            pose.pushPose();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            try {
                pose.translate((.5f + mark.x) * gui.guiWidth(), (.5f + mark.y) * gui.guiHeight(), 0);
                float scale = mark.scale * gui.guiHeight();
                pose.scale(scale, scale, 1);
                gui.blit(ICON, -32, -32, 0, 0, 64, 64, 64, 88);
                drawKey(mc, gui);
            } finally {
                pose.popPose();
                RenderSystem.disableBlend();
            }
        }
    }

    private static void drawKey(Minecraft mc, GuiGraphics gui) {
        var use = mc.options.keyUse;
        if (use.matchesMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT)) {
            gui.blit(ICON, -12, 22, 0, 64, 24, 24, 64, 88);
        } else if (!use.isUnbound()) {
            var label = use.getTranslatedKeyMessage();
            int width = mc.font.width(label);
            int w = Math.max(6, width / 2 + 3);
            gui.pose().scale(1.6f, 1.6f, 1);
            gui.fill(-w - 1, 14, w + 1, 29, 0x980d0507);
            gui.fill(-w, 15, w, 27, 0xfff6f2ec);
            gui.drawString(mc.font, label, -width / 2, 17, 0xff241c1c, false);
        }
    }
}
