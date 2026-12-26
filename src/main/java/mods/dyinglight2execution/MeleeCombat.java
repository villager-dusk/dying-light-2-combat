package mods.dyinglight2execution;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import mods.dyinglight2execution.Melee.Action;
import mods.dyinglight2execution.Melee.Input;
import mods.dyinglight2execution.Melee.Motion;
import mods.dyinglight2execution.Melee.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Only transitions come from the keyboard. Targets, stamina and the clock live on the server. */
@Mod.EventBusSubscriber(modid = DyingLight2Execution.MOD_ID)
public final class MeleeCombat {
    private static final Map<ServerPlayer, Fight> FIGHTS = new HashMap<>();

    static final class Fight {
        Motion motion = Motion.IDLE;
        ServerLevel level;
        ItemStack weapon;
        Style style;
        int slot, stamina = 100, nextCombo;
        long ready, comboUntil, regen, parryReady, buffered = -1;
        boolean released, perfect;
        float yaw;
        int landed;
        final Set<Integer> struck = new HashSet<>();

        boolean equipped(ServerPlayer p) {
            return p.serverLevel() == level && p.getInventory().selected == slot
                    && p.getMainHandItem() == weapon && Melee.style(weapon) == style && usable(p);
        }

        void change(ServerPlayer p, Motion next) {
            motion = next;
            ExecutionSync.motion(p, next);
        }

        void reset(ServerPlayer p) {
            buffered = -1;
            nextCombo = 0;
            if (motion.action() != Action.READY) change(p, Motion.IDLE);
            level = null;
            weapon = null;
        }

        void begin(ServerPlayer p, long now, boolean guard) {
            if (now < ready || !usable(p) || stamina < (guard ? 5 : 1)) return;
            Style current = Melee.style(p.getMainHandItem());
            if (current == null) return;
            if (now > comboUntil || !equipped(p) || guard) nextCombo = 0;
            level = p.serverLevel();
            weapon = p.getMainHandItem();
            slot = p.getInventory().selected;
            style = current;
            if (guard) {
                perfect = now >= parryReady;
                parryReady = now + 14;
            }
            change(p, new Motion(guard ? Action.GUARD : Action.CHARGE, now, 0, nextCombo));
        }

        void release(ServerPlayer p, long now) {
            if (motion.action() != Action.CHARGE || !equipped(p)) {
                reset(p);
                return;
            }
            int held = (int) Math.min(Melee.SPIN_TICKS, now - motion.start());
            Action action = Melee.release(held);
            int cost = style.expense(action);
            if (!p.isCreative() && stamina < cost) {
                change(p, new Motion(Action.STAGGER, now, 7, 0));
                ready = now + 7;
                return;
            }
            int period = style.period(p, action);
            int step = action == Action.LIGHT ? nextCombo : 0;
            nextCombo = action == Action.LIGHT ? (step + 1) % 3 : 0;
            ready = now + period;
            comboUntil = ready + 10;
            yaw = p.getYRot();
            struck.clear();
            landed = 0;
            spend(p, cost, now);
            change(p, new Motion(action, now, period, step, held));
        }

        void spend(ServerPlayer p, int amount, long now) {
            if (!p.isCreative()) stamina = Math.max(0, stamina - amount);
            regen = now + 17;
            ExecutionSync.stamina(p, stamina);
        }

        void advance(ServerPlayer p, long now) {
            if (motion.action() != Action.READY && !equipped(p)) reset(p);
            if (motion.expired(now)) {
                boolean queue = buffered >= 0 && now - buffered <= Melee.BUFFER + 1;
                buffered = -1;
                motion = Motion.IDLE; // Clients expire timed motions locally.
                if (queue) {
                    begin(p, now, false);
                    if (released) release(p, now);
                }
            }
            Action action = motion.action();
            int age = (int) (now - motion.start());
            if ((action == Action.CHARGE || action == Action.GUARD) && age >= 1200) reset(p);
            if (action.strike()) {
                int offset = age - motion.contact();
                if (offset == -2) Impact.swing(p, this);
                if (offset >= 0 && offset <= motion.sweep()) MeleeHit.resolve(p, this, offset);
            }
            if (stamina < 100 && now >= regen && action != Action.CHARGE && action != Action.GUARD) {
                stamina = Math.min(100, stamina + 2);
                if (now % 4 == 0 || stamina == 100) ExecutionSync.stamina(p, stamina);
            }
        }
    }

    private static boolean usable(ServerPlayer p) {
        return p.isAlive() && !p.isRemoved() && !p.isSpectator() && !p.isSleeping()
                && !p.isUsingItem() && !SwordExecution.busy(p) && Arsenal.hasFreeHands(p)
                && !p.getCooldowns().isOnCooldown(p.getMainHandItem().getItem())
                && p.getMainHandItem().isItemEnabled(p.level().enabledFeatures());
    }

