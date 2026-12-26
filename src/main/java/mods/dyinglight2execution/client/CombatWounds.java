package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import mods.dyinglight2execution.DyingLight2Execution;
import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Impact.Injury;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import net.minecraft.world.phys.Vec3;

/** Injuries belong to a tracked mob, never to a shared renderer or the player's inventory. */
public final class CombatWounds {
    static final ResourceLocation INK = ResourceLocation.fromNamespaceAndPath(
            DyingLight2Execution.MOD_ID,"textures/effect/ink.png");
    private static final ModelPart.Cube UNIT = new ModelPart.Cube(0,0,-.5f,-.5f,-.5f,1,1,1,
            0,0,0,false,16,16,EnumSet.allOf(Direction.class));
    private static final int DARK=0x490d15, RED=0x9b1b27, MUSCLE=0xca3943, BONE=0xe3ba8f;
    private static final Map<LivingEntity,Mark> marks = new IdentityHashMap<>();
    static final List<Flight> loose = new ArrayList<>();
    private record Departed(LivingEntity actor,float time) {}
    private static final Map<Integer,Departed> departed=new java.util.LinkedHashMap<>();

    // An armor stand, or a modded actor which dies instantly, can be untracked
    // before its damage packet arrives. Only a confirmed lethal hit consumes it.
    static void remember(LivingEntity actor) {
        var mc=Minecraft.getInstance();
        if (actor.level()!=mc.level || mc.player==null || mc.player.distanceToSqr(actor)>32*32
                || KnifePreview.hasRemains(actor)) return;
        if (departed.size()>=32) departed.remove(departed.keySet().iterator().next());
        departed.put(actor.getId(),new Departed(actor,Blood.now));
    }

    private record Scar(Impact hit,boolean back,float born) {}

    private static final class Mark {
        final List<Scar> scars=new ArrayList<>(3);
        int missing;
        Impact hit;
        float when;
    }

    static void clear() {
        TorsoWound.clear();
        departed.clear();
        marks.clear();
        loose.clear();
    }

    static boolean missing(LivingEntity mob,int part) {
        Mark m=marks.get(mob);
        return m!=null && (m.missing & (1<<part))!=0;
    }

    static void contact(Impact hit,float energy,float hold) {
        if (hit.injury()==Injury.NONE) return;
        Minecraft mc=Minecraft.getInstance();
        if (mc.level==null) return;
        LivingEntity victim;
        if (mc.level.getEntity(hit.target()) instanceof LivingEntity current) victim=current;
        else {
            var entry=departed.remove(hit.target());
            if (!hit.lethal() || entry==null || entry.actor.level()!=mc.level || Blood.now-entry.time>.5f) return;
            victim=entry.actor;
        }
        if (victim.isInvisible() || KnifePreview.hasRemains(victim)) return;
        TorsoWound.contact(victim,hit);
        var renderer=mc.getEntityRenderDispatcher().getRenderer(victim);
        if (victim.isBaby() || victim instanceof net.minecraft.world.entity.monster.EnderMan
                || victim instanceof net.minecraft.world.entity.player.Player || hit.surface()!=Impact.Surface.FLESH
                || !(renderer instanceof LivingEntityRenderer<?,?> living)
                || !(living.getModel() instanceof HumanoidModel<?>)) {
            var wound=TorsoWound.of(victim);
            if (wound!=null) wound.onMesh=true;
            MeshRagdoll.contact(victim,hit,energy,hold);
            return;
        }
        var mark=marks.computeIfAbsent(victim,k -> new Mark());
        mark.hit=hit;
        mark.when=Blood.now;
        if (hit.injury()==Injury.CUT || hit.injury()==Injury.BRUISE || hit.injury()==Injury.CRUSH) {
            float yaw=hit.zone()==Impact.Zone.HEAD ? victim.getYHeadRot() : victim.yBodyRot;
            boolean back=hit.point().subtract(victim.position()).dot(Vec3.directionFromRotation(0,yaw))<0;
            mark.scars.removeIf(s -> s.hit.zone()==hit.zone() && s.back==back);
            if (mark.scars.size()==3) mark.scars.remove(0);
            mark.scars.add(new Scar(hit,back,Blood.now));
        }
        if (hit.lethal()) {
            new Remains(victim,hit,energy,hold);
        } else if (hit.injury()==Injury.SEVER && (hit.zone().arm() || hit.zone().leg()) && !missing(victim,hit.zone().part)) {
            mark.missing |= 1<<hit.zone().part;
            if (loose.size()>=12) loose.remove(0);
            loose.add(new Flight(victim,hit,energy));
        }
    }

