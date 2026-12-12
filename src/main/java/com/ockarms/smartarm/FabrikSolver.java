package com.ockarms.smartarm;

import com.ockarms.core.V;

/**
 * FABRIK ters kinematik. Baslangic pozu olarak boyu zincire esit bir Bezier egrisi kullanir;
 * boylece 12 eklemli kol her karede ayni, kirilmasiz sekli uretir (titreme olmaz).
 */
public final class FabrikSolver {
    private FabrikSolver() {}

    /**
     * @param rootDir kolun sirttan cikis yonu
     * @param tipDir  ucun hedefe yaklasma yonu (yuzeyden disari bakan normal)
     * @return SEGMENTS + 1 eklem noktasi; [0] kok, [son] uc
     */
    public static V[] solve(V root, V target, V rootDir, V tipDir) {
        int n = ArmConfig.SEGMENTS;
        double dist = root.dist(target);
        double total = Math.max(ArmConfig.MIN_LENGTH, Math.min(ArmConfig.MAX_LENGTH, dist * 1.3));
        V out = rootDir.norm(), in = tipDir.norm();
        if (dist >= total) {                       // erisim disi: duz uzan
            V dir = target.sub(root).norm();
            V[] straight = new V[n + 1];
            for (int i = 0; i <= n; i++) straight[i] = root.add(dir.mul(total * i / n));
            return straight;
        }
        V[] joints = guess(root, target, out, in, total);
        double seg = total / n;
        for (int it = 0; it < ArmConfig.IK_ITERATIONS; it++) {
            // Geriye gecis: ucu hedefe koy, koke dogru ilerle
            joints[n] = target;
            for (int i = n - 1; i >= 0; i--) {
                joints[i] = joints[i + 1].add(joints[i].sub(joints[i + 1]).norm().mul(seg));
            }
            // Ileriye gecis: kokten uca, eklem aci sinirini uygula
            joints[0] = root;
            V previous = out;
            boolean limit = it < ArmConfig.IK_ITERATIONS - 3;
            for (int i = 1; i <= n; i++) {
                V dir = joints[i].sub(joints[i - 1]).norm();
                if (limit) dir = clampBend(previous, dir);
                joints[i] = joints[i - 1].add(dir.mul(seg));
                previous = dir;
            }
            if (!limit && joints[n].dist(target) < 0.01) break;
        }
        return joints;
    }

    private static V clampBend(V from, V to) {
        double cos = Math.max(-1, Math.min(1, from.dot(to)));
        if (Math.acos(cos) <= ArmConfig.MAX_BEND) return to;
        V side = to.sub(from.mul(cos));
        if (side.len() < 1e-6) side = from.cross(Math.abs(from.y()) > 0.9 ? new V(1, 0, 0) : V.UP);
        return from.mul(Math.cos(ArmConfig.MAX_BEND)).add(side.norm().mul(Math.sin(ArmConfig.MAX_BEND))).norm();
    }

    /** Uzunlugu total olan egriyi bulup esit aralikli noktalara boler. */
    private static V[] guess(V root, V target, V out, V in, double total) {
        double lo = 0, hi = total;
        V[] curve = null;
        for (int it = 0; it < 14; it++) {
            double k = (lo + hi) / 2;
            curve = sample(root, root.add(out.mul(k)), target.add(in.mul(k)), target, 48);
            if (length(curve) < total) lo = k; else hi = k;
        }
        int n = ArmConfig.SEGMENTS;
        double step = length(curve) / n, travelled = 0;
        V[] joints = new V[n + 1];
        joints[0] = root;
        int next = 1;
        for (int i = 1; i < curve.length && next < n; i++) {
            double len = curve[i].dist(curve[i - 1]);
            while (next < n && travelled + len >= step * next) {
                joints[next] = curve[i - 1].lerp(curve[i], (step * next - travelled) / len);
                next++;
            }
            travelled += len;
        }
        while (next <= n) joints[next++] = target;
        return joints;
    }

    private static V[] sample(V a, V b, V c, V d, int count) {
        V[] pts = new V[count + 1];
        for (int i = 0; i <= count; i++) {
            double t = (double) i / count, u = 1 - t;
            pts[i] = a.mul(u * u * u).add(b.mul(3 * u * u * t)).add(c.mul(3 * u * t * t)).add(d.mul(t * t * t));
        }
        return pts;
    }

    private static double length(V[] pts) {
        double l = 0;
        for (int i = 1; i < pts.length; i++) l += pts[i].dist(pts[i - 1]);
        return l;
    }
}
