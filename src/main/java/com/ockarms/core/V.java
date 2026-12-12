package com.ockarms.core;

public record V(double x, double y, double z) {
    public static final V ZERO = new V(0, 0, 0);
    public static final V UP = new V(0, 1, 0);
    public V add(V o) { return new V(x + o.x, y + o.y, z + o.z); }
    public V sub(V o) { return new V(x - o.x, y - o.y, z - o.z); }
    public V mul(double s) { return new V(x * s, y * s, z * s); }
    public double dot(V o) { return x * o.x + y * o.y + z * o.z; }
    public V cross(V o) { return new V(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x); }
    public double len() { return Math.sqrt(dot(this)); }
    public double dist(V o) { return sub(o).len(); }
    public V norm() { double l = len(); return l < 1e-7 ? UP : mul(1 / l); }
    public V lerp(V o, double t) { return add(o.sub(this).mul(t)); }
}
