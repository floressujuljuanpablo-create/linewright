package mx.linewright.client;

import mx.linewright.Pedido;
import mx.linewright.PlanData;
import mx.linewright.PlanSpec;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Cajon de los productos de la fabrica: quita, agrega y cambia cuanto de cada uno. */
final class Productos extends Cajon {
    private final Map<Integer, EditBox> boxes = new HashMap<>();
    private EditBox find;
    private Font boxFont;
    private List<Item> found = List.of();

    Productos(PlannerScreen p) { super(p); }

    @Override int icon() { return Ui.PLAN; }
    @Override Component title() { return t("productos"); }
    @Override Component sub() { return t(all().size() == 1 ? "productos_uno" : "productos_son", all().size()); }
    @Override Component note() { return t("productos_nota"); }

    /** El primero es el de arriba de la mesa. */
    private List<Pedido.Otro> all() {
        List<Pedido.Otro> l = new ArrayList<>();
        if (!p.ready()) return l;
        PlanSpec s = p.spec();
        l.add(new Pedido.Otro(s.target(), s.qty()));
        l.addAll(Pedido.of(s.choices()));
        return l;
    }
    private void set(List<Pedido.Otro> l) { boxes.clear(); p.products(l); }
    private void add(Item it, int qty) {
        List<Pedido.Otro> l = all();
        var id = BuiltInRegistries.ITEM.getKey(it);
        for (int i = 0; i < l.size(); i++) if (l.get(i).item().equals(id)) { l.set(i, new Pedido.Otro(id, Math.min(1_000_000, l.get(i).qty() + qty))); set(l); return; }
        if (l.size() >= Pedido.MAX) { p.say("productos_llena"); return; }
        l.add(new Pedido.Otro(id, Math.max(1, Math.min(1_000_000, qty))));
        set(l);
    }

    @Override float body(GuiGraphics g, float y, float pt) {
        if (boxFont != f) { boxFont = f; boxes.clear(); find = null; }
        List<Pedido.Otro> l = all();
        for (int i = 0; i < l.size(); i++, y += 25) product(g, l, i, y, pt);
        y = text(g, t("productos_agrega"), y + 4, Theme.ACCENT) + 2;
        search(g, y, pt);
        y += 22;
        for (Item it : found) { if (row(g, new ItemStack(it), new ItemStack(it).getHoverName().getString(), "", y, () -> { add(it, 64); found = List.of(); find.setValue(""); })) p.tip = List.of(t("productos_mas")); y += 21; }
        List<PlanSpec> saved = p.saved();
        if (saved.isEmpty()) return y;
        y = text(g, t("productos_guardadas"), y + 4, Theme.ACCENT) + 2;
        for (PlanSpec s : saved) {
            if (row(g, PlanData.stackOf(s.target()), s.name().isBlank() ? PlanData.stackOf(s.target()).getHoverName().getString() : s.name(), s("en_min", s.qty(), s.minutes()), y, () -> { boxes.clear(); p.take(s, true); })) p.tip = List.of(t("productos_mas"));
            y += 21;
        }
        return y;
    }
    private void product(GuiGraphics g, List<Pedido.Otro> l, int i, float y, float pt) {
        Pedido.Otro o = l.get(i);
        ItemStack st = PlanData.stackOf(o.item());
        EditBox b = boxes.computeIfAbsent(i, k -> {
            EditBox e = new EditBox(f, 0, 0, 44, 10, st.getHoverName());
            e.setBordered(false);
            e.setMaxLength(7);
            e.setTextColor(Theme.TEXT);
            e.setFilter(v -> v.matches("[0-9]{0,7}"));
            e.setValue(String.valueOf(o.qty()));
            e.setResponder(v -> {
                List<Pedido.Otro> now = all();
                if (k >= now.size()) return;
                now.set(k, new Pedido.Otro(now.get(k).item(), v.isEmpty() ? 1 : Math.max(1, Math.min(1_000_000, Integer.parseInt(v)))));
                p.products(now);
            });
            return e;
        });
        if (!seen(y, 22)) return;
        Ui.box(g, x + 8, y, w - 18, 22, 1, 1, Theme.EDGE, Theme.FIELD);
        g.renderItem(st, x + 12, Math.round(y) + 3);
        Ui.fit(g, f, st.getHoverName().getString(), x + 32, y + 7, w - 134, Theme.TEXT);
        float bx = x + w - 96;
        boolean on = zone(bx, y + 2, 54, 18, () -> { p.setFocused(b); b.moveCursorToEnd(false); b.setHighlightPos(0); });
        Ui.box(g, bx, y + 2, 54, 18, 1, 1, on || b.isFocused() ? Theme.COPPER : Theme.EDGE, Theme.PAPER);
        b.setX(Math.round(bx) + 5);
        b.setY(Math.round(y) + 7);
        b.render(g, 0, 0, pt);
        if (l.size() < 2) return;
        boolean x0 = zone(x + w - 34, y + 3, 16, 16, () -> { List<Pedido.Otro> now = all(); now.remove(i); set(now); });
        if (x0) { Ui.round(g, x + w - 34, y + 3, 16, 16, 1, Theme.PICKED); p.tip = List.of(t("productos_quita")); }
        Ui.icon(g, Ui.TRASH, x + w - 31, y + 6, 10, Theme.MUTED);
    }
    private void search(GuiGraphics g, float y, float pt) {
        if (find == null) {
            find = new EditBox(f, 0, 0, w - 50, 10, t("buscar"));
            find.setBordered(false);
            find.setMaxLength(60);
            find.setTextColor(Theme.TEXT);
            find.setHint(t("buscar").copy().withColor(Theme.MUTED));
            find.setResponder(v -> found = p.match(v));
        }
        boolean o = zone(x + 8, y, w - 18, 18, () -> p.setFocused(find));
        Ui.box(g, x + 8, y, w - 18, 18, 1, 1, o || find.isFocused() ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
        Ui.icon(g, Ui.SEARCH, x + 12, y + 4, 10, Theme.ACCENT);
        find.setX(x + 27);
        find.setY(Math.round(y) + 5);
        if (seen(y, 18)) find.render(g, 0, 0, pt);
    }
    private boolean row(GuiGraphics g, ItemStack st, String name, String sub, float y, Runnable r) {
        if (!seen(y, 19)) return false;
        boolean o = zone(x + 8, y, w - 18, 19, r);
        Ui.box(g, x + 8, y, w - 18, 19, 1, 1, o ? Theme.COPPER : Theme.EDGE, o ? Theme.PICKED : Theme.PANEL);
        g.renderItem(st, x + 12, Math.round(y) + 1);
        float sw = f.width(sub);
        Ui.fit(g, f, name, x + 32, y + 6, (int) (w - 70 - sw), Theme.TEXT);
        Ui.text(g, f, sub, x + w - 30 - sw, y + 6, Theme.MUTED);
        Ui.icon(g, Ui.PLUS, x + w - 25, y + 5, 9, Theme.ACCENT);
        return o;
    }
}
