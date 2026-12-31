package mx.linewright.client;

import mx.linewright.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Plan de toda la base: suma las lineas guardadas que se marquen. Se abre desde la mesa de dibujo y al cerrar vuelve a ella. */
final class BaseScreen extends Screen {
    /** Lineas ya calculadas, y tambien lo que cuesta cada maquina (como una linea mas). */
    private static final Map<PlanSpec, Conjunto.Linea> DONE = new HashMap<>();
    /** Tiempo por tick para calcular; siempre se calcula al menos una. */
    private static final long BUDGET = 8_000_000;
    private static final int HEAD = 30;

    private final Screen parent;
    private final InteractionHand hand;
    private List<PlanSpec> plans = List.of();
    private final Set<Integer> off = new HashSet<>();
    private Conjunto total = Conjunto.EMPTY;
    private List<PlanSpec> parts = List.of();
    private List<Existencias.Costo> costs = List.of();
    private List<Existencias.Renglon> rows = List.of();
    private List<Energia.Fuente> power = List.of();
    private boolean dirty = true, ready;
    /** late = ticks seguidos sin terminar el calculo; si son pocos se dejan los numeros de antes, para que no parpadee. */
    private int wait, recount, seen = epoch, late = 99;

    private record Zone(float x, float y, float w, float h, Runnable click) {}
    private interface Column { float draw(float y); }
    private final List<Zone> zones = new ArrayList<>();
    private List<Component> tip;
    private Font f;
    private float k = 1, clip0, clip1;
    private int mx, my, fx0, fy0, fx1, fy1;
    /** Columnas: lineas, materiales, maquinas y energia. */
    private final float[] cx = new float[3], cw = new float[3], scroll = new float[3], tall = new float[3];

    BaseScreen(Screen parent, InteractionHand hand) {
        super(Component.translatable("linewright.base.titulo"));
        this.parent = parent; this.hand = hand;
    }

    /** Cambiaron las recetas o se salio del mundo. */
    static void forget() { DONE.clear(); epoch++; }
    private static int epoch;

    private ItemStack stack() { var p = Minecraft.getInstance().player; return p == null || hand == null ? ItemStack.EMPTY : p.getItemInHand(hand); }
    private static Component t(String k, Object... a) { return Component.translatable("linewright.base." + k, a); }
    private static Component gui(String k, Object... a) { return Component.translatable("linewright.gui." + k, a); }
    private static String s(String k, Object... a) { return t(k, a).getString(); }
    private static String title(PlanSpec p) { return p.name().isBlank() ? PlanData.stackOf(p.target()).getHoverName().getString() : p.name(); }
    /** El objeto puede ser de un mod que ya no esta. */
    private static boolean exists(PlanSpec p) { return PlanData.stackOf(p.target()).getItem() != net.minecraft.world.item.Items.AIR; }
    private boolean on(int i) { return !off.contains(i) && exists(plans.get(i)); }

    /** Cantidades enormes en corto; las exactas salen en la ayuda. */
    private static String num(double v) {
        if (v < 1e6) return String.format(Locale.ROOT, "%,d", Math.round(v));
        String[] u = {"M", "G", "T", "P", "E"};
        int i = 0;
        for (v /= 1e6; v >= 1000 && i < u.length - 1; i++) v /= 1000;
        return String.format(Locale.ROOT, "%.1f%s", v, u[i]);
    }
    private static String amount(Thing th, long n) { return th.isFluid() ? num(n) + " mB" : "×" + num(n); }
    private static String rate(Thing th, double v) { return (v < 10 ? String.format(Locale.ROOT, "%.1f", v) : num(v)) + (th.isFluid() ? " mB" : ""); }

    // ---------- calculo, repartido en ticks ----------

