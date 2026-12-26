package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Small client-side articulated rigid-body solver. Positions in world blocks,
 * velocities in blocks/s and angular velocities in world radians/s. */
final class RigidScene {
    private static final double DT=1.0/120;
    private static final Vec3 X=new Vec3(1,0,0),Y=new Vec3(0,1,0),Z=new Vec3(0,0,1);
    private static final Vec3[] BASIS={X,Y,Z};
    private final LivingEntity owner;
    private final List<Piece> pieces=new ArrayList<>(11);
    private final List<Contact> contacts=new ArrayList<>(64);
    private int count,quiet;
    private long lastTick=Long.MIN_VALUE;
    private boolean asleep;
    float alpha=1;

    RigidScene(LivingEntity owner) { this.owner=owner; }
    boolean sleeping() { return asleep; }
    void wake() { quiet=0; asleep=false; }
    static Vec3 rotate(Quaternionf q,Vec3 v) {
        Vector3f d=q.transform(new Vector3f((float)v.x,(float)v.y,(float)v.z));
        return new Vec3(d.x,d.y,d.z);
    }
    private static Vec3 clamp(Vec3 v,double limit) {
        double d=v.lengthSqr();
        return d>limit*limit?v.scale(limit/Math.sqrt(d)):v;
    }

    static Vec3[] box(double x,double y,double z) {
        Vec3[] taps=new Vec3[14];
        for(int i=0;i<8;i++) taps[i]=new Vec3((i&1)==0?-x:x,(i&2)==0?-y:y,(i&4)==0?-z:z);
        for(int i=0;i<3;i++) {
            taps[8+2*i]=BASIS[i].multiply(x,y,z);
            taps[9+2*i]=taps[8+2*i].reverse();
        }
        return taps;
    }

    // Use support vertices of the actual section, including thin angled legs.
    static Vec3[] hull(Vec3[] vertices) {
        if (vertices.length<=26) return vertices;
        var points=new ArrayList<Vec3>(26);
        for(int x=-1;x<=1;x++) for(int y=-1;y<=1;y++) for(int z=-1;z<=1;z++) {
            if (x==0 && y==0 && z==0) continue;
            Vec3 dir=new Vec3(x,y,z),best=vertices[0];
            for(var v:vertices) if(v.dot(dir)>best.dot(dir)) best=v;
            if (!points.contains(best)) points.add(best);
        }
        return points.toArray(Vec3[]::new);
    }

    final class Piece {
        Vec3 pos,prev,v,w;
        final Quaternionf turn,oldTurn;
        final Vec3 half;
        private final Vec3[] taps;
        private final Vec3 inertia;
        private final double invMass,bound,core;
        private final Vec3[] worldAxes=new Vec3[3];
        private final List<AABB> solids=new ArrayList<>();
        private Vec3 area,rest;
        private final Quaternionf restTurn=new Quaternionf();
        private BlockPos surface;
        private double grip,bounce,rolling;
        private Joint link;
        private Piece sibling;
        private double spacing;

        // For two adjacent shells hinged at the same pivot, use a wider
        // contact envelope only against their counterpart, never the terrain.
        void clearance(Piece other,double distance) {
            sibling=other;
            spacing=distance;
        }
        private boolean water;
        float landing;
        Vec3 contact;

        Piece(Vec3 pos,Quaternionf orientation,Vec3 half,double mass,Vec3 velocity,Vec3 spin,Vec3[] points) {
            this.pos=prev=pos;
            this.turn=new Quaternionf(orientation).normalize();
            oldTurn=new Quaternionf(turn);
            this.half=half;
            double x=half.x,y=half.y,z=half.z;
            this.taps=points==null?box(x,y,z):hull(points);
            bound=half.length()+.18;
            core=Math.max(.025,Math.min(x,Math.min(y,z))*.86);
            invMass=1/Math.max(.08,mass);
            inertia=new Vec3(3*invMass/Math.max(.016,y*y+z*z),3*invMass/Math.max(.016,x*x+z*z),
                    3*invMass/Math.max(.016,x*x+y*y));
            v=velocity;w=spin;
            axes();
            pieces.add(this);
        }

