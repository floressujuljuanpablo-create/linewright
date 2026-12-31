package mx.linewright.client;

import mx.linewright.Origenes;
import mx.linewright.PlanData;
import mx.linewright.Ritmo;
import mx.linewright.Solver;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** El diagrama: un cuadro por objeto, de los materiales (izquierda) al objeto final (derecha). Lo usan la pantalla y el plano colgado. */
final class Diagram {
    private static final int NODE_W = 132, NODE_H = 42, HEAD = 27, FOOT = 16, GAP_X = 50, LANE = 7, GAP_Y = 14;
    record Box(float x, float y, float w, float h) {}
    /** Lugar en una columna: un cuadro, o el paso de una linea larga (node = null). */
    private static final class Spot {
        final Solver.Node node; final float h;
        final List<Spot> right = new ArrayList<>(), left = new ArrayList<>();
        float w, x, y, key;
        private Vista vista;
        private int version;
        /** La imagen de como se hace; buscarla en cada cuadro obligaba a armar su nombre cada vez. */
        Vista vista() {
            if (vista == null || version != Vista.VERSION[0]) { vista = Vista.of(node); version = Vista.VERSION[0]; }
            return vista;
        }
        Spot(Solver.Node n, float w, float h) { node = n; this.w = w; this.h = h; }
        float mid() { return y + h / 2; }
    }
    /** Un material que va de su cuadro al que lo usa. turn = donde da vuelta en cada tramo; port = altura a la que entra. */
    private static final class Link {
        final Solver.Node from; final String label; final int color; final List<Spot> path; final float[] turn; final int[] lane; float port;
        Link(Solver.Node from, String label, int color, List<Spot> path) { this.from = from; this.label = label; this.color = color; this.path = path; turn = new float[path.size()]; lane = new int[path.size()]; }
        /** Altura del tramo k al salir (end = false) o al llegar. */
        float y(int k, boolean end) { return end && k == path.size() - 1 ? port : path.get(end ? k : k - 1).mid(); }
    }

    final List<Solver.Node> nodes;
    final Solver.Node root;
    final boolean expanded;
    final int rpm;
    private final Map<Solver.Node, Spot> spots = new IdentityHashMap<>();
    private final List<Link> links = new ArrayList<>();
    float width, height;
    /** Pasos ya hechos (solo en el plano colgado). */
    Set<ResourceLocation> done = Set.of();
    ItemStack hoverStack = ItemStack.EMPTY;

    Diagram(List<Solver.Node> nodes, boolean expanded, int rpm) {
        this.nodes = nodes; this.expanded = expanded; this.rpm = rpm; this.root = nodes.isEmpty() ? null : nodes.get(0);
        List<List<Spot>> cols = new ArrayList<>();
        for (Solver.Node n : nodes) {
            float w = NODE_W, h = NODE_H;
            if (expanded && !n.isBase()) { Vista v = Vista.of(n); w = Math.max(w, v.w() + 10); h = HEAD + v.h() + FOOT + 2; }
            Spot s = new Spot(n, w, h);
            spots.put(n, s);
            col(cols, n.depth).add(s);
        }
        int color = 0;
        Map<Object, Integer> colors = new HashMap<>();
        for (Solver.Node n : nodes) for (int i = 0; i < n.children.size(); i++) {
            Solver.Node c = n.children.get(i);
            if (!colors.containsKey(c.thing)) colors.put(c.thing, Theme.LINKS[color++ % Theme.LINKS.length]);
            List<Spot> path = new ArrayList<>(List.of(spots.get(c)));
            for (int d = c.depth - 1; d > n.depth; d--) { Spot s = new Spot(null, 0, 10); col(cols, d).add(s); path.add(s); }
            path.add(spots.get(n));
            for (int k = 1; k < path.size(); k++) { path.get(k - 1).right.add(path.get(k)); path.get(k).left.add(path.get(k - 1)); }
            links.add(new Link(c, c.keep ? "" : c.thing.amount(n.amounts.get(i)), colors.get(c.thing), path));
        }
        arrange(cols);
    }
    private static List<Spot> col(List<List<Spot>> cols, int d) { while (cols.size() <= d) cols.add(new ArrayList<>()); return cols.get(d); }

