package mx.linewright.client;

import mx.linewright.Solver;
import mx.linewright.Cuentas;
import mx.linewright.PlanData;
import mx.linewright.PlanSpec;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Cajon "ampliar": ya tienes la linea construida, quieres mas, y solo se ensena lo que hay que agregar. */
final class Ampliar extends Cajon {
    private static final int MAX = 9_999_999;
    /** Lo construido, y si en la mesa hay cambios que todavia no se guardan. */
    private final PlanSpec base;
    private final boolean changed;
    private int goal;
    private Cuentas.Ampliacion plan;
    private EditBox box;
    private Font boxFont;

    Ampliar(PlannerScreen p, PlanSpec built, PlanSpec now) {
        super(p);
        base = built.sanitized();
        PlanSpec z = now.sanitized();
        changed = base.qty() != z.qty() || base.minutes() != z.minutes() || base.rpm() != z.rpm() || base.manual() != z.manual() || !base.choices().equals(z.choices());
        // Si ya se escribio arriba una cantidad mayor, esa es la que se quiere
        set(z.minutes() == base.minutes() && z.qty() > base.qty() ? z.qty() : base.qty() * 2);
    }
    private Solver solver;
    private void set(int n) {
        solver = PlannerScreen.solver();
        goal = Math.max(1, Math.min(MAX, n));
        plan = Cuentas.ampliar(PlannerScreen.compute(base), PlannerScreen.compute(new PlanSpec(base.target(), goal, "", base.minutes(), base.rpm(), base.manual(), base.choices())), base.rpm());
    }

    @Override int icon() { return Ui.TOOLS; }
    @Override Component title() { return t("ampliar_titulo"); }
    @Override Component sub() { return t("ampliar_tienes", base.qty(), base.minutes(), base.rpm()); }
    @Override Component note() { return t("ampliar_nota"); }

