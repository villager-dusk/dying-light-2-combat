package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import mods.dyinglight2execution.DyingLight2Execution;
import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Impact.Surface;
import mods.dyinglight2execution.Melee;
import mods.dyinglight2execution.Melee.Action;
import mods.dyinglight2execution.Melee.Style;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** Render-time impulses only. Damage, combos, movement and the crosshair ray stay on server time. */
public final class ImpactEffects {
    private record Feel(float stop, float weight, float roll, float spray, String air, String strike, float pitch) {}
    private static final Map<Style, Feel> profiles = new EnumMap<>(Style.class);
    static {
        // Contact dwell (ticks), recoil strength, lateral rotation, blood volume, air/body layers, tuning.
        profiles.put(Style.FIST,     new Feel(.54f,.64f,.35f,.26f,"light","fist",1.06f));
        profiles.put(Style.DAGGER,   new Feel(.72f,.55f,.21f,.66f,"point","stab",1.16f));
        profiles.put(Style.THRUST,   new Feel(.96f,.86f,.18f,.79f,"point","stab",.87f));
        profiles.put(Style.BLADE,    new Feel(.79f,.84f,1.15f,1.04f,"blade","slice",1.08f));
        profiles.put(Style.HATCHET,  new Feel(1.35f,1.11f,.93f,1.16f,"blade","chop",1.03f));
        profiles.put(Style.CLUB,     new Feel(.88f,.93f,1.02f,.39f,"light","club",.93f));
        profiles.put(Style.MACE,     new Feel(1.09f,1.09f,.88f,.54f,"light","crush",1.13f));
        profiles.put(Style.HAMMER,   new Feel(1.32f,1.26f,.64f,.56f,"heavy","crush",1.02f));
        profiles.put(Style.STAFF,    new Feel(.98f,1.04f,1.36f,.45f,"heavy","club",.89f));
        profiles.put(Style.SWORD,    new Feel(.94f,1.02f,1.25f,1.14f,"blade","slice",.88f));
        profiles.put(Style.POLEAXE,  new Feel(1.38f,1.22f,1.08f,1.23f,"heavy","chop",.96f));
        profiles.put(Style.GREATAXE, new Feel(1.63f,1.43f,1.36f,1.43f,"heavy","chop",.83f));
        profiles.put(Style.MAUL,     new Feel(1.77f,1.56f,.86f,.82f,"heavy","crush",.84f));
    }

    private static final java.util.ArrayDeque<ImpactResponse> releases = new java.util.ArrayDeque<>();

    private static final Map<Integer,ImpactResponse> bodies = new HashMap<>(), hands = new HashMap<>();
    private static final RandomSource random = RandomSource.create();
    private static final java.util.ArrayDeque<Impact> pending = new java.util.ArrayDeque<>();
    private static final Map<LivingEntity,VictimRig> recoiling = new java.util.IdentityHashMap<>();
    private static ImpactResponse local;

    static void clear() {
        local = null;
        recoiling.values().forEach(VictimRig::restore);
        recoiling.clear();
        CombatWounds.clear();
        pending.clear();
        releases.clear();
        bodies.clear();
        hands.clear();
    }

    static void tick(Player player) {
        long now = player.level().getGameTime();
        for (int i=pending.size(); i>0; --i) accept(pending.removeFirst());
        bodies.values().removeIf(p -> now-p.start > 12);
        hands.values().removeIf(p -> now-p.start > 12);
        releases.removeIf(p -> now-p.start>8);
        if (local != null && (now-local.start > 9 || !player.isAlive() || KnifePreview.playing()
                || player.getInventory().selected != local.hit.slot()
                || Melee.style(player.getMainHandItem()) != local.hit.style())) local = null;
    }

