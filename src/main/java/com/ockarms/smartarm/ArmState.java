package com.ockarms.smartarm;

import com.ockarms.core.V;

/** Tek kolun 20 tikte bir guncellenen durumu. */
public final class ArmState {
    public enum Mode { HOVER, PLANTED, STEPPING }

    Mode mode = Mode.HOVER;
    V tip = V.ZERO, prevTip = V.ZERO;
    V normal = V.UP, prevNormal = V.UP;
    V from = V.ZERO, to = V.ZERO, toNormal = V.UP;
    int stepTick;
    boolean ready;

    public Mode mode() { return mode; }
    public V tip() { return tip; }
}
