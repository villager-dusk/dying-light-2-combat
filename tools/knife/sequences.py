"""World-space contact keys for the supplied footage. Export camera, six actor
parts, grip, both player arms and the kicking leg at 60 Hz. No video assets."""
import gzip
import struct
import sys
import long_axe
from rig import *

# family, reach from grip to working end, lateral cut, vertical slope, roll, first beat
TAKES = {
    'knuckles': ('fist', 0.125, .30, .00, 0, 1.46),
    'machete': ('slice', 0.741, .78, .46, 35, 1.97),
    'axe': ('short', 0.697, .54, .73, 62, 1.68),
    'club': ('short', 0.611, .86, -.22, 5, 1.73),
    'mace': ('short', 0.655, .66, .16, 20, 1.64),
    'hammer': ('short', 0.623, .38, .85, 72, 1.52),
    'long_club': ('long', 1.18, .81, .15, 9, 1.43),
    'longsword': ('long', 1.245, .65, .48, 38, 1.54),
    'long_axe': ('haft', long_axe.REACH, 0, 0, 0, .25),
    'greataxe': ('heavy', 1.313, .65, .48, 73, .84),
    'great_mace': ('heavy', 1.344, .42, .79, 16, .84)
}

def bone(origin,rot):
    flip=np.diag([1.,-1.,-1.])
    m=flip@rot[:3,:3]@flip
    a=np.arctan2(m[2,1],m[2,2])
    b=np.arcsin(np.clip(-m[2,0],-1,1))
    c=np.arctan2(m[1,0],m[0,0])
    return np.r_[16*(flip@origin+v(0,1.501,0)),a,b,c]

def blend(a,b,f):
    return a+(b-a)*f

