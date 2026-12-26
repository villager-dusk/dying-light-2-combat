package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.List;
import mods.dyinglight2execution.Finisher;
import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Melee;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Physics lives in world coordinates. Convert to the victim's ModelPart
 * frame only for rendering, picking, and the existing wound effects. */
final class Remains implements CorpseStrike.Body {
    static final List<Remains> bodies = new ArrayList<>();
    static Remains rendering;
    private static final float STEP = 1f / 60;
    final LivingEntity actor;
    private final float scale;
    final Vec3 anchor;
    final float yaw;
    final Finisher move;
    final float born;
    final Impact hit;
    private Node[] viscera;
    private boolean tissueBack,thoracic,narrow;
    private Vector3f shove;
    private float dwell;
    private int separated;
    private boolean captured;
    private boolean landed;
    private final Node[] pivot = new Node[6], end = new Node[6];
    private final Quaternionf[] start = new Quaternionf[6];
    private final Vector3f[] axis = new Vector3f[6];
    private final Vector3f[] socket = new Vector3f[6];
    private final float[] length = {-.25f, .75f, .61f, .61f, .68f, .68f};
    private float clock;
    private int steps, looseSteps;
    private RigidScene scene,axeScene;
    final CranialSplit skull;
    private Quaternionf frame;
    private final RigidScene.Piece[] bones=new RigidScene.Piece[6];
    private final Vec3[] centers=new Vec3[6];
    final ArticulatedLimb[] limbs=new ArticulatedLimb[6];
    private float lastStrike;
    private int torn=-1;
    private Vec3 tearDirection;
    private int tearStep;

    private final class Node {
        final Vector3f p, old, before;
        final float radius;
        Node(Vector3f point, Vector3f velocity, float size) {
            p = point;
            before = new Vector3f(p);
            old = new Vector3f(p).fma(-STEP, velocity);
            radius = size;
        }
        void integrate() {
            Vector3f velocity = new Vector3f(p).sub(old).mul(.987f);
            old.set(p);
            before.set(p);
            p.add(velocity).add(0, 15.7f * STEP * STEP, 0);
        }
        void collide() {
            Vec3 a = world(before);
            Vec3 wanted = world(p).subtract(a);
            double w = radius * 2 * scale;
            Vec3 allowed = Entity.collideBoundingBox(null, wanted, AABB.ofSize(a,w,w,w), actor.level(), List.of());
            if (wanted.distanceToSqr(allowed) < 1e-12) return;
            Vec3 dv = allowed.subtract(wanted).scale(1 / scale).yRot(yaw * Mth.DEG_TO_RAD);
            p.add((float)-dv.x, (float)-dv.y, (float)dv.z);
            Vector3f v = new Vector3f(p).sub(old);
            if (Math.abs(dv.y) > 1e-6) {
                v.x *= .69f;
                v.z *= .69f;
                v.y = (float) -dv.y * .13f;
            }
            if (Math.abs(dv.x)+Math.abs(dv.z) > 1e-5) { v.x *= .38f; v.z *= .38f; }
            old.set(p).sub(v);
        }
    }

    // A crouched execution pose aims each shin at the floor using a shortened
    // direction vector. Fit the full model box before the first collision solve,
    // otherwise both feet can start inside a block and lever the pelvis upwards.
    private static void plantLeg(Quaternionf turn,float hipY) {
        Vector3f down=new Vector3f();
        for (int i=0;i<72;i++) {
            turn.transformInverse(down.set(0,1,0));
            float depth=.75f*Math.max(0,down.y)+.125f*(Math.abs(down.x)+Math.abs(down.z));
            if (hipY+depth<=1.501f) break;
            turn.rotateX(-.025f);
        }
    }

