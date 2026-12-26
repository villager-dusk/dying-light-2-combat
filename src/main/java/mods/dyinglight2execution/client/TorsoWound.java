package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.EquipmentSlot;
import java.util.IdentityHashMap;
import java.util.Map;
import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Melee;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.phys.Vec3;

/** A wound belongs to one tracked actor. Chest and abdomen have independent
 * openings on each side of the torso, carried across the transition to physics. */
public final class TorsoWound {
    private static final Map<LivingEntity,TorsoWound> tracked=new IdentityHashMap<>();
    private final int[] depth=new int[4];
    private final int[] slant=new int[4];
    private final float[] time=new float[4];
    private final Map<ArmorKey,Shell> plates=new java.util.HashMap<>();
    private record ArmorKey(ModelPart part,float r,float g,float b,float a) {}
    private final Shell[] shells={new Shell(),new Shell()};
    boolean onMesh;
    private ModelPart original;
    private ResourceLocation texture;
    private BodyMesh.Section skin;
    private static final int DARK=0x400b18,RED=0x97192c,FAT=0xe6996a,BONE=0xffd4a1;
    private static final class Shell {
        BodyMesh.Section input,outer;
        Frame frame;
    }

    static TorsoWound of(LivingEntity actor) { return tracked.get(actor); }
    static void clear() { tracked.clear(); }
    static void advance(Minecraft mc) {
        tracked.keySet().removeIf(actor -> actor.level()!=mc.level || actor.isRemoved() && !KnifePreview.hasRemains(actor));
    }
    static boolean compatible(LivingEntity actor) {
        if (Impact.material(actor)!=Impact.Surface.FLESH || actor.isBaby() || actor.isInvisible()) return false;
        var renderer=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(actor);
        return renderer instanceof LivingEntityRenderer<?,?> living && living.getModel() instanceof HumanoidModel<?>
                || actor instanceof AbstractVillager || actor instanceof AbstractIllager || actor instanceof Witch;
    }

    static boolean blade(Melee.Style style) {
        return style.point() || switch (style) {
            case HATCHET, BLADE, SWORD, POLEAXE, GREATAXE -> true;
            default -> false;
        };
    }

    static boolean back(LivingEntity actor,Impact hit) {
        return hit.point().subtract(actor.position()).dot(Vec3.directionFromRotation(0,actor.yBodyRot))<0;
    }

    static void contact(LivingEntity actor,Impact hit) {
        if (hit.zone().part!=1 || !compatible(actor)) return;
        if (hit.injury()!=Impact.Injury.OPEN && hit.injury()!=Impact.Injury.SPLIT
                && hit.injury()!=Impact.Injury.CUT) return;
        boolean strong=hit.lethal() || hit.action()!=Melee.Action.LIGHT || hit.combo()==2;
        var wound=tracked.computeIfAbsent(actor,k -> new TorsoWound());
        boolean back=back(actor,hit);
        wound.open(hit.zone()==Impact.Zone.CHEST,back,hit.side(),strong);
        if (hit.injury()==Impact.Injury.SPLIT) wound.open(true,back,hit.side(),true);
    }

    static boolean cut(LivingEntity actor,boolean chest,boolean back,int side,boolean strong) {
        if (!compatible(actor)) return false;
        return tracked.computeIfAbsent(actor,k -> new TorsoWound()).open(chest,back,side,strong);
    }

    int depth(boolean chest,boolean back) { return depth[(chest?0:1)+(back?2:0)]; }
    private boolean open(boolean chest,boolean back,int side,boolean strong) {
        int i=(chest?0:1)+(back?2:0);
        // The third cut can tear through the adjoining tissue. Once both chambers
        // are open, a further swing can separate the nearby joints as before.
        if (depth[i]==2) i^=1;
        if (depth[i]==2) return false;
        if (depth[i]==0) slant[i]=side*(back?-1:1);
        depth[i]=strong?2:depth[i]+1;
        time[i]=Blood.now;
        plates.clear();
        for (var s:shells) s.input=null;
        return true;
    }

