package mods.dyinglight2execution.client;

import java.util.EnumMap;
import mods.dyinglight2execution.Melee;
import mods.dyinglight2execution.Melee.Action;
import mods.dyinglight2execution.Melee.Motion;
import mods.dyinglight2execution.Melee.Style;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/** Local grip space. Right-handed poses are mirrored once at the renderer boundary.
 * Keys describe the butt of the handle, not the centre of the item sprite. */
final class AttackAnimation {
    private AttackAnimation() {}

    record Grip(float x,float y,float z,float roll,float pitch,float twist,float join) {
        Matrix4f matrix(Matrix4f out,int side) {
            return out.translation(x*side,y,z).rotateZ(roll*side*Mth.DEG_TO_RAD)
                    .rotateX(-pitch*Mth.DEG_TO_RAD).rotateY(twist*side*Mth.DEG_TO_RAD);
        }
        Grip to(Grip b,float t) {
            return new Grip(Mth.lerp(t,x,b.x),Mth.lerp(t,y,b.y),Mth.lerp(t,z,b.z),
                    Mth.lerp(t,roll,b.roll),Mth.lerp(t,pitch,b.pitch),Mth.lerp(t,twist,b.twist),
                    Mth.lerp(t,join,b.join));
        }
        Grip reverse() {
            return new Grip(-x,y,z,-roll,pitch,180-twist,join);
        }
    }

    // Piecewise cubic Hermite curves. Shared tangents at timed keys keep the blade moving
    // across contact. Flat tangents at reversals keep handles out of the near clip plane.
    private static float slope(float a,float b) {
        return a*b<=0 ? 0 : 2*a*b/(a+b);
    }
    private static float cubic(float a,float b,float c,float d,float u,float v,float k,float l,float t) {
        float middle=c-b;
        return b+middle*t+u*slope((b-a)*k,middle)+v*slope(middle,(d-c)*l);
    }
    private static Grip curve(float age,float ta,Grip a,float tb,Grip b,float tc,Grip c,float td,Grip d) {
        float t=Mth.clamp((age-tb)/(tc-tb),0,1);
        float u=t*(1-t)*(1-t), v=-t*t*(1-t);
        float k=(tc-tb)/(tb-ta), l=(tc-tb)/(td-tc);
        return new Grip(cubic(a.x,b.x,c.x,d.x,u,v,k,l,t),cubic(a.y,b.y,c.y,d.y,u,v,k,l,t),
                cubic(a.z,b.z,c.z,d.z,u,v,k,l,t),cubic(a.roll,b.roll,c.roll,d.roll,u,v,k,l,t),
                cubic(a.pitch,b.pitch,c.pitch,d.pitch,u,v,k,l,t),cubic(a.twist,b.twist,c.twist,d.twist,u,v,k,l,t),
                cubic(a.join,b.join,c.join,d.join,u,v,k,l,t));
    }

    // Position in milliblocks, rotations in degrees. join is how far the support hand has
    // closed on a short handle, or how far the lead hand has slid down a two-handed haft.
    private static Grip g(int x,int y,int z,int r,int p,int w,int join) {
        return new Grip(x*.001f,y*.001f,z*.001f,r,p,w,join*.01f);
    }
    private record Arc(Grip load,Grip lead,Grip hit,Grip pass,Grip hang,Grip returnLow) {}
    private record Track(Grip ready,float crossing,float tail,Arc normal,Arc reply,Arc finish,Arc heavy) {}
    private static final EnumMap<Style,Track> tracks=new EnumMap<>(Style.class);

