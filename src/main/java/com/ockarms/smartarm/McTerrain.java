package com.ockarms.smartarm;

import com.ockarms.core.Terrain;
import com.ockarms.core.V;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Minecraft dunyasinda isin izleme. */
public record McTerrain(Entity owner) implements Terrain {
    @Override
    public Hit ray(V from, V to) {
        BlockHitResult h = owner.level().clip(new ClipContext(
                new Vec3(from.x(), from.y(), from.z()), new Vec3(to.x(), to.y(), to.z()),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        if (h.getType() != HitResult.Type.BLOCK) return null;
        Vec3 p = h.getLocation();
        var n = h.getDirection().getNormal();
        return new Hit(new V(p.x, p.y, p.z), new V(n.getX(), n.getY(), n.getZ()));
    }
}
