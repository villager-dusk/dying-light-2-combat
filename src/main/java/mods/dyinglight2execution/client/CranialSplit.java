package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import mods.dyinglight2execution.Impact;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** One longitudinal cut, made when the execution lands. Both shells use the original
 * UVs and are connected to the neck by separate, outward-opening joints. */
final class CranialSplit {
    private static final int[] PULP={0xe8888e,0xf9afa0,0xbc5265,0xd86578,0xf8b5a2};
    private final LivingEntity actor;
    private final float scale;
    private final boolean organic;
    private final RigidScene debris;
    private final RigidScene.Piece[] halves=new RigidScene.Piece[2];
    private final RigidScene.Piece[] pieces;
    private final Vec3[] centers=new Vec3[2];
    private final Map<Plate,BodyMesh.Section[]> plates=new HashMap<>();
    private record Plate(ModelPart part,float r,float g,float b,float a) {}
    private BodyMesh.Section[] shell,outer;
    private float height=1,depth=1;
    private boolean released;

    CranialSplit(LivingEntity actor,float scale) {
        this.actor=actor;
        this.scale=scale;
        organic=Impact.material(actor)==Impact.Surface.FLESH && !(actor instanceof SnowGolem);
        pieces=new RigidScene.Piece[organic?12:5];
        debris=new RigidScene(actor);
    }

    void attach(RigidScene scene,RigidScene.Piece left,RigidScene.Piece chest,Vec3 neck) {
        halves[0]=left;
        centers[0]=new Vec3(-.125,-.25,0).scale(scale);
        centers[1]=centers[0].multiply(-1,1,1);
        Vec3 delta=RigidScene.rotate(left.turn,centers[1].subtract(centers[0]));
        halves[1]=scene.new Piece(left.pos.add(delta),left.turn,left.half,2.5,left.velocity(delta),left.w,null);
        for (int i=0;i<2;i++) {
            int side=i*2-1;
            // Roll away from the blade and turn the cut faces toward the attacker.
            var half=halves[i];
            half.w=half.w.add(RigidScene.rotate(left.turn,new Vec3(.36,-side*3.1,side*(i==0?7.8:8.5))));
            half.join(chest,chest.local(neck),centers[i].reverse(),
                    new Vec3(-.54,i==0?.28:-.82,i==0?-1.18:.63),
                    new Vec3(.49,i==0?.82:-.28,i==0?-.69:1.25));
        }
        halves[1].clearance(left,.435*scale);
        Vec3 origin=neck.add(RigidScene.rotate(left.turn,new Vec3(0,-.443*scale,-.048*scale)));
        var random=new Random(actor.getUUID().getLeastSignificantBits());
        double size=Mth.clamp(scale,.45,1.6);
        for (int i=0;i<pieces.length;i++) {
            int side=(i&1)==0?-1:1;
            Vec3 r=new Vec3(.017+random.nextDouble()*.015,.014+random.nextDouble()*.012,
                    .024+random.nextDouble()*.021).scale(size);
            Vec3 at=origin.add(RigidScene.rotate(left.turn,new Vec3(side*.018,-.012*i,(i%4-2)*.047).scale(size)));
            Vec3 v=RigidScene.rotate(left.turn,new Vec3(side*(.9+random.nextDouble()*2.45),
                    -1.35-2.1*random.nextDouble(),-.87+random.nextDouble()*1.56));
            pieces[i]=debris.new Piece(at,left.turn,r,.12,v,new Vec3(i-5,side*7,13-i),null);
        }
        if (organic) Blood.pulp(origin,left.turn,scale);
    }

    void advance(int step,float now) {
        debris.step();
        if (organic && step>0 && step<36 && step%5==0) {
            for (int i=0;i<2;i++) {
                var half=halves[i];
                Vec3 cut=half.at(new Vec3(i==0?.145:-.145,-.07,-.12).scale(scale));
                Blood.ooze(cut,half.v,now);
            }
        }
    }

    Vec3 intercept(Vec3 eye,Vec3 end) {
        Vec3 a=halves[0].intercept(eye,end),b=halves[1].intercept(eye,end);
        return a==null || b!=null && eye.distanceToSqr(b)<eye.distanceToSqr(a)?b:a;
    }