    // Map local pixel coordinates into the pose of the six-bone rig, or into a
    // captured chest/pelvis section for a clothed player, villager or illager.
    private record Frame(double y,double z,double sx,double sy,double sz) {
        static Frame forSection(BodyMesh.Section input,int part) {
            if (part<0) return new Frame(0,0,1,1,1);
            Vec3 size=input.max.subtract(input.min);
            double height=part==1?6.5:5.5;
            double sy=-Math.max(.08,size.y)*16/height;
            double front=Math.min(.26,Math.max(.08,size.z*.5));
            return new Frame(input.max.y-(part==1?0:6.5)*sy/16,input.center().z,
                    Math.max(.35,Math.min(1.4,size.x*2)),sy,-front*8);
        }
        void carve(BodyMesh.Section target,float l,float r,float top,float bottom,boolean back) {
            double y0=y+sy*top/16,y1=y+sy*bottom/16;
            double inner=z+sz*(back?.08:-.08)/16;
            double outer=z+sz*(back?1:-1);
            target.excavate(new Vec3(l*sx/16,Math.min(y0,y1),Math.min(inner,outer)),
                    new Vec3(r*sx/16,Math.max(y0,y1),Math.max(inner,outer)));
        }
        void pose(PoseStack stack) {
            stack.translate(0,y,z);
            stack.scale((float)sx,(float)sy,(float)sz);
        }
    }

    boolean drawModel(LivingEntity actor,ModelPart body,PoseStack stack,MultiBufferSource source,int light) {
        if (!body.visible || BodyMesh.capturing!=null) return false;
        var id=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(actor).getTextureLocation(actor);
        if (body!=original || !id.equals(texture)) {
            original=body;
            texture=id;
            skin=BodyMesh.torso(actor,body,id);
        }
        if (skin.faces.isEmpty()) return false;
        stack.pushPose();
        body.translateAndRotate(stack);
        draw(skin,-1,actor,stack,source,light,OverlayTexture.NO_OVERLAY);
        stack.popPose();
        body.visible=false;
        return true;
    }

    void draw(BodyMesh.Section input,int part,LivingEntity actor,PoseStack stack,MultiBufferSource source,
              int light,int overlay) {
        var shell=shells[part==6?1:0];
        if (shell.input!=input) carve(shell,input,part);
        render(shell,part,actor,stack,source,light,overlay);
    }

    private void carve(Shell shell,BodyMesh.Section input,int part) {
        shell.frame=Frame.forSection(input,part);
        shell.input=input;
        shell.outer=input.copy();
        for (int i=0;i<4;i++) {
            if (depth[i]==0 || part>=0 && part!=((i&1)==0?1:6)) continue;
            boolean back=i>=2,chest=(i&1)==0;
            float mid=chest?3.7f:9.05f;
            if (depth[i]==1) {
                for (int k=-1;k<=1;k++) {
                    float y=mid+k*slant[i]*.61f;
                    shell.frame.carve(shell.outer,k*1.54f-.77f,k*1.54f+.77f,y-1.04f,y+1.04f,back);
                }
            } else {
                float top=chest?.66f:6.47f,end=chest?6.47f:11.74f;
                shell.frame.carve(shell.outer,-3.14f,3.14f,top+.66f,end-.55f,back);
                shell.frame.carve(shell.outer,-2.42f,2.42f,top,end,back);
            }
        }
    }

    private void render(Shell shell,int part,LivingEntity actor,PoseStack stack,MultiBufferSource source,
                        int light,int overlay) {
        shell.outer.draw(stack,source,light,overlay,true);
        stack.pushPose();
        shell.frame.pose(stack);
        var mesh=new CombatWounds.Mesh(stack,source,light);
        for (int i=0;i<4;i++) {
            if (depth[i]==0 || part>=0 && part!=((i&1)==0?1:6)) continue;
            stack.pushPose();
            if (i>=2) stack.mulPose(Axis.YP.rotationDegrees(180));
            float age=Math.max(0,Blood.now-time[i]);
            float kick=(float)(Math.sin(age*26)*Math.exp(-age*7));
            boolean alive=actor.isAlive() && !actor.isRemoved();
            float beat=alive?(float)Math.pow(Math.max(0,Math.sin(Blood.now*9.2)),4):0;
            if (depth[i]==1) slit(mesh,(i&1)==0,slant[i]*(i>=2?-1:1),kick);
            else chamber(mesh,(i&1)==0,i>=2,kick,beat);
            stack.popPose();
        }
        stack.popPose();
    }

