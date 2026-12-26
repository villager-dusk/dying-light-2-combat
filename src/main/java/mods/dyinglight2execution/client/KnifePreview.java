package mods.dyinglight2execution.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import mods.dyinglight2execution.ExecutionSync;
import mods.dyinglight2execution.SpartanWeapon;
import mods.dyinglight2execution.SwordExecution;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import mods.dyinglight2execution.Finisher;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import mods.dyinglight2execution.DyingLight2Execution;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import com.mojang.math.Axis;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.EntityType;
import net.minecraft.util.RandomSource;

/** Keep the hands relative to the eye and the victim and spray relative to the level. */
@Mod.EventBusSubscriber(modid = DyingLight2Execution.MOD_ID, value = Dist.CLIENT)
public final class KnifePreview {
    private static final KeyMapping PLAY = new KeyMapping("key.dyinglight2_execution.preview",
            GLFW.GLFW_KEY_V, "key.categories.misc");
    private static final ResourceLocation CLIP = asset("knife/clip.bin.gz");
    private static final ResourceLocation LENS = asset("knife/lens.png");
    private static final ResourceLocation INK = asset("textures/effect/ink.png");
    private static final ResourceLocation WOUNDS = asset("textures/effect/wounds.png");
    private static KnifeClip clip;
    private static ExecutionSounds sounds;
    private static long start;
    private static ExecutionSync.Cue live;
    private static ItemStack sword = ItemStack.EMPTY;
    private static SpartanWeapon spartan;
    private static CameraType previousCamera;
    private static Method moveCamera;
    private static boolean cameraUnavailable;
    private static float weight;
    private static float entryWeight;
    private static float elapsed;
    private static Vec3 anchor;
    private static float facing;
    private static Finisher move;
    private static int contact;
    private static final Matrix4f worldView = new Matrix4f();
    private static final Matrix4f sprayOffset = new Matrix4f();
    private static final Matrix4f spray = new Matrix4f();
    private static final Matrix4f gripReturn = new Matrix4f();
    private static final Matrix4f rightReturn = new Matrix4f();
    private static final Matrix4f leftReturn = new Matrix4f();
    private static final Matrix4f idleGrip = new Matrix4f();
    private static final Matrix4f blade = new Matrix4f();
    private static final Matrix4f inverseBlade = new Matrix4f();
    private static float handProjection;
    private static final float HANDOFF = 4.95f;
    private static LivingEntity victim;
    private static Player heldPlayer;
    private static int releaseTick;
    private static boolean detached;
    private static final RandomSource CUBES = RandomSource.create(63);
    private static VictimRig rig;
    private static final PoseStack geoRoot = new PoseStack();
    private static final ModelPart[] geoTracks = new ModelPart[6];

    private static ResourceLocation asset(String name) {
        return ResourceLocation.fromNamespaceAndPath(DyingLight2Execution.MOD_ID, name);
    }

    @Mod.EventBusSubscriber(modid = DyingLight2Execution.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Bindings {
        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent event) {
            event.register(PLAY);
            CombatClient.bind(event);
            ExecutionSync.receiver = KnifePreview::receive;
            ExecutionSync.restraint = KnifePreview::restrain;
        }
    }

    private static void restrain(boolean held) {
        Minecraft mc = Minecraft.getInstance();
        heldPlayer = held ? mc.player : null;
        if (heldPlayer == null) return;
        if (clip != null) stop(mc);
        releaseTick = heldPlayer.tickCount + SwordExecution.IMPACT + 40;
        SwordExecution.stopMotion(heldPlayer);
    }

    private static boolean allowed(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.screen == null && mc.player.isAlive()
                && mc.getCameraEntity() == mc.player && mc.options.getCameraType().isFirstPerson()
                && !mc.player.isSleeping() && !mc.player.isPassenger() && !mc.isPaused();
    }

    @SubscribeEvent
    public static void trigger(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (heldPlayer != null && (heldPlayer != mc.player || !heldPlayer.isAlive()
                || heldPlayer.tickCount >= releaseTick)) heldPlayer = null;
        while (PLAY.consumeClick()) {
            if (live != null || heldPlayer != null) continue;
            if (clip != null) stop(mc);
            else if (allowed(mc)) begin(mc, null);
        }
    }

    static boolean executing() {
        return live != null;
    }

