package mods.dyinglight2execution;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = DyingLight2Execution.MOD_ID)
public final class SwordExecution {
    public static final int IMPACT = 61;
    public static final int DURATION = 100;
    private static final Map<UUID, Take> ACTIVE = new HashMap<>();
    private static final Map<UUID, Take> HELD = new HashMap<>();
    private static boolean pvp;

    public static boolean sword(ItemStack stack) {
        return Finisher.forItem(stack) != null;
    }

    public static boolean candidate(Player player, Entity target) {
        return player.isAlive() && !player.isSpectator() && !player.isShiftKeyDown()
                && !player.isPassenger() && !player.isSleeping() && !player.isUsingItem()
                && sword(player.getMainHandItem()) && Arsenal.hasFreeHands(player)
                && target instanceof LivingEntity living && ExecutionTargets.allowed(player, living);
    }

    public static boolean inReach(Player player, LivingEntity target) {
        return player.distanceToSqr(target) <= 9 && Math.abs(player.getY() - target.getY()) <= .8
                && player.hasLineOfSight(target);
    }

    public static boolean weakened(LivingEntity target) {
        return target.getHealth() <= target.getMaxHealth() * .40f;
    }

    @SubscribeEvent
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        Player user = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || !candidate(user, event.getTarget())) return;
        LivingEntity target = (LivingEntity) event.getTarget();
        // Preserve trading, curing and weapon use unless this really is a finisher.
        if (!weakened(target) || !inReach(user, target)
                || user.getCooldowns().isOnCooldown(user.getMainHandItem().getItem())) return;
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
        if (!(user instanceof ServerPlayer player) || busy(user) || busy(target)) return;
        MeleeCombat.interrupt(player);
        if (target instanceof ServerPlayer defender) MeleeCombat.interrupt(defender);
        player.displayClientMessage(Component.empty(), true);
        Take take = new Take(player, target);
        ACTIVE.put(player.getUUID(), take);
        HELD.put(target.getUUID(), take);
        if (target instanceof Mob mob) mob.getNavigation().stop();
        target.setDeltaMovement(Vec3.ZERO);
        if (target instanceof ServerPlayer other) {
            take.lockTarget(other);
            ExecutionSync.hold(other, true);
        }
        // Discard movement sent while the interaction was in flight. A single vanilla
        // correction also clears client velocity without resetting the player's look.
        take.lockPosition();
        ExecutionSync.send(player, target, take.yaw, true);
    }

    static boolean busy(LivingEntity entity) {
        return ACTIVE.containsKey(entity.getUUID()) || HELD.containsKey(entity.getUUID());
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) ExecutionSync.rules(p);
    }

    @SubscribeEvent
    public static void suppressUse(PlayerInteractEvent event) {
        if (event.isCancelable() && event.getEntity() instanceof ServerPlayer p && HELD.containsKey(p.getUUID()))
            event.setCanceled(true);
    }

    public static void stopMotion(Player player) {
        player.setDeltaMovement(Vec3.ZERO);
        if (player.isSprinting()) player.setSprinting(false);
    }

    @SubscribeEvent
    public static void knockback(LivingKnockBackEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && busy(p)) event.setCanceled(true);
    }

    // Skip AI only while this exact target is held. No persistent NoAI or invulnerability bits.
    @SubscribeEvent
    public static void hold(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof Mob z) || z.level().isClientSide || !z.isAlive()) return;
        Take take = HELD.get(z.getUUID());
        if (take != null && take.target == z) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void attack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && busy(p)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (pvp != event.getServer().isPvpAllowed()) {
            pvp = event.getServer().isPvpAllowed();
            event.getServer().getPlayerList().getPlayers().forEach(ExecutionSync::rules);
        }
        for (Iterator<Take> it = ACTIVE.values().iterator(); it.hasNext();) {
            Take take = it.next();
            if (!take.advance()) {
                it.remove();
                take.release();
                if (!take.player.hasDisconnected()) ExecutionSync.send(take.player, take.target, take.yaw, false);
            }
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Take take = ACTIVE.remove(p.getUUID());
            if (take != null) take.release();
            Take held = HELD.remove(p.getUUID());
            if (held != null && ACTIVE.remove(held.player.getUUID(), held) && !held.player.hasDisconnected())
                ExecutionSync.send(held.player, p, held.yaw, false);
        }
    }

    @SubscribeEvent
    public static void clear(ServerStoppedEvent event) {
        ACTIVE.clear();
        HELD.clear();
    }

    private static final class Take {
        final ServerPlayer player;
        final LivingEntity target;
        final ItemStack weapon;
        final Finisher move;
        final Vec3 origin;
        final Vec3 anchor;
        final float yaw;
        int tick;

        Take(ServerPlayer player, LivingEntity target) {
            this.player = player;
            this.target = target;
            weapon = player.getMainHandItem();
            move = Finisher.forItem(weapon);
            origin = player.position();
            anchor = target.position();
            Vec3 dir = anchor.subtract(origin);
            yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        }

        void lockPosition() {
            stopMotion(player);
            player.connection.teleport(origin.x, origin.y, origin.z, 0, 0, RelativeMovement.ROTATION);
        }

        void lockTarget(ServerPlayer other) {
            stopMotion(other);
            other.connection.teleport(anchor.x, anchor.y, anchor.z, 0, 0, RelativeMovement.ROTATION);
        }

        void release() {
            if (HELD.remove(target.getUUID(), this) && target instanceof ServerPlayer other)
                ExecutionSync.hold(other, false);
        }

        boolean advance() {
            ++tick;
            if (!player.isAlive() || player.hasDisconnected() || player.isRemoved()
                    || player.level() != target.level() || player.isShiftKeyDown() || player.isPassenger()
                    || player.isSleeping() || player.isSpectator()) return false;
            // Never rewind a dimension change or a forced teleport across the map.
            double drift = player.position().distanceToSqr(origin);
            if (drift > .64) return false;
            if (drift > 1.0e-12) lockPosition();
            else stopMotion(player);
            if (tick >= DURATION) return false;
            if (tick > IMPACT) return true;
            if (player.getMainHandItem() != weapon || !candidate(player, target) || !inReach(player, target)
                    || target.position().distanceToSqr(anchor) > .25 || !weakened(target)) return false;
            if (target instanceof ServerPlayer other) {
                if (other.hasDisconnected()) return false;
                if (target.position().distanceToSqr(anchor) > 1.0e-12) lockTarget(other);
                else stopMotion(other);
            }
            if (tick == Math.round(move.first * 20) || tick == Math.round(move.second * 20) || tick == IMPACT) {
                player.swing(InteractionHand.MAIN_HAND, true);
                if (move.kick() && tick < 20) return true;
                // First person already has a fine-grained spray on the same time track.
                var drops = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.defaultBlockState());
                for (ServerPlayer viewer : player.serverLevel().players()) {
                    if (viewer != player && viewer.distanceToSqr(target) < 1024) {
                        player.serverLevel().sendParticles(viewer, drops, false, target.getX(), target.getEyeY() - .15,
                                target.getZ(), tick == IMPACT ? 16 : 7, .11, .12, .11, .065);
                    }
                }
            }
            if (tick == IMPACT) {
                release();
                // Respect the normal damage pipeline, shields, protection hooks and death drops.
                if (!target.hurt(player.damageSources().playerAttack(player), Math.max(40f, target.getMaxHealth() * 3))) {
                    return false;
                }
                if (!player.getAbilities().instabuild) {
                    SpartanWeapon family = SpartanWeapon.of(weapon);
                    if (family == SpartanWeapon.LONGBOW || family == SpartanWeapon.CROSSBOW) {
                        // A close-range strike costs durability without consuming a loaded projectile.
                        weapon.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(InteractionHand.MAIN_HAND));
                    } else weapon.hurtEnemy(target, player);
                }
                player.resetAttackStrengthTicker();
                return !target.isAlive();
            }
            return true;
        }
    }
}
