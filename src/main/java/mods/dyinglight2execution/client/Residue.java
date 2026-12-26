package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import mods.dyinglight2execution.DyingLight2Execution;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Residue {
    private static final ResourceLocation ARMS = ResourceLocation.fromNamespaceAndPath(
            DyingLight2Execution.MOD_ID, "textures/effect/arms.png");
    private static final ResourceLocation INK = ResourceLocation.fromNamespaceAndPath(
            DyingLight2Execution.MOD_ID, "textures/effect/ink.png");
    private static final RandomSource CUBE=RandomSource.create(42);
    private static final List<Patch> marks = new ArrayList<>();
    private record Patch(Vector3f[] corners, Vector3f normal,int red) {}
    private static BakedModel cached;
    private static Item stained;
    private static int slot;
    private static float until;
    static boolean preview;
    static boolean bloody() { return preview || stained!=null && until>Blood.now; }
    static boolean marked(ItemStack stack) {
        return stained != null && bloody() && stack.is(stained)
                && Minecraft.getInstance().player.getInventory().selected == slot;
    }

    static void clear() {
        stained=null;
        cached=null;
        marks.clear();
    }

    static void tick(Minecraft mc) {
        if (stained != null && (Blood.now>=until || !mc.player.isAlive() || mc.player.isInWaterOrRain())) clear();
    }

    static void splatter(ItemStack stack) {
        float previous = marked(stack) ? until : 0;
        stain(stack);
        until = Math.max(previous,Blood.now+7);
    }

    static void stain(ItemStack stack) {
        stained=stack.getItem();
        slot=Minecraft.getInstance().player.getInventory().selected;
        until=Blood.now+24;
    }

    static boolean solid(BakedModel model) {
        var sprite=model.getParticleIcon().contents().name();
        return sprite.getNamespace().equals(DyingLight2Execution.MOD_ID) && sprite.getPath().startsWith("item/forged/");
    }

    static void arm(ModelPart part,PoseStack pose,MultiBufferSource buffers,int light) {
        if (!bloody()) return;
        pose.pushPose();
        PartPose old=part.storePose();
        boolean visible=part.visible;
        try {
            part.visible=true;
            part.loadPose(PartPose.ZERO);
            pose.translate(0,-.003,0);
            pose.scale(1.042f,1.012f,1.042f);
            part.render(pose,buffers.getBuffer(RenderType.entityTranslucent(ARMS)),light,
                    OverlayTexture.NO_OVERLAY,1,1,1,preview ? 1 : Mth.clamp((until-Blood.now)*.25f,0,1));
        } finally {
            part.visible=visible;
            part.loadPose(old);
            pose.popPose();
        }
    }

    public static void emptyHand(PoseStack pose,MultiBufferSource buffers,int light,boolean right) {
        Minecraft mc=Minecraft.getInstance();
        if (!bloody() || mc.player==null || !(mc.getEntityRenderDispatcher().getRenderer(mc.player)
                instanceof PlayerRenderer r)) return;
        var m=r.getModel();
        boolean sleeve=mc.player.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        arm(right ? sleeve ? m.rightSleeve : m.rightArm : sleeve ? m.leftSleeve : m.leftArm,pose,buffers,light);
    }

    // Called after vanilla swing/equip transforms, before its parent pose is popped.
    public static void equipped(ItemStack stack, ItemDisplayContext context, boolean left, PoseStack poses,
                                MultiBufferSource buffers,int light,BakedModel model) {
        if (stained==null || !bloody() || !context.firstPerson() || !stack.is(stained)) return;
        Minecraft mc=Minecraft.getInstance();
        if (mc.player==null || mc.player.getInventory().selected!=slot ||
                left!=(mc.player.getMainArm()==HumanoidArm.LEFT)) return;
        var item=new PoseStack();
        model.applyTransform(context,item,left);
        var local=item.last().pose();
        poses.pushPose();
        try {
            poses.mulPoseMatrix(local);
            poses.last().normal().set(poses.last().pose()).invert().transpose();
            weapon(model,poses,buffers,light);
        } finally { poses.popPose(); }
        if (mc.getEntityRenderDispatcher().getRenderer(mc.player) instanceof PlayerRenderer renderer) {
            var m=renderer.getModel();
            boolean fist=stained instanceof mods.dyinglight2execution.Arsenal.Weapon w
                    && w.kind==mods.dyinglight2execution.Arsenal.Kind.KNUCKLES;
            Vector3f palm=local.transformPosition(solid(model) ? new Vector3f(0,-.25f,0)
                    : fist ? new Vector3f(0,-.18f,0) : new Vector3f(-.28f,-.28f,0));
            Vector3f start=new Vector3f(left ? -.16f : .16f,-.41f,.34f);
            Vector3f line=palm.sub(start);
            Matrix4f arm=new Matrix4f(poses.last().pose()).translate(start)
                    .rotate(new Quaternionf().rotationTo(new Vector3f(0,1,0),line)).scale(.91f,line.length()+.035f,.91f);
            KnifePreview.skinLimb(mc,arm,left ? m.leftArm : m.rightArm,left ? m.leftSleeve : m.rightSleeve,
                    left ? PlayerModelPart.LEFT_SLEEVE : PlayerModelPart.RIGHT_SLEEVE,light,buffers);
        }
    }

    private static float value(int[] data,int vertex,int offset) {
        return Float.intBitsToFloat(data[vertex*(data.length/4)+offset]);
    }

    // Clip the coating to visible texels of the actual baked quads, including sprite cutouts.
    private static void bake(BakedModel model) {
        cached=model;
        marks.clear();
        var rng=new Random(7681);
        for(var quad:model.getQuads(null,null,CUBE)) {
            int[] data=quad.getVertices();
            if (data.length<32) continue;
            Vector3f[] v=new Vector3f[4];
            for (int i=0;i<4;i++) v[i]=new Vector3f(value(data,i,0)-.5f,value(data,i,1)-.5f,value(data,i,2)-.5f);
            Vector3f a=v[1].sub(v[0],new Vector3f()), b=v[3].sub(v[0],new Vector3f());
            Vector3f normal=a.cross(b,new Vector3f());
            if (normal.lengthSquared()<1e-10) continue;
            normal.normalize();
            int w=Math.max(1,Math.round(a.length()*18)), h=Math.max(1,Math.round(b.length()*18));
            if(w>64 || h>64) continue;
            var sprite=quad.getSprite();
            for (int i=0;i<w;i++) for(int j=0;j<h;j++) {
                float x=(i+.5f)/w,y=(j+.5f)/h;
                float height=v[0].y+x*a.y+y*b.y;
                float across=v[0].x+x*a.x+y*b.x;
                float flow=(float)(Math.sin(across*39+height*8)+.55*Math.sin(height*25+across*14));
                if(rng.nextFloat()>(height<-.08f?.09f:.47f+.28f*flow)) continue;
                if (!solid(model)) {
                    float u=value(data,0,4)*(1-x-y)+x*value(data,1,4)+y*value(data,3,4);
                    float t=value(data,0,5)*(1-x-y)+x*value(data,1,5)+y*value(data,3,5);
                    int sx=sprite.contents().width(),sy=sprite.contents().height();
                    int s=Mth.clamp((int)(sx*sprite.getUOffset(u)/16),0,sx-1);
                    int r=Mth.clamp((int)(sy*sprite.getVOffset(t)/16),0,sy-1);
                    if ((sprite.getPixelRGBA(0,s,r)>>>24)<100) continue;
                }
                Vector3f[] points=new Vector3f[4];
                for(int k=0;k<4;k++) points[k]=new Vector3f(v[0]).fma(.0013f,normal)
                        .fma((i+(k==1||k==2?1f:0))/w,a).fma((j+(k>=2?1f:0))/h,b);
                marks.add(new Patch(points,normal,78+rng.nextInt(85)));
            }
        }
    }

    static void weapon(BakedModel model, PoseStack pose, MultiBufferSource buffers,int light) {
        if (!bloody()) return;
        if(cached!=model) bake(model);
        VertexConsumer out=buffers.getBuffer(RenderType.entityTranslucent(INK));
        int alpha=preview ? 221 : (int)(221*Mth.clamp((until-Blood.now)*.25f,0,1));
        var transform=pose.last();
        for (Patch mark:marks) for (Vector3f p:mark.corners) {
            out.vertex(transform.pose(),p.x,p.y,p.z).color(mark.red,3,8,alpha).uv(.5f,.5f)
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(transform.normal(),mark.normal.x,mark.normal.y,mark.normal.z).endVertex();
        }
    }
}
