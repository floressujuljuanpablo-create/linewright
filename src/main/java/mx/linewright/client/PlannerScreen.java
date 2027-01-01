package mx.linewright.client;

import mx.linewright.*;
import mx.linewright.net.EstuchePayload;
import mx.linewright.net.SavePlanPayload;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;
import java.util.function.IntConsumer;

/** Pantalla del planificador. Con el portaplanos en la mano muestra ademas la lista de planos guardados. */
public class PlannerScreen extends Screen {
    private static final int[] MINUTES = {1, 5, 10, 20, 30, 60, 120}, RPMS = {16, 32, 64, 128, 256};
    private static final int HEAD = 28, FOOT = 58, SIGN = 178;
    /** Cuadros abiertos, con la imagen de como se fabrica cada paso. Se recuerda mientras el juego siga abierto. */
    private static boolean expanded = true;
    private static Solver solver;
    private static Object solverFor;
    private static List<Item> allItems;

    private final InteractionHand hand;
    private final boolean book;
    private EditBox search, qtyBox, nameBox;
    private Item target;
    private int qty = 64, minutes = 10, rpm = 128, index = -1;
    private String name = "";
    private boolean manual;
    private final Map<String, String> choices = new LinkedHashMap<>();
    private Diagram diagram;
    private Map<ResourceLocation, Integer> machines = Map.of();
    private Map<Thing, Long> spare = Map.of();
    private double stress;
    private final List<Item> suggestions = new ArrayList<>();

    private float panX, panY, zoom = 1;
    private boolean dragging, fitted;
    private double travel;
    private Solver.Node pressed;
    private int menu;                   // 0 nada, 1 tiempo, 2 velocidad
    private Thing detail;
    private int detailScroll, planScroll, askDelete = -1, listScroll, wait;
    private boolean list, power;
    /** Cajon con archivo propio (ampliar, comparar); null = ninguno. */
    private Cajon cajon;
    /** La linea como se abrio o se guardo por ultima vez: lo que ya se construyo. */
    private PlanSpec built;
    private List<Existencias.Costo> costs = List.of();
    private List<Existencias.Renglon> rows = List.of();
    /** Pantalla a la que se regresa si se llego desde JEI o desde un cofre. */
    private Screen parent;
    private String status = "";
    private long statusUntil;

    private record Zone(float x, float y, float w, float h, Runnable click) {}
    private final List<Zone> zones = new ArrayList<>();
    List<Component> tip;
    private ItemStack tipStack = ItemStack.EMPTY;
    Font f;
    private int mx, my;
    /** Tamano real de la interfaz; con la escala del juego muy grande se trabaja en una hoja mas amplia y se encoge. */
    float k = 1;
    // Zonas de la pantalla: marco (fx), lista de la derecha (desde px0), lienzo (cx), buscador (hx) y cuadro de datos (sg)
    private int fx0, fy0, fx1, fy1, px0, cx0, cy0, cx1, cy1, hx, sg;

    public PlannerScreen(InteractionHand hand, PlanData sheet) {
        super(Component.translatable("linewright.gui.titulo"));
        this.hand = hand;
        book = sheet == null && stack().is(Linewright.ESTUCHE.get());
        if (sheet != null) load(sheet.spec().orElse(new PlanSpec(sheet.target(), sheet.qty(), "", 10, 128, false, Map.of())));
        else if (book && !data().plans().isEmpty()) { index = 0; load(data().plans().get(0)); }
    }

    /** Desde JEI: una linea nueva para ese objeto. hand es null si no se trae portaplanos (se puede ver y copiar, no guardar). */
    PlannerScreen(InteractionHand hand, Item item, Screen parent) {
        super(Component.translatable("linewright.gui.titulo"));
        this.hand = hand; this.parent = parent;
        book = hand != null;
        target = item;
    }

