package com.ockarms.core;

/** Dort dokunacin beyni: adim atma, tirmanma, bos durus, kavrama, saldiri. */
public final class Rig {
    public static final double REACH = 10.0;
    public static final int STRIKE_TICKS = 18, THROW_TICKS = 12;

    public static final class In {
        public V pos = V.ZERO, vel = V.ZERO, forward = new V(0, 0, 1), look = new V(0, 0, 1);
        public boolean walk, deployed;
        public int clawMask, manualMask, bladeMask, holdMask, attackMask;
        public V viewEye, reactionTarget;
        public int reaction, parryAge, parryStyle;
        public boolean reactionThreat;
        /** B tusu: ust sag dokunacin elle yonlendirildigi nokta */
        public V point;
        public V zip, hold, strike;
        public boolean emptyGrab;
        public int grabAge = -1, releaseAge = -1;
        public V releaseTarget;
        public double releaseRadius;
        public int leapAge = -1;
        public double holdRadius = 0.5;
        public V holdSide,hold2; public int holdMask2; public double holdRadius2,holdHeight2;
        public double holdHeight = 1;
        public int strikeAge = -1, strikeArm = 0, strikeMode, throwAge = -1;
    }

    private static final class Foot {
        boolean planted, stepping;
        V at = V.ZERO, from = V.ZERO, to = V.ZERO, normal = V.UP, toNormal = V.UP;
        int t, dur;
    }

    public final Tentacle[] arms = {new Tentacle(), new Tentacle(), new Tentacle(), new Tentacle()};
    private final Foot[] feet = {new Foot(), new Foot(), new Foot(), new Foot()};
    private V last;
    private int age;
    private final java.util.Random idleRandom = new java.util.Random();
    private boolean wasDeployed; private int wakeAge=-1, talkAge=-1, talkWait=100; private int stretchAge=-1, stretchWait=260;
    private int idleWait=70, idleAge, idleDuration, idleArm=-1, idleKind;
    private V lastLook;
    private final java.util.ArrayDeque<Integer> cinematicQueue=new java.util.ArrayDeque<>();
    private int idleCount;
    private int reactionKind,reactionAge,reactionCooldown;
    private V reactionFocus;
    private double reactionWeight;
    private boolean reactionArmed;
    private int idlePartner=-1;
    private double idleStyle;
    private final java.util.ArrayDeque<Integer> idleHistory=new java.util.ArrayDeque<>();
    /** Bu tikte yere/duvara oturan dokunac sayisi (ses ve parcacik icin). */
    public int impacts;
    public int voiceArm=-1, voiceMood;
    private int voiceCooldown, previousReaction;
    private boolean previousArmed;
    public final V[] impactAt = new V[4];
    public boolean climbing, wallContact, ceilingContact;
    public double ceilingY;
    private V roofTarget;
    private int roofTicks;
    private V gaitVelocity=V.ZERO;
    private V gaitForward;
    public V roofPull;
    private final ClimbController climber = new ClimbController();
    /** true: duz duvarda, yeni tirmanma sistemi calisiyor */
    public boolean wallClimb;
    public double climbPace() { return climber.pace; }
    private int roofCooldown;
    /** 0 = sirtta katli, 1 = tam acik */
    public double extend;

    public int planted() {
        int n = 0;
        for (Foot f : feet) if (f.planted || f.stepping) n++;
        return n;
    }

    public int supported(V pos, V forward, Terrain world) {
        int count=0;
        for(int i=0;i<4;i++) {
            Foot f=feet[i];
            if(f.planted && root(pos,forward,i).dist(f.at)<=REACH
                && world.ray(f.at.add(f.normal.mul(.3)),f.at.sub(f.normal.mul(.3)))!=null) count++;
        }
        return count;
    }

    public static V root(V pos, V forward, int i) {
        V right = forward.cross(V.UP).norm();
        double side = (i % 2 == 0) ? -1 : 1;
        return pos.add(new V(0, i < 2 ? 1.28 : 0.98, 0)).sub(forward.mul(0.28)).add(right.mul(0.17 * side));
    }

