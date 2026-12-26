package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Giant;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Binds six motion tracks to an existing renderer for exactly one draw. */
final class VictimRig {
    private record Saved(ModelPart part, PartPose pose, boolean visible, float sx, float sy, float sz) {
        Saved(ModelPart part) {
            this(part, part.storePose(), part.visible, part.xScale, part.yScale, part.zScale);
        }

        void restore() {
            part.loadPose(pose);
            part.visible = visible;
            part.xScale = sx;
            part.yScale = sy;
            part.zScale = sz;
        }
    }

    private final EntityModel<?> model;
    private final boolean young;
    private final List<Saved> saved = new ArrayList<>();
    // Head, torso, right/left arm, right/left leg. A folded pair is one real mesh.
    final ModelPart[] parts = new ModelPart[6];
    private ModelPart folded, lower;
    private boolean nestedArms, nestedHead;

    static float scale(LivingEntity target) {
        if (target instanceof Giant) return 6;
        if (target instanceof WitherSkeleton) return 1.2f;
        if (target instanceof Husk) return target.isBaby() ? .53125f : 1.0625f;
        float adult = target instanceof Player || target instanceof AbstractVillager
                || target instanceof AbstractIllager || target instanceof Witch ? .9375f : 1;
        return target.isBaby() ? adult * .5f : adult;
    }

    static float lift(LivingEntity target) {
        if (target instanceof EnderMan) return 17 / 16f;
        if (target instanceof IronGolem) return 7 / 16f;
        if (target instanceof Warden) return 10 / 16f;
        if (target instanceof Vex || target instanceof Allay) return -16 / 16f;
        return 0;
    }

    // AgeableListModel normally transforms head and limbs in separate spaces.
    // Apply a uniform child scale instead. VillagerRenderer already applies it.
    static float childScale(LivingEntity target) {
        return target.isBaby() && !(target instanceof AbstractVillager) ? .5f : 1;
    }

    private ModelPart save(ModelPart part) {
        if (part != null) saved.add(new Saved(part));
        return part;
    }

    private static ModelPart child(ModelPart parent, String name) {
        return parent != null && parent.hasChild(name) ? parent.getChild(name) : null;
    }

    VictimRig(EntityModel<?> model) {
        this.model = model;
        young = model.young;
        if (model instanceof HumanoidModel<?> h) {
            parts[0] = save(h.head);
            parts[1] = save(h.body);
            parts[2] = save(h.rightArm);
            parts[3] = save(h.leftArm);
            parts[4] = save(h.rightLeg);
            parts[5] = save(h.leftLeg);
            save(h.hat);
            if (h instanceof PlayerModel<?> p) {
                save(p.jacket);
                save(p.rightSleeve);
                save(p.leftSleeve);
                save(p.rightPants);
                save(p.leftPants);
            }
            model.young = false;
        } else if (model instanceof HierarchicalModel<?> tree) {
            ModelPart root = tree.root();
            ModelPart bone = child(root, "bone");
            ModelPart base = bone == null ? root : bone;
            ModelPart body = child(base, "body");
            if (body == null) body = child(base, "upper_body");
            if (body == null) return;
            nestedHead = !base.hasChild("head");
            nestedArms = !base.hasChild("right_arm") && body.hasChild("right_arm");
            parts[0] = save(child(nestedHead ? body : base, "head"));
            parts[1] = save(body);
            parts[2] = save(child(nestedArms ? body : base, "right_arm"));
            parts[3] = save(child(nestedArms ? body : base, "left_arm"));
            parts[4] = save(child(base, "right_leg"));
            parts[5] = save(child(base, "left_leg"));
            folded = save(child(base, "arms"));
            lower = save(child(base, "lower_body"));
            save(root).loadPose(PartPose.ZERO);
            if (bone != null) save(bone).loadPose(PartPose.ZERO);
        }
    }

    private static Quaternionf rotation(ModelPart p) {
        return new Quaternionf().rotationZYX(p.zRot, p.yRot, p.xRot);
    }

    private static void move(ModelPart p, ModelPart basis, float x, float y, float z) {
        Vector3f delta = rotation(basis).transform(new Vector3f(x,y,z));
        p.setPos(p.x+delta.x, p.y+delta.y, p.z+delta.z);
    }

    // Nested parts are drawn in their parent's space. Preserve the animated world pose.
    private static void local(ModelPart p, ModelPart parent) {
        Quaternionf inverse = rotation(parent).conjugate();
        Vector3f v = inverse.transform(new Vector3f(p.x-parent.x, p.y-parent.y, p.z-parent.z));
        p.setPos(v.x, v.y, v.z);
        inverse.mul(rotation(p)).getEulerAnglesZYX(v);
        p.setRotation(v.x, v.y, v.z);
    }

    void finish(LivingEntity actor) {
        ModelPart head = parts[0], body = parts[1];
        if (model instanceof HumanoidModel<?> h) {
            h.hat.copyFrom(head);
            if (h instanceof PlayerModel<?> p) {
                p.jacket.copyFrom(body);
                p.rightSleeve.copyFrom(parts[2]);
                p.leftSleeve.copyFrom(parts[3]);
                p.rightPants.copyFrom(parts[4]);
                p.leftPants.copyFrom(parts[5]);
            }
            return;
        }
        if (body == null) return;
        if (folded != null) {
            if (parts[2] != null && parts[3] != null) {
                folded.visible = false;
                parts[2].visible = parts[3].visible = true;
            } else {
                folded.copyFrom(body);
                move(folded, body, 0, 3, -1);
                folded.xRot -= .75f;
            }
        }
        if (lower != null) {
            lower.copyFrom(body);
            move(lower, body, 0, 23, 0);
            move(body, body, 0, 11, 0);
        }
        for (int i=2; i<=3; i++) {
            ModelPart arm = parts[i];
            if (arm == null) continue;
            int side = i == 2 ? -1 : 1;
            if (actor instanceof IronGolem) {
                // Iron golem arms pivot at the sternum rather than at the shoulder.
                move(arm, body, 6*side, -2, 0);
                move(arm, arm, -11*side, 0, 0);
            } else if (actor instanceof Warden) {
                move(arm, body, 8*side, -2, 1);
            } else if (actor instanceof Vex || actor instanceof Allay) {
                move(arm, body, -3.25f*side, -1.5f, 0);
            } else if (lower != null) {
                arm.zRot += side * 1.5707964f;
            }
        }
        if (actor instanceof Warden) move(body, body, 0, 13, 0);
        if (nestedHead && head != null) local(head, body);
        if (nestedArms) {
            if (parts[2] != null) local(parts[2], body);
            if (parts[3] != null) local(parts[3], body);
        }
    }

    boolean nested(int index) {
        return index == 0 ? nestedHead : index >= 2 && nestedArms;
    }

    void restore() {
        model.young = young;
        for (Saved part : saved) part.restore();
    }
}