    static {
        // Ready | pull back | drive with the wrist first | edge through centre | overshoot
        // | brake on the far shoulder | bring the head back under the sight line.
        add(Style.BLADE,1.62f,5,g(273,-251,-552,10,19,143,0),
                g(482,-60,-407,-68,4,104,0),g(280,2,-649,-79,40,104,0),
                g(-17,-48,-791,3,82,173,0),g(-457,-141,-583,98,23,156,0),
                g(-383,-43,-495,66,4,137,0),g(26,-387,-595,60,64,148,0));
        add(Style.HATCHET,1.94f,5,g(266,-250,-543,7,23,131,0),
                g(471,128,-402,-47,0,103,0),g(275,61,-628,-60,37,111,0),
                g(8,-61,-743,7,78,156,0),g(-411,-230,-549,107,23,149,0),
                g(-352,-65,-468,64,9,129,0),g(-20,-363,-608,57,62,132,0));
        add(Style.CLUB,1.87f,4,g(280,-254,-570,-3,21,123,0),
                g(447,-64,-404,-86,3,95,65),g(322,-78,-645,-91,44,88,92),
                g(-12,-82,-793,-6,84,167,100),g(-492,-92,-545,93,18,161,100),
                g(-394,-87,-490,68,16,133,90),g(9,-337,-604,56,60,110,16));
        add(Style.MACE,2.03f,5,g(272,-251,-564,2,19,134,0),
                g(465,42,-421,-71,6,109,77),g(293,10,-610,-72,34,101,98),
                g(12,-74,-754,8,81,164,100),g(-418,-187,-570,113,19,148,100),
                g(-358,-106,-479,77,12,137,100),g(-32,-381,-593,62,61,117,32));
        add(Style.HAMMER,2.16f,5,g(263,-248,-551,6,17,137,0),
                g(478,131,-369,-54,-7,94,100),g(289,47,-617,-61,33,105,100),
                g(4,-79,-774,7,80,154,100),g(-437,-241,-514,119,8,145,100),
                g(-344,-92,-466,62,2,129,100),g(-53,-367,-601,55,49,112,38));
        add(Style.SWORD,1.64f,6,g(208,-269,-618,-17,23,134,0),
                g(468,-116,-501,-98,14,76,15),g(258,-58,-681,-88,40,93,36),
                g(-52,-57,-798,3,83,181,42),g(-514,-136,-544,97,21,150,53),
                g(-332,-120,-506,101,5,127,44),g(-132,-413,-606,72,46,113,16));
        add(Style.STAFF,1.96f,5,g(153,-265,-611,-36,30,109,0),
                g(421,-126,-448,-110,3,84,18),g(271,-93,-671,-95,39,87,40),
                g(-10,-77,-799,-8,84,177,48),g(-500,-51,-596,79,14,162,62),
                g(-333,-77,-511,83,10,129,44),g(-56,-345,-648,63,34,110,8));
        add(Style.POLEAXE,2.13f,6,g(172,-275,-618,-28,28,127,0),
                g(446,62,-434,-78,-7,88,24),g(311,4,-610,-85,26,84,62),
                g(-21,-85,-774,4,82,160,87),g(-481,-251,-548,112,12,154,98),
                g(-312,-112,-501,88,10,145,94),g(-128,-396,-604,55,52,122,38));
        add(Style.GREATAXE,2.34f,7,g(46,-277,-647,-49,33,118,0),
                g(442,42,-415,-98,-16,90,30),g(287,-67,-633,-103,26,86,73),
                g(-23,-93,-797,1,83,168,99),g(-403,-359,-565,110,12,153,100),
                g(-253,-108,-479,80,28,140,98),g(-64,-338,-639,54,20,106,38));
        add(Style.MAUL,2.53f,7,g(62,-287,-666,-53,34,111,0),
                g(456,123,-445,-72,-20,94,20),g(301,66,-641,-83,18,94,67),
                g(18,-98,-794,4,81,153,93),g(-322,-388,-517,135,19,133,100),
                g(-269,-169,-510,89,18,112,96),g(-103,-419,-689,47,25,102,27));
        add(Style.DAGGER,1.39f,2,g(235,-184,-500,32,20,138,0),
                g(434,-69,-373,63,35,126,0),g(241,-148,-576,24,69,119,0),
                g(-19,3,-869,16,86,131,0),g(-161,33,-758,49,51,154,0),
                g(-238,-86,-580,78,31,151,0),g(32,-264,-523,48,45,129,0));
        add(Style.THRUST,1.93f,3,g(302,-228,-576,27,55,126,0),
                g(403,-121,-394,64,61,107,0),g(235,-109,-655,63,78,114,0),
                g(27,-39,-892,42,87,120,0),g(-7,-54,-948,39,85,121,0),
                g(73,-118,-761,29,83,110,0),g(242,-270,-558,32,64,116,0));
        add(Style.FIST,1.41f,0,g(208,-138,-467,31,42,63,0),
                g(416,19,-362,24,23,42,0),g(235,86,-590,23,57,24,0),
                g(-30,38,-817,19,84,11,0),g(-212,15,-721,49,71,4,0),
                g(-216,-86,-552,66,57,19,0),g(24,-200,-491,57,50,45,0));
    }

