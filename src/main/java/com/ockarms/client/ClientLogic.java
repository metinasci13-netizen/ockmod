package com.ockarms.client;

import com.ockarms.HarnessItem;
import com.ockarms.Net;
import com.ockarms.OckArms;
import com.ockarms.core.Rig;
import com.ockarms.core.Terrain;
import com.ockarms.core.V;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = OckArms.ID, value = Dist.CLIENT)
public final class ClientLogic {
    static final class Visual {
        final Rig rig = new Rig();
        final java.util.Set<java.util.UUID> inspected = new java.util.HashSet<>();
        java.util.UUID inspecting;
        int inspectTicks, inspectCooldown;
        final java.util.Set<net.minecraft.world.entity.EntityType<?>> fought=new java.util.HashSet<>();
        int flashTicks, blastTicks, arrowTicks, arrowId=-1, arrowStyle; V blastAt, arrowAt;
        final java.util.Map<Integer,V> pendingTnt=new java.util.HashMap<>(); V flashAt; int flashId=-1;
        boolean deployed, walk, ticked, wasThreat;
        int emergency;
        Vec3 rescueGoal; int rescuePlanTick;
        int clawSoundCooldown, stepSoundCooldown;
        Vec3 point;
        Vec3 zip;
        int held2=-1, holdMask2; int held = -1, strike = -1, strikeSeq, throwSeq, strikeAge = -1, throwAge = -1;
        Vec3 lastHold, emptyTarget;
        int grabAge = -1, releaseAge = -1;
        double lastRadius = 0.5;
        boolean emptyGrab;
        int clawMask, manualMask, bladeMask, strikeArm, strikeMode, holdMask, attackMask;
    }

    static final Map<Integer, Visual> VISUALS = new HashMap<>();
    private static Level lastLevel;
    private static boolean deployed, walk, jumpWasDown;
    private static int jumpTimer, selectedArm=0;
    private static Vec3 zip;
    private static int zipTicks;
    private static double height = 3.2, rise;
    private static int leapAge = -1;
    private static double wallHoldY = Double.NaN;

    public static void receive(Net.State s) {
        Visual v = VISUALS.computeIfAbsent(s.player(), k -> new Visual());
        LocalPlayer me = Minecraft.getInstance().player;
        boolean rescueChange=v.emergency!=s.emergency();
        v.emergency=s.emergency();
        if(rescueChange) {v.rescueGoal=null;v.rescuePlanTick=0;}
        if(me!=null && me.getId()==s.player() && (rescueChange || s.emergency()!=0)) {deployed=s.deployed();walk=s.walk();zip=s.zip();}
        if (me == null || me.getId() != s.player() || rescueChange) {
            v.deployed = s.deployed();
            v.walk = s.walk();
            v.zip = s.zip();
        }
        if (v.held != s.held()) {
            if (s.held() >= 0) { v.grabAge = 0; v.releaseAge = -1; }
            else { v.releaseAge = 0; v.grabAge = -1; }
        }
        v.clawMask=s.clawMask(); v.manualMask=s.manualMask(); v.bladeMask=s.bladeMask();
        v.held = s.held(); v.held2=s.held2(); v.holdMask2=s.holdMask2();
        v.strike = s.strike(); v.strikeArm=s.strikeArm(); v.strikeMode=s.strikeMode(); v.holdMask=s.holdMask(); v.attackMask=s.attackMask();
        v.emptyTarget = s.emptyTarget(); v.emptyGrab = s.emptyGrab();
        if (s.strikeSeq() != v.strikeSeq) { v.strikeSeq = s.strikeSeq(); v.strikeAge = 0; }
        if (s.throwSeq() != v.throwSeq) { v.throwSeq = s.throwSeq(); v.throwAge = 0; }
    }

    static V v(Vec3 a) { return new V(a.x, a.y, a.z); }
    static Vec3 vec(V a) { return new Vec3(a.x(), a.y(), a.z()); }

