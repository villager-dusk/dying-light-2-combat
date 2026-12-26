package mods.dyinglight2execution.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import java.io.BufferedInputStream;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.minecraft.client.model.geom.ModelPart;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Six vanilla part tracks, three grip/arm transforms and a separate blood pass. */
final class KnifeClip {
    private record Quad(int r, int g, int b, float[] data) {}
    private record Instance(int mesh, float[] matrix) {}
    private record Frame(float[] camera, Instance[] instances) {}

    private final Quad[][] meshes;
    private final Frame[] frames;
    private final int fps;
    final Matrix4f swordPose = new Matrix4f();
    final Matrix4f rightArm = new Matrix4f();
    final Matrix4f leftArm = new Matrix4f();
    final Matrix4f leg = new Matrix4f();
    private final float[] transform = new float[12];
    private Frame a;
    private Frame b;
    private float fraction;
    float scale = 1;

    // Clips are loaded per take. Move the six pivots and camera in opposite Y conventions
    // so the blade, camera, blood origin and ragdoll share the target's neck height.
    void fit(LivingEntity target) {
        scale = VictimRig.scale(target);
        float lift = VictimRig.lift(target);
        for (Frame frame : frames) {
            frame.camera[6] += lift;
            for (int i=9; i<44; i+=6) frame.camera[i] -= 16 * lift;
        }
    }

    void scaleHands() {
        if (scale == 1) return;
        swordPose.scaleLocal(scale, scale, scale);
        rightArm.scaleLocal(scale, scale, scale);
        leftArm.scaleLocal(scale, scale, scale);
        leg.scaleLocal(scale, scale, scale);
    }

    static KnifeClip read(ResourceManager resources, ResourceLocation path) throws IOException {
        try (InputStream raw = resources.open(path);
             DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            return new KnifeClip(in);
        }
    }

    private KnifeClip(DataInputStream in) throws IOException {
        int magic = in.readInt();
        if (magic == 0x444c324d) {
            meshes = new Quad[0][];
            fps = bounded(in, 120);
            frames = new Frame[bounded(in, 1201)];
            if (frames.length != 5 * fps + 1) throw new IOException("Unexpected execution duration");
            Instance[] empty = new Instance[0];
            for (int i = 0; i < frames.length; i++) frames[i] = new Frame(floats(in, 92), empty);
            seek(0);
            return;
        }
        if (magic != 0x4b4e4633) throw new IOException("Expected KNF3");
        meshes = new Quad[bounded(in, 100)][];
        fps = bounded(in, 120);
        frames = new Frame[bounded(in, 1201)];
        if (meshes.length != 7) throw new IOException("Invalid effect mesh count");
        if (frames.length < 2) throw new IOException("Missing poses");
        int budget = 100_000;
        for (int i = 0; i < meshes.length; i++) {
            int count = bounded(in, 8192);
            if ((budget -= count) < 0) throw new IOException("Mesh budget exceeded");
            Quad[] quads = meshes[i] = new Quad[count];
            for (int j = 0; j < count; j++) {
                quads[j] = new Quad(in.readUnsignedByte(), in.readUnsignedByte(), in.readUnsignedByte(), floats(in, 15));
            }
        }
        for (int i = 0; i < frames.length; i++) {
            float[] camera = floats(in, 80); // lens, six vanilla part poses, sword and arms
            Instance[] instances = new Instance[bounded(in, 1024)];
            int faces = 0;
            for (int j = 0; j < instances.length; j++) {
                int mesh = in.readUnsignedByte();
                if (mesh >= meshes.length || (faces += meshes[mesh].length) > 30000) {
                    throw new IOException("Invalid mesh in pose " + i);
                }
                instances[j] = new Instance(mesh, floats(in, 12));
            }
            frames[i] = new Frame(camera, instances);
        }
        seek(0);
    }

    private static int bounded(DataInputStream in, int max) throws IOException {
        int value = in.readUnsignedShort();
        if (value < 1 || value > max) throw new IOException("Invalid clip count");
        return value;
    }

    private static float[] floats(DataInputStream in, int n) throws IOException {
        float[] values = new float[n];
        for (int i = 0; i < n; i++) {
            values[i] = in.readFloat();
            if (!Float.isFinite(values[i])) throw new IOException("Invalid transform");
        }
        return values;
    }

    float duration() {
        return (frames.length - 1) / (float) fps;
    }

    void seek(float seconds) {
        float tick = Math.min(frames.length - 1, Math.max(0, seconds * fps));
        int index = Math.min(frames.length - 2, (int) tick);
        a = frames[index];
        b = frames[index + 1];
        fraction = tick - index;
        matrix(swordPose, 44);
        matrix(rightArm, 56);
        matrix(leftArm, 68);
        if (a.camera.length == 92) matrix(leg, 80);
    }

    float camera(int i) {
        return a.camera[i] + fraction * (b.camera[i] - a.camera[i]);
    }

    private void matrix(Matrix4f dst, int off) {
        for (int k = 0; k < 12; k++) transform[k] = camera(off + k);
        float[] m = transform;
        dst.set(m[0], m[4], m[8], 0, m[1], m[5], m[9], 0,
                m[2], m[6], m[10], 0, m[3], m[7], m[11], 1);
    }

    float angle(int i) {
        float d = b.camera[i] - a.camera[i];
        return a.camera[i] + fraction * (float) Math.atan2(Math.sin(d), Math.cos(d));
    }

    private float ease;