    public static boolean flashEnded(LivingEntity victim) {
        if (victim.hurtTime<=0 || victim.hurtTime>8) return false;
        var mark=marks.get(victim);
        if (mark==null) return false;
        float t=Blood.now-mark.when;
        return t>.10f && t<.52f;
    }

    static void advance(Minecraft mc) {
        TorsoWound.advance(mc);
        departed.values().removeIf(e -> e.actor.level()!=mc.level || Blood.now-e.time>.5f);
        marks.entrySet().removeIf(e -> {
            var z=e.getKey();
            Mark mark=e.getValue();
            return z.level()!=mc.level || z.isRemoved() && Remains.of(z)==null
                    || Blood.now<mark.when || mark.missing==0 && Blood.now-mark.when>12 && TorsoWound.of(z)==null;
        });
        loose.removeIf(f -> f.mob.level()!=mc.level || Blood.now-f.born>12 || Blood.now<f.born);
        for (var f:loose) f.step();
    }

    // A living victim's severed limb has the same two rigid segments as a corpse.
    static final class Flight implements CorpseStrike.Body {
        final LivingEntity mob;
        final int part;
        final Vec3 force;
        final float born=Blood.now,scale;
        final RigidScene scene;
        final ArticulatedLimb limb;
        Vec3 center;
        int tick;
        Flight(LivingEntity mob,Impact hit,float energy) {
            this.mob=mob;
            part=hit.zone().part;
            force=hit.impulse();
            scale=VictimRig.scale(mob);
            center=hit.point();
            scene=new RigidScene(mob);
            var rotation=new Quaternionf().rotationY((float)Math.toRadians(180-mob.yBodyRot))
                    .rotateZ((float)Math.PI).rotateX(part<4?-1.24f:0);
            Vec3 lever=RigidScene.rotate(rotation,new Vec3(0,-.1875*scale,0));
            Vec3 velocity=force.scale(2.4+energy).add(0,3.35,0);
            Vec3 spin=lever.cross(velocity).scale(10).add(0,hit.side()*3.6,hit.side()*2.1);
            double mass=part<4?4:9;
            var upper=scene.new Piece(center.add(lever),rotation,new Vec3(.125,.1875,.125).scale(scale),
                    mass*.56,velocity.add(spin.cross(lever)),spin,null);
            limb=new ArticulatedLimb(scene,upper,part,scale,mass*.44);
        }
        public LivingEntity actor() { return mob; }
        public int count() { return part+1; }
        public boolean attached(int i) { return false; }
        public boolean loose(int i) { return i==part; }
        public ArticulatedLimb limb(int i) { return limb; }
        public Vec3 jointAt(int i) { return limb.upper.at(limb.center.reverse()); }
        public Vec3 tipAt(int i) { return limb.lower.at(new Vec3(0,.1875*scale,0)); }
        public double radius(int i) { return .125*scale; }
        public void strike(int i,Vec3 point,Vec3 force,boolean sever) {
            limb.nearest(point).strike(point,force);
        }
        void step() {
            for (int n=0;n<10 && tick+1<=(Blood.now-born)*60;n++,tick++) {
                scene.step();
                center=limb.upper.pos.lerp(limb.lower.pos,.5);
                if (tick<39 && tick%3==0 && mob.isAlive()) {
                    Vec3 facing=Vec3.directionFromRotation(0,mob.yBodyRot);
                    Vec3 shoulder=mob.position().add(0,part<4 ? 1.38 : .71,0)
                            .add(new Vec3(-facing.z,0,facing.x).scale((part%2==0?1:-1)*(part<4?.29:.12)));
                    Blood.tear(shoulder,center,force,tick,Blood.now);
                }
            }
            scene.alpha=net.minecraft.util.Mth.clamp((Blood.now-born)*60-tick,0,1);
        }
    }