    Remains(LivingEntity z, Vec3 anchor, float yaw, Finisher move, KnifeClip clip, float now) {
        actor = z;
        hit = null;
        scale = clip.scale;
        skull=move==Finisher.LONGSWORD ? new CranialSplit(z,scale) : null;
        if (z instanceof EnderMan) {
            length[2] = length[3] = 1.68f;
            length[4] = length[5] = 1.81f;
        }
        this.anchor = anchor;
        this.yaw = yaw;
        this.move = move;
        clock = born = now;
        for (int i = 0; i < 6; i++) {
            int k = 8 + i * 6;
            Vector3f origin = new Vector3f(clip.camera(k), clip.camera(k+1), clip.camera(k+2)).div(16);
            start[i] = new Quaternionf().rotationZYX(clip.angle(k+5), clip.angle(k+4), clip.angle(k+3));
            if (move.overhead() && i>=4 && length[i]<1) plantLeg(start[i],origin.y);
            axis[i] = start[i].transform(new Vector3f(0, length[i], 0));
            Vector3f tip = new Vector3f(origin).add(axis[i]);
            float s = i % 2 == 0 ? -1 : 1;
            Vector3f speed = new Vector3f(move.push * (i < 4 ? .82f : -.16f),
                    move.overhead() ? 1.65f : .18f, move.kick() ? 1.2f : .68f);
            if (i>=4) speed.z = -.64f;
            Vector3f spin = new Vector3f(s*.67f, .12f, .54f*s);
            if (cut(i)) {
                speed.set(move.push * 1.9f, -2.25f, 1.15f+s*.77f);
                spin.set(-s*1.82f, -1.23f, s*2.8f);
            } else if (i == 1) spin.set(-move.push * 1.45f, .28f, -1.32f);
            if (skull!=null && i==0) spin.set(-.7f,.24f,-.32f);
            if (move == Finisher.MACHETE) {
                // The head continues up and right as the torso turns and drops.
                // Local +Y is down. Keep the arc away from the near camera plane.
                if (i == 0) {
                    speed.set(3.62f,-5.25f,.25f);
                    spin.set(1.28f,.18f,-1.76f);
                } else if (i < 4) {
                    speed.set(.89f,.14f,1.06f);
                    if (i == 1) spin.set(-1.12f,.06f,-1.76f);
                }
            }
            if (move == Finisher.LONG_AXE) {
                if (i == 0) {
                    speed.set(-2.74f,-4.62f,.78f);
                    spin.set(-1.12f,-.15f,1.97f);
                } else if (i == 2) {
                    speed.set(-2.36f,.85f,.13f);
                    spin.set(1.21f,.65f,-1.24f);
                } else if (i < 4) {
                    speed.set(.39f,.08f,.86f);
                    if (i == 3) spin.set(-1.32f,2.51f,-.15f);
                    else spin.set(-.42f,.21f,-1.42f);
                }
            }
            pivot[i] = new Node(origin, speed, i == 1 ? .16f : .105f);
            end[i] = new Node(tip, speed.add(spin), i == 0 ? .255f : i == 1 ? .146f : .117f);
        }
        for (int i=0;i<6;i++) socket[i] = new Vector3f(pivot[i].p).sub(pivot[1].p);
        if (skull!=null) build();
        if (bodies.size() >= 6) bodies.remove(0);
        bodies.add(this);
    }

