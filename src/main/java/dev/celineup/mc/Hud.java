package dev.celineup.mc;

import java.util.List;

/** Instruction panel under the crosshair. */
public final class Hud {
    private Hud() { }

    public static void draw(Platform.Gfx g, Guide guide) {
        MiniView.draw(g);
        List<String> lines = guide.hud;
        if (lines.isEmpty()) return;
        int w = 0;
        for (String s : lines) w = Math.max(w, g.textWidth(s));
        int cx = g.width() / 2, y = g.height() / 2 + 18;
        int h = lines.size() * 11 + 6;
        int border = guide.hudColor == Guide.GREEN ? 0xC055FF55 : 0x60FFFFFF;
        g.fill(cx - w / 2 - 6, y - 4, cx + w / 2 + 6, y - 4 + h, 0x90000000);
        g.fill(cx - w / 2 - 6, y - 4, cx + w / 2 + 6, y - 3, border);
        for (String s : lines) {
            g.text(s, cx - g.textWidth(s) / 2, y, 0xFFFFFFFF);
            y += 11;
        }
    }
}
