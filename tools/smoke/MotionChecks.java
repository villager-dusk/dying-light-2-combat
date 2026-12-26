package mods.dyinglight2execution.client;

import mods.dyinglight2execution.Arsenal;
import mods.dyinglight2execution.Arsenal.Kind;
import mods.dyinglight2execution.Melee;
import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Melee.Action;
import mods.dyinglight2execution.Melee.Motion;
import mods.dyinglight2execution.Melee.Style;
import mods.dyinglight2execution.ExecutionSync;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import org.joml.Matrix4f;
import static mods.dyinglight2execution.client.ExecutionSmoke.check;

/** DL2_FINISHERS=motion. Capture actual rendered frames, using sub-tick timestamps to
 * preserve playback speed regardless of GPU speed. Normal damage is tested by MeleeChecks. */
final class MotionChecks {
    private static final Minecraft MC=Minecraft.getInstance();
    static final int PERIOD=145;
    private static final Kind[] list={Kind.MACHETE,Kind.HAMMER,Kind.LONGSWORD,Kind.GREATAXE,
            Kind.KNIFE,Kind.KNUCKLES,null,Kind.CLUB,Kind.MACE,Kind.LONG_CLUB,Kind.LONG_AXE,
            Kind.GREAT_MACE,Kind.MACHETE,Kind.GREATAXE};
    private static int bits,last=-1;
    private static long tapRelease;
    private static Motion previous=Motion.IDLE;

    // Sample the fastest allowed action under both ordinary and delayed feedback.
    // These curve checks complement, but do not stand in for, real item / mob tests.
    static void testImpacts() {
        var player=MC.player;
        var aim=player.getLookAngle();
        var point=player.getEyePosition().add(aim.scale(2));
        for (Style s:Style.values()) {
            boolean valid=true;
            for (int hand:new int[]{-1,1}) for (var surface:new Impact.Surface[]{Impact.Surface.FLESH,Impact.Surface.METAL}) {
                var m=new Motion(Action.LIGHT,0,10,0);
                var hit=new Impact(player.getId(),-1,0,0,s,Action.LIGHT,0,hand,surface,point,aim,
                        .63f,false,true,Impact.Zone.CHEST,Impact.Injury.NONE);
                var grip=AttackAnimation.strike(s,m,m.contact(),AttackAnimation.idle(s)).matrix(new Matrix4f(),hand);
                for (float hold:new float[]{.34f,1.25f,2.62f}) {
                    var response=new ImpactResponse(hit,0,2.16f,hold,hand,player);
                    for (float delay:new float[]{0,.8f,1.6f,2.2f}) {
                        float previous=0;
                        for (int sample=0;sample<=160;sample++) {
                            float raw=sample/16f;
                            float age=Math.max(0,raw-m.contact()-delay);
                            float t=response.poseAge(m,raw,age);
                            valid &= t>=previous-.0001f && t<=raw+.0001f;
                            if (delay>1.65f || raw<=m.contact()+delay || sample==160) valid &= t==raw;
                            previous=t;
                        }
                    }
                    for (int frame=0;frame<=64;frame++) {
                        float t=frame*.125f;
                        var root=new Matrix4f();
                        response.grip(root,grip,t);
                        float zoom=response.compression(t);
                        valid &= Math.abs(root.determinant()-1)<.001f && Float.isFinite(root.m30()+root.m31()+root.m32());
                        valid &= Math.abs(zoom)<=.05f;
                        if (frame==64) valid &= root.equals(new Matrix4f()) && zoom==0;
                    }
                }
            }
            check(valid,"contact curves "+s+" monotone, no late rewind, bounded FOV and neutral return");
        }
    }

