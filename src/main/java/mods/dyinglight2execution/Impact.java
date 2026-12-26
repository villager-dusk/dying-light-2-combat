package mods.dyinglight2execution;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.phys.Vec3;

/** One confirmed contact. The point and unit impulse are world-space, including mirrored swings. */
public record Impact(int source, int target, int slot, long swing, Melee.Style style, Melee.Action action,
                     int combo, int side, Surface surface, Vec3 point, Vec3 impulse, float height,
                     boolean lethal, boolean primary, Zone zone, Injury injury) {
    // Indices agree with the six vanilla humanoid pivots used by the client rig.
    public enum Zone {
        HEAD(0), CHEST(1), ABDOMEN(1), RIGHT_ARM(2), LEFT_ARM(3), RIGHT_LEG(4), LEFT_LEG(5);
        public final int part;
        Zone(int part) { this.part = part; }
        public boolean arm() { return part==2 || part==3; }
        public boolean leg() { return part>=4; }
    }
    public enum Injury { NONE, BRUISE, CUT, SEVER, OPEN, SPLIT, CRUSH }

    public boolean piercing() {
        return style.point() && action!=Melee.Action.SPIN && (combo!=1 || style==Melee.Style.THRUST);
    }

    public boolean bluntImpact() {
        return style.blunt() || style==Melee.Style.FIST || style==Melee.Style.MAUL || style==Melee.Style.STAFF;
    }

    public boolean chopping() {
        return style==Melee.Style.HATCHET || style==Melee.Style.POLEAXE || style==Melee.Style.GREATAXE;
    }

    private static Zone locate(LivingEntity victim, Vec3 point, float height) {
        Vec3 f = Vec3.directionFromRotation(0,victim.yBodyRot);
        double lateral = point.subtract(victim.position()).dot(new Vec3(-f.z,0,f.x))
                / Math.max(.01,victim.getBbWidth());
        if (height>=.757f) return Zone.HEAD;
        if (height<.385f) return lateral>=0 ? Zone.RIGHT_LEG : Zone.LEFT_LEG;
        if (Math.abs(lateral)>.315 && height>.425f) return lateral>0 ? Zone.RIGHT_ARM : Zone.LEFT_ARM;
        return height<.566f ? Zone.ABDOMEN : Zone.CHEST;
    }

    private static Injury injury(LivingEntity z, Melee.Style s, Melee.Motion m, Zone zone, float dealt) {
        if (z.isInvisible() || z.isSpectator() || dealt<=0 && z.isAlive()) return Injury.NONE;
        boolean heavy = m.action()!=Melee.Action.LIGHT || m.combo()==2;
        boolean edge = switch (s) {
            case HATCHET, BLADE, SWORD, POLEAXE, GREATAXE -> true;
            default -> false;
        };
        boolean dead = !z.isAlive();
        // Limb loss is cosmetic. Head removal requires a confirmed death.
        if (zone.arm() || zone.leg()) {
            if (dead || edge || s.point() || heavy && z.getHealth()<=z.getMaxHealth()*.5f)
                return Injury.SEVER;
        }
        if (dead && zone==Zone.HEAD && (edge || s.point())) return Injury.SEVER;
        if (dead && zone==Zone.ABDOMEN && edge && heavy && (s.wide() || s.longGrip())) return Injury.SPLIT;
        if (dead && zone.part==1 && (edge || s.point() || heavy && s==Melee.Style.MAUL)) return Injury.OPEN;
        if (dead && zone==Zone.HEAD && (s==Melee.Style.MAUL || s==Melee.Style.HAMMER || s==Melee.Style.MACE))
            return Injury.CRUSH;
        return edge || s.point() ? Injury.CUT : Injury.BRUISE;
    }

    public enum Surface {
        FLESH, BONE, METAL, STONE, WOOD, AIR, BLOCK, PARRY, BREAK;
        public boolean guard() { return this == BLOCK || this == PARRY || this == BREAK; }
    }

    public static Surface material(LivingEntity target) {
        if (target instanceof ArmorStand) return Surface.WOOD;
        if (target instanceof IronGolem) return Surface.METAL;
        if (target instanceof AbstractSkeleton || target.getType() == net.minecraft.world.entity.EntityType.SKELETON_HORSE)
            return Surface.BONE;
        if (target instanceof Slime || target instanceof Blaze || target instanceof net.minecraft.world.entity.monster.Shulker) return Surface.STONE;
        return Surface.FLESH;
    }

    static int side(ServerPlayer p, Melee.Motion motion, Melee.Style style) {
        boolean reverse = motion.combo() == 1 || motion.action() == Melee.Action.POWER
                && (style.longGrip() || style.blunt());
        return (p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1) * (reverse ? -1 : 1);
    }

    static Impact hit(ServerPlayer p, LivingEntity target, net.minecraft.world.phys.AABB struck,
                      MeleeCombat.Fight fight, Vec3 axis, boolean first, float dealt) {
        var motion = fight.motion;
        var style = fight.style;
        int side = side(p, motion, style);
        boolean spin = motion.action() == Melee.Action.SPIN;
        boolean power = motion.action() == Melee.Action.POWER;
        boolean direct = !spin && (style == Melee.Style.FIST || style.point()
                && (motion.combo() != 1 || style == Melee.Style.THRUST));
        Vec3 forward = new Vec3(axis.x,0,axis.z).normalize();
        if (forward.lengthSqr() < .1) forward = Vec3.directionFromRotation(0,p.getYRot());
        Vec3 lateral = new Vec3(forward.z,0,-forward.x).scale(side);
        double slice = direct ? .08 : spin ? .97 : power ? .50 : .78;
        double downward = spin || direct ? .03 : power ? .8 : motion.combo()==2 ? .53 : .16;
        Vec3 force = forward.scale(direct ? 1 : .57).add(lateral.scale(slice)).add(0,-downward,0).normalize();
        Vec3 eye = p.getEyePosition();
        var box = target.getBoundingBox();
        Vec3 center = struck.getCenter();
        Vec3 contact = struck.clip(eye,eye.add(axis.scale(12))).orElseGet(() ->
                struck.clip(eye,center).orElse(center));
        float height = (float)Math.max(0,Math.min(1,(contact.y-box.minY)/Math.max(.01,box.getYsize())));
        Zone zone = locate(target,contact,height);
        return new Impact(p.getId(),target.getId(),fight.slot,motion.start(),style,motion.action(),motion.combo(),
                side,material(target),contact,force,height,!target.isAlive(),first,zone,injury(target,style,motion,zone,dealt));
    }

    static void swing(ServerPlayer p, MeleeCombat.Fight fight) {
        var m = fight.motion;
        ExecutionSync.impact(p,new Impact(p.getId(),-1,fight.slot,m.start(),fight.style,m.action(),m.combo(),
                side(p,m,fight.style),Surface.AIR,p.getEyePosition(),p.getLookAngle(),0,false,true,Zone.CHEST,Injury.NONE));
    }

    static void guard(ServerPlayer defender, LivingEntity attacker, MeleeCombat.Fight fight, Surface type) {
        Vec3 dir = attacker.position().subtract(defender.position()).normalize();
        Vec3 point = defender.getEyePosition().add(dir.scale(.55)).add(0,-.19,0);
        ExecutionSync.impact(defender,new Impact(defender.getId(),attacker.getId(),fight.slot,fight.motion.start(),
                fight.style,Melee.Action.GUARD,0,defender.getMainArm()==HumanoidArm.RIGHT ? 1 : -1,
                type,point,dir,.75f,false,true,Zone.CHEST,Injury.NONE));
    }

    void encode(FriendlyByteBuf b) {
        b.writeVarInt(source).writeVarInt(target).writeByte(slot).writeLong(swing);
        b.writeEnum(style).writeEnum(action).writeByte(combo).writeByte(side);
        b.writeEnum(surface);
        b.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
        b.writeFloat((float)impulse.x).writeFloat((float)impulse.y).writeFloat((float)impulse.z);
        b.writeFloat(height).writeBoolean(lethal).writeBoolean(primary);
        b.writeEnum(zone).writeEnum(injury);
    }

    static Impact decode(FriendlyByteBuf b) {
        return new Impact(b.readVarInt(),b.readVarInt(),b.readUnsignedByte(),b.readLong(),
                b.readEnum(Melee.Style.class),b.readEnum(Melee.Action.class),b.readUnsignedByte(),b.readByte(),
                b.readEnum(Surface.class),new Vec3(b.readDouble(),b.readDouble(),b.readDouble()),
                new Vec3(b.readFloat(),b.readFloat(),b.readFloat()),b.readFloat(),b.readBoolean(),b.readBoolean(),b.readEnum(Zone.class),b.readEnum(Injury.class));
    }
}
