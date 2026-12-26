"""Performance keys are in seconds relative to frame 639 of the supplied clip."""
from rig import *

# pelvis xyz, torso pitch/yaw/roll, neck pitch/yaw/roll relative to shoulders, mouth
ACT=[
(0,0,.82,0, 20,-24,17, 10,-6,14,10),
(.38,0,.80,.01, 27,-22,15, 12,-3,13,7),
(.88,.01,.79,.01, 28,-27,16, 15,1,9,12),
(1.13,.01,.769,0, 36,-32,13, 4,27,3,9),
(1.32,.01,.82,0, 17,-18,13, -12,19,-4,12),
(1.40,0,.82,-.02, 9,-11,8, -18,14,-6,17),
(1.48,0,.8,-.048, 14,-18,12, -10,9,18,28),
(1.60,0,.79,.018, 25,-14,12, 7,4,0,10),
(1.73,0,.79,.041, 30,-11,10, 13,3,-5,9),
(2.09,.013,.79,.027, 27,-12,13, 12,5,9,11),
(2.29,.035,.78,.023, 36,-15,14, 19,-2,19,10),
(2.36,.041,.77,.042, 37,-17,15, 16,-1,18,9),
(2.46,.015,.826,-.021, 8,-9,6, -18,1,4,29),
(2.55,.01,.836,-.044, -3,-10,6, -39,-8,2,21),
(2.67,.01,.826,-.046, 0,-10,8, -36,-5,3,18),
(2.86,.014,.82,-.063, 1,-12,6, -37,-3,4,18),
(2.99,.02,.817,-.045, 9,-9,4, -17,0,-2,20),
(3.09,.036,.824,-.045, 5,8,-5, -19,7,-8,23),
(3.23,.044,.82,-.115, -6,12,-12, -14,9,-10,25),
(3.46,.055,.79,-.147, -8,9,-10, 6,-2,-7,16),
(3.61,.043,.63,-.14, 4,2,-3, 13,1,4,23),
(3.79,.01,.39,-.10, 13,-15,11, 11,1,6,23),
(4.04,-.09,.24,-.07, 19,-31,39, 9,5,4,17),
(4.26,-.19,.231,-.01, 11,-42,82, 3,-3,0,19),
(4.32,-.204,.206,.01, 8,-50,91, 5,-1,-1,18),
(4.40,-.205,.21,.018, 7,-47,87, 5,0,1,16),
(4.56,-.216,.205,.02, 6,-49,89, 5,-1,0,18),
(5,-.218,.205,.02, 6,-49,89, 5,-1,0,18)]
# camera xyz, pitch down, yaw left, screen roll, vertical lens
CAM=[
(0,-.11,1.62,2.95,16,.0,1,66),(.3,-.09,1.625,2.84,15,0,-1,63),
(.78,-.097,1.59,2.69,14,1,1,63),(.94,-.096,1.58,2.46,12.5,2,3,64),
(1.12,-.19,1.575,2.12,14,1,4,65),(1.30,-.178,1.60,1.79,8,0,3,64),
(1.40,-.088,1.59,1.48,3,1,6,60),(1.46,-.124,1.56,1.50,2,2,9,61),
(1.63,-.15,1.59,1.62,9,1,1,63),(1.80,-.139,1.57,1.62,10,-2,-1,62),
(2.09,-.135,1.585,1.62,12,0,2,62),(2.30,-.119,1.63,1.685,23,0,6,64),
(2.366,-.105,1.61,1.68,22,1,8,65),(2.47,-.071,1.56,1.34,2,4,-6,58),
(2.55,-.063,1.56,1.31,-4,3,-9,57),(2.67,-.07,1.575,1.34,-3,1,-4,57),
(2.9,-.071,1.576,1.34,-2,1,-5,57),(3.01,-.066,1.57,1.38,0,-1,-3,61),
(3.12,-.02,1.62,1.61,6,-1,-14,67),(3.23,.014,1.62,1.88,7,-3,-6,65),
(3.38,.022,1.59,2.08,7,-1,-11,64),(3.62,.012,1.616,2.32,6,1,-1,63),
(3.86,.002,1.6,2.48,6,2,2,63),(4.27,.01,1.60,2.52,6,1,-1,63),
(4.53,.04,1.62,2.51,28,-4,1,63),(4.76,-.04,1.59,2.44,32,3,1,63),
(5,-.06,1.61,2.43,30,4,0,63)]

