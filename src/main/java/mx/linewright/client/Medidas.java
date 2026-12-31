package mx.linewright.client;

import mx.linewright.Ajustes;
import mx.linewright.Espacio;
import mx.linewright.Estilo;
import mx.linewright.Motor;
import mx.linewright.PlanSpec;
import mx.linewright.Solver;
import mx.linewright.Traza;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.Util;

import java.util.*;

/** Cajon "espacio": cuanto puede ocupar la linea ya construida, y como queda acomodada vista desde arriba. */
class Medidas extends Cajon {
    /** Un color por paso; se repiten si hay muchos, y el numero dice cual es. */
    private static final int[] INKS = {0xFFC8643C, 0xFF2F7F8F, 0xFF7A9A3A, 0xFF8A5AA8, 0xFFD09A2C, 0xFF3F6FB0, 0xFFB0486A, 0xFF4E8F62};
    private final EditBox[] boxes = new EditBox[4];
    private Font boxFont;
    PlanSpec spec;
    private Solver solver;
    private PlanSpec last;
    private long since;
    Traza.Dibujo d;
    /** Cuantas en version mini harian lo mismo sin ningun paso a mano; 0 si no viene al caso. */
    private int whole;

    Medidas(PlannerScreen p) { super(p); }

    final void refresh() {
        PlanSpec now = p.spec();
        // Mientras se escribe no se acomoda con cada numero
        long t = Util.getMillis();
        if (!now.equals(last)) { last = now; since = t; }
        if (d != null && now.equals(spec) && solver == PlannerScreen.solver()) return;
        if (d != null && t - since < 300) return;
        spec = now;
        solver = PlannerScreen.solver();
        d = Traza.draw(PlannerScreen.nodes(now), now);
        plans.clear();
        walls = null;
        whole = 0;
        if (now.mini() || !now.belts() || d.hand().isEmpty()) return;
        PlanSpec small = new PlanSpec(now.target(), now.qty(), now.name(), now.minutes(), now.rpm(), now.manual(), now.choices(), now.space(), true, true, false, 0, now.style());
        Traza.Dibujo m = Traza.draw(PlannerScreen.nodes(small), small);
        if (m.belts() && m.hand().isEmpty()) whole = copies(m);
    }

    @Override int icon() { return Ui.SPACE; }
    @Override Component title() { return t("espacio_titulo"); }
    @Override Component sub() { return t("espacio_sub"); }
    @Override Component note() { return t(d != null && d.wheels() > 0 ? "espacio_nota_ruedas" : d != null && d.belts() ? "espacio_nota_bandas" : "espacio_nota"); }

