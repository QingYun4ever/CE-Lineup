package dev.celineup.core;

/** Local player state for one client tick. */
public record PlayerSnap(long tick, long ms, V3 pos, double eyeHeight, float yaw, float pitch, V3 vel,
                         boolean onGround, boolean crouch, boolean sprint, boolean jumpKey,
                         boolean attackKey, boolean useKey, NadeType held) {
    public V3 eye() { return new V3(pos.x(), pos.y() + eyeHeight, pos.z()); }
    public V3 look() { return V3.look(yaw, pitch); }
}
