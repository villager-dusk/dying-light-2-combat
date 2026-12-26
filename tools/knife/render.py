"""GPU turntable-free first person review. Run from any directory with Python 3."""
from motion import *
from street import street
import moderngl as gl
from PIL import Image, ImageDraw, ImageFilter
import imageio_ffmpeg as ff
import subprocess, sys, os

def stain():
    rand=random.Random(137)
    im=Image.new('RGBA',(1024,640))
    for soft in (1,0):
        layer=Image.new('RGBA',im.size)
        b=ImageDraw.Draw(layer)
        for x,y in [(67,104),(148,272),(982,151),(777,47),(61,497),(951,531),(701,603),(329,16),(864,319)]:
            for i in range(22):
                r=rand.uniform(4,39) if soft else rand.uniform(1,6)
                u,w=x+rand.gauss(0,51),y+rand.gauss(0,45)
                b.ellipse((u-r,w-r,u+r,w+r*1.21),(rand.randrange(38,88),9,7,rand.randrange(55,150)))
        im=Image.alpha_composite(im,layer.filter(ImageFilter.GaussianBlur(14 if soft else 1.2)))
    im.save(ASSET/'knife/lens.png')
    return im

VS="""#version 330
in vec3 pos, normal, color;
in float metal;
uniform mat4 mvp, model, light;
out vec3 world,N,C,local;
out vec4 shadow;
out float gloss;
void main(){
    world=(model*vec4(pos,1)).xyz;
    local=pos;
    N=normalize(mat3(model)*normal);
    C=color;
    gloss=metal;
    shadow=light*vec4(world,1);
    gl_Position=mvp*vec4(pos,1);
}"""
FS="""#version 330
uniform sampler2DShadow sun;
uniform vec3 eye, key;
in vec3 world,N,C,local;
in vec4 shadow;
in float gloss;
out vec4 frag;
float hash(vec3 n) {
    vec3 p=fract(n*.1031); p+=dot(p,p.zyx+33.33);
    return fract((p.x+p.y)*p.z);
}
void main(){
    vec3 normal=gl_FrontFacing?N:-N;
    vec3 toeye=normalize(eye-world);
    vec3 uv=shadow.xyz*.5+.5;
    float diff=dot(normal,key);
    float bias=max(.00022,.00065*(1.-diff));
    float vis=0.;
    if(min(uv.x,uv.y)<.002 || max(uv.x,uv.y)>.998)vis=.82;
    else for(int i=-1;i<2;i++) for(int j=-1;j<2;j++)
        vis+=texture(sun,uv+vec3(vec2(i,j)*.00042,-bias))/9.;
    float fine=hash(floor(local*64.+.002));
    float coarse=hash(floor(local*16.+.004));
    float tiny=hash(floor(local*192.+.004));
    vec3 albedo=C*(.755+fine*.16+coarse*.20+tiny*.08);
    float ao=smoothstep(-.06,.3,world.y);
    vec3 sky=mix(vec3(.29,.21,.18),vec3(.51,.67,1.01),normal.y*.5+.5);
    vec3 warmth=vec3(1.,.78,.51);
    vec3 light=sky*(.64+.36*ao)+warmth*max(diff,0.)*vis*1.66;
    float edge=pow(1.-abs(dot(normal,toeye)),4.);
    vec3 spec=vec3(.62,.78,.85)*(.12*max(normal.y+.19,0.)+.36*edge);
    spec+=vis*warmth*pow(max(0.,dot(normal,normalize(key+toeye))),36.)*2.;
    vec3 col=albedo*albedo*light+spec*(gloss+.018)+vec3(.051,.037,.022)*edge*vis;
    if(gloss>1.5) col=C*C*1.6;
    float fog=1.-exp(-.00145*pow(max(0.,distance(world,eye)-1.),2.));
    frag=vec4(mix(col,vec3(.53,.565,.58),fog*.77),1.);
}"""
POST="""#version 330
uniform sampler2D tex, depth, lens;
uniform vec2 pixel;
uniform float amount, focus, flash;
in vec2 uv;
out vec4 frag;
float dist(vec2 p){return .04/(1.0008-texture(depth,p).r);}
void main(){
    vec2 d=uv-.5;
    float z=dist(uv);
    float blur=clamp(abs(1./focus-1./z)*4.-.64,0.,2.7)*smoothstep(.86,1.65,z);
    vec3 col=texture(tex,uv).rgb;
    float ao=0.;
    float weight=1.;
    for(int i=1;i<=16;i++){
        float a=float(i)*2.4;
        vec2 delta=vec2(cos(a),sin(a))*pixel*sqrt(float(i));
        float dz=z-dist(uv+delta*3.2/max(.7,z));
        ao+=smoothstep(.009,.036,dz)*(1.-smoothstep(.04,.22,dz));
        vec2 p=uv+delta*blur*.43;
        float wt=step(z-.12,dist(p));
        col+=texture(tex,p).rgb*wt; weight+=wt;
    }
    col=col/weight*(1.-ao*.036);
    col*=.99+flash*.26;
    col=col*(2.51*col+.03)/(col*(2.43*col+.59)+.14);
    col=pow(max(col,vec3(0)),vec3(.4545));
    col=mix(col,vec3(.05,.068,.084),.038);
    col*=1.-.94*dot(d,d);
    vec4 drops=texture(lens,vec2(uv.x,1.-uv.y));
    col=mix(col,drops.rgb,drops.a*amount);
    frag=vec4(col,1.);
}"""

