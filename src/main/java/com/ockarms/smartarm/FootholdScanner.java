package com.ockarms.smartarm;

import com.ockarms.core.Terrain;
import com.ockarms.core.V;
import java.util.ArrayList;
import java.util.List;

/** Oyuncunun etrafindaki kati yuzeyleri isinlarla tarar ve her kol icin en iyi tutunma noktasini secer. */
public final class FootholdScanner {
    private static final V[] DIRECTIONS = fibonacci(64);

    private static V[] fibonacci(int count) {
        V[] dirs = new V[count];
        for (int i = 0; i < count; i++) {
            double y = 1 - 2 * (i + 0.5) / count;
            double r = Math.sqrt(1 - y * y), a = i * 2.399963229728653;
            dirs[i] = new V(Math.cos(a) * r, y, Math.sin(a) * r);
        }
        return dirs;
    }

    public List<Terrain.Hit> scan(Terrain world, V center) {
        List<Terrain.Hit> hits = new ArrayList<>();
        for (V dir : DIRECTIONS) {
            Terrain.Hit h = world.ray(center, center.add(dir.mul(ArmConfig.SCAN_RADIUS)));
            if (h != null) hits.add(h);
        }
        return hits;
    }

    /**
     * @param ideal kolun basmak istedigi yer
     * @param side  kolun kendi tarafi (capraz gecisleri cezalandirmak icin)
     * @param taken diger kollarin tuttugu noktalar
     */
    public Terrain.Hit choose(Terrain world, V center, V ideal, V side, List<V> taken) {
        List<Terrain.Hit> candidates = scan(world, center);
        // Tam istenen noktaya dogrudan isinlar: daha hassas adim
        Terrain.Hit down = world.ray(ideal.add(V.UP.mul(1.5)), ideal.sub(V.UP.mul(4)));
        Terrain.Hit straight = world.ray(center, center.add(ideal.sub(center).mul(1.4)));
        if (down != null) candidates.add(down);
        if (straight != null) candidates.add(straight);

        Terrain.Hit best = null;
        double bestScore = Double.MAX_VALUE;
        for (Terrain.Hit h : candidates) {
            if (center.dist(h.pos()) > ArmConfig.SCAN_RADIUS + 0.5) continue;
            double score = h.pos().dist(ideal);
            if (h.pos().sub(center).dot(side) < 0) score += 4;
            for (V other : taken) if (other.dist(h.pos()) < 1.4) score += 3;
            if (score < bestScore) {
                bestScore = score;
                best = h;
            }
        }
        return best;
    }
}