def pose(t):
    p=curve(t,ACT)
    body=tr(*p[:3])@R(*p[3:6])
    head=body@tr(0,.678,.022)@R(*p[6:9])
    return body,head,p[9]

def contact(head):
    return at(head,-.018,-.01,.164)

def camera(t):
    c=curve(t,CAM)
    for beat,amp,decay in [(1.38,2,13),(2.423,2.4,12),(3.045,2.7,11),(4.31,.5,14)]:
        d=t-beat
        if d>=0:
            f=amp*exp(-decay*d)
            c[:6]+=f*v(.007*sin(86*d),.009*sin(105*d),.011*sin(51*d),
                        sin(93*d),.65*sin(73*d),1.2*sin(63*d))
    c[0]+=.005*sin(t*11)
    c[1]+=.003*sin(t*13)
    c[3]+=.21*sin(t*9)
    c[5]+=.22*sin(t*15)
    rot=R(z=c[5])@R(x=c[3])@R(y=-c[4])
    return c,rot@tr(*-c[:3])

def enemy(t,out):
    body,head,jaw=pose(t)
    out['body']=body
    out['head']=head
    out['jaw']=head@tr(0,.032,.018)@R(jaw)
    out['wound']=head@tr(-.015,.015,.215)@scale(fade(t,1.39,1.57))
    arm,elbow,splay,reach=curve(t,[(0,24,20,5,0),(.8,39,18,4,0),(1.3,20,32,9,0),
        (1.49,5,11,15,1),(1.72,36,21,8,5),(2.25,41,18,5,7),(2.55,-10,20,27,5),
        (2.89,-4,27,20,14),(3.23,-19,33,35,19),(3.49,-9,12,22,8),
        (3.78,-28,41,11,19),(4.04,-48,39,16,11),(4.34,-18,15,23,0),(5,-13,14,23,0)])
    for s in (-1,1):
        a=body@tr(.303*s,.56,0)@R(-arm+s*reach-8,3*s,s*(splay+5))
        # Settle the lower arm along the ground when the torso falls onto its side.
        rest=tr(*at(body,s*.16,.53,.08))@R(89,-s*53,0)
        rest[1,3]=.135 if s<0 else .44
        k=fade(t,3.91,4.30)
        a=a*(1-k)+rest*k
        out['arm'+str(s)]=a
        out['elbow'+str(s)]=a@tr(0,-.319,0)@R(-elbow*(1-k),0,6*s)
        hip=at(body,s*.118,0,0)
        # Plant both soles, solve the knee, then let the feet skid as the body tips.
        slip=fade(t,3.84,4.37)
        hip[1]=max(.127,hip[1])
        ankle=v(.199*s,.122,-.045*s-.01)*(1-slip)+v(.391+.066*s,.123,.19+.159*s)*slip
        delta=ankle-hip
        axis=unit(delta)
        pole=v(.22*s+.35*slip,.26*slip,1.)
        bend=unit(pole-axis*np.dot(axis,pole))
        distance=np.linalg.norm(delta)
        a,b=.401,.306
        along=(a*a-b*b+distance*distance)/(2*distance)
        along=min(along,distance*.69)
        height=sqrt(max(.0004,a*a-along*along))
        joint=hip+axis*along+bend*height
        joint[1]=max(.113,joint[1])
        right=unit(np.cross(bend,axis))
        out['thigh'+str(s)]=frame(hip,hip-joint,right)@scale(1,np.linalg.norm(hip-joint)/a,1)
        out['shin'+str(s)]=frame(joint,joint-ankle,right)@scale(1,np.linalg.norm(joint-ankle)/b,1)
        out['boot'+str(s)]=tr(*ankle)@R(0,13*s+slip*72,0)@tr(0,.3,0)
    return head

