package mx.linewright.client;

import mx.linewright.PlanData;
import mx.linewright.Solver;
import mx.linewright.TableroBlockEntity;
import mx.linewright.Thing;
import mx.linewright.net.TableroPayload;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Lo que se ve en la pantalla de un tablero de control. */
final class Tablero {
    private Tablero() {}
    private static final int BACK = 0xFF1C2322, ROW = 0xFF283130, LINE = 0xFF3C4846, TEXT = 0xFFF1EBDC, DIM = 0xFF9DA8A2, RED = 0xFFF0644F, AMBER = 0xFFF0B24B, GREEN = 0xFF6FCB86, GRAY = 0xFF6A7673;
    private record Dato(TableroPayload p, long at) {}
    private static final Map<GlobalPos, Dato> ALL = new HashMap<>();
    static void answer(TableroPayload p) { ALL.put(p.at(), new Dato(p, Util.getMillis())); }
    static void forget() { ALL.clear(); }
    private static String t(String k, Object... a) { return Component.translatable("linewright.tablero." + k, a).getString(); }

    /** Con pocas fabricas y mucha pantalla se ve todo mas grande. */
    static void draw(GuiGraphics g, int k, TableroBlockEntity be, int w, int h) {
        float z = Math.max(1, Math.min(2.2f, Math.min((h - 24f) / (Math.max(1, be.factories().size()) * 46), w / 180f)));
        g.pose().pushPose();
        g.pose().scale(z, z, 1);
        draw(g, Ui.font(k * z), be, (int) Math.ceil(w / z), (int) Math.ceil(h / z));
        g.pose().popPose();
    }
    private static void draw(GuiGraphics g, Font f, TableroBlockEntity be, int W, int H) {
        Ui.rect(g, 0, 0, W, H, Theme.GRAPHITE);
        Ui.rect(g, 3, 3, W - 3, H - 3, Theme.COPPER);
        Ui.rect(g, 4, 4, W - 4, H - 4, BACK);
        List<GlobalPos> l = be.factories();
        boolean wide = W > 100;
        int stop = 0, go = 0;
        for (GlobalPos q : l) { Dato d = data(q); if (d != null) { if (d.p.count().state() == 2) stop++; else if (d.p.count().state() == 0) go++; } }
        Ui.rect(g, 4, 4, W - 4, 18, Theme.GRAPHITE);
        Ui.icon(g, Ui.GAUGE, 8, 6, 9, Theme.COPPER_LIGHT);
        String sum = l.isEmpty() ? "" : stop > 0 ? t(wide ? "paradas" : "paradas_corto", stop) : go == l.size() ? t("todo_bien") : t("van", go, l.size());
        float sw = f.width(sum);
        if (wide) Ui.fit(g, f, t("titulo"), 21, 7, (int) (W - 34 - sw), TEXT);
        Ui.fit(g, f, sum, Math.max(20, W - 9 - sw), 7, W - 28, stop > 0 ? RED : GREEN);
        if (l.isEmpty()) {
            Ui.paragraph(g, f, Component.translatable("linewright.tablero.vacio"), 10, 25, W - 20, DIM);
            return;
        }
        // Las que no caben a buen tamano se van turnando
        float room = H - 24, least = wide ? 25 : 34;
        int fit = Math.max(1, Math.min(l.size(), (int) (room / least))), pages = (l.size() + fit - 1) / fit, page = pages == 1 ? 0 : (int) (Util.getMillis() / 6000 % pages);
        float h = Math.min(46, room / fit);
        for (int i = 0; i < fit && page * fit + i < l.size(); i++) row(g, f, l.get(page * fit + i), 7, 21 + i * h, W - 14, h - 3, wide);
    }
    private static Dato data(GlobalPos q) { Dato d = ALL.get(q); return d == null || Util.getMillis() - d.at > 6000 ? null : d; }

