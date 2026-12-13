package com.ockarms;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = OckArms.ID)
public final class ServerLogic {
    private static final double GRAB_RANGE = 14, STRIKE_RANGE = 9;

    private static final class Data {
        boolean deployed, walk, autoOpened, previousWalk, rescueLatched;
        float lastRescueHealth=Float.MAX_VALUE;
        int emergency, safeTicks, rescueCooldown, rescueTicks;
        Vec3 zip, holdEye, holdLook, emptyTarget;
        boolean emptyGrab;
        int holdViewTick = -100;
        int grabDelay, clawMask, manualMask, bladeMask, strikeArm, strikeMode, holdMask, attackMask;
        Entity held, held2, strike, thrown;
        int holdMask2, slamTimer=-1, radialCooldown;
        boolean held2NoGravity, held2NoAi;
        boolean heldNoGravity, heldNoAi;
        double holdDistance = 2.5;
        int strikeSeq, throwSeq, strikeTimer = -1, throwTimer = -1, thrownTimer;
        final Set<Integer> thrownHit = new HashSet<>();
    }

    private static final Map<UUID, Data> ALL = new HashMap<>();

    private static Data data(Player p) {
        return ALL.computeIfAbsent(p.getUUID(), k -> new Data());
    }

    static void move(ServerPlayer p, boolean deployed, boolean walk, Vec3 zip) {
        if (!HarnessItem.wearing(p)) return;
        Data d = data(p);
        if(d.emergency!=0 && deployed && !walk) {sync(p,d);return;}
        if(d.emergency!=0 && !deployed) {d.rescueLatched=true;}
        if(d.deployed!=deployed || d.walk!=walk || !java.util.Objects.equals(d.zip,zip)) {
            d.autoOpened=false; d.emergency=0; d.rescueCooldown=600;
        }
        d.deployed = deployed;
        if (!deployed) { release(d); d.bladeMask=0; d.manualMask=0; d.clawMask=0; }
        d.walk = walk;
        d.zip = zip != null && zip.distanceTo(p.getEyePosition()) <= 14.1 ? zip : null;
        sync(p, d);
    }

    static void holdView(ServerPlayer p, Vec3 eye, Vec3 look) {
        Data d = data(p);
        if (!HarnessItem.wearing(p) || !d.deployed || !d.walk || d.held == null || eye == null || look == null) return;
        if (!Double.isFinite(eye.lengthSqr()) || !Double.isFinite(look.lengthSqr()) || look.lengthSqr() < 0.9 || look.lengthSqr() > 1.1) return;
        Vec3 serverEye = p.getEyePosition();
        if (eye.distanceTo(serverEye) > 2.0) return;
        d.holdEye = eye;
        d.holdLook = look.normalize();
        d.holdViewTick = p.tickCount;
    }

