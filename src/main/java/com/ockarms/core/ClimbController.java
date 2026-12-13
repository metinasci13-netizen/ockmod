package com.ockarms.core;

/**
 * Tum tirmanis yuzeyleri (duvar, kose, tavan, cati) icin tek sistem.
 * Ilkeler: (1) cerceve kameradan degil yuzeyden gelir, (2) carpisma adimdan ONCE planlanir,
 * (3) sekli tek bir uretici belirler, sonradan itme/yumusatma yoktur.
 */
public final class ClimbController {
    public static final double MAX_REACH = 9.6, PREFERRED = 4.0, CLEARANCE = 0.40;
    private static final double WRIST = 0.35;
    /** Kavis secenekleri: {yana, yukari, yuzeyden disari} */
    private static final double[][] BULGE = {
        {0.9, 0.55, 0.75}, {1.4, 0.3, 0.5}, {0.5, 0.3, 1.4}, {0.9, 1.3, 0.8}, {1.0, -0.4, 0.9}
    };

    private final V[] anchor = new V[4], anchorNormal = new V[4], from = new V[4], to = new V[4];
    private final V[] fromNormal = new V[4], toNormal = new V[4], air = new V[4];
    private final V[][] shapes = new V[4][];
    private final boolean[] stepping = new boolean[4];
    private final int[] step = new int[4], duration = new int[4], variant = new int[4];
    private V normal, right, heading;
    private boolean ceiling;
    private int lost;
    public double pace = 1;

    public void reset() {
        normal = right = heading = null;
        pace = 1;
        lost = 0;
        for (int i = 0; i < 4; i++) {
            anchor[i] = air[i] = null;
            shapes[i] = null;
            stepping[i] = false;
            variant[i] = 0;
        }
    }

    public boolean planted(int i) { return anchor[i] != null && !stepping[i]; }
    public boolean stepping(int i) { return stepping[i]; }
    public V anchor(int i) { return stepping[i] ? to[i] : anchor[i]; }
    public V anchorNormal(int i) { return stepping[i] ? toNormal[i] : anchorNormal[i]; }
    public V normal() { return normal; }
    public V[] shapeOf(int i) { return shapes[i]; }

    private static double side(int i) { return i % 2 == 0 ? -1 : 1; }
    private static boolean upper(int i) { return i < 2; }

    // ---------------------------------------------------------------- yuzey cercevesi

    private boolean updateFrame(Terrain world, V chest, V forward, V velocity) {
        V flat = new V(forward.x(), 0, forward.z()).norm();
        if (heading == null) heading = flat;
        V found = null;
        V move = new V(velocity.x(), 0, velocity.z());
        // Ic kose: hareket yonunde yakin duvar varsa ona gec
        if (move.len() > 0.05) {
            Terrain.Hit h = world.ray(chest, chest.add(move.norm().mul(1.5)));
            if (h != null && Math.abs(h.normal().y()) < 0.5) found = h.normal();
        }
        Terrain.Hit over = world.ray(chest, chest.add(V.UP.mul(2.6)));
        boolean overhead = over != null && over.normal().y() < -0.7;
        if (found == null && normal != null && !ceiling) {
            Terrain.Hit h = world.ray(chest, chest.sub(normal.mul(2.8)));
            if (h != null && Math.abs(h.normal().y()) < 0.5) found = h.normal();
        }
        // Dis kose: kenari gecince koseyi dolanan isin
        if (found == null && normal != null && !ceiling && move.len() > 0.05) {
            V behind = chest.sub(normal.mul(1.8));
            Terrain.Hit h = world.ray(behind, behind.sub(move.norm().mul(3.0)));
            if (h != null && Math.abs(h.normal().y()) < 0.5) found = h.normal();
        }
        if (found == null && !overhead) {
            V r = heading.cross(V.UP).norm();
            for (V dir : new V[]{heading, r, r.mul(-1), heading.mul(-1)}) {
                Terrain.Hit h = world.ray(chest, chest.add(dir.mul(2.8)));
                if (h != null && Math.abs(h.normal().y()) < 0.5) { found = h.normal(); break; }
            }
        }
        boolean nowCeiling = overhead && found == null;
        if (nowCeiling) found = new V(0, -1, 0);
        if (found == null) {
            // Cati kenari gibi kisa bosluklarda cerceveyi bir sure koru
            return normal != null && ++lost <= 30;
        }
        lost = 0;
        if (nowCeiling != ceiling || normal == null) {
            ceiling = nowCeiling;
            normal = found;
            right = null;
        } else {
            V blend = normal.lerp(found, 0.2);           // ani donus yok
            normal = blend.len() < 0.1 ? found : blend.norm();
        }
        V wanted;
        if (ceiling) {
            V h = heading.lerp(flat, 0.08);
            if (h.len() > 0.1) heading = h.norm();
            wanted = heading.cross(V.UP).norm();
        } else {
            wanted = normal.mul(-1).cross(V.UP).norm();
            heading = normal.mul(-1);
        }
        if (right == null) right = wanted;
        else {
            V r = right.lerp(wanted, 0.2);
            right = r.len() < 0.1 ? wanted : r.norm();
        }
        return true;
    }