    static boolean playing() { return clip != null; }

    private static void receive(ExecutionSync.Cue cue) {
        Minecraft mc = Minecraft.getInstance();
        if (!cue.start()) {
            if (live != null && live.target().equals(cue.target())) stop(mc);
            return;
        }
        if (mc.player == null || mc.level == null || !SwordExecution.sword(mc.player.getMainHandItem())) return;
        stop(mc);
        begin(mc, cue);
    }

    private static void begin(Minecraft mc, ExecutionSync.Cue cue) {
        try {
            if (cue != null) {
                if (!(mc.level.getEntity(cue.id()) instanceof LivingEntity z) || !cue.target().equals(z.getUUID())) return;
                victim = z;
            } else {
                // Rehearsal only. Never spawn an actor or copy a live zombie into the world.
                victim = new Zombie(EntityType.ZOMBIE, mc.level);
            }

            live = cue;
            SwordExecution.stopMotion(mc.player);
            ItemStack held = mc.player.getMainHandItem();
            sword = SwordExecution.sword(held) ? held.copy() : new ItemStack(Items.IRON_SWORD);
            move = Finisher.forItem(sword);
            clip = KnifeClip.read(mc.getResourceManager(), move == Finisher.KNIFE ? CLIP : asset("motion/" + move.id() + ".bin.gz"));
            clip.fit(victim);
            fitGrip(sword);
            if (live != null && !mc.options.getCameraType().isFirstPerson()) {
                previousCamera = mc.options.getCameraType();
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            }
            start = mc.level.getGameTime();
            facing = live == null ? mc.player.getYRot() : live.yaw();
            anchor = live == null ? mc.player.position().add(new Vec3(0, 0, 2.65)
                    .yRot(-facing * Mth.DEG_TO_RAD)) : live.anchor();
            if (live == null) {
                victim.setPos(anchor);
                Blood.preview();
            }
            weight = entryWeight = elapsed = 0;
            contact = 0;
            handProjection = 0;
            sounds = new ExecutionSounds(mc, anchor, move, victim);
        } catch (IOException error) {
            stop(mc);
            LogUtils.getLogger().error("Cannot load sword animation", error);
            mc.player.displayClientMessage(Component.translatable("dyinglight2_execution.clip_error"), true);
        }
    }

    private static void fitGrip(ItemStack held) {
        spartan = SpartanWeapon.of(held);
        Minecraft mc = Minecraft.getInstance();
        boolean solid = Residue.solid(mc.getItemRenderer().getModel(held,mc.level,mc.player,mc.player.getId()));
        fitWeapon(blade, move, spartan, solid);
        inverseBlade.set(blade).invert();
    }

    static void fitWeapon(Matrix4f blade, Finisher move, SpartanWeapon spartan, boolean solid) {
        if (spartan == SpartanWeapon.CESTUS) {
            // Its baked glove is a 3D model facing -Z, with the cuff behind the knuckles.
            blade.translation(0, move.length - spartan.contact * spartan.width, 0)
                    .rotateX(Mth.HALF_PI).scale(spartan.width);
        } else if (spartan != null) {
            float height = (move.length + spartan.thrustExtension()) / (spartan.contact - spartan.grip);
            float roll = spartan == SpartanWeapon.CROSSBOW ? -45 : 45;
            float offset = spartan == SpartanWeapon.LONGBOW ? .27f : spartan == SpartanWeapon.BOOMERANG ? .15f : 0;
            blade.translation(offset * spartan.width, -spartan.grip * height, 0)
                    .scale(spartan.width, height, Math.min(1, spartan.width)).rotateZ(roll * Mth.DEG_TO_RAD);
            if (move == Finisher.LONG_AXE) blade.rotateLocalY(Mth.PI);
        } else if (solid) {
            // Position the working end at the authored contact. Cross-sections stay
            // independent of reach, so a longer haft need not make the head thicker.
            float size = switch (move) {
                case KNUCKLES -> .43f;
                case KNIFE -> .72f;
                case MACHETE, CLUB, MACE, HAMMER -> .81f;
                case LONGSWORD -> .86f;
                case LONG_CLUB, LONG_AXE -> .94f;
                default -> .98f;
            };
            float height = move == Finisher.LONG_AXE ? 1.075f : size;
            blade.translation(0, .25f * height, 0).scale(size, height, size);
        } else if (move == Finisher.LONG_AXE) {
            // The sprite has the cutting edge on its left. Align both ends with
            // the 3D model, including the metal cap used in the second contact.
            blade.translation(0,.84f,0).scale(.96f,1.74f,.96f).rotateY(Mth.PI).rotateZ(45*Mth.DEG_TO_RAD);
        } else if (move == Finisher.KNUCKLES) {
            blade.translation(0, .065f, 0).scale(.32f);
        } else {
            float width = move == Finisher.KNIFE ? .55f : move.length > 1 ? .84f : .66f;
            float contact = switch (move) {
                case AXE, GREATAXE, GREAT_MACE -> .76f;
                case CLUB, MACE, HAMMER, LONG_CLUB -> .79f;
                case MACHETE -> .90f;
                default -> .98f;
            };
            float length = move == Finisher.KNIFE ? .55f : move.length / contact;
            blade.translation(0,.44f*length,0).scale(width,length,width).rotateZ(45*Mth.DEG_TO_RAD);
        }
    }