    static void action(ServerPlayer p, int type) {
        if (!HarnessItem.wearing(p) || p.isSpectator()) return;
        Data d = data(p);
        if (!d.deployed) return;
        if(d.strikeTimer>=0 && d.strikeMode==4) return;
        if(type==6){
            if(d.radialCooldown>0 || d.walk || d.zip!=null || d.held!=null || d.strikeTimer>=0)return;
            d.radialCooldown=80;d.strikeMode=4;d.attackMask=15;d.strikeTimer=0;d.strikeSeq++;d.strike=null;d.emptyTarget=p.position().add(0,1,0);d.emptyGrab=false;
            sound(p,SoundEvents.PISTON_CONTRACT,.7f);sync(p,d);return;
        }
        if (type >= 10 && type < 18) {
            int arm=(type-10)%4, bit=1<<arm;
            if(type<14) { d.manualMask|=bit; d.clawMask^=bit; }
            else d.bladeMask^=bit;
            sound(p,SoundEvents.PISTON_CONTRACT,1.5f);
        } else if ((type == Net.GRAB || (type>=30 && type<34))) {
            if (d.held != null) { Entity aim=aimedEntity(p,GRAB_RANGE,true); if(d.held2==null && aim!=null && aim!=d.held) grabSecond(p,d,aim); else {release(d); sound(p, SoundEvents.PISTON_EXTEND, 1.5f);} }
            else { grab(p, d, type>=30?type-30:1); if (d.held == null && d.strikeTimer < 0) { d.strikeArm=type>=30?type-30:1; d.attackMask=1<<d.strikeArm; d.strikeMode=0; emptyAction(p, d, true); } }
        } else if ((type == Net.GRAB_NEAR || type == Net.GRAB_FAR) && d.held != null) {
            d.holdDistance = Math.max(1.5, Math.min(12.0, d.holdDistance + (type == Net.GRAB_NEAR ? -0.5 : 0.5)));
        } else if(type==5 && d.held!=null && d.slamTimer<0 && d.throwTimer<0) { d.slamTimer=0; }
        else if (type == Net.THROW && d.held != null && d.throwTimer < 0) {
            d.throwTimer = 0;
            d.throwSeq++;
            sound(p, SoundEvents.PISTON_CONTRACT, 0.6f);
        } else if ((type == Net.STRIKE || (type>=20 && type<28)) && d.strikeTimer < 0) {
            int arm=-1, mask=0;
            for(int k=0;k<4;k++) { int a=(d.strikeSeq+k)%4; if(freeArm(p,d,a)) { if(arm<0) arm=a; mask|=1<<a; } }
            if(arm<0) return;
            d.strikeArm=arm; d.strikeMode=d.strikeSeq%4;
            d.attackMask=1<<arm;
            if(d.strikeMode==2 || d.strikeMode==3) {
                int other=mask & ~(1<<arm);
                if(other!=0) d.attackMask|=Integer.lowestOneBit(other);
            }
            Entity t = aimedEntity(p, STRIKE_RANGE);
            if (t == null) { emptyAction(p, d, false); sync(p, d); return; }
            d.emptyTarget = null; d.emptyGrab = false;
            d.strike = t;
            d.strikeTimer = 0;
            d.strikeSeq++;
            sound(p, SoundEvents.PISTON_EXTEND, 1.4f);
        }
        sync(p, d);
    }