class Renderer:
    def __init__(self,w,h):
        self.size=w,h
        ctx=self.ctx=gl.create_standalone_context(require=330)
        g=Mesh()
        character(g); player(g); street(g)
        vs='#version 330\nin vec3 pos;uniform mat4 mvp;void main(){gl_Position=mvp*vec4(pos,1);}'
        self.sh=ctx.program(vertex_shader=vs,fragment_shader='#version 330\nvoid main(){}')
        self.pr=ctx.program(vertex_shader=VS,fragment_shader=FS)
        self.post=ctx.program(vertex_shader="""#version 330
        out vec2 uv;
        void main(){uv=vec2(gl_VertexID==1?2:0,gl_VertexID==2?2:0);gl_Position=vec4(uv*2.-1.,0,1);}""",fragment_shader=POST)
        self.full=ctx.vertex_array(self.post,[])
        self.bins={}
        for name,part in g.parts.items():
            data=np.array(part,dtype='f4')[:,[0,1,2,0,2,3]].copy()
            self.bins[name]=(ctx.simple_vertex_array(self.sh,ctx.buffer(data[:,:,:3].copy()),'pos'),
                            ctx.simple_vertex_array(self.pr,ctx.buffer(data),'pos','normal','color','metal'))
        self.sun=ctx.depth_texture((3072,3072))
        self.sun.repeat_x=self.sun.repeat_y=False
        self.sun.compare_func='<='
        self.shadowmap=ctx.framebuffer(depth_attachment=self.sun)
        self.col=ctx.texture(self.size,4,dtype='f2')
        self.z=ctx.depth_texture(self.size)
        self.z.compare_func=''
        self.col.repeat_x=self.col.repeat_y=False
        self.z.repeat_x=self.z.repeat_y=False
        self.fbo=ctx.framebuffer([self.col],self.z)
        self.final=ctx.simple_framebuffer(self.size)
        img=stain()
        self.lens=ctx.texture(img.size,4,img.tobytes())
        key=unit(v(-.89,1.05,.38))
        self.light=scale(1/7,1/7,-1/19)@np.linalg.inv(frame(v(0,1,-1),key)@R(x=-90))
        self.pr['light'].write(self.light.T.astype('f4').tobytes())
        self.pr['key'].value=tuple(key)
        self.pr['sun'].value=3
        self.post['tex'].value=0
        self.post['depth'].value=1
        self.post['lens'].value=2
        self.post['pixel'].value=(1/w,1/h)
    def draw(self,t):
        ctx=self.ctx
        c,view,items=sample(t)
        items.insert(0,('set',np.eye(4)))
        f=1/np.tan(radians(c[6]/2))
        vp=np.array([[f*self.size[1]/self.size[0],0,0,0],[0,f,0,0],[0,0,-1.0016,-.080064],[0,0,-1,0]])@view
        self.pr['eye'].value=tuple(c[:3])
        ctx.enable(gl.DEPTH_TEST)
        for k,(buf,p,cam) in enumerate(((self.shadowmap,self.sh,self.light),(self.fbo,self.pr,vp))):
            buf.use()
            buf.clear(.8,.86,1,1)
            if k:self.sun.use(3)
            for name,m in items:
                if not k and name.startswith('drop'):continue
                if k:p['model'].write(m.T.astype('f4').tobytes())
                p['mvp'].write((cam@m).T.astype('f4').tobytes())
                self.bins[name][k].render()
        ctx.disable(gl.DEPTH_TEST)
        self.final.use()
        self.col.use(0);self.z.use(1);self.lens.use(2)
        self.post['focus'].value=max(.8,c[2]-.35)
        self.post['amount'].value=stains(t)
        self.post['flash'].value=sum(exp(-(t-b)*29) for b in [1.39,2.45,3.08] if t>=b)
        self.full.render(vertices=3)
        return Image.frombytes('RGB',self.size,self.final.read(components=3,alignment=1)).transpose(Image.Transpose.FLIP_TOP_BOTTOM)