    private static void stop(Minecraft mc) {
        if (live==null) {
            Blood.endPreview();
            Residue.preview=false;
            Remains.bodies.removeIf(b->b.actor==victim);
        }
        if (previousCamera != null) mc.options.setCameraType(previousCamera);
        previousCamera = null;
        restoreModel();
        victim = null;
        live = null;
        sword = ItemStack.EMPTY;
        spartan = null;
        if (sounds != null && elapsed < 4.85f) sounds.cancel(mc);
        sounds = null;
        anchor = null;
        clip = null;
    }

    private static float smooth(float from, float to) {
        float t = Mth.clamp((elapsed - from) / (to - from), 0f, 1f);
        return t * t * t * (t * (6 * t - 15) + 10);
    }

    @SubscribeEvent
    public static void advance(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        ExecutionMarker.clear();
        Blood.advance(mc,event.renderTickTime);
        if (clip == null) return;
        if (mc.player == null || mc.level == null || victim.level() != mc.level || !mc.player.isAlive()
                || mc.player.isPassenger() || mc.player.isSleeping()) {
            stop(mc);
            return;
        }
        if (mc.isPaused()) return;
        elapsed = Math.max(elapsed, (mc.level.getGameTime() - start + event.renderTickTime) / 20f);
        if (live != null && !mc.options.getCameraType().isFirstPerson()) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
        if ((live == null && !allowed(mc)) || elapsed >= clip.duration()) {
            stop(mc);
            return;
        }
        clip.seek(elapsed);
        if (spartan != null && spartan.thrustExtension() > 0) {
            clip.extendThrust(spartan.thrustExtension());
            if (spartan == SpartanWeapon.PIKE) clip.supportGrip(smooth(0, .32f) * (1 - smooth(3.55f, 4.24f)));
        }
        clip.scaleHands();
        if (victim != null) {
            if (contact == 0 && elapsed >= move.first) {
                if (!move.kick()) splatter(0);
                contact=1;
            }
            if (contact == 1 && (move.second == 0 || elapsed >= move.second)) {
                if (move.second != 0) splatter(1);
                contact=2;
            }
            if (contact == 2 && elapsed >= 3.05f && (live == null || victim.isDeadOrDying())) {
                splatter(2);
                contact=3;
            }
            if (contact == 3 && elapsed >= (move == Finisher.KNIFE ? 3.49f : move == Finisher.LONGSWORD ? 3.05f : 3.09f)) {
                new Remains(victim,anchor,facing,move,clip,Blood.now);
                contact=4;
            }
        }
        sounds.advance(mc, elapsed);
        entryWeight = live == null ? 1 : smooth(0, .19f);
        weight = smooth(0, .19f) * (1 - smooth(4.46f, 4.97f));
    }

    private static void splatter(int phase) {
        Blood.hit(clip,anchor,facing,move,phase);
        if (live==null) Residue.preview=true;
        else Residue.stain(sword);
    }

    @SubscribeEvent
    public static void camera(ViewportEvent.ComputeCameraAngles event) {
        if (clip == null) return;
        event.setPitch(event.getPitch() + weight * (clip.camera(0) - event.getPitch()));
        event.setYaw(Mth.rotLerp(weight, event.getYaw(), facing - clip.camera(1)));
        translateCamera(event.getCamera());
        event.setRoll(event.getRoll() + weight * clip.camera(2));
    }

