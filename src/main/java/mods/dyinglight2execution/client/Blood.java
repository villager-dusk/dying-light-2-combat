package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import mods.dyinglight2execution.Finisher;
import mods.dyinglight2execution.Impact;
import net.minecraft.core.Direction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** World-space ballistic spray, impact streaks and a separate lens pass. */
final class Blood {
    private record Spot(Vec3 point, Direction face, double width, double depth, float born, int color,
                        BlockPos support) {}
    private static long checkedSupport=Long.MIN_VALUE;
    private record Streak(float x, float y, float size, float flow, int red, float born) {}
    private static final class Drop {
        Vec3 point, velocity;
        float born, last;
        double radius;
        int color;
        Drop ahead;
        boolean landed, inStream;
        Drop(Vec3 point, Vec3 velocity, float born, double radius, int color) {
            this.point=point;
            this.velocity=velocity;
            this.born=last=born;
            this.radius=radius;
            this.color=color;
        }
    }

    private static final Random rng = new Random();
    private static final List<Drop> drops = new ArrayList<>();
    private static final List<Spot> spots = new ArrayList<>();
    private static final List<Streak> lens = new ArrayList<>();
    private static final Long2IntOpenHashMap lights = new Long2IntOpenHashMap();
    private static final BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
    private static Level level;
    private static long epoch;
    static float now;
    private static float last = -100;
    private static float previewStart=Float.POSITIVE_INFINITY;
    private static float priorLens;
    static int bursts;

    static void preview() {
        previewStart=now;
        priorLens=last;
    }

    static void endPreview() {
        if (!Float.isFinite(previewStart)) return;
        drops.removeIf(drop -> drop.born>=previewStart);
        lens.removeIf(s -> s.born>=previewStart);
        spots.removeIf(s -> s.born>=previewStart);
        last=priorLens;
        previewStart=Float.POSITIVE_INFINITY;
    }

    static void clearScene() {
        drops.clear();
        spots.clear();
        lens.clear();
        Remains.bodies.clear();
        MeshRagdoll.clear();
        CombatWounds.clear();
        Residue.clear();
        last=-100;
        previewStart=Float.POSITIVE_INFINITY;
    }

    static void advance(Minecraft mc,float partial) {
        if (level != mc.level || mc.player == null) {
            clearScene();
            level=mc.level;
            epoch=level==null ? 0 : level.getGameTime();
        }
        if (level == null || mc.player == null || mc.isPaused()) return;
        lights.clear();
        now=(level.getGameTime()-epoch+partial)/20f;
        ImpactEffects.advance(partial);
        Remains.advance(mc,now);
        MeshRagdoll.tick(mc);
        CombatWounds.advance(mc);
        Residue.tick(mc);
        lens.removeIf(s -> now-s.born>5);
        if (checkedSupport!=level.getGameTime()) {
            checkedSupport=level.getGameTime();
            // A decal has no surface once the supporting block is removed.
            spots.removeIf(s -> now-s.born>19 || level.getBlockState(s.support).isAir());
        }
        for (int i=drops.size()-1;i>=0;i--) {
            Drop drop=drops.get(i);
            if (now < drop.born) continue;
            if (now-drop.born>1.45f) { drops.remove(i); continue; }
            double dt=now-drop.last;
            if (dt < .012) continue;
            drop.last=now;
            Vec3 next=drop.point.add(drop.velocity.scale(dt)).add(0,-6.5*dt*dt,0);
            var impact=level.clip(new ClipContext(drop.point,next,ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,mc.player));
            if (impact.getType()!=HitResult.Type.MISS) {
                drop.landed=true;
                if (drop.radius>.008)
                    spot(impact.getLocation(),drop.radius*(.85+rng.nextDouble()*1.62),now,tint(drop.color,3,4),impact.getDirection());
                drops.remove(i);
            } else {
                drop.point=next;
                drop.velocity=drop.velocity.add(0,-13*dt,0);
            }
        }
    }

