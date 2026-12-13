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
        boolean deployed, walk;
        Vec3 zip, holdEye, holdLook, emptyTarget;
        boolean emptyGrab;
        int holdViewTick = -100;
        int grabDelay, struggleTicks, resistSeq;
        final int[] grip = {6,6}, repair = {0,0};
        Entity held, strike, thrown;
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
        d.deployed = deployed;
        if (!deployed) release(d);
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
        if (type == Net.GRAB) {
            if (d.held != null) { release(d); sound(p, SoundEvents.PISTON_EXTEND, 1.5f); }
            else if (d.repair[1] == 0) { grab(p, d); if (d.held == null && d.strikeTimer < 0) emptyAction(p, d, true); }
        } else if ((type == Net.GRAB_NEAR || type == Net.GRAB_FAR) && d.held != null) {
            d.holdDistance = Math.max(1.5, Math.min(12.0, d.holdDistance + (type == Net.GRAB_NEAR ? -0.5 : 0.5)));
        } else if (type == Net.THROW && d.held != null && d.throwTimer < 0) {
            d.throwTimer = 0;
            d.throwSeq++;
            sound(p, SoundEvents.PISTON_CONTRACT, 0.6f);
        } else if (type == Net.STRIKE && d.strikeTimer < 0) {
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

    private static void grab(ServerPlayer p, Data d) {
        Entity e = aimedEntity(p, GRAB_RANGE, true);
        if (e == null || e.getBbWidth() > 3 || e.getBbHeight() > 4) return;
        if (e.getBbWidth() > 1.1 && d.repair[0] > 0) return;
        for (Data other : ALL.values()) if (other.held == e) return;
        d.holdDistance = 2.5;
        e.stopRiding();
        d.held = e;
        d.grabDelay = 5;
        d.struggleTicks = 0;
        d.heldNoGravity = e.isNoGravity();
        if (e instanceof net.minecraft.world.entity.Mob mob) { d.heldNoAi = mob.isNoAi(); mob.setNoAi(true); }
        e.setNoGravity(true);
        sound(p, SoundEvents.PISTON_CONTRACT, 1.2f);
    }

    private static void release(Data d) {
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
        boolean changed = false;
        for (int i=0;i<2;i++) if (d.repair[i]>0 && --d.repair[i]==0) { d.grip[i]=6; changed=true; }

        if (d.held != null) {
            Entity e = d.held;
            if (!worn || !p.isAlive() || !e.isAlive() || e.level() != p.level() || e.distanceTo(p) > 24) {
                release(d);
                changed = true;
            } else {
                if (d.grabDelay > 0) {
                    e.setDeltaMovement(Vec3.ZERO);
                    if (--d.grabDelay == 0) sound(p, SoundEvents.IRON_GOLEM_ATTACK, 1.5f);
                } else {
                    hold(p, d, e);
                    if (d.throwTimer < 0 && resist(p,d,e)) changed=true;
                }
                if (d.held != null && d.throwTimer >= 0 && ++d.throwTimer >= 7) {
                    fling(p, d, e);
                    changed = true;
                }
            }
        }
        if (d.strikeTimer >= 0) {
            d.strikeTimer++;
            Entity t = d.strike;
            if (d.strikeTimer == 6 && t != null && t.isAlive() && t.distanceTo(p) < STRIKE_RANGE + 2 && mayHarm(p, t)) {
                t.hurt(p.damageSources().playerAttack(p), 9f);
                if (t instanceof LivingEntity l) {
                    Vec3 away = p.position().subtract(t.position());
                    l.knockback(1.4, away.x, away.z);
                    l.hurtMarked = true;
                }
                sound(p, SoundEvents.IRON_GOLEM_ATTACK, 1f);
            }
            if (d.strikeTimer >= 14) {
                d.strikeTimer = -1;
                d.strike = null;
                d.emptyTarget = null; d.emptyGrab = false;
                changed = true;
            }
        }
        if (d.thrown != null) impact(p, d);
        if (changed || (worn && p.tickCount % 20 == 0)) sync(p, d);
    }

    private static boolean resist(ServerPlayer p, Data d, Entity e) {
        if (d.heldNoAi || p.isCreative() || p.level().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL) return false;
        boolean strong=e instanceof net.minecraft.world.entity.animal.IronGolem || e instanceof net.minecraft.world.entity.monster.Ravager;
        boolean hostile=e instanceof net.minecraft.world.entity.monster.Enemy;
        if (!strong && !hostile) return false;
        int interval=strong?24:55;
        if (++d.struggleTicks < interval) return false;
        d.struggleTicks=0;
        int arm=e.getBbWidth()>1.1 ? (d.resistSeq%2) : 1;
        d.resistSeq++;
        d.grip[arm]=Math.max(0,d.grip[arm]-(strong?3:1));
        Vec3 at=e.position().add(0,e.getBbHeight()*.6,0);
        ((ServerLevel)p.level()).sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK,at.x,at.y,at.z,10,.25,.25,.25,.12);
        sound(p,SoundEvents.IRON_GOLEM_ATTACK,1.6f);
        if(d.grip[arm]==0) {
            d.repair[arm]=100;
            release(d);
            e.setDeltaMovement(p.getLookAngle().scale(.25).add(0,.08,0));
            e.hurtMarked=true;
            sound(p,SoundEvents.PISTON_EXTEND,.7f);
        }
        return true;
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

    private static void fling(ServerPlayer p, Data d, Entity e) {
        release(d);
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
                d.strikeSeq, d.throwSeq, d.emptyTarget, d.emptyGrab, d.grip[0], d.grip[1], d.repair[0], d.repair[1], d.resistSeq));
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
}