    // Apply the baked dolly to the actual level camera. Clip against terrain and
    // leave player position and network movement untouched.
    private static void translateCamera(Camera camera) {
        if (cameraUnavailable) return;
        Minecraft mc = Minecraft.getInstance();
        Vec3 origin = camera.getPosition();
        Vec3 offset = new Vec3(-clip.camera(5), clip.camera(6), -clip.camera(7))
                .yRot(-facing * Mth.DEG_TO_RAD);
        Vec3 desired = origin.lerp(anchor.add(offset.scale(clip.scale)), smooth(0, .19f) * (1 - smooth(4.27f, 4.94f)));
        var hit = mc.level.clip(new ClipContext(origin, desired, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.MISS) desired = hit.getLocation().lerp(origin, .12);
        try {
            // Camera.setPosition(Vec3), SRG for Forge 1.20.1.
            if (moveCamera == null) moveCamera = ObfuscationReflectionHelper.findMethod(Camera.class, "m_90581_", Vec3.class);
            moveCamera.invoke(camera, desired);
        } catch (ReflectiveOperationException | RuntimeException error) {
            cameraUnavailable = true;
            LogUtils.getLogger().warn("Dolly unavailable, retaining angular camera track", error);
        }
    }

    // Keep the original entity renderer, including skin, armor, held items and damage overlays.
    public static boolean orient(LivingEntity z, PoseStack pose, float partial) {
        Remains body = Remains.of(z);
        if (body != null) {
            if (!detached && body != Remains.rendering) {
                Vec3 d=body.anchor.subtract(z.getPosition(partial));
                pose.translate(d.x,d.y,d.z);
            }
            pose.mulPose(Axis.YP.rotationDegrees(-body.yaw));
            pose.scale(VictimRig.childScale(z), VictimRig.childScale(z), VictimRig.childScale(z));
            return true;
        }
        if (z != victim || clip == null) return false;
        if (!detached) {
            Vec3 diff = anchor.subtract(z.getPosition(partial));
            pose.translate(diff.x, diff.y, diff.z);
            float angle = 180f - Mth.rotLerp(partial, z.yBodyRotO, z.yBodyRot);
            pose.mulPose(Axis.YP.rotationDegrees(Mth.rotLerp(entryWeight, angle, -facing)));
        } else {
            pose.mulPose(Axis.YP.rotationDegrees(-facing));
        }
        float child = VictimRig.childScale(z);
        pose.scale(child, child, child);
        return true;
    }

    public static void animate(LivingEntity z, EntityModel<?> model) {
        Remains body=Remains.of(z);
        if (body == null && (z != victim || clip == null)) return;
        restoreModel();
        rig = new VictimRig(model);
        if (body != null) body.pose(rig.parts);
        else clip.pose(rig.parts, entryWeight);
        rig.finish(z);
    }

    static void drawSkull(Remains body,EntityModel<?> model,PoseStack stack,MultiBufferSource buffers,int light) {
        if (rig==null || rig.parts[0]==null || body.skull==null) return;
        stack.pushPose();
        if (rig.nested(0) && rig.parts[1]!=null) rig.parts[1].translateAndRotate(stack);
        var hat=model instanceof net.minecraft.client.model.HumanoidModel<?> h?h.hat:null;
        body.skull.draw(rig.parts[0],hat,stack,buffers,light);
        stack.popPose();
    }

    static ModelPart torso() { return rig==null?null:rig.parts[1]; }

    public static boolean beginGeo(LivingEntity entity, PoseStack pose, float partial) {
        if (!orient(entity, pose, partial)) return false;
        geoRoot.last().pose().set(pose.last().pose());
        geoRoot.last().normal().set(pose.last().normal());
        for (int i=0; i<6; i++) {
            if (geoTracks[i] == null) geoTracks[i] = new ModelPart(List.of(), Map.of());
        }
        Remains body = Remains.of(entity);
        if (body != null) body.pose(geoTracks);
        else clip.pose(geoTracks, 1);
        return true;
    }

    public static void geoBone(PoseStack pose, String name, float x, float y, float z) {
        int index = switch (name) {
            case "head", "Head" -> 0;
            case "body", "Body" -> 1;
            case "rightArm", "right_arm" -> 2;
            case "leftArm", "left_arm" -> 3;
            case "rightLeg", "right_leg" -> 4;
            case "leftLeg", "left_leg" -> 5;
            default -> -1;
        };
        if (index < 0 || geoTracks[index] == null) return;
        // Bedrock pivots use Y up. Rebase each tracked bone so children inherit
        // their parent's motion exactly once, including detached limbs.
        pose.last().pose().set(geoRoot.last().pose());
        pose.last().normal().set(geoRoot.last().normal());
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.501, 0);
        geoTracks[index].translateAndRotate(pose);
        pose.scale(-1, -1, 1);
        if (index >= 4 && Math.abs(x) < .01f) {
            x = index == 4 ? 2 : -2;
            y = 12;
        }
        pose.translate(-x/16, -y/16, -z/16);
    }