    private void arrange(List<List<Spot>> cols) {
        // Orden dentro de cada columna: cerca de lo que alimenta y de lo que lo alimenta, para que las lineas se crucen poco
        for (int pass = 0; pass < 8; pass++) {
            boolean fromRight = pass % 2 == 0;
            for (int k = 0; k < cols.size(); k++) {
                List<Spot> l = cols.get(fromRight ? k : cols.size() - 1 - k);
                for (int i = 0; i < l.size(); i++) {
                    List<Spot> by = fromRight ? l.get(i).right : l.get(i).left;
                    l.get(i).key = by.isEmpty() ? i : (float) by.stream().mapToDouble(s -> s.y).average().orElse(0);
                }
                if (k > 0) l.sort(Comparator.comparingDouble(s -> s.key));
                for (int i = 0; i < l.size(); i++) l.get(i).y = i;
            }
        }
        for (List<Spot> l : cols) { float y = 0; for (Spot s : l) { s.y = y; y += s.h + GAP_Y; } for (Spot s : l) s.y -= y / 2; }
        for (int pass = 0; pass < 24; pass++) for (int k = 0; k < cols.size(); k++) settle(cols.get(pass % 2 == 0 ? k : cols.size() - 1 - k));
        float[] gap = lanes(cols.size()), left = new float[cols.size()];
        float x = 0, top = Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
        for (int k = cols.size() - 1; k >= 0; k--) {
            float w = (float) cols.get(k).stream().mapToDouble(s -> s.w).max().orElse(0);
            for (Spot s : cols.get(k)) { if (s.node == null) s.w = w; s.x = x + (w - s.w) / 2; top = Math.min(top, s.y); bottom = Math.max(bottom, s.y + s.h); }
            left[k] = x;
            x += w + (k > 0 ? gap[k] : 0);
        }
        width = Math.max(0, x); height = Math.max(0, bottom - top);
        for (List<Spot> l : cols) for (Spot s : l) s.y -= top;
        for (Link l : links) {
            l.port -= top;
            for (int k = 1; k < l.path.size(); k++) l.turn[k] = left[l.from.depth - k] - 13 - l.lane[k] * LANE;
        }
    }

    /** Reparte las lineas que entran a cada cuadro y les da carril propio para que no se encimen. Devuelve el ancho de cada hueco entre columnas. */
    private float[] lanes(int cols) {
        Map<Spot, List<Link>> in = new IdentityHashMap<>();
        for (Link l : links) in.computeIfAbsent(l.path.get(l.path.size() - 1), s -> new ArrayList<>()).add(l);
        in.forEach((s, l) -> {
            l.sort(Comparator.comparingDouble(a -> a.path.get(a.path.size() - 2).mid()));
            float step = Math.min(9, (s.h - 18) / l.size());
            for (int i = 0; i < l.size(); i++) l.get(i).port = s.mid() + (i - (l.size() - 1) / 2f) * step;
        });
        // Tramos de cada hueco: primero los que vienen de mas lejos, que van en el carril pegado al cuadro
        record Leg(Link link, int k, float a, float b) { float size() { return b - a; } }
        List<List<Leg>> gaps = new ArrayList<>();
        for (int i = 0; i < cols; i++) gaps.add(new ArrayList<>());
        for (Link l : links) for (int k = 1; k < l.path.size(); k++) {
            float a = l.y(k, false), b = l.y(k, true);
            gaps.get(l.from.depth - k + 1).add(new Leg(l, k, Math.min(a, b), Math.max(a, b)));
        }
        float[] w = new float[cols];
        for (int i = 0; i < cols; i++) {
            List<Leg> l = gaps.get(i);
            l.sort(Comparator.comparingDouble(Leg::size).reversed());
            List<List<Leg>> used = new ArrayList<>();
            for (Leg g : l) {
                if (g.size() < 0.5f) continue;
                int t = 0;
                while (t < used.size() && used.get(t).stream().anyMatch(o -> g.a < o.b + 3 && o.a < g.b + 3)) t++;
                if (t == used.size()) used.add(new ArrayList<>());
                used.get(t).add(g);
                g.link.lane[g.k] = t;
            }
            w[i] = Math.max(GAP_X, 30 + used.size() * LANE);
        }
        return w;
    }

