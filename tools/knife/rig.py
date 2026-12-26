"""First person study. Right-handed metres, Y up, camera looking down -Z."""
from math import sin, cos, radians, pi, exp, sqrt
from pathlib import Path
import random
import numpy as np

ROOT = Path(__file__).resolve().parents[2]
ASSET = ROOT / 'src/main/resources/assets/dyinglight2_execution'
OUT = ROOT / 'preview'
FPS, LENGTH = 60, 5
v = lambda *args: np.array(args, float)
def unit(a):
    return a / max(1e-9, np.linalg.norm(a))

def tr(x=0,y=0,z=0):
    a=np.eye(4)
    a[:3,3]=x,y,z
    return a

def rot(axis,deg):
    a=np.eye(4)
    i,j=(axis+1)%3,(axis+2)%3
    a[i,i]=a[j,j]=cos(radians(deg))
    a[j,i]=sin(radians(deg))
    a[i,j]=-a[j,i]
    return a

def R(x=0,y=0,z=0):
    return rot(2,z)@rot(1,y)@rot(0,x)

def at(m,x=0,y=0,z=0):
    return m[:3,:3]@v(x,y,z)+m[:3,3]

def scale(x,y=None,z=None):
    return np.diag([x,x if y is None else y,x if z is None else z,1])

def frame(pos,axis,right=(1,0,0)):
    y=unit(axis)
    z=unit(np.cross(right,y))
    x=np.cross(y,z)
    a=tr(*pos)
    a[:3,:3]=np.column_stack((x,y,z))
    return a

def segment(a,b,w=1):
    return frame(a,b-a,(0,0,1) if abs(unit(b-a)[0])>.89 else (1,0,0))@scale(w,np.linalg.norm(b-a),w)

def curve(t,rows):
    # Non-uniform Hermite splines with limited tangents at the planted poses.
    data=np.asarray(rows,float)
    i=np.clip(np.searchsorted(data[:,0],t)-1,0,len(data)-2)
    a,b,c,d=data[[max(i-1,0),i,i+1,min(i+2,len(data)-1)]]
    length=c[0]-b[0]
    u=np.clip((t-b[0])/length,0,1)
    q=(c-b)[1:]
    def slope(l,r):
        p=(r-l)[1:]*length/(r[0]-l[0])
        return np.sign(q)*np.minimum(2*abs(q),np.maximum(0,p*np.sign(q)))
    return b[1:]+q*(3-2*u)*u*u+u*(1-u)*((1-u)*slope(a,c)-u*slope(b,d))

def fade(t,a,b):
    x=max(0,min(1,(t-a)/(b-a)))
    return x*x*(3-2*x)

def rgb(c):
    if type(c)==str:
        return np.array(list(bytes.fromhex(c)))/255.
    return np.asarray(c)

class Mesh:
    def __init__(self):
        self.parts={}
        self.use('set')
    def use(self,name):
        self.part=self.parts.setdefault(name,[])
    def quad(self,pts,color,metal=0):
        p=np.asarray(pts)
        n=unit(np.cross(p[1]-p[0],p[2]-p[0]))
        self.part.append(np.column_stack((p,np.tile(np.r_[n,rgb(color),metal],(4,1)))))
    def box(self,p,s,c,m=None,metal=0):
        pts=CUBE*np.asarray(s)+p
        if m is not None:
            pts=pts@m[:3,:3].T+m[:3,3]
        for ids,k in FACES:
            self.quad(pts[ids],rgb(c)*k,metal)
    def rod(self,a,b,w,c):
        self.box((0,.5,0),(1,1,1),c,segment(v(*a),v(*b),w))

CUBE=np.array([(x,y,z) for z in (-.5,.5) for y in (-.5,.5) for x in (-.5,.5)])
FACES=[([4,5,7,6],1),([1,0,2,3],.90),([0,4,6,2],.95),([5,1,3,7],.93),([2,6,7,3],1.08),([0,1,5,4],.76)]

