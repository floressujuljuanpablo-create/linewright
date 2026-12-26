package mx.linewright.client;

import mx.linewright.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Cajon "comparar": cuanto cuesta la linea entera con cada receta de un objeto. Un clic elige la receta. */
final class Comparar extends Cajon {
    static final int MAX = 8;
    private final Thing thing;
    private final String key;
    /** De que linea son las cuentas: sin la receta elegida, para que cambiarla no obligue a repetirlas. */
    private PlanSpec from;
    private Solver solver;
    private List<Solver.Opcion> options = List.of();
    private final List<Cuentas.Alternativa> done = new ArrayList<>();
    private boolean[][] best;
    private int total;

    Comparar(PlannerScreen p, Thing thing) { super(p); this.thing = thing; key = Solver.key(thing); }

    @Override boolean alive() { Solver.Node n = p.find(thing); return n != null && n.options.size() > 1; }
    @Override int icon() { return Ui.LIST; }
    @Override Component title() { return t("comparar_titulo", thing.name()); }
    @Override Component sub() { return t("comparar_linea", p.spec().qty(), p.spec().minutes()); }
    @Override Component note() { return t("comparar_nota"); }

    /** Una receta por cuadro dibujado hasta terminar; despues ya no se calcula nada. */
    private void work(Solver.Node n) {
        PlanSpec now = p.spec();
        Map<String, String> c = new LinkedHashMap<>(now.choices());
        c.remove(key);
        PlanSpec k = new PlanSpec(now.target(), now.qty(), "", now.minutes(), now.rpm(), now.manual(), c);
        if (!k.equals(from) || solver != PlannerScreen.solver()) {
            from = k; solver = PlannerScreen.solver();
            done.clear(); best = null;
            // Vienen de la mas barata a la mas cara; la que esta en uso entra siempre
            Map<String, Solver.Opcion> m = new LinkedHashMap<>();
            for (Solver.Opcion o : n.options) m.putIfAbsent(o.recipe(), o);
            total = m.size();
            options = new ArrayList<>(m.values());
            if (total > MAX) {
                Solver.Opcion used = m.get(n.recipe);
                options = new ArrayList<>(options.subList(0, MAX));
                if (used != null && !options.contains(used)) options.set(MAX - 1, used);
            }
        }
        if (done.size() < options.size()) {
            Solver.Opcion o = options.get(done.size());
            Map<String, String> with = new LinkedHashMap<>(from.choices());
            with.put(key, o.recipe());
            done.add(Cuentas.medir(o, thing, PlannerScreen.compute(new PlanSpec(from.target(), from.qty(), "", from.minutes(), from.rpm(), from.manual(), with)), from.rpm()));
        }
        if (best == null && done.size() == options.size()) best = Cuentas.mejores(done);
    }