    private static void row(GuiGraphics g, Font f, GlobalPos q, float x, float y, float w, float h, boolean wide) {
        Dato d = data(q);
        int s = d == null ? 3 : d.p.count().state();
        int c = switch (s) { case 0 -> GREEN; case 1, 4 -> AMBER; case 2 -> RED; default -> GRAY; };
        Ui.round(g, x, y, w, h, 2, ROW);
        boolean blink = s == 2 && Util.getMillis() / 500 % 2 == 0;
        Ui.rect(g, x, y + 1, x + 2.5f, y + h - 1, blink ? Ui.mix(c, ROW, 0.6f) : c);
        List<TableroPayload.Sale> made = d == null ? List.of() : d.p.made();
        float bar = wide && d != null && d.p.force().capacity() > 0 ? Math.min(74, w * 0.36f) : 0, in = x + 7, right = x + w - 5 - (bar > 0 ? bar + 6 : 0);
        ItemStack st = made.isEmpty() ? ItemStack.EMPTY : icon(made.get(0).thing());
        float iy = y + (Math.min(h, 34) - 16) / 2;
        if (!st.isEmpty()) { g.renderItem(st, Math.round(in), Math.round(iy)); in += 20; }
        String name = made.isEmpty() ? q.pos().toShortString() : thing(made.get(0).thing()), rate = made.isEmpty() ? "" : rate(made.get(0));
        float ty = y + 4, rw = rate.isEmpty() ? 0 : f.width(rate) + 4;
        if (!wide) { Ui.fit(g, f, rate.isEmpty() ? name : rate, in, ty, (int) (right - in), TEXT); rw = 0; }
        else { Ui.fit(g, f, name, in, ty, (int) (right - in - rw), TEXT); if (rw > 0) Ui.text(g, f, rate, right - rw + 4, ty, Theme.COPPER_LIGHT); }
        String say = d == null ? t("sin_senal") : s == 3 ? t("lejos") : s == 4 ? t("midiendo") : !d.p.line().getString().isEmpty() ? d.p.line().getString() : d.p.count().all() == 0 ? t("solo_motor") : t("trabajan", d.p.count().busy(), d.p.count().all());
        Ui.fit(g, f, say, in, y + 14, (int) (right - in), s == 2 ? RED : s == 1 ? AMBER : DIM);
        // Lo demas que sale de la misma fabrica
        if (h > 34 && made.size() > 1) {
            float mx = in;
            for (TableroPayload.Sale m : made.subList(1, Math.min(4, made.size()))) {
                String r = rate(m).isEmpty() ? "" : rate(m);
                if (mx + 12 + f.width(r) > right) break;
                Ui.item(g, icon(m.thing()), mx, y + 24, 9);
                Ui.text(g, f, r, mx + 11, y + 25, DIM);
                mx += 18 + f.width(r);
            }
        }
        if (bar > 0) {
            var k = d.p.force();
            float bx = x + w - 5 - bar, part = Math.min(1, k.stress() / (float) k.capacity());
            int bc = part >= 1 ? RED : part > 0.85f ? AMBER : GREEN;
            Ui.fit(g, f, t("queda", Cajon.n(Math.max(0, k.capacity() - k.stress()))), bx, ty, (int) bar, part >= 1 ? RED : TEXT);
            Ui.rect(g, bx, y + 15, bx + bar, y + 20, LINE);
            Ui.rect(g, bx, y + 15, bx + bar * part, y + 20, bc);
            if (h > 34) Ui.fit(g, f, k.rpm() + " rpm", bx, y + 25, (int) bar, DIM);
        }
    }
    private static String rate(TableroPayload.Sale s) { return s.rate() < 0 ? "" : t("minuto", s.rate() >= 100 ? Cajon.n(s.rate() / 10.0) : String.format(Locale.ROOT, "%.1f", s.rate() / 10.0)); }
    private static ItemStack icon(String k) { Thing x = Solver.thing(k); return x == null ? ItemStack.EMPTY : new ItemStack(x.icon()); }
    private static String thing(String k) { Thing x = Solver.thing(k); return x == null ? k : x.name().getString(); }
}
