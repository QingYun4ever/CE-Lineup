package dev.celineup.core;

/** How a lineup is thrown. Filled in automatically from the player's state at the throw. */
public final class Technique {
    public boolean jump;      // airborne at release (jump throw)
    public boolean crouch;
    public String move = "stand"; // stand | walk | run
    public String button = "";    // left | right | both | "" (unknown)
    public double speed;      // horizontal speed at release, blocks/tick
    public double[] moveDir;  // horizontal direction of movement at release (walk/run throws)

    public String describe() {
        StringBuilder b = new StringBuilder();
        switch (move) {
            case "run" -> b.append("跑投");
            case "walk" -> b.append("走投");
            default -> b.append(jump ? "" : "站立");
        }
        if (jump) { if (b.length() > 0) b.append("+"); b.append("跳投"); }
        if (crouch) b.append(" · 蹲");
        switch (button) {
            case "left" -> b.append(" · 左键");
            case "right" -> b.append(" · 右键");
            case "both" -> b.append(" · 左右键");
            default -> { }
        }
        return b.toString();
    }
}