    private static void add(Style s,float width,float tail,Grip ready,Grip load,Grip lead,Grip hit,Grip pass,Grip hang,Grip low) {
        Arc normal=new Arc(load,lead,hit,pass,hang,low);
        boolean wide=s.wide(), two=wide || s.longGrip();
        Arc reply,finish,heavy;
        if (s==Style.FIST) {
            // The renderer selects the other arm for the jab.
            reply=new Arc(g(303,-98,-407,18,46,42,0),g(173,-64,-635,17,66,23,0),
                    g(32,-5,-874,11,86,5,0),g(-49,-12,-812,18,84,8,0),
                    g(29,-95,-685,27,67,26,0),g(151,-178,-532,32,51,51,0));
            finish=new Arc(g(344,-255,-414,37,30,55,0),g(228,-218,-642,17,55,55,0),
                    g(-18,-21,-862,8,65,61,0),g(-85,174,-678,2,35,57,0),
                    g(-112,86,-501,21,29,53,0),g(79,-97,-507,33,31,62,0));
            heavy=new Arc(g(492,70,-347,30,27,28,0),lead,hit,g(-288,-56,-698,75,68,1,0),
                    g(-278,-101,-535,67,48,16,0),low);
        } else if (s.point()) {
            reply=s==Style.THRUST
                    ? new Arc(g(327,-233,-407,40,74,105,0),g(190,-168,-663,39,75,114,0),
                            g(18,-46,-895,7,86,118,0),pass,hang,low)
                    : new Arc(g(-347,-136,-453,-52,11,104,0),g(-200,-41,-617,59,49,77,0),
                            g(13,-20,-792,-2,81,8,0),g(308,-47,-633,-74,42,28,0),
                            g(403,-151,-461,-65,14,66,0),g(285,-274,-502,1,33,122,0));
            finish=new Arc(g(286,166,-389,39,37,124,0),g(195,91,-623,27,61,114,0),
                    g(6,-31,-932,14,86,110,0),g(-68,-97,-897,26,93,116,0),
                    g(45,-139,-770,43,81,110,0),low);
            heavy=new Arc(g(447,112,-396,52,35,126,0),finish.lead,finish.hit,finish.pass,finish.hang,low);
        } else {
            // Start the return cut on the braking shoulder. Lift from the low outside line
            // and roll the blade over so that its edge, not its spine, leads to the right.
            int assist=two || s.blunt() ? 100 : 0;
            reply=new Arc(g(-420,-187,-455,101,9,57,assist),g(-280,-135,-637,93,43,58,assist),
                    g(19,-56,-789,-4,82,two ? 8 : 13,assist),
                    g(457,wide ? -69 : 12,-552,-74,24,35,assist),
                    g(340,-45,-474,-50,13,74,assist),g(214,-313,-607,-12,46,98,two ? 52 : 16));
            finish=new Arc(g(324,197,-426,-32,-10,91,assist),g(157,143,-625,-38,24,93,assist),
                    g(0,-55,-788,4,83,123,assist),g(-243,-371,-625,143,32,138,assist),
                    g(-245,-231,-528,108,36,144,assist),low);
            // A heavy release winds beyond the screen border before the downstroke.
            Arc chop=new Arc(g(394,242,-394,-46,-24,99,wide ? 43 : 100),
                    g(202,144,-609,-48,17,100,wide ? 83 : 100),
                    g(-9,-72,-818,2,84,wide ? 130 : 122,100),
                    g(-251,-411,-606,141,20,139,100),
                    g(-283,-235,-510,113,22,137,100),g(-38,-397,-652,66,49,120,47));
            heavy=s.blunt() || s.longGrip()
                    ? new Arc(chop.load.reverse(),chop.lead.reverse(),chop.hit.reverse(),
                            chop.pass.reverse(),chop.hang.reverse(),g(129,-355,-613,-39,53,92,44))
                    : chop;
        }
        tracks.put(s,new Track(ready,width,tail,normal,reply,finish,heavy));
    }

