package mods.dyinglight2execution.client;

import java.util.function.Consumer;
import mods.dyinglight2execution.Arsenal;
import mods.dyinglight2execution.Arsenal.Kind;
import mods.dyinglight2execution.ExecutionSync;
import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Impact.Injury;
import mods.dyinglight2execution.Impact.Zone;
import mods.dyinglight2execution.Melee;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import static mods.dyinglight2execution.client.ExecutionSmoke.check;

/** DL2_FINISHERS=gut. Aim, press, release and observe packets in the integrated client. */
final class GutChecks {
    private static final Minecraft MC=Minecraft.getInstance();
    private record Shot(String key,Kind kind,float yaw,float pitch,boolean power,Zone zone,Injury injury,boolean live) {}
    private static final Shot[] shots={
        new Shot("head",Kind.MACHETE,0,0,false,Zone.HEAD,Injury.SEVER,false),
        new Shot("arm",Kind.LONG_AXE,-7.5f,12,false,Zone.RIGHT_ARM,Injury.SEVER,false),
        new Shot("gut",Kind.GREATAXE,0,21,true,Zone.ABDOMEN,Injury.SPLIT,false),
        new Shot("stab",Kind.KNIFE,0,21,false,Zone.ABDOMEN,Injury.OPEN,false),
        new Shot("leg",Kind.LONGSWORD,4,31,false,Zone.LEFT_LEG,Injury.SEVER,false),
        new Shot("skull",Kind.HAMMER,0,0,false,Zone.HEAD,Injury.CRUSH,false),
        new Shot("maul",Kind.GREAT_MACE,0,12,true,Zone.CHEST,Injury.OPEN,false),
        new Shot("live",Kind.GREATAXE,7.5f,12,true,Zone.LEFT_ARM,Injury.SEVER,true),
        new Shot("stagger",Kind.CLUB,0,21,false,Zone.ABDOMEN,Injury.BRUISE,true),
        new Shot("sweep",Kind.LONG_CLUB,-4,31,false,Zone.RIGHT_LEG,Injury.SEVER,false)
    };
    private static final int PERIOD=72;
    private static int contacts,age;
    static boolean capture(int time) {
        return time>=0 && time<shots.length*PERIOD && time%PERIOD>=3 && time%PERIOD<59;
    }
    private static boolean held;
    private static Impact hit;
    private static final java.util.Map<String,Integer> played=new java.util.concurrent.ConcurrentHashMap<>();

    static void sound(String name) {
        played.merge(name,1,Integer::sum);
    }
    private static Zombie z,control;
    static int duration() { return shots.length*PERIOD+315; }

    private static void server(Consumer<ServerPlayer> run) {
        var host=MC.getSingleplayerServer();
        var id=MC.player.getUUID();
        host.execute(()->run.accept(host.getPlayerList().getPlayer(id)));
    }