def character(g):
    rng=random.Random(314)
    B=g.box
    def chips(w,h,z,colors,n,sz=.022,cx=0,cy=0):
        for i in range(n):
            x=round(rng.uniform(-w,w)/sz)*sz
            y=round(rng.uniform(-h,h)/sz)*sz
            B((cx+x,cy+y,z+i*.000025),(sz*rng.choice([1,1,2]),sz,.004),rng.choice(colors))
    skin='788465'
    rotblood=['571e1b','812821','44161b','9e3020','391a17']
    g.use('head')
    B((0,.192,0),(.388,.378,.362),skin)
    B((0,.044,.055),(.321,.105,.27),'6e7357')
    chips(.17,.127,.182,['8d9266','596248','6c794f','49553d','a7a076','424934'],95,.025,0,.165)
    for s in (-1,1):
        B((s*.199,.126,0),(.034,.10,.067),'687350')
        B((s*.097,.174,.19),(.146,.072,.031),'2a3025')
        B((s*.10,.165,.207),(.098,.033,.016),'121914')
        B((s*.099,.171,.217),(.041,.031,.01),'e5dcaa',metal=2)
        B((s*.108,.175,.224),(.014,.017,.007),'fff8cf',metal=2)
        B((s*.1,.215,.2),(.152,.04,.05),'51583e',tr(s*.1,.215,.2)@R(z=s*11)@tr(-s*.1,-.215,-.2))
        B((s*.135,.111,.184),(.087,.042,.024),'889463')
    B((0,.127,.211),(.063,.064,.061),'555741')
    B((0,.062,.195),(.211,.071,.035),'2b1111')
    for i in range(-3,4):
        B((.028*i,.082,.216),(.023,rng.uniform(.011,.03),.018),rng.choice(['d9bf8d','978164','bfa074']))
    g.use('jaw')
    B((0,-.038,.106),(.287,.081,.203),'54593c')
    B((0,-.003,.153),(.219,.019,.116),'4f1717')
    for i in range(-3,4):
        B((.028*i,.011,.20),(.021,.023,.019),'bfa782')
    chips(.116,.023,.209,rotblood,24,.013,0,-.04)
    g.use('head')
    for s in (-1,1):
        chips(.035,.061,.216,rotblood,22,.012,s*.133,.08)
        chips(.034,.026,.212,rotblood,12,.013,s*.152,.226)
    # Folded wool cap with raised ribbing, stitch, seams and a worn badge.
    B((0,.353,-.003),(.433,.183,.415),'555150')
    B((0,.45,-.011),(.363,.048,.354),'615e57')
    B((0,.478,-.02),(.282,.023,.29),'524e48')
    B((0,.299,0),(.457,.12,.439),'393a37')
    B((0,.36,0),(.455,.013,.439),'262827')
    for i in range(-10,11):
        for s in (-1,1):
            c=rng.choice(['655f56','58554d','726b5d','4d4c46'])
            B((i*.021,.298,s*.222),(.015,.112,.012),c)
            B((s*.231,.298,i*.020),(.012,.113,.014),c)
            B((i*.019,.402,s*.206),(.012,.076,.012),c)
    chips(.16,.032,.23,rotblood,21,.011,-.04,.31)
    B((.136,.305,.231),(.069,.07,.01),'372419')
    B((.136,.305,.238),(.051,.052,.007),'bf7b38')
    B((.136,.305,.243),(.025,.021,.006),'482d20',tr(.136,.305,.243)@R(z=45)@tr(-.136,-.305,-.243))
    g.use('body')
    B((0,.32,0),(.464,.613,.278),'485d40')
    B((0,.638,0),(.20,.21,.19),'575d40')
    B((0,.58,-.055),(.52,.156,.32),'364531')
    chips(.207,.236,.141,['394c37','617250','253729','6b7454','34392c'],99,.024,0,.346)
    B((0,.35,.15),(.056,.55,.025),'202c27')
    B((0,.37,.166),(.011,.504,.009),'b99555')
    for s in (-1,1):
        B((s*.144,.431,.15),(.147,.15,.03),'374733')
        B((s*.144,.49,.171),(.154,.046,.028),'677052')
        B((s*.144,.486,.19),(.016,.016,.009),'b39d69')
        B((0,0,0),(.102,.224,.072),'596344',tr(s*.094,.582,.143)@R(z=-s*32))
        B((s*.184,.14,.165),(.095,.14,.056),'323d2d')
    B((0,.063,0),(.486,.085,.306),'392c22')
    B((0,.062,.16),(.10,.059,.017),'89734e',metal=.6)
    chips(.10,.09,.19,rotblood,47,.017,-.06,.526)
    for i in range(6):
        B((rng.uniform(-.14,.09),.45,.196),(.006,rng.uniform(.05,.21),.005),rng.choice(rotblood))
    for s in [-1,1]:
        g.use('arm'+str(s))
        B((0,-.165,0),(.176,.337,.193),'506444')
        B((0,-.273,0),(.189,.068,.203),'384634')
        B((0,-.105,0),(.189,.119,.201),'77503d' if s==1 else '596947')
        chips(.066,.045,.103,rotblood,22,.016,0,-.12)
        B((0,-.204,0),(.182,.03,.20),'a1946c')
        g.use('elbow'+str(s))
        B((0,-.153,0),(.129,.343,.138),'6a7250')
        B((0,-.099,0),(.159,.178,.175),'47583b')
        B((0,-.178,0),(.164,.036,.18),'303e2d')
        chips(.049,.056,.072,rotblood,23,.014,0,-.252)
        B((0,-.372,.023),(.143,.148,.105),'505940')
        for i in range(4):
            B((i*.033-.05,-.47,.055),(.03,.091,.037),'727557',tr(0,-.435,0)@R(-21)@tr(0,.435,0))
        g.use('thigh'+str(s))
        B((0,-.201,0),(.208,.409,.218),'464039')
        B((s*.088,-.175,.0),(.075,.157,.179),'5b5244')
        g.use('shin'+str(s))
        B((0,-.145,0),(.186,.316,.19),'38342f')
        g.use('boot'+str(s))
        B((0,-.319,.04),(.208,.181,.292),'2d2421')
        B((0,-.397,.04),(.218,.044,.31),'19191a')
        for i in range(3):
            B((0,-.28-i*.032,.19),(.149,.012,.01),'857458')
    g.use('wound')
    chips(.063,.048,.004,rotblood,32,.017)
    B((0,0,0),(.082,.054,.018),'4c080b')
    for i in range(8):
        l=rng.uniform(.037,.143)
        B((rng.uniform(-.061,.061),-.5*l,.01),(.006,l,.007),rng.choice(rotblood))

