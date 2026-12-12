package com.ockarms.core;

import com.ockarms.smartarm.FabrikSolver;

/** Tek dokunac: rehber egri + yay/sonumleme + uzunluk kisiti. Saniyede 20 kez guncellenir. */
public final class Tentacle {
    public static final int N = 13;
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
        if (root.dist(target) > Rig.REACH) target = root.add(target.sub(root).norm().mul(Rig.REACH));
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
        if (root.dist(tip) > Rig.REACH) {
            tip = root.add(tip.sub(root).norm().mul(Rig.REACH));
            tipVel = V.ZERO;
        }
        V[] solved = FabrikSolver.solve(root, tip, out, bend);
        for (int i = 0; i < N; i++) {
            vel[i] = solved[i].sub(pos[i]);
            pos[i] = solved[i];
        }
        tip = pos[N - 1];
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
    /** Relax sharp collision-induced bends without moving either attachment. */
    public void smoothBends(Terrain world) {
        for (int pass = 0; pass < 5; pass++) {
            for (int i = 1; i < N - 1; i++) {
                V a = pos[i].sub(pos[i-1]), b = pos[i+1].sub(pos[i]);
                if (a.len() > 0.001 && b.len() > 0.001 && a.norm().dot(b.norm()) > 0.88) continue;
                V mid = pos[i-1].lerp(pos[i+1], 0.5);
                V candidate = pos[i].lerp(mid, 0.55);
                if (world.ray(pos[i], candidate) == null
                    && world.ray(pos[i-1], candidate) == null
                    && world.ray(candidate, pos[i+1]) == null) pos[i] = candidate;
            }
        }
        facing = facing.lerp(tip.sub(pos[N-4]).norm(), 0.25).norm();
    }

    /** Small endpoint-preserving travelling flex, only during locomotion. */
    public void flexWalk(V side, double phase, double swing, boolean climbing, Terrain world) {
        double slack = Math.max(0, 1 - pos[0].dist(tip) / Rig.REACH);
        for (int i = 1; i < N - 1; i++) {
            double u = i / (N - 1.0);
            double envelope = Math.sin(Math.PI * u);
            double amplitude = slack * envelope * (0.12 + 0.28 * swing);
            if (climbing) amplitude *= 0.45;
            V candidate = pos[i].add(side.mul(amplitude * (0.65 + 0.35 * Math.sin(phase - u * 7))))
                .add(V.UP.mul(amplitude * 0.5 * Math.sin(phase - u * 7)));
            if (world.ray(pos[i], candidate) == null && world.ray(pos[i-1], candidate) == null
                    && world.ray(candidate, pos[i+1]) == null) pos[i] = candidate;
        }
        facing = facing.lerp(tip.sub(pos[N-4]).norm(), 0.25).norm();
    }
}