    private static void equip(ServerPlayer p,Shot s,boolean first) {
        var level=p.serverLevel();
        if (first) level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_ANNOUNCE_ADVANCEMENTS)
                .set(false,level.getServer());
        if (first) for (int x=-5;x<=5;x++) for (int i=-3;i<=7;i++)
            level.setBlockAndUpdate(p.blockPosition().offset(x,6,i),
                    (x%3==0 && i%3==0 ? Blocks.SEA_LANTERN : Blocks.STONE_BRICKS).defaultBlockState());
        if (first) level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBLOOT)
                .set(false,level.getServer());
        if (z!=null && !z.isRemoved()) z.discard();
        if (control!=null) { control.discard(); control=null; }
        if (s.live) {
            control=EntityType.ZOMBIE.create(level);
            control.moveTo(p.getX()+2.7,p.getY(),p.getZ()+4.3,180,0);
            control.setNoAi(true);
            control.setBaby(false);
            level.addFreshEntity(control);
        }
        p.setItemSlot(EquipmentSlot.MAINHAND,ArsenalChecks.stack(s.kind,Arsenal.Material.IRON));
        p.inventoryMenu.broadcastChanges();
        z=EntityType.ZOMBIE.create(level);
        z.moveTo(p.getX(),p.getY(),p.getZ()+2.1,180,0);
        z.yBodyRot=z.yBodyRotO=z.yHeadRot=z.yHeadRotO=180;
        z.setNoAi(true);
        z.setBaby(false);
        z.getAttribute(Attributes.ARMOR).setBaseValue(0);
        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        z.setHealth(!s.live ? 2 : s.injury==Injury.SEVER ? 29 : 95);
        level.addFreshEntity(z);
    }

    static String step(int time) {
        if (time>=shots.length*PERIOD) {
            if (time==duration()-1) check(Remains.bodies.isEmpty(),"automatic cleanup after 15s");
            return null;
        }
        int t=time%PERIOD;
        var s=shots[time/PERIOD];
        var attack=MC.options.keyAttack;
        MC.getToasts().clear();
        MC.gui.getChat().clearMessages(false);
        if (t==0) {
            Blood.clearScene();
            hit=null;
            played.clear();
            age=contacts=0;
            held=false;
            MeleeChecks.roll=MeleeChecks.zoom=0;
            ExecutionSync.contacts=event -> {
                if (event.surface()==Impact.Surface.FLESH) { contacts++; hit=event; }
                ImpactEffects.accept(event);
            };
            MC.player.setXRot(s.pitch);
            MC.player.setYRot(s.yaw);
            server(p->equip(p,s,time==0));
        }
        if (t==8) { attack.setDown(true); KeyMapping.click(attack.getKey()); }
        if (t==(s.power ? 18 : 10)) attack.setDown(false);
        if (t==36) check(hit!=null && contacts==1,s.key+" contact count "+contacts);
        if (hit==null) return null;
        var m=CombatClient.motion(MC.player);
        float raw=MC.level.getGameTime()-m.start()+.5f;
        if (ImpactEffects.poseAge(MC.player,m,raw,.5f)<raw-.01f) held=true;
        age++;
        if (age==2) {
            check(hit.zone()==s.zone && hit.injury()==s.injury && hit.lethal()!=s.live
                    && hit.action()==(s.power ? Melee.Action.POWER : Melee.Action.LIGHT),
                    s.key+" "+hit.zone()+" "+hit.injury()+" "+hit.action()+" lethal="+hit.lethal()+" height="+hit.height());
            return s.key+"-hit";
        }
        if (age==3) return s.key+"-exit";
        if (age==5) return s.key+"-arc";
        if (age>=6 && !s.live) MC.player.setXRot(s.pitch+(28-s.pitch)*Math.min(1,(age-5)/10f));
        if (age==10) return s.key+"-fall";
        if (age==16) {
            check(held && MeleeChecks.roll>.01 && MeleeChecks.zoom>.01,s.key+" dwell="+held+" roll="+MeleeChecks.roll+" zoom="+MeleeChecks.zoom);
            var entity=MC.level.getEntity(hit.target());
            if (s.live) {
                check(entity instanceof Zombie live && live.isAlive() && Remains.of(live)==null
                        && CombatWounds.missing(live,s.zone.part)==(s.injury==Injury.SEVER),s.key+" living reaction");
            } else {
                var body=Remains.bodies.stream().filter(b->b.actor.getId()==hit.target()).findFirst().orElse(null);
                check(body!=null && body.hit==hit,s.key+" physical body");
                if (body==null) return null;
                int part=s.zone.part;
                if (s.injury==Injury.SEVER)
                    check(body.cut(part) && body.wound(part).distanceTo(body.point(part))>.72,s.key+" detached travel "+body.wound(part).distanceTo(body.point(part)));
                if (s.injury==Injury.SPLIT) check(body.cut(4) && body.cut(5),"separate lower body");
                if (s.injury==Injury.SPLIT || s.injury==Injury.OPEN) {
                    int n=body.gutLength();
                    check(n>2 && body.gut(0).distanceTo(body.gut(n-1))>.06,s.key+" mobile tissue "+n);
                } else check(body.gutLength()==0,s.key+" no cavity");
            }
        }
        if (age==41) {
            int pull=played.getOrDefault("extract",0), tear=played.getOrDefault("rip",0);
            int fall=played.getOrDefault("fall",0), thump=played.getOrDefault("body",0);
            check(pull==(hit.piercing()?1:0) && tear==(hit.piercing()||hit.bluntImpact()?0:1)
                    && thump==(hit.bluntImpact()||hit.chopping()||s.power?1:0),s.key+" contact mix "+played);
            check(fall==(s.live ? 0 : 1),s.key+" floor contacts "+fall);
        }
        if (age==32 && s.live) {
            var model=MC.getEntityRenderDispatcher().getRenderer(MC.level.getEntity(control.getId()));
            check(model instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?,?> living
                    && living.getModel() instanceof net.minecraft.client.model.HumanoidModel<?> h
                    && h.leftArm.visible && h.rightArm.visible
                    && !CombatWounds.missing((Zombie)MC.level.getEntity(control.getId()),3),s.key+" shared model restored");
        }
        if (age==32) {
            if (!s.live) check(Remains.bodies.size()==1,s.key+" persists after vanilla removal");
            return s.key+"-ground";
        }
        return null;
    }
}