    public void tick(In in, Terrain world) {
        age++;
        impacts = 0;
        voiceArm=-1;
        if(voiceCooldown>0) voiceCooldown--;
        V carry = last == null || in.pos.dist(last) > 8 ? V.ZERO : in.pos.sub(last);
        last = in.pos;
        V fwd = in.forward.norm(), right = fwd.cross(V.UP).norm();
        V chest = in.pos.add(new V(0, 1.1, 0));
        extend = Math.max(0, Math.min(1, extend + (in.deployed ? 0.06 : -0.08)));
        double ease = extend * extend * (3 - 2 * extend);
        if(in.deployed&&!wasDeployed){wakeAge=0;talkWait=100;talkAge=-1;}
        wasDeployed=in.deployed;
        boolean calm=in.deployed&&!in.walk&&in.hold==null&&in.hold2==null&&in.strike==null&&in.zip==null&&in.point==null&&in.vel.len()<.06&&reactionKind==0;
        if(!calm){wakeAge=-1;talkAge=-1;}else if(wakeAge>=0){if(++wakeAge>120)wakeAge=-1;}else if(talkAge>=0){if(++talkAge>110){talkAge=-1;talkWait=180+idleRandom.nextInt(160);}}else if(--talkWait<=0)talkAge=0;
        if(!calm || wakeAge>=0 || talkAge>=0)stretchAge=-1;
        else if(stretchAge>=0){if(++stretchAge>100){stretchAge=-1;stretchWait=300+idleRandom.nextInt(200);}}
        else if(--stretchWait<=0)stretchAge=0;
        boolean ground = world.ray(chest, chest.add(new V(0, -14, 0))) != null;
        boolean wall = world.ray(chest, chest.add(fwd.mul(1.6))) != null;
        wallContact = wall;
        for (Foot foot : feet) if (foot.planted && Math.abs(foot.normal.y()) < 0.5 && foot.at.dist(chest) < REACH - 0.5) wallContact = true;
        Terrain.Hit overhead=world.ray(chest,chest.add(V.UP.mul(4.5)));
        boolean ceiling=overhead!=null && overhead.normal().y()<-.7;
        ceilingContact=false; ceilingY=0;
        if(ceiling) {int grips=0; for(Foot foot:feet) if(foot.planted && foot.normal.y()<-.7 && foot.at.dist(chest)<REACH-1) grips++;
            ceilingContact=grips>=2; ceilingY=overhead.pos().y();}
        if(in.walk && !wallContact && !ground) for(V dir:new V[]{right,right.mul(-1),fwd.mul(-1)}) {
            Terrain.Hit sideWall=world.ray(chest,chest.add(dir.mul(2.4)));
            if(sideWall!=null && Math.abs(sideWall.normal().y())<.5) {wallContact=true;break;}
        }
        climbing = in.walk && (wallContact || ceiling || !ground);
        double speed = in.vel.len();
        gaitVelocity=gaitVelocity.lerp(new V(in.vel.x(),0,in.vel.z()),.32);
        roofPull=null;
        if(roofCooldown>0) roofCooldown--;
        if(gaitForward==null || !in.walk) gaitForward=fwd;
        else { V next=gaitForward.lerp(fwd,.18); gaitForward=next.len()>.05?next.norm():fwd; }
        if(!in.walk || !in.deployed || in.zip!=null || in.leapAge>=0) {roofTarget=null;roofTicks=0;}
        else {
            if(roofTicks>0 && (--roofTicks==0 || roofTarget.dist(chest)>REACH-1 || in.pos.y()>roofTarget.y()+1.5)) {roofTarget=null;roofTicks=0;}
            if(roofTarget==null && roofCooldown==0 && climbing && wallContact && (in.vel.y()>.08 || in.vel.dot(fwd)>.08)) {
                for(double h:new double[]{1.5,2.5,3.5,4.5}) {
                    V high=chest.add(V.UP.mul(h));
                    V across=high.add(fwd.mul(2.8));
                    if(world.ray(chest,high)!=null || world.ray(high,across)!=null) continue;
                    Terrain.Hit top=world.ray(across,across.sub(V.UP.mul(h+1)));
                    if(top!=null && top.normal().y()>.7 && top.pos().y()>in.pos.y()+.25 && top.pos().y()<chest.y()+3.8) {
                        roofTarget=top.pos();roofTicks=36;break;
                    }
                }
            }
            if(roofTarget!=null) {
                climbing=true;
                int grips=0;
                for(int j=0;j<2;j++) if(feet[j].planted && feet[j].normal.y()>.7 && feet[j].at.dist(roofTarget)<2) grips++;
                if(grips==2) roofPull=roofTarget;
                if(in.pos.y()>roofTarget.y()+.8 && in.pos.sub(roofTarget).dot(fwd)>-.5) {roofTarget=null;roofPull=null;roofTicks=0;roofCooldown=30;}
            }
        }
        boolean reactionAllowed=in.deployed && in.hold==null && in.strike==null && in.zip==null && in.point==null && in.releaseAge<0 && in.throwAge<0;
        if(!reactionAllowed) { reactionKind=0; reactionAge=0; reactionWeight=0; reactionArmed=false; }
        else if(in.reaction!=0) {
            if(reactionKind!=in.reaction) { reactionKind=in.reaction; reactionAge=0; }
            reactionAge=Math.min(1000000,reactionAge+1);
            reactionWeight=Math.min(1,reactionWeight+.075);
            reactionArmed=in.reactionThreat;
            if(in.reactionTarget!=null) reactionFocus=reactionFocus==null?in.reactionTarget:reactionFocus.lerp(in.reactionTarget,.22);
        } else {
            reactionWeight=Math.max(0,reactionWeight-.065);
            reactionArmed=false;
            if(reactionWeight==0) { reactionKind=0; reactionAge=0; reactionFocus=null; }
        }
        if(reactionAllowed && extend>.95 && !(in.walk && climbing) && voiceCooldown==0) {
            if(reactionArmed && !previousArmed) { voiceArm=1; voiceMood=2; voiceCooldown=35; }
            else if(reactionKind!=0 && reactionKind!=previousReaction) {
                voiceArm=reactionKind==2?(in.walk?0:2):reactionKind==4?(in.walk?0:3):0;
                voiceMood=reactionKind==2?1:reactionKind==6?2:3; voiceCooldown=40;
            }
        }
        previousReaction=reactionKind; previousArmed=reactionArmed;
        boolean quiet = reactionKind==0 && in.deployed && extend>.95 && !in.walk && speed<.045 && in.hold==null && in.strike==null && in.zip==null && in.point==null && in.throwAge<0 && in.releaseAge<0 && (lastLook==null || lastLook.dot(in.look.norm())>.985);
        lastLook=in.look.norm();
        if(!quiet) { idleArm=-1; idlePartner=-1; idleWait=100; }
        else if(idleArm>=0) {
            if(++idleAge>=idleDuration || (in.bladeMask&((1<<idleArm)|(idlePartner>=0?1<<idlePartner:0)))!=0) {
                idleArm=-1; idlePartner=-1; idleWait=100+idleRandom.nextInt(140);
            }
        } else if(--idleWait<=0) {
            idleArm=idleRandom.nextInt(4);
            if(++idleCount%3!=0) {
                if(cinematicQueue.isEmpty()) {
                    java.util.ArrayList<Integer> order=new java.util.ArrayList<>();
                    for(int k=20;k<33;k++) order.add(k);
                    java.util.Collections.shuffle(order,idleRandom);
                    cinematicQueue.addAll(order);
                }
                idleKind=cinematicQueue.removeFirst();
            } else {
                do { idleKind=idleRandom.nextInt(20); } while(idleHistory.contains(idleKind));
            }
            idleHistory.addLast(idleKind); if(idleHistory.size()>5) idleHistory.removeFirst();
            idlePartner=idleKind>=7?(idleArm^(1+idleRandom.nextInt(3))):-1;
            idleStyle=.75+idleRandom.nextDouble()*.5;
            idleAge=0; idleDuration=idleKind>=20?160+idleRandom.nextInt(65):75+idleRandom.nextInt(65);
            if((in.bladeMask&((1<<idleArm)|(idlePartner>=0?1<<idlePartner:0)))!=0) { idleArm=-1; idlePartner=-1; idleWait=40; }
        }

        wallClimb = false;
        if (in.walk && climbing && extend > 0.6 && in.zip == null && in.leapAge < 0) {
            boolean[] free = new boolean[4];
            V[] tips = new V[4];
            for (int i = 0; i < 4; i++) {
                boolean busy = in.strike != null && in.strikeAge >= 0 && in.strikeAge < STRIKE_TICKS && (in.attackMask & (1 << i)) != 0;
                if (((in.holdMask & (1 << i)) != 0 && (in.hold != null || in.releaseAge >= 0)) || (in.hold2!=null && (in.holdMask2&(1<<i))!=0)) busy = true;
                free[i] = !busy;
                tips[i] = arms[i].tip.len() > 0 ? arms[i].tip : in.pos;
            }
            wallClimb = climber.update(in.pos, fwd, in.vel, free, tips, roofTarget, world);
        } else climber.reset();

        for (int i = 0; i < 4; i++) {
            Tentacle arm = arms[i];
            Foot f = feet[i];
            double side = (i % 2 == 0) ? -1 : 1;
            boolean upper = i < 2;
            V root = root(in.pos, fwd, i);
            V out = right.mul(side * 0.8).add(V.UP.mul(upper ? 0.7 : -0.15)).sub(fwd.mul(0.6)).norm();

            boolean striking = in.strike != null && in.strikeAge >= 0 && in.strikeAge < STRIKE_TICKS && (in.attackMask&(1<<i))!=0;
            boolean secondHold=in.hold2!=null&&(in.holdMask2&(1<<i))!=0;
            boolean holding = secondHold || in.hold != null && (in.holdMask&(1<<i))!=0;
            boolean zipping = in.zip != null && upper;
            boolean airborneLeap = in.leapAge >= 8 && in.leapAge < 21;
            boolean releasing = (in.holdMask&(1<<i))!=0 && in.releaseTarget != null && in.releaseAge >= 0 && in.releaseAge < 9 && in.throwAge < 0;
            arm.prevBlade=arm.blade;
            boolean bladeAllowed=in.deployed && !holding && !zipping && !(in.walk && (!upper || climbing));
            arm.blade+=((bladeAllowed && ((in.bladeMask&(1<<i))!=0 || reactionArmed && reactionWeight>.35 && !striking)?1:0)-arm.blade)*.4;
            boolean walker = !releasing && !airborneLeap && in.walk && (!upper || climbing) && extend > 0.6 && !striking && !holding && !zipping ;

            if (walker && wallClimb && climber.shapeOf(i) != null) {
                boolean moving = climber.stepping(i), planted = climber.planted(i);
                if (planted || moving) {
                    V at = climber.anchor(i), n = climber.anchorNormal(i);
                    if (f.stepping && planted) impactAt[impacts++] = at;
                    f.normal = f.toNormal = n;
                    f.at = f.to = at;
                }
                f.stepping = moving;
                f.planted = planted;
                V[] shape = climber.shapeOf(i);
                arm.follow(shape, shape[Tentacle.N - 1].sub(shape[Tentacle.N - 3]).norm(), planted ? 0.2 : 0.9);
                continue;
            }
            if (walker) {
                walk(i, f, in, world, chest, root, fwd, right, speed);
                if (f.planted || f.stepping) {
                    V n = f.stepping ? f.normal.lerp(f.toNormal, (double) f.t / f.dur).norm() : f.normal;
                    V walkingOut = climbing ? right.mul(side * 0.9).add(V.UP.mul(upper ? 0.95 : -0.65)).sub(fwd.mul(0.25)).norm() : right.mul(side).add(V.UP.mul(0.45)).add(fwd.mul(0.15)).norm();
                    double phase=f.stepping?(double)f.t/f.dur:1;
                    double claw=f.stepping?.22+.78*Math.sin(Math.PI*phase):.22;
                    double clearance=f.stepping?.22+.26*Math.cos(Math.PI*phase)*Math.cos(Math.PI*phase):.48;
                    V wrist=f.at.add(n.mul(clearance));
                    if(climbing) arm.updateClimbing(root,wrist,n,claw,world);
                    else {
                    arm.update(root, walkingOut, wrist, n, 1, claw, carry, world);
                    if(f.planted) arm.plantedGrip(f.at,n,world);
                    arm.flexWalk(right.mul(side), (climbing && speed < 0.045 && !f.stepping ? 0 : age * 0.15) + i * 1.7, f.stepping ? Math.sin(Math.PI * f.t / f.dur) : 0, climbing, world);
                    }
                    continue;
                }
            } else {
                f.planted = f.stepping = false;
            }

            V target, bend = V.UP;
            V idleFacing=null; double idleBlend=0, bodyGesture=0;
            double snap = 0.25, open;
            if (striking && in.strikeMode==4) {
                double a=in.strikeAge;
                double angle=(i<2?-.65:2.05)*side + side*Math.max(0,Math.min(1,(a-5)/5))*.65;
                V radial=fwd.mul(Math.cos(angle)).add(right.mul(Math.sin(angle)));
                double reach=a<5?1.6+a*.22:a<10?2.7+(a-5)*.86:7-Math.min(5,(a-10)*.65);
                double lift=a<5?1.5+a*.65:a<10?4.75-(a-5)*.55:2.0-(a-10)*.15;
                target=root.add(radial.mul(reach)).add(V.UP.mul(lift));
                bend=V.UP.add(right.mul(side*.7)).sub(fwd.mul(.5)).norm();snap=.95;open=.9;
            } else if (striking) {
                int a = in.strikeAge - (in.strikeMode>=2?3:0);
                V dir = in.strike.sub(root).norm();
                if (a < 4) {            // geri cekil
                    target = root.sub(dir.mul(in.strikeMode>=2?2.4:1.2)).add(right.mul(side * (in.strikeMode==1?3.2:1.4))).add(V.UP.mul(in.strikeMode==3?3.5:0.8));
                    snap = 0.5; open = 1;
                } else if (a < 8) {     // ileri firla
                    target = in.strike.sub(dir.mul(arm.blade>.5?.65:.15)).add(right.mul(Integer.bitCount(in.attackMask)>1?side*.35:0));
                    snap = in.strikeMode==1?1:0.95; open = in.emptyGrab ? (a < 6 ? 1 : 0.1) : (a < 6 ? 1 : 0);
                } else {                // toparlan
                    target = root.add(dir.mul(2.0)).add(out.mul(1.0));
                    open = 0.3;
                }
                if(arm.blade>.5) open=.65;
                bend = dir.mul(-1);
            } else if (holding) {
                V grip=secondHold?in.hold2:in.hold; double radius=secondHold?in.holdRadius2:in.holdRadius, height=secondHold?in.holdHeight2:in.holdHeight;
                V toward = grip.sub(chest).norm();
                V axis = in.holdSide == null ? right : in.holdSide;
                if (axis.dot(right) < 0) axis = axis.mul(-1);
                boolean pair = radius > 0.55;
                V contact = pair ? axis.mul(side) : toward.mul(-1);
                target = grip.add(contact.mul(radius + 0.20));
                double gripOpen = Math.max(0.08, Math.min(0.85, radius * 0.65 + height * 0.07));
                bend = right.mul(side).add(V.UP.mul(0.3)).norm();
                snap = 0.8; open = gripOpen;
                if (in.grabAge >= 0 && in.grabAge < 3) {
                    target = root.add(out.mul(1.5)).sub(toward.mul(0.5)); snap = 0.85; open = 1;
                } else if (in.grabAge >= 3 && in.grabAge < 7) {
                    snap = 0.98; open = in.grabAge < 5 ? 1 : gripOpen;
                }
                if (in.throwAge >= 0 && in.throwAge < 5) {
                    target = root.sub(in.look.mul(1.8)).add(V.UP.mul(1.4)).add(right.mul(side));
                    snap = 0.55;
                }
            } else if (releasing) {
                V away = in.releaseTarget.sub(root).norm();
                target = in.releaseTarget.lerp(root.add(out.mul(2.2)), Math.min(1, in.releaseAge / 8.0)).sub(away.mul(0.35));
                bend = away.mul(-1); snap = 0.8; open = in.releaseAge < 5 ? 1 : 0.35;
            } else if (in.throwAge >= 5 && in.throwAge < THROW_TICKS && upper) {
                target = root.add(in.look.mul(5)).add(right.mul(side * 0.5));
                bend = in.look.mul(-1);
                snap = 0.85; open = 1;
            } else if (in.point != null && i == 1) {
                target = in.point;
                bend = chest.sub(in.point).norm();
                snap = 0.5; open = 0.8;
            } else if (zipping) {
                target = in.zip.add(right.mul(side * 0.45));
                bend = chest.sub(in.zip).norm();
                snap = 0.9; open = in.zip.dist(root) > 2 ? 1 : 0.1;
            } else if (airborneLeap && !upper) {
                target = root.add(right.mul(side * 1.8)).add(V.UP.mul(-1.5)).sub(fwd.mul(1.0));
                bend = V.UP; snap = 0.65; open = 0.35;
            } else {
                // Bos durus: yilan gibi salinim, ust kollar omuzdan ileri bakar
                double p = age * 0.07 + i * 1.9;
                double wx = Math.sin(p*.35) * 0.045 + Math.sin(p*.7 + i) * 0.015;
                double wy = Math.cos(p * 0.8 + i) * 0.22;
                double wz = Math.sin(p * 0.22 + 2 * i) * 0.035;
                if (upper) {
                    V aim = in.look.norm();
                    target = root.add(right.mul(side * (2.0 + wx))).add(V.UP.mul((in.walk && !climbing ? 1.8 : 0.35) + wy)).add(aim.mul((in.walk && !climbing ? 1.2 : 2.3) + wz));
                    if (in.viewEye != null) {
                        V cameraRight = aim.cross(V.UP).norm();
                        V cameraUp = cameraRight.cross(aim).norm();
                        target = in.viewEye.add(aim.mul(3.0 + wz * 0.3)).add(cameraRight.mul(side * (1.65 + wx * 0.25))).add(cameraUp.mul(0.95 + wy * 0.25));
                    }
                    bend = in.look.mul(-1).add(V.UP.mul(0.4)).norm();
                } else {
                    target = root.add(right.mul(side * (2.1 + wx))).add(V.UP.mul(-0.7 + wy)).add(fwd.mul(0.6 + wz));
                    bend = right.mul(side).add(V.UP).norm();
                    if(!in.walk && in.viewEye!=null) {
                        V aim=in.look.norm(), cr=aim.cross(V.UP).norm(), cu=cr.cross(aim).norm();
                        target=in.viewEye.add(aim.mul(3)).add(cr.mul(side*(1.65+wx*.25))).sub(cu.mul(.95+wy*.25));
                        bend=aim.mul(-1);
                    }
                }
                // Hizlaninca arkaya suzulur
                if (in.viewEye == null || (!upper && in.walk)) target = target.sub(in.vel.mul(1.2));
                open = (in.manualMask&(1<<i))!=0 ? ((in.clawMask&(1<<i))!=0?1:0) : 0.3;
                if(arm.blade>.1) open=Math.max(open,.65);
                if(quiet && idleArm>=0 && (in.bladeMask&(1<<i))==0 && (idleArm==i || idlePartner==i || idleKind>=19)) {
                    double t=(double)idleAge/idleDuration;
                    idleBlend=Math.pow(Math.sin(Math.PI*t),2);
                    V aim=in.look.norm(), cr=aim.cross(V.UP).norm(), cu=cr.cross(aim).norm();
                    V eye=in.viewEye!=null?in.viewEye:in.pos.add(V.UP.mul(1.62));
                    double wave=Math.sin(t*Math.PI*2), pulse=Math.sin(t*Math.PI*6);
                    boolean partner=i==idlePartner;
                    V curious=target;
                    double gesture=.3;
                    switch(idleKind) {
                        case 0 -> { curious=eye.add(aim.mul(2.6)).add(cr.mul(side*.85)).add(cu.mul(upper?.55:-.65)); idleFacing=eye.sub(curious).norm(); }
                        case 1 -> { curious=target.add(cr.mul(side*.9*idleStyle)).add(cu.mul(.4*wave)); idleFacing=aim.add(cr.mul(side*.9*wave)).norm(); }
                        case 2 -> { curious=target.add(aim.mul(.5)); gesture=.5+.4*pulse; }
                        case 3 -> { curious=target.add(cr.mul(side*2*idleStyle)).add(aim.mul(1.4)).add(cu.mul(upper?.8:-.3)); idleFacing=cr.mul(side); }
                        case 4 -> { curious=root.add(cr.mul(side*1.1)).add(cu.mul(upper?1.1:-.4)).add(aim.mul(.8)); gesture=.08; }
                        case 5 -> { curious=target.add(cu.mul(.65*wave)).add(cr.mul(side*.35*pulse)); idleFacing=aim.add(cu.mul(wave)).norm(); }
                        case 6 -> { curious=eye.add(aim.mul(2.3)).add(cr.mul(side*1.05)).add(cu.mul((upper?.7:-.7)+.2*wave)); idleFacing=eye.sub(curious).add(cu.mul(.3*wave)).norm(); }
                        case 12,13,14,15,16,17,18 -> {
                            int otherIndex=partner?idleArm:idlePartner;
                            double os=otherIndex%2==0?-1:1;
                            double oy=otherIndex<2?.95:-.95;
                            V home=eye.add(aim.mul(3.1)).add(cr.mul(side*1.65)).add(cu.mul(upper?.95:-.95));
                            V otherHome=eye.add(aim.mul(3.1)).add(cr.mul(os*1.65)).add(cu.mul(oy));
                            V toward=otherHome.sub(home).norm();
                            double lead=idlePulse(t,.08,.42), response=idlePulse(t,.36,.76);
                            double phase=partner?response:lead;
                            double approach=idleKind==12?.85:idleKind==13?1.1:idleKind==14?.65:.45;
                            curious=home.add(toward.mul(phase*approach*idleStyle));
                            if(partner && (idleKind==12||idleKind==13)) curious=home.sub(toward.mul(response*.65)).add(aim.mul(response*.35));
                            if(idleKind==14) curious=home.add(toward.mul(phase*.65)).add(cu.mul(.4*phase));
                            if(idleKind==15) curious=home.add(aim.mul((partner?.2:-.65)*phase)).add(cr.mul(-side*.65*phase));
                            if(idleKind==16) curious=home.add(cu.mul((partner?-.6:.6)*phase)).add(toward.mul(.45*phase));
                            if(idleKind==17) curious=home.add(aim.mul(.9*phase)).add(cr.mul(side*.6*phase));
                            if(idleKind==18) curious=home.add(toward.mul(.5*phase)).add(cu.mul(.35*Math.sin(t*Math.PI*4)*phase));
                            idleFacing=otherHome.sub(curious).norm();
                            if(idleKind==15&&!partner) idleFacing=eye.sub(curious).norm();
                            gesture=.25+.65*phase*(.65+.35*pulse);
                            if(idleKind==13&&!partner) gesture=.15+.8*lead;
                        }
                        case 20,21,22,23,24,25,26,27,28,29,30,31,32 -> {
                            int role=(i-idleArm+4)%4;
                            double h=upper?1:-1;
                            V home=eye.add(aim.mul(3.2)).add(cr.mul(side*1.7)).add(cu.mul(h*.95));
                            double enter=idleRamp(t,.03+role*.045,.24+role*.045);
                            double exit=1-idleRamp(t,.78,.98);
                            idleBlend=enter*exit;
                            V speaker=eye.add(aim.mul(2.8)).add(cr.mul((idleArm%2==0?-1:1)*1.1)).add(cu.mul(idleArm<2?.85:-.85));
                            double talk=idlePulse(t,.28+role*.09,.48+role*.09);
                            if(idleKind==20) {
                                curious=eye.add(aim.mul(2.8+.35*role)).add(cr.mul(side*(1.05+.2*role))).add(cu.mul(h*(.8+.12*role)));
                                idleFacing=(t<.62 && role!=0?speaker:eye).sub(curious).norm();
                                gesture=.2+.75*talk*(.7+.3*pulse);
                                bodyGesture=.7*idleBlend;
                            } else if(idleKind==21) {
                                double lunge=idlePulse(t,.23,.48), recoil=idlePulse(t,.36,.65), mediate=idlePulse(t,.46,.77);
                                if(role==0) { curious=home.add(cr.mul(-side*.85*lunge)).add(cu.mul(.6*lunge)); gesture=.35+.6*lunge; }
                                else if(role==1) { curious=home.add(cr.mul(side*.75*recoil)).add(aim.mul(.7*recoil)); gesture=.2+.7*recoil; }
                                else if(role==2) { curious=home.add(cr.mul(-side*.55*mediate)).add(cu.mul(-h*.55*mediate)); gesture=.85*mediate; }
                                else curious=home.add(aim.mul(.35*recoil));
                                idleFacing=speaker.sub(curious).norm();
                                if(role==0) idleFacing=cr.mul(-side).add(cu.mul(-.2)).norm();
                                if(role==0 && (in.manualMask&(1<<i))==0) arm.blade=Math.max(arm.blade,lunge*.85);
                                bodyGesture=(role==0?lunge:role==1?recoil:mediate)*.9;
                            } else if(idleKind==22) {
                                double lean=idlePulse(t,.12,.83);
                                curious=role==0?eye.add(aim.mul(2.15)).add(cr.mul(side*.8)).add(cu.mul(h*.6+.25*wave)):home.add(aim.mul(-.45*lean));
                                idleFacing=(role==0?eye:speaker).sub(curious).norm();
                                gesture=role==0?.25+.6*talk:.12;
                                bodyGesture=role==0?lean:0;
                            } else if(idleKind==23) {
                                double stretch=idlePulse(t,.08+role*.1,.58+role*.1);
                                curious=home.add(cr.mul(side*2.1*stretch)).add(cu.mul(h*1.2*stretch)).sub(aim.mul(1.1*stretch));
                                idleFacing=cr.mul(side).add(cu.mul(h*.65)).norm();
                                gesture=.2+.75*stretch; bodyGesture=stretch;
                            } else if(idleKind==25) {
                                double jab=idlePulse(t,role==0?.18:.42,role==0?.43:.67);
                                double recoil=idlePulse(t,role==0?.44:.25,role==0?.72:.48);
                                curious=home.add(cr.mul(side*(.65*recoil-.8*jab))).add(aim.mul(.65*jab)).add(cu.mul(h*.45*recoil));
                                idleFacing=cr.mul(-side).add(cu.mul(-h*.35)).norm();
                                gesture=.15+.8*jab; bodyGesture=Math.max(jab,recoil);
                            } else if(idleKind==26) {
                                double local=Math.max(0,t-role*.09);
                                double motion=idlePulse(local,.12,.65);
                                double angle=local*Math.PI*4;
                                curious=home.add(cr.mul(side*.65*Math.cos(angle)*motion)).add(cu.mul(.7*Math.sin(angle)*motion)).add(aim.mul(.6*motion));
                                idleFacing=aim.add(cu.mul(Math.sin(angle)*motion)).add(cr.mul(side*Math.cos(angle)*motion)).norm();
                                gesture=.3+.5*motion; bodyGesture=motion;
                            } else if(idleKind==27) {
                                double inspect=idlePulse(t,.12,.83);
                                V inspectGround=eye.add(aim.mul(2.6)).add(cr.mul(side*1.5)).sub(V.UP.mul(1.25));
                                curious=role==0?home.lerp(inspectGround,inspect):home.add(cr.mul(side*.35*inspect));
                                idleFacing=role==0?V.UP.mul(-1).add(aim.mul(.2*wave)).norm():inspectGround.sub(curious).norm();
                                gesture=.2+.5*inspect; bodyGesture=role==0?inspect:.2*inspect;
                            } else if(idleKind==28) {
                                double shield=idleRamp(t,.12,.32)*(1-idleRamp(t,.7,.88));
                                curious=home.add(cr.mul(side*1.1*shield)).sub(aim.mul((upper?2.4:3.5)*shield)).add(cu.mul(h*.45*shield));
                                idleFacing=cr.mul(side).add(aim.mul(upper?.8:-.8)).norm();
                                gesture=.25+.65*shield; bodyGesture=shield;
                            } else if(idleKind==29) {
                                double defy=idlePulse(t,.2,.76);
                                curious=home.add(cr.mul(side*(role==0?1.5:-.35)*defy)).add(aim.mul((role==0?-1.8:.45)*defy)).add(cu.mul(h*.55*defy));
                                idleFacing=role==0?aim.mul(-1).add(cr.mul(side)).norm():speaker.sub(curious).norm();
                                gesture=role==0?.8:.2+.4*talk; bodyGesture=defy;
                            } else if(idleKind==30) {
                                double orbit=idlePulse(t,.1,.88), angle=t*Math.PI*4+role*.65;
                                curious=home.add(cr.mul(side*.85*Math.cos(angle)*orbit)).add(cu.mul(.85*Math.sin(angle)*orbit)).add(aim.mul(.55*Math.sin(angle)*orbit));
                                idleFacing=aim.add(cr.mul(-side*Math.sin(angle)*orbit)).add(cu.mul(Math.cos(angle)*orbit)).norm();
                                gesture=.4+.3*Math.sin(angle)*orbit; bodyGesture=orbit;
                            } else if(idleKind==31) {
                                double squeeze=idlePulse(t,.12+role*.04,.52+role*.04), stretch=idlePulse(t,.5,.88);
                                curious=home.sub(aim.mul(1.1*squeeze)).add(cr.mul(side*(1.25*stretch-.35*squeeze))).add(cu.mul(h*.6*stretch));
                                idleFacing=aim.add(cu.mul(-h*squeeze)).norm();
                                gesture=.3*(1-squeeze)+.65*stretch; bodyGesture=Math.max(squeeze,stretch);
                            } else if(idleKind==32) {
                                double whisper=idlePulse(t,.13,.85);
                                boolean conversing=i==idleArm||i==idlePartner;
                                int other=i==idleArm?idlePartner:idleArm;
                                V meeting=eye.add(aim.mul(2.7)).add(cr.mul(side*.8)).add(cu.mul(h*.65));
                                V otherMeeting=eye.add(aim.mul(2.7)).add(cr.mul((other%2==0?-1:1)*.8)).add(cu.mul(other<2?.65:-.65));
                                curious=conversing?home.lerp(meeting,whisper):home.add(cr.mul(side*.9*whisper)).sub(aim.mul(.8*whisper));
                                idleFacing=conversing?otherMeeting.sub(curious).norm():cr.mul(side).add(aim.mul(-.5)).norm();
                                gesture=conversing?.2+.6*talk:.15; bodyGesture=whisper*.8;
                            } else {
                                double alert=idlePulse(t,.08+role*.08,.65+role*.08);
                                curious=home.add(cr.mul(side*1.2*alert)).sub(aim.mul(2.1*alert)).add(cu.mul(h*.6*alert));
                                idleFacing=aim.mul(-1).add(cr.mul(side*.85)).add(cu.mul(h*.3)).norm();
                                gesture=.2+.7*alert; bodyGesture=alert;
                            }
                            out=out.add(cr.mul(side*bodyGesture*.8)).add(cu.mul(h*bodyGesture*.5)).norm();
                            bend=bend.add(cr.mul(side*bodyGesture)).norm();
                        }
                        case 19 -> {
                            double scan=idlePulse(t,.04+i*.13,.45+i*.13);
                            curious=target.add(cr.mul(side*.8*scan)).add(cu.mul((upper?.55:-.35)*scan)).add(aim.mul(.5*scan));
                            idleFacing=aim.add(cr.mul(side*1.4*scan)).add(cu.mul((upper?.7:-.7)*scan)).norm();
                            gesture=.25+.45*scan;
                        }
                        default -> {
                            double y=upper?.85:-.8;
                            double gap=idleKind==8?.9+.35*(partner?-wave:wave):idleKind==9?.7+.15*pulse:1.05;
                            double z=3.1+(idleKind==10?(partner?-.35:.35)*wave:0);
                            curious=eye.add(aim.mul(z)).add(cr.mul(side*gap)).add(cu.mul(y+(idleKind==11?.35*(partner?-wave:wave):0)));
                            int otherIndex=partner?idleArm:idlePartner;
                            V other=eye.add(aim.mul(z)).add(cr.mul((otherIndex%2==0?-1:1)*gap)).add(cu.mul(otherIndex<2?.85:-.8));
                            idleFacing=other.sub(curious).norm();
                            gesture=.3+.35*Math.max(0,Math.sin(t*Math.PI*8+(partner?Math.PI:0)));
                            if(idleKind==8) gesture=.65+.25*pulse;
                        }
                    }
                    if(world.ray(target,curious)==null && world.ray(root,curious)==null) target=target.lerp(curious,idleBlend);
                    if(idleFacing==null) idleFacing=aim.add(cr.mul(side*.35*wave)).norm();
                    if((in.manualMask&(1<<i))==0) open=.3+(Math.max(0,Math.min(1,gesture))-.3)*idleBlend;
                    snap=.30;
                }
            }
            if(reactionKind!=0 && reactionFocus!=null && !walker && !striking && !holding && !zipping && !releasing ) {
                double t=Math.min(1,reactionAge/100.0);
                double delay=(i==1?0:i==0?.06:i==2?.12:.18);
                double blend=idleRamp(t,delay,delay+.14)*reactionWeight;
                V focus=reactionFocus, toward=focus.sub(chest).norm();
                V eye=in.viewEye!=null?in.viewEye:in.pos.add(V.UP.mul(1.62));
                V pose=target;
                double gesture=.3;
                boolean active=true;
                switch(reactionKind) {
                    case 1,7 -> {
                        double reach=reactionKind==7?3.7:2.8;
                        pose=chest.add(toward.mul(reach)).add(right.mul(side*(upper?1.45:1.85))).add(V.UP.mul(upper?1.35:-.55));
                        gesture=.75+.15*Math.sin(reactionAge*.18+i);
                    }
                    case 13 -> {
                        pose=eye.add(fwd.mul(upper?1.7:.7)).add(right.mul(side*(upper?1.5:2.0))).add(V.UP.mul(upper?1.15:-.9));
                        gesture=.95;blend=Math.min(1,reactionAge*.18);
                    }
                    case 14 -> {
                        double stroke=Math.sin(reactionAge*.48+(i%2)*Math.PI);
                        pose=chest.add(right.mul(side*(2.8+1.1*stroke))).add(V.UP.mul((upper?1.4:-1.0)+stroke*2.0)).sub(fwd.mul(.7));
                        gesture=.65;blend=Math.min(1,reactionAge*.18);
                    }
                    case 9 -> {
                        V lateral=toward.cross(V.UP).norm();
                        double cycle=(reactionAge%52)/52.0;
                        double wind=idlePulse(cycle,0,.45), lunge=idlePulse(cycle,.45,.85);
                        pose=chest.add(toward.mul(upper?2.1-3.2*wind+2.3*lunge:1.2)).add(lateral.mul(side*(upper?2.2+wind:2.5))).add(V.UP.mul(upper?2.2+1.4*wind-.8*lunge:-.65));
                        gesture=upper?.35+.65*lunge:.8;
                        blend=Math.min(1,reactionAge*.22);
                    }
                    case 10 -> {
                        V lateral=toward.cross(V.UP).norm();
                        int chosen=in.parryStyle%2;
                        active=i==chosen;
                        double u=Math.min(1,in.parryAge/11.0), sweep=-1+2*idleRamp(u,0,.65);
                        pose=eye.add(toward.mul(1.8)).add(lateral.mul(sweep*(chosen==0?-1:1)*2.1)).add(V.UP.mul(in.parryStyle%3==0?sweep*1.5:.4));
                        gesture=.95;blend=1;
                    }
                    case 11,12 -> {
                        double recoil=reactionKind==12?Math.max(0,1-reactionAge/18.0):idlePulse(t,0,.35);
                        V lateral=toward.cross(V.UP).norm();
                        pose=chest.add(toward.mul(1.3-2.5*recoil)).add(lateral.mul(side*(1.7+recoil))).add(V.UP.mul(upper?1.6+recoil:-.5));
                        gesture=.25+.55*recoil;blend=Math.min(1,reactionAge*.25)*reactionWeight;
                    }
                    case 2 -> {
                        active=i==2 || (in.walk && i==0);
                        double u=Math.min(1,reactionAge/64.0);
                        double sweep=idleRamp(u,.22,.65);
                        V lateral=toward.cross(V.UP).norm();
                        double angle=(-.85+1.7*sweep)*side;
                        pose=focus.sub(toward.mul(1.05*Math.cos(angle))).add(lateral.mul(1.05*Math.sin(angle))).add(V.UP.mul(.45+.35*idlePulse(u,.2,.75)));
                        blend=idleRamp(u,0,.22)*(1-idleRamp(u,.76,1))*reactionWeight;
                        gesture=.25+.22*idlePulse(u,.3,.65);
                    }
                    case 4 -> {
                        pose=chest.add(fwd.mul(upper?-.8:2.6)).add(right.mul(side*1.8)).add(V.UP.mul(upper?1.8:-2.0));
                        gesture=upper?.65:.35;
                    }
                    case 5 -> {
                        V scan=fwd.mul(upper?1:-.6).add(right.mul(side*(1.0+.35*Math.sin(reactionAge*.08+i)))).norm();
                        pose=chest.add(scan.mul(3.5)).add(V.UP.mul(upper?1.3:-.6));
                        focus=pose.add(scan.mul(3)); gesture=.45;
                    }
                    case 6 -> {
                        double flinch=idlePulse(t,0,.25);
                        pose=eye.add(toward.mul(2.2-flinch)).add(right.mul(side*(upper?1.15:1.8))).add(V.UP.mul(upper?.85:-.75));
                        gesture=.85*(1-flinch);
                    }
                    case 8 -> {
                        pose=chest.add(right.mul(side*2.3)).sub(fwd.mul(.65)).add(V.UP.mul(upper?1.9:.7));
                        gesture=.12;
                    }
                }
                if(active && world.ray(root,pose)==null && world.ray(target,pose)==null) {
                    target=target.lerp(pose,blend);
                    idleFacing=focus.sub(target).norm(); idleBlend=blend; bodyGesture=(reactionKind==2?.45:.12)*blend;
                    out=out.add(right.mul(side*.7*blend)).norm();
                    if((in.manualMask&(1<<i))==0) open=open+(gesture-open)*blend;
                    if(arm.blade>.1) open=Math.max(open,.65);
                    snap=reactionKind==10?1:reactionKind==11||reactionKind==12?.65:.32;
                }
            }
            double localEase=ease;
            if(wakeAge>=0 && calm){
                double t=Math.max(0,wakeAge-new int[]{0,9,23,34}[i]);
                double q=Math.min(1,t/22);localEase=q*q*(3-2*q);
                double rise=idleRamp(t,8,36), scan=idleRamp(wakeAge,48,65)*(1-idleRamp(wakeAge,80,92));
                double settle=idleRamp(wakeAge,100,120);
                V pose=root.add(right.mul(side*(.7+1.65*rise))).add(V.UP.mul(.25+(upper?3.1:1.65)*rise)).sub(fwd.mul(.85*rise)).add(fwd.mul(.9*scan*Math.sin(t*.09)));
                double inspect=i==0?idleRamp(wakeAge,80,90)*(1-idleRamp(wakeAge,98,110)):0;
                V eye=in.viewEye!=null?in.viewEye:in.pos.add(V.UP.mul(1.62));
                V face=eye.add(fwd.mul(1.7)).add(right.mul(side*1.05)).add(V.UP.mul(.35));
                pose=pose.lerp(face,inspect);
                if(world.ray(root,pose)==null)target=target.lerp(pose,1-settle);
                idleFacing=fwd.add(right.mul(side*(.35+scan*Math.sin(t*.14)))).add(V.UP.mul(.25*Math.cos(t*.13))).norm().lerp(eye.sub(pose).norm(),inspect).norm();
                idleBlend=rise*(1-settle);open=.3+( .15+.55*idleRamp(t,10,28)*(.5+.5*Math.sin(t*.27))-.3)*(1-settle);snap=.24;
                bend=V.UP.add(right.mul(side*.65)).sub(fwd.mul(.4)).norm();
            }else if(talkAge>=0 && calm && upper){
                double t=talkAge/110.0, blend=Math.pow(Math.sin(Math.PI*t),2);
                V eye=in.viewEye!=null?in.viewEye:in.pos.add(V.UP.mul(1.62));
                V aim=in.look.norm(), cr=aim.cross(V.UP).norm(), cu=cr.cross(aim).norm();
                double speaking=.5+.5*Math.sin(t*Math.PI*4+i*Math.PI);
                V pose=eye.add(aim.mul(1.9+.25*speaking)).add(cr.mul(side*(.85+.18*speaking))).add(cu.mul(.28+.12*Math.sin(t*20+i)));
                if(world.ray(root,pose)==null&&world.ray(target,pose)==null){target=target.lerp(pose,blend);idleFacing=eye.add(cr.mul(-side*.5*(1-speaking))).sub(target).norm();idleBlend=blend;open=.25+.55*speaking*(.5+.5*Math.sin(t*45))*blend;snap=.28;}
            }
            if(stretchAge>=0 && calm && talkAge<0 && wakeAge<0){
                double t=(stretchAge-i*13)/55.0;
                if(t>0&&t<1){
                    double blend=Math.pow(Math.sin(Math.PI*t),2);
                    V pose=root.add(right.mul(side*(2.5+2.4*blend))).add(V.UP.mul(upper?2.8:1.0)).sub(fwd.mul(.65));
                    if(world.ray(root,pose)==null&&world.ray(target,pose)==null){
                        target=target.lerp(pose,blend);idleFacing=right.mul(side).add(V.UP.mul(.4*Math.sin(t*Math.PI*2))).norm();idleBlend=blend;open=.3+.6*blend*(.5+.5*Math.sin(t*20));snap=.25;
                    }
                }
            }
            if (localEase < 1) {
                target = root.add(out.mul(0.2)).lerp(target, localEase);
                open *= localEase;
            }
            arm.update(root, out, target, bend, snap, open, carry, world);
            if(idleFacing!=null && idleBlend>.01) arm.expressiveCurl(idleFacing,right.mul(side),(reactionKind!=0?Math.min(reactionAge,24)*.035:idleAge*.065)+i*.8,idleBlend*(reactionKind!=0?.22+bodyGesture*.5:.45+bodyGesture*.65),world);
            if(idleFacing!=null) arm.facing=arm.facing.lerp(idleFacing,idleBlend*.8).norm();
            if (holding && (in.grabAge < 0 || in.grabAge >= 3) && in.throwAge < 0) {
                arm.facing = arm.facing.lerp(in.hold.sub(arm.tip).norm(), 0.65).norm();
            }
        }
        if(quiet && idleArm>=0 && voiceCooldown==0) {
            if(idleAge==12 || idlePartner>=0 && idleAge==idleDuration/2) {
                voiceArm=idleAge==12?idleArm:idlePartner;
                voiceMood=idleKind==21||idleKind==25?2:0;
                voiceCooldown=24;
            }
        }
        if (in.walk && extend > 0.6 && in.hold == null && in.zip == null && in.strike == null) {
            if (!climbing) {
                for (int a = 0; a < 2; a++) {
                    V[] p = arms[a].pos;
                    for (int i = 1; i < Tentacle.N; i++) {
                        double u = i / (Tentacle.N - 1.0);
                        double floor = chest.y() + 0.65 * Math.sin(Math.PI * u * 0.5);
                        V candidate = new V(p[i].x(), Math.max(p[i].y(), floor), p[i].z());
                        if (world.ray(p[i], candidate) == null && world.ray(p[i-1], candidate) == null
                            && (i == Tentacle.N-1 || world.ray(candidate, p[i+1]) == null)) p[i] = candidate;
                    }
                    arms[a].tip = p[Tentacle.N-1];
                }
            }
            if (!wallClimb) separateArms(world, right,false);
            if (climbing && !wallClimb) {for (Tentacle arm : arms) arm.smoothBends(world); separateArms(world,right,false);}
        }
        if(!in.walk && extend>.95 && in.hold==null && in.strike==null && in.zip==null && in.point==null) separateArms(world,right,true);
    }

