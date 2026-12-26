package mods.dyinglight2execution.client;

import mods.dyinglight2execution.ExecutionSync.Trace;
import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Melee;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Only server-authored traces reach accept. No client-selected entity id is sent back. */
final class CorpseStrike {
    interface Body {
        LivingEntity actor();
        int count();
        Vec3 jointAt(int part);
        Vec3 tipAt(int part);
        double radius(int part);
        boolean attached(int part);
        default ArticulatedLimb limb(int part) { return null; }
        boolean loose(int part);
        void strike(int part,Vec3 point,Vec3 force,boolean sever);
    }

    record Pick(Body body,int part,Vec3 point) {}

    static boolean aimed(Player player) {
        Vec3 eye=player.getEyePosition();
        Vec3 end=eye.add(player.getLookAngle().scale(Math.min(8,player.getEntityReach())));
        var limit=player.level().clip(new ClipContext(eye,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        return pick(eye,limit.getLocation())!=null;
    }

    static Pick pick(Vec3 eye,Vec3 end) {
        if (eye.distanceToSqr(end)<1e-6 || eye.distanceToSqr(end)>64.01) return null;
        Pick best=null;
        for (var body:Remains.bodies) best=nearer(best,body,eye,end);
        for (var body:MeshRagdoll.bodies) best=nearer(best,body,eye,end);
        for (var body:MeshRagdoll.debris) best=nearer(best,body,eye,end);
        for (var body:CombatWounds.loose) best=nearer(best,body,eye,end);
        return best;
    }

    private static Pick nearer(Pick best,Body body,Vec3 eye,Vec3 end) {
        boolean alive=body.actor().isAlive() && !body.actor().isRemoved();
        for (int part=0;part<body.count();part++) {
            if (!body.loose(part) && (alive || !body.attached(part))) continue;
            var limb=body.limb(part);
            if (limb!=null) {
                Vec3 a=limb.upper.intercept(eye,end),b=limb.lower.intercept(eye,end);
                Vec3 point=a==null || b!=null && eye.distanceToSqr(b)<eye.distanceToSqr(a)?b:a;
                if (point!=null && (best==null || eye.distanceToSqr(point)<eye.distanceToSqr(best.point)))
                    best=new Pick(body,part,point);
                continue;
            }
            if (part==0 && body instanceof Remains split && split.skull!=null) {
                Vec3 point=split.skull.intercept(eye,end);
                if (point!=null && (best==null || eye.distanceToSqr(point)<eye.distanceToSqr(best.point)))
                    best=new Pick(body,part,point);
                continue;
            }
            if (part==1 && body instanceof Remains human) {
                Vec3 point=human.torsoIntercept(eye,end);
                if (point!=null && (best==null || eye.distanceToSqr(point)<eye.distanceToSqr(best.point)))
                    best=new Pick(body,part,point);
                continue;
            }
            Vec3 a=body.jointAt(part), b=body.tipAt(part);
            double r=body.radius(part);
            int slices=Math.min(12,Math.max(1,(int)Math.ceil(a.distanceTo(b)/r)));
            for (int k=0;k<=slices;k++) {
                Vec3 center=a.lerp(b,(double)k/slices);
                var box=AABB.ofSize(center,2*r,2*r,2*r);
                var point=box.contains(eye) ? eye : box.clip(eye,end).orElse(null);
                if (point==null || best!=null && eye.distanceToSqr(point)>=eye.distanceToSqr(best.point)) continue;
                var block=body.actor().level().clip(new ClipContext(eye,center,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,Minecraft.getInstance().player));
                if (block.getType()==HitResult.Type.MISS) best=new Pick(body,part,point);
            }
        }
        return best;
    }

    static void accept(Trace trace) {
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.player==null || mc.player.distanceToSqr(trace.from())>32*32
                || !(mc.level.getEntity(trace.source()) instanceof Player)) return;
        Pick pick=pick(trace.from(),trace.to());
        if (pick==null) return;
        Body body=pick.body;
        int part=pick.part;
        boolean opened=false,chest=false,back=false;
        if (!body.loose(part) && (part==1 || part==6) && TorsoWound.blade(trace.style())) {
            if (body instanceof Remains human) {
                chest=human.torsoLocal(pick.point).y<6.47/16;
                back=human.torsoLocal(trace.from()).z>0;
            } else if (body instanceof MeshRagdoll mesh) {
                chest=part==1;
                back=mesh.rear(part,trace.from());
            }
            opened=TorsoWound.cut(body.actor(),chest,back,trace.side(),
                    trace.action()!=Melee.Action.LIGHT || trace.combo()==2);
        }
        // Once that face is fully opened a further cut can separate a joint.
        if (!opened && part==1 && body.attached(part)) {
            double best=Double.MAX_VALUE;
            for (int i=0;i<body.count();i++) {
                if (i==1 || !body.attached(i)) continue;
                double d=pick.point.distanceToSqr(body.jointAt(i));
                if (d<best) { best=d; part=i; }
            }
        }
        boolean sever=!opened && part!=1 && body.attached(part);
        Vec3 axis=trace.to().subtract(trace.from()).normalize();
        Vec3 side=new Vec3(axis.z,0,-axis.x).normalize().scale(trace.side());
        Vec3 force=axis.multiply(.52,.17,.52).add(side.scale(trace.style().point()?.28:.87)).add(0,.72,0).normalize();
        double power=(trace.action()==Melee.Action.LIGHT ? 3.6 : 5.4)+trace.style().impulse*4;
        body.strike(part,pick.point,force.scale(opened?power*.25:power),sever);
        if (opened && body instanceof Remains human) human.cutTorso(back,force,trace.style().point());
        var zone=opened && chest ? Impact.Zone.CHEST : switch (part) {
            case 0 -> Impact.Zone.HEAD;
            case 2 -> Impact.Zone.RIGHT_ARM;
            case 3 -> Impact.Zone.LEFT_ARM;
            case 4 -> Impact.Zone.RIGHT_LEG;
            case 5 -> Impact.Zone.LEFT_LEG;
            default -> Impact.Zone.ABDOMEN;
        };
        Impact.Surface material=Impact.material(body.actor());
        ImpactEffects.accept(new Impact(trace.source(),-1,trace.slot(),trace.swing(),trace.style(),
                trace.action(),trace.combo(),trace.side(),material,pick.point,force,chest?.65f:.47f,false,true,zone,
                opened ? Impact.Injury.OPEN : sever ? Impact.Injury.SEVER : Impact.Injury.BRUISE));
    }
}