def stains(t):
    return .79*(1-fade(t,.05,1.38))+.48*fade(t,1.39,1.5)*(1-fade(t,1.56,2.21))+.66*fade(t,3.07,3.16)*(1-fade(t,3.2,4.25))

def sheet():
    rend=Renderer(512,320)
    times=[0,.68,1.12,1.29,1.42,1.64,1.96,2.32,2.52,2.88,3.10,3.25,3.56,3.9,4.3,4.85]
    im=Image.new('RGB',(2048,1280))
    for i,t in enumerate(times):
        im.paste(rend.draw(t),(i%4*512,i//4*320))
    im.save(OUT/'poses.jpg',quality=94)

def movie():
    w,h=1600,1000
    rend=Renderer(w,h)
    ref=os.environ.get("DL2_REFERENCE")
    mix=[] if not ref else ['-ss','21.3','-t','5','-i',ref,'-filter_complex',
        '[1:a]volume=0.54[s];[2:a]volume=0.77,afade=in:d=0.04,afade=out:st=4.82:d=0.18[r];[s][r]amix=inputs=2:normalize=0:duration=first,alimiter=limit=0.94:latency=1[a]',
        '-map','0:v','-map','[a]']
    cmd=[ff.get_ffmpeg_exe(),'-y','-loglevel','error','-f','rawvideo','-s',f'{w}x{h}','-pix_fmt','rgb24',
         '-r',str(FPS),'-i','-','-i',str(ASSET/'sounds/knife.ogg'),*mix,'-c:v','libx264','-crf','15','-preset','fast',
         '-pix_fmt','yuv420p','-c:a','aac','-b:a','192k','-movflags','+faststart',str(OUT/'knife.mp4')]
    p=subprocess.Popen(cmd,stdin=subprocess.PIPE)
    for i in range(FPS*LENGTH):
        t=i/FPS
        samples=[rend.draw(max(0,t+delta/FPS)) for delta in [-.22,0,.22]]
        frame=Image.blend(Image.blend(samples[0],samples[2],.5),samples[1],.45)
        p.stdin.write(frame.tobytes())
        if i%60==0:print(i,flush=True)
    p.stdin.close()
    if p.wait():raise RuntimeError('ffmpeg failed')
    if ref:
        subprocess.run([ff.get_ffmpeg_exe(),'-loglevel','error','-y','-ss','21.3','-t','5','-i',ref,
            '-i',str(OUT/'knife.mp4'),'-filter_complex',
            '[0:v]setpts=PTS-STARTPTS,scale=960:600,fps=60[left];[1:v]scale=960:600[right];[left][right]hstack[v]',
            '-map','[v]','-map','1:a','-c:a','copy','-c:v','libx264','-crf','16','-movflags','+faststart',
            '-t','5',str(OUT/'compare.mp4')],check=True)

if __name__=='__main__':
    OUT.mkdir(exist_ok=True)
    (ASSET/'knife').mkdir(parents=True,exist_ok=True)
    if 'movie' in sys.argv:movie()
    else:sheet()