    private static double idleRamp(double t,double start,double end) {
        double u=Math.max(0,Math.min(1,(t-start)/(end-start))); return u*u*(3-2*u);
    }

    private static double idlePulse(double t,double start,double end) {
        if(t<=start||t>=end) return 0;
        double u=(t-start)/(end-start); return Math.pow(Math.sin(Math.PI*u),2);
    }

    private void separateArms(Terrain world, V right, boolean idle) {
        for (int pass = 0; pass < (idle?4:3); pass++) {
            for (int a = 0; a < 4; a++) {
                if (!idle && a >= 2 && !feet[a].planted && !feet[a].stepping) continue;
                V[] p = arms[a].pos;
                for (int b = 0; b < 4; b++) {
                    if (a == b) continue;
                    V[] q = arms[b].pos;
                    for (int i = 2; i < Tentacle.N - 1; i++) {
                        for (int j = 1; j < Tentacle.N; j++) {
                            V edge = q[j].sub(q[j-1]);
                            double t = Math.max(0, Math.min(1, p[i].sub(q[j-1]).dot(edge) / Math.max(1e-8, edge.dot(edge))));
                            V delta = p[i].sub(q[j-1].add(edge.mul(t)));
                            double d = delta.len();
                            double clearance=climbing&&!idle?.72:.56;
                            if (d >= clearance) continue;
                            V away = d > 0.001 ? delta.mul(1/d) : right.mul(a % 2 == 0 ? -1 : 1).add(V.UP.mul(a < 2 ? 1 : -1)).norm();
                            V candidate = p[i].add(away.mul(Math.min(0.16, (clearance-d)*0.65)));
                            if (world.ray(p[i], candidate) == null && world.ray(p[i-1], candidate) == null && world.ray(candidate, p[i+1]) == null) p[i] = candidate;
                        }
                    }
                }
            }
        }
    }