    /** The rig starts from the struck mob's standing frame for a normal kill. */
    Remains(LivingEntity victim, Impact hit, float energy, float hold) {
        actor = victim;
        this.hit = hit;
        move = null;
        scale = VictimRig.scale(victim);
        yaw = victim.yBodyRot-180f;
        anchor = victim.getPosition(Minecraft.getInstance().getFrameTime());
        clock = born = Blood.now;
        dwell = Math.min(.11f,hold*.037f);
        skull=null;
        boolean split = hit.injury()==Impact.Injury.SPLIT;
        if (split) separated = (1<<4) | (1<<5);
        if (hit.injury()==Impact.Injury.SEVER) separated = 1<<hit.zone().part;
        for (int i=2;i<6;i++) if (CombatWounds.missing(victim,i)) separated|=1<<i;
        Vec3 dir = hit.impulse().yRot(yaw*Mth.DEG_TO_RAD);
        shove = new Vector3f((float)-dir.x,0,(float)dir.z).normalize();
        boolean blunt = hit.bluntImpact();
        float force = (blunt ? 2.85f : hit.piercing() ? 1.35f : 1.9f)*energy;
        float lift = hit.action()==Melee.Action.POWER && blunt ? 2.55f : .56f;
        for (int i=0;i<6;i++) {
            float s = i%2==0 ? -1 : 1;
            Vector3f origin = new Vector3f(i<2 ? 0 : i<4 ? 5*s : 1.9f*s,
                    i<2 ? 0 : i<4 ? 2 : 12,0).div(16);
            start[i] = new Quaternionf().rotationX(i==2 || i==3 ? -1.24f : 0);
            axis[i] = start[i].transform(new Vector3f(0,length[i],0));
            float drive = i<4 ? 1 : -.08f;
            if (hit.zone().leg()) drive = i<4 ? .10f : 1.16f;
            Vector3f speed = new Vector3f(shove).mul(force*drive).add(0,-lift*drive,0);
            // A hit above the hips rotates the connected torso. A low sweep drives
            // the feet out before the shoulders. Detached pieces get their own velocity below.
            if (i==hit.zone().part) speed.fma((hit.piercing() ? .18f : .45f)*force,shove);
            if (hit.zone().arm() && i==1) speed.fma(.33f*force,shove);
            Vector3f spin = new Vector3f(s*.84f,.19f,-s*.67f);
            if (i==1) spin.set(shove).mul(hit.zone().leg() ? force : -force*.9f);
            if (split && i>=4) {
                speed.set(shove).mul(-.20f*force).add(0,-.42f,0);
                spin.set(shove).mul(-.94f);
            } else if (cut(i)) {
                speed.set(shove).mul(2.65f+energy*1.61f).add(.43f*s,i==0 ? -3.75f : -2.95f,0);
                // Continue across the blade path instead of landing on the collapsing shoulder.
                Vector3f sweep = new Vector3f(shove.z,0,-shove.x).mul(-hit.side());
                speed.fma(i==0 ? 2.95f : 1.82f,sweep).fma(1.11f,shove);
                spin.set(-s*2.49f,-1.38f,s*3.2f);
            }
            pivot[i] = new Node(origin,speed,i==1 ? .16f : .105f);
            end[i] = new Node(new Vector3f(origin).add(axis[i]),speed.add(spin),i==0 ? .255f : .125f);
            socket[i] = new Vector3f(origin);
        }
        boolean back=TorsoWound.back(victim,hit);
        if (split || hit.injury()==Impact.Injury.OPEN) {
            tissue(!split && hit.zone()==Impact.Zone.CHEST,back,hit.style().point(),split,shove,force);
        } else {
            // A previously opened abdomen stays open if the killing hit struck elsewhere.
            var wound=TorsoWound.of(actor);
            if (wound!=null && (wound.depth(false,false)==2 || wound.depth(false,true)==2))
                tissue(false,wound.depth(false,true)==2,false,false,shove,force);
        }
        if (bodies.size()>=6) bodies.remove(0);
        bodies.add(this);
    }

    private Quaternionf torsoTurn() { return rotation(1).mul(start[1]); }

    private void tissue(boolean chest,boolean back,boolean point,boolean split,Vector3f drive,float force) {
        thoracic=chest;
        tissueBack=back;
        narrow=point || chest;
        viscera=new Node[split?10:chest?4:point?5:7];
        Vector3f root=gutRoot();
        Vector3f out=torsoTurn().transform(new Vector3f(0,0,back?1:-1));
        for (int i=0;i<viscera.length;i++) {
            var speed=new Vector3f(drive).mul(force+i*.28f).fma(1.6f,out).add(0,-.53f,0);
            viscera[i]=new Node(new Vector3f(root).fma(.019f*i,out),speed,.038f);
        }
    }