    private static void restoreModel() {
        if (rig != null) rig.restore();
        rig = null;
    }

    @SubscribeEvent
    public static void afterLiving(RenderLivingEvent.Post<?, ?> event) {
        if (!isVictim(event.getEntity())) return;
        PoseStack pose=event.getPoseStack();
        pose.pushPose();
        try {
            if (rig == null) return;
            LivingEntity z = event.getEntity();
            Remains body=Remains.of(z);
            if (body==null && (contact==0 || move.kick() && contact==1)) return;
            orient(z,pose,event.getPartialTick());
            float scale = VictimRig.scale(z) / VictimRig.childScale(z);
            pose.scale(-scale,-scale,scale);
            pose.translate(0,-1.501,0);
            var buffer=event.getMultiBufferSource().getBuffer(RenderType.entityTranslucent(WOUNDS));
            for (int i=0; i<4; i++) {
                ModelPart part=rig.parts[i];
                if (part == null || rig.nested(i)) continue;
                pose.pushPose();
                part.translateAndRotate(pose);
                pose.scale(1.014f,1.014f,1.014f);
                pose.translate(0,i==0?.002:-.003,0);
                PartPose saved=part.storePose();
                part.loadPose(PartPose.ZERO);
                part.render(pose,buffer,event.getPackedLight(),OverlayTexture.NO_OVERLAY,1,1,1,
                        body==null ? (i<2 ? .78f : .28f)
                                : body.hit==null || i==body.hit.zone().part ? 1 : i==1 ? .52f : .21f);
                part.loadPose(saved);
                pose.popPose();
            }
        } finally {
            pose.popPose();
            restoreModel();
        }
    }

    public static boolean hasRemains(Object entity) {
        return isVictim(entity) || MeshRagdoll.of(entity)!=null;
    }

    public static boolean isVictim(Object entity) {
        return (victim != null && entity == victim && clip != null) || Remains.of(entity) != null;
    }

    @SubscribeEvent
    public static void hideStandingName(RenderNameTagEvent event) {
        if (isVictim(event.getEntity()) || BodyMesh.capturing==event.getEntity()) event.setResult(Event.Result.DENY);
    }

    @SubscribeEvent
    public static void world(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        PoseStack pose = event.getPoseStack();
        worldView.set(pose.last().pose());
        if (clip == null && heldPlayer == null && allowed(mc) && !mc.options.hideGui) ExecutionMarker.project(mc, event);
        var dispatcher=mc.getEntityRenderDispatcher();
        var source=mc.renderBuffers().bufferSource();
        float partial=event.getPartialTick();
        CombatWounds.pieces(mc,pose,source,event.getCamera().getPosition(),partial);
        MeshRagdoll.draw(pose,source,event.getCamera().getPosition());
        for (Remains body: Remains.bodies) {
            if (body.skull!=null) body.skull.fragments(pose,source,event.getCamera().getPosition(),body.alpha());
            if (!body.actor.isRemoved()) continue;
            Vec3 d=body.anchor.subtract(event.getCamera().getPosition());
            Remains.rendering=body;
            try {
                // The dispatcher establishes the per-entity texture context, even after removal.
                dispatcher.render(body.actor,d.x,d.y,d.z,0,partial,pose,source,
                        dispatcher.getPackedLightCoords(body.actor,partial));
            } finally {
                Remains.rendering=null;
                restoreModel();
            }
        }
        if (clip==null) return;
        Vec3 delta = anchor.subtract(event.getCamera().getPosition());
        // Undo the baked view on world FX once, then use the same level transform
        // as terrain, including camera collision, roll and the return to free look.
        sprayOffset.rotationY((180 - facing) * Mth.DEG_TO_RAD).scale(clip.scale)
                .translate(clip.camera(5), clip.camera(6), clip.camera(7))
                .rotateY(clip.camera(1) * Mth.DEG_TO_RAD)
                .rotateX(-clip.camera(0) * Mth.DEG_TO_RAD)
                .rotateZ(-clip.camera(2) * Mth.DEG_TO_RAD);
        spray.set(worldView).translate((float) delta.x, (float) delta.y, (float) delta.z).mul(sprayOffset);
        if (live != null && (!victim.isRemoved() || Remains.of(victim)!=null)) return;
        detached = true;
        try {
            dispatcher.render(victim, delta.x, delta.y, delta.z, 0, partial, pose, source,
                    live == null ? dispatcher.getPackedLightCoords(mc.player, partial)
                            : dispatcher.getPackedLightCoords(victim, partial));
        } finally {
            detached = false;
            restoreModel();
        }
    }