    private void walk(int i, Foot f, In in, Terrain world, V chest, V root, V fwd, V right, double speed) {
        double side = (i % 2 == 0) ? -1 : 1;
        boolean upper = i < 2;
        V lead = in.vel.mul(5);
        if (lead.len() > 3) lead = lead.norm().mul(3);
        V ideal = in.pos.add(right.mul(side * (upper ? 3.8 : 2.0))).add(fwd.mul(upper ? 1.8 : -1.0)).add(lead);
        if (!climbing && !upper) {
            V horizontal = new V(in.vel.x(),0,in.vel.z());
            double pace = horizontal.len();
            V advance = pace > 0.035 ? horizontal.norm().mul(Math.min(5.2, 2.0 + pace * 8.0)) : fwd.mul(-1.0);
            V gaitRight=gaitForward.cross(V.UP).norm();
            ideal = in.pos.add(gaitRight.mul(side * 2.2)).add(advance);
        }
        ideal = ideal.add(new V(0, climbing ? (upper ? 3.0 : -1.2) : 0, 0));
        if(roofTarget!=null && upper) ideal=roofTarget.add(right.mul(side*.85));
        if(ceilingContact && roofTarget==null) ideal=in.pos.add(right.mul(side*2.1)).add(fwd.mul(upper?2.1:-1.6)).add(lead).add(V.UP.mul(ceilingY-in.pos.y()));

        if (f.stepping) {
            f.t++;
            double s = (double) f.t / f.dur;
            double e = s * s * s * (10 + s * (-15 + 6 * s));
            double arc = Math.sin(Math.PI * s);
            V lift = f.normal.add(f.toNormal).norm().mul(arc * (climbing ? Math.min(1.15,0.45 + 0.16 * f.from.dist(f.to)) : 0.28 + 0.12 * Math.min(4, f.from.dist(f.to))));
            if (!climbing) lift = lift.add(right.mul(side * 0.45 * arc));
            if(climbing && f.toNormal.y()>.7 && f.normal.y()<.5) lift=lift.add(V.UP.mul(arc*.65));
            f.at = f.from.lerp(f.to, e).add(lift);
            if (f.t >= f.dur) {
                f.stepping = false;
                f.planted = true;
                f.at = f.to;
                f.normal = f.toNormal;
                impactAt[impacts++] = f.at;
            }
            return;
        }
        if (f.planted) {
            boolean gone = world.ray(f.at.add(f.normal.mul(0.25)), f.at.sub(f.normal.mul(0.25))) == null;
            if (gone || root.dist(f.at) > REACH) f.planted = false;
            else if (climbing && speed < 0.045 && roofTarget==null) return;
        }
        boolean groundLeg = !climbing && !upper;
        boolean crossed = groundLeg && f.planted && f.at.sub(chest).dot(right.mul(side)) < 0.25;
        V horizontalError = new V(f.at.x() - ideal.x(), 0, f.at.z() - ideal.z());
        boolean far = !f.planted || crossed || (groundLeg ? horizontalError.len() > 2.8 + speed * 0.7 : (climbing && upper ? Math.abs(f.at.y() - ideal.y()) > 1.25 || root.dist(f.at) > 8 : f.at.dist(ideal) > 2.1 + speed * 0.5));
        if(roofTarget!=null && upper && f.planted && f.normal.y()>.7 && f.at.dist(roofTarget)<2 && root.dist(f.at)<REACH-1) return;
        if(roofTarget!=null && upper && f.planted && f.normal.y()<.7) far=true;
        if(roofTarget!=null && !upper && f.planted && roofPull==null && root.dist(f.at)<REACH-1.5) return;
        if (!far || (f.planted && otherGroupStepping(i))) return;
        if(climbing && f.planted) {
            int otherSupports=0;
            for(int j=0;j<4;j++) if(j!=i && feet[j].planted) otherSupports++;
            if(otherSupports<2 && root.dist(f.at)<REACH-1.5) return;
        }
        if (groundLeg && f.planted && !feet[i == 2 ? 3 : 2].planted) return;
        Terrain.Hit hit=null;
        if(roofTarget!=null && upper) {
            V sample=roofTarget.add(right.mul(side*.85));
            Terrain.Hit top=world.ray(sample.add(V.UP.mul(1.2)),sample.sub(V.UP.mul(.8)));
            if(top!=null && top.normal().y()>.7 && root.dist(top.pos())<REACH-1
                && world.ray(chest,chest.add(V.UP.mul(Math.max(1,top.pos().y()-chest.y()+1))))==null) hit=top;
        }
        if(hit==null) hit = find(world, chest, root, ideal, right.mul(side), fwd, i);
        if (hit == null || (f.planted && hit.pos().dist(f.at) < 0.7)) return;
        if(climbing) {
            for(int j=0;j<4;j++) if(j!=i && (feet[j].planted||feet[j].stepping) && (feet[j].stepping?feet[j].to:feet[j].at).dist(hit.pos())<.85) return;
            if(f.planted && root.dist(f.at)<REACH-1.5) for(int j=0;j<4;j++) if(j!=i && feet[j].stepping && f.normal.dot(hit.normal())<.7) return;
        }
        f.from = f.planted ? f.at : arms[i].tip;
        if (!f.planted) f.normal = hit.normal();
        f.to = hit.pos();
        f.toNormal = hit.normal();
        f.at = f.from;
        f.t = 0;
        f.dur = (int) Math.max(4, Math.round(groundLeg ? 11 - speed * 8 : 9 - speed * 4));
        f.planted = false;
        f.stepping = true;
    }