    private Vector3f gutRoot() {
        return torsoTurn().transform(new Vector3f(0,thoracic?.296f:.622f,tissueBack?.158f:-.158f)).add(pivot[1].p);
    }

    float tissueRadius() { return narrow?.023f:.037f; }

    Vec3 torsoPoint(float x,float y,float z) {
        return world(torsoTurn().transform(new Vector3f(x,y,z)).add(pivot[1].p));
    }

    Vec3 torsoLocal(Vec3 point) {
        Vec3 local=point.subtract(anchor).scale(1/scale).yRot(yaw*Mth.DEG_TO_RAD);
        var d=new Vector3f((float)-local.x,(float)(1.501-local.y),(float)local.z).sub(pivot[1].p);
        torsoTurn().transformInverse(d);
        return new Vec3(d.x,d.y,d.z);
    }

    Vec3 torsoIntercept(Vec3 eye,Vec3 end) {
        var box=new AABB(-.246,0,-.131,.246,.75,.131);
        Vec3 a=torsoLocal(eye),b=torsoLocal(end);
        Vec3 point=box.contains(a)?a:box.clip(a,b).orElse(null);
        return point==null?null:torsoPoint((float)point.x,(float)point.y,(float)point.z);
    }

    void cutTorso(boolean back,Vec3 force,boolean point) {
        var wound=TorsoWound.of(actor);
        boolean chest=wound.depth(false,back)<2;
        if (wound.depth(chest,back)<2) return;
        Vec3 local=force.yRot(yaw*Mth.DEG_TO_RAD);
        Vector3f drive=new Vector3f((float)-local.x,(float)-local.y,(float)local.z);
        if (viscera==null || thoracic && !chest || tissueBack!=back) {
            tissue(chest,back,point,false,drive,2.3f);
        } else {
            for (int i=1;i<viscera.length;i++) viscera[i].old.fma(-STEP*2.1f,drive);
        }
        Blood.trickle(gut(0),gut(viscera.length-1),Blood.now);
    }

    int gutLength() { return viscera==null ? 0 : viscera.length; }
    Vec3 gut(int i) { return world(i==0 ? gutRoot() : viscera[i].p); }

    private void dragTissue() {
        if (viscera==null) return;
        Vector3f root = gutRoot();
        for (int i=1;i<viscera.length;i++) viscera[i].integrate();
        for (int pass=0;pass<5;pass++) {
            viscera[0].p.set(root);
            for (int i=1;i<viscera.length;i++) {
                Vector3f a=viscera[i-1].p, b=viscera[i].p;
                Vector3f d=new Vector3f(b).sub(a);
                float len=d.length();
                if (len<.074f) continue;
                d.mul((len-.074f)/len);
                if (i>1) a.fma(.5f,d);
                b.fma(i==1 ? -1 : -.5f,d);
            }
        }
        for (int i=1;i<viscera.length;i++) viscera[i].collide();
    }

    boolean cut(int i) {
        if ((separated & (1<<i))!=0) return true;
        if (hit!=null) return false;
        return (i == 0 && move.decapitates()) || (i == 2 && move == Finisher.LONG_AXE);
    }
    public LivingEntity actor() { return actor; }
    public int count() { return 6; }
    public boolean attached(int part) {
        return !cut(part) && !CombatWounds.missing(actor,part);
    }
    public boolean loose(int part) { return cut(part) && !CombatWounds.missing(actor,part); }
    public Vec3 jointAt(int part) { return part==1 || cut(part) ? world(pivot[part].p) : wound(part); }
    public ArticulatedLimb limb(int part) { return limbs[part]; }
    float alpha() { return scene==null?1:scene.alpha; }
    boolean sleeping() { return scene!=null && scene.sleeping() && (axeScene==null || axeScene.sleeping()); }
    public Vec3 tipAt(int part) { return point(part); }
    public double radius(int part) { return scale*(part==0 ? .225 : part==1 ? .175 : .122); }