    static Grip idle(Style s) { return tracks.get(s).ready; }
    private static float ease(float v) { return CombatHands.ease(v); }
    static float tail(Style s,Motion m) {
        return m.action()==Action.LIGHT && m.combo()!=2 ? tracks.get(s).tail : 0;
    }

    private static Grip spinLoad(Style s) {
        if (s==Style.FIST) return g(405,46,-407,35,13,42,0);
        if (s.point()) return g(408,91,-449,-34,21,131,0);
        if (s.wide() || s.longGrip()) return g(390,-98,-466,-109,-4,79,35);
        return g(-369,68,-509,58,15,73,100);
    }

    private static Grip charge(Style s,Track track,int combo,float t,Grip entry) {
        if (t<=0) return entry;
        Grip high=track.heavy.load;
        Grip set;
        if (s==Style.FIST || s.point()) set=high.to(track.ready,.38f);
        else if (s.wide()) set=g(234,-113,-574,-85,6,101,11);
        else if (s.blunt() || s.longGrip()) set=g(-285,51,-509,29,6,71,100);
        else set=g(271,57,-498,-12,2,117,100);
        // Do not pre-commit a short tap to the heavy side. A buffered backhand can
        // stay on its own shoulder until the player actually holds the button.
        Grip prep=combo==1 ? track.reply.load : combo==2 ? track.finish.load : track.normal.load;
        Grip start=entry.to(prep,.25f);
        if (t<2) return entry.to(start,ease(t/2));
        if (t<Melee.HEAVY_TICKS) return start.to(set,ease((t-2)/(Melee.HEAVY_TICKS-2)));
        if (t<=13) return set.to(high,ease((t-Melee.HEAVY_TICKS)/6)*.38f);
        Grip last=spinLoad(s);
        float u=ease((t-13)/(Melee.SPIN_TICKS-13f));
        Grip moving=set.to(high,.38f).to(last,u);
        if (set.x*last.x>0) return moving;
        float dip=4*u*(1-u);
        return new Grip(moving.x,moving.y-.41f*dip,moving.z-.13f*dip,moving.roll,
                Mth.lerp(dip,moving.pitch,78),moving.twist,moving.join);
    }