    /** Capraz yuruyus: {0,3} adim atarken {1,2} yerde kalir. */
    private boolean otherGroupStepping(int i) {
        int group = (i == 0 || i == 3) ? 0 : 1;
        for (int j = 0; j < 4; j++) {
            if (feet[j].stepping && ((j == 0 || j == 3) ? 0 : 1) != group) return true;
        }
        return false;
    }

    private double climbCost(Terrain.Hit h,V root,V chest,V ideal,V side,int i) {
        V end=h.pos().add(h.normal().mul(.48));
        double d=root.dist(end);
        double cost=h.pos().dist(ideal)*.65+d*.65+Math.max(0,d-4.5)*2.5;
        cost+=Math.max(0,-h.pos().sub(chest).dot(side))*3;
        for(int j=0;j<4;j++) if(j!=i && (feet[j].planted||feet[j].stepping)) {
            V other=feet[j].stepping?feet[j].to:feet[j].at;
            if(other.dist(h.pos())<1.1) return Double.POSITIVE_INFINITY;
            V[] q=arms[j].pos;
            for(int k=3;k<=9;k+=2) {
                V sample=root.lerp(end,k/12.0);
                for(int l=3;l<Tentacle.N;l++) {
                    V edge=q[l].sub(q[l-1]);
                    double t=Math.max(0,Math.min(1,sample.sub(q[l-1]).dot(edge)/Math.max(1e-8,edge.dot(edge))));
                    double gap=sample.dist(q[l-1].add(edge.mul(t)));
                    if(gap<.7) cost+=(.7-gap)*3;
                }
            }
        }
        return cost;
    }