    public void strike(int part,Vec3 point,Vec3 force,boolean sever) {
        build();
        if (bones[part]==null) return;
        if (sever) {
            separated|=1<<part;
            torn=part;
            tearStep=steps;
            tearDirection=force.normalize();
            bones[part].release();
            bones[1].strike(wound(part),force.scale(.55));
        }
        var target=limbs[part]==null?bones[part]:limbs[part].nearest(point);
        if (part==0 && skull!=null) skull.strike(point,force,sever);
        else target.strike(point,force);
        lastStrike=Blood.now;
    }

    private Vec3 world(Vector3f p) {
        return anchor.add(new Vec3(-p.x, 1.501-p.y, p.z).scale(scale).yRot(-yaw*Mth.DEG_TO_RAD));
    }
    Vec3 wound(int i) { return world(joint(i, rotation(1))); }
    Vec3 point(int i) { return world(end[i].p); }

    private Quaternionf rotation(int i) {
        if (bones[i]!=null) return new Quaternionf(frame).conjugate().mul(bones[i].orientation())
                .mul(new Quaternionf(start[i]).conjugate());
        Vector3f delta = new Vector3f(end[i].p).sub(pivot[i].p);
        return delta.lengthSquared() < .00001f ? new Quaternionf() : new Quaternionf().rotationTo(axis[i],delta);
    }

    private Vector3f joint(int i, Quaternionf turn) {
        return turn.transform(new Vector3f(socket[i])).add(pivot[1].p);
    }

    private static Vec3 vector(Vector3f v) { return new Vec3(v.x,v.y,v.z); }

    private Vector3f model(Vec3 p) {
        Vec3 d=p.subtract(anchor).scale(1/scale).yRot(yaw*Mth.DEG_TO_RAD);
        return new Vector3f((float)-d.x,(float)(1.501-d.y),(float)d.z);
    }