    @Override public void tick() {
        if (!stack().is(Linewright.ESTUCHE.get())) { onClose(); return; }
        List<PlanSpec> now = stack().getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY).plans();
        if (now != plans && !now.equals(plans)) {
            if (now.size() != plans.size()) off.clear();
            plans = now;
            dirty = true;
        }
        if (seen != epoch) { seen = epoch; dirty = true; }
        late++;
        long start = System.nanoTime();
        if (dirty) {
            ready = false;
            if (!solve(plans, start)) return;
            List<Conjunto.Linea> l = new ArrayList<>();
            for (int i = 0; i < plans.size(); i++) if (on(i)) l.add(DONE.get(plans.get(i)));
            total = Conjunto.of(l);
            power = total.stress() > 0 ? Energia.options(total.stress()) : List.of();
            parts = new ArrayList<>();
            if (Ajustes.COSTO_MAQUINAS.get()) total.machines().forEach((id, c) -> parts.add(part(id, c)));
            if (DONE.size() > 300) DONE.keySet().retainAll(new HashSet<>(plans));
            dirty = false;
        }
        if (!ready) {
            if (!solve(parts, start)) return;
            costs = parts.stream().filter(BaseScreen::exists).map(p -> new Existencias.Costo(p.target(), DONE.get(p).nodes())).toList();
            ready = true;
            wait = Math.min(wait, 1);
            recount = 0;
        }
        late = 0;
        List<List<Solver.Node>> nodes = total.lines().stream().map(Conjunto.Linea::nodes).toList();
        if (--wait <= 0 && !nodes.isEmpty()) wait = Existencias.ask(nodes.stream().flatMap(List::stream).toList(), total.machines().keySet(), costs, false);
        if (--recount <= 0) { recount = 4; rows = Existencias.compareAll(nodes, total.machines(), costs); }
    }
    /** Lo que cuesta fabricar esas maquinas, con las recetas sugeridas. */
    private static PlanSpec part(ResourceLocation id, long count) { return new PlanSpec(id, (int) Math.min(count, 1_000_000), "", 1440, 128, false, Map.of()); }
    /** Calcula lo que falte de la lista; false si se acabo el tiempo de este tick. */
    private static boolean solve(List<PlanSpec> l, long start) {
        for (PlanSpec p : l) {
            if (DONE.containsKey(p) || !exists(p)) continue;
            PlanSpec q = p.sanitized();
            DONE.put(p, Conjunto.Linea.of(q, PlannerScreen.nodes(q)));
            if (System.nanoTime() - start > BUDGET) return false;
        }
        return true;
    }

    // ---------- acomodo ----------

    @Override protected void init() {
        k = Math.min(1, Math.min(width / 640f, height / 350f));
        width = Math.round(width / k); height = Math.round(height / k);
        int w = Math.min(width - 20, 800);
        fx0 = (width - w) / 2; fx1 = fx0 + w; fy0 = 14; fy1 = height - 12;
        cx[0] = fx0 + 8; cw[0] = Mth.clamp(w * 0.27f, 150, 210);
        cw[2] = Mth.clamp(w * 0.33f, 180, 250); cx[2] = fx1 - 8 - cw[2];
        cx[1] = cx[0] + cw[0] + 9; cw[1] = cx[2] - 9 - cx[1];
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    // ---------- dibujo ----------

    private boolean over(float x, float y, float w, float h) { return my >= clip0 && my < clip1 && mx >= x && mx < x + w && my >= y && my < y + h; }
    private boolean zone(float x, float y, float w, float h, Runnable r) {
        float a = Math.max(y, clip0), b = Math.min(y + h, clip1);
        if (b > a) zones.add(new Zone(x, a, w, b - a, r));
        return over(x, y, w, h);
    }
    private boolean busy() { return late > 3; }
    private boolean visible(float y, float h) { return y + h > clip0 && y < clip1; }
    private void check(GuiGraphics g, float x, float y, boolean on) {
        Ui.box(g, x, y, 12, 12, 1, 1, on ? Theme.COPPER_DARK : Theme.EDGE, on ? Theme.COPPER : Theme.FIELD);
        if (on) Ui.icon(g, Ui.CHECK, x + 1.5f, y + 1.5f, 9, Theme.ON_COPPER);
    }
    private void column(GuiGraphics g, int i, float y0, float y1, Column c) {
        float room = y1 - y0;
        boolean keep = i > 0 && busy();     // mientras calcula no se pierde el lugar donde se iba
        if (!keep) scroll[i] = Mth.clamp(scroll[i], 0, Math.max(0, tall[i] - room));
        g.flush();
        g.enableScissor((int) Math.floor(cx[i] * k), Math.round(y0 * k), (int) Math.ceil((cx[i] + cw[i]) * k), Math.round(y1 * k));
        clip0 = y0; clip1 = y1;
        float y = keep ? y0 : y0 - scroll[i], bottom = c.draw(y);
        if (!keep) tall[i] = bottom - y;
        g.flush();
        g.disableScissor();
        clip0 = 0; clip1 = height;
        if (keep || tall[i] <= room + 0.5f) return;
        float th = Math.max(8, room * room / tall[i]), ty = y0 + (room - th) * Mth.clamp(scroll[i] / (tall[i] - room), 0, 1);
        Ui.round(g, cx[i] + cw[i] - 2, ty, 2, th, 1, Theme.COPPER);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float pt) {
        Ui.shrink = k;
        f = Ui.font(Ui.gui());
        mx = Mth.floor(mouseX / k); my = Mth.floor(mouseY / k);
        zones.clear(); tip = null;
        clip0 = 0; clip1 = height;
        g.pose().pushPose();
        g.pose().scale(k, k, 1);
        g.fill(0, 0, width, height, 0xA0201C16);
        Ui.frame(g, fx0, fy0, fx1, fy1, 6);
        Ui.rect(g, fx0, fy0, fx1, fy1, Theme.PAPER);
        Ui.rect(g, fx0, fy0, fx1, fy0 + HEAD, Theme.PANEL);
        Ui.icon(g, Ui.PLAN, fx0 + 11, fy0 + 8, 14, Theme.COPPER);
        Ui.fit(g, f, title.getString(), fx0 + 32, fy0 + 7, fx1 - fx0 - 60, Theme.ACCENT);
        int n = Existencias.linked, away = Existencias.away;
        Ui.fit(g, f, (n == 0 ? gui("lista_solo") : away > 0 ? gui("lista_lejos", n, away) : n == 1 ? gui("lista_cofre1") : gui("lista_cofres", n)).getString(), fx0 + 32, fy0 + 18, fx1 - fx0 - 60, away > 0 ? Theme.WARN : Theme.MUTED);
        if (over(fx0 + 30, fy0 + 16, 220, 12)) tip = List.of(gui(away > 0 ? "lejos_ayuda" : "marcar_ayuda"));
        if (zone(fx1 - 20, fy0 + 7, 14, 14, this::onClose)) Ui.round(g, fx1 - 20, fy0 + 7, 14, 14, 1, Theme.PICKED);
        Ui.icon(g, Ui.CLOSE, fx1 - 18, fy0 + 9, 10, Theme.TEXT);

        // Pie: que quieren decir los totales
        List<FormattedCharSequence> help = f.split(t("pie"), fx1 - fx0 - 22);
        float end = fy1 - help.size() * 10 - 8;
        Ui.rect(g, fx0, end, fx1, fy1, Theme.PANEL);
        for (int i = 0; i < help.size(); i++) g.drawString(f, help.get(i), fx0 + 11, Math.round(end + 5 + i * 10), Theme.MUTED, false);

        float y = fy0 + HEAD + 5;
        for (int i = 1; i < 3; i++) Ui.rect(g, cx[i] - 5, y, cx[i] - 4.3f, end - 5, Theme.EDGE);
        lines(g, y, end - 4);
        materials(g, y, end - 4);
        Ui.icon(g, Ui.TOOLS, cx[2], y + 1, 10, Theme.ACCENT);
        Ui.fit(g, f, gui("maquinas").getString(), cx[2] + 14, y + 3, (int) cw[2] - 14, Theme.ACCENT);
        column(g, 2, y + 17, end - 4, q -> machines(g, q));

        Ui.corners(g, fx0 - 7, fy0 - 7, fx1 + 7, fy1 + 7, 12);
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        if (tip != null) Ui.tip(g, tip, Math.min(240, width / 2), mx, my, width, height);
        g.pose().popPose();
        g.pose().popPose();
        Ui.shrink = 1;
    }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float pt) {}

    /** Las lineas guardadas, con su palomita. */
    private void lines(GuiGraphics g, float y, float end) {
        float x = cx[0], w = cw[0];
        int can = 0, picked = 0;
        for (int i = 0; i < plans.size(); i++) { if (exists(plans.get(i))) can++; if (on(i)) picked++; }
        boolean all = can > 0 && picked == can;
        if (zone(x, y, w, 14, () -> { off.clear(); if (all) for (int i = 0; i < plans.size(); i++) off.add(i); dirty = true; })) tip = List.of(t(all ? "ninguna_ayuda" : "todas_ayuda"));
        check(g, x + 4, y + 1, all);
        Ui.fit(g, f, s("lineas", picked, plans.size()), x + 22, y + 3, (int) w - 24, Theme.TEXT);
        // Todas en una sola fabrica
        List<PlanSpec> join = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) if (on(i) && Motor.de(plans.get(i)) == null) join.add(plans.get(i));
        int kinds = (int) join.stream().flatMap(p -> java.util.stream.Stream.concat(java.util.stream.Stream.of(p.target()), Pedido.of(p.choices()).stream().map(Pedido.Otro::item))).distinct().count();
        boolean can2 = join.size() > 1 && kinds <= Pedido.MAX, o = zone(x, end - 19, w - 3, 18, () -> { if (can2 && parent instanceof PlannerScreen s) { minecraft.setScreen(s); s.take(Pedido.join(join, s("junta_nombre"), true)); } });
        Ui.box(g, x, end - 19, w - 3, 18, 1, 1, can2 ? Theme.COPPER_DARK : Theme.EDGE, can2 ? o ? Theme.COPPER_LIGHT : Theme.COPPER : Theme.PANEL);
        Ui.icon(g, Ui.PLAN, x + 6, end - 15, 10, can2 ? Theme.ON_COPPER : Theme.MUTED);
        Ui.fit(g, f, s("junta"), x + 20, end - 13, (int) w - 28, can2 ? Theme.ON_COPPER : Theme.MUTED);
        if (o) tip = List.of(kinds > Pedido.MAX ? t("junta_muchas", Pedido.MAX) : t("junta_ayuda"));
        end -= 23;
        column(g, 0, y + 17, end, q -> {
            for (int i = 0; i < plans.size(); i++, q += 26) if (visible(q, 24)) line(g, i, x, q, w - 5);
            return q;
        });
    }
    private void line(GuiGraphics g, int i, float x, float y, float w) {
        PlanSpec p = plans.get(i);
        boolean ok = exists(p), on = on(i);
        boolean o = ok ? zone(x, y, w, 24, () -> { if (!off.remove(i)) off.add(i); dirty = true; }) : over(x, y, w, 24);
        Ui.box(g, x, y, w, 24, 1, 1, o && ok ? Theme.COPPER : Theme.EDGE, on ? Theme.FIELD : Theme.PANEL);
        check(g, x + 4, y + 6, on);
        g.renderItem(PlanData.stackOf(p.target()), (int) x + 20, Math.round(y) + 4);
        int room = (int) w - 43;
        Ui.text(g, f, Ui.cut(f, ok ? title(p) : p.target().toString(), room), x + 40, y + 4, on ? Theme.TEXT : Theme.MUTED);
        Ui.small(g, f, Ui.cut(f, gui("en_min", p.qty(), p.minutes()).getString(), (int) (room / 0.85f)), x + 40, y + 14, 0.85f, Theme.MUTED);
        if (!o) return;
        if (!ok) { tip = List.of(gui("codigo_falta", p.target().toString())); return; }
        tip = new ArrayList<>(List.of(Component.literal(title(p))));
        Conjunto.Linea l = DONE.get(p);
        if (l == null) return;
        int count = l.machines().values().stream().mapToInt(c -> c).sum();
        tip.add(gui(l.steps() == 1 ? "resumen1" : "resumen", l.steps(), count).copy().withColor(Theme.MUTED));
        tip.add(Component.literal(num(l.stress()) + " SU, " + l.spec().rpm() + " rpm").withColor(Theme.MUTED));
        tip.add(t("una_vuelta").copy().withColor(Theme.OK));
        int left = l.base().size();
        for (var e : l.base().entrySet()) {
            if (tip.size() >= 12 && left > 1) { tip.add(Component.literal("  +" + left).withColor(Theme.MUTED)); break; }
            left--;
            tip.add(Component.literal("  " + amount(e.getKey(), e.getValue()) + "  ").append(e.getKey().name()).withColor(Theme.TEXT));
        }
        if (l.machines().isEmpty()) return;
        tip.add(gui("maquinas").copy().withColor(Theme.ACCENT));
        int stop = tip.size() + 8;
        left = l.machines().size();
        for (var e : l.machines().entrySet()) {
            if (tip.size() >= stop && left > 1) { tip.add(Component.literal("  +" + left).withColor(Theme.MUTED)); break; }
            left--;
            tip.add(Component.literal("  ×" + num(e.getValue()) + "  ").append(PlanData.stackOf(e.getKey()).getHoverName()).withColor(Theme.TEXT));
        }
    }

    private void materials(GuiGraphics g, float y, float end) {
        float x = cx[1], w = cw[1];
        Ui.icon(g, Ui.LIST, x, y + 1, 10, Theme.OK);
        Ui.fit(g, f, gui("lista").getString(), x + 14, y + 3, (int) w - 14, Theme.OK);
        if (zone(x, y + 15, w, 15, () -> { Ajustes.flip(Ajustes.COSTO_MAQUINAS); dirty = true; })) tip = List.of(gui("costo_ayuda"));
        check(g, x, y + 17, Ajustes.COSTO_MAQUINAS.get());
        Ui.fit(g, f, gui("costo").getString(), x + 17, y + 19, (int) w - 18, Theme.TEXT);
        column(g, 1, y + 33, end, q -> {
            if (busy()) {
                List<PlanSpec> l = dirty ? plans : parts;
                long known = l.stream().filter(p -> DONE.containsKey(p) || !exists(p)).count();
                Ui.fit(g, f, s("calculando", known, l.size()), x + 2, q + 4, (int) w - 8, Theme.MUTED);
                return q + 16;
            }
            if (total.lines().isEmpty()) return Ui.paragraph(g, f, t("ninguna"), x + 2, q + 4, (int) w - 8, Theme.MUTED);
            Existencias.Clase last = null;
            for (var r : rows) {
                if (r.clase() == Existencias.Clase.MAQUINA) continue;
                if (r.clase() != last) {
                    last = r.clase();
                    Ui.text(g, f, gui("clase_" + last.name().toLowerCase(Locale.ROOT)), x + 1, q + 3, last == Existencias.Clase.BASE ? Theme.OK : Theme.INFO);
                    q += 14;
                }
                if (visible(q, 24)) row(g, r, x, q, w - 5);
                q += 26;
            }
            return q;
        });
    }
    /** Un material o una maquina: cuanto se tiene de lo que se pide. */
    private void row(GuiGraphics g, Existencias.Renglon r, float x, float y, float w) {
        boolean ok = r.missing() <= 0, o = over(x, y, w, 24), base = r.clase() == Existencias.Clase.BASE, machine = r.clase() == Existencias.Clase.MAQUINA;
        Thing th = r.thing();
        Ui.box(g, x, y, w, 24, 1, 1, o ? Theme.COPPER : Theme.EDGE, ok ? Theme.NODE_BASE : Theme.FIELD);
        if (!ok && r.use() > 0) Ui.rect(g, x + 1, y + 21.5f, x + 1 + (w - 2) * (float) ((double) r.use() / r.need()), y + 23, Theme.COPPER_LIGHT);
        g.renderItem(new ItemStack(th.icon()), (int) x + 3, Math.round(y) + 4);
        String have = (Existencias.known ? num(r.use()) + " / " : "") + num(r.need()) + (th.isFluid() ? " mB" : "");
        float hw = f.width(have);
        Ui.text(g, f, have, x + w - 17 - hw, y + 8, ok ? Theme.OK : r.clase() == Existencias.Clase.HECHO ? Theme.INFO : r.use() > 0 ? Theme.WARN : Theme.MUTED);
        if (ok) Ui.icon(g, Ui.CHECK, x + w - 13, y + 7, 10, Theme.OK);
        List<Conjunto.Linea> makers = base ? total.makers().getOrDefault(th, List.of()) : List.of();
        double hour = base ? total.hourly().getOrDefault(th, 0.0) : 0;
        String note = !makers.isEmpty() ? s("hace", makers.get(0).title()) : hour > 0 ? s("hora", rate(th, hour)) : r.machines() >= r.need() && r.machines() > 0 ? gui("solo_maquinas").getString() : null;
        int room = (int) (w - 43 - hw);
        Ui.fit(g, f, th.name().getString(), x + 23, y + (note == null ? 8 : 3), room, Theme.TEXT);
        if (note != null) Ui.small(g, f, Ui.cut(f, note, (int) (room / 0.8f)), x + 23, y + 13, 0.8f, makers.isEmpty() ? Theme.MUTED : Theme.INFO);
        if (!o) return;
        tip = new ArrayList<>(List.of(th.name()));
        if (!r.also().isEmpty()) tip.add(gui("tambien_cuenta", r.also().stream().limit(3).map(z -> z.name().getString()).collect(java.util.stream.Collectors.joining(", ")) + (r.also().size() > 3 ? "…" : "")).copy().withColor(Theme.INFO));
        if (Existencias.known) {
            tip.add(gui("contigo", th.amount(r.mine())).copy().withColor(Theme.MUTED));
            if (Existencias.linked > 0) tip.add(gui("en_cofres", th.amount(r.chest())).copy().withColor(Theme.MUTED));
            if (r.clase() == Existencias.Clase.HECHO) tip.add(gui("hecho_ayuda").copy().withColor(Theme.INFO));
            else tip.add(ok ? gui("completo").copy().withColor(Theme.OK) : gui("te_falta", th.amount(r.missing())).copy().withColor(Theme.WARN));
        }
        if (hour > 0) tip.add(t("hora_ayuda", rate(th, hour)).copy().withColor(Theme.MUTED));
        for (Conjunto.Linea l : makers.subList(0, Math.min(3, makers.size()))) tip.add(t("hace_ayuda", l.title(), l.spec().qty(), l.spec().minutes()).copy().withColor(Theme.INFO));
        if (r.machines() > 0) tip.add(gui("para_maquinas", th.amount(r.machines()).replace("×", "")).copy().withColor(Theme.INFO));
        if (!base && !machine) return;
        // Cuanto pide cada linea
        List<Component> by = new ArrayList<>();
        for (Conjunto.Linea l : total.lines()) {
            long c = base ? l.base().getOrDefault(th, 0L) : l.machines().getOrDefault(th.id(), 0);
            if (c > 0) by.add(Component.literal("  " + amount(th, c) + "  " + l.title()).withColor(Theme.TEXT));
        }
        if (by.isEmpty()) return;
        tip.add(t("por_linea").copy().withColor(Theme.ACCENT));
        tip.addAll(by.subList(0, Math.min(8, by.size())));
        if (by.size() > 8) tip.add(Component.literal("  +" + (by.size() - 8)).withColor(Theme.MUTED));
    }

    /** Maquinas de todas las lineas y con que moverlas. */
    private float machines(GuiGraphics g, float y) {
        if (busy() || total.lines().isEmpty()) return y;
        float x = cx[2], w = cw[2] - 5;
        if (total.machines().isEmpty()) y = Ui.paragraph(g, f, t("sin_maquinas"), x + 2, y + 2, (int) w - 4, Theme.MUTED) + 4;
        for (var r : rows) if (r.clase() == Existencias.Clase.MAQUINA) { if (visible(y, 24)) row(g, r, x, y, w); y += 26; }
        y += 4;
        Ui.icon(g, Ui.BOLT, x, y + 1, 10, Theme.COPPER);
        String su = num(total.stress()) + " SU";
        Ui.fit(g, f, gui("energia").getString(), x + 14, y + 3, (int) (w - 20 - f.width(su)), Theme.ACCENT);
        Ui.text(g, f, su, x + w - f.width(su), y + 3, Theme.TEXT);
        if (over(x, y, w, 14)) tip = List.of(t("su_ayuda"));
        y += 16;
        if (total.stress() <= 0) return Ui.paragraph(g, f, t("sin_giro"), x + 2, y, (int) w - 4, Theme.MUTED);
        if (power.isEmpty()) return y;
        y = Ui.paragraph(g, f, gui("energia_elige"), x + 2, y, (int) w - 4, Theme.OK) + 3;
        int rpm = total.lines().stream().filter(l -> l.stress() > 0).mapToInt(l -> l.spec().rpm()).max().orElse(0);
        for (Energia.Fuente q : power) {
            List<FormattedCharSequence> sub = f.split(gui("energia_" + q.id().getPath(), q.args()), (int) w - 28);
            float rh = 20 + sub.size() * 10;
            if (visible(y, rh)) {
                boolean o = over(x, y, w, rh);
                Ui.box(g, x, y, w, rh, 1, 1, o ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
                g.renderItem(PlanData.stackOf(q.id()), (int) x + 3, Math.round(y) + 3);
                String c = "×" + num(q.count());
                Ui.text(g, f, c, x + w - 5 - f.width(c), y + 5, Theme.ACCENT);
                Ui.fit(g, f, PlanData.stackOf(q.id()).getHoverName().getString(), x + 23, y + 5, (int) w - 32 - f.width(c), Theme.TEXT);
                for (int i = 0; i < sub.size(); i++) g.drawString(f, sub.get(i), (int) x + 23, Math.round(y + 16 + i * 10), Theme.MUTED, false);
                if (o && q.rpm() < rpm) tip = List.of(gui("energia_subir", q.rpm(), rpm));
            }
            y += rh + 3;
        }
        return y;
    }

    // ---------- interaccion ----------

    @Override public boolean mouseClicked(double x, double y, int button) {
        x /= k; y /= k;
        if (button == 0) for (int i = zones.size() - 1; i >= 0; i--) {
            Zone z = zones.get(i);
            if (x < z.x || x >= z.x + z.w || y < z.y || y >= z.y + z.h) continue;
            z.click.run();
            minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1f, 0.2f));
            return true;
        }
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double sx, double sy) {
        x /= k;
        int i = x < cx[1] - 5 ? 0 : x < cx[2] - 5 ? 1 : 2;
        scroll[i] -= (float) Math.signum(sy) * 26;     // column() lo deja dentro de los limites
        return true;
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (super.keyPressed(key, scan, mods)) return true;
        if (minecraft.options.keyInventory.matches(key, scan)) { onClose(); return true; }
        return false;
    }
}
