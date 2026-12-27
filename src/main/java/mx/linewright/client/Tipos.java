package mx.linewright.client;

import mx.linewright.Motor;
import mx.linewright.PlanData;
import mx.linewright.Traza;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.*;
import java.util.function.Function;

/** Cajon "comparar motores": el mismo pedido con cada tipo de energia, lado a lado. Un clic elige. */
final class Tipos extends Cajon {
    private record Lado(Motor motor, Traza.Dibujo d, Map<Item, Integer> needs, int blocks, int room) {}
    private final Motores back;
    private final List<Lado> all = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();

    Tipos(PlannerScreen p, Motores back) {
        super(p);
        this.back = back;
        Motor m = Motor.de(p.spec());
        if (m == null) return;
        Map<Item, Integer> sum = new HashMap<>();
        for (Motor.Tipo t : Motor.Tipo.values()) if (t.there()) {
            Motor q = new Motor(t, m.su(), m.rpm(), m.turned());
            Traza.Dibujo d = Traza.draw(List.of(), q.spec("", ""));
            Map<Item, Integer> n = Motor.needs(d);
            n.forEach((k, v) -> sum.merge(k, v, Integer::sum));
            all.add(new Lado(q, d, n, n.values().stream().mapToInt(v -> v).sum(), d.size().getX() * d.size().getZ()));
        }
        items.addAll(sum.keySet());
        items.sort(Comparator.comparing((Item i) -> -sum.get(i)).thenComparing(i -> i.toString()));
    }

    @Override boolean alive() { return !all.isEmpty(); }
    @Override int icon() { return Ui.LIST; }
    @Override Component title() { return t("motor_comparar"); }
    @Override Component sub() { return t("motor_comparar_sub", n(all.get(0).motor.su()), all.get(0).motor.rpm()); }
    @Override Component note() { return t("motor_comparar_nota"); }

    private float col() { return (w - 40f) / all.size(); }
    private float at(int i) { return x + 30 + col() * i; }

    @Override float body(GuiGraphics g, float y, float pt) {
        Motor.Tipo now = Motor.de(p.spec()) instanceof Motor m ? m.type() : null;
        for (int i = 0; i < all.size(); i++) {
            Lado a = all.get(i);
            boolean on = a.motor.type() == now, o = zone(at(i), y, col() - 3, 36, () -> { p.motor(a.motor); p.show(back); });
            if (!seen(y, 36)) continue;
            Ui.box(g, at(i), y, col() - 3, 36, 1, 1, on || o ? Theme.COPPER : Theme.EDGE, on || o ? Theme.PICKED : Theme.FIELD);
            g.renderItem(PlanData.stackOf(a.motor.type().id), Math.round(at(i) + (col() - 19) / 2), Math.round(y) + 4);
            String k = s("motor_" + a.motor.type().key());
            int kw = Math.min(f.width(k), (int) col() - 7);
            Ui.fit(g, f, k, at(i) + (col() - 3 - kw) / 2, y + 24, (int) col() - 7, Theme.TEXT);
            if (o) p.tip = List.of(t("motor_" + a.motor.type().key()), t("motor_elegir"));
        }
        y += 42;
        y = row(g, "motor_c_cuantos", y, a -> "×" + a.motor.units(), null);
        y = row(g, "motor_c_da", y, a -> n(a.motor.gives()), a -> a.motor.gives() < a.motor.su() ? -1 : 0);
        y = row(g, "motor_c_rpm", y, a -> String.valueOf(a.motor.out()), a -> a.motor.out() != a.motor.rpm() ? -1 : 0);
        int room = all.stream().mapToInt(Lado::room).min().orElse(0), few = all.stream().mapToInt(Lado::blocks).min().orElse(0);
        y = row(g, "motor_c_ocupa", y, a -> { BlockPos z = a.d.size(); return z.getX() + "×" + z.getZ() + "×" + z.getY(); }, a -> a.room == room ? 1 : 0);
        y = row(g, "motor_c_bloques", y, a -> n(a.blocks), a -> a.blocks == few ? 1 : 0);
        y = row(g, "motor_c_carbon", y, a -> a.motor.coal() == 0 ? s("motor_c_nada") : n(a.motor.coal()), a -> a.motor.coal() == 0 ? 1 : 0);
        y = text(g, t("motor_lleva"), y + 2, Theme.ACCENT) + 3;
        for (Item i : items) {
            if (seen(y, 18)) {
                g.renderItem(new ItemStack(i), x + 9, Math.round(y));
                Ui.rect(g, x + 9, y + 17.5f, x + w - 10, y + 18, Theme.EDGE);
                for (int c = 0; c < all.size(); c++) {
                    Integer v = all.get(c).needs.get(i);
                    center(g, v == null ? "—" : n(v), c, y + 5, v == null ? Theme.MUTED : Theme.TEXT);
                }
                if (over(x + 8, y, w - 18, 18)) p.tip = List.of(i.getDescription());
            }
            y += 19;
        }
        return y;
    }
    private void center(GuiGraphics g, String v, int i, float y, int color) {
        int kw = Math.min(f.width(v), (int) col() - 4);
        Ui.fit(g, f, v, at(i) + (col() - 3 - kw) / 2, y, (int) col() - 4, color);
    }
    /** mark: 1 = el mejor, -1 = no llega a lo pedido. */
    private float row(GuiGraphics g, String key, float y, Function<Lado, String> v, Function<Lado, Integer> mark) {
        if (seen(y, 23)) {
            Ui.fit(g, f, s(key), x + 9, y, w - 20, Theme.MUTED);
            for (int i = 0; i < all.size(); i++) {
                int k = mark == null ? 0 : mark.apply(all.get(i));
                center(g, v.apply(all.get(i)), i, y + 10, k > 0 ? Theme.OK : k < 0 ? Theme.WARN : Theme.TEXT);
            }
            Ui.rect(g, x + 9, y + 21, x + w - 10, y + 21.5f, Theme.EDGE);
        }
        return y + 25;
    }
}
