package dev.celineup.core;

import java.util.List;

/** One saved lineup: where to stand, where to look, how to throw, and where it lands. Serialized with Gson. */
public final class Lineup {
    public String id;
    public String map;
    public String name;
    public NadeType type;
    public String side = "";         // T | CT | ""
    public double[] stand;           // feet position to stand at (on the ground)
    public double[] eye;             // eye position at release (differs from stand+eyeHeight for jump/run throws)
    public float yaw, pitch;         // look at release
    public Technique tech = new Technique();
    public double[] v1;              // first-tick velocity the server gave the grenade
    public List<double[]> path;      // server positions of the flight, one per tick
    public double[] end;             // where it took effect (stopped / exploded / first floor contact)
    public String standBlock;        // block under the stand position, for sanity checks against the map
    public String note = "";
    public String author = "";
    public String source = "own";    // own | replay | import
    public long created;
    public boolean hidden;           // kept but not shown in game (managed in the lineup screen)

    public V3 standV() { return V3.of(stand); }
    public V3 endV() { return V3.of(end); }
    public V3 eyeV() { return V3.of(eye); }
    public V3 lookV() { return V3.look(yaw, pitch); }
}