    static Terrain terrain(Player p) {
        return (from, to) -> {
            BlockHitResult h = p.level().clip(new ClipContext(vec(from), vec(to),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            if (h.getType() != HitResult.Type.BLOCK) return null;
            var n = h.getDirection().getNormal();
            return new Terrain.Hit(v(h.getLocation()), new V(n.getX(), n.getY(), n.getZ()));
        };
    }

    @SubscribeEvent
    public static void clientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            VISUALS.clear();
            leapAge = -1;
            wallHoldY = Double.NaN;
            deployed = false;
            walk = false;
            zip = null;
        }
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        keys(mc.player);
        Visual local = VISUALS.get(mc.player.getId());
        if (walk && deployed && local != null && local.held >= 0) {
            Net.toServer(new Net.HoldView(mc.player.getEyePosition(), mc.player.getLookAngle()));
        }
        for (Player p : mc.level.players()) {
            if (!HarnessItem.wearing(p)) {
                Visual old = VISUALS.get(p.getId());
                if (old != null) old.ticked = false;
                continue;
            }
            animate(p, VISUALS.computeIfAbsent(p.getId(), k -> new Visual()));
        }
    }

    @SubscribeEvent
    public static void scroll(net.minecraftforge.client.event.InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !deployed || !HarnessItem.wearing(mc.player)) return;
        Visual vis = VISUALS.get(mc.player.getId());
        if (vis == null || vis.held < 0 || event.getScrollDelta() == 0) return;
        Net.toServer(new Net.Action(event.getScrollDelta() > 0 ? Net.GRAB_NEAR : Net.GRAB_FAR));
        event.setCanceled(true);
    }

    private static int strikeHeldTicks;
    private static void keys(LocalPlayer p) {
        boolean worn = HarnessItem.wearing(p);
        while(ClientSetup.SELECT.consumeClick()) if(worn && deployed) {
            selectedArm=(selectedArm+1)%4;
            p.displayClientMessage(net.minecraft.network.chat.Component.literal(new String[]{"Ust sol","Ust sag","Alt sol","Alt sag"}[selectedArm]),true);
        }
        while(ClientSetup.CLAW.consumeClick()) if(worn && deployed) Net.toServer(new Net.Action(10+selectedArm));
        while(ClientSetup.BLADE.consumeClick()) if(worn && deployed) Net.toServer(new Net.Action(14+selectedArm));
        while (ClientSetup.LEAP.consumeClick()) {
            Visual vis = VISUALS.get(p.getId());
            if (worn && deployed && walk && zip == null && leapAge < 0 && vis != null && !vis.rig.climbing && vis.rig.planted() >= 2) leapAge = 0;
        }
        boolean deployKey = false, zipKey = false;
        while (ClientSetup.WALK.consumeClick()) deployKey = true;
        while (ClientSetup.ZIP.consumeClick()) zipKey = true;
        while (ClientSetup.GRAB.consumeClick()) if (worn && deployed) Net.toServer(new Net.Action(30+selectedArm));
        while (ClientSetup.THROW.consumeClick()) if (worn && deployed) Net.toServer(new Net.Action(Net.THROW));
        while(ClientSetup.STRIKE.consumeClick()) {}
        if(!worn || !deployed || Minecraft.getInstance().screen!=null) strikeHeldTicks=0;
        else if(ClientSetup.STRIKE.isDown()) strikeHeldTicks++;
        else if(strikeHeldTicks>0){Net.toServer(new Net.Action(p.isShiftKeyDown()?5:strikeHeldTicks>=8?6:Net.STRIKE));strikeHeldTicks=0;}

        // Cift bosluk: 7 tik icinde iki basis
        boolean jumpDown = Minecraft.getInstance().screen == null && Minecraft.getInstance().options.keyJump.isDown();
        boolean doubleJump = false;
        if (jumpTimer > 0) jumpTimer--;
        if (jumpDown && !jumpWasDown) {
            if (jumpTimer > 0) { doubleJump = true; jumpTimer = 0; }
            else jumpTimer = 7;
        }
        jumpWasDown = jumpDown;

        boolean oldDeployed = deployed, oldWalk = walk;
        Vec3 oldZip = zip;
        if (!worn) {
            deployed = false;
        } else if (deployKey) {
            deployed = !deployed;
            p.playSound(deployed ? SoundEvents.PISTON_EXTEND : SoundEvents.PISTON_CONTRACT, 0.7f, 1.3f);
        }
        if (!deployed) {
            walk = false;
            zip = null;
        } else {
            if (doubleJump) {
                if (walk) {
                    height = Math.min(7.0, Math.max(3.2, height + 1.5));
                } else {
                    walk = true;
                    height = 3.2;
                    rise = 0.3;
                }
                zip = null;
                // Yaratici modda cift bosluk ucusu da acar; dokunaclar acikken iptal et
                if (p.getAbilities().flying) {
                    p.getAbilities().flying = false;
                    p.onUpdateAbilities();
                }
            }
            if (zipKey) {
                if (zip != null) zip = null;
                else {
                    Vec3 from = p.getEyePosition();
                    BlockHitResult h = p.level().clip(new ClipContext(from, from.add(p.getLookAngle().scale(14)),
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
                    if (h.getType() == HitResult.Type.BLOCK) {
                        zip = h.getLocation();
                        zipTicks = 0;
                    }
                }
            }
        }
        Visual me = VISUALS.computeIfAbsent(p.getId(), k -> new Visual());
        me.deployed = deployed;
        me.walk = walk;
        me.zip = zip;
        me.point = deployed && ClientSetup.POINT.isDown()
                ? p.pick(8, 1f, false).getLocation() : null;
        boolean changed = deployed != oldDeployed || walk != oldWalk || zip != oldZip;
        // Arada bir tekrar gonder: kosum yeni takildiysa sunucu da bilsin
        if (worn && (me.emergency==0 || deployKey) && (changed || p.tickCount % 40 == 0)) Net.toServer(new Net.Move(deployed, walk, zip));
    }

    /** Hareket: oyuncunun hizi istemcide belirlenir. */
    @SubscribeEvent
    public static void move(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.START || !(e.player instanceof LocalPlayer p)) return;
        if (!HarnessItem.wearing(p) || p.isPassenger() || p.getAbilities().flying || p.isSpectator()) { wallHoldY = Double.NaN; return; }
        Visual rescue=VISUALS.get(p.getId());
        if(rescue!=null && rescue.emergency!=0 && deployed) {
            if(rescue.rescueGoal==null || ++rescue.rescuePlanTick>=12 || p.horizontalCollision) {
                rescue.rescueGoal=rescueDestination(p);rescue.rescuePlanTick=0;
            }
            Vec3 delta=rescue.rescueGoal==null?Vec3.ZERO:rescue.rescueGoal.subtract(p.position());
            Vec3 horizontal=new Vec3(delta.x,0,delta.z);
            Vec3 travel=horizontal.length()>.8?horizontal.normalize().scale(.55):Vec3.ZERO;
            if(p.isEyeInFluid(net.minecraft.tags.FluidTags.WATER)) {
                p.setDeltaMovement(travel.x*.5,.85,travel.z*.5);return;
            }
            if(p.isInWater()) {p.setDeltaMovement(travel.x,.35,travel.z);return;}
            boolean supported=p.onGround() || rescue.rig.supported(v(p.position()),v(Vec3.directionFromRotation(0,p.yBodyRot)),terrain(p))>0;
            if(supported && rescue.rescueGoal!=null) {
                double vy=Math.max(-.35,Math.min(.75,(delta.y+5.5)*.25));
                p.setDeltaMovement(p.getDeltaMovement().lerp(new Vec3(travel.x,vy,travel.z),.65));return;
            }
            if(rescue.rescueGoal!=null) {p.setDeltaMovement(travel.x,p.getDeltaMovement().y,travel.z);return;}
            if(supported) {var floor=p.level().clip(new ClipContext(p.position().add(0,.5,0),p.position().add(0,-10,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)); if(floor.getType()==HitResult.Type.BLOCK) {p.setDeltaMovement(0,Math.max(-.3,Math.min(.65,(floor.getLocation().y+6-p.getY())*.25)),0);return;}}
        }
        if (zip != null) {
            wallHoldY = Double.NaN;
            Vec3 to = zip.subtract(p.position().add(0, 1, 0));
            double dist = to.length();
            zipTicks++;
            if (dist < 2.2 || zipTicks > 80 || (zipTicks > 10 && (p.horizontalCollision || p.verticalCollision))) {
                zip = null;
                walk = true;
                Net.toServer(new Net.Move(true, true, null));
            } else if (zipTicks > 3) {   // once dokunaclar tutunsun
                Vec3 want = to.normalize().scale(Math.min(1.1, 0.25 + zipTicks * 0.07));
                p.setDeltaMovement(p.getDeltaMovement().lerp(want, 0.4));
            }
            return;
        }
        Visual vis = VISUALS.get(p.getId());
        if (walk && p.input.shiftKeyDown && p.onGround()) {
            walk = false;
            height = 3.2;
            rise = 0.3;
            if (vis != null) vis.walk = false;
            Vec3 velocity = p.getDeltaMovement();
            p.setDeltaMovement(velocity.x * 0.15, Math.min(0, velocity.y), velocity.z * 0.15);
            Net.toServer(new Net.Move(deployed, false, null));
            return;
        }
        if (!walk || vis == null || p.isInWater()) { wallHoldY = Double.NaN; leapAge = -1; return; }
        if (leapAge >= 0) {
            int a = leapAge++;
            if (a < 6) { p.setDeltaMovement(0, -0.18, 0); p.resetFallDistance(); return; }
            if (a == 6) { Vec3 dir = Vec3.directionFromRotation(0, p.getYRot()); p.setDeltaMovement(dir.scale(p.input.forwardImpulse > 0 ? 0.65 : 0).add(0, 1.05, 0)); }
            if (a < 24) { p.resetFallDistance(); return; }
            leapAge = -1;
        }
        if (vis.rig.supported(v(p.position()),v(Vec3.directionFromRotation(0,p.yBodyRot)),terrain(p)) == 0 && !p.onGround()) {
            wallHoldY=Double.NaN;
            return;
        }

        boolean climbing = vis.rig.climbing && (vis.rig.wallContact || !p.input.jumping);
        double speed = p.input.shiftKeyDown ? 0.20 : p.isSprinting() ? 0.48 : 0.28;
        float f = Math.signum(p.input.forwardImpulse), s = Math.signum(p.input.leftImpulse);
        Vec3 look = p.getLookAngle();
        Vec3 flat = Vec3.directionFromRotation(0, p.getYRot());
        Vec3 left = new Vec3(flat.z, 0, -flat.x);
        Vec3 want = (climbing ? look : flat).scale(f).add(left.scale(s));
        if (want.lengthSqr() > 1) want = want.normalize();
        want = want.scale(speed);
        double up = p.input.jumping ? 1 : p.input.shiftKeyDown ? -1 : 0;
        if(vis.rig.ceilingContact && !p.input.shiftKeyDown && vis.emergency==0 && vis.rig.roofPull==null) {
            Vec3 horizontal=flat.scale(f).add(left.scale(s));
            if(horizontal.lengthSqr()>1) horizontal=horizontal.normalize();
            horizontal=horizontal.scale(speed);
            double targetY=vis.rig.ceilingY-p.getBbHeight()-1.15;
            double vy=Math.max(-.35,Math.min(.45,(targetY-p.getY())*.35));
            Vec3 ceilingMove=horizontal.add(0,vy,0);
            if(p.level().noCollision(p,p.getBoundingBox().move(ceilingMove))) {
                p.setDeltaMovement(p.getDeltaMovement().lerp(ceilingMove,.4));
                p.resetFallDistance();wallHoldY=Double.NaN;return;
            }
        }
        if(vis.rig.roofPull!=null && f>0 && !p.input.shiftKeyDown && vis.emergency==0) {
            V top=vis.rig.roofPull;
            double dy=top.y()+1.1-p.getY();
            Vec3 toward=new Vec3(top.x()-p.getX(),0,top.z()-p.getZ());
            Vec3 pull=dy>.15?new Vec3(0,Math.min(.48,Math.max(.15,dy*.35)),0):toward.scale(Math.min(.32/Math.max(.01,toward.length()),.65)).add(0,.08,0);
            if(p.level().noCollision(p,p.getBoundingBox().move(pull))) {
                p.setDeltaMovement(p.getDeltaMovement().lerp(pull,.45));
                p.resetFallDistance();wallHoldY=Double.NaN;return;
            }
        }
        if (climbing) {
            double vy = want.y + up * 0.55;
            if (vis.rig.wallContact && f == 0 && s == 0 && up == 0) vy = 0;
            if (p.horizontalCollision && f > 0 && !p.input.shiftKeyDown) vy = 0.55;
            want = new Vec3(want.x, vy, want.z);
        } else {
            // Yerde: alt dokunaclar govdeyi havada tasir
            height = Math.max(0.0, Math.min(7.0, height + up * 0.40));
            Vec3 from = p.position().add(0, 0.5, 0);
            BlockHitResult h = p.level().clip(new ClipContext(from, from.add(want.x * 3, -15, want.z * 3),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            double vy = h.getType() == HitResult.Type.BLOCK
                    ? (h.getLocation().y + rise - p.getY()) * 0.22 : -0.3;
            rise += (height - rise) * 0.24;
            if (p.input.shiftKeyDown && height <= 0.05) vy = Math.min(vy, -0.18);
            if (p.horizontalCollision && !p.input.shiftKeyDown) vy = 0.5;
            want = new Vec3(want.x, Math.max(-0.8, Math.min(0.8, vy)), want.z);
        }
        if (climbing && vis.rig.wallClimb) {
            // Kollarin yetisebilecegi hiz
            double cap = p.input.shiftKeyDown ? 0.20 : p.isSprinting() ? 0.48 : 0.36, k = vis.rig.climbPace();
            want = new Vec3(want.x * k, Math.max(-cap, Math.min(cap, want.y)) * k, want.z * k);
        }
        if (climbing && vis.rig.wallContact && f == 0 && s == 0 && up == 0) {
            if (Double.isNaN(wallHoldY)) wallHoldY = p.getY();
            double correction = Math.max(-0.25, Math.min(0.25, (wallHoldY - p.getY()) * 0.65));
            p.setDeltaMovement(0, correction, 0);
        } else {
            wallHoldY = Double.NaN;
            p.setDeltaMovement(p.getDeltaMovement().lerp(want, 0.35));
        }
        p.resetFallDistance();
    }

    private static Vec3 rescueDestination(Player p) {
        Vec3 origin=p.position(), best=null; double bestScore=-1e9;
        var threats=p.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class,p.getBoundingBox().inflate(16),m->m.isAlive() && (m instanceof net.minecraft.world.entity.monster.Enemy || m.getTarget()==p));
        for(int k=0;k<16;k++) for(int radius=3;radius<=12;radius+=3) {
            double a=k*Math.PI/8;
            Vec3 column=origin.add(Math.cos(a)*radius,0,Math.sin(a)*radius);
            BlockHitResult hit=p.level().clip(new ClipContext(column.add(0,7,0),column.add(0,-5,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
            if(hit.getType()!=HitResult.Type.BLOCK || hit.getDirection()!=net.minecraft.core.Direction.UP) continue;
            Vec3 at=hit.getLocation().add(0,.1,0);
            var bp=net.minecraft.core.BlockPos.containing(at);
            if(!p.level().getFluidState(bp).isEmpty() || !p.level().getFluidState(bp.below()).isEmpty() || p.level().getBlockState(bp.below()).is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)) continue;
            if(!p.level().noCollision(p,p.getBoundingBox().move(at.subtract(origin)))) continue;
            Vec3 mid=at.add(0,1,0);
            if(p.level().clip(new ClipContext(p.getEyePosition(),mid,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()!=HitResult.Type.MISS) continue;
            double safety=16;
            for(var mob:threats) safety=Math.min(safety,mob.position().distanceTo(at));
            double score=safety*3+Math.max(-5,Math.min(7,at.y-origin.y))*4-radius*.35;
            if(score>bestScore) {bestScore=score;best=at;}
        }
        return best;
    }

    private static void animate(Player p, Visual vis) {
        Rig.In in = new Rig.In();
        in.pos = v(p.position());
        in.vel = v(p.position().subtract(p.xo, p.yo, p.zo));
        in.forward = v(Vec3.directionFromRotation(0, p.yBodyRot));
        in.look = v(p.getLookAngle());
        if (p == Minecraft.getInstance().player && Minecraft.getInstance().options.getCameraType().isFirstPerson()) in.viewEye = v(p.getEyePosition());
        in.walk = vis.walk && vis.emergency!=2;
        in.clawMask=vis.clawMask; in.manualMask=vis.manualMask; in.bladeMask=vis.bladeMask;
        if (p == Minecraft.getInstance().player) in.leapAge = leapAge;
        in.deployed = vis.deployed;
        in.point = vis.point == null ? null : v(vis.point);
        in.zip = vis.zip == null ? null : v(vis.zip);
        Entity held = vis.held < 0 ? null : p.level().getEntity(vis.held);
        if (held != null) {
            double h = held.getBbHeight(), w = held.getBbWidth();
            double gripY = h > w * 1.5 ? 0.60 : 0.52;
            vis.lastHold = held.position().add(0, h * gripY, 0);
            in.holdHeight = h;
            if (held instanceof net.minecraft.world.entity.animal.Animal) {
                in.holdSide = v(Vec3.directionFromRotation(0, held.getYRot()).cross(new Vec3(0,1,0)).normalize());
            }
            in.holdRadius = held.getBbWidth() * 0.5;
            vis.lastRadius = in.holdRadius;
        }
        if (held != null || (vis.throwAge >= 0 && vis.throwAge < 5 && vis.lastHold != null)) in.hold = v(vis.lastHold);
        Entity second=vis.held2<0?null:p.level().getEntity(vis.held2);
        if(second!=null){in.hold2=v(second.position().add(0,second.getBbHeight()*.55,0));in.holdRadius2=second.getBbWidth()*.5;in.holdHeight2=second.getBbHeight();in.holdMask2=vis.holdMask2;}
        Entity target = vis.strike < 0 ? null : p.level().getEntity(vis.strike);
        if (target != null) in.strike = v(target.position().add(0, target.getBbHeight() * 0.6, 0));
        if (target == null && vis.emptyTarget != null) in.strike = v(vis.emptyTarget);
        in.emptyGrab = vis.emptyGrab;
        in.strikeAge = vis.strikeAge;
        in.strikeArm = vis.strikeArm; in.strikeMode=vis.strikeMode; in.holdMask=vis.holdMask; in.attackMask=vis.attackMask;
        in.throwAge = vis.throwAge;
        in.grabAge = vis.grabAge; in.releaseAge = vis.releaseAge;
        in.releaseTarget = vis.lastHold == null ? null : v(vis.lastHold);
        in.releaseRadius = vis.lastRadius;

        if(p.getLastHurtMob() instanceof net.minecraft.world.entity.Mob mob) vis.fought.add(mob.getType());
        if(target instanceof net.minecraft.world.entity.Mob && vis.strikeAge>=0) vis.fought.add(target.getType());
        if(p.hurtTime>=8 && p.getLastHurtByMob()!=null) vis.fought.add(p.getLastHurtByMob().getType());
        if(in.deployed && in.zip==null && in.hold==null && in.strike==null && in.point==null) {
            if(vis.inspectCooldown>0) vis.inspectCooldown--;
            net.minecraft.world.entity.Mob nearest=null;
            double best=64;
            int priority=0;
            for(net.minecraft.world.entity.Mob mob:p.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class,p.getBoundingBox().inflate(8),m->m.isAlive())) {
                int kind=mob instanceof net.minecraft.world.entity.monster.Enemy?1:
                    mob instanceof net.minecraft.world.entity.animal.IronGolem?7:
                    mob instanceof net.minecraft.world.entity.animal.Animal?2:0;
                if(mob instanceof net.minecraft.world.entity.monster.warden.Warden || mob instanceof net.minecraft.world.entity.monster.Ravager) kind=7;
                if(kind==2 && (vis.inspecting!=null ? !vis.inspecting.equals(mob.getUUID()) : vis.inspected.contains(mob.getUUID()) || vis.inspectCooldown>0 || mob.distanceToSqr(p)>16)) continue;
                int rank=kind==1||kind==7?2:kind==2?1:0;
                double dist=mob.distanceToSqr(p);
                if(rank>0 && (rank>priority || rank==priority && dist<best)) {
                    nearest=mob; best=dist; priority=rank; in.reaction=kind;
                }
            }
            if(nearest!=null) {
                in.reactionTarget=v(nearest.position().add(0,nearest.getBbHeight()*.65,0));
                if(vis.fought.contains(nearest.getType()) && (nearest instanceof net.minecraft.world.entity.monster.Enemy || nearest.getTarget()==p)) in.reaction=9;
                in.reactionThreat=nearest instanceof net.minecraft.world.entity.monster.Enemy || nearest.getTarget()==p;
            }
            Vec3 eye=p.getEyePosition(), flat=Vec3.directionFromRotation(0,p.getYRot());
            if(p.hurtTime>=8) {
                in.reaction=6; in.reactionThreat=true;
                if(p.getLastHurtByMob()!=null) in.reactionTarget=v(p.getLastHurtByMob().getEyePosition());
                if(in.reactionTarget==null) in.reactionTarget=v(eye.add(flat.scale(-3)));
            } else if(p.isOnFire() || p.level().getBlockState(p.blockPosition().below()).is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)) {
                in.reaction=8; in.reactionTarget=v(p.position());
            } else if(in.reaction==0 && p.onGround() && p.level().clip(new ClipContext(eye.add(flat.scale(2)),eye.add(flat.scale(2)).add(0,-5,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()==HitResult.Type.MISS) {
                in.reaction=4; in.reactionTarget=v(p.position().add(flat.scale(2)).add(0,-3,0));
            } else if(in.reaction==0 && p.level().getMaxLocalRawBrightness(p.blockPosition())<5) {
                in.reaction=5; in.reactionTarget=v(eye.add(flat.scale(5)));
            }
        }
        if(in.deployed && in.hold==null && in.strike==null && in.zip==null && in.point==null) {
            if(vis.flashTicks>0) vis.flashTicks--;
            for(net.minecraft.world.entity.LightningBolt bolt:p.level().getEntitiesOfClass(net.minecraft.world.entity.LightningBolt.class,p.getBoundingBox().inflate(16))) {
                if(bolt.getId()!=vis.flashId) {vis.flashId=bolt.getId();vis.flashTicks=22;vis.flashAt=v(bolt.position());}
            }
            if(vis.flashTicks>0) {in.reaction=12;in.reactionTarget=vis.flashAt;in.reactionThreat=false;}
            if(vis.blastTicks>0) vis.blastTicks--;
            for(var entry:vis.pendingTnt.entrySet()) {
                if(p.level().getEntity(entry.getKey())==null) {vis.blastAt=entry.getValue();vis.blastTicks=30;}
            }
            vis.pendingTnt.clear();
            for(var tnt:p.level().getEntitiesOfClass(net.minecraft.world.entity.item.PrimedTnt.class,p.getBoundingBox().inflate(12))) {
                if(tnt.getFuse()<=3) vis.pendingTnt.put(tnt.getId(),v(tnt.position()));
            }
            if(vis.blastTicks>0) {in.reaction=11;in.reactionTarget=vis.blastAt;in.reactionThreat=false;}
            if(vis.arrowTicks>0) vis.arrowTicks--;
            for(var arrow:p.level().getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class,p.getBoundingBox().inflate(12))) {
                Vec3 velocity=arrow.getDeltaMovement(), delta=p.getBoundingBox().getCenter().subtract(arrow.position());
                if(arrow.getOwner()==p || velocity.lengthSqr()<.04) continue;
                double time=delta.dot(velocity)/velocity.lengthSqr();
                if(time>0 && time<16 && delta.subtract(velocity.scale(time)).lengthSqr()<1.8 && arrow.getId()!=vis.arrowId) {
                    vis.arrowId=arrow.getId();vis.arrowStyle++;vis.arrowTicks=12;vis.arrowAt=v(arrow.position());break;
                }
            }
            if(vis.arrowTicks>0) {in.reaction=10;in.reactionTarget=vis.arrowAt;in.reactionThreat=false;in.parryAge=12-vis.arrowTicks;in.parryStyle=vis.arrowStyle;}

        }
        if(in.deployed && vis.emergency!=0 && (vis.emergency==2 || in.reaction!=10) && in.hold==null && in.strike==null && in.zip==null && in.point==null) {
            in.reaction=vis.emergency==2?14:13; in.reactionTarget=v(p.getEyePosition().add(vis.emergency==2?new Vec3(0,5,0):p.getLookAngle().scale(3))); in.reactionThreat=vis.emergency==1;
        }
        if(in.reaction==2 && in.reactionTarget!=null) {
            if(vis.inspecting==null) {
                for(net.minecraft.world.entity.animal.Animal a:p.level().getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class,p.getBoundingBox().inflate(5),m->m.isAlive())) {
                    if(v(a.position().add(0,a.getBbHeight()*.65,0)).dist(in.reactionTarget)<.01) {
                        vis.inspecting=a.getUUID(); vis.inspected.add(a.getUUID()); vis.inspectTicks=0; break;
                    }
                }
            }
            if(++vis.inspectTicks>=64 || vis.inspecting==null) {
                in.reaction=0; vis.inspecting=null; vis.inspectCooldown=120;
            }
        } else if(vis.inspecting!=null) {
            vis.inspecting=null; vis.inspectCooldown=120; vis.inspectTicks=0;
        }
        vis.rig.tick(in, terrain(p));
        vis.ticked = true;
        if(vis.clawSoundCooldown>0) vis.clawSoundCooldown--;
        if(vis.stepSoundCooldown>0) vis.stepSoundCooldown--;
        if(in.deployed && in.reactionThreat && !vis.wasThreat) playArmSound("threat",vis.rig.arms[1].tip);
        vis.wasThreat=in.deployed && in.reactionThreat;
        if(in.deployed && vis.rig.extend>.95) for(int i=0;i<4;i++) {
            com.ockarms.core.Tentacle arm=vis.rig.arms[i];
            if(vis.clawSoundCooldown==0 && ((arm.prevOpen<.55 && arm.open>=.55) || (arm.prevOpen>=.55 && arm.open<.55))) {
                playArmSound("claw",arm.tip); vis.clawSoundCooldown=10;
            }
        }
        if(in.walk && vis.rig.impacts>0 && vis.stepSoundCooldown==0) {
            playArmSound("step",vis.rig.impactAt[0]); vis.stepSoundCooldown=12;
        }
        if (vis.grabAge >= 0 && ++vis.grabAge >= 9) vis.grabAge = -1;
        if (vis.releaseAge >= 0 && ++vis.releaseAge >= 9) vis.releaseAge = -1;
        if (vis.strikeAge >= 0 && ++vis.strikeAge >= Rig.STRIKE_TICKS) vis.strikeAge = -1;
        if (vis.throwAge >= 0 && ++vis.throwAge >= Rig.THROW_TICKS) vis.throwAge = -1;

        for (int i = 0; i < vis.rig.impacts; i++) {
            V at = vis.rig.impactAt[i];

            for (int k = 0; k < 5; k++) {
                p.level().addParticle(ParticleTypes.CRIT, at.x(), at.y() + 0.1, at.z(),
                        p.getRandom().nextGaussian() * 0.1, 0.1, p.getRandom().nextGaussian() * 0.1);
            }
        }
    }
    private static void playArmSound(String name,V at) {
        Minecraft.getInstance().getSoundManager().play(new net.minecraft.client.resources.sounds.SimpleSoundInstance(
            new net.minecraft.resources.ResourceLocation(OckArms.ID,name), SoundSource.MASTER,1f,1f,
            net.minecraft.util.RandomSource.create(),false,0,
            net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE,at.x(),at.y(),at.z(),false));
    }
}