    static void pieces(Minecraft mc,PoseStack stack,MultiBufferSource buffers,Vec3 eye,float partial) {
        for (var f:loose) {
            var renderer=mc.getEntityRenderDispatcher().getRenderer(f.mob);
            if (eye.distanceToSqr(f.center)>1024 || !(renderer instanceof LivingEntityRenderer<?,?> living)
                    || !(living.getModel() instanceof HumanoidModel<?> h)) continue;
            var arm=switch (f.part) {
                case 2 -> h.rightArm;
                case 3 -> h.leftArm;
                case 4 -> h.rightLeg;
                default -> h.leftLeg;
            };
            PartPose old=arm.storePose();
            boolean visible=arm.visible;
            Vec3 d=f.limb.upper.display().subtract(eye);
            int light=Blood.lightAt(f.center.x,f.center.y,f.center.z);
            stack.pushPose();
            try {
                stack.translate(d.x,d.y,d.z);
                stack.mulPose(f.limb.upper.orientation());
                Vec3 c=f.limb.center;
                stack.translate(-c.x,-c.y,-c.z);
                stack.scale(f.scale,f.scale,f.scale);
                arm.loadPose(PartPose.ZERO);
                arm.visible=true;
                f.limb.draw(f.mob,arm,stack,buffers,light);
                new Mesh(stack,buffers,light).cap(f.part);
            } finally {
                arm.loadPose(old);
                arm.visible=visible;
                stack.popPose();
            }
        }
    }

    /** Called in model space after setupAnim, before the skin and armor layers are submitted. */
    public static void draw(LivingEntity mob,EntityModel<?> model,PoseStack stack,MultiBufferSource buffers,int light) {
        if (mob.isInvisible() || BodyMesh.capturing!=null) return;
        Remains body=Remains.of(mob);
        if (body!=null && body.skull!=null) KnifePreview.drawSkull(body,model,stack,buffers,light);
        if (mob.isBaby()) return;
        if (!(model instanceof HumanoidModel<?> h)) {
            var wound=TorsoWound.of(mob);
            if (wound!=null && Remains.of(mob)!=null && KnifePreview.torso()!=null)
                wound.drawModel(mob,KnifePreview.torso(),stack,buffers,light);
            return;
        }
        Mark mark=marks.get(mob);
        if (mark==null && body==null) return;
        if (KnifePreview.isVictim(mob) && body==null) {
            // A finisher takes over the pose, but should not regrow a missing arm.
            if (missing(mob,2)) h.rightArm.visible=false;
            if (missing(mob,3)) h.leftArm.visible=false;
            if (missing(mob,4)) h.rightLeg.visible=false;
            if (missing(mob,5)) h.leftLeg.visible=false;
            return;
        }
        Impact hit=body!=null ? body.hit : mark.hit;
        var torso=TorsoWound.of(mob);
        if (body==null && (mark.missing!=0 || torso!=null)) ImpactEffects.save(mob,h);
        if (torso!=null) torso.drawModel(mob,h.body,stack,buffers,light);
        ModelPart[] parts={h.head,h.body,h.rightArm,h.leftArm,h.rightLeg,h.leftLeg};
        if (body!=null) for (int i=2;i<6;i++) {
            if (body.limbs[i]==null || !parts[i].visible || missing(mob,i)) continue;
            body.limbs[i].draw(mob,parts[i],stack,buffers,light);
            parts[i].visible=false;
        }
        var mesh=new Mesh(stack,buffers,light);
        for (int i=0;i<6;i++) {
            if (missing(mob,i)) parts[i].visible=false;
            else if (body!=null && body.cut(i)) {
                stack.pushPose();
                parts[i].translateAndRotate(stack);
                mesh.cap(i);
                stack.popPose();
            }
        }
        stack.pushPose();
        h.body.translateAndRotate(stack);
        for (int i=0;i<6;i++) {
            if (!(missing(mob,i) || body!=null && body.cut(i))) continue;
            if (i==0) {
                mesh.box(0,-.28f,0,4.8f,1,3.6f,DARK);
                mesh.box(.4f,-.65f,-.3f,1.55f,1.45f,1.4f,BONE);
                mesh.box(-1.4f,-.6f,-1.2f,1.3f,1.36f,1.24f,RED);
            } else if (i!=1) {
                int sign=i%2==0 ? -1 : 1;
                float x=(i<4?4:2)*sign,y=i<4 ? 1.94f : 12;
                mesh.box(x,y,0,i<4?1.35f:3.9f,i<4?4:1.18f,3.8f,RED);
                mesh.box(x+.35f*sign,y+.48f,-.45f,1.5f,1.5f,1.5f,BONE);
            }
        }
        if (body!=null && hit!=null && hit.injury()==Injury.SPLIT) mesh.split();
        stack.popPose();
        if (mark==null) return;
        for (var scar:mark.scars) {
            int i=scar.hit.zone().part;
            if (!parts[i].visible || Blood.now-scar.born>12 || body!=null && body.cut(i)) continue;
            stack.pushPose();
            parts[i].translateAndRotate(stack);
            if (scar.back) {
                float x=(i==2 ? -1 : i==3 ? 1 : 0)/16f;
                stack.translate(x,0,0);
                stack.mulPose(Axis.YP.rotationDegrees(180));
                stack.translate(-x,0,0);
            }
            mesh.scar(scar.hit);
            stack.popPose();
        }
    }

