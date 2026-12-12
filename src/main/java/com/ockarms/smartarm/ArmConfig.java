package com.ockarms.smartarm;

/** Tum ayar sayilari tek yerde. Uzunluklar blok, sureler tik (1/20 sn). */
public final class ArmConfig {
    public static final int ARMS = 4;          // 0 sol ust, 1 sag ust, 2 sol alt, 3 sag alt
    public static final int SEGMENTS = 12;
    public static final double MAX_LENGTH = 10.0;
    public static final double MIN_LENGTH = 0.2;
    public static final double MAX_BEND = Math.toRadians(42);
    public static final int IK_ITERATIONS = 10;
    public static final double SCAN_RADIUS = 5.0;
    public static final double STEP_TRIGGER = 1.8;
    public static final int STEP_TICKS = 6;
    private ArmConfig() {}
}
