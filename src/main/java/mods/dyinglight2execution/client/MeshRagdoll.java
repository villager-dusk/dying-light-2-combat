package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import mods.dyinglight2execution.Impact;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Renderer-independent ragdoll for creatures without the six humanoid bones. */
public final class MeshRagdoll implements CorpseStrike.Body {
    static final List<MeshRagdoll> bodies=new ArrayList<>();
    static final List<MeshRagdoll> debris=new ArrayList<>();
    private static final Map<LivingEntity,Integer> wounds=new IdentityHashMap<>();
    private record Pose(int tick,int frame,BodyMesh mesh) {}
    private static final Map<LivingEntity,Pose> poses=new IdentityHashMap<>();
    private static final double STEP=1.0/60;
    private final LivingEntity actor;
    private final Part[] parts=new Part[7];
    private final float born=Blood.now;
    private final boolean flesh;
    private final boolean fragment;
    private float clock,lastHit=born;
    final RigidScene scene;
    private boolean landed;

    private final class Part {
        final BodyMesh.Section skin;
        final Vec3 center,half;
        final RigidScene.Piece bone;
        final int id;
        Vec3 socket;
        boolean free;
        Part(int id,BodyMesh.Section skin,float yaw,Vec3 impulse) {
            this.id=id;
            this.skin=skin;
            center=skin.center();
            half=skin.max.subtract(skin.min).scale(.5);
            var turn=new Quaternionf().rotationY(-yaw*Mth.DEG_TO_RAD);
            Vec3 pos=actor.getPosition(Minecraft.getInstance().getFrameTime()).add(RigidScene.rotate(turn,center));
            Vec3 velocity=impulse.scale(id==4 || id==5 ? .31 : 1);
            if (!actor.onGround()) velocity=velocity.add(0,Mth.clamp(actor.getDeltaMovement().y*20,-12,0),0);
            double k=id==1 ? 1.62 : id==6 ? .94 : .56;
            Vec3 spin=new Vec3(impulse.z*k+.83,.26*(id-3),-impulse.x*k+.43);
            double mass=Mth.clamp(half.x*half.y*half.z*480,.5,id==1?36:16);
            bone=scene.new Piece(pos,turn,half,mass,velocity,spin,skin.supportPoints(center));
        }

        void connect(Part root) {
            if (root==null) return;
            socket=new Vec3(
                    Mth.clamp(root.center.x,skin.min.x,skin.max.x),
                    Mth.clamp(root.center.y,skin.min.y,skin.max.y),
                    Mth.clamp(root.center.z,skin.min.z,skin.max.z));
            Vec3 limit=id==6?new Vec3(.48,.56,.41):id==0?new Vec3(.81,1.1,.69):new Vec3(1.63,1.05,1.28);
            bone.join(root.bone,socket.subtract(root.center),socket.subtract(center),limit.reverse(),limit);
        }

        void draw(PoseStack stack,MultiBufferSource buffers,Vec3 eye) {
            Vec3 pos=bone.display(),d=pos.subtract(eye);
            if (d.lengthSqr()>64*64) return;
            stack.pushPose();
            stack.translate(d.x,d.y,d.z);
            stack.mulPose(bone.orientation());
            stack.translate(-center.x,-center.y,-center.z);
            int light=Blood.lightAt(pos.x,pos.y,pos.z);
            var wound=TorsoWound.of(actor);
            if (wound!=null && (id==1 || id==6))
                wound.draw(skin,id,actor,stack,buffers,light,OverlayTexture.NO_OVERLAY);
            else skin.draw(stack,buffers,light,OverlayTexture.NO_OVERLAY,true);
            stack.popPose();
        }
    }

    private MeshRagdoll(LivingEntity actor,BodyMesh mesh,Vec3 impulse,float dwell,int missing,int only) {
        this.actor=actor;
        scene=new RigidScene(actor);
        flesh=Impact.material(actor)==Impact.Surface.FLESH;
        fragment=only>=0;
        clock=born+dwell;
        for (int i=0;i<parts.length;i++) {
            var skin=mesh.sections[i];
            if (skin.faces.isEmpty() || (missing & 1<<i)!=0 || fragment && i!=only) continue;
            parts[i]=new Part(i,skin,mesh.yaw,impulse);
        }
        if (fragment) {
            parts[only].free=true;
            return;
        }
        for (var p:parts) {
            if (p==null || p.id==1) continue;
            Part parent=(p.id==4 || p.id==5) && parts[6]!=null ? parts[6] : parts[1];
            p.connect(parent);
        }
    }

