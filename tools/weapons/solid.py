"""Editable Java 1.20.1 item geometry, in model pixels about grip (8,4,8)."""
from PIL import Image
from generate import KINDS, MATERIALS, MOD, RES, write
from art import palette
from math import sin, cos, radians
from itertools import product

PACK=RES/'resourcepacks'/'execution_3d'
DEST=PACK/'assets'/MOD
# Actual atlas pixels. Convert to Java's 16-unit UV scale only at export.
UV={'sword':(0,0,7,16),'single':(7,0,14,16),'edge':(14,0,17,16),
    'spine':(17,0,22,16),'wood':(22,0,26,16),'wrap':(26,0,32,16),
    'plate':(0,16,10,26),'flange':(10,16,16,26),'top':(16,16,23,23),
    'gem':(23,16,32,25),'strap':(16,23,23,27),'pommel':(23,25,32,32),
    'guard':(0,26,16,32)}

# Hand-drawn strips. Reuse UVs for the forged hardware, keep wraps off the blade.
TILES={
    'sword':('slmldds','dlmldds','dhllmds','lhmlmds','dlmldds','dlmldds',
             'dlmldds','dlmlmds','dlmlmds','dhhlmds','lhhllms','llhlmds',
             'dlmlmds','dlmldds','dlmldds','smdmdds'),
    'single':('smdlmll','smdlmll','smdllhh','smdlhhh','smdlhll','smdllml',
              'smdlmml','smdlmml','smdlmml','smdlmml','smdlmll','smdllhl',
              'smdlhhl','smdlhll','smdllml','ssddmdm'),
    'edge':('mld','mls','lhs','hhd','lls','mls','mls','mls',
            'mld','mld','lhd','hhd','hls','lls','lls','mms'),
    'spine':('slmds','dlmds','dhlds','dhlds','dlmds','dlmds',
             'dlmds','dlmds','dlmds','slmds','dhlms','dlmds',
             'dlmds','dlmds','dlmds','smdss'),
    'wood':('prqp','prqp','prqp','pqqp','prqp','prqp','rvqp','rrqp',
            'qrqp','qrqp','qrqp','qrqp','prpp','prqp','prqp','pqpp'),
    'wrap':('aaabao','abbcao','acbbbo','bcbbaa','bbbaaa','aaabbp','aabcba','acbbba',
            'bcbbap','bbbaaa','aaabba','aabcba','bcbbba','bcbaap','bbaaaa','aaaaao'),
    'plate':('ssddddddss','dlhlllllms','dhlmmmmmms','dlmmmmmdms','dlmmmmdmds',
             'dlmmmdmdds','dlmmdmddds','dlmmddddds','smmddddsss','#ssssssss#'),
    'top':('sdddmds','dlhllms','dhllmms','dllmmds','mlmmdds','dmmddds','sssssss'),
    'strap':('dllllmd','mlhllms','dmmddds','#sssss#'),
    'gem':('ssdddddss','dllmmmmds','dmdsssdms','dmslmdsds','dmsmdssds',
           'dmssdssds','dmdsssdms','smmddddds','#sssssss#'),
    'pommel':('ssdddddds','dmlllllms','dlhhllmms','dmllmmmms','dmmddddms',
              'sddddddds','#sssssss#'),
    'flange':('sdllld','dlhlmd','smlhld','smlmhd','smdmls','smdmls',
              'sdmmls','sdmlls','sddmds','#ssss#'),
    'guard':('sddllddddddlldds','dlhllmmllmmlhhld','dmllmmmllmmmmlms',
             'dmmdddmddmdddmds','sddddddssdddddds','#ssssssssssssss#')}


