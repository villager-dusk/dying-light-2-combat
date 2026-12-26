package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import mods.dyinglight2execution.DyingLight2Execution;
import mods.dyinglight2execution.Impact;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.QuadrupedModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Snapshot a renderer in body space. Closed cubes keep their original UVs. Large or
 * single-shell models are sliced at the joints with interpolated texture coordinates. */
final class BodyMesh implements MultiBufferSource {
    private static final RenderType CUT=RenderType.entityCutoutNoCull(ResourceLocation.fromNamespaceAndPath(
            DyingLight2Execution.MOD_ID,"textures/effect/ink.png"));
    private static final int LIMIT=8192;
    static LivingEntity capturing;
    final Section[] sections=new Section[7];
    final float yaw;
    final boolean horizontal;
    private final int pigment;
    private final List<Face> faces=new ArrayList<>();
    private final List<Face> alternate=new ArrayList<>();

    private record Vertex(Vec3 p,float u,float v,int color,float nx,float ny,float nz) {
        Vertex between(Vertex b,double fraction) {
            float t=(float)fraction;
            return new Vertex(p.lerp(b.p,fraction),Mth.lerp(t,u,b.u),Mth.lerp(t,v,b.v),color,nx,ny,nz);
        }
    }

    private record Face(RenderType type,List<Vertex> points) {}

    static final class Section {
        final List<Face> faces=new ArrayList<>();
        Vec3 min=new Vec3(1000,1000,1000),max=new Vec3(-1000,-1000,-1000);

        void add(Face face) {
            faces.add(face);
            for (var v:face.points) {
                Vec3 p=v.p;
                min=new Vec3(Math.min(min.x,p.x),Math.min(min.y,p.y),Math.min(min.z,p.z));
                max=new Vec3(Math.max(max.x,p.x),Math.max(max.y,p.y),Math.max(max.z,p.z));
            }
        }
        Vec3 center() { return min.lerp(max,.5); }

        // Subtract an open box. Keep the polygons outside each successive plane
        // and interpolate their original UVs at the new edges. No solid end cap.
        void excavate(Vec3 lo,Vec3 hi) {
            List<Face> inside=new ArrayList<>(faces);
            faces.clear();
            for (int axis=2;axis>=0 && !inside.isEmpty();axis--) {
                var high=split(inside,axis,component(lo,axis),faces,0);
                inside=new ArrayList<>();
                faces.addAll(split(high,axis,component(hi,axis),inside,0));
            }
        }

        Section[] bisectHead(int fill) {
            Section left=new Section(),right=new Section();
            right.faces.addAll(split(faces,0,0,left.faces,fill));
            return new Section[]{left,right};
        }

        Section[] bend(double y) {
            Section upper=new Section(),lower=new Section();
            for (Face f:split(faces,1,y,upper.faces,0xff393531)) lower.add(f);
            return new Section[]{upper,lower};
        }

        Section copy() {
            Section result=new Section();
            result.faces.addAll(faces);
            result.min=min;
            result.max=max;
            return result;
        }

        Vec3[] supportPoints(Vec3 center) {
            var points=new HashSet<Vec3>();
            for (var face:faces) if (face.type!=CUT)
                for (var v:face.points) points.add(v.p.subtract(center));
            // Bound per-step work on highly tessellated custom models.
            if (points.size()>192 || points.isEmpty()) {
                points.clear();
                for (int i=0;i<8;i++) points.add(new Vec3((i&1)==0?min.x:max.x,
                        (i&2)==0?min.y:max.y,(i&4)==0?min.z:max.z).subtract(center));
            }
            return points.toArray(Vec3[]::new);
        }