    void strike(Vec3 point,Vec3 force,boolean sever) {
        int near=halves[0].pos.distanceToSqr(point)<halves[1].pos.distanceToSqr(point)?0:1;
        if (sever && !released) {
            released=true;
            halves[1].clearance(null,0);
            halves[1].release();
            halves[1-near].strike(point,force.scale(.39));
        }
        halves[near].strike(point,force);
    }

    private void move(PoseStack stack,int i) {
        if (i==0) return;
        var q=halves[0].orientation().conjugate();
        if (released) {
            Vec3 d=halves[1].display().subtract(halves[0].display());
            Vec3 offset=RigidScene.rotate(q,d).add(centers[0]).subtract(
                    RigidScene.rotate(new Quaternionf(q).mul(halves[1].orientation()),centers[1])).scale(1/scale);
            stack.translate(offset.x,offset.y,offset.z);
        }
        stack.mulPose(q.mul(halves[1].orientation()));
    }

    boolean visible() { return shell!=null; }
    boolean armored() { return plates.values().stream().anyMatch(s->!s[0].faces.isEmpty() && !s[1].faces.isEmpty()); }
    double spread() { return halves[0].pos.distanceTo(halves[1].pos)/scale; }
    Vec3 midpoint() { return halves[0].display().lerp(halves[1].display(),.5); }
    int fragments() { return pieces.length; }
    Vec3 fragmentCenter() { return pieces[0].pos; }

    void draw(ModelPart head,ModelPart hat,PoseStack stack,MultiBufferSource buffers,int light) {
        if (!head.visible) return;
        if (shell==null) {
            var texture=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(actor).getTextureLocation(actor);
            var skin=BodyMesh.torso(actor,head,texture);
            if (skin.faces.isEmpty() || skin.min.x>=0 || skin.max.x<=0) return;
            height=Mth.clamp((float)-skin.min.y*2,.45f,1.4f);
            depth=Mth.clamp((float)skin.max.z*4,.48f,1.18f);
            shell=skin.bisectHead(organic?0xff591526:0xff6f6b60);
            if (hat!=null && hat.visible) outer=BodyMesh.torso(actor,hat,texture).bisectHead(0);
        }
        head.visible=false;
        if (hat!=null) hat.visible=false;
        stack.pushPose();
        head.translateAndRotate(stack);
        for (int i=0;i<2;i++) {
            stack.pushPose();
            move(stack,i);
            shell[i].draw(stack,buffers,light,OverlayTexture.NO_OVERLAY,true);
            if (outer!=null) outer[i].draw(stack,buffers,light,OverlayTexture.NO_OVERLAY,false);
            stack.scale(1,height,depth);
            section(new CombatWounds.Mesh(stack,buffers,light),i==0?1:-1);
            stack.popPose();
        }
        stack.popPose();
    }

    // Retain Forge's selected helmet texture, dye and glint. Never change an inventory slot.
    Model helmet(HumanoidModel<?> armor) {
        return new Model(RenderType::entityCutoutNoCull) {
            @Override public void renderToBuffer(PoseStack pose,VertexConsumer dst,int light,int overlay,
                                                 float r,float g,float b,float a) {
                drawPlate(armor.head,pose,dst,light,overlay,r,g,b,a);
                drawPlate(armor.hat,pose,dst,light,overlay,r,g,b,a);
            }
        };
    }

    private void drawPlate(ModelPart part,PoseStack pose,VertexConsumer dst,int light,int overlay,
                           float r,float g,float b,float a) {
        if (!part.visible) return;
        var key=new Plate(part,r,g,b,a);
        if (plates.size()>=12) plates.clear();
        var skin=plates.computeIfAbsent(key,k->BodyMesh.torso(actor,part,
                RenderType.entityCutoutNoCull(CombatWounds.INK),r,g,b,a).bisectHead(0));
        for (int i=0;i<2;i++) {
            pose.pushPose();
            part.translateAndRotate(pose);
            move(pose,i);
            skin[i].draw(pose,t->dst,light,overlay,true);
            pose.popPose();
        }
    }

    // Relief map of a sagittal section. Rows run from the crown towards the jaw.
    // A dark sulcus separates adjacent ridges. The pale arch sits above the stem.
    private static final String[] FOLDS={
            "       :++:  :++:       ",
            "    :+*##*+::+#**++:    ",
            "  :+*#+--*+**+--+*##+:  ",
            " :**-+++:--+++:+++-:*+: ",
            " +#+:--**++:--**--++-** ",
            ":**++#:--+#**++:+**++**:",
            "+#-:-**+------:+#---+#*:",
            "+*+**--:+@@@@@+--:*++-+ ",
            ":**-:+*@@+---+@@#-**++: ",
            " +*#+:@@-:+++:--+--:+:  ",
            " :++-*+-:+##*+:  :+**+: ",
            "   :++*+--++-*+:+#*---+ ",
            "    :--+**-::*+-:++**+: ",
            "       :++:  -@*:+*---+ ",
            "              +@*-:++:  ",
            "               +@-      "
    };

