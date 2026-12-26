"""Bake the exact same camera-space foreground into the client preview resource."""
from motion import *
from render import stains, stain
import gzip, struct, json, io

# Vanilla ModelPart pivots are in pixels, Y points down, faces look along -Z.
def bone(origin,m):
    flip=np.diag([1.,-1.,-1.])
    q=flip@m[:3,:3]@flip
    y=np.arcsin(np.clip(-q[2,0],-1,1))
    x=np.arctan2(q[2,1],q[2,2])
    z=np.arctan2(q[1,0],q[0,0])
    assert np.allclose(q,R(*np.degrees([x,y,z]))[:3,:3],atol=1e-5)
    return np.r_[16*(flip@origin+v(0,1.501,0)),x,y,z]

def zombie(a):
    # Rigid vanilla arms and legs have no elbow or knee. Fit them to the
    # articulated guide's shoulder/wrist and hip/ankle axes without stretching.
    body=a['body']
    neck=at(body,0,.722,.014)
    poses=[bone(neck,a['head']),bone(neck,body)]
    for s in (-1,1):
        shoulder=at(body,.3125*s,.604,0)
        wrist=at(a['elbow'+str(s)],0,-.373,0)
        poses.append(bone(shoulder,frame(shoulder,shoulder-wrist,body[:3,0])))
    for s in (-1,1):
        hip=at(body,.12*s,-.005,0)
        toe=at(a['boot'+str(s)],0,-.417,.028)
        axis=hip-toe
        right=v(1,0,0) if abs(unit(axis)[0])<.94 else v(0,0,1)
        poses.append(bone(hip,frame(hip,axis,right)))
    return np.concatenate(poses)

def export():
    g=Mesh()
    player(g, vanilla=True)
    meshes=['fresh','armSpatter']+['drop'+str(i) for i in range(5)]
    buf=io.BytesIO()
    def put(fmt,*values):
        buf.write(struct.pack('>'+fmt,*values))
    put('4sHHH',b'KNF3',len(meshes),FPS,FPS*LENGTH+1)
    for name in meshes:
        part=g.parts[name]
        if name=='armSpatter':
            # Put flecks on the top of the real sleeve instead of the old wristband.
            for q in part:
                q[:,2]=.110+(q[:,2]-.0617 if q[:,2].mean()<.07 else q[:,2]-.076)
        put('H',len(part))
        for quad in part:
            c=np.clip(quad[0,6:9]*255,0,255).astype(int)
            put('3B',*c)
            put('6f',*quad[0,:6])
            for point in quad[1:]:
                put('3f',*point[:3])
    peak=0
    for i in range(FPS*LENGTH+1):
        t=i/FPS
        c,view,parts=sample(t)
        assert all(np.isfinite(m).all() for _,m in parts)
        actors=dict(parts)
        for side in ('1','-1'):
            sole=at(actors['boot'+side],0,-.419,.04)
            assert 0 <= sole[1] < .006
            ankle=at(actors['shin'+side],0,-.306,0)
            assert np.linalg.norm(ankle-at(actors['boot'+side],0,-.3,0)) < .001
        if 1.4 <= t <= 3.0:
            projected=np.linalg.inv(actors['grip'])@np.r_[contact(actors['head']),1]
            assert abs(projected[0])<.001 and abs(projected[2])<.001
            assert .18 < projected[1] < .6
        parts=[pair for pair in parts if pair[0] in meshes]
        put('8f',*c[3:7],stains(t),*c[:3])
        put('36f',*zombie(actors))
        for name in ('grip','rightArm','leftArm'):
            m=actors[name].copy()
            if name!='grip':
                # Extend the end of the actual skin to the centre of the hand.
                end=at(actors['grip']) if name=='rightArm' else at(actors['left'],0,0,-.10)
                m=segment(at(m),end+.057*unit(end-at(m)))
            if name=='rightArm' and t>2.555:
                parts=[(k,m if k=='armSpatter' else x) for k,x in parts]
            put('12f',*(view@m)[:3].ravel())
        put('H',len(parts))
        peak=max(peak,len(parts))
        for name,m in parts:
            put('B',meshes.index(name))
            buf.write((view@m)[:3].astype('>f4').tobytes())
    path=ASSET/'knife/clip.bin.gz'
    path.parent.mkdir(exist_ok=True,parents=True)
    path.write_bytes(gzip.compress(buf.getvalue(),compresslevel=6,mtime=0))
    stain()
    print(len(meshes),'meshes;',peak,'peak instances;',path.stat().st_size,'bytes')

def check():
    stream=io.BytesIO(gzip.decompress((ASSET/'knife/clip.bin.gz').read_bytes()))
    def read(fmt):
        fmt='>'+fmt
        return struct.unpack(fmt,stream.read(struct.calcsize(fmt)))
    magic,n,fps,total=read('4sHHH')
    assert magic==b'KNF3' and n==7 and (fps,total)==(60,301)
    for i in range(n):
        quads,=read('H')
        for j in range(quads):
            q=read('3B15f')
            assert np.isfinite(q).all()
            assert abs(np.linalg.norm(q[6:9])-1)<.0001
    for i in range(total):
        pitch,yaw,roll,fov,blood,x,y,z=read('8f')
        assert np.isfinite(read('72f')).all()
        count,=read('H')
        assert 0<=blood<=1 and 45<fov<80 and count<=1024
        for j in range(count):
            index,*m=read('B12f')
            assert index<n and np.isfinite(m).all()
    assert stream.read()==b''
    for f in ASSET.rglob('*.json'):
        json.loads(f.read_text(encoding='utf8'))
    print('Validated complete stream:',total,'samples')

if __name__=='__main__':
    export()
    check()