    /** Acerca cada cuadro a sus vecinos sin encimarlos ni cambiar el orden (promedio de los que chocan). */
    private static void settle(List<Spot> l) {
        float off = 0;
        List<float[]> blocks = new ArrayList<>();          // {suma, cuantos}
        for (Spot s : l) {
            double sum = 0; int n = 0;
            for (Spot o : s.right) { sum += o.mid(); n++; }
            for (Spot o : s.left) { sum += o.mid(); n++; }
            float want = (n == 0 ? s.y : (float) (sum / n) - s.h / 2) - off;
            blocks.add(new float[]{want, 1});
            while (blocks.size() > 1 && avg(blocks.get(blocks.size() - 2)) > avg(blocks.get(blocks.size() - 1))) {
                float[] b = blocks.remove(blocks.size() - 1), a = blocks.get(blocks.size() - 1);
                a[0] += b[0]; a[1] += b[1];
            }
            off += s.h + GAP_Y;
        }
        int i = 0; off = 0;
        for (float[] b : blocks) for (int k = 0; k < b[1]; k++) { Spot s = l.get(i++); s.y = avg(b) + off; off += s.h + GAP_Y; }
    }
    private static float avg(float[] b) { return b[0] / b[1]; }

    Box box(Solver.Node n) { Spot s = spots.get(n); return new Box(s.x, s.y, s.w, s.h); }
    Solver.Node at(double x, double y) {
        for (Spot s : spots.values()) if (x >= s.x && x < s.x + s.w && y >= s.y && y < s.y + s.h) return s.node;
        return null;
    }
    private long ticked;
    /** En la pared no hay pantalla que lleve el tiempo: avanza las maquinas segun el reloj. */
    void tickFor(long now) { for (int i = 0; i < Math.min(10, (now - ticked) / 50); i++) tick(); if (now - ticked >= 50) ticked = now; }
    void tick() { if (expanded) for (Spot s : spots.values()) if (!s.node.isBase()) s.vista().tick(); }