    private void build() {
        if (scene!=null) return;
        scene=new RigidScene(actor);
        if (move==Finisher.LONG_AXE) axeScene=new RigidScene(actor);
        frame=new Quaternionf().rotationY(-yaw*Mth.DEG_TO_RAD).rotateZ((float)Math.PI);
        Vec3 inertia=actor.getDeltaMovement().scale(20);
        if (inertia.lengthSqr()>144) inertia=inertia.normalize().scale(12);
        // Victim recoil is already accounted for by the strike. Inherit vertical free fall.
        Vec3 fall=new Vec3(0,actor.onGround()?0:Math.min(0,inertia.y),0);
        for (int i=0;i<6;i++) {
            if (CombatWounds.missing(actor,i)) continue;
            boolean arm=i==2 || i==3;
            boolean bend=hit!=null && i>=2 && (arm
                    ? actor.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty()
                       && (i==2?actor.getMainHandItem():actor.getOffhandItem()).isEmpty()
                    : actor.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS).isEmpty()
                       && actor.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).isEmpty());
            double height=i<2 ? i==0?.25:.375 : bend?.1875:length[i]>1?length[i]/2:.375;
            Vec3 offset=i==0?new Vec3(0,-.25,0):i==1?new Vec3(0,.375,0)
                    :ArticulatedLimb.hinge(i).add(0,bend?-.1875:length[i]>1?height-(arm?.25:.375):0,0);
            if (skull!=null && i==0) offset=offset.add(-.125,0,0);
            centers[i]=offset.scale(scale);
            Vec3 size=new Vec3(i<2?.25:.125,height,i==0?.25:.125).scale(scale);
            if (skull!=null && i==0) size=size.multiply(.5,1,1);
            Quaternionf orientation=new Quaternionf(frame).mul(start[i]);
            Vec3 r=RigidScene.rotate(orientation,centers[i]);
            Vec3 position=world(pivot[i].p).add(r);
            Vec3 drive=world(pivot[i].p).subtract(world(pivot[i].old)).scale(1/STEP);
            Vec3 delta=world(end[i].p).subtract(world(end[i].old)).scale(1/STEP).subtract(drive);
            Vec3 along=RigidScene.rotate(frame,vector(axis[i]).scale(scale));
            Vec3 spin=along.cross(delta).scale(1/Math.max(.001,along.lengthSqr()));
            if (cut(i)) spin=spin.add(along.normalize().scale(i%2==0?2.7:-2.7));
            double mass=i==1?28:i==0?(skull==null?5:2.5):arm?4:9;
            RigidScene group=axeScene!=null && cut(i)?axeScene:scene;
            bones[i]=group.new Piece(position,orientation,size,bend?mass*.56:mass,
                    drive.add(spin.cross(r)).add(fall),spin,null);
            if (bend) limbs[i]=new ArticulatedLimb(group,bones[i],i,scale,mass*.44);
        }
        for (int i=0;i<6;i++) {
            if (i==1 || bones[i]==null || cut(i)) continue;
            if (i==0 && skull!=null) {
                skull.attach(scene,bones[0],bones[1],world(pivot[0].p));
                continue;
            }
            boolean left=i==3 || i==5;
            Vec3 min=i==0?new Vec3(-.68,-1.2,-.61):i<4?new Vec3(-2.67,-1.48,left?-2.6:-.51)
                    :new Vec3(-1.77,-.82,left?-.91:-.32);
            Vec3 max=i==0?new Vec3(.77,1.2,.61):i<4?new Vec3(1.5,1.48,left?.51:2.6)
                    :new Vec3(.64,.82,left?.32:.91);
            bones[i].join(bones[1],bones[1].local(world(pivot[i].p)),centers[i].reverse(),min,max);
        }
        if (hit!=null && hit.injury()==Impact.Injury.SPLIT && bones[4]!=null && bones[5]!=null) {
            Vec3 mid=world(pivot[4].p).lerp(world(pivot[5].p),.5);
            Vec3 limit=new Vec3(1,.57,.64);
            bones[5].join(bones[4],bones[4].local(mid),bones[5].local(mid),limit.reverse(),limit);
        }
    }

    private void sync() {
        for (int i=0;i<6;i++) {
            var bone=bones[i];
            if (bone==null) continue;
            Vec3 root=bone.display().subtract(RigidScene.rotate(bone.orientation(),centers[i]));
            pivot[i].p.set(model(root));
            Vec3 tip=limbs[i]==null ? root.add(RigidScene.rotate(bone.orientation(),new Vec3(0,length[i]*scale,0)))
                    : limbs[i].lower.display().add(RigidScene.rotate(limbs[i].lower.orientation(),new Vec3(0,.1875*scale,0)));
            end[i].p.set(model(tip));
        }
    }

    private void landing() {
        if (landed || hit==null || steps<4) return;
        var p=bones[1];
        if (!cut(0) && bones[0]!=null && bones[0].landing>p.landing) p=bones[0];
        if (p.landing<=1.05f) return;
        landed=true;
        Vec3 floor=p.contact.add(0,.024,0);
        ImpactEffects.landing(floor,p.landing);
        if (separated!=0 || viscera!=null || hit.injury()==Impact.Injury.CRUSH)
            Blood.landing(floor,hit.impulse(),p.landing);
    }

    private void stepLoose(float age,float now) {
        float ramp=Mth.clamp(age-.30f,0,.45f);
        float time=age-.64f*(Math.min(age,.30f)+ramp*(1-ramp/.90f));
        for (int n=0;n<10 && (looseSteps+1)*STEP<=time;n++,looseSteps++) {
            axeScene.step();
            if (looseSteps<66 && looseSteps%2==0)
                Blood.axeSpray(wound(0),wound(2),yaw,looseSteps,now);
        }
        axeScene.alpha=Mth.clamp(time/STEP-looseSteps,0,1);
    }

    private float simulationTime(float now) {
        // Brief local hit stop, then integrate a linear return to normal speed.
        // Keep expiry, blood and the server on the unmodified game clock.
        float simulated=now;
        if (hit!=null) simulated-=dwell;
        if (move == Finisher.MACHETE) {
            float age=Math.max(0,now-born);
            float ramp=Mth.clamp(age-.24f,0,.20f);
            simulated-=.9f*(Math.min(age,.24f)+ramp*(1-ramp/.4f));
        }
        boolean axe=move == Finisher.LONG_AXE;
        if (axe) {
            float age=Math.max(0,now-born);
            float ramp=Mth.clamp(age-.94f,0,.38f);
            simulated-=.86f*(Math.min(age,.94f)+ramp*(1-ramp/.76f));
        }
        return simulated;
    }

    void step(float now) {
        boolean axe=move==Finisher.LONG_AXE;
        float simulated=simulationTime(now);
        if (scene==null && !axe && clock+STEP>simulated) return;
        build();
        if (axe) stepLoose(Math.max(0,now-born),now);
        scene.alpha=1;
        for (int n=0; n<10 && clock+STEP<=simulated; n++,clock+=STEP,steps++) {
            scene.step();
            if (skull!=null) skull.advance(steps,now);
            sync();
            landing();
            if (!scene.sleeping()) dragTissue();
            if (hit!=null) {
                if (steps<42 && steps%3==0 && (separated!=0 || viscera!=null)) {
                    Vec3 from=viscera!=null ? gut(0) : wound(hit.zone().part);
                    Vec3 to=viscera!=null ? gut(viscera.length-1) : world(pivot[hit.zone().part].p);
                    Blood.tear(from,to,hit.impulse(),steps,now);
                }
            }
            if (hit==null && !axe && steps % 4 == 0 && steps < 39 && cut(0)) Blood.trickle(point(0), wound(0), now);
            if (move == Finisher.MACHETE && steps>=2 && steps<=30 && steps%2==0)
                Blood.neckSpray(wound(0),yaw,steps,now);
            if (torn>=0 && steps-tearStep<27 && (steps-tearStep)%3==0)
                Blood.tear(wound(torn),point(torn),tearDirection,steps-tearStep,now);
            if (steps == 72) Blood.pool(point(1), now);
        }
        scene.alpha=Mth.clamp((simulated-clock)/STEP,0,1);
        sync();
    }

    void pose(ModelPart[] parts) {
        // Preserve the actual arm swing and stride at the moment of impact.
        if (hit!=null && !captured && scene==null) {
            for (int i=0;i<6;i++) {
                ModelPart part=parts[i];
                if (part==null || i==1) continue;
                start[i].rotationZYX(part.zRot,part.yRot,part.xRot);
                Vector3f next=start[i].transform(new Vector3f(0,length[i],0));
                Vector3f diff=new Vector3f(next).sub(axis[i]);
                end[i].p.add(diff);
                end[i].old.add(diff);
                end[i].before.add(diff);
                axis[i].set(next);
            }
            captured=true;
        }
        Quaternionf torso=rotation(1);
        for (int i=0;i<6;i++) {
            if (parts[i]==null) continue;
            Vector3f p=i==1 || cut(i) ? pivot[i].p : joint(i,torso);
            Vector3f angles=rotation(i).mul(start[i]).getEulerAnglesZYX(new Vector3f());
            parts[i].setPos(16*p.x,16*p.y,16*p.z);
            parts[i].setRotation(angles.x,angles.y,angles.z);
        }
    }

    static Remains of(Object entity) {
        if (rendering != null && rendering.actor == entity) return rendering;
        for (int i=bodies.size()-1; i>=0; i--) if (bodies.get(i).actor == entity) return bodies.get(i);
        return null;
    }

    static void advance(Minecraft mc, float now) {
        bodies.removeIf(b -> b.actor.level()!=mc.level || now-Math.max(b.born,b.lastStrike) > 15 || now < b.born
                || (b.actor.isAlive() && (b.hit==null || now-b.born>.4f) && mc.level.getEntity(b.actor.getId()) == b.actor)
                || mc.player == null || mc.player.distanceToSqr(b.anchor)>4096);
        for (Remains b : bodies) b.step(now);
    }
}