    /** Ceiling'de "ust" kollar one, "alt" kollar arkaya; duvarda yukari/asagi. */
    private V ideal(V chest, V lead, int i) {
        if (ceiling) {
            return chest.add(right.mul(side(i) * 2.0)).add(heading.mul(upper(i) ? 2.0 : -1.8)).add(V.UP.mul(1.8)).add(lead);
        }
        return chest.add(right.mul(side(i) * (upper(i) ? 2.0 : 1.7)))
                .add(V.UP.mul(upper(i) ? 2.4 : -1.5)).add(lead);
    }

    private V bodyForward = new V(0,0,1);
    private V bodyPosition = V.ZERO;
    private V root(V pos, int i) {
        return Rig.root(pos,bodyForward,i);
    }

    // ---------------------------------------------------------------- tik

    public boolean update(V pos, V forward, V velocity, boolean[] free, V[] tips, V roofTarget, Terrain world) {
        bodyForward=forward.norm(); bodyPosition=pos;
        V chest = pos.add(new V(0, 1.1, 0));
        if (!updateFrame(world, chest, forward, velocity)) {
            reset();
            return false;
        }
        V planar = velocity.sub(normal.mul(velocity.dot(normal)));
        V lead = planar.mul(8);
        if (lead.len() > 1.6) lead = lead.norm().mul(1.6);
        double speed = planar.len();

        int moving = 0, held = 0;
        for (int i = 0; i < 4; i++) {
            if (!free[i]) {
                anchor[i] = null;
                shapes[i] = null;
                stepping[i] = false;
                continue;
            }
            if (stepping[i]) {
                double t = Math.min(1, (double) ++step[i] / duration[i]);
                double e = t * t * (3 - 2 * t), arc = Math.sin(Math.PI * t);
                V out = fromNormal[i].add(toNormal[i]).norm();
                anchor[i] = from[i].lerp(to[i], e).add(out.mul(arc * 0.8)).add(right.mul(side(i) * arc * 0.35));
                anchorNormal[i] = fromNormal[i].lerp(toNormal[i], e).norm();
                if (t >= 1) {
                    anchor[i] = to[i];
                    anchorNormal[i] = toNormal[i];
                    stepping[i] = false;
                } else moving++;
            }
            if (anchor[i] != null && !stepping[i]) {
                boolean gone = world.ray(anchor[i].add(anchorNormal[i].mul(0.25)), anchor[i].sub(anchorNormal[i].mul(0.25))) == null;
                if (gone || root(pos, i).dist(anchor[i]) > MAX_REACH) anchor[i] = null;
                else held++;
            }
        }

        // Hangi kol adim atmali? En acil olan, en fazla iki capraz kol.
        boolean[] tried = new boolean[4];
        int limit = ceiling ? 1 : speed > 0.08 ? 2 : 1;
        int attempts = 0;
        while (moving < limit && attempts++ < 3) {
            int best = -1;
            double bestUrgency = 0.05;
            for (int i = 0; i < 4; i++) {
                if (!free[i] || stepping[i] || tried[i] || diagonalBusy(i)) continue;
                double urgency = urgency(pos, chest, lead, roofTarget, i);
                // Destek kurali: tutunan kol, geriye iki destek kalmadan kalkmaz (zorunlu haller haric)
                if (anchor[i] != null && held - 1 < 2 && urgency < 5) continue;
                if (urgency > bestUrgency) {
                    bestUrgency = urgency;
                    best = i;
                }
            }
            if (best < 0) break;
            tried[best] = true;
            Plan plan = plan(world, pos, chest, lead, roofTarget, best, free);
            if (plan == null) continue;
            if (anchor[best] != null && plan.point.dist(anchor[best]) < 0.6) continue;
            if (anchor[best] != null) held--;
            from[best] = anchor[best] != null ? anchor[best] : tips[best];
            fromNormal[best] = anchor[best] != null ? anchorNormal[best] : plan.normal;
            to[best] = plan.point;
            toNormal[best] = plan.normal;
            variant[best] = plan.variant;
            anchor[best] = from[best];
            anchorNormal[best] = fromNormal[best];
            step[best] = 0;
            duration[best] = (int) Math.max(4, Math.min(8, Math.round(8 - speed * 16)));
            stepping[best] = true;
            moving++;
        }

        // Sekiller: tek uretici. Carpisiyorsa baska kavis secilir, eklemler itilmez.
        for (int i = 0; i < 4; i++) {
            if (!free[i]) continue;
            V r = root(pos, i);
            V tip, n;
            if (anchor[i] != null) {
                n = anchorNormal[i];
                tip = anchor[i].add(n.mul(WRIST));
                air[i] = tip;
            } else {
                // Tutunacak yer yok: kendi bolgesinde toplu bekle
                V rest = chest.add(right.mul(side(i) * 2.0)).add(V.UP.mul(upper(i) ? 1.4 : -0.9)).add(normal.mul(0.4));
                if (world.ray(chest, rest) != null) rest = chest.add(right.mul(side(i) * 0.9)).add(normal.mul(0.5));
                air[i] = air[i] == null ? tips[i].lerp(rest, 0.3) : air[i].add(velocity).lerp(rest, 0.25);
                tip = air[i];
                n = normal;
            }
            V[] current = shape(r, i, tip, n, variant[i]);
            double bad = penalty(world, current, i);
            if (bad > 0.5) {
                for (int v = 0; v < BULGE.length; v++) {
                    if (v == variant[i]) continue;
                    V[] other = shape(r, i, tip, n, v);
                    double p = penalty(world, other, i);
                    if (p < bad - 0.4) {                 // histerezis: ancak belirgin iyiyse degistir
                        bad = p;
                        current = other;
                        variant[i] = v;
                    }
                }
            }
            shapes[i] = current;
        }

        double worst = 0;
        int support = 0;
        for (int i = 0; i < 4; i++) {
            if (free[i] && planted(i)) {
                worst = Math.max(worst, root(pos, i).dist(anchor[i]));
                support++;
            }
        }
        double targetPace = Math.max(0.35, Math.min(1, (7.5 - worst) / 2.0));
        if (support < 2) targetPace = Math.min(targetPace, support == 0 ? 0.35 : 0.65);
        pace += (targetPace - pace) * (targetPace < pace ? 0.55 : 0.24);
        return true;
    }