    private static Grip spin(Style s,Track track,Motion m,float age) {
        float c=m.contact(), end=c+m.sweep();
        Grip start=spinLoad(s);
        boolean two=s.wide() || s.longGrip();
        Grip draw=two ? g(338,-87,-542,-99,31,79,79) : g(360,113,-468,-49,26,118,0);
        Grip first=g(87,-118,-781,-58,66,s==Style.FIST ? 25 : 116,two ? 96 : 0);
        Grip mid=g(-64,-151,-852,4,80,s==Style.FIST ? 15 : 178,two ? 100 : 0);
        Grip last=g(-170,-86,-755,71,59,s==Style.FIST ? 39 : 226,two ? 100 : 0);
        float a=c*.58f, centre=(c+end)*.5f, b=end+(m.duration()-end)*.38f;
        Grip trail=s==Style.FIST ? track.normal.hang : g(-382,-134,-511,101,19,176,two ? 80 : 0);
        if (age<a) {
            Grip grip=curve(age,-1,start,0,start,a,draw,c,first);
            if (start.x*draw.x>=0) return grip;
            float dip=Mth.sin(age/a*Mth.PI);
            return new Grip(grip.x,grip.y-.42f*dip*dip,grip.z-.1f*dip,grip.roll,
                    Mth.lerp(dip,grip.pitch,76),grip.twist,grip.join);
        }
        if (age<c) return curve(age,0,start,a,draw,c,first,centre,mid);
        if (age<centre) return curve(age,a,draw,c,first,centre,mid,end,last);
        if (age<end) return curve(age,c,first,centre,mid,end,last,b,trail);
        float low=Mth.lerp(.65f,b,m.duration());
        if (age<b) return curve(age,centre,mid,end,last,b,trail,low,track.normal.returnLow);
        if (age<low) return curve(age,end,last,b,trail,low,track.normal.returnLow,m.duration(),track.ready);
        return curve(age,b,trail,low,track.normal.returnLow,m.duration(),track.ready,m.duration()+1,track.ready);
    }

    /** Samples the same arc in first and third person. Time is in fractional game ticks. */
    static Grip strike(Style s,Motion m,float age,Grip entry) {
        Track track=tracks.get(s);
        if (m.action()==Action.CHARGE) return charge(s,track,m.combo(),age,entry);
        if (m.action()==Action.SPIN) return spin(s,track,m,age);
        if (!m.action().strike()) return track.ready;
        boolean power=m.action()==Action.POWER;
        Arc arc=power ? track.heavy : m.combo()==1 ? track.reply : m.combo()==2 ? track.finish : track.normal;
        Grip start=charge(s,track,m.combo(),m.held(),entry);
        float c=m.contact(), end=m.duration()+tail(s,m);
        float width=Math.min(c*.63f,track.crossing*(power ? 1.12f : 1));
        float a=c-width, b=c-width*.48f;
        float d=c+width*.73f, e=c+(end-c)*.49f, f=c+(end-c)*.77f;
        if (age<a) return curve(age,-1,start,0,start,a,arc.load,b,arc.lead);
        if (age<b) return curve(age,0,start,a,arc.load,b,arc.lead,c,arc.hit);
        if (age<c) return curve(age,a,arc.load,b,arc.lead,c,arc.hit,d,arc.pass);
        if (age<d) return curve(age,b,arc.lead,c,arc.hit,d,arc.pass,e,arc.hang);
        if (age<e) return curve(age,c,arc.hit,d,arc.pass,e,arc.hang,f,arc.returnLow);
        if (age<f) return curve(age,d,arc.pass,e,arc.hang,f,arc.returnLow,end,track.ready);
        return curve(age,e,arc.hang,f,arc.returnLow,end,track.ready,end+1,track.ready);
    }

    // The support hand reaches first. On release it clears the path of the striking arm.
    static float reach(Style s,Motion m,float age) {
        if (m.action()==Action.CHARGE) return ease(age/3.4f);
        if (!m.action().strike()) return 0;
        float t=Mth.clamp(age/m.contact(),0,1);
        float raised=Mth.lerp(ease(t/.46f),ease(m.held()/3.4f),1);
        return raised*(1-ease((t-.53f)/.47f));
    }

    static float drive(Style s,Motion m,float age) {
        if (m.action()==Action.SPIN) return m.turn(age);
        float span=Math.min(m.contact()*.63f,tracks.get(s).crossing*(m.action()==Action.POWER ? 1.12f : 1));
        return ease(.5f+.5f*(age-m.contact())/span);
    }
}
