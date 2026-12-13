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
    public double blade, prevBlade;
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
        // Resolve swept movement and segment clearance, including the claw endpoint.
        for (int pass=0;pass<3;pass++) {
            for (int i=1;i<N;i++) {
                if (pass==0) {
                    Terrain.Hit swept=world.ray(prev[i],pos[i]);
                    if (swept!=null) pos[i]=swept.pos().add(swept.normal().mul(i==N-1?.22:.19));
                }
                Terrain.Hit h=world.ray(pos[i-1],pos[i]);
                if (h!=null) {
                    V safe=h.pos().add(h.normal().mul(i==N-1?.22:.19));
                    pos[i]=safe;
                    vel[i]=V.ZERO;
                }
                if (i<N-1) {
                    V[] offsets={new V(.15,0,0),new V(-.15,0,0),new V(0,.15,0),new V(0,-.15,0),new V(0,0,.15),new V(0,0,-.15)};
                    for (V offset:offsets) {
                        Terrain.Hit edge=world.ray(pos[i],pos[i].add(offset));
                        if(edge!=null) pos[i]=edge.pos().add(edge.normal().mul(.19));
                    }
                }
            }
        }
        pos[0]=root;
        tip=pos[N-1];
        facing = facing.lerp(tip.sub(pos[N - 4]).norm(), 0.5).norm();
        open += (wantOpen - open) * 0.24;
    }
    /** ClimbController'in hesapladigi sekle yumusakca gecer; uclar tam yerinde kalir. */
    public void follow(V[] shape, V faceDirection, double wantOpen) {
        if (!ready || shape[0].dist(pos[0]) > 12) reset(shape[0], shape[N - 1]);
        V moved = shape[0].sub(pos[0]);
        for (int i = 0; i < N; i++) prev[i] = pos[i];
        prevOpen = open;
        prevFacing = facing;
        for (int i = 0; i < N; i++) {
            pos[i] = i == 0 || i == N - 1 ? shape[i] : pos[i].add(moved).lerp(shape[i], 0.6);
            vel[i] = V.ZERO;
        }
        tip = pos[N - 1];
        tipVel = V.ZERO;
        facing = facing.lerp(faceDirection, 0.45).norm();
        open += (wantOpen - open) * 0.35;
    }

    /** Single persistent climbing chain; endpoints are constrained throughout relaxation. */
    public void updateClimbing(V root,V target,V normal,double wantOpen,Terrain world) {
        if(root.dist(target)>Rig.REACH) target=root.add(target.sub(root).norm().mul(Rig.REACH));
        if(!ready || root.dist(pos[0])>12) reset(root,target);
        V oldRoot=pos[0], oldTip=pos[N-1];
        for(int i=0;i<N;i++) prev[i]=pos[i];
        prevOpen=open;prevFacing=facing;
        V delta=target.sub(root);
        double distance=delta.len();
        V direction=delta.norm();
        V bend=normal.sub(direction.mul(normal.dot(direction)));
        double amplitude=Math.min(.85,distance*.19);
        pos[0]=root;pos[N-1]=target;
        for(int i=1;i<N-1;i++) {
            double u=i/(N-1.0);
            V transported=prev[i].add(root.sub(oldRoot).mul(1-u)).add(target.sub(oldTip).mul(u));
            V goal=root.lerp(target,u).add(bend.mul(amplitude*Math.sin(Math.PI*u)));
            V next=transported.lerp(goal,.30);
            Terrain.Hit hit=world.ray(prev[i],next);
            pos[i]=hit==null?next:hit.pos().add(hit.normal().mul(.22));
        }
        for(int pass=0;pass<6;pass++) {
            for(int k=1;k<N-1;k++) {
                int i=pass%2==0?k:N-1-k;
                V next=pos[i].lerp(pos[i-1].lerp(pos[i+1],.5),.28);
                if(world.ray(pos[i],next)==null && world.ray(pos[i-1],next)==null && world.ray(next,pos[i+1])==null) pos[i]=next;
                Terrain.Hit h=world.ray(pos[i-1],pos[i]);
                if(h!=null) pos[i]=h.pos().add(h.normal().mul(.22));
                h=world.ray(pos[i+1],pos[i]);
                if(h!=null) pos[i]=h.pos().add(h.normal().mul(.22));
            }
        }
        tip=target;tipVel=V.ZERO;
        facing=facing.lerp(normal.mul(-1),.35).norm();
        open+=(wantOpen-open)*.24;
    }

    /** A planted wrist stays in world space; relax the loaded chain toward its anchor. */
    public void plantedGrip(V contact,V normal,Terrain world) {
        V anchor=contact.add(normal.mul(.48));
        if(pos[0].dist(anchor)>Rig.REACH || world.ray(pos[N-2],anchor)!=null) return;
        pos[N-1]=tip=anchor;tipVel=V.ZERO;
        for(int pass=0;pass<2;pass++) {
            for(int i=1;i<N-1;i++) {
                double u=i/(N-1.0);
                V straight=pos[0].lerp(anchor,u);
                V candidate=pos[i].lerp(straight,.045*Math.sin(Math.PI*u));
                if(world.ray(pos[i],candidate)==null && world.ray(pos[i-1],candidate)==null
                    && world.ray(candidate,pos[i+1])==null && clearSkin(world,pos[i-1],candidate)
                    && clearSkin(world,candidate,pos[i+1])) pos[i]=candidate;
            }
        }
        facing=facing.lerp(normal.mul(-1),.28).norm();
    }

    /** Relax sharp collision-induced bends without moving either attachment. */
    public void smoothBends(Terrain world) {
        for (int pass = 0; pass < 8; pass++) {
            for (int i = 1; i < N - 1; i++) {
                V a = pos[i].sub(pos[i-1]), b = pos[i+1].sub(pos[i]);
                if (a.len() > 0.001 && b.len() > 0.001 && a.norm().dot(b.norm()) > 0.96) continue;
                V mid = pos[i-1].lerp(pos[i+1], 0.5);
                V candidate = pos[i].lerp(mid, 0.48);
                if (world.ray(pos[i], candidate) == null
                    && world.ray(pos[i-1], candidate) == null
                    && world.ray(candidate, pos[i+1]) == null
                    && clearSkin(world, pos[i-1], candidate) && clearSkin(world, candidate, pos[i+1])) pos[i] = candidate;
            }
        }
        facing = facing.lerp(tip.sub(pos[N-4]).norm(), 0.25).norm();
    }

    private boolean clearSkin(Terrain world,V a,V b) {
        V[] offsets={new V(.14,0,0),new V(-.14,0,0),new V(0,.14,0),new V(0,-.14,0),new V(0,0,.14),new V(0,0,-.14)};
        for(V offset:offsets) if(world.ray(a.add(offset),b.add(offset))!=null) return false;
        return true;
    }

    /** Small endpoint-preserving travelling flex, only during locomotion. */
    public void expressiveCurl(V direction, V side, double phase, double strength, Terrain world) {
        V tangent=tip.sub(pos[0]).norm();
        V curl=direction.sub(tangent.mul(direction.dot(tangent)));
        if(curl.len()<.05) curl=side;
        curl=curl.norm();
        V lateral=tangent.cross(curl).norm();
        double slack=Math.max(.15,1-pos[0].dist(tip)/Rig.REACH);
        for(int i=1;i<N-1;i++) {
            double u=i/(N-1.0);
            double envelope=Math.sin(Math.PI*u);
            double wave=Math.sin(phase+(1-u)*4.5);
            V delta=curl.mul(strength*slack*envelope*(.55+.45*wave))
                .add(lateral.mul(strength*slack*envelope*.42*Math.cos(phase+(1-u)*4.5)));
            V candidate=pos[i].add(delta);
            if(world.ray(pos[i],candidate)==null && world.ray(pos[i-1],candidate)==null
                && world.ray(candidate,pos[i+1])==null && clearSkin(world,pos[i-1],candidate)
                && clearSkin(world,candidate,pos[i+1])) pos[i]=candidate;
        }
        smoothBends(world);
    }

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