def bake(name,t):
    family,length,side,slope,twist,beat=TAKES[name]
    if family=='haft':
        c,bones,grip,re,right,le,left=long_axe.take(t,bone)
        return pack_pose(c,bones,grip,limb(re,right),limb(le,left),tr(0,-3,0))
    fist,short,long,heavy=[family==i for i in ('fist','short','long','heavy')]
    slice_cut=family=='slice'
    down=beat+.27
    # Target moves in actor space. Contact points derive from this rigid frame.
    if slice_cut:
        # Staggered left, pulled across to the right by the first draw cut,
        # then upright at the second contact. Hold the transfer pose for late ticks.
        actor=[(.78,.04,.73,.01,18,-11,12,8,-5),
               (1.64,.055,.68,.06,30,-32,14,9,-12),
               (1.85,.05,.65,.04,35,-31,11,8,-9),
               (1.97,-.025,.71,.02,15,-6,4,6,0),
               (2.10,.07,.67,.015,20,28,-19,-6,16),
               (2.34,.09,.58,.06,43,23,-21,16,13),
               (2.51,.08,.565,.05,46,20,-17,12,8),
               (2.78,.04,.66,0,26,8,-13,9,2),
               (2.93,.04,.71,0,13,-3,-10,2,-5),
               (3.05,-.026,.75,0,5,-6,1,-3,3),
               (3.105,-.076,.74,-.045,-6,13,-9,-10,23),
               (3.75,-.076,.74,-.045,-6,13,-9,-10,23)]
    elif fist:
        actor=[(.32,0,.75,0,18,-8,5,5,0),(.64,0,.76,0,2,5,-4,-9,0),
               (.87,-.025,.68,.06,25,-4,6,21,2),(1.4,-.04,.69,.07,21,-6,5,12,4),
               (1.54,-.12,.73,-.04,12,32,19,-18,44),(1.78,-.09,.69,.03,20,17,10,15,20),
               (2.41,-.045,.65,.08,32,8,8,20,-8),(2.85,0,.76,.025,4,5,1,-21,-8)]
    elif heavy:
        actor=[(.74,0,.74,0,20,16,6,9,-5),(.94,.01,.77,-.18,-11,4,-7,-20,0),
               (1.32,.04,.73,-.37,4,-18,-9,18,-12),(1.90,.025,.75,-.35,4,-16,0,4,7),
               (2.13,.025,.74,-.32,6,0,0,2,0),(2.25,-.12,.68,-.34,16,22,side*32,9,27),
               (2.76,-.11,.66,-.27,18,24,side*34,16,13),(3.0,-.08,.69,-.21,15,18,17,9,8)]
    else:
        fold=51 if long else 33
        actor=[(beat-.1,0,.75,0,12,-18,4,2,6),(beat+.1,-.09,.685,-.03,29,33,side*32,17,24),
               (down,-.16,.61,.035,fold,39,21,14,18),
               (2.37,-.135,.59,.045,fold-5,17,16,11,4),
               (2.82,-.06,.68,.005,31 if long else 10,-5,-6,7,-7)]
    actor.insert(0,(0,0,.75,0,14,-20,9,9,7))
    if not slice_cut:
        actor += [(3.05,-.052,.707,0,20 if long or heavy else 9,4,5,-4,-8),
                  (3.21,.115,.69,-.14,-11 if not long else 43,-31,-24,-21,-22),
                  (3.57,.21,.45,-.27,15,-23,-51,7,15),(4.28,.35,.20,-.21,10,-25,-86,8,6)]
    p=curve(t,actor)
    if long or short:
        # The first blow carries the shoulder past the centre line. A grounded
        # overhead victim stays folded until the raised weapon starts descending.
        fold=fade(t,beat,down)*(1-fade(t,2.52,2.94))
        p[3]+=fold*(7+3*slope)
        p[4]-=fold*(29 if long else 9)
        p[5]+=fold*(11 if long else -33)
        if long:
            crouch=fade(t,beat+.06,down)*(1-fade(t,3.10,3.32))
            p[1]-=.19*crouch
            p[2]-=.28*crouch
            p[3]-=19*fade(t,2.42,2.82)*(1-fade(t,2.86,3.05))
    if heavy:
        step=fade(t,.84,1.17)*(1-fade(t,2.90,3.23))
        p[2]-=.18*step
        p[4]+=12*fade(t,2.14,2.32)*(1-fade(t,2.88,3.12))
    if fist:
        wrench=fade(t,.65,.94)*(1-fade(t,1.25,1.46))
        p[5]+=wrench*14
        p[6]+=wrench*9
    body=tr(*p[:3])@R(*p[3:6])
    neck=at(body,0,.74,0)
    head=tr(*neck)@R(*p[3:6])@R(p[6],p[7],0)
    face=at(head,0,.19,.226)
    throat=at(head,0,.045,.145)
    bones=[bone(neck,head),bone(neck,body)]
    for s in (-1,1):
        flail=curve(t,[(0,48,6),(.65,20,9),(beat-.05,22,11),(beat+.17,64,34),
                      (2.46,14,11),(3,21,8),(3.18,74,41),(3.48,6,28)])
        shoulder=at(body,.3125*s,.615,0)
        if slice_cut:
            lift=fade(t,2.96,3.11)
            flail=blend(flail,v(49,46) if s<0 else v(9,13),lift)
        rot=body@R(-flail[0]+12*s*sin(4*t),s*14,s*flail[1])
        bones.append(bone(shoulder,rot))
    for s in (-1,1):
        hip=at(body,.12*s,0,0)
        foot=v(.19*s,.025,p[2]*.68-.09*s)
        bones.append(bone(hip,frame(hip,hip-foot)))
    # A dolly, roll and field of view ride the wind-up. Short impulses settle independently.
    distance=1.22 if fist else 1.86 if short else 2.13 if long else 1.88
    cam=[(0,0,1.62,2.6,12,0,0,67),(.33,-.06,1.605,2.13,10,-1,-3,66)]
    if slice_cut:
        # x,y,z, pitch, yaw, roll, FOV. Pull back after the blade clears,
        # stay high on the flying head, then settle on the falling torso.
        cam += [(1.37,.04,1.62,2.04,13,0,1,66),
                (1.82,-.09,1.56,1.64,14,1,6,65),
                (1.97,-.025,1.56,1.43,6,0,-4,61),
                (2.12,.09,1.61,1.59,12,1,-13,65),
                (2.34,.07,1.68,1.68,26,1,-5,65),
                (2.54,.05,1.66,1.63,23,1,3,63),
                (2.81,-.04,1.56,1.73,10,4,8,66),
                (2.96,-.10,1.54,1.51,6,4,13,63),
                (3.05,-.01,1.55,1.45,3,0,5,61),
                (3.16,.13,1.54,1.86,5,-2,-16,65),
                (3.39,.135,1.54,1.91,5,-2,-15,65),
                (3.63,.065,1.54,2.18,1,0,-5,67),
                (3.88,.01,1.56,2.37,4,1,1,68),
                (4.21,.04,1.59,2.51,11,0,-2,67),
                (4.57,0,1.62,2.54,17,0,0,66),
                (5,0,1.62,2.50,11,0,0,66)]
    elif heavy:
        cam += [(.65,-.16,1.66,1.79,12,3,-5,67),(.84,-.11,1.62,1.52,13,1,-8,70),
                (1.15,.06,1.66,2.03,5,-3,6,68),(1.84,.17,1.69,2.00,5,-4,13,67),
                (2.06,.12,1.66,1.93,5,-2,15,65),(2.16,-.01,1.60,1.72,4,2,-8,61),
                (2.39,-.13,1.59,1.69,6,4,-5,60),(2.93,-.12,1.58,1.70,9,0,-3,61)]
    elif fist:
        cam += [(.63,-.03,1.61,1.21,1,1,4,63),(.92,-.07,1.56,1.08,15,-2,-3,62),
                (1.34,-.09,1.59,1.28,11,-2,9,65),(1.48,-.075,1.54,1.05,12,3,-11,61),
                (1.94,-.10,1.56,1.12,14,2,-4,60),(2.45,-.09,1.62,1.21,20,3,7,63),
                (2.85,.07,1.57,1.16,5,0,10,66)]
    else:
        cam += [(beat-.25,.064,1.61,distance+.21,9,-5,side*18,68),
                (beat+.045,-.063,1.55,distance,12,3,-slope*14-5,61),
                (down,-.17,1.59,distance+.1,27,1,-12,63),
                (2.45,-.08,1.61,distance+.16,24 if long else 13,2,-4,66),
                (2.84,.09,1.69,distance+.04,12 if long else 4,-2,7 if long else -16,68)]
    if not slice_cut:
        cam += [(3.065,.015,1.53,distance-.2,17 if long else 6,3,12 if short else -7,59),
            (3.21,.12,1.54,distance,22 if long else 9,-5,10 if short else -11,64),
            (3.56,.04,1.61,1.94,19,-3,5,67),(4.13,.03,1.63,2.1,34,-4,-3,65),
            (4.58,0,1.62,2.38,31,0,1,64),(5,0,1.62,2.50,15,0,0,66)]
    c=curve(t,cam)
    if fist:
        front=fade(t,.36,.61)*(1-fade(t,3.20,3.60))
        c[2]+=.33*front
        c[1]+=.132*front
        c[3]-=6*front
    if short:
        c[3]-=5*fade(t,.6,1.2)*(1-fade(t,3.15,3.46))
        c[1]+=.11*fade(t,1.2,1.55)*(1-fade(t,3.15,3.46))
    if long:
        back=fade(t,beat-.34,beat+.18)*(1-fade(t,3.19,3.55))
        c[1]+=.23*back
        c[3]-=5*back
        raise_weapon=fade(t,2.50,2.79)*(1-fade(t,2.86,3.065))
        c[3]-=10*raise_weapon
        c[3]+=15*fade(t,2.92,3.12)*(1-fade(t,3.19,3.48))
        c[2]-=.29*raise_weapon
        first=fade(t,beat-.3,beat)*(1-fade(t,beat+.07,beat+.25))
        final=fade(t,2.91,3.04)*(1-fade(t,3.21,3.48))
        c[2]+=.18*first+.27*final
        c[3]+=4.5*first-7*final
    if heavy:
        planted=fade(t,2.01,2.18)*(1-fade(t,2.98,3.28))
        c[3]+=6*planted
        c[2]-=.43*planted
        c[1]-=.07*planted
    beats=[(beat,2.8),(3.05,4.1 if long else 3.3),(3.83,.9)]
    if heavy: beats.append((2.14,4))
    for start,amp in beats:
        d=t-start
        if 0<=d<.5:
            c[:6]+=amp*exp(-12*d)*v(.005*sin(75*d),.009*sin(90*d),.013*sin(53*d),
                                  sin(78*d),.53*sin(71*d),1.27*sin(59*d))
    c[5]+=.45*sin(8*t)
    view=R(z=c[5])@R(x=c[3])@R(y=-c[4])@tr(*-c[:3])
    eye=np.linalg.inv(view)
    # Palm and weapon directions in camera space between world-space contact locks.
    rest=(.355,-.314,-.71,-.23,.83,-.51) if long or heavy else (.365,-.282,-.68,-.28,.78,-.56)
    path=[(0,*rest)]
    if slice_cut:
        # Right hand passes low and left on both wind-ups. The blade trails the
        # hand throughout the pull; never reverse its direction inside the neck.
        path += [(1.41,.45,-.22,-.68,-.32,.88,-.32),
                 (1.68,.49,-.57,-.63,-.77,.13,-.48),
                 (1.84,-.47,-.32,-.88,-.96,-.10,-.31),
                 (1.91,-.18,-.09,-.94,-.96,.04,-.31),
                 (1.97,.46,-.10,-1.03,-.91,.08,-.39),
                 (2.095,.84,-.20,-.90,-.70,.57,-.46),
                 (2.22,.88,-.64,-.68,-.57,.23,-.48),
                 (2.39,.09,-.65,-.62,-.75,.33,-.45),
                 (2.53,-.35,-.35,-.74,-.48,.78,-.38),
                 (2.72,-.59,-.52,-.60,-.81,.11,-.37),
                 (2.885,-.24,-.37,-.83,-.91,-.23,-.37),
                 (2.966,-.014,-.19,-.94,-.93,-.18,-.32),
                 (3.05,.46,-.012,-.99,-.95,-.06,-.30),
                 (3.115,1.08,.06,-.84,-.78,.13,-.49),
                 (3.23,1.31,-.01,-.57,.18,.62,-.37),
                 (3.69,1.18,-.33,-.54,.32,.64,-.34),
                 (3.94,.80,-.72,-.61,.18,.65,-.42),
                 (4.08,.59,-.69,-.68,-.16,.66,-.35),
                 (4.27,.49,-.36,-.68,-.27,.81,-.26),
                 (4.48,.45,-.23,-.69,-.26,.86,-.25)]
    elif fist:
        path += [(.33,.49,-.15,-.57,-.3,.46,-.81),(.67,.21,.02,-.67,-.24,.28,-.95),
                 (1.24,.64,-.24,-.46,-.42,.36,-.85),(1.49,.08,-.07,-.81,-.32,.21,-.92),
                 (1.89,.59,-.17,-.54,-.24,.47,-.85),(2.42,.42,-.37,-.56,-.4,.37,-.84),
                 (2.84,.62,-.21,-.42,-.52,.19,-.85),(3.08,.03,.01,-.79,-.31,.02,-.94)]
    elif heavy:
        path += [(.45,-.14,-.41,-.64,.96,.08,-.18),(.80,-.23,-.445,-.70,.97,.07,-.12),
                 (.97,-.21,-.475,-.71,.96,.10,-.21),(1.32,.21,-.56,-.72,.69,.48,-.51),
                 (1.68,.60,-.41,-.61,.72,.65,-.20),(1.94,.54,-.45,-.68,.46,.83,-.23),
                 (2.03,.33,-.46,-.72,.37,.81,-.47),(2.13,.13,-.47,-.87,.16,.51,-.83),
                 (2.87,.15,-.46,-.84,.11,.62,-.80),(3.13,.46,-.47,-.64,.56,.64,-.52),
                 (3.24,.54,-.39,-.67,.69,.49,-.34)]
    else:
        path += [(beat-.42,.43,-.15,-.62,.24,.87,-.46),
                 (beat-.19,.72,.12,-.46,.39,.78,-.49),
                 (beat,.26,-.19,-.76,-side,.35,-.86),(beat+.19,-.33,-.29,-.77,-.77,-.18,-.68)]
        if long:
            path += [(2.25,-.42,-.47,-.72,-.71,-.31,-.66),(2.44,.12,-.55,-.73,.23,.51,-.81),
                     (2.63,.18,-.12,-.82,.09,.94,-.39),(2.82,.105,.45,-.81,-.49,.83,-.22),
                     (2.91,.085,.49,-.87,-.53,.78,-.34),(3.17,.28,-.38,-.95,-.19,-.40,-.89)]
        else:
            path += [(2.42,-.46,-.32,-.77,-.86,.16,-.45),(2.72,-.20,-.16,-.91,-.79,.37,-.53),
                     (2.87,-.44,.03,-.89,-.61,.45,-.66),
                     (3.05,-.31,-.09,-.89,side,.18,-.66),(3.24,.71,-.23,-.62,.83,-.28,-.51)]
    if not slice_cut:
        path += [(3.41,.63,-.41,-.45,-.16,.35,-.81),(3.89,.32,-.29,-.72,-.72,.29,-.64),
                 (4.18,.32,-.27,-.64,-.54,.48,-.72)]
    path += [(4.74 if slice_cut else 4.6,*rest),(5,*rest)]
    k=curve(t,path)
    palm=at(eye,*k[:3])
    axis=unit(eye[:3,:3]@k[3:])
    def lock(a,b,end,d,aim,vector,reach=length):
        nonlocal palm,axis
        f=fade(t,a,b)*(1-fade(t,end,d))
        vector=eye[:3,:3]@unit(v(*vector))
        axis=unit(blend(axis,vector,f))
        palm=blend(palm,aim-reach*vector,f)
    # Seat the working end against the animated surface; steer the shaft in
    # camera space so the blade crosses the frame rather than pointing into it.
    if slice_cut:
        # The middle of the cutting edge crosses the skin before the tip clears.
        lock(1.90,beat,beat,2.09,at(body,.015,.65,.14),(-.92,.09,-.38),length*.7)
        lock(2.987,3.05,3.05,3.124,at(head,0,.008,.175),(-.947,-.053,-.32),length*.7)
    elif fist:
        lock(.36,.54,.71,.99,at(head,.281,.205,.075),(-.49,.22,-.88))
        lock(1.27,1.46,1.55,1.80,face,(-.84,.10,-.56))
        lock(2.86,3.05,3.13,3.33,face,(-.69,.04,-.77))
    elif heavy:
        edge = .227 if name=='greataxe' else .177
        pry=fade(t,2.22,2.93)
        lock(2.008,2.14,2.985,3.19,at(body,edge,.597-.064*pry,.107),
             (.22-.12*pry,.56+.07*pry,-.81))
    else:
        if long:
            lock(beat-.19,beat,beat+.037,beat+.22,at(body,.04,.65,.124),
                 (.23+.23*side,.425+.11*slope,-.83))
            lock(2.915,3.05,3.095,3.27,at(head,.035,.345,.135),(-.285-side*.13,.50+slope*.09,-.84))
        else:
            lock(beat-.19,beat,beat+.043,beat+.23,at(body,.015,.649,.137),
                 (-.69-.27*side,.27+slope*.37,-.56))
            lock(2.865,3.05,3.085,3.242,throat,(.8+.25*side,.245+.25*slope,-.5))
    roll=twist*.24*sin(3.1*t)+9*sin(7*t)
    if name in ('hammer','greataxe','axe'):
        roll=blend(roll,12.,fade(t,beat-.19,beat)*(1-fade(t,3.12,3.41)))
    grip=frame(palm,axis)@R(y=roll)
    if slice_cut:
        # Camera depth provides a stable basis when the edge is horizontal.
        tilt=curve(t,[(0,76),(1.8,17),(1.97,22),(2.36,69),(2.9,20),
                      (3.05,12),(3.23,24),(3.93,64),(4.45,82),(5,76)])[0]
        grip=frame(palm,axis,eye[:3,2])@R(y=tilt)
    # Animate each elbow independently outside the frustum. Wrist width stays
    # fixed and the forearms come from the edge of the shot even on a cross-cut.
    support=fade(t,.13,.39)*(1-fade(t,3.49,4.08))
    right=palm.copy()
    left=at(eye,-.36,-.39+.095*sin(4*t),-.54)
    re=v(.52,-.45,-.18)
    le=v(-.52,-.45,-.18)
    if slice_cut:
        brace=fade(t,2.81,2.955)*(1-fade(t,3.061,3.19))
        left=blend(at(eye,-.49,-.67,-.51),palm+eye[:3,:3]@v(.125,-.084,.078),brace)
        le=blend(le,v(.21,-.72,-.48),brace)
        re=curve(t,[(0,.55,-.47,-.19),(1.81,.42,-.48,-.37),(1.98,.83,-.34,-.51),
                    (2.39,.54,-.59,-.27),(2.91,.76,-.135,-.47),(3.05,1.03,.04,-.5),
                    (3.22,1.51,-.15,-.19),(3.69,1.42,-.41,-.18),(4.27,.65,-.5,-.18)])
    elif fist:
        grab=fade(t,.25,.53)*(1-fade(t,2.84,3.15))
        left=blend(left,at(head,-.265,.255,.095),grab)
        punch=max(fade(t,1.12,1.43)*(1-fade(t,1.61,1.91)),
                  fade(t,2.64,3.01)*(1-fade(t,3.14,3.34)))
        re=blend(re,v(.84,-.085,-.44),punch)
        le=blend(le,v(-.52,-.45,-.42),grab)
    elif heavy:
        # Left hand anchors the butt, the right slides up for the swing, then
        # chokes down on the return. This uncovers the haft on the planted beat.
        slide=curve(t,[(0,.34),(.81,.52),(1.27,.38),(1.94,.54),
                       (2.17,.49),(2.92,.43),(3.13,.51),(3.71,.34)])[0]
        left=blend(left,at(grip,-.014,.015,.004),support)
        right=blend(right,at(grip,.014,slide,.008),support)
        re=blend(re,v(.79,-.36,-.48),support)
        le=blend(le,v(-.32,-.59,-.43),support)
    elif long:
        overhead=fade(t,2.52,2.81)*(1-fade(t,2.94,3.08))
        spacing=.238 if name=='longsword' else .374
        left=blend(left,at(grip,-.017,spacing,.005),support)
        re=blend(v(.51,-.49,-.37),v(.68,-.34,-.49),overhead)
        le=blend(v(-.46,-.51,-.34),v(-.68,-.34,-.49),overhead)
    else:
        press=fade(t,beat+.17,beat+.45)*(1-fade(t,2.4,2.72))
        left=blend(left,at(body,-.28,.597,.16),press)
        cross=fade(t,beat+.30,2.66)*(1-fade(t,3.01,3.26))
        re=blend(re,v(.675,-.16,-.44),cross)
        brace=fade(t,2.48,2.74)*(1-fade(t,2.88,3.06))
        left=blend(left,palm+eye[:3,:3]@v(.107,-.096,.061),brace)
    def arm(a,b):
        root=at(eye,*a)
        # Swing camera forward onto the forearm without twisting it. Transport
        # the camera's right axis with it, even when the arm is horizontal.
        direction=unit(b-root)
        forward=-eye[:3,2]
        lateral=eye[:3,0]
        half=unit(direction+forward)
        across=lateral-2*np.dot(lateral,half)*half
        return frame(root,direction,across)@scale(.89,np.linalg.norm(b-root)+.041,.89)
    right=arm(re,right)
    left=arm(le,left)
    leg=tr(0,-3,0)
    if heavy:
        q=fade(t,.55,.84)*(1-fade(t,.91,1.23))
        leg=segment(at(eye,.19,-.91,-.27),blend(at(eye,.16,-1.64,-.4),at(body,.054,.42,.178),q),1.11)
    return pack_pose(c,bones,view@grip,view@right,view@left,view@leg)