def hands(t,out,view,head):
    eye=np.linalg.inv(view)
    # Wrist offsets in camera space for guard, wind-up and recovery.
    x,y,z,dx,dy,dz,twist=curve(t,[
        (0,.52,-.38,-.66,-.32,.66,-.52,29),(.28,.447,-.259,-.72,-.28,.435,-.84,66),
        (.74,.385,-.226,-.70,-.49,.36,-.66,4),(.97,.427,-.24,-.68,-.44,.37,-.71,-8),
        (1.14,.45,-.24,-.71,-.31,.34,-.86,36),(1.29,.295,-.315,-.605,-.37,.45,-.80,42),
        (1.41,.06,-.26,-.81,-.295,.63,-.74,15),(1.56,.04,-.28,-.78,-.246,.615,-.78,4),
        (2.28,.036,-.261,-.74,-.29,.58,-.78,8),(2.38,.075,-.256,-.73,-.22,.63,-.79,6),
        (2.48,.024,-.17,-.86,-.245,.863,-.605,8),(2.89,.046,-.17,-.852,-.26,.896,-.58,10),
        (3.0,.016,-.253,-.79,-.22,.70,-.68,10),(3.11,.12,-.33,-.53,-.42,.68,-.62,-5),
        (3.28,.52,-.429,-.47,-.64,.44,-.65,12),(3.45,.62,-.36,-.49,-.53,.33,-.75,66),
        (3.62,.53,-.43,-.46,-.49,.44,-.66,73),(3.80,.4,-.30,-.694,-.51,.39,-.68,21),
        (3.955,.353,-.25,-.71,-.62,.31,-.66,-6),(4.25,.376,-.26,-.701,-.59,.34,-.66,2),
        (4.54,.388,-.227,-.66,-.52,.39,-.69,-7),(5,.381,-.255,-.69,-.57,.36,-.66,3)])
    direct=unit(eye[:3,:3]@v(dx,dy,dz))
    raised=fade(t,2.36,2.472)*(1-fade(t,2.90,3.026))
    direct=unit((1-raised)*direct+raised*(head[:3,:3]@v(-.48,.88,-.012)))
    lock=fade(t,1.22,1.396)*(1-fade(t,3.0,3.214))
    depth,=curve(t,[(1.22,.69),(1.395,.44),(1.46,.376),(1.78,.404),(2.30,.442),
        (2.38,.428),(2.47,.255),(2.72,.261),(2.98,.252),(3.11,.55),(3.214,.69)])
    pos=at(eye,x,y,z)*(1-lock)+(contact(head)-direct*depth)*lock
    grip=frame(pos,direct)@R(y=twist)
    out['grip']=grip
    out['fresh']=grip if t>1.385 else scale(0)
    wrist=at(grip,.022,-.042,.062)
    out['rightArm']=segment(at(eye,.383,-.485,-.06),wrist)
    out['armSpatter']=out['rightArm'] if t>2.555 else scale(0)
    swing=sum((45 if b==3.04 else 28)*sin((t-b)*18)*exp(-4*(t-b)) for b in [.07,1.3,2.42,3.04,3.8] if t>b)
    out['coin']=tr(*at(grip,-.079,.158,.012))@R(7+12*sin(9*t),40*sin(11*t),swing-13+7*sin(7*t))
    lx,ly,lz,tilt,curl=curve(t,[(0,-.25,-.49,-.46,28,20),(.52,-.29,-.395,-.55,21,22),
        (.93,-.27,-.346,-.55,21,17),(1.12,-.29,-.208,-.65,28,5),
        (1.22,-.34,-.217,-.64,34,13),(1.39,-.49,-.51,-.4,13,35),
        (3.50,-.45,-.53,-.42,15,33),(3.84,-.26,-.304,-.514,30,18),
        (4.1,-.267,-.27,-.546,22,17),(4.54,-.25,-.282,-.527,24,16),(5,-.26,-.286,-.53,22,19)])
    palm=eye@tr(lx,ly,lz)@R(tilt+9,-49,-27)
    out['left']=palm
    out['leftArm']=segment(at(eye,-.45,-.46,-.07),at(palm,0,0,.061))
    for i in range(4):
        out['digit'+str(i)]=palm@tr((i-1.5)*.037,0,-.064)@R(-curl-i*3,(1.5-i)*6,0)@scale(1,1,[.77,.94,1,.91][i])
    out['digit4']=palm@tr(.062,-.021,.034)@R(-41,-52,0)@scale(1.12,1,.81)