    /**
     * Dibuja todo en coordenadas del diagrama. scale = pixeles reales por unidad; mx, my = raton en estas coordenadas;
     * x0..y1 = parte visible.
     */
    void draw(GuiGraphics g, float scale, double mx, double my, float x0, float y0, float x1, float y1) {
        Font f = Ui.font(scale);
        hoverStack = ItemStack.EMPTY;
        Solver.Node over = at(mx, my);
        float wide = Math.max(1.3f, 1.3f / scale), time = (Util.getMillis() % 1_000_000) / 1000f;
        for (Link l : links) {
            boolean mine = over != null && (over == l.from || over == l.path.get(l.path.size() - 1).node);
            int c = over == null || mine ? l.color : l.color & 0xFFFFFF | 0x44000000;
            float t = mine ? wide * 1.6f : wide;
            for (Spot s : l.path) if (s.node == null && s.x < x1 && s.x + s.w > x0) Ui.rect(g, s.x - 0.3f, s.mid() - t / 2, s.x + s.w + 0.3f, s.mid() + t / 2, c);
            for (int k = 1; k < l.path.size(); k++) {
                Spot a = l.path.get(k - 1), b = l.path.get(k);
                float ax = a.x + a.w, bx = b.x, ay = l.y(k, false), by = l.y(k, true), m = l.turn[k];
                if (bx < x0 || ax > x1 || Math.max(ay, by) < y0 || Math.min(ay, by) > y1) continue;
                Ui.elbow(g, ax, ay, bx, by, m, t, c);
                float len = Ui.length(ax, ay, bx, by);
                int dots = Math.max(1, Math.round(len / 46));
                for (int i = 0; i < dots; i++) Ui.dash(g, ax, ay, bx, by, m, (time * 20 + i * len / dots) % len, t * 0.75f, Ui.mix(c, 0xFF1E2223, 0.45f));
            }
        }
        for (Link l : links) {
            if (l.label.isEmpty()) continue;
            Spot a = l.path.get(0), b = l.path.get(1);
            float ax = a.x + a.w, ay = l.y(1, false), by = l.y(1, true), w = f.width(l.label) * 0.8f + 6;
            boolean flat = Math.abs(by - ay) < 16;
            float px = flat ? (ax + b.x) / 2 : l.turn[1], py = flat ? ay : (ay + by) / 2;
            Ui.box(g, px - w / 2, py - 5, w, 10, 1, 0.7f, l.color, 0xFFFDFBF5);
            Ui.small(g, f, l.label, px - w / 2 + 3, py - 3, 0.8f, Theme.TEXT);
        }
        int step = 0;
        for (Solver.Node n : nodes) if (!n.isBase()) step++;
        for (Solver.Node n : nodes) {
            Spot s = spots.get(n);
            int number = n.isBase() ? 0 : step--;
            if (s.x < x1 && s.x + s.w > x0 && s.y < y1 && s.y + s.h > y0) node(g, f, s, number, n == over, mx, my, Math.max(1, 1.1f / scale));
        }
        for (Link l : links) Ui.arrow(g, l.path.get(l.path.size() - 1).x, l.port, l.color);
    }