    private static boolean freeArm(ServerPlayer p,Data d,int arm) {
        if(d.zip!=null && arm<2) return false;
        if(((d.held!=null?d.holdMask:0)|(d.held2!=null?d.holdMask2:0))!=0 && (((d.held!=null?d.holdMask:0)|(d.held2!=null?d.holdMask2:0))&(1<<arm))!=0) return false;
        if(d.walk) {
            if(arm>=2) return false;
            Vec3 chest=p.position().add(0,1.1,0);
            Vec3 forward=Vec3.directionFromRotation(0,p.yBodyRot);
            if(p.level().clip(new ClipContext(chest,chest.add(forward.scale(1.8)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()!=HitResult.Type.MISS) return false;
            if(p.level().clip(new ClipContext(chest,chest.add(0,-14,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()==HitResult.Type.MISS) return false;
        }
        return true;
    }

    private static void emptyAction(ServerPlayer p, Data d, boolean grab) {
        Vec3 eye = p.getEyePosition(), end = eye.add(p.getLookAngle().scale(grab ? 5 : 7));
        HitResult hit = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        d.emptyTarget = hit.getType() == HitResult.Type.MISS ? end : hit.getLocation().subtract(p.getLookAngle().scale(0.2));
        d.emptyGrab = grab; d.strike = null; d.strikeTimer = 0; d.strikeSeq++;
        sound(p, SoundEvents.PISTON_EXTEND, 1.4f);
    }

    private static Entity aimedEntity(ServerPlayer p, double range) {
        return aimedEntity(p, range, false);
    }

    private static Entity aimedEntity(ServerPlayer p, double range, boolean mobsOnly) {
        Vec3 from = p.getEyePosition(), dir = p.getLookAngle();
        Vec3 to = from.add(dir.scale(range));
        HitResult wall = p.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (wall.getType() != HitResult.Type.MISS) to = wall.getLocation();
        AABB box = p.getBoundingBox().expandTowards(dir.scale(range)).inflate(1.5);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(p, from, to, box,
                e -> !e.isSpectator() && e != p && (mobsOnly ? e instanceof net.minecraft.world.entity.Mob && e.isAlive() : (e.isPickable() || e instanceof ItemEntity)), range * range);
        return hit == null ? null : hit.getEntity();
    }

    private static boolean mayHarm(ServerPlayer p, Entity e) {
        return !(e instanceof Player other) || p.canHarmPlayer(other);
    }

    private static void grab(ServerPlayer p, Data d, int arm) {
        if(!freeArm(p,d,arm)) return;
        Entity e = aimedEntity(p, GRAB_RANGE, true);
        if (e == null || e.getBbWidth() > 3 || e.getBbHeight() > 4) return;
        for (Data other : ALL.values()) if (other.held == e || other.held2 == e) return;
        d.holdDistance = 2.5;
        e.stopRiding();
        int mask=1<<arm;
        if(e.getBbWidth()>1.1) { int other=arm^1; if(!freeArm(p,d,other)) return; mask|=1<<other; }
        d.holdMask=mask;
        d.held = e;
        d.grabDelay = 5;
        d.heldNoGravity = e.isNoGravity();
        if (e instanceof net.minecraft.world.entity.Mob mob) { d.heldNoAi = mob.isNoAi(); mob.setNoAi(true); }
        e.setNoGravity(true);
        sound(p, SoundEvents.PISTON_CONTRACT, 1.2f);
    }

    private static void grabSecond(ServerPlayer p,Data d,Entity e) {
        if(e.getBbWidth()>1.1 || e.getBbHeight()>4) return;
        for(Data other:ALL.values()) if(other.held==e||other.held2==e)return;
        for(int i=0;i<4;i++) if(freeArm(p,d,i)) {
            d.held2=e; d.holdMask2=1<<i; d.held2NoGravity=e.isNoGravity();
            if(e instanceof net.minecraft.world.entity.Mob m){d.held2NoAi=m.isNoAi();m.setNoAi(true);}
            e.stopRiding();e.setNoGravity(true);return;
        }
    }
    private static void releaseSecond(Data d){
        if(d.held2!=null)d.held2.setNoGravity(d.held2NoGravity);
        if(d.held2 instanceof net.minecraft.world.entity.Mob m)m.setNoAi(d.held2NoAi);
        d.held2=null;d.holdMask2=0;
    }
    private static void release(Data d) {
        releaseSecond(d);d.slamTimer=-1;
        if (d.held != null) d.held.setNoGravity(d.heldNoGravity);
        if (d.held instanceof net.minecraft.world.entity.Mob mob) mob.setNoAi(d.heldNoAi);
        d.held = null;
        d.grabDelay = 0;
        d.holdEye = d.holdLook = null;
        d.throwTimer = -1;
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent ev) {
        if (ev.phase != TickEvent.Phase.END || !(ev.player instanceof ServerPlayer p)) return;
        Data d = data(p);
        boolean worn = HarnessItem.wearing(p);
        if (worn) p.resetFallDistance();
        boolean changed = emergency(p,d,worn);
        if(worn && d.deployed && p.isAlive() && !p.isSpectator()) defendArrows(p);

        if (d.held != null) {
            Entity e = d.held;
            if (!worn || !p.isAlive() || !e.isAlive() || e.level() != p.level() || e.distanceTo(p) > 24) {
                release(d);
                changed = true;
            } else {
                if (d.grabDelay > 0) {
                    e.setDeltaMovement(Vec3.ZERO);
                    if (--d.grabDelay == 0) sound(p, SoundEvents.IRON_GOLEM_ATTACK, 1.5f);
                } else if(d.slamTimer<0) hold(p, d, e);
                if(d.held2!=null && (!d.held2.isAlive() || d.held2.level()!=p.level() || d.held2.distanceTo(p)>24)){releaseSecond(d);changed=true;}
                if(d.held2!=null && d.slamTimer<0) hold(p,d,d.held2);
                if(d.slamTimer>=0){int t=++d.slamTimer; slam(p,d,e,t);if(d.held2!=null)slam(p,d,d.held2,t);if(t>=12){release(d);changed=true;}}
                if (d.throwTimer >= 0 && ++d.throwTimer >= 7) {
                    fling(p, d, e);
                    changed = true;
                }
            }
        }
        if(d.radialCooldown>0)d.radialCooldown--;
        if (d.strikeTimer >= 0) {
            d.strikeTimer++;
            if(d.strikeMode==4 && d.strikeTimer==9 && worn && d.deployed && !d.walk) radial(p);
            Entity t = d.strike;
            if (d.strikeTimer == (d.strikeMode>=2?9:6) && worn && d.deployed && t != null && t.isAlive() && t.level()==p.level() && t.distanceTo(p) < STRIKE_RANGE + 1 && mayHarm(p, t) && p.hasLineOfSight(t) && freeArm(p,d,d.strikeArm)) {
                t.hurt(p.damageSources().playerAttack(p), d.strikeMode>=2?17f:(d.bladeMask&d.attackMask)!=0?13f:9f);
                if (t!=d.held && t!=d.held2 && t instanceof LivingEntity l) {
                    Vec3 away = p.position().subtract(t.position());
                    l.knockback(d.strikeMode>=2?2.8:1.4, away.x, away.z);
                    l.hurtMarked = true;
                }
                sound(p, SoundEvents.IRON_GOLEM_ATTACK, 1f);
            }
            if (d.strikeTimer >= 18) {
                d.strikeTimer = -1;
                d.strike = null;
                d.emptyTarget = null; d.emptyGrab = false;
                changed = true;
            }
        }
        if (d.thrown != null) impact(p, d);
        if (changed || (worn && p.tickCount % 20 == 0)) sync(p, d);
    }

    private static void radial(ServerPlayer p){
        for(var e:p.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class,p.getBoundingBox().inflate(7,3,7),m->m.isAlive() && (m instanceof net.minecraft.world.entity.monster.Enemy || m.getTarget()==p))){
            Vec3 delta=e.position().subtract(p.position()); double dist=Math.sqrt(delta.x*delta.x+delta.z*delta.z);if(dist>7 || !p.hasLineOfSight(e))continue;
            Vec3 away=dist<.01?p.getLookAngle():new Vec3(delta.x,0,delta.z).normalize();e.hurt(p.damageSources().playerAttack(p),10f);e.setDeltaMovement(away.scale(2.1).add(0,.85,0));e.hurtMarked=true;e.hasImpulse=true;
        }
        ServerLevel level=(ServerLevel)p.level();for(int i=0;i<48;i++){double a=i*Math.PI/24;level.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD,p.getX()+Math.cos(a)*5,p.getY()+1.2,p.getZ()+Math.sin(a)*5,2,.18,.15,.18,.08);}
        sound(p,SoundEvents.IRON_GOLEM_ATTACK,.65f);
    }
    private static void hold(ServerPlayer p, Data d, Entity e) {
        Vec3 eye = p.getEyePosition();
        double distance = Math.max(d.holdDistance, 0.8 + e.getBbWidth() * 0.5);
        Vec3 direction = p.getLookAngle().normalize();
        if (d.walk && d.holdEye != null && p.tickCount - d.holdViewTick <= 5) {
            eye = d.holdEye;
            direction = d.holdLook;
        }
        Vec3 center = eye.add(direction.scale(distance));
        if(d.held2!=null){Vec3 side=new Vec3(-direction.z,0,direction.x).normalize();center=center.add(side.scale((e==d.held2?1:-1)*(d.held.getBbWidth()+d.held2.getBbWidth()+.5)*.5));}
        HitResult wall = p.level().clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (wall.getType() != HitResult.Type.MISS) center = eye.add(direction.scale(Math.max(0.5, eye.distanceTo(wall.getLocation()) - e.getBbWidth() * 0.5)));
        Vec3 want = center.subtract(0, e.getBbHeight() * 0.5, 0);
        Vec3 next = e.position().lerp(want, 0.8);
        e.resetFallDistance();
        if (e instanceof FallingBlockEntity b) b.time = 1;
        if (e instanceof ServerPlayer other) {
            other.setDeltaMovement(want.subtract(other.position()).scale(0.35));
            other.hurtMarked = true;
        } else {
            e.teleportTo(next.x, next.y, next.z);
            ((ServerLevel)p.level()).getChunkSource().broadcast(e, new net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket(e));
            e.setNoGravity(true);
            e.hurtMarked = true;
            e.setDeltaMovement(Vec3.ZERO);
            e.hasImpulse = true;
        }
    }

    private static void slam(ServerPlayer p,Data d,Entity e,int t){
        Vec3 flat=Vec3.directionFromRotation(0,p.getYRot());
        Vec3 side=new Vec3(-flat.z,0,flat.x);
        Vec3 base=p.position().add(flat.scale(2.5)).add(side.scale(d.held2==null?0:e==d.held2?1.2:-1.2));
        Vec3 high=base.add(0,4,0);
        HitResult floor=p.level().clip(new ClipContext(high,base.add(0,-12,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
        Vec3 low=floor.getType()==HitResult.Type.BLOCK?floor.getLocation().add(0,.05,0):base;
        Vec3 want=t<=6?e.position().lerp(high,.45):high.lerp(low,Math.min(1,(t-6)/6.0));
        if(p.level().noCollision(e,e.getBoundingBox().move(want.subtract(e.position())))){e.teleportTo(want.x,want.y,want.z);e.setDeltaMovement(Vec3.ZERO);}
        if(t==12 && floor.getType()==HitResult.Type.BLOCK && e.position().distanceTo(low)<1.5){e.hurt(p.damageSources().playerAttack(p),18f);sound(p,SoundEvents.IRON_GOLEM_ATTACK,.65f);}
    }
    private static void fling(ServerPlayer p, Data d, Entity e) {
        Entity second=d.held2;
        release(d);
        if(second!=null){second.setDeltaMovement(p.getLookAngle().scale(2.4).add(0,.15,0));second.hurtMarked=true;}
        e.setDeltaMovement(p.getLookAngle().scale(2.4).add(0, 0.15, 0));
        e.hasImpulse = true;
        e.hurtMarked = true;
        if (e instanceof FallingBlockEntity b) b.setHurtsEntities(2f, 40);
        d.thrown = e;
        d.thrownTimer = 40;
        d.thrownHit.clear();
        sound(p, SoundEvents.TRIDENT_THROW, 0.8f);
    }

    private static void impact(ServerPlayer p, Data d) {
        Entity e = d.thrown;
        if (--d.thrownTimer <= 0 || !e.isAlive()) {
            d.thrown = null;
            return;
        }
        for (Entity other : e.level().getEntities(e, e.getBoundingBox().inflate(0.5))) {
            if (other != p && other instanceof LivingEntity && mayHarm(p, other) && d.thrownHit.add(other.getId())) {
                other.hurt(p.damageSources().playerAttack(p), 8f);
            }
        }
        if (d.thrownTimer < 38 && (e.horizontalCollision || e.verticalCollision)) {
            if (e instanceof LivingEntity && mayHarm(p, e)) e.hurt(p.damageSources().flyIntoWall(), 7f);
            d.thrown = null;
        }
    }

    private static void sync(ServerPlayer p, Data d) {
        Net.broadcast(p, new Net.State(p.getId(), d.deployed, d.walk, d.zip,
                d.held == null ? -1 : d.held.getId(), d.strike == null ? -1 : d.strike.getId(),
                d.strikeSeq, d.throwSeq, d.emptyTarget, d.emptyGrab, d.clawMask, d.manualMask, d.bladeMask, d.strikeArm, d.strikeMode, d.holdMask, d.attackMask, d.emergency, d.held2==null?-1:d.held2.getId(),d.holdMask2));
    }

    private static void sound(ServerPlayer p, net.minecraft.sounds.SoundEvent s, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, 0.8f, pitch);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        Data d = ALL.remove(e.getEntity().getUUID());
        if (d != null) release(d);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent e) {
        ALL.clear();
    }
    private static void deflect(ServerPlayer p, net.minecraft.world.entity.projectile.AbstractArrow a) {
        Vec3 v=a.getDeltaMovement();
        Vec3 side=new Vec3(-v.z,0,v.x).normalize().scale((a.getId()%2==0?1:-1)*1.4);
        a.setDeltaMovement(side.add(0,.35,0).subtract(v.scale(.35)));
        a.hurtMarked=true;
        a.hasImpulse=true;
    }
    private static void defendArrows(ServerPlayer p) {
        for(var a:p.level().getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class,p.getBoundingBox().inflate(5))) {
            Vec3 v=a.getDeltaMovement(), delta=p.getBoundingBox().getCenter().subtract(a.position());
            if(a.getOwner()==p || v.lengthSqr()<.04) continue;
            double t=delta.dot(v)/v.lengthSqr();
            if(t>=0 && t<=1.8 && delta.subtract(v.scale(t)).lengthSqr()<1.5 && p.hasLineOfSight(a)) deflect(p,a);
        }
    }
    @SubscribeEvent
    public static void arrowImpact(net.minecraftforge.event.entity.ProjectileImpactEvent e) {
        if(e.getProjectile() instanceof net.minecraft.world.entity.projectile.AbstractArrow a && e.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() instanceof ServerPlayer p && HarnessItem.wearing(p) && data(p).deployed && a.getOwner()!=p) {
            e.setCanceled(true); deflect(p,a);
        }
    }
    private static boolean emergency(ServerPlayer p, Data d, boolean worn) {
        int old=d.emergency; boolean was=d.deployed, wasWalk=d.walk;
        if(d.rescueCooldown>0) d.rescueCooldown--;
        if(!worn || !p.isAlive() || p.isSpectator() || p.getAbilities().flying || p.isPassenger()) {
            if(d.autoOpened) d.deployed=false;
            d.autoOpened=false; d.emergency=0; d.rescueLatched=false; d.safeTicks=0; d.rescueTicks=0;
            return old!=0 || was!=d.deployed;
        }
        boolean wet=p.isInWater() || p.isEyeInFluid(net.minecraft.tags.FluidTags.WATER);
        boolean drowning=wet && p.getAirSupply()<=60;
        boolean critical=p.getHealth()<=6;
        boolean newDamage=p.getHealth()<d.lastRescueHealth;
        d.lastRescueHealth=p.getHealth();
        if(!critical && !drowning) d.rescueLatched=false;
        if(d.emergency==0 && (wet && (critical || drowning) || critical && (!d.rescueLatched || newDamage))) {
            d.autoOpened=!d.deployed; d.previousWalk=d.walk; d.deployed=true; d.walk=true; d.zip=null;
            d.emergency=wet?2:1; d.safeTicks=0; d.rescueTicks=0; d.rescueLatched=true;
        }
        if(d.emergency!=0) {
            d.rescueTicks++;
            int mode=wet?2:1;
            if(mode!=d.emergency) {d.emergency=mode;d.safeTicks=0;}
            if(wet) {
                Vec3 v=p.getDeltaMovement();
                p.setDeltaMovement(v.x,Math.max(v.y,.85),v.z); p.hurtMarked=true; d.safeTicks=0;
            } else {
                boolean threat=!p.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class,p.getBoundingBox().inflate(16),m->m.isAlive() && (m instanceof net.minecraft.world.entity.monster.Enemy || m.getTarget()==p) && (Math.abs(m.getY()-p.getY())<4.5 || m instanceof net.minecraft.world.entity.monster.RangedAttackMob && m.hasLineOfSight(p) || m instanceof net.minecraft.world.entity.FlyingMob)).isEmpty();
                if(p.isInWater() || threat || p.hurtTime>0 || d.rescueTicks<10) d.safeTicks=0;
                else d.safeTicks++;
            }
            if(d.safeTicks>=20) {
                d.emergency=0; d.rescueCooldown=600; d.walk=d.previousWalk;
                if(d.autoOpened) {d.deployed=false;d.walk=false;d.zip=null;release(d);}
                d.autoOpened=false;
            }
        }
        return old!=d.emergency || was!=d.deployed || wasWalk!=d.walk;
    }
}