    private static void play(String layer, Vec3 at, float volume, float pitch) {
        var sound = SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(
                DyingLight2Execution.MOD_ID, "impact." + layer));
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(sound, SoundSource.PLAYERS,
                volume,pitch*(.96f+.08f*random.nextFloat()),random,at.x,at.y,at.z));
    }

    private static void fragments(Impact hit, float energy) {
        var level = Minecraft.getInstance().level;
        var kind = switch (hit.surface()) {
            case BONE -> ParticleTypes.WHITE_ASH;
            case WOOD -> ParticleTypes.CRIT;
            case STONE -> ParticleTypes.POOF;
            default -> ParticleTypes.ELECTRIC_SPARK;
        };
        Vec3 p=hit.point();
        var source=level.getEntity(hit.source());
        Vec3 normal=source==null ? hit.impulse().reverse() : source.getEyePosition().subtract(p).normalize();
        Vec3 along=hit.impulse().subtract(normal.scale(hit.impulse().dot(normal)));
        if (along.lengthSqr()<.04 || hit.surface().guard())
            along=normal.cross(new Vec3(0,1,0)).scale(hit.side());
        along=along.normalize();
        boolean sparks=hit.surface().guard() || hit.surface()==Surface.METAL;
        float speed=sparks ? .32f : hit.surface()==Surface.STONE ? .11f : .19f;
        int count=(int)(4+energy*(hit.surface()==Surface.PARRY ? 12 : 6));
        for (int i=0;i<count;i++) {
            double scatter=(i%4==0 ? -.55 : 1)*(.46+random.nextDouble());
            Vec3 v=along.scale(speed*scatter).add(normal.scale(.026+.075*random.nextDouble()))
                    .add(random.nextGaussian()*.048,.086+random.nextGaussian()*.091,random.nextGaussian()*.048);
            Vec3 origin=p.add(along.scale(scatter*.061));
            level.addParticle(sparks && i%5==0 ? ParticleTypes.CRIT : kind,
                    origin.x,origin.y,origin.z,v.x,v.y,v.z);
        }
    }

    static void accept(Impact hit) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null || player.distanceToSqr(hit.point())>32*32) return;
        // Integrated servers can report damage a tick before the local hand reaches its contact pose.
        // Delay the entire effect together, never just the hand or just the sound.
        if (hit.surface()!=Surface.AIR && hit.action().strike()
                && mc.level.getEntity(hit.source()) instanceof Player attacker) {
            var m = CombatClient.motion(attacker);
            long early = hit.swing()+m.contact()-mc.level.getGameTime();
            if (hit.swing()==m.start() && hit.action()==m.action() && early>0 && early<=2 && pending.size()<128) {
                pending.addLast(hit);
                return;
            }
        }
        Feel feel = profiles.get(hit.style());
        boolean heavy = hit.action()==Action.POWER || hit.action()==Action.SPIN;
        boolean spin = hit.action()==Action.SPIN;
        boolean own = hit.source()==player.getId() && player.getInventory().selected==hit.slot()
                && Melee.style(player.getMainHandItem())==hit.style() && !KnifePreview.playing() && player.isAlive();
        float pitch = feel.pitch * (heavy ? .92f : 1);
        boolean slash = hit.style()==Style.DAGGER && (hit.combo()==1 || spin);
        if (hit.surface()==Surface.AIR) {
            play("air_"+(spin ? "heavy" : slash ? "blade" : feel.air),hit.point(),heavy ? .64f : .45f,pitch);
            if (heavy || hit.combo()==2) play("effort",hit.point(),heavy ? .42f : .28f,spin ? .90f : 1);
            return;
        }

        boolean flesh = hit.surface()==Surface.FLESH;
        boolean guard = hit.surface().guard();
        boolean head = hit.zone()==Impact.Zone.HEAD && !guard;
        float strength = (heavy ? 1.27f : hit.combo()==2 ? 1.12f : 1) * (hit.lethal() ? 1.19f : head ? 1.08f : 1);
        float energy = Math.min(2.05f,feel.weight*strength);
        if (guard) energy = hit.surface()==Surface.BREAK ? 1.72f : hit.surface()==Surface.PARRY ? 1.18f : .82f;
        float gain = (hit.primary() ? .78f : .32f) * Math.min(1.20f,.76f+.28f*energy);
        if (flesh) {
            play(slash ? "slice" : feel.strike,hit.point(),gain,pitch);
            if (hit.primary()) {
                play("wet",hit.point(),.26f*feel.spray,pitch);
                if (hit.bluntImpact() || hit.chopping() || heavy)
                    play("body",hit.point(),Math.min(.54f,.24f*energy+.06f),.97f+(pitch-1)*.52f);
                if (head || hit.lethal() || heavy && feel.weight>1) play("bone",hit.point(),.33f,pitch);
            }
            boolean close = own && hit.primary() && mc.getCameraEntity()==player
                    && mc.options.getCameraType().isFirstPerson() && player.getEyePosition().distanceToSqr(hit.point())<9;
            Blood.contact(hit,feel.spray*strength*(hit.primary()?1:.46f),close);
            if (own && hit.primary()) Residue.splatter(player.getMainHandItem());
        } else {
            play(hit.surface().name().toLowerCase(Locale.ROOT),hit.point(),gain,pitch);
            fragments(hit,energy*(hit.primary()?1:.5f));
        }

        // One strong catch per swing. Other targets still react at their own contact points.
        float resistance=guard ? .81f : !flesh ? .68f : hit.piercing() ? 1.25f :
                hit.chopping() ? 1.23f : hit.bluntImpact() ? 1.08f : 1.12f;
        if (flesh && (hit.zone().arm() || hit.zone().leg())) resistance*=.86f;
        float hold = Math.min(2.56f,feel.stop*strength*resistance*(spin ? .38f : 1));
        if (hit.injury()==Impact.Injury.SEVER || hit.injury()==Impact.Injury.SPLIT) {
            hold = Math.min(2.62f,hold*1.16f);
            energy = Math.min(2.16f,energy*1.13f);
            if (flesh) play("chop",hit.point(),.29f,.74f);
        }
        if (flesh && (hit.injury()==Impact.Injury.OPEN || hit.injury()==Impact.Injury.SPLIT))
            play("wet",hit.point(),.39f,.68f);
        if (hit.target()>=0) CombatWounds.contact(hit,energy,hold);
        var pulse = new ImpactResponse(hit,mc.level.getGameTime()+mc.getFrameTime(),energy,hold,
                hit.side() * (slash ? 1 : feel.roll),player);
        if (hit.primary() && flesh && !hit.bluntImpact() && releases.size()<32)
            releases.addLast(pulse);
        if (hit.target()>=0 && (!guard || hit.surface()==Surface.PARRY)) bodies.put(hit.target(),pulse);
        if (hit.primary()) {
            hands.put(hit.source(),pulse);
            if (own) local = pulse;
        }
    }

    // Pin the blade to the crossing, then recover the lost time before the next combo. Late packets
    // may give a kick but never rewind a swing already in recovery or affect the following swing.
    static float poseAge(Player p, Melee.Motion m, float raw, float partial) {
        if (!m.action().strike() || m.action()==Action.SPIN) return raw;
        ImpactResponse pulse = hands.get(p.getId());
        if (pulse == null || !pulse.matches(m) || p.getInventory().selected!=pulse.hit.slot() && p.isLocalPlayer()) return raw;
        return pulse.poseAge(m,raw,pulse.age(partial));
    }

    static void grip(Matrix4f root, Matrix4f shaft, Melee.Motion m, float partial) {
        if (local!=null && local.matches(m)) local.grip(root,shaft,local.age(partial));
    }

    static void camera(ViewportEvent.ComputeCameraAngles event, float amount) {
        if (local!=null) local.camera(event,amount);
    }

    static void fov(ViewportEvent.ComputeFov event, float amount) {
        if (local==null || !event.usedConfiguredFov() || amount<=0) return;
        float t=local.age((float)event.getPartialTick());
        event.setFOV(event.getFOV()*(1-local.compression(t)*amount));
    }

    static void marker(GuiGraphics gui,int x,int y,float partial) {
        var p=local;
        if (p==null || p.hit.surface()==Surface.BLOCK) return;
        float t=p.age(partial);
        float span=p.hit.lethal() ? 6 : 4.5f;
        if (t>=span) return;
        float release=CombatHands.ease((t-p.hold)/(span-p.hold));
        int alpha=Math.round(246*(1-release));
        if (alpha<5) return;
        int tint=switch (p.hit.surface()) {
            case BREAK -> 0xff803c;
            case PARRY -> 0xffd063;
            default -> p.hit.lethal() ? 0xff493c : p.hard ? 0xbbe6ff : 0xffe4bb;
        };
        int gap=5+Math.round(2*(1-CombatHands.ease(t/1.13f))+3*release);
        for (int dx=-1;dx<=1;dx+=2) for (int dy=-1;dy<=1;dy+=2) {
            boolean edge=!p.point && !p.blunt && !p.hard && dx*dy==p.hit.side();
            int length=2+(edge ? 2 : 0)+(p.hit.lethal() ? 1 : 0);
            for (int i=0;i<length;i++) {
                int px=x+dx*(gap+i), py=y+dy*(gap+i);
                gui.fill(px,py,px+1,py+1,(alpha*(length+1-i)/(length+1))<<24 | tint);
            }
        }
    }

    static float follow(Style style, Melee.Motion motion) {
        var feel = profiles.get(style);
        boolean reverse = motion.combo()==1 || motion.action()==Action.POWER && (style.blunt() || style.longGrip());
        float weight = motion.action()==Action.SPIN ? 1 : feel.roll * (.67f+.33f*feel.weight);
        return reverse ? -weight : weight;
    }

    // Use the render clock for sub-tick releases. Never emit a stale burst after a long frame.
    static void advance(float partial) {
        var level=Minecraft.getInstance().level;
        if (releases.isEmpty() || level==null) return;
        var it=releases.iterator();
        while (it.hasNext()) {
            var p=it.next();
            float dt=p.age(partial)-p.hold;
            if (dt<0) continue;
            it.remove();
            if (dt>3) continue;
            Impact hit=p.hit;
            Vec3 at=hit.point();
            if (p.targetOrigin!=null && level.getEntity(hit.target()) instanceof LivingEntity target && target.isAlive()) {
                Vec3 delta=target.getPosition(partial).subtract(p.targetOrigin);
                if (delta.lengthSqr()<2.25) at=at.add(delta);
            }
            play(p.point ? "extract" : "rip",at,(p.point ? .34f : .23f)*Math.min(1.52f,p.energy),
                    profiles.get(hit.style()).pitch);
            Blood.withdraw(hit,at,p.energy);
        }
    }

    static void landing(Vec3 at,float speed) {
        float gain=Mth.clamp(speed*.118f,.18f,.77f);
        play("fall",at,gain,1.12f-gain*.32f);
    }

    // Deform only the current renderer draw. Armor layers inherit the pose, the next mob does not.
    public static void flinch(LivingEntity target, EntityModel<?> model, float partial) {
        var p = bodies.get(target.getId());
        if (p==null || !(model instanceof HumanoidModel<?> h) || target.isSleeping() || target.isPassenger()) return;
        float t=p.age(partial);
        if (t>=11) return;
        save(target,h);
        Impact.Zone zone=p.hit.zone();
        boolean high=zone==Impact.Zone.HEAD;
        boolean gut=zone==Impact.Zone.ABDOMEN;
        float delay=Math.min(1.04f,.28f+p.hold*.31f);
        float contact=p.energy*wave(t,0,.87f,3.52f);
        float mass=p.energy*wave(t,delay,1.62f,6.68f);
        float recover=p.energy*wave(t,3.78f,2.21f,5.01f);
        float bend=mass-.30f*recover;
        float head=high ? contact+.24f*bend : .76f*p.energy*wave(t,delay+.54f,1.31f,5.29f);
        float side=p.roll;
        h.head.xRot-=(high ? .48f : .19f)*head-.12f*recover;
        h.head.yRot+=side*((high ? .48f : .29f)*head-.09f*recover);
        h.head.zRot+=side*(.21f*head-.092f*bend);
        // The struck arm is thrown first. The other shoulder and elbow trail the rib cage.
        float lag=p.energy*wave(t,delay+.73f,1.98f,6.38f)-.19f*recover;
        h.rightArm.xRot+=lag*(.54f-.26f*side);
        h.leftArm.xRot+=lag*(.54f+.26f*side);
        h.rightArm.zRot+=lag*.25f;
        h.leftArm.zRot-=lag*.25f;
        if (zone.leg()) {
            boolean right=zone==Impact.Zone.RIGHT_LEG;
            float buckle=.67f*contact+.44f*bend;
            h.rightLeg.xRot+=(right ? -.86f : .38f)*buckle;
            h.leftLeg.xRot+=(right ? .38f : -.86f)*buckle;
            fold(h,.31f*bend);
            h.head.xRot+=.32f*bend;
        } else if (zone.arm()) {
            boolean right=zone==Impact.Zone.RIGHT_ARM;
            var arm=right ? h.rightArm : h.leftArm;
            float slap=.76f*contact+.31f*bend;
            arm.xRot-=.78f*slap;
            arm.zRot+=(right ? .86f : -.86f)*slap;
            h.head.yRot+=(right ? -.26f : .26f)*lag;
        } else if (gut) {
            fold(h,Mth.clamp(.41f*bend+.13f*contact,-.16f,.88f));
            h.head.xRot+=.45f*bend;
            h.rightArm.yRot-=.59f*lag;
            h.leftArm.yRot+=.59f*lag;
        } else {
            fold(h,-.10f*bend);
            h.rightLeg.xRot+=.18f*side*lag;
            h.leftLeg.xRot-=.18f*side*lag;
        }
        h.hat.copyFrom(h.head);
        if (h instanceof PlayerModel<?> skin) {
            skin.jacket.copyFrom(h.body);
            skin.rightSleeve.copyFrom(h.rightArm);
            skin.leftSleeve.copyFrom(h.leftArm);
            skin.rightPants.copyFrom(h.rightLeg);
            skin.leftPants.copyFrom(h.leftLeg);
        }
    }

    private static float wave(float time,float delay,float rise,float fall) {
        float u=time-delay;
        if (u<=0 || u>=rise+fall) return 0;
        return u<rise ? Mth.sin(u/rise*Mth.HALF_PI) : 1-CombatHands.ease((u-rise)/fall);
    }

    // Vanilla shoulders, neck and spine are siblings. Keep the bottom of the shirt at the hips.
    private static void fold(HumanoidModel<?> h,float angle) {
        float x=h.body.xRot;
        float dy=12*(Mth.cos(x)-Mth.cos(x+angle));
        float dz=12*(Mth.sin(x)-Mth.sin(x+angle));
        h.body.xRot+=angle;
        h.body.y+=dy; h.body.z+=dz;
        h.head.y+=dy; h.head.z+=dz;
        h.leftArm.y+=dy*5/6; h.leftArm.z+=dz*5/6;
        h.rightArm.y+=dy*5/6; h.rightArm.z+=dz*5/6;
    }

    static void save(LivingEntity target,HumanoidModel<?> h) {
        if (recoiling.containsKey(target)) return;
        boolean young=h.young;
        recoiling.put(target,new VictimRig(h));
        h.young=young;
    }

    static void restore(LivingEntity target) {
        var rig = recoiling.remove(target);
        if (rig!=null) rig.restore();
    }

    public static void react(LivingEntity target, PoseStack pose, float partial) {
        var p = bodies.get(target.getId());
        if (p==null || target.isSleeping() || target.isPassenger()) return;
        float t=p.age(partial);
        if (t>=11) return;
        Vec3 force=p.hit.impulse().multiply(1,0,1).normalize();
        if (force.lengthSqr()<.01) return;
        float brace=wave(t,.11f,1.22f,4.75f);
        float follow=wave(t,.79f,1.84f,5.27f);
        float spring=wave(t,4.12f,2.02f,4.86f);
        float mass=p.energy*(target.isAlive()?1:.55f);
        boolean low=p.hit.zone().leg();
        float tilt=mass*(.093f+.12f*p.hit.height())*(brace+.29f*follow-.23f*spring);
        // Keep feet planted as the upper body yields. A low sweep takes the leg
        // out in the direction of the swing, leaving the torso momentarily behind.
        if (low) {
            pose.translate(force.x*.068*brace*mass,-.115*follow*mass,force.z*.068*brace*mass);
            tilt=-tilt*.7f;
        }
        pose.mulPose(new Quaternionf().rotationAxis(tilt,(float)force.z,0,(float)-force.x));
        float twist=mass*p.roll*(.16f*follow+.06f*brace-.061f*spring);
        pose.mulPose(new Quaternionf().rotationY(twist));
    }
}