    private static Vec3 lift(Vec3 force,double energy) {
        return force.multiply(1,.16,1).normalize().scale(energy).add(0,.68,0);
    }

    static void contact(LivingEntity actor,Impact hit,float energy,float hold) {
        if (of(actor)!=null || !hit.lethal() && hit.injury()!=Impact.Injury.SEVER) return;
        var mesh=BodyMesh.capture(actor,Minecraft.getInstance().getFrameTime());
        if (mesh==null) return;
        int missing=wounds.getOrDefault(actor,0);
        int slot=hit.zone().part;
        if (mesh.horizontal && hit.zone().leg()) {
            Vec3 d=hit.point().subtract(actor.position()).yRot(mesh.yaw*Mth.DEG_TO_RAD);
            if (d.z>0) slot-=2;
        }
        if (mesh.sections[slot].faces.isEmpty()) {
            Vec3 local=hit.point().subtract(actor.position()).yRot(mesh.yaw*Mth.DEG_TO_RAD);
            double best=Double.MAX_VALUE;
            for (int i=2;i<mesh.sections.length;i++) {
                if (mesh.sections[i].faces.isEmpty() || (missing&1<<i)!=0) continue;
                double d=local.distanceToSqr(mesh.sections[i].center());
                if (d<best) { best=d; slot=i; }
            }
        }
        Vec3 impulse=lift(hit.impulse(),energy*(hit.bluntImpact()?2.45:1.78));
        if (!hit.lethal()) {
            if ((missing & 1<<slot)!=0 || mesh.sections[slot].faces.isEmpty()) return;
            wounds.put(actor,missing|1<<slot);
            var piece=new MeshRagdoll(actor,mesh,impulse.add(0,2.41,0),0,0,slot);
            if (debris.size()>=16) debris.remove(0);
            debris.add(piece);
            return;
        }
        var body=new MeshRagdoll(actor,mesh,impulse,Math.min(.1f,hold*.037f),missing,-1);
        if (bodies.size()>=8) bodies.remove(0);
        bodies.add(body);
        // A humanoid torso stays articulated when opened. Reserve bisection for split hits.
        if (hit.injury()==Impact.Injury.OPEN && TorsoWound.of(actor)!=null) return;
        if (hit.injury()==Impact.Injury.SEVER || hit.injury()==Impact.Injury.SPLIT
                || hit.injury()==Impact.Injury.OPEN || hit.injury()==Impact.Injury.CRUSH) {
            if (slot==1) slot=6;
            if (!body.attached(slot)) slot=0;
            if (body.attached(slot)) body.strike(slot,hit.point(),impulse.add(0,2.4,0),true);
        }
    }

    static void clear() {
        bodies.clear();
        debris.clear();
        wounds.clear();
        poses.clear();
    }

    static MeshRagdoll of(Object actor) {
        for (var b:bodies) if (b.actor==actor) return b;
        return null;
    }

    static int missing(LivingEntity entity) { return wounds.getOrDefault(entity,0); }
    int detached() {
        int count=0;
        for (var p:parts) if (p!=null && p.free) count++;
        return count;
    }
    public LivingEntity actor() { return actor; }
    public int count() { return parts.length; }
    public boolean attached(int i) { return parts[i]!=null && !parts[i].free; }
    public boolean loose(int i) { return parts[i]!=null && parts[i].free; }
    public Vec3 jointAt(int i) {
        var p=parts[i];
        return p.socket==null ? p.bone.display() :
                p.bone.display().add(RigidScene.rotate(p.bone.orientation(),p.socket.subtract(p.center)));
    }
    public Vec3 tipAt(int i) {
        var p=parts[i];
        Vec3 pos=p.bone.display();
        return pos.add(pos.subtract(jointAt(i)).scale(.67));
    }
    public double radius(int i) {
        Vec3 h=parts[i].half;
        return Mth.clamp(Math.sqrt(h.x*h.y+h.y*h.z+h.z*h.x)*.54,.062,.62);
    }
    boolean rear(int id,Vec3 eye) {
        var p=parts[id];
        return p.bone.local(eye).z<0;
    }