    private boolean diagonalBusy(int i) {
        int group = i == 0 || i == 3 ? 0 : 1;
        for (int j = 0; j < 4; j++) {
            if (stepping[j] && (j == 0 || j == 3 ? 0 : 1) != group) return true;
        }
        return false;
    }

    private double urgency(V pos, V chest, V lead, V roofTarget, int i) {
        if (anchor[i] == null) return 100;
        if (roofTarget != null && upper(i)) {
            boolean onRoof = anchorNormal[i].y() > 0.7 && anchor[i].dist(roofTarget) < 2;
            return onRoof ? 0 : 20;
        }
        V rel = anchor[i].sub(chest);
        double x = rel.dot(right) * side(i);
        double reach = root(pos, i).dist(anchor[i]);
        double u = anchor[i].dist(ideal(chest, lead, i)) - 2.0;            // histerezis payi
        if (x < 0.3) u += 6;                                              // karsi tarafa gecti
        if (!ceiling && (upper(i) ? rel.y() < 0.3 : rel.y() > 0.6)) u += 5;
        if (ceiling && (upper(i) ? rel.dot(heading) < 0 : rel.dot(heading) > 0.3)) u += 5;
        if (reach > 5.8) u += (reach - 5.8) * 4;
        if (anchorNormal[i].dot(normal) < 0.3 && reach > 4.5) u += 3;      // eski yuzeyde kaldi
        return u;
    }

