package mx.linewright.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.List;
import java.util.Locale;

/** Cajon de la izquierda en su propio archivo: marco, titulo, nota al pie y un contenido que se recorre con la rueda si no cabe. */
abstract class Cajon {
    final PlannerScreen p;
    Font f;
    int x, w;
    private int top, end;
    private float scroll, tall;

    Cajon(PlannerScreen p) { this.p = p; }

    abstract int icon();
    abstract Component title();
    abstract Component sub();
    abstract Component note();
    /** Dibuja el contenido desde esa altura y devuelve donde termina. */
    abstract float body(GuiGraphics g, float y, float pt);
    /** false = lo que mostraba ya no existe y hay que cerrarlo. */
    boolean alive() { return true; }

    static MutableComponent t(String k, Object... a) { return Component.translatable("linewright.gui." + k, a); }
    static String s(String k, Object... a) { return t(k, a).getString(); }
    static String n(double v) { return String.format(Locale.ROOT, "%,d", Math.round(v)); }

    final void draw(GuiGraphics g, int x0, int y, int h, int sw, int sh, float pt) {
        f = p.f;
        x = x0; w = Math.min(290, sw / 2);
        p.zone(0, 0, sw, sh, p::shut);
        g.fill(0, 0, sw, sh, 0x50201C16);
        p.zone(x, y, w, h, () -> {});
        Ui.frame(g, x, y, x + w, y + h, 3);
        Ui.rect(g, x, y, x + w, y + h, Theme.PAPER);
        Ui.rect(g, x, y, x + w, y + 30, Theme.PANEL);
        Ui.icon(g, icon(), x + 11, y + 9, 14, Theme.COPPER);
        Ui.fit(g, f, title().getString(), x + 32, y + 8, w - 60, Theme.ACCENT);
        Ui.fit(g, f, sub().getString(), x + 32, y + 19, w - 60, Theme.MUTED);
        if (p.zone(x + w - 20, y + 7, 14, 14, p::shut)) Ui.round(g, x + w - 20, y + 7, 14, 14, 1, Theme.PICKED);
        Ui.icon(g, Ui.CLOSE, x + w - 18, y + 9, 10, Theme.TEXT);
        List<FormattedCharSequence> help = f.split(note(), w - 22);
        top = y + 31; end = y + h - help.size() * 10 - 8;
        Ui.rect(g, x, end, x + w, y + h, Theme.PANEL);
        for (int i = 0; i < help.size(); i++) g.drawString(f, help.get(i), x + 11, end + 5 + i * 10, Theme.MUTED, false);
        float room = end - top;
        scroll = Mth.clamp(scroll, 0, Math.max(0, tall - room));
        g.flush();
        g.enableScissor(Math.round(x * p.k), Math.round(top * p.k), Math.round((x + w) * p.k), Math.round(end * p.k));
        float y0 = top + 5 - Math.round(scroll);
        tall = body(g, y0, pt) - y0 + 9;
        g.flush();
        g.disableScissor();
        if (tall > room) {
            float th = Math.max(12, (room - 4) * room / tall), ty = top + 2 + (room - 4 - th) * Mth.clamp(scroll / (tall - room), 0, 1);
            Ui.round(g, x + w - 5, ty, 2, th, 1, Theme.COPPER);
        }
    }
    final void wheel(double d) { scroll -= (float) d * 18; }

    /** Si algo de ese renglon queda a la vista; lo demas no se dibuja. */
    final boolean seen(float y, float h) { return y < end && y + h > top; }
    final boolean over(float x, float y, float w, float h) { float a = Math.max(y, top), b = Math.min(y + h, end); return b > a && p.over(x, a, w, b - a); }
    final boolean zone(float x, float y, float w, float h, Runnable r) { float a = Math.max(y, top), b = Math.min(y + h, end); return b > a && p.zone(x, a, w, b - a, r); }
    final float text(GuiGraphics g, Component c, float y, int color) {
        for (FormattedCharSequence q : f.split(c, w - 22)) { if (seen(y, 10)) g.drawString(f, q, x + 9, Math.round(y), color, false); y += 10; }
        return y;
    }
}
