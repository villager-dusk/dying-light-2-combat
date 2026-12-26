package mods.dyinglight2execution;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Giant;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;

/** Server-authoritative families. Custom entities can opt in without a client renderer on the server. */
final class ExecutionTargets {
    private static final TagKey<EntityType<?>> HUMANOIDS = tag("humanoids");
    private static final TagKey<EntityType<?>> EXCLUDED = tag("no_execution");

    private static TagKey<EntityType<?>> tag(String name) {
        return TagKey.create(Registries.ENTITY_TYPE,
                ResourceLocation.fromNamespaceAndPath(DyingLight2Execution.MOD_ID, name));
    }

    static boolean allowed(Player user, LivingEntity target) {
        if (target == user || target.level() != user.level() || !target.isAlive() || target.isRemoved()
                || !target.isAttackable() || target.isPassenger() || target.isVehicle() || target.isSleeping()
                || target.isSpectator() || target.isInvulnerable() || target.getType().is(EXCLUDED)
                || target.isInvulnerableTo(user.damageSources().playerAttack(user))) return false;
        if (target instanceof Player other) {
            // ServerPlayer.canHarmPlayer also enforces the server's current PvP setting.
            return !other.isCreative() && !other.getAbilities().invulnerable
                    && (!user.level().isClientSide || ExecutionSync.clientPvp)
                    && user.canHarmPlayer(other) && other.canHarmPlayer(user);
        }
        return target instanceof Zombie || target instanceof AbstractSkeleton || target instanceof Giant
                || target instanceof AbstractPiglin || target instanceof EnderMan || target instanceof AbstractVillager
                || target instanceof AbstractIllager || target instanceof Witch || target instanceof IronGolem
                || target instanceof SnowGolem || target instanceof Warden || target instanceof Allay
                || target instanceof Vex || target.getType().is(HUMANOIDS);
    }
}