    /** Ficha de un objeto. number = orden en que conviene construir los pasos (0 = material base). */
    private void node(GuiGraphics g, Font f, Spot s, int number, boolean over, double mx, double my, float line) {
        Solver.Node n = s.node;
        boolean base = n.isBase(), last = n.want > 0, ok = done.contains(BuiltInRegistries.ITEM.getKey(n.thing.icon())) && !base;
        float x = s.x, y = s.y, w = s.w, h = s.h;
        int edge = ok ? Theme.OK : base ? Theme.NODE_EDGE_BASE : last || over ? Theme.COPPER : Theme.NODE_EDGE;
        int fill = ok ? Theme.NODE_DONE : base ? Theme.NODE_BASE : Theme.NODE;
        Ui.rect(g, x + 2, y + 2.5f, x + w + 2, y + h + 2.5f, 0x2A3A2A18);
        Ui.box(g, x, y, w, h, 1.2f, last ? line * 1.8f : line, edge, fill);
        Ui.rect(g, x, y, x + w, y + 3, edge);
        if (number > 0) {
            // Globo con el numero de paso, como en los dibujos tecnicos
            String num = String.valueOf(number);
            float r = Math.max(6, f.width(num) / 2f + 2.5f);
            Ui.disc(g, x + w - 1, y + 1, r + 1, fill);
            Ui.disc(g, x + w - 1, y + 1, r, edge);
            Ui.center(g, f, num, x + w - 1, y - 3, Theme.ON_COPPER);
        }

        g.renderItem(new ItemStack(n.thing.icon()), Math.round(x + 9), Math.round(y + 6));
        float tx = x + 29;
        int tw = (int) (w - 36);
        if (ok) { Ui.icon(g, Ui.CHECK, x + w - 19, y + 6, 11, Theme.OK); tw -= 14; }
        Ui.fit(g, f, n.thing.name().getString(), tx, y + 5, tw, Theme.TEXT);
        String amount = n.thing.amount(n.count);
        Ui.text(g, f, amount, tx, y + 15.5f, base || ok ? Theme.OK : Theme.ACCENT);
        String extra = n.keep ? Component.translatable("linewright.gui.no_gasta").getString()
                : (n.loops > 1 ? n.loops + "↻ " : "") + (n.chance < 0.999 && !base ? Math.round(n.chance * 100) + "%" : "");
        if (!extra.isBlank()) Ui.small(g, f, extra, tx + f.width(amount) + 6, y + 16.5f, 0.85f, Theme.INFO);

        if (base) {
            if (n.why == Solver.Why.MANUAL) { Ui.icon(g, Ui.HAND, x + 9, y + 28, 9, Theme.ACCENT); Ui.fit(g, f, why(n).getString(), x + 21, y + 28.5f, (int) w - 28, Theme.ACCENT); return; }
            Component from = n.why == Solver.Why.SOURCE ? Origenes.first(n.thing) : null;
            Ui.icon(g, Ui.MOUNTAIN, x + 9, y + 28, 9, from != null ? Theme.OK : Theme.WARN);
            two(g, f, from != null ? from : why(n), x + 21, y + 27, (int) w - 28, from != null ? 0xFF2F5F47 : n.why == Solver.Why.CUT || n.why == Solver.Why.OTHER ? Theme.INFO : Theme.WARN);
            return;
        }
        float fy = y + h - FOOT;
        if (expanded) {
            Vista v = s.vista();
            int vx = Math.round(x + (w - v.w()) / 2), vy = Math.round(y + HEAD);
            boolean in = mx >= vx && my >= vy && mx < vx + v.w() && my < vy + v.h();
            v.draw(g, vx, vy, in ? Mth.floor(mx) : -9999, in ? Mth.floor(my) : -9999);
            if (in) { ItemStack u = v.under(Mth.floor(mx) - vx, Mth.floor(my) - vy); if (!u.isEmpty()) hoverStack = u; }
        } else Ui.rect(g, x + 8, fy, x + w - 6, fy + 0.7f, Theme.RULE);
        float ix = x + 9;
        List<ResourceLocation> ms = n.machines();
        boolean spins = false;
        for (int i = 0; i < Math.min(4, ms.size()); i++) { Ui.item(g, PlanData.stackOf(ms.get(i)), ix, fy + 2.5f, 11); ix += 13; }
        for (ResourceLocation m : ms) spins |= Ritmo.impact(m) > 0;
        Ui.fit(g, f, "×" + n.groups + (spins ? " · " + rpm + " rpm" : ""), ix + 1, fy + 4.5f, (int) (x + w - 6 - ix), Theme.MUTED);
    }

    /** Un renglon si cabe; si no, mas chico y en dos. */
    private static void two(GuiGraphics g, Font f, Component t, float x, float y, int max, int c) {
        if (f.width(t) <= max) { Ui.text(g, f, t, x, y + 2, c); return; }
        float s = 0.72f;
        List<FormattedCharSequence> l = f.split(t, (int) (max / s));
        g.pose().pushPose();
        g.pose().translate(x, y - 0.5f, 0);
        g.pose().scale(s, s, 1);
        g.drawString(f, l.get(0), 0, 0, c, false);
        if (l.size() > 1) g.drawString(f, l.get(1), 0, 9, c, false);
        if (l.size() > 2) g.drawString(f, "…", Math.min((int) (max / s) - 5, f.width(l.get(1)) + 1), 9, c, false);
        g.pose().popPose();
    }
    static MutableComponent why(Solver.Node n) { if (n.why == Solver.Why.OTHER) return Component.translatable("linewright.gui.por_other", PlanData.stackOf(Solver.machineFor(n.how)).getHoverName()); return Component.translatable("linewright.gui.por_" + n.why.name().toLowerCase(Locale.ROOT)); }
}