    public static boolean movementLocked(Player player) {
        return player == Minecraft.getInstance().player && player.isAlive() && !player.isPassenger()
                && !player.isSleeping() && (player == heldPlayer || clip != null && player.level() == victim.level());
    }

    @SubscribeEvent
    public static void movement(MovementInputUpdateEvent event) {
        if (!movementLocked(event.getEntity())) return;
        var input = event.getInput();
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = false;
        // Shift remains the existing cancel action in combat.
        if (live == null) input.shiftKeyDown = false;
        SwordExecution.stopMotion(event.getEntity());
    }

    @SubscribeEvent
    public static void clearMomentum(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player.level().isClientSide
                && movementLocked(event.player)) SwordExecution.stopMotion(event.player);
    }

    @SubscribeEvent
    public static void interaction(InputEvent.InteractionKeyMappingTriggered event) {
        if (live != null || heldPlayer != null) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void crosshair(RenderGuiOverlayEvent.Pre event) {
        if (event.getOverlay().id().equals(VanillaGuiOverlay.CROSSHAIR.id())
                && (clip != null || ExecutionMarker.coversCrosshair())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void lens(ViewportEvent.ComputeFov event) {
        if (clip == null || !event.usedConfiguredFov()) return;
        event.setFOV(event.getFOV() + weight * (clip.camera(3) - event.getFOV()));
    }

    @SubscribeEvent
    public static void hands(RenderHandEvent event) {
        if (clip == null) return;
        Minecraft mc = Minecraft.getInstance();
        boolean main = event.getHand() == InteractionHand.MAIN_HAND;
        boolean match = main && mc.player.getMainArm() == HumanoidArm.RIGHT
                && event.getItemStack().is(sword.getItem());
        if (match && elapsed >= 4.05f) {
            var style = mods.dyinglight2execution.Melee.style(sword);
            if (style != null && !SpartanWeapon.ranged(sword)) {
                CombatHands.idleGrip(idleGrip, style, spartan, Residue.solid(mc.getItemRenderer()
                        .getModel(sword,mc.level,mc.player,mc.player.getId())));
            } else {
                PoseStack idle = new PoseStack();
                idle.mulPoseMatrix(event.getPoseStack().last().pose());
                idle.translate(.56f, -.52f - .6f * event.getEquipProgress(), -.72f);
                mc.getItemRenderer().getModel(sword, mc.level, mc.player, mc.player.getId())
                        .applyTransform(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, idle, false);
                idleGrip.set(idle.last().pose()).mul(inverseBlade);
            }
            handProjection = RenderSystem.getProjectionMatrix().m11();
        } else if (main) {
            handProjection = 0;
        }
        if (match) {
            if (elapsed < HANDOFF) event.setCanceled(true);
        } else if (elapsed < 4.64f) event.setCanceled(true);
        else if (main || handProjection != 0) {
            event.getPoseStack().translate(0, -.84f * (1 - smooth(4.64f, HANDOFF)), 0);
        }
    }

    private static void returnGrip() {
        leftReturn.translation(0, -.55f * smooth(4.28f, 4.65f), 0);
        if (handProjection == 0) {
            // Rehearsal with an empty hand, a swapped/broken sword or a left-handed player.
            rightReturn.translation(.18f * smooth(4.34f, 4.65f), -.81f * smooth(4.34f, 4.65f), 0);
            gripReturn.set(rightReturn);
            return;
        }
        float t = smooth(4.29f, HANDOFF);
        Matrix4f from = clip.swordPose;
        Vector3f start = from.getTranslation(new Vector3f());
        Vector3f end = idleGrip.getTranslation(new Vector3f());
        Vector3f hand = new Vector3f(start).lerp(end, t);
        hand.y -= .065f * Mth.sin(t * Mth.PI);
        Quaternionf rotation = from.getUnnormalizedRotation(new Quaternionf())
                .slerp(idleGrip.getUnnormalizedRotation(new Quaternionf()), t);
        Vector3f scale = from.getScale(new Vector3f()).lerp(idleGrip.getScale(new Vector3f()), t);
        float lens = Mth.lerp(t, 1f, handProjection / RenderSystem.getProjectionMatrix().m11());
        gripReturn.scaling(lens, lens, 1).translate(hand).rotate(rotation).scale(scale)
                .mul(new Matrix4f(from).invert());
        // Slide the wrist down the hilt until the cuff clears the vanilla hand pass.
        rightReturn.scaling(lens, lens, 1).translate(hand.x - start.x,
                hand.y - start.y - .093f * smooth(4.66f, 4.91f), hand.z - start.z);
    }

    @SubscribeEvent
    public static void foreground(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || (clip==null && !Blood.visible())) return;
        var window = Minecraft.getInstance().getWindow();
        if (window.getHeight() <= 0 || window.getWidth() <= 0) return;
        // Use the level projection and depth; the real zombie must occlude the blade.
        PoseStack stack = RenderSystem.getModelViewStack();
        var oldShader = RenderSystem.getShader();
        int oldTexture = RenderSystem.getShaderTexture(0);
        int oldLight = RenderSystem.getShaderTexture(2);
        float[] oldColor = RenderSystem.getShaderColor().clone();
        stack.pushPose();
        try {
            stack.setIdentity();
            RenderSystem.applyModelViewMatrix();
            Minecraft mc = Minecraft.getInstance();
            if (clip!=null) returnGrip();
            RenderSystem.setShader(GameRenderer::getParticleShader);
            RenderSystem.setShaderTexture(0, INK);
            mc.gameRenderer.lightTexture().turnOnLightLayer();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableCull();
            BufferBuilder builder = Tesselator.getInstance().getBuilder();
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            Blood.draw(builder,worldView,event.getCamera().getPosition());
            boolean drawingHands = clip!=null && elapsed < (handProjection == 0 ? 4.64f : HANDOFF);
            if (clip!=null && move==Finisher.KNIFE)
                clip.drawSpray(builder, spray, sprayOffset, anchor, 1 - smooth(4.70f, 4.96f));
            var batch = builder.endOrDiscardIfEmpty();
            if (batch != null) BufferUploader.drawWithShader(batch);
            RenderSystem.enableCull();
            if (drawingHands) {
                drawArms(mc, event.getPartialTick());
                drawSword(mc, event.getPartialTick());
            }
        } finally {
            RenderSystem.enableCull();
            stack.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShaderTexture(0, oldTexture);
            RenderSystem.setShaderTexture(2, oldLight);
            RenderSystem.setShaderColor(oldColor[0], oldColor[1], oldColor[2], oldColor[3]);
            RenderSystem.setShader(() -> oldShader);
        }
    }

    private static void drawArms(Minecraft mc, float partial) {
        if (!(mc.getEntityRenderDispatcher().getRenderer(mc.player) instanceof PlayerRenderer renderer)) return;
        var model = renderer.getModel();
        int light = mc.getEntityRenderDispatcher().getPackedLightCoords(mc.player, partial);
        if (move.kick() && elapsed > .54f && elapsed < 1.24f) {
            skinLimb(mc,clip.leg,model.rightLeg,model.rightPants,PlayerModelPart.RIGHT_PANTS_LEG,light,
                    mc.renderBuffers().bufferSource());
        }
        drawArm(mc, clip.rightArm, model.rightArm, model.rightSleeve, PlayerModelPart.RIGHT_SLEEVE, light);
        drawArm(mc, clip.leftArm, model.leftArm, model.leftSleeve, PlayerModelPart.LEFT_SLEEVE, light);
    }

    private static void drawArm(Minecraft mc, Matrix4f matrix, ModelPart arm, ModelPart sleeve,
                                PlayerModelPart layer, int light) {
        Matrix4f finalPose = new Matrix4f(layer == PlayerModelPart.RIGHT_SLEEVE ? rightReturn : leftReturn).mul(matrix);
        skinLimb(mc,finalPose,arm,sleeve,layer,light,mc.renderBuffers().bufferSource());
    }

    static void skinLimb(Minecraft mc, Matrix4f matrix, ModelPart arm, ModelPart sleeve,
                         PlayerModelPart layer, int light, MultiBufferSource source) {
        if (arm.isEmpty()) return;
        var cube = arm.getRandomCube(CUBES);
        var pose = new PoseStack();
        pose.mulPoseMatrix(matrix);
        pose.last().normal().set(pose.last().pose()).invert().transpose();
        // Centre each vanilla arm on its own pivot. Slim arms and wide arms have
        // different offsets and UVs, all supplied by the active PlayerRenderer.
        pose.scale(.77f, 16f / (cube.maxY - cube.minY), .77f);
        pose.translate(-(cube.maxX + cube.minX) / 32f, -cube.minY / 16f, -(cube.maxZ + cube.minZ) / 32f);
        ResourceLocation skin = mc.player.getSkinTextureLocation();
        renderPart(arm, pose, source.getBuffer(RenderType.entitySolid(skin)), light);
        if (mc.player.isModelPartShown(layer)) {
            renderPart(sleeve, pose, source.getBuffer(RenderType.entityTranslucent(skin)), light);
        }
        if (layer != PlayerModelPart.RIGHT_PANTS_LEG) {
            Residue.arm(mc.player.isModelPartShown(layer) ? sleeve : arm,pose,source,light);
        }
    }

    private static void renderPart(ModelPart part, PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer vertices, int light) {
        PartPose saved = part.storePose();
        boolean visible = part.visible;
        try {
            part.visible = true;
            part.loadPose(PartPose.ZERO);
            part.render(pose, vertices, light, OverlayTexture.NO_OVERLAY);
        } finally {
            part.loadPose(saved);
            part.visible = visible;
        }
    }

    private static void drawSword(Minecraft mc, float partial) {
        PoseStack pose = new PoseStack();
        pose.mulPoseMatrix(gripReturn);
        pose.mulPoseMatrix(clip.swordPose);
        // Vanilla handheld models have a diagonal grip near texel (3, 13).
        pose.mulPoseMatrix(blade);
        pose.last().normal().set(pose.last().pose()).invert().transpose();
        var source = mc.renderBuffers().bufferSource();
        mc.getItemRenderer().renderStatic(mc.player, sword, ItemDisplayContext.NONE, false, pose,
                source, mc.level, mc.getEntityRenderDispatcher().getPackedLightCoords(mc.player, partial),
                OverlayTexture.NO_OVERLAY, mc.player.getId());
        if (contact>0) {
            Residue.weapon(mc.getItemRenderer().getModel(sword,mc.level,mc.player,mc.player.getId()),pose,source,
                    mc.getEntityRenderDispatcher().getPackedLightCoords(mc.player,partial));
        }
        source.endBatch();
    }

    @SubscribeEvent
    public static void hint(RenderGuiEvent.Post event) {
        if (clip == null) ExecutionMarker.draw(event.getGuiGraphics());
    }

    @SubscribeEvent
    public static void stains(RenderGuiEvent.Post event) {
        float amount = Math.max(Blood.lensWeight(),clip==null ? 0 : clip.camera(4));
        if (amount <= .001f && !Blood.lensVisible()) return;
        GuiGraphics gui = event.getGuiGraphics();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            gui.setColor(1, 1, 1, amount);
            gui.blit(LENS, 0, 0, 0f, 0f, gui.guiWidth(), gui.guiHeight(), gui.guiWidth(), gui.guiHeight());
            gui.setColor(1,1,1,1);
            Blood.screen(gui);
        } finally {
            gui.setColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
        }
    }
}
