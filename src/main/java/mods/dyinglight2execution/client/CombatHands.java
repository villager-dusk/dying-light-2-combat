package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.dyinglight2execution.Finisher;
import mods.dyinglight2execution.client.AttackAnimation.Grip;
import static mods.dyinglight2execution.client.AttackAnimation.idle;
import mods.dyinglight2execution.Melee;
import mods.dyinglight2execution.Melee.Action;
import mods.dyinglight2execution.Melee.Motion;
import mods.dyinglight2execution.Melee.Style;
import mods.dyinglight2execution.SpartanWeapon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraftforge.client.event.RenderHandEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Camera-space grip coordinates. +Y follows the shaft, -Z points into the scene. */
final class CombatHands {
    static float ease(float t) {
        t = Mth.clamp(t,0,1);
        return t*t*(3-2*t);
    }

    static void idleGrip(Matrix4f out, Style s, SpartanWeapon family, boolean solid) {
        idle(s).matrix(out, 1).scale(size(s));
        orient(out,s,family,solid,1);
    }

    // After fitWeapon the handle points up. Make +X the leading edge before turning
    // the wrist. The long axe has already been turned by the execution grip fitter.
    static void orient(Matrix4f shaft, Style s, SpartanWeapon family, boolean solid, int side) {
        if (s == Style.FIST) return;
        boolean negativeX = !solid && (s == Style.HATCHET || s == Style.BLADE || s == Style.DAGGER
                || family == SpartanWeapon.KATANA || family == SpartanWeapon.WARHAMMER);
        if (negativeX != (side < 0)) shaft.rotateY(Mth.PI);
    }

    private static float size(Style s) {
        return s.wide() ? .73f : s.longGrip() ? .69f : s == Style.FIST ? .64f : .75f;
    }

    private static Grip guard(Style s) {
        if (s == Style.FIST) return new Grip(.135f,.086f,-.415f,35,43,64,0);
        if (s.wide()) return new Grip(-.33f,.127f,-.70f,-82,20,62,1);
        if (s.longGrip()) return new Grip(.305f,.156f,-.68f,82,28,113,1);
        return new Grip(.24f,.108f,-.54f,83,16,116,0);
    }

    private static Grip sample(Style s, Motion m, float t, Grip entry) {
        Grip rest = idle(s);
        return switch (m.action()) {
            case READY -> rest;
            case GUARD -> rest.to(guard(s),ease(t/2.5f));
            case STAGGER -> rest.to(new Grip(.35f,-.46f,-.4f,-48,16,22,0),
                    Mth.sin(Mth.PI * Mth.clamp(t/m.duration(),0,1)));
            default -> AttackAnimation.strike(s,m,t,entry);
        };
    }

