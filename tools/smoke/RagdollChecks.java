package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import mods.dyinglight2execution.Arsenal;
import mods.dyinglight2execution.ExecutionSync;
import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Melee;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** DL2_FINISHERS=ragdoll. Drive normal keys and verify the actual integrated server and client. */
final class RagdollChecks {
    private static final Minecraft MC=Minecraft.getInstance();
    private static final List<String> errors=java.util.Collections.synchronizedList(new ArrayList<>());
    private record Case(String name,EntityType<? extends LivingEntity> type,boolean live,boolean natural) {}
    private static final List<Case> cases=List.of(
            new Case("zombie",EntityType.ZOMBIE,false,false),
            new Case("cow",EntityType.COW,false,false),
            new Case("spider",EntityType.SPIDER,false,false),
            new Case("slime",EntityType.SLIME,false,false),
            new Case("skeleton",EntityType.SKELETON,false,false),
            new Case("creeper",EntityType.CREEPER,false,false),
            new Case("golem",EntityType.IRON_GOLEM,false,false),
            new Case("villager",EntityType.VILLAGER,false,false),
            new Case("chicken",EntityType.CHICKEN,false,false),
            new Case("blaze",EntityType.BLAZE,false,false),
            new Case("stand",EntityType.ARMOR_STAND,false,false),
            new Case("fish",EntityType.COD,false,false),
            new Case("bat",EntityType.BAT,false,false),
            new Case("live_leg",EntityType.ZOMBIE,true,false),
            new Case("live_cow",EntityType.COW,true,false),
            new Case("fall",EntityType.PIG,false,true));
    private static final int PERIOD=134,INTRO=100;
    private static final int EXTRA=60;
    private static volatile LivingEntity mob,control;
    private static int connected,missing;
    private static final Vec3[] position=new Vec3[7];
    private static volatile BlockPos block;
    private static Impact hit;
    private static int contacts,traces,before;
    private static Vec3 start;
    private static CorpseStrike.Body body;
    private static final ItemStack blade=ArsenalChecks.stack(Arsenal.Kind.MACHETE,Arsenal.Material.IRON);

    static int duration() { return INTRO+cases.size()*PERIOD+2*EXTRA+309; }

    // Exercise the actual installed client renderers, including bosses and uncommon mobs.
    // This verifies capture and partitioning only. Damage and physics use the separate world cases.
    static void catalogue() {
        var floor=MC.player.blockPosition().below();
        for (var kind:Arsenal.Kind.values()) for (var material:Arsenal.Material.values()) {
            var item=ArsenalChecks.stack(kind,material);
            ExecutionSmoke.check(item.getItem() instanceof Arsenal.Weapon && Melee.style(item)!=null
                    && !item.getItem().canAttackBlock(MC.level.getBlockState(floor),MC.level,floor,MC.player),
                    "weapon mining disabled "+item.getItem());
        }
        var failed=new ArrayList<String>();
        int count=0;
        for (var type:net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE) {
            var key=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (!"minecraft".equals(key.getNamespace())) continue;
            try {
                var entity=type==EntityType.PLAYER ? MC.player : type.create(MC.level);
                if (!(entity instanceof LivingEntity living)) continue;
                if (living!=MC.player) living.moveTo(MC.player.getX(),MC.player.getY(),MC.player.getZ()+2,180,0);
                var mesh=BodyMesh.capture(living,.5f);
                int sections=0;
                if (mesh!=null) for (var section:mesh.sections)
                    if (!section.faces.isEmpty() && Double.isFinite(section.center().lengthSqr())) sections++;
                boolean ok=sections>=2 && mesh!=null && !mesh.sections[1].faces.isEmpty();
                if (!ok) failed.add(key.getPath());
                else ExecutionSmoke.check(true,"model capture "+key.getPath()+" parts="+sections);
                count++;
            } catch (RuntimeException ex) {
                failed.add(key.getPath()+" "+ex.getClass().getSimpleName());
                com.mojang.logging.LogUtils.getLogger().error("DL2 model capture {}",key,ex);
            }
        }
        ExecutionSmoke.check(count>70 && failed.isEmpty(),"vanilla body models "+count+" skipped "+failed);
    }

    private static void verify(boolean ok,String message) {
        if (ok) ExecutionSmoke.check(true,message);
        else {
            errors.add(message);
            com.mojang.logging.LogUtils.getLogger().error("DL2 RAGDOLL FAIL {}",message);
        }
    }
    static void finish() {
        verify(MeshRagdoll.bodies.isEmpty() && Remains.bodies.isEmpty(),"body cleanup after timeout");
        ExecutionSmoke.check(errors.isEmpty(),"ragdoll failures "+errors);
    }

