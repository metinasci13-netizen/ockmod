package com.ockarms.core;

/** Tek dokunac: rehber egri + yay/sonumleme + uzunluk kisiti. Saniyede 20 kez guncellenir. */
public final class Tentacle {
    public static final int N = 32;
    public final V[] pos = new V[N];
    public final V[] prev = new V[N];
    private final V[] vel = new V[N];
    public V tip = V.ZERO, tipVel = V.ZERO, facing = V.UP, prevFacing = V.UP;
    /** 0 = kiskac kapali, 1 = tam acik */
    public double open = 0.4, prevOpen = 0.4;
    private boolean ready;

    public void reset(V root, V target) {
        for (int i = 0; i < N; i++) {
            pos[i] = prev[i] = root.lerp(target, i / (N - 1.0));
            vel[i] = V.ZERO;
        }
        tip = target;
        tipVel = V.ZERO;
        ready = true;
    }

    /**
     * @param out    kokten cikis yonu
     * @param bend   ucun yaklasma yonu (yuzey normali gibi)
     * @param snap   0..1: ucun hedefe ne kadar sert gittigi (1 = hedefe kilitli)
     * @param carry  oyuncunun bu tikteki yer degistirmesi
     */
    public void update(V root, V out, V target, V bend, double snap, double wantOpen, V carry, Terrain world) {
        if (!ready || root.dist(pos[0]) > 12) reset(root, target);
        for (int i = 0; i < N; i++) {
            prev[i] = pos[i];
            // Hizli harekette dokunac geride kopmasin; planti uca yakin noktalar dunyada kalsin
            double w = 1.0 - (snap >= 1 ? (double) i / (N - 1) : 0.15 * i / (N - 1));
            pos[i] = pos[i].add(carry.mul(w));
        }
        prevOpen = open;
        prevFacing = facing;
        if (snap >= 1) {
            tipVel = V.ZERO;
            tip = target;
        } else {
            tip = tip.add(carry.mul(0.85));
            tipVel = tipVel.mul(0.48).add(target.sub(tip).mul(0.10 + 0.40 * snap));
            tip = tip.add(tipVel);
        }
        double reach = root.dist(tip);
        V c1 = root.add(out.mul(0.9 + reach * 0.42));
        V c2 = tip.add(bend.mul(0.7 + reach * 0.36));
        V[] guide = new V[N];
        double length = 0;
        for (int i = 0; i < N; i++) {
            double t = i / (N - 1.0), u = 1 - t;
            guide[i] = root.mul(u * u * u).add(c1.mul(3 * u * u * t)).add(c2.mul(3 * u * t * t)).add(tip.mul(t * t * t));
            if (i > 0) length += guide[i].dist(guide[i - 1]);
        }
        for (int i = 1; i < N - 1; i++) {
            double t = i / (N - 1.0);
            // Ortasi gevsek (dalga gecikmesi), uclar sert
            double k = 0.18 + 0.30 * Math.abs(2 * t - 1);
            vel[i] = vel[i].mul(0.50).add(guide[i].sub(pos[i]).mul(k));
            pos[i] = pos[i].add(vel[i]);
        }
        double seg = length / (N - 1);
        for (int it = 0; it < 12; it++) {
            pos[0] = root;
            pos[N - 1] = tip;
            for (int i = 0; i < N - 1; i++) {
                V d = pos[i + 1].sub(pos[i]);
                double l = d.len();
                if (l < 1e-6) continue;
                V fix = d.mul((l - seg) / l);
                boolean a = i == 0, b = i + 1 == N - 1;
                if (!a) pos[i] = pos[i].add(fix.mul(b ? 1.0 : 0.5));
                if (!b) pos[i + 1] = pos[i + 1].sub(fix.mul(a ? 1.0 : 0.5));
            }
        }
        // Bloklarin icinden gecme: yuzeye carpan noktayi disari it
        for (int i = 1; i < N - 1; i++) {
            Terrain.Hit h = world.ray(pos[i - 1], pos[i]);
            if (h != null) {
                pos[i] = h.pos().add(h.normal().mul(0.11));
                vel[i] = vel[i].sub(h.normal().mul(Math.min(0, vel[i].dot(h.normal()))));
            }
        }
        pos[0] = root;
        pos[N - 1] = tip;
        facing = facing.lerp(tip.sub(pos[N - 4]).norm(), 0.5).norm();
        open += (wantOpen - open) * 0.24;
    }
}
