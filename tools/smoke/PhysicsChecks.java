package mods.dyinglight2execution.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import mods.dyinglight2execution.Arsenal;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

final class PhysicsChecks {
    private static final Minecraft mc=Minecraft.getInstance();
    private static final int PERIOD=192;
    private static final String[] cases={"human","animal","limb","corner"};
    private static double flex,cornerGap;
    private static int wear,settling;
    // Let a tumbling piece finish moving before measuring 8 ticks of rest.
    // This interval is outside the recorded shots and does not stop the game clock.
    static boolean waitingForRest(int time) {
        int row=time/PERIOD;
        if (time%PERIOD!=87 || initial==null || sample(row)==null) return false;
        if (!asleep(row) && settling<60) {
            settling++;
            return true;
        }
        com.mojang.logging.LogUtils.getLogger().info("DL2 SETTLE {} extra ticks {}",cases[row],settling);
        settling=0;
        return false;
    }
    private static RigidScene footScene;
    private static RigidScene.Piece sample;
    private static Vec3 atRest;
    private static boolean asleep(int row) {
        if (row==2) return CombatWounds.loose.get(0).scene.sleeping();
        return body instanceof Remains human ? human.sleeping() : ((MeshRagdoll)body).scene.sleeping();
    }
    private static final List<String> failed=new ArrayList<>();
    private static Vec3 origin,rest,initial;
    private static volatile Mob mob;
    private static CorpseStrike.Body body;
    private static int fov;
    static int duration() { return PERIOD*cases.length; }
    static boolean capture(int time) {
        int t=time%PERIOD;
        return time>=0 && time<duration() && (t>=7 && t<82 || t>=94 && t<(time/PERIOD==2?189:149));
    }
    static void finish() {
        mc.options.fov().set(fov);
        mc.options.hideGui=false;
        ExecutionSmoke.check(failed.isEmpty(),"physics failures "+failed);
    }
    private static void verify(boolean ok,String label) {
        if (ok) ExecutionSmoke.check(true,label);
        else { failed.add(label); com.mojang.logging.LogUtils.getLogger().error("DL2 PHYSICS FAIL {}",label); }
    }
    private static void server(Consumer<ServerPlayer> action) {
        var host=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        host.execute(()->action.accept(host.getPlayerList().getPlayer(id)));
    }
    private static void aim(Vec3 point) {
        Vec3 v=point.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-v.x,v.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(v.y,v.horizontalDistance())));
    }

    private static void platform(ServerPlayer p,boolean raised) {
        var level=p.serverLevel();
        var base=BlockPos.containing(origin);
        for (int x=-5;x<=5;x++) for (int z=-1;z<=7;z++) {
            level.setBlockAndUpdate(base.offset(x,3,z),(raised?Blocks.SMOOTH_STONE:Blocks.AIR).defaultBlockState());
            if (!raised) continue;
            if (z>=1 && z<=5) level.setBlockAndUpdate(base.offset(x,0,z),
                    (z==1||z==5?Blocks.STONE_BRICK_SLAB:Blocks.STONE_BRICKS).defaultBlockState());
            if (z>=2 && z<=4) level.setBlockAndUpdate(base.offset(x,1,z),
                    (z==3?Blocks.STONE_BRICKS:Blocks.STONE_BRICK_SLAB).defaultBlockState());
        }
    }
    private static void spawn(ServerPlayer p,int row) {
        var level=p.serverLevel();
        if (row==0) {
            level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(false,level.getServer());
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,level.getServer());
            var base=BlockPos.containing(origin);
            for (int x=-5;x<=5;x++) for (int z=-5;z<=7;z++) {
                level.setBlockAndUpdate(base.offset(x,9,z),(x%3==0 && z%3==0?Blocks.SEA_LANTERN:Blocks.STONE_BRICKS).defaultBlockState());
                if (z<-1) level.setBlockAndUpdate(base.offset(x,3,z),Blocks.SMOOTH_STONE.defaultBlockState());
                if (Math.abs(x)==5 || z==7) for(int y=0;y<8;y++)
                    level.setBlockAndUpdate(base.offset(x,y,z),Blocks.BRICKS.defaultBlockState());
            }
        }
        if (row==0) {
            // Reserve the strip behind the camera for equal-mass contact probes.
            var base=BlockPos.containing(origin);
            for (int z=-5;z<=-2;z++) {
                level.setBlockAndUpdate(base.offset(-4,3,z),Blocks.BLUE_ICE.defaultBlockState());
                level.setBlockAndUpdate(base.offset(2,3,z),Blocks.SLIME_BLOCK.defaultBlockState());
            }
            for (int y=4;y<=5;y++) {
                var water=base.offset(4,y,-4);
                for (var direction:net.minecraft.core.Direction.Plane.HORIZONTAL)
                    level.setBlockAndUpdate(water.relative(direction),Blocks.GLASS.defaultBlockState());
                level.setBlockAndUpdate(water,Blocks.WATER.defaultBlockState());
            }
        }
        if (mob!=null && !mob.isRemoved()) mob.discard();
        platform(p,true);
        p.teleportTo(origin.x,origin.y+4,origin.z);
        p.setItemSlot(EquipmentSlot.MAINHAND,ArsenalChecks.stack(Arsenal.Kind.MACHETE,Arsenal.Material.IRON));
        p.inventoryMenu.broadcastChanges();
        Mob m=row==1?EntityType.COW.create(level):EntityType.ZOMBIE.create(level);
        m.setNoAi(true);m.setBaby(false);
        m.moveTo(origin.x,origin.y+4,origin.z+1.96,180,0);
        m.yBodyRot=m.yBodyRotO=m.yHeadRot=m.yHeadRotO=180;
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(120);
        m.setHealth(row==2?100:1);
        if (row==3) {
            m.setItemSlot(EquipmentSlot.CHEST,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE));
            var base=BlockPos.containing(origin);
            for (int y=4;y<=7;y++) for (int n=0;n<5;n++) {
                level.setBlockAndUpdate(base.offset(n-3,y,3),Blocks.BRICKS.defaultBlockState());
                level.setBlockAndUpdate(base.offset(1,y,n-1),Blocks.BRICKS.defaultBlockState());
            }
        }
        level.addFreshEntity(m);
        mob=m;
    }
    private static Vec3 sample(int row) {
        if (row!=2) return body==null?null:body.tipAt(1);
        return CombatWounds.loose.isEmpty()?null:CombatWounds.loose.get(0).center;
    }

    private static void measure(int row) {
        if (row==0 || row==2) {
            var limb=row==0?body.limb(4):CombatWounds.loose.get(0).limb;
            if (limb!=null) flex=Math.max(flex,limb.upper.orientation().conjugate().mul(limb.lower.orientation()).angle());
        }
        if (row==3) {
            var human=(Remains)body;
            var wall=BlockPos.containing(origin).offset(1,0,3);
            for (float x:new float[]{-.25f,.25f}) for (float y:new float[]{0,.75f}) for (float z:new float[]{-.125f,.125f}) {
                var p=human.torsoPoint(x,y,z);
                cornerGap=Math.min(cornerGap,Math.min(wall.getX()-p.x,wall.getZ()-p.z));
            }
        }
    }
    private static void contacts() {
        var world=new RigidScene(mc.player);
        Vec3 half=new Vec3(.14,.11,.23);
        var spin=new org.joml.Quaternionf();
        var slide=new Vec3(0,0,2);
        Vec3 start=origin.add(0,4.111,-4);
        var stone=world.new Piece(start.add(-2,0,0),spin,half,4,slide,Vec3.ZERO,null);
        var ice=world.new Piece(start.add(-4,0,0),spin,half,4,slide,Vec3.ZERO,null);
        var slime=world.new Piece(start.add(2,1.6,0),spin,half,4,Vec3.ZERO,Vec3.ZERO,null);
        var water=world.new Piece(start.add(4,.75,0),spin,half,4,Vec3.ZERO,Vec3.ZERO,null);
        double rebound=0;
        for (int t=0;t<67;t++) {
            world.step();
            rebound=Math.max(rebound,slime.v.y);
        }
        verify(ice.pos.z-stone.pos.z>.8,"blue ice travels farther than stone "+(ice.pos.z-stone.pos.z));
        verify(rebound>1.4,"slime rebound "+rebound);
        verify(water.pos.y>start.y+.8 && water.v.y>0,"water drag and float "+water.pos.y);
        Vec3 hit=new Vec3(0,1.8,0);
        Vec3 before=stone.w;
        stone.strike(stone.pos,hit);
        verify(stone.w.distanceTo(before)<1e-5,"central impulse translates without torque");
        stone.strike(stone.pos.add(0,0,.22),hit);
        verify(stone.w.distanceTo(before)>1,"offset impulse starts rotation");
    }

    static String step(int time) {
        int row=time/PERIOD,t=time%PERIOD;
        String id=cases[row];
        if (time==0) { origin=mc.player.position();fov=mc.options.fov().get(); }
        mc.gui.getChat().clearMessages(false);
        mc.getToasts().clear();
        if (t==0) {
            Blood.clearScene();
            body=null; rest=initial=null; flex=0;cornerGap=100;
            mc.options.fov().set(57);
            mc.options.hideGui=false;
            mc.player.setYRot(0);mc.player.setXRot(12);
            server(p->spawn(p,row));
        }
        if (t>=7 && t<=16) aim(mob.position().add(row==2?.13:0,mob.getBbHeight()*(row==2?.22:.63),-mob.getBbWidth()*.49));
        if (t==10) {
            var key=mc.options.keyAttack;
            key.setDown(true);
            KeyMapping.click(key.getKey());
        }
        if (t==12) mc.options.keyAttack.setDown(false);
        if (t==20) {
            if ((row==0 || row==3) && !Remains.bodies.isEmpty()) body=Remains.bodies.get(0);
            if (row==1 && !MeshRagdoll.bodies.isEmpty()) body=MeshRagdoll.bodies.get(0);
            initial=sample(row);
            verify(initial!=null,id+" created from attack");
            return id+"-start";
        }
        if (t==25) {
            mc.options.hideGui=true;
            if (row==2) server(p->mob.discard());
        }
        if (initial==null) return null;
        Vec3 point=sample(row);
        if (point==null) { verify(false,id+" missing "+t);initial=null;return null; }
        if (t>24 && t<99) aim(point);
        measure(row);
        if (t==29 || t==36 || t==48) return id+"-fall"+t;
        if (row==0 && t==85) contacts();
        if (t==88) {
            rest=point;
            verify(initial.distanceTo(rest)>.12,id+" motion "+initial.distanceTo(rest));
            server(p->p.teleportTo(rest.x,origin.y+4,origin.z-2.2));
        }
        if (t==96) {
            verify(rest.distanceTo(point)<.075,id+" stable "+rest.distanceTo(point));
            verify(asleep(row),id+" sleeps at rest");
            if (row==0 || row==2 || row==3) {
                double low=100,error=0;
                for (int i=2;i<6;i++) {
                    var limb=row==2?CombatWounds.loose.get(0).limb:body.limb(i);
                    if (limb==null) continue;
                    var a=limb.upper;
                    var b=limb.lower;
                    error=Math.max(error,a.at(new Vec3(0,a.half.y,0)).distanceTo(b.at(new Vec3(0,-b.half.y,0))));
                    for(var part:List.of(a,b)) for(Vec3 v:RigidScene.box(part.half.x,part.half.y,part.half.z))
                        low=Math.min(low,part.at(v).y-(origin.y+4));
                }
                verify(low>=-.03,id+" lowest limb vertex "+low);
                verify(error<.045,id+" hinge drift "+error);
            }
            if (row==0 || row==2) verify(flex>.04 && flex<2.65,id+" moving hinge "+flex);
            if (row==3) {
                verify(cornerGap>-.06 && cornerGap<.1,"torso collides with corner, min gap "+cornerGap);
                verify(body.limb(2)==null && body.limb(3)==null && body.limb(4)!=null,"armored arms intact with knee hinges");
            }
            rest=point;
            mc.options.fov().set(39);
        }
        if (t==99) return id+"-rest";
        if (t==100) server(p->platform(p,false));
        if (t>=100 && t<=153) aim(rest.lerp(point,.9));
        if (t==107 || t==113 || t==123) return id+"-drop"+t;
        if (t==149) {
            double drop=rest.y-point.y;
            com.mojang.logging.LogUtils.getLogger().info("DL2 DROP {} before={} after={} height={}",id,rest,point,drop);
            verify(drop>1.45 && point.y>=origin.y-.15,id+" falls when support removed "+drop);
            return id+"-steps";
        }
        if (row==3 && t>=154) {
            if (t==154) {
                footScene=new RigidScene(body.actor());
                var half=new Vec3(.125,.125,.1875);
                sample=footScene.new Piece(mc.player.position().add(.82,.126,0),new org.joml.Quaternionf(),
                        half,4,Vec3.ZERO,Vec3.ZERO,null);
                for (int i=0;i<36;i++) footScene.step();
                atRest=sample.pos;
                verify(footScene.sleeping(),"footstep probe initially asleep");
                mc.player.setYRot(-90);
                mc.player.setXRot(35);
                mc.options.keyUp.setDown(true);
            }
            for (int i=0;i<3;i++) footScene.step();
            if (t==162) mc.options.keyUp.setDown(false);
            if (t==175) verify(sample.pos.x>atRest.x+.12,"walking wakes and pushes a stationary piece "+(sample.pos.x-atRest.x));
        }
        if (row==2) {
            var f=CombatWounds.loose.get(0);
            if (t==150) {
                double x=point.x+(point.x>origin.x?-1.45:1.45);
                server(p->p.teleportTo(x,Math.ceil(point.y*2)/2,point.z));
                mc.options.fov().set(53);
            }
            if (t>=154 && t<=180) aim(f.limb.lower.pos);
            if (t==161) {
                rest=point;
                wear=mc.player.getMainHandItem().getDamageValue();
                verify(CorpseStrike.aimed(mc.player),"separated limb can be targeted");
                var key=mc.options.keyAttack;
                key.setDown(true);
                KeyMapping.click(key.getKey());
            }
            if (t==163) mc.options.keyAttack.setDown(false);
            if (t==160 || t==170 || t==177) return id+"-repeat"+t;
            if (t==186) {
                verify(rest.distanceTo(point)>.16,"loose piece reacts to next attack "+rest.distanceTo(point));
                verify(CombatWounds.loose.size()==1 && wear==mc.player.getMainHandItem().getDamageValue(),
                        "loose piece not duplicated, durability unchanged");
            }
        }
        return null;
    }
}