    private void cortex(CombatWounds.Mesh m,int side) {
        for (int row=0;row<FOLDS.length;row++) {
            String line=FOLDS[row];
            for (int col=0;col<line.length();) {
                char tissue=line.charAt(col);
                int stop=col+1;
                while (stop<line.length() && line.charAt(stop)==tissue) stop++;
                if (tissue!=' ') {
                    int key=row*13+col*7+side*5;
                    int rgb=switch (tissue) {
                        case ':' -> 0x902135;
                        case '-' -> 0xb23952;
                        case '+' -> (key&2)==0?0xe36777:0xd65970;
                        case '*' -> (key&2)==0?0xfa8e92:0xf7818b;
                        case '#' -> 0xffb1a0;
                        default -> 0xffd4ae;
                    };
                    float relief=switch (tissue) {
                        case ':' -> .34f;
                        case '-' -> .46f;
                        case '+' -> .62f;
                        case '*' -> .75f;
                        case '#' -> .82f;
                        default -> .72f;
                    };
                    relief+=.021f*(key&3);
                    float z=(col+stop-24)*.132f;
                    float y=-7.04f+.316f*row;
                    m.box(side*(relief+.22f)*.5f,y,z,relief-.22f,.316f,(stop-col)*.264f,rgb);
                }
                col=stop;
            }
        }
        // Torn, asymmetrical edges and short wet trails towards the neck.
        for (int i=0;i<6;i++) {
            float z=-2.8f+i*1.01f;
            float length=.35f+.23f*((i*5+side+2)%4);
            m.box(.31f*side,-2.18f+length*.5f,z,.27f,length,.31f,0x901a31);
            if ((i+side+2)%3==0) m.box(.36f*side,-2.18f+length,z,.3f,.28f,.28f,0xd8354b);
        }
        float strand=side>0?1.65f:1.22f;
        m.box(.37f*side,-1.4f,.76f,.49f,2.68f,.68f,0xb73c55);
        m.box(.56f*side,-1.62f,.84f,.24f,1.98f,.39f,0xf49683);
        m.box(.46f*side,-.65f,-strand,.34f,1.93f,.36f,0xac1732);
        m.box(.47f*side,.39f,-strand,.37f,.29f,.33f,0xd13441);
    }

    private void section(CombatWounds.Mesh m,int side) {
        if (!organic) {
            m.box(.09f*side,-4,0,.2f,7.6f,7.6f,0xb4ac95);
            m.box(.18f*side,-4.65f,0,.12f,5.1f,5.6f,0x3f3735);
            return;
        }
        m.box(.045f*side,-4.4f,0,.13f,6.63f,7.48f,0x9e243d);
        m.box(.13f*side,-4.44f,0,.15f,6.17f,7.04f,0xf2cea4);
        m.box(.23f*side,-4.64f,0,.17f,5.21f,6.28f,0x7f2137);
        cortex(m,side);
    }

    void fragments(PoseStack pose,MultiBufferSource buffers,Vec3 eye,float partial) {
        if (!visible()) return;
        debris.alpha=partial;
        for (int i=0;i<pieces.length;i++) {
            var p=pieces[i];
            Vec3 at=p.display(),d=at.subtract(eye);
            if (d.lengthSqr()<.048 || d.lengthSqr()>1024) continue;
            pose.pushPose();
            pose.translate(d.x,d.y,d.z);
            pose.mulPose(p.orientation());
            var m=new CombatWounds.Mesh(pose,buffers,Blood.lightAt(at.x,at.y,at.z));
            float x=(float)p.half.x*32,y=(float)p.half.y*32,z=(float)p.half.z*32;
            m.box(0,0,0,x,y,z,organic?PULP[i%PULP.length]:0xd8c19b);
            if (organic) m.box(x*.36f,-y*.29f,z*.19f,x*.49f,y*.68f,z*.57f,i%3==0?0x91152c:0xfbb4a2);
            pose.popPose();
        }
    }
}