    @Override float body(GuiGraphics g, float y, float pt) {
        Solver.Node n = p.find(thing);
        work(n);
        if (from.manual()) y = text(g, t("comparar_manual"), y, Theme.INFO) + 3;
        if (total > options.size()) y = text(g, t("comparar_solo", options.size(), total), y, Theme.MUTED) + 3;
        for (int i = 0; i < options.size(); i++) y = i < done.size() ? card(g, n, i, y) : pending(g, y);
        return y;
    }
    private float pending(GuiGraphics g, float y) {
        Ui.box(g, x + 8, y, w - 18, 38, 1, 1, Theme.EDGE, Theme.FIELD);
        Ui.text(g, f, t("comparar_espera"), x + 30, y + 15, Theme.MUTED);
        return y + 42;
    }
    private float card(GuiGraphics g, Solver.Node n, int i, float y) {
        Cuentas.Alternativa a = done.get(i);
        Solver.Opcion op = a.op();
        Component warn = !a.posible() ? t("no_se_puede") : a.corta() ? t("comparar_corta") : !a.circular().isEmpty() ? t("comparar_circular", names(a.circular())) : !a.unknown().isEmpty() ? t("comparar_sin_datos", names(a.unknown())) : null;
        List<FormattedCharSequence> lines = warn == null ? List.of() : f.split(warn, w - 42);
        float h = (a.posible() ? 38 : 22) + lines.size() * 10;
        if (!seen(y, h)) return y + h + 4;
        boolean sel = op.recipe().equals(n.recipe);
        boolean o = a.posible() ? zone(x + 8, y, w - 18, h, () -> { Solver.Node m = p.find(thing); if (m != null) p.choose(m, key, op.recipe()); }) : over(x + 8, y, w - 18, h);
        Ui.box(g, x + 8, y, w - 18, h, 1, 1, a.posible() && (sel || o) ? Theme.COPPER : Theme.EDGE, sel ? Theme.PICKED : a.posible() ? Theme.FIELD : Theme.PANEL);
        ResourceLocation st = op.stages().get(0);
        int iy = Math.round(y) + 2, icons = Math.min(7, op.inputs().size());
        g.renderItem(PlanData.stackOf(Solver.machineFor(st)), x + 11, iy);
        float ix = x + w - 14 - icons * 17;
        Ui.fit(g, f, op.stages().size() > 1 ? s("ensamblaje") : Origenes.process(st).getString(), x + 31, y + 6, (int) (ix - x - 35), a.posible() ? Theme.TEXT : Theme.MUTED);
        if (o) p.tip = List.of(t(!a.posible() ? "no_se_puede" : sel ? "comparar_en_uso" : "comparar_usar"));
        for (int k = 0; k < icons; k++) {
            g.renderItem(new ItemStack(op.inputs().get(k).icon()), Math.round(ix) + k * 17, iy);
            if (over(ix + k * 17, iy, 16, 16)) p.tip = List.of(op.inputs().get(k).name());
        }
        if (a.posible()) {
            boolean[] b = best == null ? new boolean[3] : best[i];
            String raw = a.mb() <= 0 ? n(a.items()) : a.items() <= 0 ? n(a.mb()) + " mB" : n(a.items()) + " + " + n(a.mb()) + " mB";
            float cw = (w - 26) / 10f;
            if (metric(g, Ui.MOUNTAIN, raw, b[0], x + 12, y + 22, cw * 4.6f)) p.tip = materials(a, b[0]);
            if (metric(g, Ui.TOOLS, n(a.machines()), b[1], x + 12 + cw * 4.6f, y + 22, cw * 2.3f)) p.tip = tip("comparar_maquinas", b[1], "comparar_mejor_maquinas");
            if (metric(g, Ui.BOLT, n(a.su()) + " SU", b[2], x + 12 + cw * 6.9f, y + 22, cw * 3.1f)) p.tip = tip("comparar_su", b[2], "comparar_mejor_su");
        }
        float ly = y + (a.posible() ? 36 : 20);
        for (int k = 0; k < lines.size(); k++) g.drawString(f, lines.get(k), x + 14, Math.round(ly + k * 10), Theme.WARN, false);
        return y + h + 4;
    }
    private boolean metric(GuiGraphics g, int icon, String v, boolean best, float mx, float y, float mw) {
        boolean o = over(mx, y - 2, mw - 2, 15);
        if (best) Ui.round(g, mx - 2, y - 2, mw - 2, 14, 1, Theme.NODE_DONE);
        Ui.icon(g, best ? Ui.CHECK : icon, mx, y, 10, best ? Theme.OK : Theme.MUTED);
        Ui.fit(g, f, v, mx + 13, y + 1, (int) mw - 18, best ? Theme.OK : Theme.TEXT);
        return o;
    }
    private static List<Component> tip(String k, boolean best, String why) {
        List<Component> l = new ArrayList<>(List.of(t(k)));
        if (best) l.add(t(why).withColor(Theme.OK));
        return l;
    }
    private static List<Component> materials(Cuentas.Alternativa a, boolean best) {
        List<Component> l = tip("comparar_materiales", best, "comparar_mejor_materiales");
        List<Map.Entry<Thing, Long>> m = new ArrayList<>(a.materials().entrySet());
        m.sort(Map.Entry.<Thing, Long>comparingByValue().reversed());
        for (var e : m.subList(0, Math.min(18, m.size())))
            l.add(Component.literal(e.getKey().amount(e.getValue()) + "  ").append(e.getKey().name()).withColor(a.unknown().contains(e.getKey()) || a.circular().contains(e.getKey()) ? Theme.WARN : Theme.TEXT));
        if (m.size() > 18) l.add(Component.literal("+" + (m.size() - 18)).withColor(Theme.MUTED));
        for (Thing k : a.tools().stream().limit(4).toList()) l.add(Component.literal("").append(k.name()).append(" (").append(t("no_gasta")).append(")").withColor(Theme.INFO));
        return l;
    }
    private static String names(Set<Thing> s) {
        String l = String.join(", ", s.stream().limit(3).map(k -> k.name().getString()).toList());
        return s.size() > 3 ? l + "…" : l;
    }
}