    private record Plan(V point, V normal, int variant) {}

    /** Aday noktalari toplar, puanlar ve kolun gercek kavisiyle carpisma denetimi yapar. */
    private Plan plan(Terrain world, V pos, V chest, V lead, V roofTarget, int i, boolean[] free) {
        double s = side(i);
        V goal = ideal(chest, lead, i);
        if (roofTarget != null && upper(i)) goal = roofTarget.add(right.mul(s * 0.85));
        java.util.List<Terrain.Hit> hits = new java.util.ArrayList<>(24);
        V along = ceiling ? heading : V.UP;
        V into = normal.mul(-1);
        for (double a : new double[]{0, -0.9, 0.9}) {
            for (double b : new double[]{0, -0.8, 0.9}) {
                V p = goal.add(right.mul(b * s)).add(along.mul(a));
                V start = ceiling ? p.add(normal.mul(1.8)) : p.add(normal.mul(2.0));
                if (world.ray(chest, start) != null) start = p.add(normal.mul(0.6));
                add(hits, world.ray(start, p.add(into.mul(2.5))));
            }
        }
        add(hits, world.ray(goal.add(V.UP.mul(1.8)), goal.sub(V.UP.mul(2.5))));        // cikinti ustu
        add(hits, world.ray(chest, chest.add(goal.sub(chest).mul(1.6))));
        add(hits, world.ray(chest, chest.add(right.mul(s * 6))));                      // ic kose yan duvari
        add(hits, world.ray(chest.add(V.UP.mul(1.2)), chest.add(V.UP.mul(1.2)).add(right.mul(s * 6))));
        add(hits, world.ray(goal, goal.add(right.mul(-s * 3)).add(into.mul(1.5))));    // dis kose

        java.util.List<Terrain.Hit> ranked = new java.util.ArrayList<>();
        java.util.List<Double> costs = new java.util.ArrayList<>();
        V r = root(pos, i);
        for (Terrain.Hit h : hits) {
            V p = h.pos();
            double d = r.dist(p);
            double x = p.sub(chest).dot(right) * s;
            if (d > MAX_REACH - 0.3 || x < -0.8) continue;
            if (h.normal().y() > 0.7 && !ceiling && p.y() < pos.y() - 0.2 && upper(i)) continue;
            boolean taken = false;
            for (int j = 0; j < 4; j++) if (j != i && free[j] && anchor(j) != null && anchor(j).dist(p) < 1.2) taken = true;
            if (taken) continue;
            double cost = p.dist(goal) * 0.9 + Math.abs(d - PREFERRED) * 0.45 + Math.max(0, d - 5) * 1.5;
            cost += Math.max(0, 0.5 - x) * 3;
            double y = p.y() - chest.y();
            if (!ceiling) cost += upper(i) ? Math.max(0, 0.6 - y) * 2 : Math.max(0, y + 0.2) * 2;
            int k = 0;
            while (k < costs.size() && costs.get(k) <= cost) k++;
            costs.add(k, cost);
            ranked.add(k, h);
        }
        Plan best = null;
        double bestScore = Double.MAX_VALUE;
        for (int c = 0; c < Math.min(4, ranked.size()); c++) {
            Terrain.Hit h = ranked.get(c);
            for (int v = 0; v < BULGE.length; v++) {
                double score = costs.get(c) + penalty(world, shape(r, i, h.pos().add(h.normal().mul(WRIST)), h.normal(), v), i)
                        + (v == variant[i] ? 0 : 0.3);
                if (score < bestScore) {
                    bestScore = score;
                    best = new Plan(h.pos(), h.normal(), v);
                }
                if (v == 0 && score - costs.get(c) < 0.31) break;       // ilk secenek temiz
            }
        }
        return best;
    }