def atlas(tier):
    colors=palette(tier)
    tex=Image.new('RGB',(32,32),colors['s'])
    assert TILES.keys()==UV.keys()
    for key,rows in TILES.items():
        u,v,r,b=UV[key]
        assert len(rows)==b-v and all(len(row)==r-u for row in rows),key
        for y,row in enumerate(rows,v):
            for x,ch in enumerate(row,u):
                tex.putpixel((x,y),colors[ch])
    path=DEST/f'textures/item/forged/{tier}.png'
    path.parent.mkdir(parents=True,exist_ok=True)
    tex.save(path)


def form(kind):
    parts = []

    def box(x,y,z,w,h,d,skin,tilt=0,axis='z',side=None,end=None,flip=False):
        centre=(8+x,y,8+z)
        obj={'from':[round(a-b/2,4) for a,b in zip(centre,(w,h,d))],
             'to':[round(a+b/2,4) for a,b in zip(centre,(w,h,d))],'faces':{}}
        if tilt:
            obj['rotation']={'angle':tilt,'axis':axis,'origin':list(centre)}
        for face in ('north','south','west','east','up','down'):
            mat=skin
            if face in ('west','east'):
                mat=side or skin
            if face in ('up','down'):
                mat=end or ('wood' if skin in ('wood','wrap') else 'top')
            u,v,r,b=UV[mat]
            if (face=='north') != flip:
                u,r=r,u
            obj['faces'][face]={'uv':[u/2,v/2,r/2,b/2],'texture':'#all'}
        parts.append(obj)

    def post(a,b,r,skin,depth=None):
        box(0,(a+b)/2,0,r,b-a,depth or r,skin)

    def haft(top,heavy=False):
        w=1.95 if heavy else 1.7
        post(.48,1.87,w+.81,'pommel')
        post(1.87,5.83,w+.22,'wrap')
        post(5.83,6.61,w+.52,'strap')
        post(6.61,top,w,'wood')
        if top>18:
            post(9,13,w+.21,'wrap')
            post(13,13.64,w+.41,'strap')
        post(top-1.6,top+.27,w+.57,'strap')

    def hilt(y,w):
        post(.48,1.98,2.44,'pommel')
        post(1.98,y,1.97,'wrap',1.88)
        post(y-.72,y+.61,w,'guard',2.14)
        post(y-.94,y+.85,2.56,'gem',2.34)

    if kind=='knife':
        hilt(6.32,4.63)
        box(-.23,10.07,0,2.03,6.22,1.02,'single',side='spine')
        box(.98,10.05,0,.52,6.14,.67,'edge')
        box(.02,13.01,0,1.83,1.83,.97,'top',45)
        box(-1.85,6.95,0,.92,1.35,1.83,'strap',22.5)
    elif kind=='knuckles':
        # Four real finger slots, a raked lower bridge and a wrapped palm bar.
        box(0,3.94,0,7.48,1.6,1.94,'wrap')
        for s in (-1,1):
            box(4.05*s,5.10,0,1.32,3.64,1.75,'spine',-22.5*s)
        box(0,6.38,0,10.2,1.10,1.91,'guard')
        for i in range(-2,3):
            box(i*2.29,8.02,0,.92,2.19,1.71,'spine')
        box(0,9.64,0,10.22,1.25,2.08,'guard')
        for i in range(4):
            box((i-1.5)*2.29,10.53,0,1.48,.89,1.56,'top')
    elif kind=='machete':
        hilt(6.14,3.76)
        # Broad belly with a swept spine and a clipped point.
        box(.21,11.80,0,2.51,10.25,1.20,'single',side='spine')
        box(-1.41,13.22,0,1.11,7.41,1.04,'spine')
        box(-1.21,9.56,0,1.04,2.32,1.01,'spine',22.5)
        box(1.66,11.66,0,.57,9.95,.78,'edge')
        box(.37,16.92,0,3.75,1.68,1.13,'single',22.5)
        box(.34,17.86,0,3.81,.62,.75,'edge',22.5)
        box(-1.75,6.90,0,1,1.81,1.58,'strap',22.5)
    elif kind=='club':
        haft(8.31)
        post(8.10,10.73,2.9,'spine')
        post(10.26,16.22,4.28,'plate')
        post(10.04,11.36,4.71,'strap')
        post(14.41,15.75,4.81,'strap')
        post(16.22,16.91,3.24,'top')
    elif kind=='long_club':
        haft(19.63)
        post(19.55,24.77,2.87,'spine')
        post(19.38,20.34,3.42,'strap')
        post(23.44,24.44,3.52,'strap')
        post(24.77,25.67,2.11,'gem')
    elif kind=='longsword':
        hilt(10.05,7.74)
        for s in (-1,1):
            box(4.06*s,10.51,0,2.19,1.28,1.90,'strap',22.5*s)
        post(10.64,25.59,3.09,'sword',1.14)
        post(10.89,13.58,3.52,'guard',1.27)
        post(13.12,22.77,.74,'spine',1.44)
        box(0,25.59,0,2.24,2.24,1.08,'top',45)
    elif kind=='hammer':
        haft(14.21)
        box(0,16.39,0,6.76,4.48,3.93,'plate',side='spine')
        box(0,16.54,0,2.73,5.31,4.34,'gem',side='strap')
        for s in (-1,1):
            box(3.27*s,16.39,0,1.2,5.06,4.45,'strap')
            box(4.21*s,16.39,0,.89,4.49,4.08,'spine',side='top')
    elif kind=='mace':
        haft(14.25)
        post(14.16,18.88,2.87,'spine')
        for s in (-1,1):
            box(1.87*s,16.61,0,2.59,3.93,1.49,'flange',-22.5*s,flip=s<0)
            box(0,16.61,1.87*s,1.49,3.93,2.59,'spine',22.5*s,'x',side='flange',flip=s<0)
        post(18.68,19.53,2.28,'top')
    elif kind=='great_mace':
        haft(22.04,True)
        post(21.84,22.97,4.38,'strap')
        box(0,25.90,0,6.15,6.21,6.15,'plate')
        # Large studs read as separate spikes from both profile views.
        for s in (-1,1):
            for y in (24.5,27.34):
                box(3.21*s,y,0,2.64,2.64,2.43,'top',45)
                box(0,y,3.21*s,2.43,2.64,2.64,'top',45,'x')
        post(28.9,29.65,4.36,'strap')
        box(0,29.59,0,2.35,2.35,2.56,'top',45)
    elif kind in ('long_axe','greataxe'):
        double=kind=='greataxe'
        y=25.44 if double else 23.13
        haft(y-2.09,double)
        box(0,y,0,3.03,5.05,2.93,'spine')
        box(0,y+.16,0,2.27,2.27,3.41,'gem',45)
        if double:
            box(0,y+2.55,0,1.75,1.75,1.88,'top',45)
        else:
            box(-2.03,y+.53,0,1.50,2.20,2.32,'guard')
        for s in ((-1,1) if double else (1,)):
            # Wide heel, recessed beard, separate hardened edge.
            box(2.57*s,y+.58,0,2.88,3.02,1.97,'flange',flip=s<0)
            box(3.97*s,y+.13,0,1.85,5.26,1.76,'flange',flip=s<0)
            box(5*s,y,0,.76,5.43,1.14,'edge',flip=s<0)
            box(4.25*s,y+2.78,0,2.54,1.61,1.59,'edge',22.5*s,flip=s<0)
            if double:
                box(4.25*s,y-2.78,0,2.54,1.61,1.59,'edge',-22.5*s,flip=s<0)
            else:
                box(4.16,y-2.88,0,2.04,2.84,1.64,'flange',-22.5)
                box(4.97,y-2.76,0,.72,2.97,1.11,'edge',-22.5)
    else:
        raise KeyError(kind)
    return parts