    // Forge chooses the armor model and buffer (including dye, trim and glint).
    // Only replace its torso geometry, leaving the equipment and other parts intact.
    public static Model armor(LivingEntity entity,EquipmentSlot slot,Model model) {
        if (slot==EquipmentSlot.HEAD && BodyMesh.capturing==null && model instanceof HumanoidModel<?> armor) {
            var body=Remains.of(entity);
            if (body!=null && body.skull!=null && body.skull.visible()) return body.skull.helmet(armor);
        }
        var wound=of(entity);
        if (wound==null || BodyMesh.capturing!=null || !(model instanceof HumanoidModel<?> humanoid)
                || slot!=EquipmentSlot.CHEST && slot!=EquipmentSlot.LEGS || !humanoid.body.visible) return model;
        return new Model(RenderType::entityCutoutNoCull) {
            @Override public void renderToBuffer(PoseStack pose,VertexConsumer buffer,int light,int overlay,
                                                   float red,float green,float blue,float alpha) {
                var body=humanoid.body;
                var key=new ArmorKey(body,red,green,blue,alpha);
                Shell plate=wound.plates.get(key);
                if (plate==null) {
                    if (wound.plates.size()>=8) wound.plates.clear();
                    var section=BodyMesh.torso(entity,body,RenderType.entityCutoutNoCull(CombatWounds.INK),
                            red,green,blue,alpha);
                    plate=new Shell();
                    wound.carve(plate,section,-1);
                    wound.plates.put(key,plate);
                }
                boolean visible=body.visible;
                try {
                    body.visible=false;
                    humanoid.renderToBuffer(pose,buffer,light,overlay,red,green,blue,alpha);
                } finally {
                    body.visible=visible;
                }
                pose.pushPose();
                body.translateAndRotate(pose);
                plate.outer.draw(pose,type->buffer,light,overlay,true);
                pose.popPose();
            }
        };
    }

    boolean hasPlate() { return !plates.isEmpty(); }

    private void slit(CombatWounds.Mesh m,boolean chest,int side,float kick) {
        float mid=chest?3.7f:9.05f;
        for (int k=-1;k<=1;k++) {
            float x=k*1.54f,y=mid+k*side*.61f;
            m.box(x,y,-.49f,1.56f,2.25f,.74f,DARK);
            for (int s:new int[]{-1,1}) {
                m.box(x,y+s*.93f,-1.29f,1.57f,.4f,1.69f,RED);
                m.box(x,y+s*1.04f,-2.08f,1.6f,.28f,.26f,s>0?DARK:0xd94b46);
            }
            m.box(x,y,-1.15f-kick*.22f,1.52f,1.28f,1.18f,chest?0x98263a:0xd05557);
            m.box(x,y+.21f,-1.88f,1.31f,.46f,.46f,chest?BONE:0x8f192d);
            if (k!=0) {
                m.box(x+.96f*k,y+.31f*side*k,-2.04f,.78f,.77f,.17f,DARK);
                m.box(x+1.51f*k,y+.58f*side*k,-2.05f,.65f,.42f,.19f,RED);
                m.box(x+.45f*k,y+1.28f,-2.08f,.32f,.74f,.17f,0x78192c);
            }
        }
    }

