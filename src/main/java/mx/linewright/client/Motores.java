package mx.linewright.client;

import mx.linewright.Motor;
import mx.linewright.PlanData;
import mx.linewright.PlanSpec;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Cajon "motor": cuantos SU se quieren y con que tipo de energia, y el motor ya armado para construirlo. */
final class Motores extends Medidas {
    static final int[] RPMS = {16, 32, 64, 128, 256};
    private EditBox box;
    private Font boxFont;
    /** Lo que ya se le paso al cuadro: si el plano cambia por otro lado, el cuadro lo sigue. */
    private int shown;

    Motores(PlannerScreen p) { super(p); }

    private Motor now() { return Motor.de(p.spec()); }
    @Override boolean alive() { return p.ready() && now() != null; }
    @Override int icon() { return Ui.BOLT; }
    @Override Component title() { return t("motor"); }
    @Override Component sub() { Motor m = now(); return t("motor_da", n(m.gives()), m.out()); }
    @Override Component note() { return Component.translatable("linewright.motor.arranca_" + now().type().key()); }

    @Override float body(GuiGraphics g, float y, float pt) {
        Motor m = now();
        refresh();
        float half = (w - 18) / 2f;
        Ui.fit(g, f, s("motor_su"), x + 8, y, (int) half - 5, Theme.MUTED);
        input(g, m, x + 8, y + 11, half - 5, pt);
        Ui.fit(g, f, s("motor_rpm"), x + 8 + half, y, (int) half, Theme.MUTED);
        float one = half / RPMS.length;
        for (int i = 0; i < RPMS.length; i++) {
            int r = RPMS[i];
            boolean on = m.rpm() == r, o = zone(x + 8 + half + one * i, y + 11, one, 18, () -> p.motor(new Motor(m.type(), m.su(), r)));
            Ui.box(g, x + 8 + half + one * i, y + 11, one, 18, 1, 1, on || o ? Theme.COPPER : Theme.EDGE, on ? Theme.PICKED : Theme.FIELD);
            String k = String.valueOf(r);
            Ui.text(g, f, k, x + 8 + half + one * i + (one - f.width(k)) / 2, y + 16, on ? Theme.TEXT : Theme.MUTED);
            if (o) p.tip = List.of(t("motor_rpm_ayuda"));
        }
        y += 35;
        y = text(g, t("motor_tipo"), y, Theme.ACCENT) + 2;
        for (Motor.Tipo q : Motor.Tipo.values()) if (q.there()) y = card(g, new Motor(q, m.su(), m.rpm()), q == m.type(), y) + 3;
        y += 2;
        y = edificio(g, y);
        if (d.parts().isEmpty()) return y;

        Ui.box(g, x + 8, y, w - 18, 34, 1, 1, m.gives() < m.su() ? Theme.WARN : Theme.EDGE, Theme.FIELD);
        boolean enough = m.gives() >= m.su();
        Ui.icon(g, enough ? Ui.CHECK : Ui.CLOSE, x + 13, y + 5, 10, enough ? Theme.OK : Theme.WARN);
        Ui.fit(g, f, enough ? s("motor_da", n(m.gives()), m.out()) : s("motor_poco", n(m.type().most())), x + 28, y + 6, w - 48, enough ? Theme.TEXT : Theme.WARN);
        BlockPos z = d.size();
        Ui.fit(g, f, s("espacio_ocupa", z.getX() + " × " + z.getZ() + " × " + z.getY()), x + 28, y + 19, w - 48, Theme.MUTED);
        y += 39;
        if (m.out() != m.rpm()) y = text(g, t("motor_otra", m.out()), y, Theme.WARN) + 3;
        if (!spec.style().isEmpty() && !d.built()) y = text(g, t("edificio_grande"), y, Theme.WARN) + 3;

        button(g, x + 8, y, half - 2, Ui.GHOST, "espacio_fantasma", p::ghost);
        button(g, x + 10 + half, y, half - 2, Ui.SHEET, "espacio_esquema", p::schematic);
        y += 23;
        button(g, x + 8, y, half - 2, Ui.SAVE, "motor_guardar", p::save);
        button(g, x + 10 + half, y, half - 2, Ui.COPY, "motor_codigo", () -> p.copy(p.spec()));
        y = capas(g, y + 25);

        y = text(g, t("motor_lleva"), y, Theme.ACCENT) + 2;
        int i = 0;
        for (var e : Motor.needs(d).entrySet()) {
            float cx = x + 8 + (i % 2) * half, cy = y + (i / 2) * 18;
            i++;
            if (!seen(cy, 18)) continue;
            ItemStack st = new ItemStack(e.getKey());
            g.renderItem(st, Math.round(cx), Math.round(cy));
            String c = "×" + n(e.getValue());
            Ui.text(g, f, c, cx + 19, cy + 5, Theme.ACCENT);
            Ui.fit(g, f, st.getHoverName().getString(), cx + 23 + f.width(c), cy + 5, (int) half - 27 - f.width(c), Theme.TEXT);
            if (over(cx, cy, half - 4, 18)) p.tip = List.of(st.getHoverName());
        }
        y += (i + 1) / 2 * 18 + 5;
        y = text(g, t("espacio_arriba"), y, Theme.ACCENT) + 2;
        return map(g, 0, y) + 6;
    }

