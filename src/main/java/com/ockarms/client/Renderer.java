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
    private static final int SUB = 4;
    private static final int FULL_BRIGHT = 0xF000F0;

    private static VertexConsumer out;
    private static Matrix4f mat;
    private static Matrix3f nmat;
    private static int light;
    private static V cameraEye;

    @SubscribeEvent
    public static void playerPose(net.minecraftforge.client.event.RenderPlayerEvent.Pre e) {
        Player p = e.getEntity();
        ClientLogic.Visual vis = ClientLogic.VISUALS.get(p.getId());
        if (vis == null || !vis.walk || !HarnessItem.wearing(p)) return;
        // Render a stationary limb cycle, leaving head rotation intact.
        p.walkAnimation.setSpeed(0);
    }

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
            if (vis.rig.extend > 0.02) for (Tentacle t : vis.rig.arms) arm(mc, t, pt, firstPerson ? ClientLogic.v(cam) : null);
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
        cameraEye = eye;
        int n = Tentacle.N;
        V[] c = new V[n];
        for (int i = 0; i < n; i++) c[i] = t.prev[i].lerp(t.pos[i], pt);
        V[] s = new V[(n - 1) * SUB + 1];
        for (int i = 0; i < n - 1; i++) {
            for (int k = 0; k < SUB; k++) {
                double u=(double)k/SUB;
                V linear=c[i].lerp(c[i+1],u);
                V curved=spline(c[Math.max(0,i-1)],c[i],c[i+1],c[Math.min(n-1,i+2)],u);
                V offset=curved.sub(linear);
                double limit=Math.min(.12,c[i].dist(c[i+1])*.20);
                s[i*SUB+k]=offset.len()>limit?linear.add(offset.norm().mul(limit)):curved;
            }
        }
        s[s.length - 1] = c[n - 1];
        // Route the visible arm around the camera instead of cutting out a large section.
        if (eye != null) {
            V side = c[0].sub(eye); side = new V(side.x(), 0, side.z()).norm();
            if (side.len() < 0.01) side = new V(1, 0, 0);
            for (int i = 1; i < s.length - 1; i++) {
                V delta = s[i].sub(eye);
                double d = delta.len();
                if (d < 0.85) {
                    V away = delta.add(side.mul(0.45)).norm();
                    double weight=Math.min(1,Math.max(0,(0.85-d)/0.35));
                    s[i] = s[i].lerp(eye.add(away.mul(0.85)),weight);
                }
            }
        }

        // Continuous swept metal skin: adjacent sections share the same vertices.
        V[][] rings = new V[s.length][8];
        V axis = null;
        for (int i = 0; i < s.length; i++) {
            V tangent = s[Math.min(s.length-1,i+1)].sub(s[Math.max(0,i-1)]).norm();
            if (axis == null) axis = tangent.cross(Math.abs(tangent.y()) > .9 ? new V(1,0,0) : V.UP).norm();
            V projected = axis.sub(tangent.mul(axis.dot(tangent)));
            axis = projected.len() > .001 ? projected.norm() : tangent.cross(Math.abs(tangent.y()) > .9 ? new V(1,0,0) : V.UP).norm();
            V second = tangent.cross(axis).norm();
            double radius = .124 - .036 * i / (s.length-1.0);
            for (int k=0;k<8;k++) {
                double angle = k*Math.PI/4;
                rings[i][k] = s[i].add(axis.mul(Math.cos(angle)*radius)).add(second.mul(Math.sin(angle)*radius));
            }
        }
        for (int i=1;i<s.length;i++) {
            if (eye != null && (s[i].dist(eye)<.36 || s[i-1].dist(eye)<.36)) continue;
            light = lightAt(mc,s[i]);
            for (int k=0;k<8;k++) {
                int j=(k+1)%8;
                V normal = rings[i][k].sub(s[i]).add(rings[i][j].sub(s[i])).norm();
                int shade = k==4 || k==5 ? 92 : 132;
                vertex(rings[i-1][k],normal,0,0,shade,shade+5,shade+12);
                vertex(rings[i-1][j],normal,1,0,shade,shade+5,shade+12);
                vertex(rings[i][j],normal,1,1,shade,shade+5,shade+12);
                vertex(rings[i][k],normal,0,1,shade,shade+5,shade+12);
            }
        }
        // Fixed wrist socket follows the actual rendered end of the arm.
        V tip = s[s.length - 1];
        V tangent = tip.sub(s[s.length - 2]).norm();
        V wrist = tip.sub(tangent.mul(0.23));
        light = lightAt(mc, tip);
        beam(wrist, tip.add(tangent.mul(0.045)), 0.115, 0.145, 105, 110, 120);
        // A short universal joint overlaps both the arm and independently rotating claw.
        V facing = t.prevFacing.lerp(t.facing, pt).norm();
        beam(tip.sub(facing.mul(0.16)), tip.add(facing.mul(0.12)), 0.145, 0.18, 105, 110, 120);
        // Solid overlapping swivel hub, independent of claw rotation.
        beam(tip.sub(tangent.mul(.19)),tip.add(tangent.mul(.19)),.16,.16,105,110,120);
        beam(tip.sub(facing.mul(.12)),tip.add(facing.mul(.19)),.18,.18,105,110,120);
        claw(mc, t, pt, tip);
        cameraEye = null;
    }

    /** Uc parmakli kiskac + ortasinda kirmizi mercek. */
    private static void claw(Minecraft mc, Tentacle t, float pt, V tip) {
        V dir = t.prevFacing.lerp(t.facing, pt).norm();
        V a = dir.cross(Math.abs(dir.y()) > 0.9 ? new V(1, 0, 0) : V.UP).norm();
        V b = dir.cross(a).norm();
        double open = t.prevOpen + (t.open - t.prevOpen) * pt;
        light = lightAt(mc, tip);
        beam(tip.sub(dir.mul(0.22)), tip.add(dir.mul(0.10)), 0.13, 0.19, 95, 95, 102);
        for (int k = 0; k < 3; k++) {
            double ang = 2 * Math.PI / 3 * k + Math.PI / 4;
            V r = a.mul(Math.cos(ang)).add(b.mul(Math.sin(ang)));
            V base = tip.add(r.mul(0.105)).add(dir.mul(0.045));
            // Kapaliyken sivri bir uc, acikken dort parmak
            V knuckle = base.add(dir.mul(0.30)).add(r.mul(0.04 + 0.24 * open));
            V end = knuckle.add(dir.mul(0.34)).add(r.mul(-0.16 + 0.22 * open));
            beam(base, knuckle, 0.085, 0.075, 125, 125, 132);
            beam(knuckle, end, 0.075, 0.008, 180, 180, 188);
        }
        double blade=t.prevBlade+(t.blade-t.prevBlade)*pt;
        if(blade>.015) {
            V start=tip.add(dir.mul(.12)), end=start.add(dir.mul(.85*blade));
            beam(start,end,.075,.008,205,210,220);
        }
        light = FULL_BRIGHT;
        beam(tip.add(dir.mul(0.10)), tip.add(dir.mul(0.18)), 0.07, 0.04, 255, 30, 20);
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
        V axis = to.sub(from);
        if (cameraEye != null) {
            double q = Math.max(0, Math.min(1, cameraEye.sub(from).dot(axis) / Math.max(1e-9, axis.dot(axis))));
            if (from.add(axis.mul(q)).dist(cameraEye) < 0.20 + Math.max(r0, r1)) return;
        }
        V dir = axis.norm();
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
            V back = dir.mul(-1);
            vertex(from, back, 0, 0, red, green, blue);
            vertex(from.add(n1.mul(r0)), back, 0, 1, red, green, blue);
            vertex(from.add(n0.mul(r0)), back, 1, 1, red, green, blue);
            vertex(from, back, 1, 0, red, green, blue);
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