    private static void add(java.util.List<Terrain.Hit> list, Terrain.Hit h) {
        if (h != null) list.add(h);
    }

    /** 0 = temiz. Diger kollarin govdesine yakinlik ve blok icinden gecis. */
    private double penalty(Terrain world, V[] a, int i) {
        double p = 0;
        V lateral=bodyForward.cross(V.UP).norm();
        for(int k=1;k<a.length;k++) {
            for(int m=0;m<=4;m++) {
                V rel=a[k-1].lerp(a[k],m*.25).sub(bodyPosition);
                if(rel.y()>.08 && rel.y()<1.85 && Math.abs(rel.dot(lateral))<.43 && Math.abs(rel.dot(bodyForward))<.25) p+=8;
            }
        }
        for (int j = 0; j < 4; j++) {
            if (j == i || shapes[j] == null) continue;
            double gap = gap(a, shapes[j]);
            if (gap < CLEARANCE) p += 1 + (CLEARANCE - gap) * 6;
        }
        for (int k = 1; k < a.length - 1; k++) {
            if (world.ray(a[k], a[k + 1]) != null && k < a.length - 2) p += 0.8;
        }
        return p;
    }

    /** Iki kol arasindaki en kucuk mesafe (kapsul-kapsul). Sirttaki ilk parcalar haric. */
    public static double gap(V[] a, V[] b) {
        double min = 99;
        for (int i = 2; i < a.length - 1; i++) {
            for (int j = 2; j < b.length - 1; j++) {
                min = Math.min(min, segmentDistance(a[i], a[i + 1], b[j], b[j + 1]));
            }
        }
        return min;
    }

    private static double segmentDistance(V p, V q, V r, V s) {
        V d1 = q.sub(p), d2 = s.sub(r), w = p.sub(r);
        double a = d1.dot(d1), e = d2.dot(d2), f = d2.dot(w), c = d1.dot(w), b = d1.dot(d2);
        double den = a * e - b * b;
        double t = den > 1e-9 ? clamp((b * f - c * e) / den) : 0;
        double u = e > 1e-9 ? clamp((b * t + f) / e) : 0;
        t = a > 1e-9 ? clamp((b * u - c) / a) : 0;
        return p.add(d1.mul(t)).dist(r.add(d2.mul(u)));
    }

    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }

    // ---------------------------------------------------------------- sekil

    /** Boy, mesafeye gore sinirli: kucuk bir kavis payi, halka yapacak fazlalik yok. */
    private V[] shape(V root, int i, V tip, V tipNormal, int v) {
        double s = side(i), dist = root.dist(tip);
        double target = Math.min(10.0, Math.max(Math.max(dist * 1.12, dist + 0.5), 2.8));
        double[] b = BULGE[v];
        V vertical = ceiling ? heading.mul(upper(i) ? 1 : -1) : V.UP.mul(upper(i) ? 1 : -1);
        V out = bodyForward.mul(-1.35).add(bodyForward.cross(V.UP).norm().mul(s*b[0])).add(vertical.mul(b[1])).norm();
        V in = tipNormal.add(right.mul(s * 0.35)).norm();
        double lo = 0, hi = target;
        V[] curve = null;
        for (int it = 0; it < 10; it++) {
            double k = (lo + hi) / 2;
            curve = bezier(root, root.add(out.mul(k)), tip.add(in.mul(k * 0.7)), tip);
            if (length(curve) < target) lo = k; else hi = k;
        }
        return resample(curve, Tentacle.N);
    }

    private static V[] bezier(V a, V b, V c, V d) {
        V[] p = new V[33];
        for (int i = 0; i <= 32; i++) {
            double t = i / 32.0, u = 1 - t;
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
