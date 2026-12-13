package com.ockarms.core;

/**
 * Duz duvar tirmanisi. Sag/sol kameraya gore degil DUVARA gore hesaplanir;
 * her kolun kendi bolgesi vardir, ust kollar yukari tutunur, alt kollar govdeyi destekler.
 */
public final class ClimbController {
    public static final double LENGTH = 5.6, MAX_STRETCH = 5.1;

    private final V[] anchor = new V[4], from = new V[4], to = new V[4];
    private final boolean[] stepping = new boolean[4];
    private final int[] step = new int[4], duration = new int[4];
    private V normal;
    /** Govde hizi carpani: kollar gerilince yavasla. */
    public double pace = 1;

    public void reset() {
        normal = null;
        pace = 1;
        for (int i = 0; i < 4; i++) {
            anchor[i] = null;
            stepping[i] = false;
        }
    }

    public boolean planted(int i) { return anchor[i] != null && !stepping[i]; }
    public boolean stepping(int i) { return stepping[i]; }
    public V normal() { return normal; }
    public V anchor(int i) { return stepping[i] ? to[i] : anchor[i]; }
    /** Adim sirasinda ucun havadaki yeri. */
    public V tipDuringStep(int i) { return anchor[i]; }

    private static double side(int i) { return i % 2 == 0 ? -1 : 1; }

    private boolean findWall(Terrain world, V chest, V forward) {
        V right = forward.cross(V.UP).norm();
        V[] tries = {normal == null ? forward : normal.mul(-1), forward, right, right.mul(-1), forward.mul(-1)};
        for (V dir : tries) {
            Terrain.Hit h = world.ray(chest, chest.add(dir.mul(2.6)));
            if (h != null && Math.abs(h.normal().y()) < 0.5) {
                normal = h.normal();
                return true;
            }
        }
        return false;
    }

    /**
     * Her tikte bir kez.
     * @param free hangi kollar tirmanmaya musait
     * @param tips kollarin su anki uclari
     * @return yakinda duvar yoksa false
     */
    public boolean update(V pos, V forward, V velocity, boolean[] free, V[] tips, Terrain world) {
        V chest = pos.add(new V(0, 1.1, 0));
        if (!findWall(world, chest, forward)) {
            reset();
            return false;
        }
        V right = normal.mul(-1).cross(V.UP).norm();
        V planar = velocity.sub(normal.mul(velocity.dot(normal)));
        V lead = planar.mul(8);
        if (lead.len() > 1.6) lead = lead.norm().mul(1.6);
        double speed = planar.len();

        int moving = 0;
        for (int i = 0; i < 4; i++) {
            if (!free[i]) {
                anchor[i] = null;
                stepping[i] = false;
                continue;
            }
            if (!stepping[i]) continue;
            double t = Math.min(1, (double) ++step[i] / duration[i]);
            double e = t * t * (3 - 2 * t);
            anchor[i] = from[i].lerp(to[i], e).add(normal.mul(Math.sin(Math.PI * t) * 0.9))
                    .add(right.mul(side(i) * Math.sin(Math.PI * t) * 0.35));
            if (t >= 1) {
                anchor[i] = to[i];
                stepping[i] = false;
            } else moving++;
        }

        int limit = speed > 0.08 ? 2 : 1;
        for (int round = moving; round < limit; round++) {
            int best = -1;
            double bestUrgency = 0;
            V bestGoal = null;
            for (int i = 0; i < 4; i++) {
                if (!free[i] || stepping[i] || diagonalBusy(i)) continue;
                boolean upper = i < 2;
                V goal = foothold(world, chest, right, lead, i);
                if (goal == null) continue;
                double urgency;
                if (anchor[i] == null) urgency = 100;
                else {
                    V rel = anchor[i].sub(chest);
                    double x = rel.dot(right) * side(i), y = rel.y();
                    double stretch = Rig.root(pos, forward, i).dist(anchor[i]);
                    urgency = anchor[i].dist(goal) - 1.5;
                    if (x < 0.5 || (upper ? y < 0.4 : y > 0.2)) urgency += 5;     // bolgesinden cikti
                    if (stretch > MAX_STRETCH - 0.6) urgency += 10;               // fazla gerildi
                    if (anchor[i].dist(goal) < 0.5) urgency = 0;
                }
                if (urgency > bestUrgency) {
                    bestUrgency = urgency;
                    best = i;
                    bestGoal = goal;
                }
            }
            if (best < 0) break;
            from[best] = anchor[best] != null ? anchor[best] : tips[best];
            to[best] = bestGoal;
            anchor[best] = from[best];
            step[best] = 0;
            duration[best] = (int) Math.max(3, Math.min(7, Math.round(7 - speed * 14)));
            stepping[best] = true;
        }

        double worst = 0;
        for (int i = 0; i < 4; i++) {
            if (free[i] && planted(i)) worst = Math.max(worst, Rig.root(pos, forward, i).dist(anchor[i]));
        }
        pace = Math.max(0.3, Math.min(1, (MAX_STRETCH + 0.3 - worst) / 1.0));
        return true;
    }