    /** Un tipo de energia: cuantas fuentes pide y que hay que darle. */
    private float card(GuiGraphics g, Motor q, boolean on, float y) {
        String k = q.type().key();
        boolean enough = q.gives() >= q.su();
        Component say = enough ? t("motor_" + k + "_pide", n(q.type() == Motor.Tipo.WINDMILL ? q.sails() : (double) q.gives() / q.units())) : t("motor_poco", n(q.type().most()));
        List<FormattedCharSequence> l = f.split(say, w - 50);
        float h = 21 + l.size() * 10;
        boolean o = zone(x + 8, y, w - 18, h, () -> p.motor(q));
        if (!seen(y, h)) return y + h;
        Ui.box(g, x + 8, y, w - 18, h, 1, 1, on || o ? Theme.COPPER : Theme.EDGE, on ? Theme.PICKED : Theme.FIELD);
        g.renderItem(PlanData.stackOf(q.type().id), x + 13, Math.round(y) + 5);
        String c = "×" + q.units();
        Ui.text(g, f, c, x + w - 16 - f.width(c), y + 6, Theme.ACCENT);
        Ui.fit(g, f, s("motor_" + k), x + 34, y + 6, w - 58 - f.width(c), Theme.TEXT);
        for (int i = 0; i < l.size(); i++) g.drawString(f, l.get(i), x + 34, Math.round(y + 17 + i * 10), enough ? Theme.MUTED : Theme.WARN, false);
        return y + h;
    }

    private void input(GuiGraphics g, Motor m, float bx, float y, float bw, float pt) {
        if (box == null || boxFont != f) {
            boxFont = f;
            box = new EditBox(f, 0, 0, (int) bw - 32, 10, t("motor_su"));
            box.setBordered(false);
            box.setMaxLength(7);
            box.setTextColor(Theme.TEXT);
            box.setFilter(v -> v.matches("[0-9]{0,7}"));
            shown = m.su();
            box.setValue(String.valueOf(shown));
            box.setResponder(v -> {
                Motor c = now();
                int su = v.isEmpty() ? 1 : Math.max(1, Integer.parseInt(v));
                if (c == null || c.su() == su) return;
                shown = su;
                p.motor(new Motor(c.type(), su, c.rpm()));
                p.setFocused(box);
            });
            p.setFocused(box);
            box.moveCursorToEnd(false);
            box.setHighlightPos(0);
        }
        if (m.su() != shown) { shown = m.su(); box.setValue(String.valueOf(shown)); }
        EditBox b = box;
        boolean o = zone(bx, y, bw, 18, () -> { p.setFocused(b); b.moveCursorToEnd(false); b.setHighlightPos(0); });
        Ui.box(g, bx, y, bw, 18, 1, 1, o || b.isFocused() ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
        b.setX(Math.round(bx) + 5);
        b.setY(Math.round(y) + 5);
        b.render(g, 0, 0, pt);
        Ui.text(g, f, "SU", bx + bw - 6 - f.width("SU"), y + 5, Theme.MUTED);
        if (o) p.tip = List.of(t("motor_su_ayuda"));
    }
}