    @Override float body(GuiGraphics g, float y, float pt) {
        refresh();
        y = text(g, t("espacio_maximo"), y, Theme.ACCENT) + 2;
        float each = (w - 18) / 3f;
        for (int i = 0; i < 3; i++) input(g, i, x + 8 + each * i, y, each - 5, pt);
        y += 34;
        float two = (w - 18) / 3f;
        for (int i = 0; i < 3; i++) {
            int way = i;
            boolean now = p.style() == i, o = zone(x + 8 + two * i, y, two, 17, () -> p.style(way));
            Ui.box(g, x + 8 + two * i, y, two, 17, 1, 1, now || o ? Theme.COPPER : Theme.EDGE, now ? Theme.PICKED : Theme.FIELD);
            String k = s(i == 0 ? "espacio_solas" : i == 1 ? "espacio_bandas" : "espacio_mini");
            int kw = Math.min(f.width(k), (int) two - 8);
            Ui.fit(g, f, k, x + 8 + two * i + (two - kw) / 2, y + 5, (int) two - 8, now ? Theme.TEXT : Theme.MUTED);
        }
        y += 23;
        if (p.style() > 0) {
            // La fuente de giro y los pedidos: con esto la linea trabaja sola
            float half = (w - 18) / 2f;
            Ui.fit(g, f, s("fuente"), x + 8, y, (int) half - 5, Theme.MUTED);
            boolean o = zone(x + 8, y + 11, half - 5, 18, p::nextSource);
            Ui.box(g, x + 8, y + 11, half - 5, 18, 1, 1, p.source || o ? Theme.COPPER : Theme.EDGE, p.source ? Theme.PICKED : Theme.FIELD);
            Ui.icon(g, p.source ? Ui.CHECK : Ui.BOLT, x + 13, y + 15, 10, p.source ? Theme.OK : Theme.MUTED);
            Ui.fit(g, f, s(p.source ? "motor_" + p.drive().key() : "fuente_no"), x + 27, y + 16, (int) half - 27, p.source ? Theme.TEXT : Theme.MUTED);
            if (o) p.tip = List.of(t("fuente_ayuda"));
            boolean many = !mx.linewright.Pedido.of(p.spec().choices()).isEmpty();      // con varios productos cada barril para solo
            if (!many) input(g, 3, x + 8 + half, y, half, pt);
            if (!many && over(x + 8 + half, y + 11, half, 18)) p.tip = List.of(t("mantener_ayuda"));
            y += 34;
        }
        y = edificio(g, y);
        if (d.parts().isEmpty()) return text(g, t("fantasma_nada"), y, Theme.MUTED);

        Ui.box(g, x + 8, y, w - 18, 34, 1, 1, d.fits() ? Theme.EDGE : Theme.WARN, Theme.FIELD);
        BlockPos z = d.size();
        Ui.icon(g, d.fits() ? Ui.CHECK : Ui.CLOSE, x + 13, y + 5, 10, d.fits() ? Theme.OK : Theme.WARN);
        String size = z.getX() + " × " + z.getZ() + " × " + z.getY();
        Ui.fit(g, f, d.fits() ? s("espacio_ocupa", size) : s("espacio_no_cabe", size), x + 28, y + 6, w - 48, d.fits() ? Theme.TEXT : Theme.WARN);
        String more = d.wheels() > 0 && d.gears().ends().isEmpty() ? s("espacio_sin_puntas") : s("espacio_puntas", d.gears().ends().size());
        if (d.floors().size() > 1) more = s("espacio_pisos", d.floors().size()) + "  ·  " + more;
        Ui.fit(g, f, more, x + 28, y + 19, w - 48, Theme.MUTED);
        y += 39;
        if (spec.mini() && d.belts()) y = text(g, makes(spec, d), y, Theme.TEXT) + 3;
        // Los pasos guardan un poco de lo suyo: con lo justo, a una fabrica de muchos pasos le faltan las ultimas piezas
        if (spec.mini() && d.belts()) y = text(g, t("espacio_guarda"), y, Theme.MUTED) + 3;
        if (d.wheels() != 0) y = text(g, engine(d), y, d.wheels() > 0 ? Theme.TEXT : Theme.WARN) + 3;
        if (spec.keep() > 0 && d.belts()) y = text(g, d.keep() > 0 ? t("mantiene", d.keep(), d.keep() - Math.max(1, d.keep() / 4)) : t("mantiene_no"), y, d.keep() > 0 ? Theme.TEXT : Theme.WARN) + 3;
        if (!spec.style().isEmpty()) {
            var l = Component.empty();
            int i = 0;
            if (walls == null) walls = Estilo.count(d);
            for (var e : walls.entrySet()) if (i++ < 7) l.append(i == 1 ? "" : ", ").append(e.getValue() + " × ").append(e.getKey().getName());
            y = text(g, d.built() ? t("edificio_lleva", l) : t("edificio_grande"), y, d.built() ? Theme.TEXT : Theme.WARN) + 3;
        }
        if (d.cut()) y = text(g, t("espacio_corta", Traza.MAX), y, Theme.WARN) + 3;
        if (spec.belts() && !d.belts()) y = text(g, t("espacio_sin_bandas"), y, Theme.WARN) + 3;
        if (!d.hand().isEmpty()) y = text(g, t("espacio_mano", Fantasma.names(d.hand())), y, Theme.WARN) + 3;
        if (whole > 0) y = text(g, whole == 1 ? t("mini_completa") : t("mini_completas", whole), y, Theme.INFO) + 3;

        float half = (w - 22) / 2f;
        button(g, x + 8, y, half, Ui.GHOST, "espacio_fantasma", p::ghost);
        button(g, x + 12 + half, y, half, Ui.SHEET, "espacio_esquema", p::schematic);
        y += 25;
        y = capas(g, y);

        for (int i = 0; i < d.floors().size(); i++) {
            y = text(g, d.floors().size() == 1 ? t("espacio_arriba") : t("espacio_piso", i + 1, d.floors().get(i)), y, Theme.ACCENT) + 2;
            y = map(g, i, y) + 6;
        }
        return y;
    }