    private void part(ModelPart part, int offset) {
        if (ease < 1) {
            part.setPos(part.x + (camera(offset) - part.x) * ease,
                    part.y + (camera(offset + 1) - part.y) * ease,
                    part.z + (camera(offset + 2) - part.z) * ease);
            part.setRotation(part.xRot + (angle(offset + 3) - part.xRot) * ease,
                    part.yRot + (angle(offset + 4) - part.yRot) * ease,
                    part.zRot + (angle(offset + 5) - part.zRot) * ease);
            return;
        }
        part.setPos(camera(offset), camera(offset + 1), camera(offset + 2));
        part.setRotation(angle(offset + 3), angle(offset + 4), angle(offset + 5));
    }

    void pose(ModelPart[] parts, float entryWeight) {
        ease = entryWeight;
        for (int i=0; i<6; i++) if (parts[i]!=null) part(parts[i], 8+i*6);
    }

    // Keep the point on the authored contact track and move the wrist back along the shaft.
    void extendThrust(float distance) {
        Vector3f shoulder = rightArm.getTranslation(new Vector3f());
        Vector3f from = swordPose.getTranslation(new Vector3f()).sub(shoulder);
        Vector3f to = swordPose.translate(0, -distance, 0).getTranslation(new Vector3f()).sub(shoulder);
        aimArm(rightArm, shoulder, from, to);
    }

    void supportGrip(float weight) {
        if (weight <= 0) return;
        Vector3f shoulder = leftArm.getTranslation(new Vector3f());
        Vector3f from = leftArm.transformDirection(new Vector3f(0, 1, 0));
        Vector3f handle = swordPose.transformPosition(new Vector3f(-.025f, .15f, 0));
        Vector3f to = new Vector3f(from).lerp(handle.sub(shoulder), weight);
        aimArm(leftArm, shoulder, from, to);
    }

    // Rotate around the shoulder, preserving roll and arm cross section.
    private static void aimArm(Matrix4f arm, Vector3f shoulder, Vector3f from, Vector3f to) {
        if (to.lengthSquared() < 1e-6f || from.lengthSquared() < 1e-6f) return;
        Quaternionf turn = new Quaternionf().rotationTo(from, to);
        Matrix4f rotate = new Matrix4f().translation(shoulder).rotate(turn)
                .translate(-shoulder.x, -shoulder.y, -shoulder.z);
        arm.mulLocal(rotate).scale(1, to.length() / from.length(), 1);
    }

    // Sample the authored instant even if the render tick passed it. The grip's
    // local Y axis points along the weapon, in camera space.
    Vec3 contact(Vec3 anchor, float yaw, float seconds, float length) {
        return contact(anchor,yaw,seconds,length,0);
    }

    Vec3 contact(Vec3 anchor, float yaw, float seconds, float length, float edge) {
        float[] c = frames[Mth.clamp(Math.round(seconds * fps), 0, frames.length - 1)].camera;
        Vector3f point = new Vector3f(c[47] + length * c[45] + edge * c[44],
                c[51] + length * c[49] + edge * c[48], c[55] + length * c[53] + edge * c[52])
                .rotateZ(-c[2] * Mth.DEG_TO_RAD).rotateX(-c[0] * Mth.DEG_TO_RAD)
                .rotateY(c[1] * Mth.DEG_TO_RAD).add(c[5], c[6], c[7]);
        return anchor.add(new Vec3(-point.x, point.y, -point.z).scale(scale).yRot(-yaw * Mth.DEG_TO_RAD));
    }

    Vec3 restPoint(Vec3 anchor, float yaw, int bone) {
        int offset = 8 + bone * 6;
        // ModelPart pixels have Y down. The vanilla humanoid renderer flips X and Y.
        Vector3f point = new Vector3f(0, bone == 0 ? -4 : 7, 0)
                .rotateX(angle(offset + 3)).rotateY(angle(offset + 4)).rotateZ(angle(offset + 5))
                .add(camera(offset), camera(offset + 1), camera(offset + 2));
        return anchor.add(new Vec3(-point.x / 16, 1.501 - point.y / 16,
                point.z / 16).scale(scale).yRot(-yaw * Mth.DEG_TO_RAD));
    }

    void drawSpray(BufferBuilder buffer, Matrix4f spray, Matrix4f offset, Vec3 anchor, float size) {
        if (size <= 0) return;
        // Only the five moving droplet meshes live here. Residue renders the
        // stains on the actual weapon and sleeves with their own lighting.
        Frame nearest = fraction < .5f ? a : b;
        Vector3f center = new Vector3f();
        for (Instance part : nearest.instances) {
            if (part.mesh < 2) continue;
            float[] m = part.matrix;
            offset.transformPosition(center.set(m[3],m[7],m[11]));
            int packed = Blood.lightAt(anchor.x+center.x, anchor.y+center.y, anchor.z+center.z);
            for (Quad quad : meshes[part.mesh]) {
                float[] d = quad.data;
                float nx = dot(m, 0, d, 3);
                float ny = dot(m, 4, d, 3);
                float nz = dot(m, 8, d, 3);
                float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                float light = .71f + .44f * Math.max(0, (-.59f * nx + .73f * ny + .35f * nz) / Math.max(.00001f, len));
                int red = Math.min(255, (int) (light * quad.r));
                int green = Math.min(255, (int) (light * quad.g));
                int blue = Math.min(255, (int) (light * quad.b));
                for (int k = 0; k < 15; k += 3) {
                    if (k == 3) continue; // The second triplet stores the normal.
                    buffer.vertex(spray, size * dot(m, 0, d, k) + m[3], size * dot(m, 4, d, k) + m[7],
                                    size * dot(m, 8, d, k) + m[11])
                            .uv(.5f,.5f).color(red, green, blue, 255).uv2(packed).endVertex();
                }
            }
        }
    }

    private static float dot(float[] m, int offset, float[] p, int i) {
        return m[offset] * p[i] + m[offset + 1] * p[i + 1] + m[offset + 2] * p[i + 2];
    }
}