    @Override float body(GuiGraphics g, float y, float pt) {
        if (solver != PlannerScreen.solver()) set(goal);      // cambiaron las recetas
        if (changed) y = text(g, t("ampliar_guardada"), y, Theme.INFO) + 3;
        // Cuanto se quiere: por 2, 3 o 4, o escrito
        String want = s("ampliar_quiero");
        Ui.text(g, f, want, x + 9, y + 5, Theme.OK);
        float bx = x + 15 + f.width(want);
        for (int k = 2; k <= 4; k++, bx += 27) {
            int n = base.qty() * k;
            boolean on = goal == n, o = zone(bx, y, 25, 18, () -> { set(n); box.setValue(String.valueOf(goal)); });
            Ui.box(g, bx, y, 25, 18, 1, 1, on || o ? Theme.COPPER : Theme.EDGE, on ? Theme.PICKED : Theme.FIELD);
            Ui.center(g, f, "×" + k, bx + 12.5f, y + 5, on ? Theme.ACCENT : Theme.TEXT);
        }
        input(g, bx + 1, y, pt);
        Ui.fit(g, f, s("ampliar_cada", base.minutes()), bx + 59, y + 5, (int) (x + w - 10 - bx - 59), Theme.MUTED);
        y += 24;
        Ui.box(g, x + 8, y, w - 18, 34, 1, 1, Theme.EDGE, Theme.FIELD);
        total(g, Ui.TOOLS, s("ampliar_maquinas", n(plan.add())), plan.have(), plan.have() + plan.add(), y + 4);
        total(g, Ui.BOLT, "+" + n(plan.suMas()) + " SU", plan.su(), plan.su() + plan.suMas(), y + 19);
        y += 39;
        if (plan.tope()) y = text(g, t("ampliar_tope"), y, Theme.WARN) + 3;
        if (plan.add() == 0) return plan.tope() ? y : text(g, t(goal > base.qty() ? "ampliar_alcanza" : "ampliar_menos"), y, Theme.OK);
        if (goal > base.qty() && plan.have() > 0)
            y = text(g, t("ampliar_porciento", n(100.0 * (goal - base.qty()) / base.qty()), n(100.0 * plan.add() / plan.have())), y, Theme.MUTED) + 4;

        y = text(g, t("ampliar_agrega"), y, Theme.ACCENT) + 2;
        for (Cuentas.Cambio c : plan.machines()) {
            row(g, PlanData.stackOf(c.id()), PlanData.stackOf(c.id()).getHoverName(), c.have(), c.need(), y);
            y += 20;
        }
        y = text(g, t("ampliar_pasos"), y + 4, Theme.ACCENT) + 2;
        for (Cuentas.Paso q : plan.steps()) {
            if (row(g, new ItemStack(q.thing().icon()), q.thing().name(), q.have(), q.need(), y)) {
                List<Component> l = new ArrayList<>(List.of(q.thing().name()));
                for (Cuentas.Cambio c : q.machines()) l.add(t("ampliar_detalle", PlanData.stackOf(c.id()).getHoverName(), n(c.have()), n(c.need())).withColor(Theme.ACCENT));
                p.tip = l;
            }
            y += 20;
        }
        if (plan.igual() > 0 && !plan.tope()) y = text(g, t(plan.igual() == 1 ? "ampliar_igual1" : "ampliar_igual", plan.igual()), y + 2, Theme.MUTED);
        return y;
    }
    /** Cuadro para escribir otra cantidad; un clic lo selecciona completo. */
    private void input(GuiGraphics g, float bx, float y, float pt) {
        if (box == null || boxFont != f) {
            boxFont = f;
            box = new EditBox(f, 0, 0, 44, 10, t("ampliar_otra"));
            box.setBordered(false);
            box.setMaxLength(7);
            box.setTextColor(Theme.TEXT);
            box.setFilter(v -> v.isEmpty() || v.matches("[0-9]{1,7}"));
            box.setValue(String.valueOf(goal));
            box.setResponder(v -> { int n = v.isEmpty() ? 1 : Integer.parseInt(v); if (Math.max(1, n) != goal) set(n); });
        }
        boolean o = zone(bx, y, 54, 18, () -> { p.setFocused(box); box.moveCursorToEnd(false); box.setHighlightPos(0); });
        Ui.box(g, bx, y, 54, 18, 1, 1, o || box.isFocused() ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
        box.setX(Math.round(bx) + 5);
        box.setY(Math.round(y) + 5);
        box.render(g, 0, 0, pt);
        if (o) p.tip = List.of(t("ampliar_otra"));
    }
    private void total(GuiGraphics g, int icon, String text, double a, double b, float y) {
        Ui.icon(g, icon, x + 13, y, 10, Theme.COPPER);
        float left = change(g, a, b, x + w - 15, y + 1, Theme.MUTED);
        Ui.fit(g, f, text, x + 28, y + 1, (int) (left - x - 34), Theme.TEXT);
    }
    private boolean row(GuiGraphics g, ItemStack st, Component name, int a, int b, float y) {
        if (!seen(y, 20)) return false;
        boolean o = over(x + 8, y, w - 18, 18);
        Ui.box(g, x + 8, y, w - 18, 18, 1, 1, o ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
        g.renderItem(st, x + 11, Math.round(y) + 1);
        String plus = "+" + n(b - a);
        float right = x + w - 15 - Math.max(24, f.width(plus));
        Ui.text(g, f, plus, x + w - 15 - f.width(plus), y + 5, Theme.ACCENT);
        float left = change(g, a, b, right - 6, y + 5, Theme.MUTED);
        Ui.fit(g, f, name.getString(), x + 31, y + 5, (int) (left - x - 36), Theme.TEXT);
        return o;
    }
    /** "8 -> 13" pegado a la derecha, con la flecha dibujada. Devuelve donde empieza. */
    private float change(GuiGraphics g, double a, double b, float right, float y, int c) {
        String l = n(a), r = n(b);
        float rx = right - f.width(r), lx = rx - 17 - f.width(l);
        Ui.text(g, f, l, lx, y, c);
        Ui.rect(g, rx - 14, y + 3.6f, rx - 8, y + 4.4f, c);
        Ui.arrow(g, rx - 4, y + 4, c);
        Ui.text(g, f, r, rx, y, Theme.TEXT);
        return lx;
    }
}