        Vec3 at(Vec3 local) { return pos.add(rotate(turn,local)); }
        Vec3 local(Vec3 world) { return rotate(new Quaternionf(turn).conjugate(),world.subtract(pos)); }
        Vec3 display() { return asleep?pos:prev.lerp(pos,alpha); }
        Quaternionf orientation() { return asleep?new Quaternionf(turn):new Quaternionf(oldTurn).slerp(turn,alpha); }

        Vec3 intercept(Vec3 eye,Vec3 end) {
            var box=AABB.ofSize(Vec3.ZERO,2*half.x,2*half.y,2*half.z);
            Quaternionf inverse=orientation().conjugate();
            Vec3 center=display();
            Vec3 a=rotate(inverse,eye.subtract(center)),b=rotate(inverse,end.subtract(center));
            Vec3 hit=box.contains(a)?a:box.clip(a,b).orElse(null);
            return hit==null?null:center.add(rotate(inverse.conjugate(),hit));
        }

        void join(Piece parent,Vec3 at,Vec3 from,Vec3 min,Vec3 max) {
            link=new Joint(parent,this,at,from,min,max);
        }
        void release() { link=null; wake(); }

        void separate(Vec3 force) {
            if (link!=null) {
                // On a grounded cut the two heavy sections can otherwise stay
                // wedged together. Distribute separation by their reduced mass.
                Piece parent=link.parent;
                Vec3 axis=pos.subtract(parent.pos).multiply(1,0,1);
                if (axis.lengthSqr()<.001) axis=force.multiply(1,0,1);
                Vec3 direction=axis.normalize().add(0,.68,0).normalize();
                double speed=Math.min(2.6,force.length()*.48);
                Vec3 impulse=direction.scale(speed/(invMass+parent.invMass));
                v=v.add(impulse.scale(invMass));
                parent.v=parent.v.subtract(impulse.scale(parent.invMass));
            }
            release();
        }
        void strike(Vec3 point,Vec3 force) {
            wake();
            // Force is a reference velocity change for a 4 kg fragment.
            impulse(clamp(point.subtract(pos),bound),force.scale(Math.min(1.35/invMass,4.6)));
            v=clamp(v,14);w=clamp(w,23);
        }

        private void axes() {
            for (int i=0;i<3;i++) worldAxes[i]=rotate(turn,BASIS[i]);
        }
        private Vec3 inverseTensor(Vec3 v) {
            return worldAxes[0].scale(v.dot(worldAxes[0])*inertia.x)
                    .add(worldAxes[1].scale(v.dot(worldAxes[1])*inertia.y))
                    .add(worldAxes[2].scale(v.dot(worldAxes[2])*inertia.z));
        }
        Vec3 velocity(Vec3 r) { return v.add(w.cross(r)); }
        private double effective(Vec3 r,Vec3 n) {
            Vec3 torque=r.cross(n);
            return invMass+torque.dot(inverseTensor(torque));
        }
        private void impulse(Vec3 r,Vec3 j) {
            v=v.add(j.scale(invMass));
            w=w.add(inverseTensor(r.cross(j)));
        }

        private boolean terrain(boolean refresh) {
            if (!refresh && area!=null && area.distanceToSqr(pos)<.19) return false;
            area=pos;
            surface=null;
            var level=owner.level();
            double d=2*(bound+.58);
            var boxes=new ArrayList<AABB>();
            for (var shape:level.getBlockCollisions(null,AABB.ofSize(pos,d,d,d)))
                shape.forAllBoxes((x,y,z,a,b,c)->boxes.add(new AABB(x,y,z,a,b,c)));
            boolean wet=level.getFluidState(BlockPos.containing(pos)).is(FluidTags.WATER);
            boolean changed=wet!=water || !solids.equals(boxes);
            water=wet;
            solids.clear(); solids.addAll(boxes);
            return changed;
        }

