package dev.celineup.mc;

import net.minecraft.client.Minecraft;

/**
 * Keeps everything (guide, trajectory preview, throw recording, save key) to CE practice rooms.
 * Fails closed: on a server it is on only in the ce_pool world you reached right after sending /ce practice
 * yourself, and goes off for good when you leave that world, disconnect, or real-match chat shows up
 * (a round ending or the match statistics). Singleplayer is always allowed, for trying things out.
 */
public final class Gate {
    private static final long ARM_MS = 30_000;
    private static long armedAt;
    private static String level = "";
    private static String practiceLevel;
    private static boolean announced;

    private Gate() { }

    /** Every command the player sends (without the slash). */
    public static void onCommand(String cmd) {
        String c = cmd.trim().toLowerCase().replaceAll("\\s+", " ");
        if (c.equals("ce practice") || c.startsWith("ce practice ")) armedAt = System.currentTimeMillis();
        else if (c.startsWith("ce ")) armedAt = 0; // another /ce command (hub, queue, game spectate...) cancels it
    }

    /** System / game chat. */
    public static void onMessage(String text) {
        if (text.contains("回合结束！") || text.contains("比赛数据统计") || text.contains("比赛结束！")) {
            if (practiceLevel != null) Mc.msg("§c检测到实战消息，点位和预判已关闭");
            practiceLevel = null;
        }
    }

    public static void onDisconnect() { practiceLevel = null; armedAt = 0; level = ""; announced = false; }

    public static void tick(Minecraft mc) {
        String key = Mc.levelKey(mc.level);
        if (key.equals(level)) return;
        level = key;
        announced = false;
        if (mc.level == null) return;
        // the first world after /ce practice decides: a ce_pool world is the practice room, anything else disarms
        if (armedAt > 0 && System.currentTimeMillis() - armedAt < ARM_MS && key.contains("ce_pool")) practiceLevel = key;
        armedAt = 0;
        if (allowed(mc) && !mc.hasSingleplayerServer() && !announced) {
            announced = true;
            Mc.msg("§a练习房：点位引导和轨迹预判已开启");
        }
    }

    public static boolean allowed(Minecraft mc) {
        if (mc.level == null || mc.player == null) return false;
        if (mc.hasSingleplayerServer()) return true;
        return practiceLevel != null && practiceLevel.equals(Mc.levelKey(mc.level));
    }

    public static boolean allowed() { return allowed(Minecraft.getInstance()); }
}