        void draw(PoseStack stack,MultiBufferSource out,int light,int overlay,boolean caps) {
            var pose=stack.last();
            RenderType active=null;
            VertexConsumer buffer=null;
            for (var face:faces) {
                if (!caps && face.type==CUT) continue;
                if (active!=face.type) {
                    active=face.type;
                    buffer=out.getBuffer(active);
                }
                var polygon=face.points;
                // A clipped polygon can have more than four sides. Emit a fan of
                // triangles as degenerate quads on Minecraft's entity buffers.
                for (int i=1;i+1<polygon.size();i+=2) {
                    emit(buffer,pose,polygon.get(0),light,overlay);
                    emit(buffer,pose,polygon.get(i),light,overlay);
                    emit(buffer,pose,polygon.get(i+1),light,overlay);
                    emit(buffer,pose,polygon.get(Math.min(i+2,polygon.size()-1)),light,overlay);
                }
            }
        }
        private static void emit(VertexConsumer out,PoseStack.Pose pose,Vertex v,int light,int overlay) {
            var p=v.p;
            out.vertex(pose.pose(),(float)p.x,(float)p.y,(float)p.z).color(v.color).uv(v.u,v.v)
                    .overlayCoords(overlay).uv2(light).normal(pose.normal(),v.nx,v.ny,v.nz).endVertex();
        }
    }

    private BodyMesh(LivingEntity actor,float partial,boolean horizontal) {
        yaw=Mth.rotLerp(partial,actor.yBodyRotO,actor.yBodyRot);
        this.horizontal=horizontal;
        pigment=switch (Impact.material(actor)) {
            case FLESH -> 0xff611321;
            case METAL -> 0xff686757;
            case BONE -> 0xffd2c5a9;
            case WOOD -> 0xff7d512b;
            default -> 0xff645d53;
        };
        for (int i=0;i<sections.length;i++) sections[i]=new Section();
    }

    static Section torso(LivingEntity actor,net.minecraft.client.model.geom.ModelPart body,ResourceLocation texture) {
        return torso(actor,body,RenderType.entityCutoutNoCull(texture),1,1,1,1);
    }

    static Section torso(LivingEntity actor,net.minecraft.client.model.geom.ModelPart body,RenderType layer,
                         float red,float green,float blue,float alpha) {
        var mesh=new BodyMesh(actor,0,false);
        var saved=body.storePose();
        float sx=body.xScale,sy=body.yScale,sz=body.zScale;
        try {
            body.loadPose(net.minecraft.client.model.geom.PartPose.ZERO);
            body.render(new PoseStack(),mesh.getBuffer(layer),0xf000f0,0,red,green,blue,alpha);
        } finally {
            body.loadPose(saved);
            body.xScale=sx; body.yScale=sy; body.zScale=sz;
        }
        var result=new Section();
        for (var face:mesh.faces) result.add(face);
        return result;
    }

