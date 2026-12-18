package dev.celineup.core;

import java.util.ArrayList;
import java.util.List;

/** A grenade flight seen on the client, and (if it was ours) the player state when it was thrown. */
public final class ThrowRecord {
    public NadeType type;
    public int entityId;
    public long startMs;
    public V3 spawn;                         // where the server spawned it (the thrower's eye)
    public final List<V3> path = new ArrayList<>(); // server positions, one per tick (spawn excluded)
    public boolean ended;
    public V3 end;
    public boolean firstFloorHit;            // for GROUND types: path end is the floor contact
    // own throws only
    public boolean own;
    public PlayerSnap snap;                  // player state at release
    public PlayerSnap lastGround;            // last on-ground state before release (stand spot for jump throws)
    public String button = "";               // mouse buttons held just before release: left | right | both

    /** Physics origin and first velocity, reconstructed from the second step (the first step starts at the hand). */
    public V3 v1() {
        if (path.size() < 2) return path.isEmpty() || spawn == null ? null : path.get(0).sub(spawn);
        V3 v2 = path.get(1).sub(path.get(0));
        return new V3(v2.x() / Physics.DRAG, (v2.y() + Physics.GRAVITY) / Physics.DRAG, v2.z() / Physics.DRAG);
    }

    public V3 origin() {
        V3 v = v1();
        return v == null || path.isEmpty() ? spawn : path.get(0).sub(v);
    }
}