    private ItemStack stack() { if (hand == null) return ItemStack.EMPTY; var p = Minecraft.getInstance().player; return p == null ? ItemStack.EMPTY : p.getItemInHand(hand); }
    private EstucheData data() { return stack().getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY); }
    private static Component t(String k, Object... a) { return Component.translatable("linewright.gui." + k, a); }
    private static String s(String k, Object... a) { return t(k, a).getString(); }
    static Solver solver() {
        var level = Minecraft.getInstance().level;
        if (solver == null || solverFor != level.getRecipeManager()) { solverFor = level.getRecipeManager(); solver = new Solver(level.getRecipeManager(), level.registryAccess()); }
        return solver;
    }
    /** Las ultimas fabricas acomodadas: el cajon, la fantasma y el esquema piden la misma, y una grande tarda. */
    private static final Map<PlanSpec, Traza.Dibujo> DRAWN = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<PlanSpec, Traza.Dibujo> e) { return size() > 8; }
    };
    private static Solver drawnBy;
    static Traza.Dibujo draw(PlanSpec p) {
        Solver s = solver();
        if (drawnBy != s) { DRAWN.clear(); drawnBy = s; }
        Traza.Dibujo d = DRAWN.get(p);
        if (d == null) DRAWN.put(p, d = Traza.draw(nodes(p), p));
        return d;
    }
    /** Los pasos de un plano guardado, con sus maquinas ya contadas. */
    static List<Solver.Node> nodes(PlanSpec p) {
        Solver s = solver();
        Map<Thing, String> keep = new HashMap<>(s.choices);
        boolean man = s.manual;
        s.choices.clear();
        p.choices().forEach((k, v) -> { Thing t = Solver.thing(k); if (t != null) s.choices.put(t, v); });
        s.manual = p.manual();
        List<Solver.Node> l = s.solve(p);
        Solver.pace(l, p);
        var recipes = Minecraft.getInstance().level.getRecipeManager();
        for (Solver.Node n : l) {
            if (n.stages.size() > 1 || n.loops > 1) recipes.byKey(ResourceLocation.parse(n.recipe)).ifPresent(h -> {
                var ops = Minecraft.getInstance().level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
                var json = Solver.encode(h.value(), ops);
                if (json != null) n.passes(json, ops);
            });
            ResourceLocation id = n.need.containsKey(ResourceLocation.parse("create:mechanical_crafter")) ? ResourceLocation.tryParse(n.recipe) : null;
            if (id != null && id.getPath().startsWith("a_mano/")) {
                n.shapeWide = n.children.size();
                n.shape = new boolean[n.shapeWide];
                java.util.Arrays.fill(n.shape, true);
                n.cells(n.children.stream().map(c -> net.minecraft.world.item.crafting.Ingredient.of(c.thing.item())).toList());
                continue;
            }
            if (id == null || !(recipes.byKey(id).map(h -> (Object) h.value()).orElse(null) instanceof net.minecraft.world.item.crafting.ShapedRecipe r)) continue;
            n.shapeWide = r.getWidth();
            n.shape = new boolean[r.getIngredients().size()];
            for (int i = 0; i < n.shape.length; i++) n.shape[i] = !r.getIngredients().get(i).isEmpty();
            n.cells(r.getIngredients());
        }
        s.choices.clear();
        s.choices.putAll(keep);
        s.manual = man;
        return l;
    }
    /** Si el servidor vuelve a mandar las recetas (reload), hay que leerlas otra vez. */
    static void forget() { solver = null; allItems = null; Ritmo.forget(); BaseScreen.forget(); }

    // ---------- plano actual ----------

    private void load(PlanSpec p) {
        Item it = BuiltInRegistries.ITEM.get(p.target());
        target = it == Items.AIR ? null : it;
        qty = p.qty(); name = p.name(); minutes = p.minutes(); rpm = p.rpm(); manual = p.manual();
        choices.clear(); choices.putAll(p.choices()); space = p.space(); belts = p.belts(); mini = p.mini(); source = p.source(); keep = p.keep(); style = p.style();
        fitted = false; detail = null; menu = 0;
        built = p;
        if (Motor.de(p) != null) cajon = new Motores(this);
    }
    PlanSpec spec() { return new PlanSpec(BuiltInRegistries.ITEM.getKey(target), qty, name.trim(), minutes, rpm, manual, new LinkedHashMap<>(choices), space, belts, mini, source, keep, style); }
    boolean ready() { return target != null; }
    /** Cambia el motor que se esta viendo. */
    void motor(Motor m) {
        PlanSpec q = m.spec(name, style);
        boolean same = target != null && q.target().equals(BuiltInRegistries.ITEM.getKey(target));
        if (!same) choices.clear();
        choices.putAll(q.choices());
        target = BuiltInRegistries.ITEM.get(q.target());
        qty = q.qty(); minutes = q.minutes(); rpm = q.rpm(); manual = belts = mini = source = false; keep = 0; space = Espacio.FREE;
        fill();
    }
    /** Un motor aparte con lo que le falta a uno que ya existe, para que se unan. */
    void grow(mx.linewright.net.FuerzaPayload k) {
        Motor.Tipo type = target != null && Motor.de(spec()) instanceof Motor m ? m.type() : Motor.first();
        int turn = 16;
        while (turn * 2 <= Math.min(256, k.rpm())) turn *= 2;
        int all = (int) Math.min(Motor.MAX, Math.max(k.stress(), 2L * k.capacity()));
        setFocused(null);
        index = -1; name = ""; style = "";
        load(new Motor(type, Math.max(1, all - k.capacity()), turn).spec("", ""));
        built = null;
        fill();
        show(new Motores(this, k));
    }
    /** Con que se mueve la linea: nada, o cada tipo de motor que haya, uno tras otro. */
    void nextSource() {
        List<Motor.Tipo> l = Arrays.stream(Motor.Tipo.values()).filter(Motor.Tipo::there).toList();
        int i = source ? l.indexOf(Motor.drive(choices)) + 1 : 0;
        source = i < l.size();
        Motor.drive(choices, source ? l.get(i) : null);
    }
    Motor.Tipo drive() { return Motor.drive(choices); }
    /** Abre el cajon del motor. Si lo que hay es una linea, empieza uno aparte con lo que ella pide: la linea guardada no se toca. */
    private void engine(Motor.Tipo type) {
        power = false;
        if (target != null && Motor.de(spec()) != null) { show(new Motores(this)); return; }
        Motor.Tipo k = type != null ? type : Motor.first();
        if (k == null) return;
        int su = stress > 0 ? (int) Math.min(Motor.MAX, Math.ceil(stress)) : 4096, turn = stress > 0 ? rpm : 64;
        setFocused(null);
        index = -1; name = ""; style = "";
        load(new Motor(k, su, turn).spec("", ""));
        built = null;
        fill();
    }
    /** Lo mas que puede ocupar la linea construida. */
    private Espacio space = Espacio.FREE;
    Espacio space() { return space; }
    void space(Espacio e) { space = e; }
    /** Con bandas entre las maquinas, o solo las maquinas. */
    private boolean belts = true, mini = true;
    /** Con sus ruedas hidraulicas, y cuantas piezas mantener (0 = no parar). */
    boolean source;
    int keep;
    /** Su piso y sus paredes (ver Estilo). */
    String style = "";
    /** 0 = solo las maquinas, 1 = con bandas, 2 = mini: con bandas y una sola maquina por paso. */
    int style() { return mini ? 2 : belts ? 1 : 0; }
    void style(int v) { int was = style(); belts = v > 0; mini = v == 2; if (was != style()) recompute(); }

    /** Calcula el diagrama de un plano; tambien sirve para compartir uno de la lista sin abrirlo. */
    static List<Solver.Node> compute(PlanSpec p) {
        Solver sv = solver();
        sv.choices.clear();
        p.choices().forEach((k, v) -> { Thing th = Solver.thing(k); if (th != null) sv.choices.put(th, v); });
        sv.manual = p.manual();
        List<Solver.Node> all = sv.solve(p);
        Solver.pace(all, p);
        return all;
    }
    /** El ultimo plano que se paso solo a Mini. Si lo regresan a bandas, se respeta. */
    private Item moved;
    /** Con bandas quedaban pasos por conectar a mano y en Mini quedan menos: se cambia antes de construir. */
    private boolean whole() {
        if (!belts || mini || target == null || target.equals(moved) || Motor.de(spec()) != null) return false;
        PlanSpec a = spec();
        Traza.Dibujo long_ = draw(a);
        if (long_.belts() && long_.hand().isEmpty()) return false;
        PlanSpec b = new PlanSpec(a.target(), a.qty(), a.name(), a.minutes(), a.rpm(), a.manual(), a.choices(), a.space(), true, true, a.source(), a.keep(), a.style());
        Traza.Dibujo small = draw(b);
        if (!small.belts() || long_.belts() && small.hand().size() >= long_.hand().size() || long_.fits() && !small.fits()) return false;
        moved = target;
        mini = true;
        recompute();
        return true;
    }
    private void recompute() {
        costs = List.of();
        if (target == null) { diagram = null; machines = Map.of(); spare = Map.of(); stress = 0; return; }
        List<Solver.Node> all = compute(spec());
        diagram = new Diagram(all, expanded, rpm);
        machines = Solver.machines(all);
        spare = Solver.leftovers(all);
        stress = 0;
        machines.forEach((m, c) -> stress += Ritmo.impact(m) * rpm * c);
        if (Ajustes.COSTO_MAQUINAS.get()) {
            Solver sv = solver();
            sv.manual = false;
            costs = machines.entrySet().stream().map(e -> new Existencias.Costo(e.getKey(), sv.solve(PlanData.stackOf(e.getKey()).getItem(), e.getValue()))).toList();
        }
        wait = Math.min(wait, 4);
        rows = Existencias.compare(diagram.nodes, machines, costs);
    }
    /** Vuelve a calcular sin que se mueva de lugar el cuadro que se estaba viendo. */
    private void recomputeAround(Thing th) {
        Diagram.Box a = find(th) == null ? null : diagram.box(find(th));
        recompute();
        Solver.Node n = find(th);
        if (a == null || n == null) return;
        Diagram.Box b = diagram.box(n);
        panX += (a.x() + a.w() - b.x() - b.w()) * zoom;
        panY += (a.y() + a.h() / 2 - b.y() - b.h() / 2) * zoom;
    }
    Solver.Node find(Thing th) {
        if (diagram != null && th != null) for (Solver.Node n : diagram.nodes) if (n.thing.equals(th)) return n;
        return null;
    }

    /** Un plano nuevo empieza conectado y compacto: lista para pegarse y usarse. */
    private void fresh() { index = -1; target = null; name = ""; qty = 64; minutes = 10; rpm = 128; manual = source = false; space = Espacio.FREE; belts = mini = true; keep = 0; style = ""; choices.clear(); detail = null; fill(); setFocused(search); }
    private void open(int i) { index = i; load(data().plans().get(i)); fill(); }
    private void fill() {
        search.setValue(target == null ? "" : new ItemStack(target).getHoverName().getString());
        suggestions.clear();
        qtyBox.setValue(String.valueOf(qty));
        nameBox.setValue(name);
        recompute();
        fitted = false;
    }
    private void pick(Item it) { if (target != null && Motor.de(spec()) != null) belts = mini = true; target = it; built = null; choices.clear(); detail = null; fill(); setFocused(null); }

    void save() {
        if (target == null) { say("elige"); return; }
        if (hand == null) { say("sin_estuche"); return; }
        PlanData p = Solver.toPlan(diagram.nodes, spec());
        if (!book) built = spec();
        if (!book) { PacketDistributor.sendToServer(new SavePlanPayload(hand == InteractionHand.OFF_HAND, p)); say("guardado"); return; }
        int n = data().plans().size();
        if ((index < 0 || index >= n) && n >= EstucheData.MAX_PLANS) { say("llena"); return; }
        send(EstuchePayload.SAVE, index, new PlanData(p.target(), p.qty(), List.of(), List.of(), List.of(), p.spec(), List.of()));
        if (index < 0 || index >= n) index = n;
        built = spec();
        say("guardado_b");
    }
    private void share(PlanSpec p) {
        if (hand == null) { say("sin_estuche"); return; }
        if (!book) { say("comparte_ya"); return; }
        if (data().paper() < 1 && !minecraft.player.getAbilities().instabuild) { say("sin_papel"); return; }
        send(EstuchePayload.SHARE, -1, Solver.toPlan(compute(p), p));
        say("compartido");
    }
    void copy(PlanSpec p) {
        String c = Codigo.write(p);
        minecraft.keyboardHandler.setClipboard(c);
        say(c.length() > 1900 ? "codigo_largo" : "codigo_copiado");
    }
    void ghost() {
        if (target == null) say("elige");
        else if (Fantasma.active(spec())) Fantasma.stop();
        else { boolean moved = whole(); if (Fantasma.start(spec())) { if (moved) Esquema.tell("completa"); onClose(); } else say("fantasma_nada"); }
    }
    void schematic() {
        if (target == null) { say("elige"); return; }
        PlanSpec p = spec();
        try {
            if (whole()) { p = spec(); Esquema.tell("completa"); }
            // Si ya habia una fantasma de esto mismo con otro acomodo, marcaria faltantes encima de lo que se pegue
            if (Fantasma.other(p)) { Fantasma.stop(); Esquema.tell("otra_fantasma"); }
            String file = Esquema.save(p);
            status = file == null ? s("fantasma_nada") : s("esquema_listo", file);
        } catch (java.io.IOException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Linewright: could not save the schematic", e);
            status = s("esquema_error");
        }
        statusUntil = Util.getMillis() + 7000;
    }
    List<net.minecraft.core.GlobalPos> factories() { return book && hand != null ? data().factories() : List.of(); }
    /** Lo leido de una fabrica abre una linea nueva, sin guardar. */
    void take(PlanSpec p) { shut(); index = -1; load(p); fill(); setFocused(null); say("leer_listo"); }
    /** Las demas lineas guardadas. */
    List<PlanSpec> saved() {
        if (!book || hand == null) return List.of();
        List<PlanSpec> l = new ArrayList<>();
        for (int i = 0; i < data().plans().size(); i++) { PlanSpec s = data().plans().get(i); if (i != index && Motor.de(s) == null && BuiltInRegistries.ITEM.containsKey(s.target())) l.add(s); }
        return l;
    }
    private static String ore(ResourceLocation id) { return "i:" + id; }
    /** La fabrica tambien hace su materia prima. */
    private boolean own() { return Granja.ROUTES.entrySet().stream().anyMatch(e -> e.getValue().equals(choices.get(ore(e.getKey())))); }
    /** Elige para cada material que se junta la receta que lo hace desde piedra, o lo planta; o la quita. */
    private void materia() {
        if (own()) { Granja.ROUTES.forEach((id, r) -> choices.remove(ore(id), r)); recompute(); fitted = false; return; }
        for (int i = 0; i < 12; i++) {
            boolean more = false;
            for (Solver.Node n : diagram.nodes) {
                String r = Granja.can(n) ? Granja.ROUTES.get(n.thing.id()) : null;
                if (r == null || r.equals(n.recipe) || !choices.getOrDefault(Solver.key(n.thing), "").isEmpty()) continue;
                // Una sola granja de arboles por fabrica
                if (n.thing.id().getPath().endsWith("_log") && Granja.ROUTES.entrySet().stream().anyMatch(e -> e.getKey().getPath().endsWith("_log") && e.getValue().equals(choices.get(ore(e.getKey()))))) continue;
                choices.put(Solver.key(n.thing), r); more = true;
            }
            if (!more) break;
            recompute();
        }
        if (!own()) { say("materia_nada"); return; }
        belts = mini = true;
        recompute(); fitted = false;
        say("materia_lista");
    }
    /** Lo que hace la fabrica: el primero queda arriba de la mesa. */
    void products(List<Pedido.Otro> l) {
        boolean swap = target == null || !BuiltInRegistries.ITEM.getKey(target).equals(l.get(0).item());
        target = BuiltInRegistries.ITEM.get(l.get(0).item());
        qty = l.get(0).qty();
        Pedido.put(choices, l.subList(1, l.size()));
        if (l.size() > 1) keep = 0;
        detail = null;
        if (swap) search.setValue(new ItemStack(target).getHoverName().getString());
        suggestions.clear();
        var r = recount;
        recount = false;
        qtyBox.setValue(String.valueOf(qty));
        recount = r;
        recompute();
        fit(true);
    }
    private boolean recount = true;
    /** Junta otra linea con la que se esta viendo, en una sola fabrica. */
    void take(PlanSpec other, boolean join) {
        if (target == null) { index = -1; load(other); fill(); return; }
        PlanSpec q = Pedido.join(List.of(spec(), other), name, false);
        choices.clear(); choices.putAll(q.choices());
        List<Pedido.Otro> l = new ArrayList<>(List.of(new Pedido.Otro(q.target(), q.qty())));
        l.addAll(Pedido.of(q.choices()));
        products(l);
    }
    /** Lo pegado abre una linea nueva, sin guardar: nada de lo que ya estaba se pierde. */
    private void paste() {
        try {
            Codigo.Leido r = Codigo.read(minecraft.keyboardHandler.getClipboard());
            index = -1;
            load(r.spec());
            fill();
            setFocused(null);
            // Recetas que el otro servidor tiene y este no: se dice, para que no crea que es el mismo plano exacto
            int other = r.missing();
            for (Solver.Node n : diagram.nodes) { String c = choices.get(Solver.key(n.thing)); if (c != null && !c.isEmpty() && !c.equals(n.recipe)) other++; }
            if (other > 0) { status = s("codigo_distinto", other); statusUntil = Util.getMillis() + 7000; } else say("codigo_abierto");
        } catch (Codigo.Malo e) {
            status = s(e.getMessage(), e.what);
            statusUntil = Util.getMillis() + 6000;
        }
    }
    private void paper() {
        int have = minecraft.player.getInventory().items.stream().filter(x -> x.is(Items.PAPER)).mapToInt(ItemStack::getCount).sum();
        if (data().paper() >= EstucheData.MAX_PAPER) { say("papel_lleno"); return; }
        if (have == 0) { say("sin_papel_inv"); return; }
        send(EstuchePayload.PAPER, -1, null);
    }
    private void delete(int i) {
        if (askDelete != i) { askDelete = i; return; }
        askDelete = -1;
        send(EstuchePayload.DELETE, i, null);
        if (index == i) fresh(); else if (index > i) index--;
    }
    private void send(int action, int i, PlanData p) { PacketDistributor.sendToServer(new EstuchePayload(hand == InteractionHand.OFF_HAND, action, i, Optional.ofNullable(p))); }
    void say(String k) { status = s(k); statusUntil = Util.getMillis() + 4000; }

    // ---------- acomodo ----------

    @Override
    protected void init() {
        k = Math.min(1, Math.min(width / 640f, height / 350f));
        width = Math.round(width / k); height = Math.round(height / k);
        Ui.shrink = k;
        f = Ui.font(Ui.gui());
        if (allItems == null) {
            allItems = new ArrayList<>();
            for (Item it : BuiltInRegistries.ITEM) if (it != Items.AIR) allItems.add(it);
        }
        fx0 = 10; fy0 = 14; fx1 = width - 10; fy1 = height - 12;
        px0 = book ? fx1 - Mth.clamp(width / 5, 116, 170) : fx1;
        cx0 = fx0 + 6; cx1 = px0 - 6; cy0 = fy0 + HEAD; cy1 = fy1 - FOOT - 11;
        hx = cx0 + f.width(s("automatico")) + f.width(s("manual")) + 50;
        sg = cx1 - SIGN;
        search = box(hx + 20, fy0 + 10, Math.max(60, cx1 - 182 - hx - 26), 60, "buscar");
        search.setResponder(this::updateSuggestions);
        qtyBox = box(cx1 - 172, fy0 + 10, 34, 7, "cantidad");
        qtyBox.setFilter(v -> v.isEmpty() || v.matches("\\d{1,7}"));
        nameBox = box(sg + 20, cy1 + 11, SIGN - 28, PlanSpec.MAX_NAME, "nombre");
        nameBox.setResponder(v -> name = v);
        fill();
        qtyBox.setResponder(v -> { qty = v.isEmpty() ? 1 : Mth.clamp(Integer.parseInt(v), 1, 1_000_000); if (recount) recompute(); });
        if (target == null) setInitialFocus(search);
    }
    private EditBox box(int x, int y, int w, int max, String hint) {
        EditBox b = new EditBox(f, x, y, w, 10, t(hint));
        b.setBordered(false);
        b.setMaxLength(max);
        b.setHint(t(hint).copy().withColor(Theme.MUTED));
        b.setTextColor(Theme.TEXT);
        return addWidget(b);
    }

    /** En minusculas y sin acentos, para que "tuberia" encuentre "Tuberia" con acento. */
    private static String plain(String v) {
        return java.text.Normalizer.normalize(v, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
    private boolean nothing;

    private void updateSuggestions(String q) {
        suggestions.clear();
        nothing = false;
        if (plain(q.trim()).length() < 2) return;
        suggestions.addAll(match(q));
        nothing = suggestions.isEmpty();
    }
    /** Los ocho objetos que mejor quedan con lo escrito. */
    List<Item> match(String q) {
        String k = plain(q.trim());
        if (k.length() < 2) return List.of();
        List<Item> begins = new ArrayList<>(), has = new ArrayList<>();
        for (Item it : allItems) {
            String nm = names.computeIfAbsent(it, i -> plain(new ItemStack(i).getHoverName().getString())), id = BuiltInRegistries.ITEM.getKey(it).getPath();
            if (nm.startsWith(k)) begins.add(it); else if (words(nm, k) || id.contains(k.replace(' ', '_'))) has.add(it);
        }
        begins.sort(Comparator.comparingInt(i -> new ItemStack(i).getHoverName().getString().length()));
        begins.addAll(has);
        return new ArrayList<>(begins.subList(0, Math.min(8, begins.size())));
    }
    /** Sin acentos ni mayusculas. */
    private final Map<Item, String> names = new HashMap<>();
    private static boolean words(String name, String query) {
        for (String w : query.split(" +")) if (!name.contains(w)) return false;
        return true;
    }

    /** Ajusta el zoom para que el diagrama se vea entero; si es enorme, empieza por el objeto final. */
    private void fit(boolean all) {
        fitted = true;
        if (diagram == null || diagram.root == null) return;
        float side = 30, aw = cx1 - cx0 - 12 - side, ah = cy1 - cy0 - 24;
        zoom = Mth.clamp(Math.min(aw / diagram.width, ah / diagram.height), all || !Pedido.of(choices).isEmpty() ? 0.2f : Math.min(1, 1.45f / Ui.gui()), 1.25f);
        Diagram.Box r = diagram.box(diagram.root);
        panX = diagram.width * zoom <= aw ? side + (aw - diagram.width * zoom) / 2 : side + aw - diagram.width * zoom;
        panY = diagram.height * zoom <= ah ? 12 + (ah - diagram.height * zoom) / 2 : 12 + Mth.clamp(ah / 2 - (r.y() + r.h() / 2) * zoom, ah - diagram.height * zoom, 0);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void tick() {
        if (diagram != null) {
            diagram.tick();
            if (--wait <= 0) wait = Existencias.ask(diagram.nodes, machines.keySet(), costs);
            rows = Existencias.compare(diagram.nodes, machines, costs);
        }
        if (book && !stack().is(Linewright.ESTUCHE.get())) onClose();
    }

    // ---------- dibujo ----------

    boolean over(float x, float y, float w, float h) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    boolean zone(float x, float y, float w, float h, Runnable r) { zones.add(new Zone(x, y, w, h, r)); return over(x, y, w, h); }
    private void field(GuiGraphics g, float x, float y, float w, float h, boolean hot) { Ui.box(g, x, y, w, h, 1, 1, hot ? Theme.COPPER : Theme.EDGE, Theme.FIELD); }
    private boolean button(GuiGraphics g, float x, float y, float w, float h, int icon, String text, boolean main, Runnable r, Component help) {
        boolean o = zone(x, y, w, h, r);
        if (main) Ui.box(g, x, y, w, h, 1, 1, Theme.COPPER_DARK, o ? Theme.COPPER_LIGHT : Theme.COPPER);
        else field(g, x, y, w, h, o);
        float tw = text == null ? 0 : f.width(text) + 4, ix = x + (w - 10 - tw) / 2;
        Ui.icon(g, icon, ix, y + (h - 10) / 2, 10, main ? Theme.ON_COPPER : o ? Theme.ACCENT : Theme.GRAPHITE);
        if (text != null) Ui.text(g, f, text, ix + 14, y + (h - 8) / 2, main ? Theme.ON_COPPER : Theme.TEXT);
        if (o && help != null) tip = List.of(help);
        return o;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float pt) {
        Ui.shrink = k;
        f = Ui.font(Ui.gui());
        mx = Mth.floor(mouseX / k); my = Mth.floor(mouseY / k);
        g.pose().pushPose();
        g.pose().scale(k, k, 1);
        zones.clear(); tip = null; tipStack = ItemStack.EMPTY;
        if (!fitted) fit(false);
        g.fill(0, 0, width, height, 0xA0201C16);
        Ui.frame(g, fx0, fy0, fx1, fy1, 6);
        Ui.rect(g, fx0, fy0, fx1, fy1, Theme.PANEL);
        header(g);
        canvas(g);
        f = Ui.font(Ui.gui());          // el diagrama deja puesta la letra de su zoom
        footer(g);
        if (book) sidebar(g);
        Ui.corners(g, fx0 - 7, fy0 - 7, fx1 + 7, fy1 + 7, 12);
        search.render(g, mx, my, pt); if (search.isFocused() && search.getValue().isEmpty()) Ui.text(g, f, t("buscar"), search.getX() + 6, search.getY(), Theme.MUTED); qtyBox.render(g, mx, my, pt); nameBox.render(g, mx, my, pt);
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        if (cajon != null) drawer(g, pt);
        else if (detail != null) detail(g);
        else if (list) list(g);
        else if (power) power(g);
        else if (menu != 0) menu(g);
        else if (!suggestions.isEmpty() && search.isFocused()) suggestions(g);
        else if (nothing && search.isFocused()) {
            Ui.box(g, hx, fy0 + 24, Math.max(170, cx1 - 182 - hx), 20, 1, 1, Theme.EDGE, Theme.FIELD);
            Ui.text(g, f, t("sin_resultados"), hx + 8, fy0 + 30, Theme.MUTED);
        }
        if (Util.getMillis() < statusUntil) {
            float w = f.width(status) + 16, x = (cx0 + cx1 - w) / 2f;
            Ui.box(g, x, cy0 + 6, w, 16, 1, 1, Theme.COPPER_DARK, Theme.COPPER);
            Ui.text(g, f, status, x + 8, cy0 + 10, Theme.ON_COPPER);
        }
        if (menu == 0 && tipStack.isEmpty() && tip != null) Ui.tip(g, tip, Math.min(240, width / 2), mx, my, width, height);
        g.pose().popPose();
        g.pose().popPose();
        Ui.shrink = 1;
        if (!tipStack.isEmpty()) { g.pose().pushPose(); g.pose().translate(0, 0, 400); g.renderTooltip(font, tipStack, mouseX, mouseY); g.pose().popPose(); }
    }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float pt) {}

    /** Lista de la derecha: planos guardados y papel. */
    private void sidebar(GuiGraphics g) {
        EstucheData d = data();
        float x = px0 + 2, w = fx1 - 6 - x;
        Ui.rect(g, px0 - 2.5f, fy0 + 5, px0 - 1.8f, fy1 - 5, Theme.EDGE);
        g.renderItem(stack(), (int) x, fy0 + 6);
        Ui.fit(g, f, Component.translatable("item.linewright.estuche").getString(), x + 20, fy0 + 6, (int) w - 20, Theme.TEXT);
        Ui.small(g, f, s("de_planos", d.plans().size(), EstucheData.MAX_PLANS), x + 20, fy0 + 16, 0.85f, Theme.MUTED);
        button(g, x, cy0, w, 17, Ui.PLUS, s("nuevo"), false, this::fresh, null);

        boolean whole = d.plans().size() > 1;
        if (whole) button(g, x, cy0 + 20, w, 17, Ui.PLAN, Component.translatable("linewright.base.boton").getString(), false, () -> minecraft.setScreen(new BaseScreen(this, hand)), Component.translatable("linewright.base.boton_ayuda"));

        // Una fabrica marcada se puede leer y abrir como plano
        boolean read = !d.factories().isEmpty() && Leer.supported();
        if (read) button(g, x, cy0 + (whole ? 40 : 20), w, 17, Ui.GHOST, s("leer"), false, () -> show(new Leer(this)), t("leer_ayuda"));

        boolean engine = Motor.first() != null;
        if (engine) button(g, x, cy0 + 20 + (whole ? 20 : 0) + (read ? 20 : 0), w, 17, Ui.BOLT, s("motor_boton"), false, () -> engine(null), t("motor_ayuda"));

        float by = fy1 - 24, y0 = cy0 + (whole ? 42 : 22) + (read ? 20 : 0) + (engine ? 20 : 0);
        int rows = Math.max(1, (int) ((by - y0 - 4) / 26));
        planScroll = Mth.clamp(planScroll, 0, Math.max(0, d.plans().size() - rows));
        for (int r = 0; r < rows && r + planScroll < d.plans().size(); r++) {
            int i = r + planScroll;
            PlanSpec p = d.plans().get(i);
            float y = y0 + r * 26;
            boolean o = zone(x, y, w, 24, () -> open(i)), sel = i == index;
            Ui.box(g, x, y, w, 24, 1, 1, sel ? Theme.COPPER : Theme.EDGE, sel ? Theme.PICKED : o ? Theme.HOVER : Theme.FIELD);
            ItemStack st = PlanData.stackOf(p.target());
            g.renderItem(st, (int) x + 4, (int) y + 4);
            int room = (int) w - 27 - (o ? 26 : 2);
            Ui.text(g, f, Ui.cut(f, p.name().isBlank() ? st.getHoverName().getString() : p.name(), room), x + 24, y + 4, Theme.TEXT);
            Ui.small(g, f, Ui.cut(f, Motor.de(p) instanceof Motor m ? String.format(Locale.ROOT, "%,d SU · %d rpm", m.gives(), m.out()) : s("en_min", p.qty(), p.minutes()), (int) (room / 0.85f)), x + 24, y + 14, 0.85f, Theme.MUTED);
            if (o) {
                if (zone(x + w - 27, y + 5, 12, 13, () -> share(p))) tip = List.of(t("compartir_ayuda"));
                if (zone(x + w - 14, y + 5, 12, 13, () -> delete(i))) tip = List.of(t(askDelete == i ? "borrar_seguro" : "borrar")); else askDelete = -1;
                Ui.icon(g, Ui.SHARE, x + w - 26, y + 7, 10, Theme.GRAPHITE);
                Ui.icon(g, Ui.TRASH, x + w - 13, y + 7, 10, askDelete == i ? Theme.BAD : Theme.GRAPHITE);
            }
        }
        if (d.plans().isEmpty()) Ui.paragraph(g, f, t("sin_planos"), x + 3, y0 + 4, (int) w - 6, Theme.MUTED);

        field(g, x, by, w, 18, false);
        g.renderItem(new ItemStack(Items.PAPER), (int) x + 3, (int) by + 1);
        Ui.fit(g, f, s("papel", d.paper(), EstucheData.MAX_PAPER), x + 21, by + 5, (int) w - 40, d.paper() == 0 ? Theme.WARN : Theme.TEXT);
        if (over(x, by, w - 18, 18)) tip = List.of(t("papel_ayuda"));
        button(g, x + w - 18, by, 18, 18, Ui.PLUS, null, true, this::paper, t("hojas_ayuda"));
    }

    private void header(GuiGraphics g) {
        int y = fy0 + 5;
        String a = s("automatico"), m = s("manual");
        float aw = f.width(a) + 23, mw = f.width(m) + 23;
        half(g, cx0, y, aw, Ui.BOLT, a, !manual, () -> mode(false), "automatico_ayuda");
        half(g, cx0 + aw - 1, y, mw, Ui.PENCIL, m, manual, () -> mode(true), "manual_ayuda");
        field(g, hx, y, cx1 - 182 - hx, 18, search.isFocused());
        Ui.icon(g, Ui.SEARCH, hx + 6, y + 4, 10, Theme.COPPER);
        field(g, cx1 - 178, y, 44, 18, qtyBox.isFocused());
        if (over(cx1 - 178, y, 44, 18)) tip = List.of(t("cantidad"));
        button(g, cx1 - 130, y, 62, 18, Ui.CLOCK, s("min", minutes), false, () -> menu = 1, t("tiempo_ayuda"));
        button(g, cx1 - 66, y, 66, 18, Ui.GAUGE, rpm + " rpm", false, () -> menu = 2, t("rpm_ayuda"));
    }
    /** Una mitad del interruptor Automatico / Manual. */
    private void half(GuiGraphics g, float x, float y, float w, int icon, String text, boolean on, Runnable r, String help) {
        boolean o = zone(x, y, w, 18, r);
        Ui.box(g, x, y, w, 18, 1, 1, on ? Theme.GRAPHITE : Theme.EDGE, on ? Theme.GRAPHITE : o ? Theme.HOVER : Theme.FIELD);
        Ui.icon(g, icon, x + 5, y + 4.5f, 9, on ? Theme.COPPER_LIGHT : Theme.MUTED);
        Ui.text(g, f, text, x + 17, y + 5, on ? Theme.ON_COPPER : Theme.MUTED);
        if (o) tip = List.of(t(help));
    }
    private void mode(boolean m) { manual = m; if (!m) choices.values().removeIf(String::isEmpty); recompute(); fitted = false; }

    private void canvas(GuiGraphics g) {
        Ui.box(g, cx0 - 1, cy0 - 1, cx1 - cx0 + 2, cy1 - cy0 + 2, 0, 1, Theme.NODE_EDGE, Theme.PAPER);
        g.flush();
        g.enableScissor(Math.round(cx0 * k), Math.round(cy0 * k), Math.round(cx1 * k), Math.round(cy1 * k));
        float step = 12 * Math.max(0.6f, zoom);
        Ui.grid(g, cx0, cy0, cx1, cy1, step, panX, panY);
        if (diagram == null) blank(g);
        else {
            boolean live = over(cx0, cy0, cx1 - cx0, cy1 - cy0) && detail == null && cajon == null && !list && !power && menu == 0 && !(search.isFocused() && !suggestions.isEmpty()) && !over(cx0, cy0, 25, 190);
            double lx = live ? (mx - cx0 - panX) / zoom : -9999, ly = live ? (my - cy0 - panY) / zoom : -9999;
            g.pose().pushPose();
            g.pose().translate(cx0 + panX, cy0 + panY, 0);
            g.pose().scale(zoom, zoom, 1);
            diagram.draw(g, zoom * Ui.gui(), lx, ly, -panX / zoom, -panY / zoom, (cx1 - cx0 - panX) / zoom, (cy1 - cy0 - panY) / zoom);
            g.pose().popPose();
            Solver.Node n = diagram.at(lx, ly);
            if (!diagram.hoverStack.isEmpty()) tipStack = diagram.hoverStack;
            else if (n != null && !dragging) tip = describe(n);
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        float x = cx0 + 5, y = cy0 + 5;
        f = Ui.font(Ui.gui());          // el diagrama deja puesta la letra de su zoom
        tool(g, x, y, Ui.CENTER, false, () -> fit(true), "centrar");
        tool(g, x, y + 18, expanded ? Ui.COMPACT : Ui.EXPAND, expanded, () -> { expanded = !expanded; recompute(); fit(false); }, expanded ? "compactar_ayuda" : "expandir_ayuda");
        tool(g, x, y + 36, Ui.RESET, false, () -> { choices.keySet().removeIf(k -> !k.startsWith("i:linewright:")); recompute(); fit(false); }, "restablecer");
        tool(g, x, y + 58, Ui.COPY, false, () -> { if (target == null) say("elige"); else copy(spec()); }, "codigo_ayuda");
        tool(g, x, y + 76, Ui.PASTE, false, this::paste, "pegar_ayuda");
        boolean ghost = target != null && Fantasma.active(spec());
        tool(g, x, y + 94, Ui.GHOST, ghost, this::ghost, ghost ? "fantasma_quitar" : "fantasma_ayuda");
        tool(g, x, y + 112, Ui.SHEET, false, this::schematic, "esquema_ayuda");
        tool(g, x, y + 130, Ui.SPACE, !space.free(), () -> { if (target == null) say("elige"); else show(Motor.de(spec()) != null ? new Motores(this) : new Medidas(this)); }, "espacio_ayuda");
        tool(g, x, y + 148, Ui.TEAM, Equipo.mine() != null, () -> show(new Equipo(this)), "equipo_ayuda");
        tool(g, x, y + 166, Ui.PLAN, !Pedido.of(choices).isEmpty(), () -> { if (target != null && Motor.de(spec()) != null) say("productos_motor"); else show(new Productos(this)); }, "productos_ayuda");
        Ui.small(g, f, Math.round(zoom * 100) + "%", x, y + 187, 0.85f, Theme.MUTED);
        missed(g);
        g.pose().popPose();
        g.flush();
        g.disableScissor();
    }
    /** Avisa abajo del plano que hay recetas que no se entendieron: las de esta linea, o cuantas hay en total si aun no se elige nada. */
    private void missed(GuiGraphics g) {
        Solver sv = solver();
        if (sv.skipped.isEmpty()) return;
        List<Component> lines = new ArrayList<>();
        Runnable go = () -> {};
        String text;
        if (diagram == null) {
            int all = sv.skipped.values().stream().mapToInt(i -> i).sum();
            text = all == 1 ? s("raras_total_una") : s("raras_total", String.format("%,d", all));
            sv.skipped.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(8).forEach(e -> lines.add(Component.literal(e.getKey() + "  ×" + e.getValue())));
            if (sv.skipped.size() > 8) lines.add(t("raras_mas", sv.skipped.size() - 8));
        } else {
            List<Solver.Node> odd = diagram.nodes.stream().filter(n -> sv.missed.containsKey(n.thing)).toList();
            if (odd.isEmpty()) return;
            int all = odd.stream().mapToInt(n -> sv.missed.get(n.thing).size()).sum();
            text = all == 1 ? s("raras_linea_una") : s("raras_linea", all);
            for (Solver.Node n : odd.subList(0, Math.min(8, odd.size()))) lines.add(n.thing.name().copy().append(": " + String.join(", ", new TreeSet<>(sv.missed.get(n.thing)))));
            if (odd.size() > 8) lines.add(t("raras_mas", odd.size() - 8));
            go = () -> { detail = odd.get(0).thing; detailScroll = 0; };
        }
        lines.add(t(diagram == null ? "raras_total_ayuda" : "raras_linea_ayuda"));
        float w = Math.min(cx1 - cx0 - 10, f.width(text) + 24), x = cx0 + 5, y = cy1 - 20;
        boolean o = zone(x, y, w, 15, go);
        Ui.box(g, x, y, w, 15, 1, 1, o ? Theme.COPPER : Theme.NODE_EDGE, Theme.FIELD);
        Ui.icon(g, Ui.BOOK, x + 4, y + 3, 9, Theme.ACCENT);
        Ui.fit(g, f, text, x + 17, y + 4, (int) w - 20, Theme.TEXT);
        if (o) { tip = lines; tipStack = ItemStack.EMPTY; }
    }
    private void tool(GuiGraphics g, float x, float y, int icon, boolean on, Runnable r, String help) {
        boolean o = zone(x, y, 16, 16, r);
        Ui.box(g, x, y, 16, 16, 1, 1, o ? Theme.COPPER : Theme.NODE_EDGE, on ? Theme.PICKED : Theme.FIELD);
        Ui.icon(g, icon, x + 3, y + 3, 10, on || o ? Theme.ACCENT : Theme.GRAPHITE);
        if (o) tip = List.of(t(help));
    }
    private void blank(GuiGraphics g) {
        float c = (cx0 + cx1) / 2f, y = (cy0 + cy1) / 2f - 14, a = 16 * Mth.sin((Util.getMillis() % 6283) / 1000f);
        // Un compas que va y viene sobre su arco
        for (int i = -24; i <= 24; i++) {
            double r = Math.toRadians(i * 1.6);
            float px = c + 48 * (float) Math.sin(r), py = y - 30 + 48 * (float) Math.cos(r);
            Ui.rect(g, px - 0.7f, py - 0.7f, px + 0.7f, py + 0.7f, Theme.COPPER_LIGHT);
        }
        Ui.compass(g, c, y - 30, 48, a);
        Ui.center(g, f, s("vacio1"), c, y + 30, Theme.TEXT);
        Ui.center(g, f, s("vacio2"), c, y + 42, Theme.MUTED);
        float bw = f.width(s("pegar_boton")) + 30;
        button(g, c - bw / 2, y + 58, bw, 18, Ui.PASTE, s("pegar_boton"), false, this::paste, t("pegar_ayuda"));
        float mw = f.width(s("motor_boton")) + 30;
        if (Motor.first() != null) button(g, c - mw / 2, y + 80, mw, 18, Ui.BOLT, s("motor_boton"), false, () -> engine(null), t("motor_ayuda"));
    }

    private void footer(GuiGraphics g) {
        float y = cy1 + 5, right = sg - 6;
        Ui.box(g, cx0 - 1, y, cx1 - cx0 + 2, FOOT, 0, 1, Theme.NODE_EDGE, Theme.FIELD);
        Ui.rect(g, sg - 1, y, sg, y + FOOT, Theme.NODE_EDGE);
        Ui.rect(g, cx0, y + 19, cx1, y + 19.7f, Theme.EDGE);
        Ui.rect(g, cx0, y + 38, cx1, y + 38.7f, Theme.EDGE);
        sign(g, y);
        float x = label(g, Ui.TOOLS, "maquinas", cx0 + 6, y + 5, Theme.ACCENT), edge = right;
        if (!machines.isEmpty()) {
            float w = f.width(s("ampliar")) + 26;
            button(g, right - w, y + 1.5f, w, 16, Ui.PLUS, s("ampliar"), false, () -> show(new Ampliar(this, built != null && built.target().equals(spec().target()) ? built : spec(), spec())), t("ampliar_ayuda"));
            edge -= w + 4;
        }
        int left = machines.size();
        for (var e : machines.entrySet()) {
            String c = "×" + e.getValue();
            if (x + 20 + f.width(c) > edge - 14) { Ui.text(g, f, "+" + left, x, y + 6.5f, Theme.MUTED); break; }
            left--;
            ItemStack st = PlanData.stackOf(e.getKey());
            g.renderItem(st, (int) x, (int) y + 2);
            Ui.text(g, f, c, x + 18, y + 6.5f, Theme.TEXT);
            if (over(x, y + 2, 18 + f.width(c), 17)) {
                double im = Ritmo.impact(e.getKey());
                tip = new ArrayList<>(List.of(st.getHoverName()));
                if (im > 0) tip.add(t("su_cada", Math.round(im * rpm), rpm).copy().withColor(Theme.MUTED));
            }
            x += 24 + f.width(c);
        }
        y += 38;
        x = label(g, Ui.SPARE, "sobra", cx0 + 6, y + 5, Theme.SPARE);
        if (over(cx0 + 6, y + 2, x - cx0 - 6, 17)) tip = List.of(t("sobra_ayuda"));
        if (diagram != null && Motor.de(spec()) == null && (own() || diagram.nodes.stream().anyMatch(n -> n.isBase() && (Granja.can(n) || n.thing.id().getPath().equals("raw_iron"))))) {
            float w = f.width(s("materia")) + 26;
            button(g, right - w, y + 1.5f, w, 16, Ui.TREE, s("materia"), own(), this::materia, t(own() ? "materia_quitar" : "materia_ayuda"));
            edge = right;
            right -= w + 4;
        }
        if (spare.isEmpty()) Ui.text(g, f, "—", x, y + 6.5f, Theme.MUTED);
        left = spare.size();
        for (var e : spare.entrySet()) {
            if (x + 34 + f.width(e.getKey().amount(e.getValue())) > right) { Ui.text(g, f, "+" + left, x, y + 6.5f, Theme.MUTED); break; }
            left--;
            float nx = entry(g, e.getKey(), e.getValue(), x, y, Theme.SPARE);
            if (over(x, y + 2, nx - x - 3, 17)) tip = List.of(e.getKey().name(), t("sobra_ayuda").copy().withColor(Theme.MUTED));
            x = nx;
        }
        y -= 19;
        right = Math.max(right, edge);
        x = label(g, Ui.MOUNTAIN, "materiales", cx0 + 6, y + 5, Theme.OK);
        if (diagram == null) return;
        Set<Thing> ready = new HashSet<>();
        if (Existencias.known) {
            // Resumen de lo que falta; abre la lista completa
            // Con el costo de las maquinas activo, tambien falta la que no se puede fabricar (cubeta de lava)
            Set<Thing> found = new HashSet<>();
            for (var c : costs) if (c.nodes().get(0).isBase()) found.add(c.nodes().get(0).thing);
            long lack = rows.stream().filter(r -> r.missing() > 0 && (r.clase() == Existencias.Clase.BASE || r.clase() == Existencias.Clase.MAQUINA && found.contains(r.thing()))).count();
            for (var n : diagram.nodes) if (n.isBase()) ready.add(n.thing);
            rows.forEach(r -> { if (r.missing() > 0) ready.remove(r.thing()); });
            String txt = lack == 0 ? s("tienes_todo") : s(lack == 1 ? "falta1" : "faltan", lack);
            float w = f.width(txt) + 26;
            button(g, right - w, y + 1.5f, w, 16, lack == 0 ? Ui.CHECK : Ui.LIST, txt, false, () -> { list = true; listScroll = 0; }, t("lista_ayuda"));
            right -= w + 4;
        }
        Map<Thing, Long> base = new LinkedHashMap<>();
        for (Solver.Node n : diagram.nodes) if (n.isBase()) base.merge(n.thing, n.count, Long::sum);
        left = base.size();
        for (var e : base.entrySet()) {
            if (x + 34 + f.width(e.getKey().amount(e.getValue())) > right) {
                Ui.text(g, f, "+" + left, x, y + 6.5f, Theme.MUTED);
                if (over(x, y + 2, 20, 17)) {
                    tip = new ArrayList<>(List.of(t("materiales")));
                    int skip = base.size() - left;
                    for (var r : base.entrySet()) if (skip-- <= 0 && tip.size() < 24) tip.add(Component.literal(r.getKey().amount(r.getValue()) + "  ").append(r.getKey().name()).withColor(Theme.OK));
                }
                break;
            }
            left--;
            float nx = entry(g, e.getKey(), e.getValue(), x, y, ready.contains(e.getKey()) ? Theme.OK : Theme.TEXT);
            if (zone(x, y + 2, nx - x - 3, 17, () -> detail = e.getKey())) { Solver.Node n = find(e.getKey()); if (n != null) tip = describe(n); }
            x = nx;
        }
    }
    /** Cuadro de datos, abajo a la derecha como en un dibujo tecnico: nombre, resumen y botones. */
    private void sign(GuiGraphics g, float y) {
        Ui.icon(g, Ui.PENCIL, sg + 6, y + 5, 10, nameBox.isFocused() ? Theme.COPPER : Theme.MUTED);
        String su = String.format(Locale.ROOT, "%,d SU", Math.round(stress));
        float right = cx1 - 7 - f.width(su);
        Ui.text(g, f, su, right, y + 25, Theme.TEXT);
        Ui.icon(g, Ui.BOLT, right - 12, y + 24, 10, Theme.COPPER);
        if (stress > 0 ? zone(right - 14, y + 21, cx1 - right + 12, 16, () -> { power = true; }) : over(right - 14, y + 21, cx1 - right + 12, 16)) {
            tip = new ArrayList<>(List.of(t("su_ayuda", rpm)));
            if (stress > 0) { tip.add(t("energia_ver").copy().withColor(Theme.INFO)); Ui.rect(g, right, y + 34, cx1 - 7, y + 34.8f, Theme.COPPER); }
        }
        if (diagram != null) {
            long steps = diagram.nodes.stream().filter(n -> !n.isBase()).count();
            Ui.fit(g, f, s(steps == 1 ? "resumen1" : "resumen", steps, machines.values().stream().mapToInt(i -> i).sum()), sg + 7, y + 25, (int) (right - sg - 24), Theme.MUTED);
        }
        float w = (cx1 - sg - 4) / 2f;
        button(g, sg + 1, y + 39.5f, w, 17, Ui.SAVE, s("guardar_boton"), true, this::save, t(book ? "guardar_b" : "guardar"));
        button(g, sg + 3 + w, y + 39.5f, w, 17, Ui.SHARE, s("compartir_boton"), false, () -> { if (target == null) say("elige"); else share(spec()); }, t("compartir_ayuda"));
    }
    private float label(GuiGraphics g, int icon, String k, float x, float y, int c) {
        Ui.icon(g, icon, x, y, 10, c);
        Ui.text(g, f, t(k), x + 14, y + 1.5f, Theme.MUTED);
        return x + 20 + f.width(t(k));
    }
    private float entry(GuiGraphics g, Thing th, long n, float x, float y, int c) {
        g.renderItem(new ItemStack(th.icon()), (int) x, (int) y + 2);
        Ui.text(g, f, th.amount(n), x + 18, y + 6.5f, c);
        return x + 22 + f.width(th.amount(n));
    }

    // ---------- explicaciones ----------

    private List<Component> describe(Solver.Node n) {
        List<Component> l = new ArrayList<>();
        l.add(n.thing.name());
        l.add((n.thing.isFluid() ? t("cantidad_mb", n.count) : t("cantidad_n", n.count)).copy().withColor(Theme.MUTED));
        if (n.keep) l.add(t("herramienta").copy().withColor(Theme.INFO));
        if (n.isBase()) origin(l, n);
        else {
            if (n.stages.size() > 1 || n.loops > 1) {
                l.add(t("secuencia", n.loops).copy().withColor(Theme.ACCENT));
                int i = 1;
                for (ResourceLocation st : n.stages) l.add(Component.literal("  " + i++ + ". ").append(Origenes.process(st)).withColor(Theme.ACCENT));
            } else l.add(t("maquina", Origenes.process(n.stages.get(0))).copy().withColor(Theme.ACCENT));
            if (!n.heat.isEmpty() && !n.heat.equals("none")) l.add(t("calor_" + n.heat).copy().withColor(Theme.WARN));
            if (n.chance < 0.999) l.add(t("probabilidad", Math.round(n.chance * 100), n.crafts).copy().withColor(Theme.MUTED));
        }
        l.add(t("detalle").copy().withColor(Theme.MUTED));
        return l;
    }
    /** De donde sale un material que no se fabrica en este plano, o por que el plano no lo desglosa. */
    private static void origin(List<Component> l, Solver.Node n) {
        List<Component> o = Origenes.lines(n.thing);
        if (n.why != Solver.Why.SOURCE || o.isEmpty()) l.add(Diagram.why(n).withColor(n.why == Solver.Why.CUT || n.why == Solver.Why.OTHER ? Theme.INFO : n.why == Solver.Why.MANUAL ? Theme.ACCENT : Theme.WARN));
        if (o.isEmpty()) return;
        l.add(t("origen").copy().withColor(Theme.OK));
        for (Component c : o.subList(0, Math.min(8, o.size()))) l.add(Component.literal("  ").append(c).withColor(Theme.TEXT));
    }

    /** Cajon de la izquierda con el detalle de un cuadro: de donde sale y todas las formas de hacerlo, para elegir. */
    private void detail(GuiGraphics g) {
        Solver.Node n = find(detail);
        if (n == null) { detail = null; return; }
        zones.clear(); tip = null; tipStack = ItemStack.EMPTY;
        zones.add(new Zone(0, 0, width, height, () -> detail = null));
        g.fill(0, 0, width, height, 0x50201C16);
        int w = Math.min(290, width / 2), h = fy1 - fy0, x = fx0, y = fy0;
        zones.add(new Zone(x, y, w, h, () -> {}));
        Ui.frame(g, x, y, x + w, y + h, 3);
        Ui.rect(g, x, y, x + w, y + h, Theme.PAPER);
        Ui.rect(g, x, y, x + w, y + 30, Theme.PANEL);
        g.renderItem(new ItemStack(n.thing.icon()), x + 10, y + 9);
        Ui.fit(g, f, n.thing.name().getString(), x + 32, y + 8, w - 60, Theme.ACCENT);
        Ui.text(g, f, n.thing.amount(n.count) + (n.isBase() ? "" : "  ·  " + s("operaciones", n.crafts * n.loops)), x + 32, y + 19, Theme.MUTED);
        if (zone(x + w - 20, y + 7, 14, 14, () -> detail = null)) Ui.round(g, x + w - 20, y + 7, 14, 14, 1, Theme.PICKED);
        Ui.icon(g, Ui.CLOSE, x + w - 18, y + 9, 10, Theme.TEXT);
        int yy = y + 34, bottom = y + h - 6;
        List<Component> o = Origenes.lines(n.thing);
        Ui.icon(g, Ui.MOUNTAIN, x + 9, yy, 10, o.isEmpty() ? Theme.MUTED : Theme.OK);
        Ui.text(g, f, t(n.isBase() || o.isEmpty() ? "origen" : "tambien"), x + 22, yy + 1, Theme.OK);
        yy += 12;
        if (o.isEmpty()) { Ui.text(g, f, t(n.options.isEmpty() ? "por_unknown" : "solo_fabrica"), x + 22, yy, Theme.MUTED); yy += 10; }
        int limit = n.options.isEmpty() ? bottom - 10 : y + 34 + (h - 40) * 2 / 5;
        out:
        for (Component c : o) for (FormattedCharSequence q : f.split(c, w - 34)) {
            if (yy > limit) break out;
            g.drawString(f, q, x + 22, yy, Theme.TEXT, false);
            yy += 10;
        }
        List<String> odd = solver().missed.get(n.thing);
        if (odd != null) for (FormattedCharSequence q : f.split(odd.size() == 1 ? t("raras_objeto_una", odd.get(0)) : t("raras_objeto", odd.size(), String.join(", ", new TreeSet<>(odd))), w - 34)) {
            if (yy > bottom - 10) break;
            g.drawString(f, q, x + 22, yy, Theme.ACCENT, false);
            yy += 10;
        }
        if (n.options.isEmpty()) return;
        yy += 4;
        Ui.rect(g, x + 8, yy, x + w - 8, yy + 0.7f, Theme.RULE);
        yy += 5;
        Ui.icon(g, Ui.TOOLS, x + 9, yy, 10, Theme.ACCENT);
        Ui.text(g, f, t("formas", n.options.size()), x + 22, yy + 1, Theme.ACCENT);
        if (diagram.root != n && zoneText(g, s("propio"), x + w - 8, yy + 1, () -> { index = -1; name = ""; pick(n.thing.icon()); })) tip = List.of(t("propio_ayuda"));
        yy += 13;
        if (n.options.size() > 1) {
            button(g, x + 8, yy, w - 16, 16, Ui.LIST, s("comparar"), false, () -> show(new Comparar(this, n.thing)), t("comparar_ayuda"));
            yy += 19;
        }
        String key = Solver.key(n.thing), chosen = choices.get(key);
        List<Solver.Opcion> opts = n.options;
        boolean canBase = diagram.root != n;
        int extra = canBase ? 1 : 0, rows = Math.max(1, (bottom - yy) / 20);
        detailScroll = Mth.clamp(detailScroll, 0, Math.max(0, opts.size() + extra - rows));
        for (int r = 0; r < rows && r + detailScroll < opts.size() + extra; r++) {
            int i = r + detailScroll - extra;
            float ry = yy + r * 20;
            boolean sel = i < 0 ? n.isBase() : opts.get(i).recipe().equals(n.recipe);
            boolean ov = zone(x + 8, ry, w - 16, 18, () -> choose(n, key, i < 0 ? "" : opts.get(i).recipe()));
            Ui.box(g, x + 8, ry, w - 16, 18, 1, 1, sel || ov ? Theme.COPPER : Theme.EDGE, sel ? Theme.PICKED : Theme.FIELD);
            if (i < 0) { Ui.icon(g, Ui.MOUNTAIN, x + 13, ry + 4, 10, Theme.OK); Ui.text(g, f, t("como_base"), x + 30, ry + 5, Theme.TEXT); continue; }
            Solver.Opcion op = opts.get(i);
            ResourceLocation st = op.stages().get(0);
            g.renderItem(PlanData.stackOf(Solver.machineFor(st)), x + 11, (int) ry + 1);
            int icons = Math.min(7, op.inputs().size());
            float ix = x + w - 12 - icons * 17;
            Ui.fit(g, f, op.stages().size() > 1 ? s("ensamblaje") : Origenes.process(st).getString(), x + 30, ry + 5, (int) (ix - x - 34), Theme.TEXT);
            for (int k = 0; k < icons; k++) {
                g.renderItem(new ItemStack(op.inputs().get(k).icon()), (int) ix + k * 17, (int) ry + 1);
                if (over(ix + k * 17, ry + 1, 16, 16)) tip = List.of(op.inputs().get(k).name());
            }
        }
        if (!n.isBase()) {
            // Si sobra lugar, la imagen de como se hace la receta elegida
            Vista v = Vista.of(n);
            float top = yy + (opts.size() + extra) * 20 + 4, vx = x + (w - v.w()) / 2f, vy = top + (bottom - top - v.h()) / 2;
            if (bottom - top >= v.h()) v.draw(g, Math.round(vx), Math.round(vy), -9999, -9999);
        }
        if (opts.size() + extra > rows) {
            float th = (bottom - yy) * rows / (float) (opts.size() + extra), ty = yy + (bottom - yy - th) * detailScroll / (float) (opts.size() + extra - rows);
            Ui.round(g, x + w - 5, ty, 2, th, 1, Theme.COPPER);
        }
    }
    /** Cajon de la izquierda con la lista de materiales: lo que se tiene, lo que hay en los cofres marcados y lo que falta. */
    private void list(GuiGraphics g) {
        if (diagram == null) { list = false; return; }
        zones.clear(); tip = null; tipStack = ItemStack.EMPTY;
        zones.add(new Zone(0, 0, width, height, () -> list = false));
        g.fill(0, 0, width, height, 0x50201C16);
        int w = Math.min(290, width / 2), h = fy1 - fy0, x = fx0, y = fy0;
        zones.add(new Zone(x, y, w, h, () -> {}));
        Ui.frame(g, x, y, x + w, y + h, 3);
        Ui.rect(g, x, y, x + w, y + h, Theme.PAPER);
        Ui.rect(g, x, y, x + w, y + 30, Theme.PANEL);
        Ui.icon(g, Ui.LIST, x + 11, y + 9, 14, Theme.COPPER);
        Ui.fit(g, f, s("lista"), x + 32, y + 8, w - 60, Theme.ACCENT);
        int n = Existencias.linked, off = Existencias.away;
        Ui.fit(g, f, n == 0 ? s("lista_solo") : off > 0 ? s("lista_lejos", n, off) : s(n == 1 ? "lista_cofre1" : "lista_cofres", n), x + 32, y + 19, w - 60, off > 0 ? Theme.WARN : Theme.MUTED);
        if (off > 0 && over(x + 30, y + 17, w - 60, 12)) tip = List.of(t("lejos_ayuda"));
        if (zone(x + w - 20, y + 7, 14, 14, () -> list = false)) Ui.round(g, x + w - 20, y + 7, 14, 14, 1, Theme.PICKED);
        Ui.icon(g, Ui.CLOSE, x + w - 18, y + 9, 10, Theme.TEXT);

        // Pie: como marcar cofres
        List<FormattedCharSequence> help = f.split(t("marcar_ayuda"), w - 34 - (n > 0 && book ? 62 : 0));
        int foot = Math.max(18, help.size() * 10 + 8), end = y + h - foot;
        Ui.rect(g, x, end, x + w, y + h, Theme.PANEL);
        Ui.icon(g, Ui.CHEST, x + 9, end + 5, 10, Theme.COPPER);
        for (int i = 0; i < help.size(); i++) g.drawString(f, help.get(i), x + 24, end + 5 + i * 10, Theme.MUTED, false);
        if (n > 0 && book && !data().links().isEmpty()) zoneText(g, s("olvidar"), x + w - 8, end + 5, () -> { send(EstuchePayload.FORGET, -1, null); wait = 3; });

        List<Object> all = new ArrayList<>();
        Existencias.Clase last = null;
        for (var r : rows) { if (r.clase() != last) all.add(last = r.clase()); all.add(r); }
        // Interruptor: sumar lo que cuestan las maquinas que faltan
        boolean on = Ajustes.COSTO_MAQUINAS.get();
        if (zone(x + 8, y + 34, w - 16, 16, () -> { Ajustes.flip(Ajustes.COSTO_MAQUINAS); recompute(); wait = 1; })) tip = List.of(t("costo_ayuda"));
        Ui.box(g, x + 9, y + 36, 12, 12, 1, 1, on ? Theme.COPPER_DARK : Theme.EDGE, on ? Theme.COPPER : Theme.FIELD);
        if (on) Ui.icon(g, Ui.CHECK, x + 10.5f, y + 37.5f, 9, Theme.ON_COPPER);
        Ui.fit(g, f, s("costo"), x + 26, y + 38, w - 40, Theme.TEXT);
        int top = y + 53, rh = on ? 26 : 20, fits = Math.max(1, (end - top - 2) / rh);
        listScroll = Mth.clamp(listScroll, 0, Math.max(0, all.size() - fits));
        for (int i = 0; i < fits && i + listScroll < all.size(); i++) {
            float ry = top + i * rh;
            if (all.get(i + listScroll) instanceof Existencias.Clase c) {
                Ui.text(g, f, t("clase_" + c.name().toLowerCase(Locale.ROOT)), x + 9, ry + rh - 12, c == Existencias.Clase.MAQUINA ? Theme.ACCENT : c == Existencias.Clase.BASE ? Theme.OK : Theme.INFO);
                continue;
            }
            var r = (Existencias.Renglon) all.get(i + listScroll);
            boolean ok = r.missing() <= 0, node = r.clase() != Existencias.Clase.MAQUINA && find(r.thing()) != null;
            boolean o = node ? zone(x + 8, ry, w - 20, rh - 2, () -> { detail = r.thing(); detailScroll = 0; }) : over(x + 8, ry, w - 20, rh - 2);
            Ui.box(g, x + 8, ry, w - 20, rh - 2, 1, 1, o ? Theme.COPPER : Theme.EDGE, ok ? Theme.NODE_BASE : Theme.FIELD);
            if (!ok && r.use() > 0) Ui.rect(g, x + 9, ry + rh - 4.5f, x + 9 + (w - 22) * (float) ((double) r.use() / r.need()), ry + rh - 3, Theme.COPPER_LIGHT);
            g.renderItem(new ItemStack(r.thing().icon()), x + 11, (int) ry + rh / 2 - 9);
            String have = String.format(Locale.ROOT, "%,d / %,d", r.use(), r.need()) + (r.thing().isFluid() ? " mB" : "");
            float hw = f.width(have);
            Ui.text(g, f, have, x + w - 30 - hw, ry + rh / 2 - 5, ok ? Theme.OK : r.clase() == Existencias.Clase.HECHO ? Theme.INFO : r.use() > 0 ? Theme.WARN : Theme.MUTED);
            if (ok) Ui.icon(g, Ui.CHECK, x + w - 25, ry + rh / 2 - 6, 10, Theme.OK);
            boolean note = r.machines() > 0;
            Ui.fit(g, f, r.thing().name().getString(), x + 31, ry + (note ? 3 : rh / 2 - 5), (int) (w - 66 - hw), Theme.TEXT);
            if (note) Ui.small(g, f, r.machines() >= r.need() ? s("solo_maquinas") : s("para_maquinas", r.thing().amount(r.machines()).replace("×", "")), x + 31, ry + 13, 0.8f, Theme.INFO);
            if (o) {
                tip = new ArrayList<>(List.of(r.thing().name()));
                if (!r.also().isEmpty()) tip.add(t("tambien_cuenta", r.also().stream().limit(3).map(z -> z.name().getString()).collect(java.util.stream.Collectors.joining(", ")) + (r.also().size() > 3 ? "…" : "")).copy().withColor(Theme.INFO));
                tip.add(t("contigo", r.thing().amount(r.mine())).copy().withColor(Theme.MUTED));
                if (n > 0) tip.add(t("en_cofres", r.thing().amount(r.chest())).copy().withColor(Theme.MUTED));
                if (r.clase() == Existencias.Clase.HECHO) tip.add(t("hecho_ayuda").copy().withColor(Theme.INFO));
                if (r.clase() != Existencias.Clase.HECHO) tip.add(ok ? t("completo").copy().withColor(Theme.OK) : t("te_falta", r.thing().amount(r.missing())).copy().withColor(Theme.WARN));
                if (!node && r.clase() == Existencias.Clase.BASE) for (Component c : Origenes.lines(r.thing()).stream().limit(4).toList()) tip.add(Component.literal("  ").append(c).withColor(Theme.OK));
            }
        }
        if (all.size() > fits) {
            float room = end - top - 4, th = room * fits / all.size(), ty = top + (room - th) * listScroll / (all.size() - fits);
            Ui.round(g, x + w - 7, ty, 2, th, 1, Theme.COPPER);
        }
    }
    /** Cajon de la izquierda: con que fuentes de giro se puede mover la linea. */
    private void power(GuiGraphics g) {
        zones.clear(); tip = null; tipStack = ItemStack.EMPTY;
        zones.add(new Zone(0, 0, width, height, () -> power = false));
        g.fill(0, 0, width, height, 0x50201C16);
        int w = Math.min(290, width / 2), h = fy1 - fy0, x = fx0, y = fy0;
        zones.add(new Zone(x, y, w, h, () -> {}));
        Ui.frame(g, x, y, x + w, y + h, 3);
        Ui.rect(g, x, y, x + w, y + h, Theme.PAPER);
        Ui.rect(g, x, y, x + w, y + 30, Theme.PANEL);
        Ui.icon(g, Ui.BOLT, x + 11, y + 9, 14, Theme.COPPER);
        Ui.fit(g, f, s("energia"), x + 32, y + 8, w - 60, Theme.ACCENT);
        Ui.fit(g, f, s("energia_pide", String.format(Locale.ROOT, "%,d", Math.round(stress)), rpm), x + 32, y + 19, w - 60, Theme.MUTED);
        if (zone(x + w - 20, y + 7, 14, 14, () -> power = false)) Ui.round(g, x + w - 20, y + 7, 14, 14, 1, Theme.PICKED);
        Ui.icon(g, Ui.CLOSE, x + w - 18, y + 9, 10, Theme.TEXT);
        float yy = y + 36;
        Ui.text(g, f, t("energia_elige"), x + 9, yy, Theme.OK);
        yy += 13;
        for (Energia.Fuente q : Energia.options(stress)) {
            List<FormattedCharSequence> sub = f.split(t("energia_" + q.id().getPath(), q.args()), w - 46);
            float rh = 22 + sub.size() * 10;
            Motor.Tipo type = Arrays.stream(Motor.Tipo.values()).filter(v -> v.id.equals(q.id())).findFirst().orElse(null);
            boolean o = type != null ? zone(x + 8, yy, w - 16, rh, () -> engine(type)) : over(x + 8, yy, w - 16, rh);
            Ui.box(g, x + 8, yy, w - 16, rh, 1, 1, o ? Theme.COPPER : Theme.EDGE, Theme.FIELD);
            g.renderItem(PlanData.stackOf(q.id()), x + 13, (int) yy + 5);
            String c = "×" + String.format(Locale.ROOT, "%,d", q.count());
            Ui.text(g, f, c, x + w - 14 - f.width(c), yy + 6, Theme.ACCENT);
            Ui.fit(g, f, PlanData.stackOf(q.id()).getHoverName().getString(), x + 34, yy + 6, w - 54 - f.width(c), Theme.TEXT);
            for (int i = 0; i < sub.size(); i++) g.drawString(f, sub.get(i), x + 34, Math.round(yy + 18 + i * 10), Theme.MUTED, false);
            if (o) tip = type != null ? List.of(t("energia_motor")) : q.rpm() < rpm ? List.of(t("energia_subir", q.rpm(), rpm)) : null;
            yy += rh + 4;
        }
        List<FormattedCharSequence> help = f.split(t("energia_nota"), w - 34);
        int foot = help.size() * 10 + 8, end = y + h - foot;
        Ui.rect(g, x, end, x + w, y + h, Theme.PANEL);
        for (int i = 0; i < help.size(); i++) g.drawString(f, help.get(i), x + 11, end + 5 + i * 10, Theme.MUTED, false);
    }
    void show(Cajon c) { cajon = c; setFocused(null); }
    void shut() { cajon = null; setFocused(null); }
    private void drawer(GuiGraphics g, float pt) {
        zones.clear(); tip = null; tipStack = ItemStack.EMPTY;
        if (cajon.alive()) cajon.draw(g, fx0, fy0, fy1 - fy0, width, height, pt); else shut();
    }
    private boolean zoneText(GuiGraphics g, String text, float right, float y, Runnable r) {
        float w = f.width(text);
        boolean o = zone(right - w, y - 2, w, 11, r);
        Ui.text(g, f, text, right - w, y, o ? Theme.ACCENT : Theme.INFO);
        return o;
    }
    void choose(Solver.Node n, String key, String recipe) {
        choices.put(key, recipe);
        recomputeAround(n.thing);
        Solver.Node m = find(n.thing);
        if (m != null && !recipe.isEmpty() && !m.recipe.equals(recipe)) say("no_se_puede");
        if (manual) detail = null;
    }

    private void menu(GuiGraphics g) {
        int[] v = menu == 1 ? MINUTES : RPMS;
        int x = menu == 1 ? cx1 - 130 : cx1 - 66, y = fy0 + 24, w = menu == 1 ? 62 : 66, now = menu == 1 ? minutes : rpm;
        IntConsumer set = menu == 1 ? n -> minutes = n : n -> rpm = n;
        boolean time = menu == 1;
        zones.clear();
        zones.add(new Zone(0, 0, width, height, () -> menu = 0));
        Ui.box(g, x, y, w, v.length * 15 + 6, 1, 1, Theme.GRAPHITE, Theme.FIELD);
        for (int i = 0; i < v.length; i++) {
            int n = v[i];
            boolean o = zone(x + 3, y + 3 + i * 15, w - 6, 15, () -> { set.accept(n); menu = 0; recompute(); });
            if (o || n == now) Ui.round(g, x + 3, y + 3 + i * 15, w - 6, 14, 3, n == now ? Theme.PICKED : Theme.HOVER);
            Ui.center(g, f, time ? s("min", n) : n + " rpm", x + w / 2f, y + 6 + i * 15, n == now ? Theme.ACCENT : Theme.TEXT);
        }
    }

    private void suggestions(GuiGraphics g) {
        int x = hx, y = fy0 + 24, w = Math.max(170, cx1 - 182 - hx);
        Ui.box(g, x, y, w, suggestions.size() * 18 + 6, 1, 1, Theme.GRAPHITE, Theme.FIELD);
        tip = null; tipStack = ItemStack.EMPTY;
        for (int i = 0; i < suggestions.size(); i++) {
            Item it = suggestions.get(i);
            float yy = y + 3 + i * 18;
            if (zone(x + 3, yy, w - 6, 18, () -> pick(it))) Ui.round(g, x + 3, yy, w - 6, 18, 1, Theme.HOVER);
            g.renderItem(new ItemStack(it), x + 6, (int) yy + 1);
            Ui.fit(g, f, new ItemStack(it).getHoverName().getString(), x + 26, yy + 5, w - 34, Theme.TEXT);
        }
    }

    // ---------- interaccion ----------

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        x /= k; y /= k;
        if (button == 0) for (int i = zones.size() - 1; i >= 0; i--) {
            Zone z = zones.get(i);
            if (x >= z.x && x < z.x + z.w && y >= z.y && y < z.y + z.h) {
                z.click.run();
                minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1f, 0.2f));
                return true;
            }
        }
        if (cajon != null || detail != null || list || power || menu != 0) return true;
        for (EditBox b : List.of(search, qtyBox, nameBox)) if (x >= b.getX() - 18 && x < b.getX() + b.getWidth() + 6 && y >= b.getY() - 5 && y < b.getY() + 13) {
            setFocused(b);
            b.mouseClicked(Mth.clamp(x, b.getX(), b.getX() + b.getWidth() - 1), b.getY() + 2, button);
            if (b == search) updateSuggestions(search.getValue());
            return true;
        }
        setFocused(null);
        if (diagram != null && x >= cx0 && x < cx1 && y >= cy0 && y < cy1) {
            pressed = button == 0 ? diagram.at((x - cx0 - panX) / zoom, (y - cy0 - panY) / zoom) : null;
            travel = 0;
            dragging = true;
        }
        return true;
    }
    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        x /= k; y /= k; dx /= k; dy /= k;
        if (!dragging) return super.mouseDragged(x, y, button, dx, dy);
        travel += Math.abs(dx) + Math.abs(dy);
        panX += (float) dx; panY += (float) dy;
        return true;
    }
    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (dragging && travel <= 3 && pressed != null) { detail = pressed.thing; detailScroll = 0; }
        dragging = false; pressed = null;
        return super.mouseReleased(x / k, y / k, button);
    }
    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        x /= k; y /= k;
        if (cajon != null) { cajon.wheel(sy); return true; }
        if (detail != null) { detailScroll -= (int) Math.signum(sy); return true; }
        if (list) { listScroll -= (int) Math.signum(sy); return true; }
        if (book && x > px0) { planScroll -= (int) Math.signum(sy); return true; }
        if (x < cx0 || x >= cx1 || y < cy0 || y >= cy1 || menu != 0) return false;
        float old = zoom, lx = (float) x - cx0, ly = (float) y - cy0;
        zoom = Mth.clamp(zoom * (float) Math.pow(1.13, sy), 0.12f, 2.5f);
        panX = lx - (lx - panX) * zoom / old;
        panY = ly - (ly - panY) * zoom / old;
        return true;
    }
    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 256 && cajon != null) { shut(); return true; }
        // Tab y las flechas no deben llegar a los cuadros de texto que quedaron detras del cajon
        if (cajon != null && (key == 258 || key == 264 || key == 265 || (key == 262 || key == 263) && getFocused() == null)) return true;
        if (key == 256 && (detail != null || menu != 0)) { detail = null; menu = 0; return true; }
        if (key == 256 && (list || power)) { list = power = false; return true; }
        // Pegar un codigo funciona en cualquier parte de la mesa, tambien con el buscador activo
        if (isPaste(key) && Codigo.looksLike(minecraft.keyboardHandler.getClipboard())) { detail = null; list = power = false; if (cajon != null) shut(); menu = 0; paste(); return true; }
        if ((key == 257 || key == 335) && search.isFocused() && !suggestions.isEmpty()) { pick(suggestions.get(0)); return true; }
        if (super.keyPressed(key, scan, mods)) return true;
        if (!(getFocused() instanceof EditBox) && minecraft.options.keyInventory.matches(key, scan)) { onClose(); return true; }
        return false;
    }
    @Override public boolean isPauseScreen() { return false; }
}
