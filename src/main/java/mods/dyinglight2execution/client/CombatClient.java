package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import mods.dyinglight2execution.Arsenal;
import mods.dyinglight2execution.DyingLight2Execution;
import mods.dyinglight2execution.ExecutionSync;
import mods.dyinglight2execution.Melee;
import mods.dyinglight2execution.Impact;
import net.minecraft.world.phys.Vec3;
import mods.dyinglight2execution.Melee.Action;
import mods.dyinglight2execution.Melee.Input;
import mods.dyinglight2execution.Melee.Motion;
import mods.dyinglight2execution.Melee.Style;
import mods.dyinglight2execution.SpartanWeapon;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = DyingLight2Execution.MOD_ID, value = Dist.CLIENT)
public final class CombatClient {
    static final KeyMapping GUARD = new KeyMapping("key.dyinglight2_execution.guard",
            GLFW.GLFW_KEY_R, "key.categories.gameplay");
    private static final Map<Integer, Motion> motions = new HashMap<>();
    // A short visual tail can outlive the attack lock. Keep its start pose per actor
    // so buffered combos and delayed taps pick up at the actual returning wrist.
    private record ArmTrack(Motion motion, Style style, Item item, HumanoidArm arm, int slot,
                            AttackAnimation.Grip entry) {
        boolean equipped(Player actor) {
            return arm==actor.getMainArm() && actor.getMainHandItem().is(item)
                    && (!actor.isLocalPlayer() || actor.getInventory().selected==slot);
        }
    }
    private static final Map<Integer,ArmTrack> tracks = new HashMap<>();

    private static void sync(int id,Motion next) {
        var prior=tracks.remove(id);
        if (next.action()==Action.READY) { motions.remove(id); return; }
        motions.put(id,next);
        var level=Minecraft.getInstance().level;
        if (level==null || !(level.getEntity(id) instanceof Player actor)) return;
        Style style=Melee.style(actor.getMainHandItem());
        if (style==null) return;
        var entry=AttackAnimation.idle(style);
        if (prior!=null && prior.style==style && prior.equipped(actor)) {
            var old=prior.motion;
            if (old.action()==Action.CHARGE && next.action().strike()) entry=prior.entry;
            else if (old.action()==Action.LIGHT && next.combo()>0 && next.combo()==old.combo()+1) {
                float t=next.start()-old.start();
                if (t>=old.duration() && t<old.duration()+AttackAnimation.tail(style,old))
                    entry=AttackAnimation.strike(style,old,t,prior.entry);
            }
        }
        tracks.put(id,new ArmTrack(next,style,actor.getMainHandItem().getItem(),actor.getMainArm(),
                actor.getInventory().selected,entry));
    }

    private static Motion rendered(Player actor) {
        var track=tracks.get(actor.getId());
        if (track==null) return motion(actor);
        return track.equipped(actor) ? track.motion : Motion.IDLE;
    }

    private static AttackAnimation.Grip entry(Player actor,Style style) {
        var track=tracks.get(actor.getId());
        return track==null || track.style!=style ? AttackAnimation.idle(style) : track.entry;
    }

    private static Player owner;
    private static Item held;
    private static int slot, stamina = 100;
    private static boolean pressing, guarding, active;

    static void bind(RegisterKeyMappingsEvent event) {
        event.register(GUARD);
        ExecutionSync.combat = msg -> sync(msg.id(),msg.motion());
        ExecutionSync.feedback = feedback -> stamina = feedback.stamina();
        ExecutionSync.contacts = ImpactEffects::accept;
        ExecutionSync.traces = CorpseStrike::accept;
    }

    static Motion motion(Player p) {
        Motion m = motions.get(p.getId());
        if (m == null || m.expired(p.level().getGameTime())) return Motion.IDLE;
        return m;
    }

    private static boolean available(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.player.isAlive() && !mc.player.isSpectator()
                && !mc.player.isSleeping() && !mc.player.isUsingItem() && !KnifePreview.playing()
                && !KnifePreview.movementLocked(mc.player) && mc.getCameraEntity() == mc.player
                && mc.screen == null && mc.isWindowActive();
    }