    static final class Mesh {
        final PoseStack pose;
        final VertexConsumer buffer;
        final int light;
        Mesh(PoseStack pose,MultiBufferSource buffers,int light) {
            this.pose=pose;
            this.light=light;
            buffer=buffers.getBuffer(RenderType.entityCutoutNoCull(INK));
        }
        void box(float x,float y,float z,float w,float h,float d,int color) {
            pose.pushPose();
            pose.translate(x/16,y/16,z/16);
            pose.scale(w,h,d);
            UNIT.compile(pose.last(),buffer,light,OverlayTexture.NO_OVERLAY,
                    (color>>16 & 255)/255f,(color>>8 & 255)/255f,(color & 255)/255f,1);
            pose.popPose();
        }
        void cap(int part) {
            float x=part==2 ? -1 : part==3 ? 1 : 0;
            float y=part==2 || part==3 ? -2 : 0;
            float s=part==0 ? 1 : -1;
            box(x,y,0,4.05f,.84f,4.05f,DARK);
            box(x-.72f,y+.46f*s,.36f,2.45f,.77f,2.5f,RED);
            box(x+.45f,y+.65f*s,-.54f,1.08f,1.67f,1.14f,BONE);
        }
        void scar(Impact hit) {
            int i=hit.zone().part;
            float rowAt=24-hit.height()*31.2f;
            float y=i==0 ? Math.max(-6,Math.min(-2,rowAt)) : i==1 ? Math.max(2,Math.min(10,rowAt)) :
                    Math.max(1,Math.min(i<4 ? 8 : 10,rowAt-(i<4 ? 2 : 12)));
            float z=i==0 ? -4.06f : -2.06f;
            float mid=i==2 ? -1 : i==3 ? 1 : 0;
            if (hit.injury()==Injury.BRUISE || hit.piercing()) {
                boolean punch=hit.injury()==Injury.BRUISE;
                float size=punch ? 1.55f : .84f;
                box(mid,y,z,size*2,2.21f,.19f,punch ? 0x502536 : DARK);
                box(mid+.23f,y-.67f,z-.09f,size,1.84f,.16f,punch ? 0x62303a : RED);
                box(mid-.31f,y+.65f,z-.13f,size*.59f,punch ? 1.31f : 2.34f,.15f,DARK);
                return;
            }
            for (int n=-2;n<=2;n++) {
                float x=n*(i<2 ? 1.21f : .54f)+mid;
                float row=y+n*hit.side()*(hit.injury()==Injury.CUT ? .58f : .24f);
                box(x,row,z,i<2 ? 1.44f : .71f,1.6f,.18f,DARK);
                box(x,row+.21f,z-.08f,i<2 ? 1.25f : .6f,.68f,.19f,RED);
            }
            if (hit.injury()==Injury.CRUSH) {
                box(.38f,-4,-4.26f,4.4f,3.6f,.62f,DARK);
                box(-.34f,-4.7f,-4.57f,2.68f,1.3f,.46f,MUSCLE);
                box(1.3f,-3.4f,-4.58f,1.08f,.83f,.49f,BONE);
            }
        }
        void split() {
            box(0,12,.05f,7.91f,1.28f,4.35f,DARK);
            box(.2f,12.71f,1.28f,1.24f,2.34f,1.1f,BONE);
            box(-1.83f,12.7f,-1.1f,2.4f,1.56f,1.91f,RED);
        }
    }
}