    static BodyMesh capture(LivingEntity actor,float partial) {
        if (capturing!=null || actor.isInvisible()) return null;
        var renderer=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(actor);
        boolean flat=actor.getBbWidth()>=actor.getBbHeight()*.78
                || renderer instanceof LivingEntityRenderer<?,?> living && living.getModel() instanceof QuadrupedModel<?>;
        var mesh=new BodyMesh(actor,partial,flat);
        var stack=new PoseStack();
        stack.mulPose(Axis.YP.rotationDegrees(mesh.yaw));
        capturing=actor;
        try {
            renderer.render(actor,actor.getYRot(),partial,stack,mesh,0xf000f0);
        } finally {
            capturing=null;
        }
        // Some mod renderers use a different textured vertex format. Only use
        // these faces when no standard entity layer exists (avoid glint duplicates).
        if (mesh.faces.isEmpty() && !mesh.alternate.isEmpty()) {
            var texture=renderer.getTextureLocation(actor);
            if (texture!=null) {
                var layer=RenderType.entityCutoutNoCull(texture);
                for (var face:mesh.alternate) mesh.faces.add(new Face(layer,face.points));
            }
        }
        mesh.alternate.clear();
        if (mesh.faces.isEmpty()) return null;
        mesh.partition(actor);
        // Disjoint shells can have an empty centre. Keep a real segment as the root.
        if (mesh.sections[1].faces.isEmpty()) {
            int root=0;
            for (int i=1;i<mesh.sections.length;i++)
                if (mesh.sections[i].faces.size()>mesh.sections[root].faces.size()) root=i;
            if (mesh.sections[root].faces.isEmpty()) return null;
            mesh.sections[1]=mesh.sections[root];
            mesh.sections[root]=new Section();
        }
        return mesh;
    }

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        var into=type.format()==DefaultVertexFormat.NEW_ENTITY?faces:alternate;
        int size=type.mode()==VertexFormat.Mode.TRIANGLES?3:4;
        boolean record=(size==3 || type.mode()==VertexFormat.Mode.QUADS)
                && type.format().hasPosition() && type.format().hasUV(0);
        return new VertexConsumer() {
            private final List<Vertex> pending=new ArrayList<>(4);
            private double x,y,z;
            private float u,v,nx,ny=1,nz;
            private int rgba=-1;
            public VertexConsumer vertex(double x,double y,double z) { this.x=x;this.y=y;this.z=z;return this; }
            public VertexConsumer color(int r,int g,int b,int a) { rgba=a<<24|r<<16|g<<8|b;return this; }
            public VertexConsumer uv(float u,float v) { this.u=u;this.v=v;return this; }
            public VertexConsumer overlayCoords(int u,int v) { return this; }
            public VertexConsumer uv2(int u,int v) { return this; }
            public VertexConsumer normal(float a,float b,float c) { nx=a;ny=b;nz=c;return this; }
            public void defaultColor(int r,int g,int b,int a) { color(r,g,b,a); }
            public void unsetDefaultColor() { rgba=-1; }
            public void endVertex() {
                if (!record || into.size()>=LIMIT || !Double.isFinite(x+y+z)) return;
                pending.add(new Vertex(new Vec3(x,y,z),u,v,rgba,nx,ny,nz));
                if (pending.size()==size) {
                    into.add(new Face(type,List.copyOf(pending)));
                    pending.clear();
                }
            }
        };
    }

    private static double component(Vec3 p,int axis) { return axis==0?p.x:axis==1?p.y:p.z; }

    // Split each polygon against a plane. The intersection segments form triangle
    // fans on both sides of the opening, retaining solid surfaces after separation.
    private List<Face> divide(List<Face> source,int axis,double at,List<Face> low) {
        return split(source,axis,at,low,pigment);
    }

    private static List<Face> split(List<Face> source,int axis,double at,List<Face> low,int pigment) {
        List<Face> high=new ArrayList<>();
        var seam=new ArrayList<Vec3>();
        Vec3 total=Vec3.ZERO;
        for (var face:source) {
            var loop=face.points;
            double min=Double.MAX_VALUE,max=-Double.MAX_VALUE;
            for (var vertex:loop) {
                double v=component(vertex.p,axis);
                min=Math.min(min,v);
                max=Math.max(max,v);
            }
            if (max<=at) { low.add(face); continue; }
            if (min>=at) { high.add(face); continue; }
            Vertex a=loop.get(loop.size()-1);
            var l=new ArrayList<Vertex>(5);
            var h=new ArrayList<Vertex>(5);
            for (Vertex b:loop) {
                double da=component(a.p,axis)-at,db=component(b.p,axis)-at;
                if ((da<0)!=(db<0)) {
                    Vertex v=a.between(b,da/(da-db));
                    l.add(v); h.add(v);
                    if (pigment!=0) {
                        seam.add(v.p);
                        total=total.add(v.p);
                    }
                }
                (db<0 ? l : h).add(b);
                a=b;
            }
            if (l.size()>=3) low.add(new Face(face.type,l));
            if (h.size()>=3) high.add(new Face(face.type,h));
        }
        if (!seam.isEmpty()) {
            Vec3 mid=total.scale(1.0/seam.size());
            for (int i=1;i<seam.size();i+=2) {
                for (int sign:new int[]{-1,1}) {
                    float x=axis==0?sign:0,y=axis==1?sign:0,z=axis==2?sign:0;
                    var a=new Vertex(seam.get(i-1),.5f,.5f,pigment,x,y,z);
                    var b=new Vertex(seam.get(i),.5f,.5f,pigment,x,y,z);
                    var section=sign==1?low:high;
                    if (pigment==0xff611321) {
                        // Narrow dark skin line, torn muscle, paler centre.
                        var ia=new Vertex(a.p.lerp(mid,.19),.5f,.5f,0xffac2a32,x,y,z);
                        var ib=new Vertex(b.p.lerp(mid,.19),.5f,.5f,0xffac2a32,x,y,z);
                        section.add(new Face(CUT,List.of(a,b,ib,ia)));
                        var c=new Vertex(mid,.5f,.5f,0xff70202a,x,y,z);
                        section.add(new Face(CUT,List.of(ia,ib,c)));
                    } else {
                        var c=new Vertex(mid,.5f,.5f,pigment,x,y,z);
                        section.add(new Face(CUT,List.of(a,b,c)));
                    }
                }
            }
        }
        return high;
    }

    private void assign(int id,List<Face> faces) {
        for (var face:faces) sections[id].add(face);
    }

    private void partition(LivingEntity actor) {
        var bounds=new Section();
        for (var face:faces) bounds.add(face);
        Vec3 min=bounds.min,size=bounds.max.subtract(min);
        // ModelPart emits six quads per closed box. Verify the topology before
        // treating them as a group. A cut through two legs must never join their caps.
        List<Face> loose=new ArrayList<>();
        for (int i=0;i<faces.size();) {
            if (i+6<=faces.size()) {
                var cube=faces.subList(i,i+6);
                if (box(cube)) {
                    partitionBox(actor,cube,min,size);
                    i+=6;
                    continue;
                }
            }
            loose.add(faces.get(i++));
        }
        if (!loose.isEmpty()) slice(actor,loose,min,size);
        faces.clear();
    }

    private static boolean box(List<Face> group) {
        var corners=new HashSet<Vec3>();
        for (var face:group) {
            if (face.points.size()!=4 || face.type!=group.get(0).type) return false;
            for (var v:face.points) corners.add(v.p);
            if (corners.size()>8) return false;
        }
        return corners.size()==8;
    }

    private void partitionBox(LivingEntity actor,List<Face> group,Vec3 min,Vec3 size) {
        if (horizontal && !(actor instanceof net.minecraft.world.entity.monster.Slime)) {
            var b=new Section();
            for (var f:group) b.add(f);
            Vec3 p=b.center();
            double front=p.z-min.z;
            if (actor instanceof net.minecraft.world.entity.monster.Spider) {
                // Four pairs of long angled legs cross several clipping planes.
                // Keep each leg intact, grouped by its side and fore/aft position.
                if (Math.abs(p.x)>size.x*.095) assign((p.z>0?2:4)+(p.x>0?1:0),group);
                else assign(p.z>.23*actor.getBbHeight()?0:p.z<-.18*actor.getBbHeight()?6:1,group);
                return;
            }
            if (p.y<min.y+.39*size.y && Math.abs(p.x)>size.x*.08) {
                assign((front>size.z*.5?2:4)+(p.x>0?1:0),group);
                return;
            }
            if (front>size.z*.7 && p.y>min.y+.45*size.y) {
                assign(0,group);
                return;
            }
            if (p.y>min.y+.39*size.y && b.min.y>=min.y+size.y*.23) {
                var rear=new ArrayList<Face>();
                assign(1,divide(group,2,min.z+.32*size.z,rear));
                assign(6,rear);
                return;
            }
        }
        slice(actor,group,min,size);
    }

    private void slice(LivingEntity actor,List<Face> group,Vec3 min,Vec3 size) {
        var feet=new ArrayList<Face>();
        var upper=divide(group,1,min.y+.39*size.y,feet);
        if (horizontal) {
            var rear=new ArrayList<Face>();
            var front=divide(feet,2,min.z+.5*size.z,rear);
            pair(rear,4);
            pair(front,2);
            var trunk=new ArrayList<Face>();
            assign(0,divide(upper,2,min.z+.70*size.z,trunk));
            var back=new ArrayList<Face>();
            assign(1,divide(trunk,2,min.z+.32*size.z,back));
            assign(6,back);
        } else {
            pair(feet,4);
            var middle=new ArrayList<Face>();
            assign(0,divide(upper,1,min.y+.74*size.y,middle));
            double span=Math.min(actor.getBbWidth()*.41,size.x*.32);
            var right=new ArrayList<Face>();
            var rest=divide(middle,0,-span,right);
            var core=new ArrayList<Face>();
            assign(3,divide(rest,0,span,core));
            assign(2,right);
            var pelvis=new ArrayList<Face>();
            assign(1,divide(core,1,min.y+.53*size.y,pelvis));
            assign(6,pelvis);
        }
    }

    private void pair(List<Face> legs,int first) {
        var right=new ArrayList<Face>();
        assign(first+1,divide(legs,0,0,right));
        assign(first,right);
    }
}