    private static void testTracks() {
        for (Style s:Style.values()) {
            var idle=AttackAnimation.idle(s);
            var carry=idle;
            boolean valid=true;
            float largest=0;
            for (int i=0;i<5;i++) {
                var action=i<3 ? Action.LIGHT : i==3 ? Action.POWER : Action.SPIN;
                int held=i==0 ? 2 : i<3 ? 0 : i==3 ? 10 : 19;
                var m=new Motion(action,0,Math.max(10,Math.round(20/s.speed))+(i<3 ? 0 : i==3 ? 5 : 14),i<3 ? i : 0,held);
                var charge=new Motion(Action.CHARGE,-held,0,m.combo());
                var prev=AttackAnimation.strike(s,charge,held,carry);
                for (int frame=0;frame<=16*(m.duration()+AttackAnimation.tail(s,m));frame++) {
                    var pose=AttackAnimation.strike(s,m,frame/16f,carry);
                    float delta=distance(prev,pose);
                    if (frame==0) valid &= delta<.0001f;
                    largest=Math.max(largest,delta);
                    valid &= pose.z()<-.30f && pose.join()>=-.0001f && pose.join()<1.001f
                            && Float.isFinite(pose.pitch()+pose.twist()+pose.roll());
                    prev=pose;
                }
                valid &= distance(prev,idle)<.0001f;
                for (int hand:new int[]{1,-1}) {
                    var pose=AttackAnimation.strike(s,m,m.contact(),carry);
                    var matrix=pose.matrix(new Matrix4f(),hand);
                    CombatHands.orient(matrix,s,null,true,hand);
                    valid &= Math.abs(matrix.determinant()-1)<.001;
                    if (!s.point() && s!=Style.FIST && i<3) {
                        // +X of the fitted blade must face along the measured wrist travel.
                        var before=AttackAnimation.strike(s,m,m.contact()-.1f,carry);
                        var after=AttackAnimation.strike(s,m,m.contact()+.1f,carry);
                        float dx=hand*(after.x()-before.x()),dy=after.y()-before.y();
                        valid &= (matrix.m00()*dx+matrix.m01()*dy)>.45f*Math.sqrt(dx*dx+dy*dy);
                        valid &= dx*hand*(i==1 ? 1 : -1)>0;
                    }
                }
                carry=AttackAnimation.strike(s,m,m.duration(),carry);
            }
            check(valid && largest<.127f,"track "+s+" continuous, contact edge, mirror and rest. max step "+largest);
        }
    }

    private static float distance(AttackAnimation.Grip a,AttackAnimation.Grip b) {
        float x=a.x()-b.x(),y=a.y()-b.y(),z=a.z()-b.z();
        return (float)Math.sqrt(x*x+y*y+z*z);
    }

    static int capture(int time,float partial) {
        if (time<0 || time>=PERIOD*list.length) return -1;
        int row=time/PERIOD;
        int t=time%PERIOD;
        if (t<5 || t>(row>=12 ? 89 : 138)) return -1;
        int frame=Math.round((time+partial)*3);
        if (frame<=last) return -1;
        last=frame;
        return frame;
    }

    private static void tap(int hold) {
        // Keep the render capture independent of window focus. The real key mapping,
        // guard and damage are exercised separately by the survival melee suite.
        ExecutionSync.input(Melee.Input.PRESS,MC.player.getInventory().selected);
        tapRelease=MC.level.getGameTime()+hold;
    }

    static boolean step(int time) {
        int row=time/PERIOD,t=time%PERIOD;
        if (row>=list.length) return true;
        if (time==0) testTracks();
        MC.getToasts().clear();
        MC.gui.getChat().clearMessages(false);
        Kind kind=list[row];
        boolean spin=row>=12;
        if (t==0) {
            bits=0;
            previous=Motion.IDLE;
            MC.player.setYRot(0);
            MC.player.setXRot(-4);
            var host=MC.getSingleplayerServer();
            var uuid=MC.player.getUUID();
            host.execute(()->{
                var p=host.getPlayerList().getPlayer(uuid);
                p.setGameMode(GameType.CREATIVE);
                p.setMainArm(HumanoidArm.RIGHT);
                p.setItemSlot(EquipmentSlot.MAINHAND,kind==null ? new ItemStack(Items.IRON_AXE)
                        : ArsenalChecks.stack(kind,Arsenal.Material.IRON));
                p.inventoryMenu.broadcastChanges();
            });
        }
        long now=MC.level.getGameTime();
        if (tapRelease>0 && now>=tapRelease) {
            ExecutionSync.input(Melee.Input.RELEASE,MC.player.getInventory().selected);
            tapRelease=0;
        }
        if (t==8) com.mojang.logging.LogUtils.getLogger().info("DL2 DRAW {} focus={} aim={} hand={}",
                row,MC.isWindowActive(),MC.hitResult.getType(),MC.player.getMainHandItem());
        if (t==10) tap(spin ? 29 : 2);
        var m=CombatClient.motion(MC.player);
        if (m.action()==Action.LIGHT && m.combo()<2 && now-m.start()==m.duration()-3) tap(1);
        if (t==91 && !spin) tap(10);
        if (m.action().strike() && !m.equals(previous)) {
            previous=m;
            bits|=m.action()==Action.SPIN ? 16 : m.action()==Action.POWER ? 8 : 1<<m.combo();
            com.mojang.logging.LogUtils.getLogger().info("DL2 ARC {} {} {} {} {} {} {}",row,kind,m.action(),
                    m.combo(),time-(now-m.start()),m.contact(),m.duration());
        }
        if (t==139) check(bits==(spin ? 16 : 15) && m==Motion.IDLE,"live chain "+row+" "+kind+" "+bits);
        return false;
    }
}
