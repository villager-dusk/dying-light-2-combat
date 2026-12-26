package mods.dyinglight2execution;

import java.util.Comparator;
import mods.dyinglight2execution.Melee.Action;
import mods.dyinglight2execution.Melee.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;

final class MeleeHit {
    // Scope the Forge veto hook to exactly the pair being checked, never the ensuing damage callbacks.
    private static ServerPlayer checkingPlayer;
    private static Entity checkingTarget;

    static boolean checking(ServerPlayer player, Entity target) {
        return checkingPlayer == player && checkingTarget == target;
    }

    private static boolean permitted(ServerPlayer p, Entity target) {
        checkingPlayer = p;
        checkingTarget = target;
        try {
            return ForgeHooks.onPlayerAttackTarget(p, target) && !target.skipAttackInteraction(p);
        } finally {
            checkingPlayer = null;
            checkingTarget = null;
        }
    }

    private static boolean valid(ServerPlayer p, LivingEntity target) {
        if (target == p || !target.isAlive() || !target.isAttackable()
                || target.isSpectator() || target.isInvulnerable() || p.isAlliedTo(target) || target.isAlliedTo(p)
                || p.getRootVehicle() == target.getRootVehicle() || SwordExecution.busy(target)
                || target.isInvulnerableTo(p.damageSources().playerAttack(p))) return false;
        return !(target instanceof Player other) || !other.isCreative() && p.canHarmPlayer(other)
                && other.canHarmPlayer(p);
    }

    private static boolean inside(ServerPlayer p, Entity target, Vec3 axis, double reach, double cosine,
                                  boolean spin) {
        Vec3 eye = p.getEyePosition();
        var box = target.getBoundingBox();
        Vec3 centre = box.getCenter();
        double along = Mth.clamp(centre.subtract(eye).dot(axis), 0, reach);
        Vec3 projected = eye.add(axis.scale(along));
        // The closest point near the aim line handles small mobs and the sides of very large ones.
        Vec3 point = new Vec3(Mth.clamp(projected.x, box.minX, box.maxX),
                Mth.clamp(projected.y, box.minY, box.maxY), Mth.clamp(projected.z, box.minZ, box.maxZ));
        Vec3 delta = point.subtract(eye);
        if (delta.lengthSqr() > reach * reach || (spin && Math.abs(delta.y) > 1.55)) return false;
        Vec3 direction = spin ? delta.multiply(1, 0, 1) : delta;
        if (direction.lengthSqr() > 1e-6 && direction.normalize().dot(axis) < cosine) return false;
        return p.level().clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
    }