    private boolean diagonalBusy(int i) {
        int group = i == 0 || i == 3 ? 0 : 1;
        for (int j = 0; j < 4; j++) {
            if (stepping[j] && (j == 0 || j == 3 ? 0 : 1) != group) return true;
        }
        return false;
    }

    /** Kolun bolgesindeki ideal noktayi duvara yansitir; kenarda govdeye dogru daraltir. */
    private V foothold(Terrain world, V chest, V right, V lead, int i) {
        boolean upper = i < 2;
        double side = side(i);
        double x = (upper ? 2.0 : 1.6) * side + lead.dot(right);
        double y = (upper ? 2.5 : -1.5) + lead.y();
        x = side * Math.max(1.0, Math.min(3.0, x * side));
        y = upper ? Math.max(1.2, Math.min(3.6, y)) : Math.max(-2.6, Math.min(-0.6, y));
        for (double shrink : new double[]{1, 0.75, 0.5}) {
            V point = chest.add(right.mul(x * shrink)).add(V.UP.mul(y * shrink));
            Terrain.Hit h = world.ray(point.add(normal.mul(1.5)), point.sub(normal.mul(2.0)));
            if (h != null && h.normal().dot(normal) > 0.9) return h.pos();
        }
        return null;
    }

    /** Sabit boylu, kendi tarafina ve duvardan disari kavisli kol. */
    public V[] shape(V root, int i, V tip) {
        V right = normal.mul(-1).cross(V.UP).norm();
        double side = side(i);
        V out = right.mul(side * 0.9).add(V.UP.mul(i < 2 ? 0.55 : -0.35)).add(normal.mul(0.75)).norm();
        V in = normal.add(right.mul(side * 0.35)).norm();
        double lo = 0, hi = LENGTH;
        V[] curve = null;
        for (int it = 0; it < 12; it++) {
            double k = (lo + hi) / 2;
            curve = bezier(root, root.add(out.mul(k)), tip.add(in.mul(k * 0.8)), tip);
            if (length(curve) < LENGTH) lo = k; else hi = k;
        }
        return resample(curve, Tentacle.N);
    }

    private static V[] bezier(V a, V b, V c, V d) {
        V[] p = new V[41];
        for (int i = 0; i <= 40; i++) {
            double t = i / 40.0, u = 1 - t;
            p[i] = a.mul(u * u * u).add(b.mul(3 * u * u * t)).add(c.mul(3 * u * t * t)).add(d.mul(t * t * t));
        }
        return p;
    }

    private static double length(V[] p) {
        double l = 0;
        for (int i = 1; i < p.length; i++) l += p[i].dist(p[i - 1]);
        return l;
    }

    private static V[] resample(V[] curve, int count) {
        double each = length(curve) / (count - 1), travelled = 0;
        V[] out = new V[count];
        out[0] = curve[0];
        int next = 1;
        for (int i = 1; i < curve.length && next < count - 1; i++) {
            double len = curve[i].dist(curve[i - 1]);
            while (next < count - 1 && travelled + len >= each * next) {
                out[next] = curve[i - 1].lerp(curve[i], (each * next - travelled) / Math.max(1e-9, len));
                next++;
            }
            travelled += len;
        }
        while (next < count) out[next++] = curve[curve.length - 1];
        return out;
    }
}
