package com.ockarms.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.ockarms.HarnessItem;
import com.ockarms.OckArms;
import com.ockarms.core.Tentacle;
import com.ockarms.core.V;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

@Mod.EventBusSubscriber(modid = OckArms.ID, value = Dist.CLIENT)
public final class Renderer {
    private static final ResourceLocation METAL = new ResourceLocation(OckArms.ID, "textures/entity/metal.png");
    private static final int SIDES = 12, SUB = 4;
    private static final int FULL_BRIGHT = 0xF000F0;

    private static VertexConsumer out;
    private static Matrix4f mat;
    private static Matrix3f nmat;
    private static int light;

    @SubscribeEvent
    public static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float pt = e.getPartialTick();
        PoseStack pose = e.getPoseStack();
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.entityCutoutNoCull(METAL);
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        mat = pose.last().pose();
        nmat = pose.last().normal();
        out = buffers.getBuffer(type);
        for (Player p : mc.level.players()) {
            ClientLogic.Visual vis = ClientLogic.VISUALS.get(p.getId());
            if (vis == null || !vis.ticked || !HarnessItem.wearing(p) || p.isInvisible()) continue;
            boolean firstPerson = p == mc.player && mc.options.getCameraType().isFirstPerson();
            if (vis.rig.extend > 0.02) for (Tentacle t : vis.rig.arms) arm(mc, t, pt, firstPerson ? ClientLogic.v(p.getEyePosition(pt)) : null);
            if (!firstPerson) harness(mc, p, pt);
        }
        pose.popPose();
        buffers.endBatch(type);
    }

    private static int lightAt(Minecraft mc, V p) {
        return LevelRenderer.getLightColor(mc.level, BlockPos.containing(p.x(), p.y(), p.z()));
    }

    private static V spline(V a, V b, V c, V d, double t) {
        double t2 = t * t, t3 = t2 * t;
        return b.mul(2).add(c.sub(a).mul(t))
                .add(a.mul(2).sub(b.mul(5)).add(c.mul(4)).sub(d).mul(t2))
                .add(b.mul(3).sub(a).sub(c.mul(3)).add(d).mul(t3)).mul(0.5);
    }

    private static void arm(Minecraft mc, Tentacle t, float pt, V eye) {
        int n = Tentacle.N;
        V[] c = new V[n];
        for (int i = 0; i < n; i++) c[i] = t.prev[i].lerp(t.pos[i], pt);
        V[] s = new V[(n - 1) * SUB + 1];
        for (int i = 0; i < n - 1; i++) {
            for (int k = 0; k < SUB; k++) {
                s[i * SUB + k] = spline(c[Math.max(0, i - 1)], c[i], c[i + 1], c[Math.min(n - 1, i + 2)], (double) k / SUB);
            }
        }
        s[s.length - 1] = c[n - 1];

        V side = null;
        V[] lastRing = null, lastNormal = null;
        for (int i = 0; i < s.length; i++) {
            V dir = s[Math.min(s.length - 1, i + 1)].sub(s[Math.max(0, i - 1)]).norm();
            // Cerceveyi egri boyunca tasi: burulma olmaz
            if (side == null) side = dir.cross(Math.abs(dir.y()) > 0.9 ? new V(1, 0, 0) : V.UP).norm();
            else side = side.sub(dir.mul(side.dot(dir))).norm();
            V up = dir.cross(side).norm();
            double radius = (0.105 - 0.04 * i / s.length) * (i % SUB == 0 ? 0.72 : 1.0);
            V[] ring = new V[SIDES], normal = new V[SIDES];
            for (int k = 0; k < SIDES; k++) {
                double a = Math.PI * 2 * k / SIDES;
                normal[k] = side.mul(Math.cos(a)).add(up.mul(Math.sin(a)));
                ring[k] = s[i].add(normal[k].mul(radius));
            }
            // Birinci sahista goze yapisik parcalari cizme
            if (lastRing != null && (eye == null || s[i].dist(eye) > 0.8)) {
                light = lightAt(mc, s[i]);
                int shade = i % SUB == 0 ? 120 : 190;
                for (int k = 0; k < SIDES; k++) {
                    int j = (k + 1) % SIDES;
                    float u0 = (float) k / SIDES, u1 = (float) (k + 1) / SIDES;
                    vertex(lastRing[k], lastNormal[k], u0, 0, shade, shade, shade);
                    vertex(lastRing[j], lastNormal[j], u1, 0, shade, shade, shade);
                    vertex(ring[j], normal[j], u1, 1, shade, shade, shade);
                    vertex(ring[k], normal[k], u0, 1, shade, shade, shade);
                }
            }
            lastRing = ring;
            lastNormal = normal;
        }
        claw(mc, t, pt, c[n - 1]);
    }

    /** Uc parmakli kiskac + ortasinda kirmizi mercek. */
    private static void claw(Minecraft mc, Tentacle t, float pt, V tip) {
        V dir = t.prevFacing.lerp(t.facing, pt).norm();
        V a = dir.cross(Math.abs(dir.y()) > 0.9 ? new V(1, 0, 0) : V.UP).norm();
        V b = dir.cross(a).norm();
        double open = t.prevOpen + (t.open - t.prevOpen) * pt;
        light = lightAt(mc, tip);
        beam(tip.sub(dir.mul(0.14)), tip.add(dir.mul(0.08)), 0.12, 0.13, 110, 110, 115);
        for (int k = 0; k < 3; k++) {
            double ang = Math.PI * 2 * k / 3 + Math.PI / 2;
            V r = a.mul(Math.cos(ang)).add(b.mul(Math.sin(ang)));
            V base = tip.add(r.mul(0.10)).add(dir.mul(0.05));
            V knuckle = base.add(dir.mul(0.22)).add(r.mul(0.03 + 0.17 * open));
            V end = knuckle.add(dir.mul(0.20)).add(r.mul(-0.13 + 0.20 * open));
            beam(base, knuckle, 0.045, 0.038, 165, 165, 170);
            beam(knuckle, end, 0.038, 0.006, 205, 205, 210);
        }
        light = FULL_BRIGHT;
        beam(tip.add(dir.mul(0.08)), tip.add(dir.mul(0.13)), 0.05, 0.03, 255, 30, 20);
    }

    private static void harness(Minecraft mc, Player p, float pt) {
        V pos = ClientLogic.v(p.getPosition(pt));
        float yaw = p.yBodyRotO + net.minecraft.util.Mth.wrapDegrees(p.yBodyRot - p.yBodyRotO) * pt;
        V f = ClientLogic.v(Vec3.directionFromRotation(0, yaw));
        V r = f.cross(V.UP).norm();
        double crouch = p.isCrouching() ? -0.2 : 0;
        V back = pos.add(new V(0, 1.15 + crouch, 0)).sub(f.mul(0.22));
        light = lightAt(mc, back);
        beam(back.sub(V.UP.mul(0.32)), back.add(V.UP.mul(0.30)), 0.09, 0.09, 90, 90, 95);
        for (int side = -1; side <= 1; side += 2) {
            V s = r.mul(side * 0.17);
            beam(back.add(s).add(V.UP.mul(0.13)), back.add(s).add(V.UP.mul(0.13)).sub(f.mul(0.13)), 0.11, 0.09, 150, 130, 80);
            beam(back.add(s).sub(V.UP.mul(0.17)), back.add(s).sub(V.UP.mul(0.17)).sub(f.mul(0.13)), 0.11, 0.09, 150, 130, 80);
        }
        V belt = pos.add(new V(0, 0.82 + crouch, 0));
        beam(belt.add(r.mul(0.28)).add(f.mul(0.14)), belt.sub(r.mul(0.28)).add(f.mul(0.14)), 0.05, 0.05, 150, 130, 80);
    }

    /** Iki nokta arasinda altigen, incelen cubuk. */
    private static void beam(V from, V to, double r0, double r1, int red, int green, int blue) {
        V dir = to.sub(from).norm();
        V a = dir.cross(Math.abs(dir.y()) > 0.9 ? new V(1, 0, 0) : V.UP).norm();
        V b = dir.cross(a).norm();
        for (int k = 0; k < 6; k++) {
            double x = Math.PI / 3 * k, y = Math.PI / 3 * (k + 1);
            V n0 = a.mul(Math.cos(x)).add(b.mul(Math.sin(x)));
            V n1 = a.mul(Math.cos(y)).add(b.mul(Math.sin(y)));
            vertex(from.add(n0.mul(r0)), n0, 0, 0, red, green, blue);
            vertex(from.add(n1.mul(r0)), n1, 1, 0, red, green, blue);
            vertex(to.add(n1.mul(r1)), n1, 1, 1, red, green, blue);
            vertex(to.add(n0.mul(r1)), n0, 0, 1, red, green, blue);
            // kapak
            vertex(to, dir, 0, 0, red, green, blue);
            vertex(to.add(n0.mul(r1)), dir, 0, 1, red, green, blue);
            vertex(to.add(n1.mul(r1)), dir, 1, 1, red, green, blue);
            vertex(to, dir, 1, 0, red, green, blue);
        }
    }

    private static void vertex(V p, V n, float u, float v, int r, int g, int b) {
        out.vertex(mat, (float) p.x(), (float) p.y(), (float) p.z())
                .color(r, g, b, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light)
                .normal(nmat, (float) n.x(), (float) n.y(), (float) n.z())
                .endVertex();
    }
}