        private void begin() {
            rolling=0;
            axes();
            v=v.scale(water?.955:.9991).add(0,DT*(water?1.2:-9.81),0);
            w=w.scale(water?.931:.996);
            if (link!=null) link.prepare();
            if (solids.isEmpty()) return;
            for (Vec3 local:taps) {
                Vec3 r=rotate(turn,local),p=pos.add(r);
                Vec3 delta=velocity(r).scale(DT);
                for (AABB box:solids) probe(p,r,delta,box);
            }
        }

        private void probe(Vec3 p,Vec3 r,Vec3 delta,AABB b) {
            final double pad=.002;
            double x0=b.minX-p.x,x1=p.x-b.maxX,y0=b.minY-p.y,y1=p.y-b.maxY,z0=b.minZ-p.z,z1=p.z-b.maxZ;
            double x=Math.max(x0,x1),y=Math.max(y0,y1),z=Math.max(z0,z1);
            if (x>Math.abs(delta.x)+pad || y>Math.abs(delta.y)+pad || z>Math.abs(delta.z)+pad) return;
            double gap;
            Vec3 normal;
            if (y>=x && y>=z) { gap=y;normal=y1>=y0?Y:Y.reverse(); }
            else if (x>=z) { gap=x;normal=x1>=x0?X:X.reverse(); }
            else { gap=z;normal=z1>=z0?Z:Z.reverse(); }
            if (gap+delta.dot(normal)>pad && gap>pad) return;
            // Ignore hidden faces. A vertex just inside two adjacent blocks
            // still needs the top contact when the closest side is an internal seam.
            if (gap<=0 && insideNeighbour(p,normal,gap)) {
                if (x>0 || z>0 || y>0 || y1<-.2 || insideNeighbour(p,Y,y1)) return;
                gap=y1;
                normal=Y;
            }
            if (normal.y==0 && y>=-.001 || normal.y!=0 && (x>pad || z>pad)) return;
            double speed=-velocity(r).dot(normal);
            if (normal.y>0 && speed>landing) { landing=(float)speed;contact=p; }
            addContact(this,null,r,null,normal,gap,speed);
        }
        private boolean insideNeighbour(Vec3 p,Vec3 normal,double gap) {
            Vec3 q=p.add(normal.scale(.003-gap));
            for (AABB other:solids) if (other.contains(q)) return true;
            return false;
        }

        private void material(Vec3 r,Vec3 normal,double gap) {
            BlockPos key=BlockPos.containing(pos.add(r).subtract(normal.scale(gap+.008)));
            if (key.equals(surface)) return;
            surface=key;
            var state=owner.level().getBlockState(key);
            boolean ice=state.is(Blocks.ICE) || state.is(Blocks.PACKED_ICE) || state.is(Blocks.FROSTED_ICE);
            grip=ice?.055:state.is(Blocks.BLUE_ICE)?.024:state.is(Blocks.HONEY_BLOCK)?1.1:.61;
            bounce=state.is(Blocks.SLIME_BLOCK)?.71:state.is(Blocks.HONEY_BLOCK)?0:.13;
        }

        private void integrate() {
            // Point friction alone cannot stop spinning about a loaded vertex.
            // Model rolling resistance once per body, independent of sample count.
            if (rolling>0 && v.lengthSqr()<.09) {
                double drag=Math.min(.14,rolling*.18)*(1-v.lengthSqr()/.09);
                w=w.scale(1-drag);
            }
            v=clamp(v,22);
            w=clamp(w,27);
            pos=pos.add(v.scale(DT));
            double rate=w.length();
            if (rate>.00001) turn.premul(new Quaternionf().rotationAxis((float)(rate*DT),
                    (float)(w.x/rate),(float)(w.y/rate),(float)(w.z/rate))).normalize();
        }
    }