def player(g, vanilla=False):
    B=g.box
    for name in ('left','right'):
        g.use(name+'Arm')
        B((0,.48,0),(.124,1.04,.121),'b67550')
        B((0,.19,0),(.157,.49,.159),'342f2f')
        B((0,.415,0),(.166,.098,.17),'514339')
        B((0,.48,0),(.163,.064,.164),'364053')
        B((0,.90,0),(.144,.119,.145),'1f2b34')
        B((0,.856,0),(.148,.024,.149),'366189')
        B((0,.95,0),(.15,.019,.149),'1c1713')
        for i in range(3):
            B((0,.9+i*.01,.075),(.067,.006,.006),'49c6c0',metal=2)
        for i in range(24):
            x,z=(.0626,random.Random(i).uniform(-.05,.05)) if i%2 else (random.Random(i).uniform(-.05,.05),.061)
            B((x,.52+.317*(i*17%23)/23,z),(.007,.019,.006),'925539')
        if name=='right':
            B((0,.82,0),(.13,.045,.134),'503225')
            B((0,.793,0),(.134,.017,.136),'946734')
    g.use('armSpatter')
    rng=random.Random(609)
    for i in range(42):
        x,y=rng.uniform(-.055,.055),rng.uniform(.56,.947)
        r=rng.uniform(.002,.009)
        B((x,y,.0617 if y<.79 else .076),(r,r*rng.uniform(1.2,3.1),.0018),
          rng.choice(['6f1412','4a1213','851c11']))
    g.use('left')
    B((0,0,0),(.15,.066,.149),'bd7e58')
    B((0,.033,.048),(.15,.023,.077),'402e25')
    B((0,.058,.053),(.091,.041,.085),'22272a')
    B((0,.082,.053),(.073,.009,.066),'649d9d',metal=.75)
    for i in range(5):
        g.use('digit'+str(i))
        B((0,0,-.041),(.03,.031,.085),'cc8c63')
        B((0,-.016,-.104),(.028,.03,.059),'b87552',tr(0,0,-.076)@R(-34)@tr(0,0,.076))
    g.use('grip')
    B((0,-.004,.005),(.136,.152,.138),'443528')
    B((.049,0,.025),(.082,.143,.127),'282b29')
    for i in range(4):
        y=.054-i*.036
        B((-.051,y,.01),(.071,.033,.121),'402f25')
        B((-.047,y,-.048),(.054,.031,.046),'b07450')
        B((.046,y,.09),(.067,.029,.018),'344147',metal=.45)
    B((-.023,.044,.076),(.102,.044,.042),'ad6b48',R(z=-24))
    B((.002,-.082,.018),(.136,.054,.141),'242423')
    if vanilla:
        # The client renders the actual held sword. These are stains on its two flat faces.
        g.use('fresh')
        rng=random.Random(124)
        for j in range(54):
            x,y=rng.uniform(-.032,.032),rng.uniform(.23,.592)
            B((x,y,.0196 if j%2 else -.0196),(.011,rng.uniform(.008,.045),.0015),
              rng.choice(['661214','a62018','4e0a11','bb3026']))
        weapon_drops(g)
        return
    B((0,0,0),(.053,.262,.049),'352921')
    for j in range(11):
        B((0,.118-j*.023,0),(.057,.01,.053),'70553c')
    for y in (-.135,.129,.155):
        B((0,y,0),(.078,.021,.073),'c3984a',metal=.8)
    B((0,.159,0),(.16,.018,.05),'d7a252',metal=.7)
    B((0,.174,0),(.079,.026,.034),'54412c',metal=.8)
    # Asymmetric recurved blade. Three bevels, blood on the fuller and a clean edge.
    profile=[(.18,-.029,.029),(.245,-.025,.034),(.34,-.039,.059),(.446,-.064,.066),(.535,-.089,.045),(.611,-.106,-.01),(.684,-.115,-.114)]
    for s in (-1,1):
        def line(k,u):
            y,a,b=profile[k]
            z=min(1,(b-a)*17)*s*np.interp(u,[0,.1,.36,.80,1],[.002,.012,.016,.011,0])
            return v(a+u*(b-a),y,z)
        for j in range(len(profile)-1):
            for a,b,c in [(0,.10,'cad9de'),(.10,.36,'4a2023'),(.36,.8,'6d1012'),(.8,1,'b3c8d9')]:
                g.quad([line(j,a),line(j,b),line(j+1,b),line(j+1,a)],c,.82 if a==0 or b==1 else .043)
        for j in range(11):
            B((-.022,.211+j*.011,s*.011),(.014,.004,.004),'eee4c3',metal=.75)
    g.use('fresh')
    r=random.Random(124)
    for j in range(65):
        y=r.uniform(.205,.65)
        a,b=[np.interp(y,[p[0] for p in profile],[p[k] for p in profile]) for k in (1,2)]
        B((r.uniform(a*.85+b*.15,a*.21+b*.79),y,.016+j*.000013),(.009,r.uniform(.009,.042),.003),r.choice(['661214','a62018','4e0a11','bb3026']),metal=.32)
    g.use('coin')
    B((0,-.054,0),(.008,.11,.008),'795431',metal=.7)
    for i in range(12):
        m=tr(0,-.152,0)@R(z=i*30)
        B((0,.04,0),(.025,.009,.01),'f0bf51',m,.8)
        B((0,.025,0),(.006,.022,.009),'b87e30',m,.7)
    B((0,-.152,0),(.032,.032,.014),'ffce61',tr(0,-.152,0)@R(z=45)@tr(0,.152,0),.8)
    weapon_drops(g)

def weapon_drops(g):
    for i,c in enumerate(['601013','91121a','810b0e','470d14','8b090e']):
        g.use('drop'+str(i))
        g.box((0,0,0),(1,1,1),c,metal=.07)
