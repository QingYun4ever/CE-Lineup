package dev.celineup.core;

/**
 * CounterEmber grenades. The server marks its items with custom_data PublicBukkitValues."embercore:item_id";
 * a thrown grenade is an item_display carrying the same item.
 */
public enum NadeType {
    SMOKE("smoke_grenade", "烟雾弹", "烟", 0xFFE6E6E6, End.STOP),
    FLASH("flashbang", "闪光弹", "闪", 0xFF79D7FF, End.FUSE),
    HE("grenade", "手雷", "雷", 0xFFFF5A4E, End.FUSE),
    MOLOTOV("molotov", "燃烧瓶", "火", 0xFFFF9A2E, End.GROUND),
    INCENDIARY("incendiary_grenade", "燃烧弹", "火", 0xFFFFC048, End.STOP),
    DECOY("decoy_grenade", "诱饵弹", "诱", 0xFF8BE07A, End.STOP);

    /** How the grenade ends its flight: when it stops rolling, after a fuse, or on its first floor contact. */
    public enum End { STOP, FUSE, GROUND }

    public final String itemId;
    public final String zh;
    public final String shortZh;
    public final int color;
    public final End end;

    NadeType(String itemId, String zh, String shortZh, int color, End end) {
        this.itemId = itemId;
        this.zh = zh;
        this.shortZh = shortZh;
        this.color = color;
        this.end = end;
    }

    public static NadeType byItemId(String id) {
        if (id == null) return null;
        for (NadeType t : values()) if (t.itemId.equals(id)) return t;
        return null;
    }

    /** Fallback when only the display name is known. */
    public static NadeType byName(String name) {
        if (name == null) return null;
        for (NadeType t : values()) if (name.contains(t.zh)) return t;
        return null;
    }

    public static NadeType parse(String s) {
        if (s == null) return null;
        for (NadeType t : values()) if (t.name().equalsIgnoreCase(s) || t.itemId.equalsIgnoreCase(s) || t.zh.equals(s) || t.shortZh.equals(s)) return t;
        return null;
    }

    /** Same effect family: lineups for a molotov also work with an incendiary. */
    public boolean sameFamily(NadeType o) {
        if (o == this) return true;
        return (this == MOLOTOV || this == INCENDIARY) && (o == MOLOTOV || o == INCENDIARY);
    }
}