    // A joint shares an anchor between two massive parts. The inverse inertia
    // tensor converts an off-centre force into angular as well as linear velocity.
    private static final class Joint {
        final Piece parent,child;
        final Vec3 a,b,min,max;
        final double[] mass=new double[3];
        Vec3 ra,rb,bias,spin;
        Joint(Piece parent,Piece child,Vec3 a,Vec3 b,Vec3 min,Vec3 max) {
            this.parent=parent;this.child=child;this.a=a;this.b=b;this.min=min;this.max=max;
        }
        void prepare() {
            ra=rotate(parent.turn,a);rb=rotate(child.turn,b);
            bias=clamp(parent.pos.add(ra).subtract(child.pos.add(rb)).scale(.22/DT),3.4);
            for(int i=0;i<3;i++)
                mass[i]=1/(parent.effective(ra,BASIS[i])+child.effective(rb,BASIS[i]));
            Quaternionf q=new Quaternionf(parent.turn).conjugate().mul(child.turn).normalize();
            // Use the shortest rotation vector, avoiding angle flips at +/- pi.
            double len=Math.sqrt(q.x*q.x+q.y*q.y+q.z*q.z);
            double factor=len<1e-6?2:2*Math.atan2(len,Math.abs(q.w))/len*Math.signum(q.w);
            Vec3 angle=new Vec3(q.x*factor,q.y*factor,q.z*factor);
            Vec3 desired=new Vec3(Mth.clamp(angle.x,min.x,max.x),Mth.clamp(angle.y,min.y,max.y),
                    Mth.clamp(angle.z,min.z,max.z));
            spin=clamp(rotate(parent.turn,desired.subtract(angle)).scale(.15/DT),7);
            Vec3 drift=child.w.subtract(parent.w);
            // Clamp locked axes on a hinge, damp free axes gently.
            for (int i=0;i<3;i++) {
                Vec3 axis=parent.worldAxes[i];
                boolean locked=min.dot(BASIS[i])==max.dot(BASIS[i]);
                double target=spin.dot(axis),rate=drift.dot(axis);
                double rel=locked || target*rate<0 || Math.abs(target)>Math.abs(rate)?target-rate:-rate*.032;
                Vec3 ca=parent.inverseTensor(axis),cb=child.inverseTensor(axis);
                double change=rel/axis.dot(ca.add(cb));
                parent.w=parent.w.subtract(ca.scale(change));
                child.w=child.w.add(cb.scale(change));
            }
        }
        void solve() {
            for(int i=0;i<3;i++) {
                Vec3 n=BASIS[i];
                double d=parent.velocity(ra).subtract(child.velocity(rb)).add(bias).dot(n);
                Vec3 j=n.scale(d*mass[i]);
                parent.impulse(ra,j.reverse());
                child.impulse(rb,j);
            }
        }
    }

    private final class Contact {
        Piece a,b;
        Vec3 ra,rb,normal,friction;
        double mass,target,pressure,grip;

        void apply(Vec3 j) {
            a.impulse(ra,j);
            if (b!=null) b.impulse(rb,j.reverse());
        }
        Vec3 velocity() {
            Vec3 v=a.velocity(ra);
            return b==null?v:v.subtract(b.velocity(rb));
        }
        void solve() {
            double old=pressure;
            pressure=Math.max(0,pressure+(target-velocity().dot(normal))*mass);
            if (old==0 && pressure==0) return;
            apply(normal.scale(pressure-old));
            Vec3 v=velocity();
            Vec3 slip=v.subtract(normal.scale(v.dot(normal)));
            if (slip.lengthSqr()<1e-10 && pressure>0) return;
            Vec3 axis=slip.normalize();
            double drag=a.effective(ra,axis)+(b==null?0:b.effective(rb,axis));
            Vec3 next=clamp(friction.subtract(slip.scale(1/drag)),pressure*grip);
            apply(next.subtract(friction));
            friction=next;
        }
    }