    public static void input(ServerPlayer p, Input input) {
        if (p instanceof FakePlayer || p.hasDisconnected()) return;
        Fight f = FIGHTS.computeIfAbsent(p, ignored -> new Fight());
        long now = p.level().getGameTime();
        if (f.motion.action() != Action.READY && !f.equipped(p)) f.reset(p);
        Action action = f.motion.action();
        switch (input) {
            case PRESS -> {
                if (action == Action.GUARD) f.reset(p);
                if (action == Action.READY || action == Action.GUARD) f.begin(p, now, false);
                else if (action.strike() && f.ready - now <= Melee.BUFFER && f.buffered < 0) {
                    f.buffered = now;
                    f.released = false;
                }
            }
            case RELEASE -> {
                if (action == Action.CHARGE) f.release(p, now);
                else if (f.buffered >= 0) f.released = true;
            }
            case BLOCK -> {
                if (action == Action.READY) f.begin(p, now, true);
            }
            case LOWER -> {
                if (action == Action.GUARD) f.reset(p);
            }
            case CANCEL -> {
                f.buffered = -1;
                if (action == Action.CHARGE || action == Action.GUARD) f.reset(p);
            }
        }
    }

    static void interrupt(ServerPlayer p) {
        Fight f = FIGHTS.get(p);
        if (f != null) f.reset(p);
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) return;
        Fight f = FIGHTS.get(p);
        if (f == null) return;
        long now = p.level().getGameTime();
        f.advance(p, now);
        if (f.motion == Motion.IDLE && f.stamina == 100 && now > Math.max(f.comboUntil, Math.max(f.ready, f.parryReady)))
            FIGHTS.remove(p);
    }

    // Block both the continuous mining path and direct creative block destruction.
    private static boolean weaponInHand(Player player) {
        var held=player.getMainHandItem();
        return !held.isEmpty() && Melee.style(held)!=null;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void mining(net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction()!=net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.ABORT
                && weaponInHand(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void breaking(net.minecraftforge.event.level.BlockEvent.BreakEvent event) {
        if (event.getPlayer()!=null && weaponInHand(event.getPlayer())) event.setCanceled(true);
    }

    public static LivingEntity livingTarget(net.minecraft.world.entity.Entity hit) {
        var entity=hit instanceof net.minecraftforge.entity.PartEntity<?> part ? part.getParent() : hit;
        return entity instanceof LivingEntity living ? living : null;
    }

    // Do not allow a second, immediate vanilla damage path on top of the custom strike.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void vanilla(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !(p instanceof FakePlayer)
                && livingTarget(event.getTarget())!=null && !MeleeHit.checking(p, event.getTarget())
                && Melee.style(p.getMainHandItem()) != null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void guard(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getAmount() <= 0) return;
        Fight f = FIGHTS.get(p);
        if (f == null || f.motion.action() != Action.GUARD || !f.equipped(p)) return;
        var source = event.getSource();
        if (!(source.getDirectEntity() instanceof LivingEntity attacker) || attacker == p
                || attacker != source.getEntity() || source.is(DamageTypeTags.BYPASSES_SHIELD)
                || source.is(DamageTypeTags.IS_PROJECTILE) || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypeTags.IS_FIRE) || SwordExecution.busy(attacker)) return;
        Vec3 dir = attacker.position().subtract(p.position()).multiply(1, 0, 1).normalize();
        if (p.getLookAngle().multiply(1, 0, 1).normalize().dot(dir) < .34) return;
        long now = p.level().getGameTime();
        boolean parry = f.perfect && now - f.motion.start() < Melee.PARRY;
        int cost = parry ? 5 : 8 + Math.min(32, (int) Math.ceil(event.getAmount() * 1.6));
        boolean broken = !p.isCreative() && f.stamina < cost;
        f.spend(p, cost, now);
        Impact.guard(p, attacker, f, broken ? Impact.Surface.BREAK : parry ? Impact.Surface.PARRY : Impact.Surface.BLOCK);
        f.perfect = false;
        if (broken) {
            f.ready = now + 14;
            f.change(p, new Motion(Action.STAGGER, now, 14, 0));
            return;
        }
        event.setCanceled(true);
        if (parry) {
            attacker.knockback(.85, -dir.x, -dir.z);
            if (attacker instanceof ServerPlayer other) {
                Fight counter = FIGHTS.get(other);
                if (counter != null && counter.motion.action().strike()) {
                    counter.buffered = -1;
                    counter.ready = Math.max(counter.ready, now + 10);
                    counter.change(other, new Motion(Action.STAGGER, now, (int) (counter.ready - now), 0));
                }
            }
        } else if (!p.isCreative() && !f.weapon.isEmpty()) {
            f.weapon.hurtAndBreak(1, p, user -> user.broadcastBreakEvent(net.minecraft.world.InteractionHand.MAIN_HAND));
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent e) { FIGHTS.remove(e.getEntity()); }
    @SubscribeEvent
    public static void respawn(PlayerEvent.Clone e) { FIGHTS.remove(e.getOriginal()); }
    @SubscribeEvent
    public static void stop(ServerStoppedEvent e) { FIGHTS.clear(); }
}
