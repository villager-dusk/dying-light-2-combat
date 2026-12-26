package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** The rigid upper and lower boxes share an elbow or knee. Local Y points
 * down in a vanilla ModelPart, so the two hinges bend in opposite directions. */
final class ArticulatedLimb {
    final RigidScene.Piece upper,lower;
    final Vec3 center;
    private final Vec3 hinge;
    private BodyMesh.Section[] skin;

    static Vec3 hinge(int part) {
        return new Vec3(part==2?-.0625:part==3?.0625:0,part<4?.25:.375,0);
    }

    ArticulatedLimb(RigidScene scene,RigidScene.Piece upper,int part,float scale,double mass) {
        this.upper=upper;
        hinge=hinge(part);
        double r=.1875*scale;
        center=hinge.scale(scale).add(0,-r,0);
        Vec3 offset=new Vec3(0,r,0);
        Vec3 delta=RigidScene.rotate(upper.turn,offset.scale(2));
        lower=scene.new Piece(upper.pos.add(delta),upper.turn,upper.half,mass,upper.velocity(delta),upper.w,null);
        lower.join(upper,offset,offset.reverse(),new Vec3(part<4?-2.38:0,0,0),
                new Vec3(part<4?0:2.29,0,0));
    }

    RigidScene.Piece nearest(Vec3 point) {
        return lower.pos.distanceToSqr(point)<upper.pos.distanceToSqr(point)?lower:upper;
    }

    void draw(LivingEntity mob,ModelPart part,PoseStack stack,MultiBufferSource buffers,int light) {
        if (skin==null) {
            var texture=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(mob).getTextureLocation(mob);
            skin=BodyMesh.torso(mob,part,texture).bend(hinge.y);
        }
        stack.pushPose();
        part.translateAndRotate(stack);
        skin[0].draw(stack,buffers,light,OverlayTexture.NO_OVERLAY,true);
        stack.translate(hinge.x,hinge.y,hinge.z);
        stack.mulPose(upper.orientation().conjugate().mul(lower.orientation()));
        stack.translate(-hinge.x,-hinge.y,-hinge.z);
        skin[1].draw(stack,buffers,light,OverlayTexture.NO_OVERLAY,true);
        stack.popPose();
    }
}