    private static void spot(Vec3 point,double size,float time,int red) {
        spot(point,size,time,red,Direction.UP);
    }

    private static void spot(Vec3 point,double size,float time,int red,Direction face) {
        if (spots.size()>=950) spots.remove(0);
        Vec3 offset=Vec3.atLowerCornerOf(face.getNormal()).scale(.002+rng.nextDouble()*.003);
        spots.add(new Spot(point.add(offset),face,size,size*(.6+rng.nextDouble()),time,red,
                BlockPos.containing(point.subtract(offset))));
    }

    static void pool(Vec3 pos,float time) {
        var player=Minecraft.getInstance().player;
        for(int i=0;i<72;i++) {
            Vec3 p=pos.add(.22*rng.nextGaussian(),.41,.17*rng.nextGaussian());
            var hit=level.clip(new ClipContext(p,p.add(0,-1.5,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
            if (hit.getType()!=HitResult.Type.MISS && hit.getDirection().getStepY()>0)
                spot(hit.getLocation(),.055+.08*rng.nextDouble(),time+i*.021f,56+rng.nextInt(38));
        }
    }

    static void trickle(Vec3 a,Vec3 b,float time) {
        for (Vec3 p : List.of(a,b)) for (int i=0;i<5;i++) {
            add(p,new Vec3(rng.nextGaussian()*.51,rng.nextDouble()*1.2,rng.nextGaussian()*.46),
                    time,.013+rng.nextDouble()*.018);
        }
    }

    private static void add(Vec3 p,Vec3 v,float time,double r) {
        if (drops.size()<1100) drops.add(new Drop(p,v,time,r,69+rng.nextInt(106)));
    }

    static void tear(Vec3 wound,Vec3 piece,Vec3 force,int step,float time) {
        if (drops.size()>610) return;
        float strength=1-step/44f;
        Vec3 ray=piece.subtract(wound).normalize().add(force.scale(.32));
        Vec3 v=ray.scale(3.9*strength).add(.38*rng.nextGaussian(),2.8*strength,.38*rng.nextGaussian());
        stream(wound,v,time,5,.016+.022*strength);
        add(piece,v.scale(-.43),time,.013+.018*rng.nextDouble());
        add(piece,v.scale(.4).add(0,-1.65,0),time+.02f,.022);
    }

    static void contact(Impact hit,float intensity,boolean close) {
        var mc=Minecraft.getInstance();
        if (level!=mc.level || mc.player==null || mc.player.distanceToSqr(hit.point())>24*24) return;
        Vec3 p=hit.point();
        Vec3 force=hit.impulse();
        var source=level.getEntity(hit.source());
        Vec3 back=source==null ? force.reverse() : source.getEyePosition().subtract(p).normalize();
        // Scale the burst down on small creatures so their detached parts stay legible.
        var victim=level.getEntity(hit.target());
        float scale=victim==null ? 1 : Mth.clamp(victim.getBbHeight(),.27f,1);
        intensity*=scale;
        boolean pierce=hit.piercing();
        boolean crush=hit.bluntImpact();
        // Bruises throw a compact cone. Cuts send a thin sheet ahead of the edge.
        if (drops.size()<420) {
            int jets=pierce ? 1 : crush ? (int)(intensity*1.35f) : Math.min(6,(int)(intensity*2.85f));
            for (int i=0;i<jets;i++) {
                Vec3 direction=(pierce || i==1) ? back.scale(1.12) : force.scale(3.7+1.85*rng.nextDouble());
                double spread=crush ? 1.21 : .36;
                Vec3 v=direction.add(spread*rng.nextGaussian(),.87+.47*i+1.13*rng.nextDouble(),spread*rng.nextGaussian());
                stream(p,v,now+.009f*i,crush ? 4 : 7,.017+.011*intensity);
            }
            int count=Math.min(120,Math.round(intensity*61));
            for (int i=0;i<count;i++) {
                Vec3 jet=i%3==0 ? back : force;
                if (crush || pierce) jet=jet.scale(.52);
                Vec3 v=jet.scale(1+3.8*rng.nextDouble()).add(rng.nextGaussian()*1.42,
                        1.2+1.4*rng.nextGaussian(),rng.nextGaussian()*1.42);
                double size=i%3==0 ? .003+.006*rng.nextDouble() : .007+.017*rng.nextDouble();
                add(p,v,now+.045f*rng.nextFloat(),size);
            }
        }
        boolean ruptured = switch (hit.injury()) {
            case OPEN, SPLIT, SEVER, CRUSH -> true;
            default -> false;
        };
        if (ruptured && drops.size()<540) {
            // Thick core, a short transverse fan and sparse faster droplets. Secondary jets
            // originate at the moving socket in Remains.step, not at this original contact.
            Vec3 across=force.cross(new Vec3(0,1,0)).normalize();
            int spread=Math.max(1,Math.round(scale*3));
            for (int i=-spread;i<=spread;i++) {
                Vec3 v=force.multiply(1,.46,1).scale(1.7+2.4*rng.nextDouble()).add(across.scale(i*.8))
                        .add(0,2.22+2.62*rng.nextDouble(),0);
                stream(p,v.scale(.58+.42*scale),now+.034f*rng.nextFloat(),8,scale*(.052-.005*Math.abs(i)));
            }
            for (int i=0;i<30*scale;i++) {
                Vec3 v=force.scale(1.3+rng.nextDouble()*3.2).add(rng.nextGaussian()*1.38,
                        2.1*rng.nextGaussian(),rng.nextGaussian()*1.38);
                add(p,v,now+.055f*rng.nextFloat(),.018+rng.nextDouble()*.037);
            }
        }
        if (!close || intensity<.32f || lens.size()>=95) return;
        int clusters=hit.lethal() ? 3 : intensity>1.28f ? 2 : 1;
        for (int k=0;k<clusters;k++) {
            float x=.045f+.19f*rng.nextFloat();
            float y=Mth.clamp(.52f+(.55f-hit.height())*.64f+.19f*(float)rng.nextGaussian(),.07f,.91f);
            if ((hit.side()<0) != (k==1)) x=1-x;
            for (int j=0;j<9;j++) {
                lens.add(new Streak(x+.036f*(float)rng.nextGaussian(),y+.05f*(float)rng.nextGaussian(),
                        j==0 ? .011f*intensity : .001f+.004f*rng.nextFloat(),.04f+.17f*rng.nextFloat(),
                        54+rng.nextInt(69),now+.035f+.047f*rng.nextFloat()));
            }
        }
    }

    static void withdraw(Impact hit,Vec3 at,float energy) {
        if (drops.size()>570 || level==null || Minecraft.getInstance().player.distanceToSqr(at)>24*24) return;
        var attacker=level.getEntity(hit.source());
        Vec3 back=attacker==null ? hit.impulse().reverse() : attacker.getEyePosition().subtract(at).normalize();
        boolean point=hit.piercing();
        // The second jet is born at the moving injury as the edge comes free.
        Vec3 draw=point ? back : hit.impulse().multiply(1,.37,1).add(back.scale(.72)).normalize();
        Vec3 across=draw.cross(new Vec3(0,1,0)).normalize();
        int count=point ? 2 : hit.chopping() ? 4 : 3;
        for (int j=0;j<count;j++) {
            Vec3 v=draw.scale((point ? 2.4 : 3.8)+.56*energy-.4*j)
                    .add(across.scale((j-(count-1)*.5)*(point ? .37 : .63)))
                    .add(0,(point ? .73 : 1.19)+rng.nextDouble()*.76,0);
            stream(at,v,now+.014f*j,point ? 8 : 6,.012+.012*energy);
        }
    }

    static void landing(Vec3 at,Vec3 force,float speed) {
        if (drops.size()>720) return;
        float width=Mth.clamp(speed*.36f,.62f,2.6f);
        for (int i=0;i<15;i++) {
            Vec3 v=force.multiply(.61,0,.61).add(width*rng.nextGaussian(),.27+rng.nextDouble()*.94,
                    width*rng.nextGaussian());
            add(at,v,now+.027f*rng.nextFloat(),.012+.018*rng.nextDouble());
        }
    }

    static void neckSpray(Vec3 origin, float yaw, int step, float time) {
        // Successive short jets follow the moving neck as the shoulders roll.
        double strength=1-step/45.0;
        for (int j=0;j<4;j++) {
            // One jet follows the direction of the cut, the others break upward.
            Vec3 velocity=j==0 ? new Vec3(-4.4,2.7,.34)
                    : new Vec3(-1.2+rng.nextGaussian()*1.35,3.2+rng.nextDouble()*1.7,
                    .32+rng.nextGaussian()*.75);
            Vec3 v=velocity.scale(strength).yRot(-yaw*Mth.DEG_TO_RAD);
            for(int i=0;i<7;i++)
                add(origin,v.scale(1-.027*i),time+.006f*i,.023-.0018*i);
        }
    }

    // Adjacent drops in a short burst share an irregular ribbon until they
    // spread apart or collide. Each drop still has its own ballistic trajectory.
    private static void stream(Vec3 origin, Vec3 velocity, float time, int count, double radius) {
        Drop ahead=null;
        int red=54+rng.nextInt(62);
        for (int i=0;i<count && drops.size()<1100;i++) {
            double taper=1-.69*i/count;
            double size=radius*taper*(.42+.73*rng.nextDouble());
            Vec3 offset=new Vec3(rng.nextGaussian(),rng.nextGaussian(),rng.nextGaussian()).scale(.058);
            Drop d=new Drop(origin,velocity.scale(1-.024*i).add(offset),time+.009f*i,
                    size,red+rng.nextInt(18));
            d.ahead=ahead;
            d.inStream=true;
            ahead=d;
            drops.add(d);
        }
    }

    static void axeSpray(Vec3 neck, Vec3 shoulder, float yaw, int step, float time) {
        double strength=1-step/83.0;
        // A dense rising column and an outward fan break into thin trails.
        // Offset each stream slightly so the jets cover the width of the cut.
        for (int j=0;j<5;j++) {
            boolean side=j<2;
            double spread=j==2 ? .28 : 1.03;
            Vec3 p=(side ? shoulder : neck).add(.06*rng.nextGaussian(),0,.06*rng.nextGaussian());
            Vec3 v=new Vec3((side ? 1.91 : .27)+rng.nextGaussian()*spread,
                    (side ? 1.6 : 5.13)+rng.nextGaussian()*.83,-.63+rng.nextGaussian()*.57)
                    .scale(strength).yRot(-yaw*Mth.DEG_TO_RAD);
            stream(p,v,time,6,(j==2 ? .071 : .033)*(.29+strength*.79));
        }
    }

    // Viscous streaks share the flight, surface clipping and lifetime of blood.
    static boolean pulpVisible() {
        return drops.stream().anyMatch(d->d.color>255 && now>=d.born)
                || spots.stream().anyMatch(s->s.color>255 && now>=s.born);
    }

    static void pulp(Vec3 center,Quaternionf head,float scale) {
        for (int i=0;i<14;i++) {
            double side=(i&1)==0?-1:1;
            Vec3 root=center.add(RigidScene.rotate(head,new Vec3(.018*side,0,(i%5-2)*.066*scale)));
            Vec3 velocity=RigidScene.rotate(head,new Vec3(side*(.7+rng.nextDouble()*2.6),
                    -1.3-rng.nextDouble()*2.63,-1.16+rng.nextDouble()*2.32));
            filament(root,velocity,now+.065f*rng.nextFloat(),4+i%3,.011+.012*rng.nextDouble(),i%3==0?0xc94162:0xf79899);
        }
    }

    static void ooze(Vec3 cut,Vec3 velocity,float time) {
        filament(cut,velocity.scale(.62).add(rng.nextGaussian()*.18,-.28,rng.nextGaussian()*.21),
                time,4,.019,0xce536d);
    }

    private static void filament(Vec3 root,Vec3 velocity,float time,int count,double width,int color) {
        Drop prev=null;
        for (int i=0;i<count && drops.size()<1100;i++) {
            Vec3 motion=velocity.scale(1-i*.028).add(rng.nextGaussian()*.069,
                    rng.nextGaussian()*.06,rng.nextGaussian()*.049);
            Drop d=new Drop(root,motion,time+i*.011f,width*(1-.77*i/count),color);
            d.ahead=prev;
            d.inStream=true;
            drops.add(d);
            prev=d;
        }
    }

    static void hit(KnifeClip clip, Vec3 anchor, float angle, Finisher move, int phase) {
        bursts++;
        boolean finish=phase==2;
        float beat=phase==0 ? move.first : phase==1 ? move.second : move.kick() ? 2.975f : 3.05f;
        boolean axe=move==Finisher.LONG_AXE;
        boolean cap=axe && phase==1;
        Vec3 p=axe ? clip.contact(anchor,angle,beat,cap ? -.236f : move.length,cap ? 0 : .303f)
                : move==Finisher.KNIFE
                ? clip.restPoint(anchor,angle,0).add(new Vec3(0,-.12,-.18).yRot(-angle*Mth.DEG_TO_RAD))
                : clip.contact(anchor,angle,beat,move==Finisher.MACHETE ? move.length*.7f : move.length);
        boolean split=finish && move==Finisher.LONGSWORD;
        if (split) p=clip.restPoint(anchor,angle,0);
        boolean slice=finish && move==Finisher.MACHETE;
        int count=split?82:axe ? (finish ? 188 : cap ? 53 : 96) : slice ? 132 : finish ? move.kick() ? 420 : 340 : 155;
        for (int i=0;i<count;i++) {
            double d=axe ? (finish ? -1.48 : cap ? -.43 : 2.68) : finish ? move.push : -1.3;
            double power=(cap ? .54 : finish ? 1.32 : .95)*(.42+rng.nextDouble()*.78);
            Vec3 v=new Vec3((i%5==0 ? d : -d)+rng.nextGaussian()*1.48,
                    1.14+rng.nextGaussian()*1.48,-.77+rng.nextGaussian()*1.17)
                    .scale(power).yRot(-angle*Mth.DEG_TO_RAD);
            add(p,v,now+.19f*rng.nextFloat()*rng.nextFloat(),.005+rng.nextDouble()*.019);
        }
        for (int jet=0;jet<(split?5:axe ? (finish ? 10 : cap ? 3 : 6) : slice ? 6 : finish ? 17 : 7);jet++) {
            Vec3 v=new Vec3((jet%3==0 ? 1 : -1)*(.6+rng.nextDouble()*2.96),
                    .28+rng.nextDouble()*2.55,-.2-rng.nextDouble()*1.55).yRot(-angle*Mth.DEG_TO_RAD);
            if (axe && phase==0) v=new Vec3(-3.55-rng.nextDouble()*1.55,
                    .41+rng.nextDouble()*.91,-.34+rng.nextGaussian()*.35).yRot(-angle*Mth.DEG_TO_RAD);
            if (axe) stream(p,v,now+jet*.006f,11,cap ? .012 : .021);
            else for (int i=0;i<11;i++) add(p,v.scale(.96+.008*i),now+jet*.006f+i*.008f,.018-.0011*i);
        }
        if (axe && finish) {
            for (int j=0;j<18;j++) {
                Vec3 v=new Vec3(.68+rng.nextGaussian()*1.62,3.86+rng.nextGaussian()*1.72,
                        -.77+rng.nextGaussian()*.67).yRot(-angle*Mth.DEG_TO_RAD);
                stream(p,v,now+.005f*j,10,.029+rng.nextDouble()*.035);
            }
        }
        last=now;
        for (int j=0;j<(axe ? (finish ? 10 : cap ? 1 : 2) : finish ? 10 : 5);j++) {
            float x=rng.nextBoolean() ? .065f+rng.nextFloat()*.24f : .69f+rng.nextFloat()*.25f;
            float y=rng.nextFloat()*.94f;
            for(int i=0;i<17;i++) {
                if(lens.size()>=350) lens.remove(0);
                lens.add(new Streak(x+(float)rng.nextGaussian()*.044f,y+(float)rng.nextGaussian()*.067f,
                        (i==0?.022f:.0014f+.007f*rng.nextFloat()),.03f+.18f*rng.nextFloat(),
                        65+rng.nextInt(70),now+.08f*rng.nextFloat()));
            }
        }
    }

    static boolean visible() {
        if (!drops.isEmpty() || !spots.isEmpty()) return true;
        for (var b:Remains.bodies) if (b.gutLength()>0) return true;
        return false;
    }
    static boolean lensVisible() { return !lens.isEmpty(); }

    static float lensWeight() {
        return Mth.clamp(1-(now-last)*.26f,0,1);
    }

    static void screen(GuiGraphics g) {
        int w=g.guiWidth(),h=g.guiHeight();
        for (Streak s:lens) {
            float age=now-s.born;
            if(age<0) continue;
            int x=(int)(w*s.x);
            int y=(int)(h*(s.y+s.flow*(1-Math.exp(-age*.74))));
            int size=Math.max(1,(int)(h*s.size));
            int alpha=(int)(181*Math.min(1,(5-age)*.32));
            int c=alpha<<24 | s.red<<16 | 0x0405;
            g.fill(x-size,y-size/2,x+size,y+size,c);
            if (size>=2) {
                g.fill(x-size/2,y-size,x+size/2,y-size/2,c);
                g.fill(x-size/3,y+size,x+1+size/3,y+size+(int)(size*age*.9),c);
                g.fill(x-size/2,y-size/2,x+1,y-size/2+1,alpha/2<<24|0xee6552);
            }
        }
    }

    // Shared with the knife clip. Sample each occupied block once per frame so
    // even stationary pools respond to changing skylight and nearby torches.
    static int lightAt(double x, double y, double z) {
        sample.set(x,y,z);
        long key = sample.asLong();
        int light = lights.getOrDefault(key, -1);
        if (light < 0) {
            light = LevelRenderer.getLightColor(level, sample);
            lights.put(key, light);
        }
        return light;
    }

    private static int lightAt(Vec3 p) {
        return lightAt(p.x,p.y,p.z);
    }

    static void draw(BufferBuilder b, Matrix4f matrix, Vec3 eye) {
        for (var body:Remains.bodies) {
            if (body.gutLength()==0 || body.anchor.distanceToSqr(eye)>1024) continue;
            Vec3 a=body.gut(0).subtract(eye);
            Vec3[] collar=null;
            for (int i=1;i<body.gutLength();i++) {
                Vec3 c=body.gut(i).subtract(eye);
                Vec3 delta=c.subtract(a);
                double radius=body.tissueRadius()*(i%3==0 ? 1.09 : 1);
                Vec3 tangent=delta.normalize();
                if (tangent.lengthSqr()<.01) continue;
                Vec3 side=collar==null ? new Vec3(0,1,0).cross(tangent) : collar[0];
                Vec3 lift=tangent.cross(side).normalize();
                if (lift.lengthSqr()<.1) lift=tangent.cross(new Vec3(1,0,0)).normalize();
                Vec3 across=lift.cross(tangent).normalize().scale(radius);
                lift=lift.scale(radius);
                Vec3[] ring={across,lift,across.reverse(),lift.reverse()};
                if (collar==null) collar=ring;
                int light=lightAt(body.gut(i));
                for (int j=0;j<4;j++) {
                    int k=(j+1)%4;
                    int red=(j==0 ? 191 : j==3 ? 144 : 91)-i%3*9;
                    point(b,matrix,a.add(collar[j]),red,light);
                    point(b,matrix,a.add(collar[k]),red,light);
                    point(b,matrix,c.add(ring[k]),red+10,light);
                    point(b,matrix,c.add(ring[j]),red+10,light);
                }
                collar=ring;
                a=c;
            }
        }
        for (Spot s:spots) {
            float age=now-s.born;
            if (age<0) continue;
            float amount=Math.min(1,age*5)*Math.min(1,(19-age)*.5f);
            Vec3 p=s.point.subtract(eye);
            double w=s.width*amount, d=s.depth*amount;
            if (w<=0 || p.lengthSqr()>1024) continue;
            int light=lightAt(s.point);
            if (s.face.getStepY()==0) {
                // Vertical splats elongate under gravity, following the struck block face.
                double x=s.face.getStepZ()*w, z=-s.face.getStepX()*w;
                double y=p.y-d*Math.min(1.8,age*1.3);
                vertex(b,matrix,p.x-x,p.y+d,p.z-z,s.color,light);
                vertex(b,matrix,p.x+x,p.y+d,p.z+z,s.color,light);
                vertex(b,matrix,p.x+x*.65,y,p.z+z*.65,s.color,light);
                vertex(b,matrix,p.x-x*.65,y,p.z-z*.65,s.color,light);
                continue;
            }
            vertex(b,matrix,p.x-w,p.y,p.z-d,s.color,light);
            vertex(b,matrix,p.x+w,p.y,p.z-d,s.color,light);
            vertex(b,matrix,p.x+w,p.y,p.z+d,s.color,light);
            vertex(b,matrix,p.x-w,p.y,p.z+d,s.color,light);
        }
        for (Drop drop:drops) {
            if (now<drop.born) continue;
            Vec3 p=drop.point.subtract(eye);
            if (p.lengthSqr()<.053) continue;
            int light=lightAt(drop.point);
            Vec3 side=p.cross(drop.velocity).normalize().scale(drop.radius);
            Drop next=drop.ahead;
            if (next!=null && !next.landed && now-drop.born<.48f
                    && drop.point.distanceToSqr(next.point)<(drop.color>255?.0081:.0484)) {
                Vec3 q=next.point.subtract(eye);
                if (q.lengthSqr()<.053) continue;
                Vec3 far=q.cross(next.velocity).normalize().scale(next.radius);
                int farLight=lightAt(next.point);
                point(b,matrix,p.add(side),drop.color,light);
                point(b,matrix,p.subtract(side),tint(drop.color,2,3),light);
                point(b,matrix,q.subtract(far),tint(next.color,2,3),farLight);
                point(b,matrix,q.add(far),next.color,farLight);
                continue;
            }
            if (drop.inStream) side=side.scale(.43);
            Vec3 trail=drop.velocity.scale(drop.inStream ? .006 : .009+drop.radius*.26);
            Vec3 head=p.add(trail.scale(.29));
            Vec3 tail=p.subtract(trail);
            point(b,matrix,head.add(side),drop.color,light);
            point(b,matrix,head.subtract(side),drop.color,light);
            point(b,matrix,tail.subtract(side.scale(.34)),tint(drop.color,1,2),light);
            point(b,matrix,tail.add(side.scale(.34)),tint(drop.color,1,2),light);
        }
    }

    private static void point(BufferBuilder b,Matrix4f m,Vec3 p,int red,int light) {
        vertex(b,m,p.x,p.y,p.z,red,light);
    }

    // Legacy blood uses a red intensity. Colored tissue uses packed RGB.
    private static int tint(int color,int num,int den) {
        if (color<=255) return color*num/den;
        return ((color>>16)*num/den<<16) | ((color>>8&255)*num/den<<8) | (color&255)*num/den;
    }

    private static void vertex(BufferBuilder b,Matrix4f m,double x,double y,double z,int color,int light) {
        int rgb=color<=255?(color<<16)|0x0409:color;
        b.vertex(m,(float)x,(float)y,(float)z).uv(.5f,.5f).color(rgb>>16,rgb>>8&255,rgb&255,255).uv2(light).endVertex();
    }
}