    public void strike(int id,Vec3 point,Vec3 force,boolean sever) {
        Part p=parts[id];
        if (sever) {
            p.free=true;
            if (Blood.now>born+.1f) p.bone.separate(force);
            else p.bone.release();
            if (flesh) Blood.trickle(p.bone.pos,jointAt(id),Blood.now);
        }
        p.bone.strike(point,force);
        lastHit=Blood.now;
    }

    private boolean advance(Minecraft mc) {
        if (actor.level()!=mc.level || Blood.now<born || Blood.now-lastHit>15
                || !fragment && Blood.now-born>.4f && actor.isAlive() && !actor.isRemoved()
                || mc.player.distanceToSqr(actor.position())>4096) return true;
        for (int n=0;n<10 && clock+STEP<=Blood.now;n++,clock+=STEP) {
            scene.step();
            if (landed || fragment) continue;
            for (var p:parts) if (p!=null && (p.id==1 || p.id==6) && p.bone.landing>1.05) {
                landed=true;
                ImpactEffects.landing(p.bone.contact,p.bone.landing);
                if (flesh && detached()>0) Blood.landing(p.bone.contact,p.bone.v.normalize(),p.bone.landing);
                break;
            }
        }
        scene.alpha=Mth.clamp((float)((Blood.now-clock)/STEP),0,1);
        return false;
    }

    static void tick(Minecraft mc) {
        bodies.removeIf(b -> b.advance(mc));
        debris.removeIf(b -> b.advance(mc));
        wounds.keySet().removeIf(z -> z.isRemoved() || z.level()!=mc.level);
        poses.keySet().removeIf(z -> z.isRemoved() || !wounds.containsKey(z) && TorsoWound.of(z)==null
                || mc.player==null || mc.player.distanceToSqr(z)>4096);
    }

    static void draw(PoseStack stack,MultiBufferSource buffers,Vec3 eye) {
        for (var b:bodies) for (var p:b.parts) if (p!=null) p.draw(stack,buffers,eye);
        for (var b:debris) for (var p:b.parts) if (p!=null) p.draw(stack,buffers,eye);
    }

    // Draw an amputated living creature from its current pose. Shared models and all
    // their layer visibility flags are untouched when the next creature is rendered.
    public static boolean replace(Entity entity,double x,double y,double z,float partial,
                                  PoseStack stack,MultiBufferSource source,int light) {
        if (!(entity instanceof LivingEntity actor) || BodyMesh.capturing!=null) return false;
        if (of(actor)!=null) return true;
        int mask=missing(actor);
        var wound=TorsoWound.of(actor);
        if (mask==0 && (wound==null || !wound.onMesh) || actor.isInvisible() || KnifePreview.isVictim(actor)) return false;
        // Reuse the clipped vertices for repeat render passes at the same pose.
        int frame=(int)(partial*3);
        Pose pose=poses.get(actor);
        if (pose==null || pose.tick!=actor.tickCount || pose.frame!=frame) {
            var snapshot=BodyMesh.capture(actor,partial);
            if (snapshot==null) return false;
            pose=new Pose(actor.tickCount,frame,snapshot);
            poses.put(actor,pose);
        }
        var mesh=pose.mesh;
        stack.pushPose();
        stack.translate(x,y,z);
        stack.mulPose(Axis.YP.rotationDegrees(-mesh.yaw));
        int overlay=OverlayTexture.pack(OverlayTexture.u(0),OverlayTexture.v(actor.hurtTime>7));
        for (int i=0;i<mesh.sections.length;i++) if ((mask & 1<<i)==0 && !mesh.sections[i].faces.isEmpty()) {
            if (wound!=null && (i==1 || i==6)) wound.draw(mesh.sections[i],i,actor,stack,source,light,overlay);
            else mesh.sections[i].draw(stack,source,light,overlay,true);
        }
        stack.popPose();
        return true;
    }
}