    static void resolve(ServerPlayer p, MeleeCombat.Fight fight, int offset) {
        var motion = fight.motion;
        Style style = fight.style;
        boolean spin = motion.action() == Action.SPIN;
        boolean power = motion.action() == Action.POWER;
        int limit = spin ? 12 : style.targets;
        if (fight.landed >= limit) return;
        double reach = Mth.clamp(p.getEntityReach(), 0, 8);
        if (reach <= 0) return;
        Vec3 axis = spin ? Vec3.directionFromRotation(0,
                fight.yaw - motion.turnDegrees(motion.contact() + offset, p.getMainArm()))
                : p.getLookAngle();
        double degrees = spin ? 22 + 180.0 / motion.sweep() : style.angle * (power ? .78 : 1);
        double cosine = Math.cos(Math.toRadians(degrees));
        Vec3 eye = p.getEyePosition();
        // Forge adds multipart hit boxes to this query. Strike the real part, but
        // evaluate PvP and team rules and count the swing once per living parent.
        var nearby=p.level().getEntities(p,p.getBoundingBox().inflate(reach),box -> {
            var target=MeleeCombat.livingTarget(box);
            return target!=null && box.isPickable() && !fight.struck.contains(target.getId())
                    && valid(p,target) && inside(p,box,axis,reach,cosine,spin);
        });
        // Prioritise what the crosshair actually intersects, then nearer bodies.
        nearby.sort(Comparator.comparingDouble(target -> {
            var box = target.getBoundingBox();
            return box.distanceToSqr(eye) + (box.clip(eye, eye.add(axis.scale(reach))).isPresent() ? 0 : 100);
        }));
        for (var box : nearby) {
            var target=MeleeCombat.livingTarget(box);
            if (target==null || box.isRemoved()) continue;
            if (fight.motion != motion || !fight.equipped(p) || fight.landed >= limit) break;
            if (target.level() != p.level() || !target.isAlive() || target.isRemoved()) continue;
            if (target instanceof ArmorStand && (spin || target.getBoundingBox().clip(eye, eye.add(axis.scale(reach))).isEmpty()))
                continue;
            boolean first = fight.landed == 0;
            if (!fight.struck.add(target.getId()) || !permitted(p, box) || !fight.equipped(p)) continue;
            float base = (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE);
            float enchant = EnchantmentHelper.getDamageBonus(fight.weapon, target.getMobType());
            float scale = spin ? 1.22f : power ? 1.70f : motion.combo() == 2 ? 1.22f : 1f;
            if (!first && !spin) scale *= .62f + .38f * EnchantmentHelper.getSweepingDamageRatio(p);
            float damage = (base + enchant) * scale;
            float before = target.getHealth();
            if (damage<=0) continue;
            boolean hurt=box.hurt(p.damageSources().playerAttack(p),damage);
            if (!hurt && !(target instanceof ArmorStand && target.isRemoved())) continue;
            fight.landed++;
            Impact hit = Impact.hit(p, target, box.getBoundingBox(), fight, axis, first, before-target.getHealth());
            ExecutionSync.impact(p, hit);
            p.setLastHurtMob(target);
            int fire = EnchantmentHelper.getFireAspect(p);
            if (fire > 0) target.setSecondsOnFire(4 * fire);
            double push = style.impulse + .25 * p.getAttributeValue(Attributes.ATTACK_KNOCKBACK)
                    + .38 * EnchantmentHelper.getKnockbackBonus(p) + (power ? .5 : spin ? .3 : 0);
            Vec3 away = target.position().subtract(p.position()).multiply(1, 0, 1).normalize()
                    .scale(.68).add(hit.impulse().scale(.4));
            if (hit.injury()!=Impact.Injury.NONE) {
                if (style.point() && !spin) push *= .65;
                if (power && (style.blunt() || style==Style.MAUL)) push *= 1.23;
                if (hit.zone().leg()) push *= .76;
            }
            target.knockback(push, -away.x, -away.z);
            EnchantmentHelper.doPostHurtEffects(target, p);
            EnchantmentHelper.doPostDamageEffects(p, target);
            if (!p.isCreative() && !fight.weapon.isEmpty()) {
                if (SpartanWeapon.ranged(fight.weapon)) {
                    fight.weapon.hurtAndBreak(1, p, user -> user.broadcastBreakEvent(net.minecraft.world.InteractionHand.MAIN_HAND));
                } else fight.weapon.hurtEnemy(target, p);
            }
            p.awardStat(Stats.DAMAGE_DEALT, Math.max(0, Math.round((before - target.getHealth()) * 10)));
            p.causeFoodExhaustion(.1f);
        }
        // A corpse is a temporary visual object. Only a server-confirmed empty swing can
        // strike one. No second damage path, drops, enchantments or durability callback.
        if (offset==0 && fight.landed==0 && fight.equipped(p)) {
            Vec3 end=eye.add(axis.scale(reach));
            Vec3 stop=p.level().clip(new ClipContext(eye,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p))
                    .getLocation();
            ExecutionSync.trace(p,new ExecutionSync.Trace(p.getId(),fight.slot,motion.start(),style,
                    motion.action(),motion.combo(),Impact.side(p,motion,style),eye,stop));
        }
    }
}