# Face culling for rigid opaque cuboids only. A face can be dropped if its
# four corners just outside the surface are all inside one other convex box.
def transform(e,point,back=False):
    rotation=e.get('rotation')
    if not rotation:
        return point
    origin=rotation['origin']
    angle=radians(rotation['angle'])*(-1 if back else 1)
    i,j={'x':(1,2),'y':(2,0),'z':(0,1)}[rotation['axis']]
    x,y=point[i]-origin[i],point[j]-origin[j]
    p=list(point)
    p[i]=origin[i]+x*cos(angle)-y*sin(angle)
    p[j]=origin[j]+x*sin(angle)+y*cos(angle)
    return p


def corners(e):
    return [transform(e,p) for p in product(*zip(e['from'],e['to']))]


def contains(e,p):
    local=transform(e,p,True)
    return all(a-1e-6<=x<=b+1e-6 for x,a,b in zip(local,e['from'],e['to']))


def exterior(parts):
    for e in parts:
        for i,pair in enumerate((('west','east'),('down','up'),('north','south'))):
            for sign,face in enumerate(pair):
                bounds=list(zip(e['from'],e['to']))
                bounds[i]=(bounds[i][sign]+(.0001 if sign else -.0001),)
                probes=[transform(e,p) for p in product(*bounds)]
                if any(other is not e and all(contains(other,p) for p in probes)
                       for other in parts):
                    del e['faces'][face]
        assert e['faces'],e
    return parts