def drops():
    rng=random.Random(2188)
    for start,num,speed,direction in [(1.39,98,1.09,-.4),(1.53,27,.63,0),(2.43,156,1.61,-1),
                                      (2.54,31,.95,-.5),(3.05,273,2.45,-1),(3.18,48,1.55,.2)]:
        for j in range(num):
            birth=start+rng.random()**2*.216
            origin=contact(pose(birth)[1])+v(-.018,.016,.044)
            vel=v(rng.gauss(direction,.87),rng.gauss(.45,.8),rng.uniform(.25,1.51))*speed*rng.uniform(.35,1.12)
            if j%6==0: vel[0]*=-1
            yield birth,origin,vel,(.0025+.010*rng.random()**2),rng.randrange(5),rng.uniform(.31,.79)

SPRAY=list(drops())

def ribbons(t,trail):
    # Short linked filaments separate into smaller droplets as they stretch.
    for start,count,side,force in [(1.404,4,-1,1.21),(2.455,6,-1,1.7),(3.064,16,-1,2.6)]:
        for j in range(count):
            birth=start+.009*j
            d=t-birth
            if d<0 or d>.38:continue
            org=contact(pose(birth)[1])+v(-.038,.012,.072)
            vel=force*v(side*(.32+.59*sin(j*41.4)**2),.38+.57*cos(j*1.83),.28+.42*sin(1.7*j)**2)
            prev=org
            for i in range(1,9):
                dt=d*i/8
                pt=org+vel*dt+v(.018*sin(i*2+j)*dt*4,-6*dt*dt,.007*sin(2*i)*dt)
                loss=fade(d,.095+.009*i,.22+.019*i)
                radius=(.009+.005*sin(j*4+i))*(1-loss)
                if radius>.0008 and d>.0005:
                    trail.append(('drop'+str(j%4),frame((prev+pt)/2,pt-prev)@scale(radius,np.linalg.norm(pt-prev)*(1.09-loss),radius)))
                prev=pt
    # Decals only grow after the corresponding splashes have landed.
    for j in range(78):
        q=fade(t,3.61+j*.024,3.91+j*.025)
        if q==0:continue
        size=(.014+.045*sin(j*7)**4)*q
        trail.append(('drop'+str(j%4),tr(-.74+.45*sin(j*14),.009,.13+.43*cos(3.21*j))@R(y=j*27)@scale(size,.003,size*1.53)))
def sample(t):
    c,view=camera(t)
    out={}
    head=enemy(t,out)
    hands(t,out,view,head)
    trail=[]
    for birth,start,speed,size,index,life in SPRAY:
        d=t-birth
        if d<0 or d>life: continue
        pos=start+d*speed+v(0,-4.5*d*d,0)
        if pos[2]>c[2]-.25: continue
        r=size*(1-fade(d,life*.55,life))
        velocity=speed-v(0,9*d,0)
        if pos[1]<0:
            m=tr(pos[0],.006,pos[2])@scale(2*r,.004,2*r)
        else:
            m=frame(pos,velocity)@scale(r,r+.0024*np.linalg.norm(velocity),r)
        trail.append(('drop'+str(index),m))
    ribbons(t,trail)
    return c,view,list(out.items())+trail
