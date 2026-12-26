package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import mods.dyinglight2execution.Arsenal;
import mods.dyinglight2execution.ExecutionSync;
import mods.dyinglight2execution.Impact;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Real attack keys in an isolated test world. FOV is lowered for inspection on the last frames. */
final class TorsoChecks {
    private static final Minecraft mc=Minecraft.getInstance();
    private static final List<String> failed=new ArrayList<>();
    private static final String[] cases={"front","back","piglin","villager","armor","bones","corpse"};
    private static final int PERIOD=155;
    private static volatile Mob mob,other;
    private static Vec3 origin;
    private static LivingEntity actor;
    private static Impact hit;
    private static int contacts,traces;
    private static int oldFov;
    private static Remains body;
    private static boolean back;
    private static final String[] labels={"slit","ribs","belly","open"};
    static int duration() { return PERIOD*cases.length+309; }

    static void finish() {
        mc.options.fov().set(oldFov);
        mc.options.hideGui=false;
        check(Remains.bodies.isEmpty() && TorsoWound.of(actor)==null,"torso expired with corpse");
        ExecutionSmoke.check(failed.isEmpty(),"torso failures "+failed);
    }
    static void check(boolean ok,String message) {
        if (ok) ExecutionSmoke.check(true,message);
        else {
            failed.add(message);
            com.mojang.logging.LogUtils.getLogger().error("DL2 TORSO FAIL {}",message);
        }
    }
    private static void server(Consumer<ServerPlayer> job) {
        var host=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        host.execute(()->job.accept(host.getPlayerList().getPlayer(id)));
    }
    private static void aim(Vec3 at) {
        Vec3 dir=at.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-dir.x,dir.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(dir.y,dir.horizontalDistance())));
    }
    private static void press() {
        var key=mc.options.keyAttack;
        key.setDown(true);
        KeyMapping.click(key.getKey());
    }
    private static void spawn(ServerPlayer player,String name) {
        var level=player.serverLevel();
        if (name.equals("front")) {
            level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(false,level.getServer());
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,level.getServer());
            for (int x=-6;x<=6;x++) for(int z=-5;z<=7;z++)
                level.setBlockAndUpdate(player.blockPosition().offset(x,6,z),
                        (x%3==0 && z%3==0?Blocks.SEA_LANTERN:Blocks.STONE_BRICKS).defaultBlockState());
        }
        if (mob!=null && !mob.isRemoved()) mob.discard();
        if (other!=null) other.discard();
        player.teleportTo(origin.x,origin.y,origin.z);
        player.setItemSlot(EquipmentSlot.MAINHAND,ArsenalChecks.stack(Arsenal.Kind.MACHETE,Arsenal.Material.IRON));
        player.inventoryMenu.broadcastChanges();
        Mob z=switch (name) {
            case "piglin" -> EntityType.PIGLIN.create(level);
            case "villager" -> EntityType.VILLAGER.create(level);
            case "bones" -> EntityType.SKELETON.create(level);
            default -> EntityType.ZOMBIE.create(level);
        };
        z.setBaby(false);
        z.setNoAi(true);
        float yaw=name.equals("back")?0:180;
        z.moveTo(origin.x,origin.y,origin.z+1.62,yaw,0);
        z.yBodyRot=z.yBodyRotO=z.yHeadRot=z.yHeadRotO=yaw;
        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(120);
        z.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        z.setHealth(name.equals("corpse")?1:110);
        if (name.equals("armor")) z.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.IRON_CHESTPLATE));
        level.addFreshEntity(z);
        if (name.equals("front")) {
            other=EntityType.ZOMBIE.create(level);
            other.setNoAi(true);
            other.setBaby(false);
            other.moveTo(origin.x+2.26,origin.y,origin.z+3.65,180,0);
            level.addFreshEntity(other);
        }
        mob=z;
    }

    private static String dead(int t) {
        if (t==8) server(p->mob.hurt(p.damageSources().fall(),10));
        if (t==31) {
            body=Remains.of(actor);
            check(body!=null && TorsoWound.of(actor)==null,"fall leaves intact torso");
        }
        if (body==null) return null;
        if (t==69) {
            Vec3 center=body.torsoPoint(0,.55f,0);
            server(p->p.teleportTo(center.x,p.getY(),center.z-.51));
        }
        if (t==76 || t==107) {
            boolean found=false;
            for (float y:new float[]{.56f,.49f,.63f,.45f}) {
                Vec3 target=body.torsoPoint(0,y,0);
                var eye=mc.player.getEyePosition();
                var pick=CorpseStrike.pick(eye,eye.add(target.subtract(eye).normalize().scale(3)));
                if (pick==null || pick.part()!=1 || body.torsoLocal(pick.point()).y<.41) continue;
                aim(target);
                found=true;
                break;
            }
            back=body.torsoLocal(mc.player.getEyePosition()).z>0;
            check(found && actor.isRemoved(),"corpse belly target "+t);
        }
        if (t==79) return "corpse-before";
        if (t==81 || t==112) press();
        if (t==83 || t==114) mc.options.keyAttack.setDown(false);
        if (t==97 || t==130) {
            int expected=t==97?1:2;
            var wound=TorsoWound.of(actor);
            check(traces==expected && contacts==0 && wound!=null && wound.depth(false,back)==expected,
                    "settled belly cut "+expected+" traces="+traces);
            check(body.attached(0)&&body.attached(2)&&body.attached(3)&&body.attached(4)&&body.attached(5),
                    "no limb redirected "+expected);
            check(mc.player.getMainHandItem().getDamageValue()==0,"corpse preserves weapon "+expected);
            aim(body.torsoPoint(0,.48f,0));
        }
        if (t==101) return "corpse-slit";
        if (t==133) {
            int n=body.gutLength();
            check(n>2 && body.gut(0).distanceTo(body.gut(n-1))>.035,"corpse tissue moves "+n);
            return "corpse-open";
        }
        return null;
    }

    static String step(int time) {
        if (time==0) { oldFov=mc.options.fov().get();origin=mc.player.position(); }
        if (time>=PERIOD*cases.length) return null;
        String name=cases[time/PERIOD];
        int t=time%PERIOD;
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (t==0) {
            Blood.clearScene();
            mc.options.hideGui=false;
            mc.options.fov().set(44);
            hit=null; body=null; contacts=traces=0;
            mc.player.setYRot(0); mc.player.setXRot(17);
            ExecutionSync.contacts=h -> {
                if (h.surface()!=Impact.Surface.AIR) { hit=h; contacts++; }
                ImpactEffects.accept(h);
            };
            ExecutionSync.traces=trace -> { traces++;CorpseStrike.accept(trace); };
            server(p->spawn(p,name));
        }
        if (t==6) {
            actor=(LivingEntity)mc.level.getEntity(mob.getId());
            check(actor!=null,name+" tracked");
        }
        if (t<6 || actor==null) return null;
        if (name.equals("corpse")) return dead(t);
        boolean rear=name.equals("back"),dry=name.equals("bones");
        int row=(t-6)/30,k=(t-6)%30;
        if (row<4) {
            if (k<=13) {
                mc.options.hideGui=false;
                aim(actor.position().add(0,actor.getBbHeight()*(row<2?.645:.475),-actor.getBbWidth()*.49));
            }
            if (k==3) press();
            if (k==5) mc.options.keyAttack.setDown(false);
            if (k==14) return name+"-impact"+row;
            if (k==20) {
                var wound=TorsoWound.of(actor);
                check(hit!=null && hit.target()==actor.getId() && contacts==row+1 && !hit.lethal()
                        && hit.zone()==(row<2?Impact.Zone.CHEST:Impact.Zone.ABDOMEN),name+" contact "+row+" "+hit);
                check(dry?wound==null:wound!=null && wound.depth(true,rear)==Math.min(2,row+1)
                        && wound.depth(false,rear)==Math.max(0,row-1) && wound.depth(true,!rear)==0
                        && wound.depth(false,!rear)==0,name+" directional wound "+row);
                if (name.equals("armor")) check(wound!=null && wound.hasPlate()
                        && actor.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE),
                        "carved chestplate retained "+row);
                aim(actor.position().add(0,actor.getBbHeight()*.599,0));
                mc.options.hideGui=true;
            }
            if (k==26) return name+"-"+labels[row];
        }
        if (t==126 && name.equals("front")) {
            var control=(LivingEntity)mc.level.getEntity(other.getId());
            check(control!=null && TorsoWound.of(control)==null && control.getHealth()==control.getMaxHealth()
                    && !CombatWounds.missing(control,2) && !CombatWounds.missing(control,3),"no shared wound");
            mc.options.fov().set(70);
            aim(actor.position().add(.85,1.25,0));
        }
        if (t==130) return name+"-control";
        if (t==132) server(p->mob.hurt(p.damageSources().fall(),200));
        if (t==144) {
            check(KnifePreview.hasRemains(actor) && (dry?TorsoWound.of(actor)==null:TorsoWound.of(actor)!=null),
                    name+" wound retained on death");
            var r=Remains.of(actor);
            if (r!=null) aim(r.torsoPoint(0,.4f,0));
            else if (MeshRagdoll.of(actor)!=null) aim(MeshRagdoll.of(actor).tipAt(1));
        }
        return t==151?name+"-dead":null;
    }
}