    private Terrain.Hit find(Terrain world, V chest, V root, V ideal, V side, V fwd, int i) {
        V[][] rays = {
            {chest, ideal.add(ideal.sub(chest).mul(0.4))},
            {ideal.add(V.UP.mul(1.6)), ideal.sub(V.UP.mul(4))},
            {chest, chest.add(side.mul(REACH)).add(ideal.sub(chest).mul(0.5))},
            {chest, chest.add(fwd.mul(REACH)).add(side.mul(2)).add(V.UP.mul(i < 2 ? 2.5 : -1))},
            {chest, chest.add(side.mul(2)).sub(V.UP.mul(REACH))},
            {chest, chest.add(side.mul(2)).add(V.UP.mul(REACH))},
            {chest, chest.sub(fwd.mul(REACH)).add(side.mul(2))},
        };
        Terrain.Hit best = null;
        if(climbing && roofTarget==null) {
            Terrain.Hit overhead=world.ray(chest,chest.add(V.UP.mul(4.5)));
            if(overhead!=null && overhead.normal().y()<-.7) {
                double score=Double.MAX_VALUE;
                for(double lateral:new double[]{1.4,2.2,.7}) for(double longitudinal:new double[]{1.8,2.8,.8}) {
                    V start=chest.add(side.mul(lateral)).add(fwd.mul(i<2?longitudinal:-longitudinal));
                    if(world.ray(chest,start)!=null) continue;
                    Terrain.Hit h=world.ray(start,start.add(V.UP.mul(6)));
                    if(h==null || h.normal().y()>-.7 || root.dist(h.pos())>REACH-1) continue;
                    boolean occupied=false;
                    for(int j=0;j<4;j++) if(j!=i && (feet[j].planted||feet[j].stepping) && (feet[j].stepping?feet[j].to:feet[j].at).dist(h.pos())<1.2) occupied=true;
                    double cost=climbCost(h,root,chest,ideal,side,i);
                    if(!occupied && cost<score) {best=h;score=cost;}
                }
                if(best!=null) return best;
            }
        }
        if (climbing) {
            double vertical = i < 2 ? 2.4 : -0.5;
            double wallScore=Double.POSITIVE_INFINITY;
            for (double dy : new double[]{0, 1, -1, 2}) {
                for (double lateral : new double[]{1.2, 2.4, 0.5}) {
                    V start = chest.add(side.mul(lateral)).add(V.UP.mul(vertical + dy));
                    if (world.ray(chest, start) != null) continue;
                    Terrain.Hit h = world.ray(start, start.add(fwd.mul(5)));
                    if (h == null || Math.abs(h.normal().y()) > 0.5 || root.dist(h.pos()) > REACH - 0.5) continue;
                    boolean occupied = false;
                    for (int j = 0; j < 4; j++) {
                        if (j != i && (feet[j].planted || feet[j].stepping) && (feet[j].stepping ? feet[j].to : feet[j].at).dist(h.pos()) < 0.9) occupied = true;
                    }
                    if (!occupied && h.pos().sub(chest).dot(side) > 0.25 && (!feet[i].planted || h.pos().dist(feet[i].at) > 0.7)) {double cost=climbCost(h,root,chest,ideal,side,i);if(cost<wallScore){best=h;wallScore=cost;}}
                }
            }
        }
        double bestScore = best==null?Double.MAX_VALUE:climbCost(best,root,chest,ideal,side,i);
        if(climbing) for(V direction:new V[]{side,side.add(fwd).norm(),side.sub(fwd).norm(),fwd.mul(-1)}) {
            V start=chest.add(V.UP.mul(i<2?2.4:-.5));
            if(world.ray(chest,start)!=null) continue;
            Terrain.Hit h=world.ray(start,start.add(direction.mul(5)));
            if(h==null || Math.abs(h.normal().y())>.5 || root.dist(h.pos())>REACH-1) continue;
            boolean occupied=false;
            for(int j=0;j<4;j++) if(j!=i && (feet[j].planted||feet[j].stepping) && (feet[j].stepping?feet[j].to:feet[j].at).dist(h.pos())<1.2) occupied=true;
            double cost=climbCost(h,root,chest,ideal,side,i)+.5;
            if(!occupied && cost<bestScore) {best=h;bestScore=cost;}
        }
        for (V[] r : rays) {
            Terrain.Hit h = world.ray(r[0], r[1]);
            if (h == null || root.dist(h.pos()) > REACH - 0.5) continue;
            if (!climbing && i >= 2 && (h.normal().y() < 0.5 || h.pos().sub(chest).dot(side) < 0.5)) continue;
            double score = climbing?climbCost(h,root,chest,ideal,side,i):h.pos().dist(ideal);
            for (int j = 0; j < 4; j++) {
                if (j != i && (feet[j].planted || feet[j].stepping) && feet[j].at.dist(h.pos()) < 1.0) score += 3;
            }
            if (score < bestScore) { bestScore = score; best = h; }
        }
        // Preserve existing flat-ground gait; search nearby footholds only
        // when the original candidate is absent or poorly placed.
        if (!climbing && i >= 2 && (best == null || bestScore > 3.0)) {
            Terrain.Hit groundBest = null;
            double groundScore = Double.MAX_VALUE;
            for (double lateral : new double[]{0, 0.75, -0.75, 1.5, -1.5}) {
                for (double forward : new double[]{0, 0.8, -0.8, 1.6, -1.6}) {
                    V sample = ideal.add(side.mul(lateral)).add(fwd.mul(forward));
                    Terrain.Hit h = world.ray(sample.add(V.UP.mul(2.5)), sample.sub(V.UP.mul(8)));
                    if (h == null || h.normal().y() < 0.5 || root.dist(h.pos()) > REACH - 0.5) continue;
                    if (h.pos().sub(chest).dot(side) < 0.5) continue;
                    double score = h.pos().dist(ideal);
                    boolean occupied = false;
                    for (int j = 0; j < 4; j++) {
                        if (j != i && (feet[j].planted || feet[j].stepping)) {
                            V other = feet[j].stepping ? feet[j].to : feet[j].at;
                            if (other.dist(h.pos()) < 1.0) occupied = true;
                        }
                    }
                    if (occupied) continue;
                    if (score < groundScore) { groundScore = score; groundBest = h; }
                }
            }
            if (groundBest != null && (best == null || best.normal().y() < 0.5 || groundScore < bestScore)) best = groundBest;
        }
        return best;
    }
}