    /** El edificio: de que es, y que tanto lleva. */
    final float edificio(GuiGraphics g, float y) {
        float half0 = (w - 18) / 2f;
        Ui.fit(g, f, s("edificio"), x + 8, y, w - 18, Theme.MUTED);
        String now = p.style;
        boolean none = now.isEmpty(), a = zone(x + 8, y + 11, half0 - 5, 18, () -> p.style = Estilo.next(now));
        Ui.box(g, x + 8, y + 11, half0 - 5, 18, 1, 1, !none || a ? Theme.COPPER : Theme.EDGE, none ? Theme.FIELD : Theme.PICKED);
        if (!none && seen(y + 11, 18)) g.renderItem(new net.minecraft.world.item.ItemStack(Estilo.icon(now)), x + 11, Math.round(y) + 12);
        Ui.fit(g, f, s(none ? "edificio_no" : "edificio_" + Estilo.material(now)), x + (none ? 14 : 30), y + 16, (int) half0 - (none ? 14 : 30), none ? Theme.MUTED : Theme.TEXT);
        if (a) p.tip = List.of(t("edificio_ayuda"));
        if (!none) {
            boolean b = zone(x + 8 + half0, y + 11, half0, 18, () -> p.style = Estilo.of(Estilo.material(now), Estilo.level(now) % 3 + 1));
            Ui.box(g, x + 8 + half0, y + 11, half0, 18, 1, 1, b ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
            Ui.fit(g, f, s("edificio_nivel" + Estilo.level(now)), x + 13 + half0, y + 16, (int) half0 - 8, Theme.TEXT);
            if (b) p.tip = List.of(t("edificio_nivel_ayuda"));
        }
        return y + 34;
    }
    /** El interruptor de construir por capas. */
    final float capas(GuiGraphics g, float y) {
        boolean by = Ajustes.CAPAS.get(), on = zone(x + 8, y, w - 18, 14, () -> Ajustes.flip(Ajustes.CAPAS));
        Ui.box(g, x + 8, y + 1, 11, 11, 1, 1, on || by ? Theme.COPPER : Theme.EDGE, by ? Theme.PICKED : Theme.FIELD);
        if (by) Ui.icon(g, Ui.CHECK, x + 9.5f, y + 2.5f, 8, Theme.OK);
        Ui.fit(g, f, s("por_capas"), x + 24, y + 3, w - 40, Theme.TEXT);
        if (on) p.tip = List.of(t("por_capas_ayuda"));
        return y + 20;
    }

    /** El motor que trae la linea, y como se arranca. */
    static Component engine(Traza.Dibujo d) {
        if (d.engine() == Motor.Tipo.WHEELS) return d.wheels() > 0 ? t("ruedas", d.wheels()) : t("ruedas_no");
        return d.wheels() <= 0 ? t("motor_linea_no") : t("motor_linea", t("motor_" + d.engine().key()), d.wheels()).append(" ").append(Component.translatable("linewright.motor.arranca_" + d.engine().key()))
                .append(Motor.coal(d.engine(), d.wheels()) > 0 ? Component.literal(" ").append(t("motor_gasta_linea", String.format(java.util.Locale.ROOT, "%,d", Motor.coal(d.engine(), d.wheels())))) : Component.empty());
    }
    /** Cuanto hace la version mini en el tiempo pedido. */
    static Component makes(PlanSpec p, Traza.Dibujo d) {
        long n = Math.max(1, (long) Math.floor(p.qty() * d.share()));
        return d.share() >= 1 ? t("espacio_alcanza", p.qty(), p.minutes()) : t("espacio_hace", n, p.minutes(), p.qty(), copies(d));
    }
    private static int copies(Traza.Dibujo d) { return (int) Math.ceil(1 / Math.max(1e-4, d.share()) - 1e-6); }
    /** 0 = maquina, 1 = lleva material, 2 = lleva giro. */
    private static int way(net.minecraft.world.level.block.state.BlockState s) {
        return switch (net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath()) {
            case "shaft", "cogwheel", "large_cogwheel", "gearbox", "encased_chain_drive", "clutch", "large_water_wheel" -> 2;
            case "belt", "andesite_belt_funnel", "brass_belt_funnel", "chute", "smart_chute", "fluid_pipe", "mechanical_pump", "andesite_casing", "hopper", "glass", "brass_funnel", "item_vault", "stockpile_switch", "redstone_link", "stone_bricks", "water", "sail_frame" -> 1;
            default -> 0;
        };
    }
    /** Lo que se ve de un piso desde arriba, ya escogido: se arma una vez por dibujo y no en cada cuadro. */
    private record Cell(int x, int z) {}
    private record Plano(Map<Cell, Traza.Pieza> seen, Set<Cell> shafts, Map<Cell, Traza.Barril> barrels) {}
    private final Map<Integer, Plano> plans = new HashMap<>();
    private Map<net.minecraft.world.level.block.Block, Integer> walls;
    private Plano plan(int low, int top) {
        // En la torre los embudos quedan encima de las maquinas y las taparian
        boolean tower = d.tower();
        Map<Cell, Traza.Pieza> seen = new HashMap<>();
        Set<Cell> shafts = new HashSet<>();
        for (BlockPos q : d.gears().parts().keySet()) if (q.getY() >= low && q.getY() < top) shafts.add(new Cell(q.getX(), q.getZ()));
        for (Traza.Pieza q : d.parts()) if (q.step() >= 0 && q.pos().getY() >= low && q.pos().getY() < top) seen.merge(new Cell(q.pos().getX(), q.pos().getZ()), q, (a, b) -> tower && way(a.state()) == 0 != (way(b.state()) == 0) ? way(a.state()) == 0 ? a : b : a.pos().getY() > b.pos().getY() ? a : b);
        Map<Cell, Traza.Barril> barrels = new HashMap<>();
        for (Traza.Barril q : d.barrels()) if (q.pos().getY() >= low && q.pos().getY() < top) barrels.put(new Cell(q.pos().getX(), q.pos().getZ()), q);
        return new Plano(seen, shafts, barrels);
    }
    /** El piso visto desde arriba; quien la coloca esta parado abajo del dibujo. */
    final float map(GuiGraphics g, int floor, float y) {
        int low = d.floors().get(floor), top = floor + 1 < d.floors().size() ? d.floors().get(floor + 1) : Integer.MAX_VALUE;
        BlockPos z = d.size();
        // Si hay limite y cupo, la hoja es el espacio pedido: se ve lo que sobra
        int wide = d.fits() ? Math.max(z.getX(), spec.space().wide()) : z.getX(), deep = d.fits() ? Math.max(z.getZ(), spec.space().deep()) : z.getZ();
        float room = w - 20, u = Mth.clamp(Math.min(room / wide, 170f / deep), 1, 12);
        if (u * wide > room) u = room / wide;
        float x0 = x + 9 + (room - u * wide) / 2, h = u * deep;
        if (!seen(y, h)) return y + h;
        Ui.box(g, x0 - 1, y - 1, u * wide + 2, h + 2, 0, 1, Theme.EDGE, Theme.FIELD);
        float left = x0 + u * (wide - z.getX()) / 2;
        float gap = u > 5 ? 0.6f : 0;
        Plano plan = plans.computeIfAbsent(floor, k -> plan(low, top));
        int right = z.getX() / 2;
        for (Cell c : plan.shafts) { float cx = left + (right - c.x) * u, cy = y + h - (c.z + 1) * u; Ui.rect(g, cx + u * 0.3f, cy + u * 0.3f, cx + u * 0.7f, cy + u * 0.7f, Theme.MUTED); }
        // Del edificio solo se ve la pared, y su puerta
        if (floor == 0) for (Traza.Pieza q : d.parts()) if (q.step() < 0 && q.pos().getY() == 1) {
            float cx = left + (right - q.pos().getX()) * u, cy = y + h - (q.pos().getZ() + 1) * u;
            boolean door = q.state().getBlock() instanceof net.minecraft.world.level.block.DoorBlock;
            Ui.rect(g, cx, door ? cy + u * 0.6f : cy, cx + u, cy + u, door ? Theme.COPPER : Theme.EDGE);
            if (over(cx, cy, u, u)) p.tip = List.of(q.state().getBlock().getName());
        }
        // En un motor lo que se busca es la fuente de giro
        var engine = Motor.idOf(spec) == null ? null : net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(Motor.idOf(spec));
        float[][] mid = new float[d.steps().size()][3];
        int[] num = Fantasma.numbers(engine == null ? spec : null, d);
        for (var e : plan.seen.entrySet()) {
            float cx = left + (right - e.getKey().x) * u, cy = y + h - (e.getKey().z + 1) * u;
            Traza.Pieza q = e.getValue();
            boolean o = over(cx, cy, u, u);
            int ink = INKS[q.step() % INKS.length], way = d.belts() || engine != null ? way(q.state()) : 0;
            if (q.state().is(engine)) way = 0;
            Traza.Barril box = plan.barrels.get(e.getKey());
            if (way > 0 && box == null) {
                // Lo que solo lleva giro o material se dibuja tenue: lo que se busca son las maquinas
                float in = way == 2 ? u * 0.3f : gap;
                Ui.rect(g, cx + in, cy + in, cx + u - in, cy + u - in, o ? Theme.COPPER : way == 2 ? Theme.MUTED : FastColor.ARGB32.lerp(0.6f, ink, Theme.FIELD));
                if (o) p.tip = List.of(q.icon().isEmpty() ? q.state().getBlock().getName() : q.icon().getHoverName().copy());
                continue;
            }
            Ui.rect(g, cx + gap, cy + gap, cx + u - gap, cy + u - gap, o ? FastColor.ARGB32.lerp(0.4f, ink, 0xFFFFFFFF) : ink);
            if (box != null) {
                Ui.rect(g, cx, cy, cx + u, cy + u, Theme.GRAPHITE);
                Ui.rect(g, cx + u * 0.2f, cy + u * 0.2f, cx + u * 0.8f, cy + u * 0.8f, o ? Theme.COPPER : box.use().equals("end") ? 0xFF58C06A : 0xFFFFFFFF);
                if (o) p.tip = Fantasma.barrels(d, box.pos());
                continue;
            }
            float[] m = mid[q.step()];
            if (m[2]++ == 0) { m[0] = cx + u / 2; m[1] = cy + u / 2; }
            if (o) p.tip = List.of(Component.literal(num[q.step()] + ". ").append(d.steps().get(q.step()).thing().name()), (q.icon().isEmpty() ? q.state().getBlock().getName() : q.icon().getHoverName().copy()).withColor(Theme.ACCENT));
        }
        if (u >= 4) for (int i = 0; i < mid.length; i++) if (mid[i][2] > 0) {
            String n = String.valueOf(num[i]);
            float r = n.length() > 1 ? 5 : 3.8f;
            Ui.disc(g, mid[i][0], mid[i][1], r, Theme.GRAPHITE);
            Ui.small(g, f, n, mid[i][0] - f.width(n) * 0.3f, mid[i][1] - 2.6f, 0.6f, 0xFFFFFFFF);
        }
        return y + h;
    }

    final void button(GuiGraphics g, float bx, float y, float bw, int icon, String key, Runnable r) {
        boolean o = zone(bx, y, bw, 19, r);
        Ui.box(g, bx, y, bw, 19, 1, 1, o ? Theme.COPPER : Theme.EDGE, o ? Theme.PICKED : Theme.FIELD);
        Ui.icon(g, icon, bx + 5, y + 4.5f, 10, Theme.ACCENT);
        Ui.fit(g, f, s(key), bx + 19, y + 6, (int) bw - 23, Theme.TEXT);
    }

    private int side(int i) { Espacio e = p.space(); return i == 0 ? e.wide() : i == 1 ? e.deep() : i == 2 ? e.high() : p.keep; }
    /** Cuadro de una medida; vacio es sin limite. Un clic lo selecciona completo. */
    private void input(GuiGraphics g, int i, float bx, float y, float bw, float pt) {
        String name = s(i == 0 ? "espacio_ancho" : i == 1 ? "espacio_largo" : i == 2 ? "espacio_alto" : "mantener");
        if (boxFont != f) { boxFont = f; Arrays.fill(boxes, null); }
        if (boxes[i] == null) {
            EditBox b = boxes[i] = new EditBox(f, 0, 0, (int) bw - 10, 10, Component.literal(name));
            b.setBordered(false);
            b.setMaxLength(i == 3 ? 6 : 3);
            b.setTextColor(Theme.TEXT);
            b.setFilter(v -> i == 3 ? v.matches("[0-9]{0,6}") : v.matches("[0-9]{0,3}") && (v.isEmpty() || Integer.parseInt(v) <= Espacio.MAX));
            b.setValue(side(i) == 0 ? "" : String.valueOf(side(i)));
            b.setResponder(v -> {
                int n = v.isEmpty() ? 0 : Integer.parseInt(v);
                if (i == 3) { p.keep = n; return; }
                Espacio e = p.space();
                p.space(new Espacio(i == 0 ? n : e.wide(), i == 1 ? n : e.deep(), i == 2 ? n : e.high()).sanitized());
            });
        }
        EditBox b = boxes[i];
        Ui.fit(g, f, name, bx, y, (int) bw, Theme.MUTED);
        boolean o = zone(bx, y + 11, bw, 18, () -> { p.setFocused(b); b.moveCursorToEnd(false); b.setHighlightPos(0); });
        Ui.box(g, bx, y + 11, bw, 18, 1, 1, o || b.isFocused() ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
        if (b.getValue().isEmpty() && !b.isFocused()) Ui.fit(g, f, s(i == 3 ? "mantener_no" : "espacio_libre"), bx + 5, y + 16, (int) bw - 10, Theme.MUTED);
        b.setX(Math.round(bx) + 5);
        b.setY(Math.round(y) + 16);
        b.render(g, 0, 0, pt);
    }
}