    private static void server(Consumer<ServerPlayer> action) {
        var host=MC.getSingleplayerServer();
        var id=MC.player.getUUID();
        host.execute(()->action.accept(host.getPlayerList().getPlayer(id)));
    }
    private static void equip(ServerPlayer p,ItemStack item) {
        p.setItemSlot(EquipmentSlot.MAINHAND,item.copy());
        p.inventoryMenu.broadcastChanges();
    }
    private static void press() {
        var key=MC.options.keyAttack;
        key.setDown(true);
        KeyMapping.click(key.getKey());
    }

    private static void aim(Vec3 at) {
        var v=at.subtract(MC.player.getEyePosition());
        MC.player.setYRot((float)Math.toDegrees(Math.atan2(-v.x,v.z)));
        MC.player.setXRot((float)-Math.toDegrees(Math.atan2(v.y,v.horizontalDistance())));
    }

    // Torso hits can now deepen an opening. Aim the dismemberment regression
    // at a visible attached limb so it still tests separation, travel and durability.
    private static void aimLimb() {
        if (TorsoWound.compatible(body.actor())) {
            Vec3 eye=MC.player.getEyePosition();
            for (int i=0;i<body.count();i++) {
                if (i==1 || i==6 || !body.attached(i)) continue;
                for (double k:new double[]{1,.7,.4}) {
                    Vec3 target=body.jointAt(i).lerp(body.tipAt(i),k);
                    var pick=CorpseStrike.pick(eye,eye.add(target.subtract(eye).normalize().scale(3)));
                    if (pick!=null && pick.body()==body && pick.part()==i) {
                        aim(target);
                        return;
                    }
                }
            }
        }
        aim(body.tipAt(1));
    }

