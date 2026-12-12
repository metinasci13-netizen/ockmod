package com.ockarms.smartarm;

import com.ockarms.core.Terrain;
import com.ockarms.core.V;
import java.util.ArrayList;
import java.util.List;

/**
 * Dort kolun tamami. tick() hedefleri saniyede 20 kez gunceller,
 * pose() her render karesinde FABRIK ile eklemleri cozer.
 */
public final class SmartArms {
    public static final class Body {
        public V feet = V.ZERO, velocity = V.ZERO, forward = new V(0, 0, 1);
        public boolean climbing;
    }

    public final ArmState[] arms = {new ArmState(), new ArmState(), new ArmState(), new ArmState()};
    private final FootholdScanner scanner = new FootholdScanner();
    private int age;

    private static double side(int i) { return i % 2 == 0 ? -1 : 1; }
    private static boolean upper(int i) { return i < 2; }
    private static int pair(int i) { return i == 0 || i == 3 ? 0 : 1; }

    private static V right(V forward) { return forward.cross(V.UP).norm(); }

    public static V root(V feet, V forward, int i) {
        return feet.add(new V(0, upper(i) ? 1.30 : 1.00, 0))
                .sub(forward.mul(0.28))
                .add(right(forward).mul(0.18 * side(i)));
    }

    private static V rootDirection(V forward, int i) {
        return right(forward).mul(side(i) * 0.8)
                .add(V.UP.mul(upper(i) ? 0.8 : -0.1))
                .sub(forward.mul(0.6)).norm();
    }

    public void tick(Body body, Terrain world) {
        age++;
        V fwd = body.forward.norm(), right = right(fwd);
        V center = body.feet.add(new V(0, 1.1, 0));
        for (int i = 0; i < ArmConfig.ARMS; i++) {
            ArmState arm = arms[i];
            if (!arm.ready) {
                arm.tip = root(body.feet, fwd, i).add(rootDirection(fwd, i));
                arm.ready = true;
            }
            arm.prevTip = arm.tip;
            arm.prevNormal = arm.normal;
            if (arm.mode == ArmState.Mode.STEPPING) {
                advance(arm);
            } else if (!upper(i) || body.climbing) {
                walk(i, arm, body, world, center, fwd, right);
            } else {
                hover(i, arm, body, fwd, right);
            }
        }
    }

    private void walk(int i, ArmState arm, Body body, Terrain world, V center, V fwd, V right) {
        V lead = body.velocity.mul(6);
        if (lead.len() > 2.5) lead = lead.norm().mul(2.5);
        double height = body.climbing ? (upper(i) ? 2.2 : -1.0) : -1.0;
        V ideal = body.feet.add(right.mul(side(i) * 2.4))
                .add(fwd.mul(upper(i) ? 1.4 : -0.6))
                .add(new V(0, height, 0))
                .add(lead);

        if (arm.mode == ArmState.Mode.PLANTED) {
            boolean gone = world.ray(arm.tip.add(arm.normal.mul(0.25)), arm.tip.sub(arm.normal.mul(0.25))) == null;
            boolean tooFar = root(body.feet, fwd, i).dist(arm.tip) > ArmConfig.MAX_LENGTH - 0.5;
            if (gone || tooFar) arm.mode = ArmState.Mode.HOVER;
        }
        boolean wantsStep = arm.mode != ArmState.Mode.PLANTED
                || arm.tip.dist(ideal) > ArmConfig.STEP_TRIGGER + body.velocity.len();
        if (!wantsStep || otherPairStepping(i)) {
            if (arm.mode == ArmState.Mode.HOVER) hover(i, arm, body, fwd, right);
            return;
        }
        List<V> taken = new ArrayList<>();
        for (int j = 0; j < ArmConfig.ARMS; j++) {
            if (j == i) continue;
            if (arms[j].mode == ArmState.Mode.PLANTED) taken.add(arms[j].tip);
            if (arms[j].mode == ArmState.Mode.STEPPING) taken.add(arms[j].to);
        }
        Terrain.Hit hit = scanner.choose(world, center, ideal, right.mul(side(i)), taken);
        if (hit == null) {
            if (arm.mode == ArmState.Mode.HOVER) hover(i, arm, body, fwd, right);
            return;
        }
        if (arm.mode == ArmState.Mode.PLANTED && hit.pos().dist(arm.tip) < 0.8) return;
        arm.from = arm.tip;
        arm.to = hit.pos();
        arm.toNormal = hit.normal();
        arm.stepTick = 0;
        arm.mode = ArmState.Mode.STEPPING;
    }

    /** Eski noktadan yenisine yuzeyden uzaklasan bir Bezier yayi. */
    private void advance(ArmState arm) {
        arm.stepTick++;
        double t = Math.min(1, (double) arm.stepTick / ArmConfig.STEP_TICKS);
        double e = t * t * (3 - 2 * t), u = 1 - e;
        V lift = arm.normal.add(arm.toNormal).norm().mul(0.8 + 0.35 * arm.from.dist(arm.to));
        V control = arm.from.lerp(arm.to, 0.5).add(lift);
        arm.tip = arm.from.mul(u * u).add(control.mul(2 * u * e)).add(arm.to.mul(e * e));
        if (arm.stepTick >= ArmConfig.STEP_TICKS) {
            arm.tip = arm.to;
            arm.normal = arm.toNormal;
            arm.mode = ArmState.Mode.PLANTED;
        }
    }

    /** Omuz ustunde nefes alir gibi suzulme. */
    private void hover(int i, ArmState arm, Body body, V fwd, V right) {
        double p = age * 0.08 + i * 1.7;
        V want = root(body.feet, fwd, i)
                .add(right.mul(side(i) * (1.7 + 0.18 * Math.sin(p))))
                .add(V.UP.mul((upper(i) ? 1.0 : -0.6) + 0.22 * Math.sin(p * 0.7)))
                .add(fwd.mul(1.4 + 0.15 * Math.cos(p * 0.9)));
        arm.tip = arm.tip.add(body.velocity.mul(0.8)).lerp(want, 0.2);
        arm.normal = fwd.mul(-1).add(V.UP.mul(0.5)).norm();
        arm.mode = ArmState.Mode.HOVER;
    }

    private boolean otherPairStepping(int i) {
        for (int j = 0; j < ArmConfig.ARMS; j++) {
            if (pair(j) != pair(i) && arms[j].mode == ArmState.Mode.STEPPING) return true;
        }
        return false;
    }

    /** Her karede cagrilir. feet ve forward, karenin ara degeri olmalidir. */
    public V[] pose(int i, V feet, V forward, double partialTick) {
        ArmState arm = arms[i];
        V fwd = forward.norm();
        V tip = arm.prevTip.lerp(arm.tip, partialTick);
        V normal = arm.prevNormal.lerp(arm.normal, partialTick).norm();
        return FabrikSolver.solve(root(feet, fwd, i), tip, rootDirection(fwd, i), normal);
    }
}