# Centre the actual rotated silhouette. Including the offset of a single
# axe's beard stops the edge clipping at the right of small inventory slots.
def display(kind,parts):
    large=kind in ('long_club','longsword','long_axe','greataxe','great_mace')
    fist=kind=='knuckles'
    def pose(rot,move,size):
        return {'rotation':rot,'translation':[round(x,4) for x in move],'scale':[round(size,5)]*3}

    def fitted(a,b,c,fill,maximum,dy=0):
        points=[]
        for e in parts:
            for p in corners(e):
                for axis,angle in (('z',c),('y',b),('x',a)):
                    p=transform({'rotation':{'origin':(8,8,8),'axis':axis,'angle':angle}},p)
                points.append(p)
        x,y,_=zip(*points)
        scale=min(maximum,fill/max(max(x)-min(x),max(y)-min(y)))
        return pose([a,b,c],[(8-(max(x)+min(x))/2)*scale,(8-(max(y)+min(y))/2)*scale+dy,0],scale)

    result={'gui':fitted(13,-17,0 if fist else -42,14.85,1.38),
            'ground':fitted(0,0,-80,13,.65,3),
            'fixed':fitted(0,180,0,14.5,.98)}
    for hand,s in (('righthand',1),('lefthand',-1)):
        if fist:
            first=pose([0,-22*s,6*s],[-1.6,3,0],.62)
        elif large:
            pitch={'greataxe':-35,'great_mace':-32,'long_axe':-30}.get(kind,-24)
            first=pose([pitch,-50*s,-16*s],[-2.92,2.17,-2.31],.80)
        else:
            first=pose([-14,-53*s,-19*s],[-2.51,3,-1.86],.81)
        result['firstperson_'+hand]=first
        result['thirdperson_'+hand]=pose([0,-82*s,10*s],[0,3.55,.5],.99 if large else .96)
    return result


if __name__=='__main__':
    write(PACK/'pack.mcmeta',{'pack':{'pack_format':15,'description':'处决武器 · 立体锻造 | 66 件 3D 武器'}})
    for kind in KINDS:
        parts=exterior(form(kind))
        count=sum(len(e['faces']) for e in parts)
        assert 6<=len(parts)<=20 and count>=36,(kind,len(parts),count)
        write(DEST/f'models/item/solid/{kind}.json',
              {'gui_light':'front','textures':{'particle':'#all'},'elements':parts,'display':display(kind,parts)})
        print(kind,len(parts),count)
        for tier in MATERIALS:
            write(DEST/f'models/item/{tier}_{kind}.json',{'parent':f'{MOD}:item/solid/{kind}',
                  'textures':{'all':f'{MOD}:item/forged/{tier}'}})
    for tier in MATERIALS:
        atlas(tier)