def limb(root,hand):
    direction=unit(hand-root)
    half=unit(direction+v(0,0,-1))
    return frame(root,direction,v(1,0,0)-2*half[0]*half)@scale(.89,np.linalg.norm(hand-root)+.041,.89)

def pack_pose(c,bones,*poses):
    values=np.concatenate([c[3:7],v(0),c[:3],*bones,*[m[:3].ravel() for m in poses]])
    assert len(values)==92 and np.isfinite(values).all()
    return values

if __name__=='__main__':
    path=ASSET/'motion'
    path.mkdir(exist_ok=True)
    for name in sys.argv[1:] or TAKES:
        frames=np.array([bake(name,i/FPS) for i in range(5*FPS+1)])
        delta=np.linalg.norm(np.diff(frames[:,[47,51,55]],axis=0),axis=1)
        assert delta.max()<.41, (name,delta.max())
        # The client blends adjacent matrices. Guard against collapsing limbs
        # at the halfway sample, where opposing axes cancel most strongly.
        axes=frames[:,44:].reshape(len(frames),4,3,4)[:,:,:,:3]
        axes=axes/np.linalg.norm(axes,axis=2,keepdims=True)
        volume=np.linalg.det(.5*(axes[1:]+axes[:-1]))
        assert volume.min()>.90, (name,volume.min(),np.unravel_index(volume.argmin(),volume.shape))
        data=struct.pack('>4sHH',b'DL2M', FPS,len(frames))+frames.astype('>f4').tobytes()
        out=path/(name+'.bin.gz')
        out.write_bytes(gzip.compress(data,mtime=0))
        print(name,len(frames),round(delta.max(),3),out.stat().st_size)