    private static void send(Player p, Input input) {
        slot = p.getInventory().selected;
        held = p.getMainHandItem().getItem();
        ExecutionSync.input(input, slot);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void attack(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!available(mc)) return;
        var p = mc.player;
        Style style = Melee.style(p.getMainHandItem());
        if (style == null) return;
        if (p.getMainHandItem().isEmpty() && mc.hitResult!=null && mc.hitResult.getType()==HitResult.Type.BLOCK
                && !CorpseStrike.aimed(p)) {
            if (pressing || guarding || motion(p).action().strike()) {
                event.setSwingHand(false);
                event.setCanceled(true);
            }
            return;
        }
        if (mc.hitResult instanceof EntityHitResult hit && mods.dyinglight2execution.MeleeCombat.livingTarget(hit.getEntity())==null) return;
        event.setSwingHand(false);
        event.setCanceled(true);
        if (pressing) return;
        if (!Arsenal.hasFreeHands(p)) {
            p.displayClientMessage(Arsenal.twoHandedHint(), true);
            return;
        }
        if (p.getCooldowns().isOnCooldown(p.getMainHandItem().getItem())) return;
        pressing = true;
        guarding = false;
        send(p, Input.PRESS);
    }

    @SubscribeEvent
    public static void untrack(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof LivingEntity actor)
            CombatWounds.remember(actor);
    }

    @SubscribeEvent
    public static void death(net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent event) {
        LivingEntity mob=event.getEntity();
        if (mob.deathTime!=2 || !mob.level().isClientSide || !mob.isDeadOrDying() || mob.isInvisible()) return;
        var mc=Minecraft.getInstance();
        if (mc.player==null || mc.level!=mob.level() || mc.player.distanceToSqr(mob)>32*32
                || KnifePreview.hasRemains(mob)) return;
        // Explosions, arrows, falls and other deaths have no melee packet. Give
        // delayed impact and execution messages the first two ticks to take over.
        Vec3 direction=mob.getDeltaMovement().multiply(1,0,1).normalize();
        if (direction.lengthSqr()<.01) direction=Vec3.directionFromRotation(0,mob.yBodyRot+162);
        var hit=new Impact(-1,mob.getId(),0,0,Style.FIST,Action.LIGHT,0,1,Impact.material(mob),
                mob.getBoundingBox().getCenter(),direction,.57f,true,false,Impact.Zone.CHEST,Impact.Injury.BRUISE);
        CombatWounds.contact(hit,.71f,0);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (owner != p) {
            motions.clear();
            tracks.clear();
            owner = p;
            active = pressing = guarding = false;
            stamina = 100;
            ImpactEffects.clear();
        }
        if (p == null) return;
        if (!p.getMainHandItem().isEmpty() && Melee.style(p.getMainHandItem())!=null
                && mc.gameMode!=null && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
        ImpactEffects.tick(p);
        long now = p.level().getGameTime();
        motions.entrySet().removeIf(e -> e.getValue().expired(now) || now - e.getValue().start() > 1200
                || mc.level.getEntity(e.getKey()) == null);
        tracks.entrySet().removeIf(e -> {
            var row=e.getValue();
            var m=row.motion;
            long t=now-m.start();
            return !(mc.level.getEntity(e.getKey()) instanceof Player a) || !row.equipped(a)
                    || t>1200 || m.duration()>0 && t>=m.duration()+AttackAnimation.tail(row.style,m);
        });
        while (GUARD.consumeClick()) { /* Guard follows the held binding, never a toggle. */ }
        if (!available(mc) || !Arsenal.hasFreeHands(p) || Melee.style(p.getMainHandItem()) == null
                || (pressing || guarding) && (p.getInventory().selected != slot || !p.getMainHandItem().is(held))) {
            if (pressing || guarding || active && motion(p).action().strike()) send(p, Input.CANCEL);
            active = pressing = guarding = false;
            return;
        }
        active = true;
        if (pressing && !mc.options.keyAttack.isDown()) {
            pressing = false;
            Motion m = motion(p);
            if (m.action() == Action.CHARGE && !p.isCreative() &&
                    stamina < Melee.style(p.getMainHandItem()).expense(Melee.release((int) (now - m.start()))))
                p.displayClientMessage(Component.translatable("dyinglight2_execution.tired"), true);
            send(p, Input.RELEASE);
        }
        if (guarding && !GUARD.isDown()) {
            guarding = false;
            send(p, Input.LOWER);
        } else if (GUARD.isDown() && !guarding && !pressing && motion(p).action() == Action.READY
                && !mc.options.keyAttack.isDown() && !mc.gameMode.isDestroying() && stamina >= 5) {
            guarding = true;
            send(p, Input.BLOCK);
        }
    }

    private static float age(Player p, Motion m, float partial) {
        return Math.max(0, p.level().getGameTime() - m.start() + partial);
    }

    @SubscribeEvent
    public static void zoom(ViewportEvent.ComputeFov event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.getCameraEntity()==mc.player && mc.options.getCameraType().isFirstPerson()
                && mc.options.bobView().get() && !KnifePreview.playing())
            ImpactEffects.fov(event,mc.options.damageTiltStrength().get().floatValue()
                    * mc.options.fovEffectScale().get().floatValue());
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void hands(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || p.isSpectator() || p.isUsingItem() || p.isSleeping() || !p.isAlive()
                || mc.getCameraEntity() != p || mc.gameMode == null || mc.gameMode.isDestroying()
                || !Arsenal.hasFreeHands(p)) return;
        var style = Melee.style(p.getMainHandItem());
        if (style == null) return;
        Motion m = rendered(p);
        if (m == Motion.IDLE && SpartanWeapon.ranged(p.getMainHandItem())) return;
        if (event.getHand() == InteractionHand.OFF_HAND) {
            if (m.action() != Action.READY) event.setCanceled(true);
            return;
        }
        if (m == Motion.IDLE && event.getSwingProgress() > 0) return;
        event.setCanceled(true);
        float partial = event.getPartialTick();
        CombatHands.draw(mc,event,style,m,ImpactEffects.poseAge(p,m,age(p,m,partial),partial),entry(p,style));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void restore(net.minecraftforge.client.event.RenderLivingEvent.Post<?,?> event) {
        ImpactEffects.restore(event.getEntity());
    }

    @SubscribeEvent
    public static void camera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || KnifePreview.playing() || mc.getCameraEntity() != p || !mc.options.getCameraType().isFirstPerson()
                || !mc.options.bobView().get()) return;
        float amount = mc.options.damageTiltStrength().get().floatValue();
        ImpactEffects.camera(event, amount);
        Motion m = motion(p);
        if (!m.action().strike()) return;
        float partial = (float) event.getPartialTick();
        float age = ImpactEffects.poseAge(p,m,age(p,m,partial),partial);
        float turn = m.turn(age);
        float force = m.action() == Action.LIGHT ? 1 : 2;
        float envelope = Mth.sin(Mth.PI * Mth.clamp(age / m.duration(), 0, 1));
        int side = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        Style style = Melee.style(p.getMainHandItem());
        if (style==null) return;
        float drive=AttackAnimation.drive(style,m,age);
        float load=CombatHands.ease(age/(m.contact()*.66f));
        float brake=CombatHands.ease((m.duration()-age)/Math.max(3,(m.duration()-m.contact())*.64f));
        boolean spin=m.action()==Action.SPIN;
        float lead=spin ? Mth.sin((turn-.5f)*Mth.PI)*envelope : load*brake*(drive*2-1);
        float lean=lead*ImpactEffects.follow(style,m);
        float follow=spin ? 0 : side*amount*lean*force*1.57f;
        float drop=(style.point() || style==Style.FIST ? .51f : m.combo()==2 ? 2.14f : 1.42f);
        event.setYaw(event.getYaw()-m.turnDegrees(age,p.getMainArm())-follow);
        event.setRoll(event.getRoll()+side*amount*lean*force*2.34f);
        event.setPitch(event.getPitch()+amount*(spin ? 5*Mth.sin(turn*Mth.PI)
                : (drive*drop-.54f*(1-drive))*load*brake*force));
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.options.hideGui || p.isSpectator() || KnifePreview.playing()
                || Melee.style(p.getMainHandItem()) == null) return;
        Motion m = motion(p);
        var gui = event.getGuiGraphics();
        int x = gui.guiWidth() / 2, y = gui.guiHeight() / 2;
        ImpactEffects.marker(gui,x,y,event.getPartialTick());
        if (stamina < 100 || m.action() != Action.READY) {
            gui.fill(x-26, y+18, x+26, y+22, 0xbe141416);
            gui.fill(x-25, y+19, x-25 + stamina/2, y+21, stamina < 20 ? 0xfffc7751 : 0xff9adebc);
        }
        if (m.action() == Action.CHARGE) {
            int ticks = (int) age(p, m, 0);
            int width = Math.min(50, 50 * ticks / Melee.SPIN_TICKS);
            int tint = ticks >= Melee.SPIN_TICKS ? 0xffff763d : ticks >= Melee.HEAVY_TICKS ? 0xffffca58 : 0xffeeeeee;
            gui.fill(x-25, y+15, x-25+width, y+17, tint);
        }
    }

    /** Called immediately after setupAnim so armor and sleeves inherit the same server-timed action. */
    public static void pose(Player p, EntityModel<?> model, PoseStack stack, float partial) {
        if (!(model instanceof PlayerModel<?> body) || p.isSleeping() || p.isUsingItem()) return;
        Motion m = rendered(p);
        var style = Melee.style(p.getMainHandItem());
        if (m == Motion.IDLE || style == null) return;
        float age = ImpactEffects.poseAge(p,m,age(p,m,partial),partial);
        int side = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        ImpactEffects.save(p,body);
        if (style==Style.FIST && m.combo()==1 && (m.action()==Action.LIGHT || m.action()==Action.CHARGE && age<2))
            side=-side;
        var main = side == 1 ? body.rightArm : body.leftArm;
        var support = side == 1 ? body.leftArm : body.rightArm;
        if (m.action() == Action.GUARD) {
            main.setRotation(-1.35f, -.62f * side, -.95f * side);
            support.setRotation(-1.45f, .45f * side, .48f * side);
        } else if (m.action() == Action.STAGGER) {
            main.setRotation(-.48f, .2f * side, .6f * side);
        } else {
            var grip=AttackAnimation.strike(style,m,age,entry(p,style));
            boolean charging=m.action()==Action.CHARGE;
            float weight=charging ? CombatHands.ease(age/2)
                    : CombatHands.ease((m.duration()+AttackAnimation.tail(style,m)-age)/4);
            float drive=charging ? 0 : AttackAnimation.drive(style,m,age);
            float extension=CombatHands.ease((-grip.z()-.43f)/.38f);
            float turn=side*weight*grip.x()*(style.point() ? .41f : .78f);
            body.body.yRot+=turn;
            float dx=5*Mth.cos(body.body.yRot), dz=5*Mth.sin(body.body.yRot);
            body.rightArm.x=-dx; body.rightArm.z=dz;
            body.leftArm.x=dx; body.leftArm.z=-dz;
            float yaw=side*(grip.x()*2.06f-.29f);
            float lift=-1.4f-grip.y()*2.97f-extension*.28f;
            if (style==Style.FIST || style.point()) lift-=.11f;
            main.xRot=Mth.lerp(weight,main.xRot,lift);
            main.yRot=Mth.lerp(weight,main.yRot,yaw);
            main.zRot=Mth.lerp(weight,main.zRot,side*(.14f-grip.roll()*.0045f));
            boolean two=style.longGrip() || style.wide() || SpartanWeapon.of(p.getMainHandItem())==SpartanWeapon.PIKE;
            float joined=two ? 1 : grip.join();
            float reach=AttackAnimation.reach(style,m,age);
            float guard=style==Style.FIST ? -1.06f : -.54f;
            support.xRot=Mth.lerp(weight,support.xRot,Mth.lerp(joined,guard-.79f*reach,lift+.13f));
            support.yRot=Mth.lerp(weight,support.yRot,Mth.lerp(joined,side*(.18f-.41f*drive),yaw+.59f*side));
            support.zRot=Mth.lerp(weight,support.zRot,-side*(.21f+.17f*reach));
            if (m.action() == Action.SPIN) stack.mulPose(Axis.YP.rotationDegrees(m.turnDegrees(age,p.getMainArm())));
        }
        body.jacket.copyFrom(body.body);
        body.rightSleeve.copyFrom(body.rightArm);
        body.leftSleeve.copyFrom(body.leftArm);
    }
}
