package mods.dyinglight2execution.client;

import mods.dyinglight2execution.Impact;
import mods.dyinglight2execution.Melee;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import static mods.dyinglight2execution.client.CombatHands.ease;

/** A single contact clock in game ticks. The hand, camera and release use the same
 * resistance, including at low frame rates. Nothing here changes the player's aim. */
final class ImpactResponse {
    final Impact hit;
    final double start;
    final Vec3 targetOrigin;
    final float energy, hold, roll;
    final boolean hard, blunt, point, chop;
    private final float x, y, downward, phase;

    ImpactResponse(Impact hit, double start, float energy, float hold, float roll, Player observer) {
        this.hit=hit;
        var target=observer.level().getEntity(hit.target());
        targetOrigin=target==null ? null : target.position();
        this.start=start;
        this.energy=energy;
        this.hold=hold;
        this.roll=roll;
        hard=hit.surface()!=Impact.Surface.FLESH;
        blunt=hit.bluntImpact();
        point=hit.piercing();
        chop=hit.chopping();
        downward=Mth.clamp((float)-hit.impulse().y,0,1);
        phase=(hit.swing()*31+hit.target()*17+hit.combo()*13 & 255)*.024544f;
        // Capture a small screen-space correction only once, before the camera kicks.
        // Looking away after contact must not drag the player's view back to the enemy.
        Vec3 forward=observer.getLookAngle();
        Vec3 right=Vec3.directionFromRotation(0,observer.getYRot()+90);
        Vec3 ray=hit.point().subtract(observer.getEyePosition());
        double depth=ray.dot(forward);
        boolean align=depth>.25 && hit.action()!=Melee.Action.SPIN && !hit.surface().guard();
        x=align ? Mth.clamp((float)(ray.dot(right)/depth)*.59f,-.115f,.115f) : 0;
        y=align ? Mth.clamp((float)(ray.dot(right.cross(forward))/depth)*.59f,-.085f,.085f) : 0;
    }

    float age(float partial) {
        return (float)Math.max(0,Minecraft.getInstance().level.getGameTime()-start+partial);
    }

    boolean matches(Melee.Motion m) {
        return hit.swing()==m.start() && m.action()==hit.action() && m.combo()==hit.combo();
    }

    // A brief bite, a slower shearing interval, then continuous acceleration out.
    // A late packet may shorten the interval but never pulls the pose backwards.
    float poseAge(Melee.Motion m,float raw,float age) {
        float pin=Math.max(m.contact(),raw-age);
        float dt=raw-pin;
        float recover=Math.min(5.5f,m.duration()-pin-hold);
        if (pin>m.contact()+1.65f || dt<=0 || recover<=0 || dt>=hold+recover) return raw;
        float u=Math.min(dt/hold,1);
        float slip=hard ? .016f : point ? .054f : blunt ? .072f : chop ? .038f : .165f;
        float travel=slip*hold*u*(1.6f-.6f*u);
        float lost=hold*u-travel;
        return raw-lost*(1-ease((dt-hold)/recover));
    }

    private static float arch(float elapsed,float span) {
        return Mth.sin(Mth.PI*Mth.clamp(elapsed/span,0,1));
    }

    void grip(Matrix4f root,Matrix4f shaft,float t) {
        if (t>=hold+4.6f) return;
        float load=ease((t+.09f)/Math.min(.55f,hold))*(1-ease((t-hold)/1.32f));
        float kick=energy*load;
        float pull=energy*arch(t-hold,point ? 3.45f : hard ? 1.72f : 2.58f);
        float settle=energy*arch(t-hold-1.72f,2.88f);
        float chatter=energy*Mth.sin(t*(hard ? 5.4f : 4.25f))*(float)Math.exp(-1.18*t);
        float side=hit.side();
        // Rotate the hands around the struck portion of the weapon. Both wrists
        // are solved from this transform, so the support hand stays on the shaft.
        float radius=hit.style()==Melee.Style.FIST ? 0 : point ? .31f :
                hit.style().wide() || hit.style().longGrip() ? .72f : .44f;
        Vector3f pivot=shaft.transformPosition(new Vector3f(0,radius,0));
        float back=hard ? .092f*kick+.04f*pull : point ? -.037f*kick+.104f*pull :
                blunt ? .058f*kick+.039f*pull : -.012f*kick+(chop ? .051f : -.022f)*pull;
        float drag=hard ? .058f*kick : point ? -.014f*pull : blunt ? .022f*kick :
                (chop ? .025f : .009f)*kick-.042f*pull;
        float pitch=(hard ? .106f : blunt ? .081f : point ? .026f : .047f)*kick
                -(.032f+.033f*downward)*pull+.024f*chatter;
        float twist=roll*(.076f*kick-(chop ? .083f : .049f)*pull+.018f*settle)+side*.023f*chatter;
        root.translate(x*load+side*drag,y*load+.017f*kick-.018f*pull,back-.019f*settle)
                .translate(pivot.x,pivot.y,pivot.z)
                .rotateX(pitch).rotateY(side*(point ? .057f*pull : .026f*kick-.042f*pull))
                .rotateZ(twist).translate(-pivot.x,-pivot.y,-pivot.z);
    }

    void camera(ViewportEvent.ComputeCameraAngles event,float amount) {
        float t=age((float)event.getPartialTick());
        if (t>=8 || amount<=0) return;
        float mass=energy*amount;
        float side=roll*(hit.surface().guard() ? -1 : 1);
        float snap=arch(t+.19f,hard ? 1.47f : blunt ? 1.92f : 1.64f)*(float)Math.exp(-.37*t);
        float vibration=(float)Math.exp(-(hard ? .88 : 1.08)*t)*(1-ease(t/4));
        float rattle=vibration*(.67f*Mth.sin(t*5.26f)+.33f*Mth.sin(t*3.83f+phase));
        float shear=arch(t-.34f,hold+1.25f);
        float release=arch(t-hold,point ? 3.5f : 3.06f);
        float brake=arch(t-hold-1.54f,3.8f);
        float pitch=(hard ? 3.34f : blunt ? 3.58f : point ? 2.38f : 1.95f)*snap
                +(hard || blunt ? 1.38f : .66f)*rattle
                +(point ? .73f : -1.01f-downward*.92f)*release+.42f*brake;
        float yaw=side*(1.51f*snap+.58f*rattle+(hard ? .74f : .25f)*shear
                -(hard || blunt ? .67f : 1.32f)*release+.38f*brake);
        float bank=side*(2.36f*snap+1.22f*shear-(blunt || hard ? 1.25f : .83f)*release+.35f*brake)
                +hit.side()*vibration*(hard ? .91f : .53f)*Mth.sin(4.49f*t+phase);
        event.setPitch(event.getPitch()-Mth.clamp(pitch*mass,-4.6f,6.2f));
        event.setYaw(event.getYaw()+Mth.clamp(yaw*mass,-4.3f,4.3f));
        event.setRoll(event.getRoll()+Mth.clamp(bank*mass,-6.1f,6.1f));
    }

    float compression(float t) {
        if (t>=7) return 0;
        float forward=arch(t+.025f,hold+1.06f)*(point ? .038f : hard ? .016f : blunt ? .024f : .020f);
        float back=arch(t-hold,2.62f)*(point ? .012f : hard ? .024f : .015f);
        return Mth.clamp(energy*(forward-back+.004f*arch(t-hold-2,2.3f)),-.033f,.049f);
    }
}