    private void chamber(CombatWounds.Mesh m,boolean chest,boolean back,float kick,float beat) {
        float top=chest?.66f:6.47f,end=chest?6.47f:11.74f;
        float y=(top+end)*.5f,h=end-top;
        m.box(0,y,-.29f,6.26f,h,.49f,DARK);
        // Exposed inner walls, alternating muscle fibres and a dark torn skin edge.
        for (int s:new int[]{-1,1}) {
            m.box(3.01f*s,y,-1.07f,.54f,h-1.04f,1.96f,RED);
            m.box(2.54f*s,y,-.96f,.62f,h-.14f,1.69f,0x771428);
            for(int j=0;j<4;j++) {
                float yy=top+1.13f+j*(h-2.35f)/3;
                m.box((2.96f+.18f*(j%2))*s,yy,-2.08f,.54f,1.18f,.32f,
                        (j+s+2)%3==0?0xd44543:0x630f20);
            }
            m.box(0,s<0?top+.1f:end-.1f,-1,5.14f,.39f,2.08f,s<0?0x9a2730:0x661322);
            float edge=y+(chest?.7f:-.6f)*s;
            m.box(3.42f*s,edge,-2.04f,.62f,1.09f,.18f,0x801522);
            m.box(3.72f*s,edge+.63f,-2.03f,.35f,.57f,.16f,DARK);
            m.box(2.57f*s,top+.4f,-2.1f,.62f,.52f,.32f,0xce4b42);
        }
        if (chest) {
            // Two unequal lung lobes behind the broken ribs and a beating heart.
            for(int s:new int[]{-1,1}) {
                m.box(s*1.42f,3.51f,-1.04f,2.09f,4.28f,1.3f,s<0?0x8d2034:0xb43446);
                m.box(s*1.76f,4.95f,-1.29f,1.66f,1.59f,1.15f,0x75152e);
                m.box(s*1.3f,2.37f,-1.7f,.54f,1.78f,.28f,0xd85b5f);
                for(int i=0;i<3;i++) {
                    float row=1.87f+i*1.46f+(s<0?.16f:0);
                    float span=1.94f-i*.28f;
                    m.box(s*(2.93f-span*.5f),row,-2.04f,span,.46f,.56f,s<0?BONE:0xe7b687);
                    m.box(s*(3.04f-span),row+.16f,-2.21f,.43f,.46f,.52f,0xffe0b6);
                }
            }
            if (!back) {
                float z=-1.92f-kick*.37f-beat*.10f;
                m.box(.17f,2.8f,z+.26f,.62f,1.65f,.7f,0x690d22);
                m.box(.47f,3.94f,z,1.71f+beat*.17f,1.66f+beat*.15f,1.39f,0xb4122d);
                m.box(.7f,4.93f,z,.97f,1.02f,1.09f,0x881428);
                m.box(.84f,3.06f,z-.04f,.65f,.55f,.91f,0xcb203b);
                m.box(.53f,4.49f,z-.7f,.24f,.69f,.17f,0x890a25);
                m.box(-.24f,3.11f,z-.35f,.5f,.49f,.64f,0x750c24);
                m.box(.23f,3.63f,z-.74f,.57f,.49f,.23f,0xef5454);
            }
        } else {
            // Liver and stomach over a continuous zig-zag of intestinal loops.
            m.box(-.96f,7.32f,-1.29f,3.49f,1.48f,1.69f,0x641330);
            m.box(1.66f,7.56f,-1.22f,1.89f,1.6f,1.62f,0xd37962);
            for (int i=0;i<4;i++) {
                int s=i%2==0?-1:1;
                float yy=8.45f+i*.82f+kick*.13f;
                float z=-1.57f-.18f*i-.47f*kick;
                float w=3.89f-.15f*i;
                m.box(.12f*s,yy,z,w,.78f,1.24f,i%2==0?0xc64351:0x9d2439);
                m.box(.41f*s,yy-.18f,z-.63f,1.98f,.18f,.12f,i%2==0?0xf38878:0xe45e66);
                if (i<3) m.box(s*(w*.5f+.11f),yy+.38f,z-.09f,.64f,1.44f,1.03f,0xce5658);
            }
            m.box(-2.38f,8.43f,-2.11f,.49f,.63f,.35f,FAT);
        }
        if (back) for (int i=0;i<5;i++) {
            float yy=top+.63f+i*(h-1.2f)*.25f;
            m.box(0,yy,-2.26f,1.24f,.88f,.89f,0xce9c78);
            m.box(0,yy,-2.78f,.6f,.5f,.32f,BONE);
        }
    }
}