    static void draw(Minecraft mc, RenderHandEvent event, Style style, Motion m, float age, Grip entry) {
        var p = mc.player;
        var item = p.getMainHandItem();
        var family = SpartanWeapon.of(item);
        if (!(mc.getEntityRenderDispatcher().getRenderer(p) instanceof PlayerRenderer renderer)) return;
        var model = renderer.getModel();
        boolean fist = style == Style.FIST;
        int main = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        boolean jab = fist && m.combo()==1 && (m.action()==Action.LIGHT || m.action()==Action.CHARGE && age<2);
        int side = jab ? -main : main;
        var root = new Matrix4f(event.getPoseStack().last().pose());
        float breath = .006f * Mth.sin((p.tickCount + event.getPartialTick()) * .105f);
        root.translate(0,breath,0);
        Grip grip = sample(style,m,age,entry);
        var shaft = grip.matrix(new Matrix4f(),side);
        ImpactEffects.grip(root,shaft,m,event.getPartialTick());
        root.mul(shaft,shaft);
        Vector3f hand = shaft.getTranslation(new Vector3f());
        boolean pike = family == SpartanWeapon.PIKE;
        boolean support = (style.longGrip() || style.wide() || pike)
                && (p.getOffhandItem().isEmpty() || m != Motion.IDLE);
        float spread = style.wide() ? .306f : pike ? .265f : style==Style.SWORD ? .108f : .15f;
        float slide = style.wide() ? .184f : style==Style.SWORD ? .021f : .05f;
        Vector3f front = shaft.transformPosition(new Vector3f(0,spread-slide*grip.join(),0));
        float reach = AttackAnimation.reach(style,m,age);
        Vector3f free = root.transformPosition(new Vector3f(-side*(.251f-.085f*reach),
                -.239f+.179f*reach,-.51f-.202f*reach));
        if (fist) {
            Grip other = m.action()==Action.GUARD ? grip : idle(style);
            free = root.transformPosition(new Vector3f(-side*other.x(),other.y(),other.z()));
            free.lerp(root.transformPosition(new Vector3f(-side*.139f,-.048f,-.757f)),reach);
        } else if (pike) {
            free = front;
        } else if (!support) {
            Vector3f rear = shaft.transformPosition(new Vector3f(0,-.084f,0));
            if (family!=null) rear.lerp(front,.85f);
            free.lerp(rear,grip.join());
        } else free = hand;
        if (!p.isInvisible()) {
            arm(mc,event,model,side,support && !pike ? front : hand);
            if (p.getOffhandItem().isEmpty() || m != Motion.IDLE || support)
                arm(mc,event,model,-side,free);
        }
        if (item.isEmpty()) return;
        var baked = mc.getItemRenderer().getModel(item,mc.level,p,p.getId());
        var blade = new Matrix4f();
        boolean solid = Residue.solid(baked);
        KnifePreview.fitWeapon(blade,Finisher.forItem(item),family,solid);
        orient(shaft,style,family,solid,side);
        float scale = size(style);
        if (family == SpartanWeapon.KATANA) blade.scaleLocal(1,1.18f,1);
        renderWeapon(mc,event,shaft.scale(scale).mul(blade));
        if (fist && p.getOffhandItem().isEmpty()) {
            Grip other = m.action() == Action.GUARD ? grip : idle(style);
            Matrix4f glove = root.mul(other.matrix(new Matrix4f(),-side),new Matrix4f());
            renderWeapon(mc,event,glove.setTranslation(free).scale(scale).mul(blade));
        }
    }

    private static void renderWeapon(Minecraft mc, RenderHandEvent event, Matrix4f transform) {
        var p = mc.player;
        var item = p.getMainHandItem();
        PoseStack pose = new PoseStack();
        pose.mulPoseMatrix(transform);
        pose.last().normal().set(pose.last().pose()).invert().transpose();
        mc.getItemRenderer().renderStatic(p,item,ItemDisplayContext.NONE,false,pose,event.getMultiBufferSource(),
                mc.level,event.getPackedLight(),OverlayTexture.NO_OVERLAY,p.getId());
        if (Residue.marked(item)) Residue.weapon(mc.getItemRenderer().getModel(item,mc.level,p,p.getId()),
                pose,event.getMultiBufferSource(),event.getPackedLight());
    }

    private static void arm(Minecraft mc, RenderHandEvent event, PlayerModel<?> model, int side, Vector3f grip) {
        boolean right = side > 0;
        // Bring the elbow across with the wrist. A fixed shoulder-to-grip diagonal
        // would put the entire upper arm across the reticle on a left wind-up.
        float crossed = ease((-side*grip.x + .015f)/.38f);
        // While braking on the opposite shoulder the elbow remains on the striking
        // side. Let it descend with the wrist during the low return, never across the eye.
        float brace=crossed*ease((-.025f-grip.y)/.104f)*ease((grip.y+.373f)/.155f);
        float high = ease((grip.y+.12f)/.32f);
        float reach = ease((-grip.z-.48f)/.34f);
        Vector3f start = new Vector3f(side*(.344f-.186f*crossed-.045f*reach+.178f*brace),
                -.414f+.091f*high+.152f*brace,-.13f-.096f*crossed-.068f*reach-.071f*brace);
        Vector3f axis = new Vector3f(grip).sub(start);
        float length = Math.max(.001f,axis.length());
        var rotation = new Quaternionf().rotationTo(new Vector3f(0,1,0),axis.normalize());
        Matrix4f limb = new Matrix4f().translation(start).rotate(rotation).scale(.62f,length+.05f,.62f);
        KnifePreview.skinLimb(mc,limb,right ? model.rightArm : model.leftArm,right ? model.rightSleeve : model.leftSleeve,
                right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE,event.getPackedLight(),
                event.getMultiBufferSource());
    }
}