    private void addContact(Piece a,Piece b,Vec3 ra,Vec3 rb,Vec3 normal,double gap,double speed) {
        if (count==contacts.size()) contacts.add(new Contact());
        Contact c=contacts.get(count++);
        c.a=a;c.b=b;c.ra=ra;c.rb=rb;c.normal=normal;
        c.pressure=0;c.friction=Vec3.ZERO;
        c.mass=1/(a.effective(ra,normal)+(b==null?0:b.effective(rb,normal)));
        if (b==null) a.material(ra,normal,gap);
        c.grip=b==null?a.grip:.49;
        double restitution=b==null?a.bounce:.1;
        c.target=gap>.002 ? -gap/DT : Math.max(Math.min(1.4,Math.max(0,-.17*(gap+.001)/DT)),
                speed>1.35?restitution*speed:0);
    }

    private void selfContacts(int index,Piece a) {
        for (int i=0;i<index;i++) {
            Piece b=pieces.get(i);
            if (a.link!=null && a.link.parent==b || b.link!=null && b.link.parent==a) continue;
            double radii=a.sibling==b?a.spacing:b.sibling==a?b.spacing:a.core+b.core;
            double d2=a.pos.distanceToSqr(b.pos);
            if (d2>=radii*radii || d2<1e-9) continue;
            double distance=Math.sqrt(d2);
            Vec3 normal=a.pos.subtract(b.pos).scale(1/distance);
            addContact(a,b,normal.scale(-a.core),normal.scale(b.core),normal,distance-radii,
                    b.v.subtract(a.v).dot(normal));
        }
    }

    private void footsteps() {
        for (var player:owner.level().players()) {
            if (player.isSpectator() || player==owner) continue;
            Vec3 movement=player.position().subtract(player.xo,player.yo,player.zo);
            if (movement.horizontalDistanceSqr()<.0004 || movement.lengthSqr()>.64) continue;
            for (Piece piece:pieces) {
                double height=piece.pos.y-player.getY();
                if (height<-.1 || height>.75) continue;
                Vec3 delta=piece.pos.subtract(player.position()).multiply(1,0,1);
                if (delta.lengthSqr()>Math.pow(.28+piece.core,2) || delta.dot(movement)<=0) continue;
                Vec3 push=clamp(movement.multiply(13,0,13),3);
                if (piece.v.dot(push)<push.lengthSqr()*.65)
                    piece.strike(player.position().add(0,.17,0),push.add(0,.43,0));
            }
        }
    }

    void step() {
        long time=owner.level().getGameTime();
        boolean refresh=time!=lastTick;
        if (refresh) {
            lastTick=time;
            footsteps();
        }
        for (Piece p:pieces) {
            p.landing=0;
            p.prev=p.pos;
            p.oldTurn.set(p.turn);
            if (p.terrain(refresh) && asleep) wake();
        }
        if (asleep) return;
        boolean supported=false;
        for (int sub=0;sub<2;sub++) {
            count=0;
            for (int i=0;i<pieces.size();i++) {
                Piece p=pieces.get(i);
                p.begin();
                selfContacts(i,p);
            }
            for (int pass=0;pass<8;pass++) {
                for (Piece p:pieces) if (p.link!=null) p.link.solve();
                for (int k=0;k<count;k++) contacts.get(k).solve();
            }
            for (int k=0;k<count;k++) {
                Contact c=contacts.get(k);
                if (c.b==null && c.normal.y>0 && c.pressure>0) {
                    supported=true;
                    c.a.rolling=Math.max(c.a.rolling,c.grip);
                }
            }
            for (Piece p:pieces) p.integrate();
        }
        // A joint can have small alternating contact impulses without visibly
        // moving. Test the displacement of each part over the whole quiet window.
        if (!supported) { quiet=0; return; }
        for (Piece p:pieces) {
            if (p.water || p.v.lengthSqr()+p.w.lengthSqr()*.04>.18) { quiet=0; return; }
            if (quiet==0) {
                p.rest=p.pos;
                p.restTurn.set(p.turn);
            }
            double dot=p.turn.dot(p.restTurn);
            double angular=4*p.half.lengthSqr()*Math.max(0,1-dot*dot);
            if (p.pos.distanceToSqr(p.rest)+angular>.018*.018) { quiet=0; return; }
        }
        if (++quiet>=24) {
            asleep=true;
            for (Piece p:pieces) p.v=p.w=Vec3.ZERO;
        }
    }
}