    private static void mining(int t) {
        if (t==0) {
            MC.player.setYRot(0); MC.player.setXRot(0);
            server(p -> {
                block=p.blockPosition().south(2).above();
                p.serverLevel().setBlockAndUpdate(block,Blocks.SLIME_BLOCK.defaultBlockState());
                for (int x=-5;x<=5;x++) for (int i=-4;i<=7;i++)
                    p.serverLevel().setBlockAndUpdate(p.blockPosition().offset(x,6,i),
                            (x%3==0 && i%3==0 ? Blocks.SEA_LANTERN : Blocks.STONE_BRICKS).defaultBlockState());
                p.serverLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBLOOT)
                        .set(false,p.serverLevel().getServer());
                equip(p,blade);
            });
        }
        if (t==8 || t==46 || t==75) {
            verify(MC.hitResult.getType()==HitResult.Type.BLOCK,"aimed at block "+t);
            press();
        }
        if (t==15 || t==49) {
            verify(!MC.gameMode.isDestroying() && CombatClient.motion(MC.player).action()==Melee.Action.CHARGE,
                    "weapon charges on block "+t);
            server(p->verify(p.level().getBlockState(block).is(Blocks.SLIME_BLOCK)
                    && p.getMainHandItem().getDamageValue()==0,"block and durability retained "+t));
        }
        if (t==19 || t==52 || t==80) MC.options.keyAttack.setDown(false);
        if (t==36) server(p -> {
            verify(!p.gameMode.destroyBlock(block) && p.level().getBlockState(block).is(Blocks.SLIME_BLOCK),
                    "direct block break denied");
            p.setGameMode(GameType.CREATIVE);
            equip(p,new ItemStack(Items.IRON_AXE));
        });
        if (t==66) server(p -> {
            verify(p.level().getBlockState(block).is(Blocks.SLIME_BLOCK),"creative weapon did not mine");
            p.setGameMode(GameType.SURVIVAL);
            equip(p,new ItemStack(Items.IRON_PICKAXE));
        });
        if (t==89) server(p->{
            verify(p.level().getBlockState(block).isAir(),"ordinary pickaxe still mines");
            p.serverLevel().removeBlock(block,false);
        });
    }

    private static void spawn(ServerPlayer p,Case test) {
        if (mob!=null && !mob.isRemoved()) mob.discard();
        if (control!=null && !control.isRemoved()) control.discard();
        equip(p,blade);
        var z=test.type.create(p.serverLevel());
        p.setGameMode(test.type==EntityType.ARMOR_STAND?GameType.CREATIVE:GameType.SURVIVAL);
        if (z instanceof Mob m) {
            m.setNoAi(true);
            m.setBaby(false);
        }
        if (z instanceof net.minecraft.world.entity.animal.AbstractFish || z instanceof net.minecraft.world.entity.ambient.Bat)
            z.setNoGravity(true);
        if (z instanceof Slime slime) slime.setSize(1,true);
        z.moveTo(p.getX(),p.getY(),p.getZ()+1.78,180,0);
        if (z instanceof net.minecraft.world.entity.animal.AbstractFish || z instanceof net.minecraft.world.entity.ambient.Bat)
            z.setPos(z.position().add(0,.85,0));
        z.yBodyRot=z.yBodyRotO=z.yHeadRot=z.yHeadRotO=180;
        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        z.setHealth(test.live?80:1);
        p.serverLevel().addFreshEntity(z);
        mob=z;
    }

    private static int attached() {
        int count=0;
        for (int i=0;i<body.count();i++) if (body.attached(i)) count++;
        return count;
    }

    private static void wall(ServerPlayer player,boolean add) {
        int z=(int)Math.floor(start.z)-1;
        for (int y=0;y<3;y++) for (int x=-1;x<2;x++)
            player.serverLevel().setBlockAndUpdate(new BlockPos((int)Math.floor(start.x)+x,player.getBlockY()+y,z),
                    (add ? Blocks.STONE_BRICKS : Blocks.AIR).defaultBlockState());
        player.teleportTo(start.x,player.getY(),add ? z-.6 : start.z-1.48);
    }

    private static void liveFollowup(int t,Case test) {
        if (t==30) server(p -> {
            var other=test.type.create(p.serverLevel());
            ((Mob)other).setNoAi(true);
            other.moveTo(p.getX()+1.52,p.getY(),p.getZ()+2.55,180,0);
            p.serverLevel().addFreshEntity(other);
            control=other;
        });
        if (t==43) aim(mob.position().add(.68,.84,0));
        if (t==54) {
            if (MC.level.getEntity(mob.getId()) instanceof Mob a && hit!=null)
                missing=CombatWounds.missing(a,hit.zone().part)?1<<hit.zone().part:MeshRagdoll.missing(a);
            var other=control==null?null:MC.level.getEntity(control.getId());
            verify(missing!=0 && other instanceof Mob m && MeshRagdoll.missing(m)==0
                    && !CombatWounds.missing(m,hit.zone().part),test.name+" nearby intact");
            server(p -> { control.discard(); mob.setHealth(1); });
        }
        if (t==61) aim(mob.position().add(0,mob.getBbHeight()*.85,-mob.getBbWidth()*.49));
        if (t==65) press();
        if (t==67) MC.options.keyAttack.setDown(false);
        if (t==91) {
            body=Remains.bodies.isEmpty()?MeshRagdoll.bodies.stream().findFirst().orElse(null):Remains.bodies.get(0);
            int slot=Integer.numberOfTrailingZeros(missing);
            verify(contacts==2 && body!=null && missing!=0 && !body.attached(slot),test.name+" no regrowth after death");
            if (body!=null) aim(body.tipAt(1));
        }
    }

    static String step(int time) {
        MC.getToasts().clear();
        MC.gui.getChat().clearMessages(false);
        if (time==0) origin=MC.player.position();
        if (time<INTRO) { mining(time); return time==16?"mining-held":null; }
        int row=0,t=time-INTRO;
        while (t>=PERIOD+(row<2?EXTRA:0)) {
            t-=PERIOD+(row<2?EXTRA:0);
            row++;
        }
        if (row>=cases.size()) return null;
        var test=cases.get(row);
        String id=test.name;
        if (t==0) {
            Blood.clearScene();
            contacts=traces=0;
            hit=null;body=null;
            MC.player.setYRot(0); MC.player.setXRot(12);
            ExecutionSync.contacts=event -> {
                if (event.surface()!=Impact.Surface.AIR) { contacts++; hit=event; }
                ImpactEffects.accept(event);
            };
            ExecutionSync.traces=ray -> {traces++;CorpseStrike.accept(ray);};
            server(p->spawn(p,test));
        }
        if (mob==null) return null;
        if (t==6) {
            double y=test.live?.24:id.equals("zombie")?.66:.83;
            aim(mob.position().add(test.live?.095:0,mob.getBbHeight()*y,-mob.getBbWidth()*.49));
        }
        if (t==9) {
            if (test.natural) server(p->mob.hurt(p.damageSources().fall(),15));
            else press();
        }
        if (t==11) MC.options.keyAttack.setDown(false);
        if (t==18) return id+"-hit";
        if (t==21) {
            if (!test.natural) verify(hit!=null && contacts==1 && hit.action()==Melee.Action.LIGHT
                    && hit.lethal()!=test.live,id+" primary "+hit);
            if (test.live) {
                var actor=MC.level.getEntity(mob.getId());
                verify(actor instanceof Mob z && z.isAlive() && hit!=null && hit.injury()==Impact.Injury.SEVER
                        && (CombatWounds.missing(z,hit.zone().part)||MeshRagdoll.missing(z)!=0)
                        && !KnifePreview.hasRemains(z),id+" living limb");
            } else {
                body=Remains.bodies.isEmpty() ? MeshRagdoll.bodies.stream().findFirst().orElse(null) : Remains.bodies.get(0);
                verify(body!=null && body.actor().getId()==mob.getId(),id+" physical body");
                if (body!=null) {
                    start=body.tipAt(1);
                    if (body instanceof MeshRagdoll mesh && !test.natural)
                        verify(mesh.detached()>0,id+" detached on light attack");
                }
            }
        }
        if (t==24) return id+"-fall";
        if (t==32 && body!=null) aim(body.tipAt(1));
        if (test.live) liveFollowup(t,test);
        if (t==49) return id+"-rest";
        if (test.live && t==104) return id+"-death";
        if (test.live || body==null) return null;
        if (t==70) {
            Vec3 chest=body.tipAt(1);
            if (body instanceof MeshRagdoll) {
                boolean above=true;
                for (int i=0;i<body.count();i++) if (body.attached(i))
                    above&=body.jointAt(i).lerp(body.tipAt(i),1/1.67).y>=MC.player.getY()-.01;
                verify(above,id+" all attached centers above floor");
            }
            verify(body.actor().isRemoved() && start.distanceTo(chest)>.06
                    && chest.y>=MC.player.getY()-.22 && chest.y<MC.player.getY()+1.6,
                    id+" physics after removal "+chest+" travel "+start.distanceTo(chest));
            if (!test.natural && hit!=null && hit.surface()!=Impact.Surface.FLESH)
                verify(!Blood.visible() && !Blood.lensVisible(),id+" dry remains");
            server(p->p.teleportTo(chest.x,p.getY(),chest.z-1.48));
        }
        if (t==92) {
            before=attached();
            connected=0;
            for (int i=0;i<body.count();i++) if (body.attached(i)) {
                connected|=1<<i;
                position[i]=body.tipAt(i);
            }
            start=body.tipAt(1);
            aimLimb();
        }
        if (t==97) {
            verify(CorpseStrike.aimed(MC.player),id+" settled ray "+MC.hitResult.getType());
            press();
        }
        if (t==99) MC.options.keyAttack.setDown(false);
        if (t==107) return id+"-cut";
        if (t==122) {
            double travel=0;
            for (int i=0;i<body.count();i++) if ((connected&1<<i)!=0 && !body.attached(i))
                travel=Math.max(travel,position[i].distanceTo(body.tipAt(i)));
            verify(travel>.08,id+" detached motion after sleep "+travel);
            verify(traces==1 && attached()==before-1,id+" cut after sleep "+before+" to "+attached()+" traces="+traces);
            verify(contacts==(test.natural?0:1) && MC.player.getMainHandItem().getDamageValue()==(test.natural || id.equals("stand")?0:1),
                    id+" no second damage or durability");
            return id+"-after";
        }
        if (row<2) {
            if (t==125) {
                start=body.tipAt(1);
                before=attached();
                server(p->wall(p,true));
            }
            if (t==130) aim(start);
            if (t==133) {
                verify(!CorpseStrike.aimed(MC.player),id+" corpse occluded");
                press();
            }
            if (t==135) MC.options.keyAttack.setDown(false);
            if (t==143) return id+"-blocked";
            if (t==149) {
                verify(traces==2 && attached()==before,id+" server blocked through-wall cut");
                server(p->wall(p,false));
            }
            if (t==155) aimLimb();
            if (t==160) press();
            if (t==162) MC.options.keyAttack.setDown(false);
            if (t==178) {
                verify(traces==3 && contacts==1 && attached()==before-1
                        && MC.player.getMainHandItem().getDamageValue()==1,id+" consecutive corpse cuts");
                return id+"-again";
            }
        }
        if (t==126+(row<2?EXTRA:0)) server(p->p.teleportTo(origin.x,origin.y,origin.z));
        return null;
    }

    static Vec3 origin;
}
