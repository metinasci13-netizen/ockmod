package com.ockarms.core;

public interface Terrain {
    record Hit(V pos, V normal) {}
    /** Ilk carpilan blok yuzeyi, yoksa null. */
    Hit ray(V from, V to);
}
