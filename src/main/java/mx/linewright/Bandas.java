package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/**
 * La linea ya conectada: cada material viaja en su propia banda, para que uno que sobra no le tape el paso a otro.
 * A la derecha van las maquinas, un renglon por paso y en orden; a la izquierda, las bandas troncales que bajan material de un renglon a los que siguen.
 * Por capas: 0 lo que sale de las maquinas, 1 las troncales, 2 lo que entra, 3 depositos y cuencas, 5 prensas y mezcladoras.
 * Todo se mueve con una sola punta de eje, al frente. Lo que no se sabe conectar con certeza se deja con sus barriles a un lado para conectarlo a mano.
 */
public final class Bandas {
    /** Un barril y lo que lleva. what: RAW se llena a mano, END es el resultado, EXTRA lo que sale de mas, HAND espera a un paso sin conectar, BACK recibe lo que ese paso produce. */
    enum Uso { RAW, END, EXTRA, HAND, BACK }

    private static final int REACH = 10, LONG = 20;
    private static final int[] EDGES = {5, 7, 9, 12, 15, 19, 25, 32, 40};
    enum Kind { DEPOT, BASIN, SAW, MILL, FAN, DEPLOYER, WHEELS, CRAFTER, SEQUENCE, HAND }

    static final class Net {
        final Thing thing; final int from;
        final List<Integer> taps = new ArrayList<>(), outs = new ArrayList<>();
        double flow;
        /** Conviene mover pilas y no piezas sueltas. */
        boolean bulk;
        /** Tambien es un producto: lo que no usan los demas pasos sigue hasta su barril. */
        boolean want;
        int k, z0, z1;
        Net(Thing t, int from) { thing = t; this.from = from; }
    }
    static final class Step {
        Solver.Node node; Kind kind; int many, index;
        String stage = "", machine = "";
        /** Piezas por minuto del primer material. */
        double rate;
        final List<Net> in = new ArrayList<>();
        final List<Thing> fluids = new ArrayList<>();
        Net out;
        List<Traza.Etapa> all;
        /** Ensambladores de cada unidad, a lo ancho y a lo alto. */
        int wide = 1, high = 1;
        /** Con muchos materiales o con huecos: los reparte un brazo, y solo se arma pegado a un almacen. */
        boolean mixed;
        /** Sus maquinas ya acomodadas, si se conecta a mano: no cambian de un intento a otro. */
        List<Traza.Dibujo> apart;
    }
    private static final class Row {
        final Step s; final int[] xs; final int z;
        List<Traza.Dibujo> hand = List.of();
        Row(Step s, int[] xs, int z) { this.s = s; this.xs = xs; this.z = z; }
        int out() { return z + switch (s.kind) { case SAW, DEPLOYER -> 1; case HAND -> s.in.size(); default -> 0; }; }
        /** En que z va la banda de cada material. */
        int lane(int i) { return z + switch (s.kind) { case FAN -> 2; case HAND -> i; default -> i == 0 ? -1 : 1; }; }
        int last() { return xs[xs.length - 1]; }
    }

    final List<Step> steps;
    private final Map<Thing, Net> nets = new LinkedHashMap<>();
    /** Si se intenta llevar por tubo lo liquido que sale de un paso. */
    private final boolean flow;
    /** Una sola maquina por paso, cada material que se trae en su propio barril junto a quien lo usa, y las troncales pegadas. */
    private final boolean mini;
    /** Se va a armar pegado a un almacen. */
    private boolean hub;
    /** Que parte de lo pedido alcanza a hacer. */
    private double share = 1;
    /** Con un almacen al centro: si cupo en el espacio pedido, donde empieza cada piso y cuanto mide. */
    boolean fits;
    /** De donde sale la materia prima que no se trae (ver Granja): van aparte, arriba. */
    List<Solver.Node> farms = List.of();
    boolean farmed(Thing t) { return farms.stream().anyMatch(n -> n.thing.equals(t)); }
    /** Cuantas veces se repite un paso para no frenar a los demas: solo el ventilador, que es el mas lento de los que limpian materia prima. */
    int copies(Step s) { return farms.isEmpty() || s.kind != Kind.FAN ? 1 : copies(s.rate); }
    static int copies(double rate) { return (int) Math.max(1, Math.min(FANS, Math.ceil(rate / FAN - 1e-6))); }
    static final int FANS = 3;
    /** Lo que tarda un brazo en llevar una cosa y volver, en ticks: ida, vuelta y lo que se detiene a buscar. */
    private static double trip(int rpm) { return 2 * Math.ceil(1024.0 / Math.clamp(rpm, 1, 256)) + 8; }
    /** Donde va el letrero de cada paso. */
    final Map<Integer, BlockPos> marks = new HashMap<>();
    List<Integer> floors = List.of(0);
    private Bandas(List<Step> steps, boolean flow, boolean mini) { this.steps = steps; this.flow = flow; this.mini = mini; }

    /** Otra hoja en blanco para los mismos pasos, sin volver a sacar cuentas. */
    Bandas blank() {
        Bandas b = new Bandas(steps, flow, mini);
        b.hub = hub; b.share = share; b.farms = farms;
        b.nets.putAll(nets);
        return b;
    }

    /** Se trae de fuera y cabe un barril junto a cada maquina que lo pide: no necesita troncal. */
    private boolean local(Net n) { return mini && n.from < 0; }
    /** El resultado: cae directo en su barril. */
    private boolean direct(Net n) { return mini && n.taps.isEmpty(); }

    // ---------- armado ----------

    private final Map<BlockPos, Traza.Pieza> put = new LinkedHashMap<>();
    private final Map<BlockPos, CompoundTag> data = new HashMap<>();
    final List<Traza.Barril> barrels = new ArrayList<>();
    int step;
    /** Algo cayo encima de otra cosa: ese acomodo no sirve. */
    String clash;

    private void put(int x, int y, int z, BlockState s) { put(x, y, z, s, ItemStack.EMPTY); }
    void put(int x, int y, int z, BlockState s, ItemStack icon) {
        BlockPos p = new BlockPos(x, y, z);
        Traza.Pieza old = put.putIfAbsent(p, new Traza.Pieza(p, s, icon, step));
        if (old != null && clash == null) clash = p.toShortString() + " " + old.state() + " / " + s;
    }
    void put(int x, int y, int z, String id, String... props) {
        // Los ejes y engranes no tienen modelo quieto: en la fabrica fantasma se dibujan como objeto
        put(x, y, z, Traza.block(id, props), id.equals("create:shaft") || id.equals("create:cogwheel") ? PlanData.stackOf(ResourceLocation.parse(id)) : ItemStack.EMPTY);
    }
    boolean is(BlockPos p, String id) { Traza.Pieza q = put.get(p); return q != null && q.state().is(Traza.block(id).getBlock()); }
    Traza.Pieza piece(BlockPos p) { return put.get(p); }
    boolean free(int x, int y, int z) { BlockPos p = new BlockPos(x, y, z); return !put.containsKey(p) && !air.contains(p); }
    /** Lugares que deben quedar vacios: por ahi baja una prensa, o cae lo que sale de una cuenca. */
    final Set<BlockPos> air = new HashSet<>();
    void clear(BlockPos p) { put.remove(p); data.remove(p); }
    Map<BlockPos, CompoundTag> data() { return data; }
    void data(int x, int y, int z, CompoundTag t) { data.put(new BlockPos(x, y, z), t); }
    private void shaft(int x, int y, int z, String axis) { put(x, y, z, "create:shaft", "axis", axis); }
    private void cog(int x, int y, int z, String axis) { put(x, y, z, "create:cogwheel", "axis", axis); }
    private void gearbox(int x, int y, int z, String axis) { put(x, y, z, "create:gearbox", "axis", axis); }
    private void chute(int x, int y, int z) { put(x, y, z, "create:chute", "facing", "down", "shape", "normal"); }
    private void barrel(int x, int y, int z, String facing, Thing t, Uso u) {
        put(x, y, z, "minecraft:barrel", "facing", facing);
        barrels.add(new Traza.Barril(new BlockPos(x, y, z), t, u.name().toLowerCase(Locale.ROOT)));
    }
    /** facing = hacia donde queda la boca; del otro lado esta lo que llena o vacia. */
    private void funnel(int x, int y, int z, String facing, boolean push, boolean brass) { put(x, y, z, brass ? "create:brass_belt_funnel" : "create:andesite_belt_funnel", "facing", facing, "shape", push ? "pushing" : "retracted"); }

    static CompoundTag item(Thing t) { CompoundTag c = new CompoundTag(); c.putString("id", t.id().toString()); c.putInt("count", 1); return c; }
    static CompoundTag only(String id, Thing t) { CompoundTag c = new CompoundTag(); c.putString("id", id); c.put("Filter", item(t)); return c; }
    /** Filtro de Create en modo "todo menos esto". */
    static CompoundTag except(String id, List<Thing> l) { return list(id, l, true); }
    static CompoundTag list(String id, List<Thing> l, boolean not) {
        List<CompoundTag> all = new ArrayList<>(l.stream().distinct().map(Bandas::item).toList());
        // En un filtro caben 18 cosas; si son mas, se le meten otros filtros
        while (all.size() > SLOTS) {
            List<CompoundTag> in = new ArrayList<>();
            for (int i = 0; i < all.size(); i += SLOTS) in.add(filter(all.subList(i, Math.min(all.size(), i + SLOTS)), false));
            all = in;
        }
        CompoundTag c = new CompoundTag();
        c.putString("id", id); c.put("Filter", filter(all, not));
        return c;
    }
    private static final int SLOTS = 18;
    private static CompoundTag filter(List<CompoundTag> l, boolean not) {
        ListTag items = new ListTag();
        for (int i = 0; i < l.size(); i++) { CompoundTag e = new CompoundTag(); e.putInt("slot", i); e.put("item", l.get(i)); items.add(e); }
        CompoundTag parts = new CompoundTag(), f = new CompoundTag();
        if (not) parts.putByte("create:filter_items_blacklist", (byte) 1);
        parts.put("create:filter_items", items);
        f.putString("id", "create:filter"); f.putInt("count", 1); f.put("components", parts);
        return f;
    }
    /** Lo que lleva escrito un filtro, tambien lo de los filtros que tenga adentro. parts = sus componentes. */
    public static List<CompoundTag> inside(CompoundTag parts) {
        List<CompoundTag> l = new ArrayList<>();
        inside(parts, l, 0);
        return l;
    }
    private static void inside(CompoundTag parts, List<CompoundTag> l, int deep) {
        for (net.minecraft.nbt.Tag x : parts.getList("create:filter_items", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            CompoundTag i = ((CompoundTag) x).getCompound("item"), in = i.getCompound("components");
            if (deep < 3 && in.contains("create:filter_items")) inside(in, l, deep + 1); else l.add(i);
        }
    }

    /** Una banda recta de a hasta b (en el sentido en que avanza), partida en tramos de los que caben y con polea en cada eje que la cruza. */
    private void belt(int from, int to, int y, int other, boolean alongX, Collection<Integer> axes) {
        int way = to >= from ? 1 : -1, a = Math.min(from, to), b = Math.max(from, to);
        TreeSet<Integer> in = new TreeSet<>();
        for (int s : axes) if (s >= a && s <= b) in.add(s);
        List<int[]> l = new ArrayList<>();
        while (b - a + 1 > LONG) {
            int e = a + LONG - 1;
            if (in.higher(e) == null) { e = in.last() - 1; if (b - e < 2) e--; }
            else if (b - e < 2) e--;
            if (e <= a || in.ceiling(a) == null || in.ceiling(a) > e) { clash = clash == null ? "banda sin eje " + from + ".." + to : clash; return; }
            l.add(new int[]{a, e});
            a = e + 1;
        }
        l.add(new int[]{a, b});
        String facing = alongX ? way > 0 ? "east" : "west" : way > 0 ? "south" : "north";
        for (int[] t : l) {
            int n = t[1] - t[0] + 1;
            Integer hit = in.ceiling(t[0]);
            if ((n < 2 || hit == null || hit > t[1]) && clash == null) clash = "tramo sin eje " + t[0] + ".." + t[1] + " y" + y + " en " + other;
            int first = way > 0 ? t[0] : t[1];
            for (int i = 0; i < n; i++) {
                int v = first + way * i, x = alongX ? v : other, z = alongX ? other : v;
                String part = i == 0 ? "start" : i == n - 1 ? "end" : in.contains(v) ? "pulley" : "middle";
                put(x, y, z, Traza.block("create:belt", "facing", facing, "slope", "horizontal", "part", part), PlanData.stackOf(ResourceLocation.parse("create:belt_connector")));
                CompoundTag c = new CompoundTag();
                c.putString("id", "create:belt");
                c.putBoolean("IsController", i == 0);
                c.putInt("Length", n);
                c.putInt("Index", i);
                c.put("Controller", new IntArrayTag(new int[]{alongX ? first : other, y, alongX ? other : first}));
                data(x, y, z, c);
            }
        }
    }

    // ---------- que se conecta ----------

    /** Una herramienta se hace una vez y ya: ni ella ni lo que lleva necesitan su lugar en la fabrica. */
    private static List<Acomodo.Etapas> steady(List<Acomodo.Etapas> l) {
        Set<Solver.Node> used = Collections.newSetFromMap(new IdentityHashMap<>()), on = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Acomodo.Etapas x : l) used.addAll(x.node().children);
        Deque<Solver.Node> next = new ArrayDeque<>();
        for (Acomodo.Etapas x : l) if (x.node().want > 0 || !used.contains(x.node())) next.add(x.node());
        while (!next.isEmpty()) { Solver.Node n = next.poll(); if (on.add(n)) for (Solver.Node c : n.children) if (!c.keep || c.want > 0) next.add(c); }
        return l.stream().filter(x -> on.contains(x.node())).toList();
    }

    static Traza.Dibujo de(List<Acomodo.Etapas> all0, Espacio e, boolean cut, PlanSpec spec) {
        // Si en compacto alcanza a hacer lo pedido, no tiene caso una mas grande
        Traza.Dibujo small = spec.mini() ? null : de(all0, e, cut, spec.compact());
        if (small != null && small.fits() && small.share() > 1 - 1e-6) return small;
        List<Acomodo.Etapas> l = steady(all0);
        final int minutes = spec.minutes();
        // Solo la primera granja de arboles: las demas maderas se traen
        List<Solver.Node> farms = new ArrayList<>();
        for (Acomodo.Etapas x : l) if (Granja.is(x.node()) && (x.node().type.toString().equals(Granja.DRILL) || farms.stream().allMatch(n -> n.type.toString().equals(Granja.DRILL)))) farms.add(x.node());
        l = l.stream().filter(x -> !Granja.is(x.node())).toList();
        final boolean mini = spec.mini() || !farms.isEmpty();
        List<Step> steps = new ArrayList<>();
        Map<Solver.Node, Step> of = new IdentityHashMap<>();
        for (Acomodo.Etapas x : l) { Step s = new Step(); s.node = x.node(); s.all = x.stages(); of.put(x.node(), s); steps.add(s); }
        steps = mini ? near(steps, of) : sort(steps, of);
        for (int i = 0; i < steps.size(); i++) steps.get(i).index = i;
        Bandas best = null;
        boolean fits = false;
        double cost = 0;
        boolean wet = steps.stream().anyMatch(s -> s.node.thing.isFluid());
        double share = 1;
        if (mini) {
            Bandas b = new Bandas(steps, wet, true);
            b.farms = farms;
            b.nets(of, minutes);
            for (Step s : steps) share = Math.min(share, 1 / Math.max(1, s.kind == Kind.FAN ? s.rate / FAN / b.copies(s) : s.node.load));
            for (Solver.Node n : farms) share = Math.min(share, 1 / Math.max(1, n.load));
        }
        if (mini) {
            final double alone = share;
            // Pegado al almacen se sabe que pasos reparte un brazo, que lleva las cosas de una en una
            Bandas t = new Bandas(steps, wet, true);
            t.hub = true;
            t.farms = farms;
            t.nets(of, minutes);
            for (Step s : steps) if (s.mixed) share = Math.min(share, minutes * 1200.0 / Math.max(1, (double) s.node.crafts * s.in.size() * trip(spec.rpm())));
            final double part = share;
            final List<Step> all = steps;
            java.util.function.Supplier<Bandas> fresh = () -> { Bandas b = new Bandas(all, wet, true); b.hub = true; b.share = part; b.farms = farms; b.nets(of, minutes); return b; };
            if (all.isEmpty() && !farms.isEmpty()) return alone(fresh.get(), spec, cut, e);
            // Una cadena no necesita almacen, ni brazo que reparta
            final double whole = alone;
            Bandas row = !farms.isEmpty() ? null : Arbol.best(() -> { Bandas b = new Bandas(all, wet, true); b.hub = true; b.share = whole; b.nets(of, minutes); return b; }, e);
            if (row != null && row.fits && row.barrels.size() < 5 && all.size() < 5) return row.finish(cut, true, spec, e);
            if (Nucleo.knows(fresh.get())) best = Nucleo.best(fresh, e, spec.rpm());
            if (row != null && (best == null || row.fits && !best.fits || row.fits == best.fits && row.score() <= best.score())) best = row;
            if (best != null) return best.finish(cut, best.fits, spec, e);
            com.mojang.logging.LogUtils.getLogger().debug("Linewright: no hub for {} steps {} of {}", steps.size(), Nucleo.knows(fresh.get()), steps.isEmpty() ? "" : steps.get(steps.size() - 1).node.thing.id());
        }
        for (int way = wet ? 0 : 1; way < 2 && best == null; way++) for (int edge : EDGES) {
            // La mini se queda con el primer ancho que se pueda
            if (mini && best != null) break;
            Bandas b = new Bandas(steps, way == 0, mini);
            b.share = share;
            b.nets(of, minutes);
            b.build(edge);
            if (b.clash != null) { com.mojang.logging.LogUtils.getLogger().debug("Linewright: belts layout {} discarded: {}", edge, b.clash); continue; }
            BlockPos z = b.size();
            boolean ok = (e.wide() == 0 || z.getX() <= e.wide()) && (e.deep() == 0 || z.getZ() <= e.deep()) && (e.high() == 0 || z.getY() <= e.high());
            double c = z.getX() * z.getZ() + 0.5 * Math.max(z.getX(), z.getZ()) * Math.max(z.getX(), z.getZ());
            if (best == null || ok && !fits || ok == fits && c < cost) { best = b; fits = ok; cost = c; }
        }
        // O varias compactas juntas, mientras no sean muchos barriles que llenar
        int times = small == null || mini || wet || spec.source() || spec.keep() > 0 ? 0 : (int) Math.ceil(1 / small.share() - 1e-6);
        if (times > 1 && times <= COPIES) {
            List<Step> all = near(steps, of);
            for (int i = 0; i < all.size(); i++) all.get(i).index = i;
            Bandas many = Arbol.best(() -> { Bandas b = new Bandas(all, false, true); b.hub = true; b.nets(of, minutes); return b; }, e, times);
            if (many != null && (best == null || many.fits && !fits || many.fits == fits && many.score() < best.score())) return many.finish(cut, many.fits, spec, e);
            for (int i = 0; i < steps.size(); i++) steps.get(i).index = i;
            if (best != null) best.nets(of, minutes);
        }
        return best == null ? null : best.finish(cut, fits, spec, e);
    }
    private static final int COPIES = 4;

    /** Solo la materia prima: cada una con su barril, sin fabrica debajo. */
    private static Traza.Dibujo alone(Bandas b, PlanSpec spec, boolean cut, Espacio e) {
        Map<Solver.Node, BlockPos> at = new LinkedHashMap<>();
        for (Solver.Node n : b.farms) {
            BlockPos p = new BlockPos(at.size() % 3, 0, at.size() / 3 * 2);
            b.barrel(p.getX(), 0, p.getZ(), "up", n.thing, Uso.END);
            at.put(n, p);
        }
        Granja.build(b, at, spec.rpm(), -1, b::sign);
        return b.finish(cut, true, spec, e);
    }
    /** El numero de letrero de una granja: despues de los pasos. */
    int sign(Solver.Node n) { return steps.size() + farms.indexOf(n); }

    /** Cada paso despues de los que le dan material. Si hay un ciclo, se rompe por el primero. */
    private static List<Step> sort(List<Step> l, Map<Solver.Node, Step> of) {
        List<Step> r = new ArrayList<>(), left = new ArrayList<>(l);
        Set<Step> done = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!left.isEmpty()) {
            Step n = left.stream().filter(s -> s.node.children.stream().allMatch(c -> of.get(c) == null || of.get(c) == s || done.contains(of.get(c)))).findFirst().orElse(left.get(0));
            left.remove(n); done.add(n); r.add(n);
        }
        return r;
    }

    /** Las piezas por minuto que seca, lava o funde un ventilador con tandas de dieciseis. */
    static final double FAN = 75;
    /** Cada paso justo despues de lo que necesita, empezando por la rama mas larga: asi las troncales son cortas y comparten columna. */
    private static List<Step> near(List<Step> l, Map<Solver.Node, Step> of) {
        List<Step> r = new ArrayList<>();
        Set<Step> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = l.size() - 1; i >= 0; i--) near(l.get(i), of, seen, r);
        return r;
    }
    private static int near(Step s, Map<Solver.Node, Step> of, Set<Step> seen, List<Step> r) {
        if (s == null || !seen.add(s)) return 0;
        s.node.children.stream().map(of::get).filter(Objects::nonNull).distinct().sorted(Comparator.comparingInt((Step c) -> -deep(c, of, 0))).forEach(c -> near(c, of, seen, r));
        r.add(s);
        return r.size();
    }
    private static int deep(Step s, Map<Solver.Node, Step> of, int level) {
        if (level > 12) return 0;
        int d = 0;
        for (Solver.Node c : s.node.children) { Step q = of.get(c); if (q != null && q != s) d = Math.max(d, deep(q, of, level + 1)); }
        return d + 1;
    }

    private void nets(Map<Solver.Node, Step> of, int minutes) {
        for (Step s : steps) {
            s.in.clear(); s.fluids.clear(); s.out = null;
            Map<Thing, Double> need = new LinkedHashMap<>();
            for (int i = 0; i < s.node.children.size(); i++) {
                Solver.Node c = s.node.children.get(i);
                if (c.keep || of.get(c) == s) continue;
                if (c.thing.isFluid()) { if (!s.fluids.contains(c.thing)) s.fluids.add(c.thing); }
                else need.merge(c.thing, i < s.node.amounts.size() ? (double) s.node.amounts.get(i) : c.count, Double::sum);
            }
            // Lo que el desplegador trae en la mano sin gastarlo tambien le llega: con uno basta
            if (s.all.size() == 1 && s.all.get(0).machine().equals("create:deployer") && need.size() == 1)
                for (Solver.Node c : s.node.children) if (c.keep && !c.thing.isFluid() && !need.containsKey(c.thing)) { need.put(c.thing, 1.0); break; }
            need.forEach((t, n) -> {
                Step from = steps.stream().filter(q -> q.index < s.index && q.node.thing.equals(t)).findFirst().orElse(null);
                Net net = nets.computeIfAbsent(t, k -> new Net(k, from == null ? -1 : from.index));
                net.flow += n * share / Math.max(1, minutes);
                if (s.in.isEmpty()) s.rate = n * share / Math.max(1, minutes);
                s.in.add(net);
            });
            kind(s);
        }
        // Un liquido que sale de un paso solo se entuba si alguien lo recibe entubado
        for (Step s : steps) if (s.node.thing.isFluid() && s.kind != Kind.HAND && steps.stream().noneMatch(q -> q.index > s.index && q.kind != Kind.HAND && q.fluids.contains(s.node.thing))) s.kind = Kind.HAND;
        for (Step s : steps) if (s.kind == Kind.WHEELS || s.kind == Kind.FAN && batch(s) > 1) s.in.get(0).bulk = true;
        for (Step s : steps) if (!s.node.thing.isFluid()) {
            s.out = nets.get(s.node.thing);
            if (s.out == null) { nets.put(s.node.thing, s.out = new Net(s.node.thing, s.index)); s.out.flow = s.node.count * share / Math.max(1, minutes); }
            else if (s.node.want > 0) { s.out.want = true; s.out.flow += s.node.want * share / Math.max(1, minutes); }
        }
    }
    /** El ventilador tarda lo mismo con una pieza que con dieciseis: cuantas juntar para dar abasto, sin que se queden unas pocas esperando. */
    private static int batch(Step s) { return Math.max(1, Math.min(16, (int) Math.ceil(s.rate / s.many / 7))); }
    /** Un proceso con maquina que se sabe conectar a la linea. */
    static boolean connects(ResourceLocation stage) {
        return switch (Solver.machineFor(stage).toString()) {
            case "create:mechanical_press", "create:mechanical_mixer", "create:mechanical_saw", "create:millstone", "create:deployer", "create:crushing_wheel", "create:spout", "create:mechanical_crafter", Addon.MILL, Addon.SLICER -> true;
            case "create:encased_fan" -> Addon.medium(stage.toString()) != null;
            default -> false;
        };
    }
    private void kind(Step s) {
        s.kind = Kind.HAND;
        s.mixed = false;
        if (hub && sequence(s)) { s.kind = Kind.SEQUENCE; s.stage = s.all.get(0).stage(); s.machine = s.all.get(0).machine(); s.many = 1; return; }
        if (s.all.size() != 1 || s.node.stages.size() != 1 || s.node.loops > 1 || s.node.thing.isFluid() && (!flow || !s.fluids.isEmpty())) return;
        Traza.Etapa e = s.all.get(0);
        s.stage = e.stage(); s.machine = e.machine(); s.many = e.many();
        int solid = s.in.size(), wet = s.fluids.size();
        // El liquido entra por el lado que deja libre el segundo material
        boolean one = solid == 1 && wet == 0, basin = solid + wet > 0 && solid + wet <= 2 && wet <= 1;
        Kind k = switch (s.machine) {
            case "create:mechanical_press" -> s.stage.equals("create:pressing") ? one ? Kind.DEPOT : null : (s.mixed = many(s)) || basin ? Kind.BASIN : null;
            case "create:mechanical_mixer" -> (s.mixed = many(s)) || basin ? Kind.BASIN : null;
            case "create:mechanical_saw" -> one ? Kind.SAW : null;
            case "create:millstone", Addon.MILL -> one ? Kind.MILL : null;
            case Addon.SLICER -> one ? Kind.DEPOT : null;
            case "create:encased_fan" -> one && Addon.medium(s.stage) != null ? Kind.FAN : null;
            case "create:deployer" -> wet == 0 && (solid == 2 || solid == 1 && s.node.children.stream().anyMatch(c -> c.keep)) ? Kind.DEPLOYER : null;
            case "create:crushing_wheel" -> one ? Kind.WHEELS : null;
            case "create:spout" -> solid == 1 && wet == 1 ? Kind.DEPOT : null;
            case "create:mechanical_crafter" -> one && grid(s) && (!hub || s.high < 3) || hub && wet == 0 && mixed(s) ? Kind.CRAFTER : null;
            default -> null;
        };
        // Nadie saca el liquido que sobra: la cuenca se llenaria y dejaria de trabajar
        if (k == Kind.BASIN && s.node.spills()) { s.mixed = false; return; }
        if (k != null && (!s.node.thing.isFluid() || k == Kind.BASIN)) s.kind = k;
    }

    /** Armado en secuencia con maquinas que trabajan sobre una banda. El liquido solo cabe en la primera. */
    private static boolean sequence(Step s) {
        List<Solver.Node.Paso> l = s.node.passes;
        if (l.isEmpty() || l.size() > 5 || s.node.thing.isFluid() || s.fluids.size() > 1) return false;
        for (int i = 0; i < l.size(); i++) switch (l.get(i).stage().toString()) {
            case "create:deploying" -> { if (l.get(i).with() == null || l.get(i).with().isFluid()) return false; }
            case "create:pressing" -> {}
            // La ultima no puede ser sierra si hay brazo, ni dos seguidas: no cabria la banda de en medio
            case "create:cutting" -> { if (i > 0 && Nucleo.cuts(l.get(i - 1)) || i == l.size() - 1 && l.stream().anyMatch(p -> p.with() != null && !p.with().isFluid())) return false; }
            case "create:filling" -> { if (i > 0 || l.get(i).with() == null) return false; }
            default -> { return false; }
        }
        return first(s) != null;
    }
    /** La pieza con que empieza una secuencia: la que no agrega ningun paso. */
    static Thing first(Step s) { return s.in.stream().map(n -> n.thing).filter(t -> s.node.passes.stream().noneMatch(p -> t.equals(p.with()))).findFirst().orElse(null); }

    /** Lleva algo que tambien usa otro paso. La tolva de una cuenca junta cinco pilas antes de llenarse, y mientras a los demas no les llega nada; un brazo solo toma lo de una tanda. */
    private boolean shared(Step s) { return s.in.stream().anyMatch(n -> shared(s, n.thing, 0)); }
    private boolean shared(Step s, Thing t, int deep) {
        if (steps.stream().anyMatch(q -> q != s && q.node.children.stream().anyMatch(c -> !c.keep && c.thing.equals(t)))) return true;
        // Lo que se hace aqui mismo se fija en de que se hace
        return deep < 12 && steps.stream().filter(q -> q != s && q.node.thing.equals(t)).anyMatch(q -> q.node.children.stream().anyMatch(c -> !c.keep && shared(q, c.thing, deep + 1)));
    }

    /** Mezclas de tres cosas o mas, o con algo compartido. */
    private boolean many(Step s) { return hub && s.fluids.size() < 2 && (s.in.size() + s.fluids.size() > 2 || shared(s)) && s.in.size() > 1 && s.in.size() <= 8 && !s.node.thing.isFluid(); }

    /** Cada casilla con lo suyo, hasta de tres por tres. */
    private static boolean mixed(Step s) {
        int n = s.node.cells.length, w = s.node.shapeWide;
        if (n == 0 || w < 1 || w > 3 || n % w != 0 || n / w > 3 || s.in.isEmpty()) return false;
        for (Thing t : s.node.cells) if (t != null && s.in.stream().noneMatch(q -> q.thing.equals(t))) return false;
        s.wide = w; s.high = n / w;
        return s.mixed = true;
    }

    /** Una receta de un solo material y sin huecos: cada columna se surte sola por abajo. */
    private static boolean grid(Step s) {
        int all = s.node.need.getOrDefault(ResourceLocation.parse(s.machine), 0);
        s.wide = s.high = 1;
        if (all == s.many) return true;
        int n = s.node.shape.length;
        if (n == 0 || all != s.many * n || s.node.shapeWide < 1 || n % s.node.shapeWide != 0) return false;
        for (boolean b : s.node.shape) if (!b) return false;
        s.wide = s.node.shapeWide;
        s.high = n / s.wide;
        return s.high <= 3 && s.wide <= 3;
    }

    // ---------- renglones ----------

    private static int start(Step s, int sign) { return switch (s.kind) { case SAW, MILL -> 3; case BASIN -> s.machine.endsWith("mixer") ? 3 : 2; case FAN -> sign > 0 ? 3 : 4; case WHEELS -> 4; case DEPOT -> Addon.slicer(s) ? sign > 0 ? 3 : 4 : 2; default -> 2; }; }
    /** Donde va cada maquina de un renglon. Las columnas de los ejes, cada diez, quedan libres. */
    private static int[] places(Step s, int count, int edge, int sign) {
        List<Integer> l = new ArrayList<>();
        boolean one = s.kind == Kind.FAN || Addon.slicer(s);      // todas con el mismo giro: de dos en dos engranes
        int gap = s.kind == Kind.BASIN || one ? 2 : s.kind == Kind.CRAFTER ? s.wide : 1, x = start(s, sign);
        while (l.size() < count && (l.isEmpty() || x <= edge)) {
            if (x % REACH == 0 || s.kind == Kind.BASIN && (x + 1) % REACH == 0) { x += one ? 2 : 1; continue; }
            l.add(x);
            if (s.kind == Kind.WHEELS) break;
            x += gap;
        }
        return l.stream().mapToInt(i -> i).toArray();
    }

    private void build(int edge) {
        final int zn = 0;
        Set<Integer> busy = new HashSet<>();
        List<Row> rows = new ArrayList<>();
        int z = zn + 3, turn = -1;      // turn = hacia donde gira el eje de las maquinas al llegar a cada renglon
        for (Step s : steps) {
            if (s.kind == Kind.HAND) {
                Row r = new Row(s, new int[]{3}, z);
                r.hand = s.apart == null ? s.apart = hand(s) : s.apart;
                int deep = s.in.size() + 1, boxes = 0;
                for (Traza.Dibujo d : r.hand) boxes += d.size().getZ() + 1;
                rows.add(r);
                z += Math.max(deep, boxes);
                continue;
            }
            for (int left = s.many; left > 0; ) {
                int up = s.kind == Kind.FAN ? 3 : s.kind == Kind.DEPLOYER ? 2 : 1;
                // El engrane del ventilador queda justo detras de la banda que lleva material al renglon anterior: si se tocan, el giro choca y se rompe
                if (s.kind == Kind.FAN && !rows.isEmpty()) {
                    Row old = rows.get(rows.size() - 1);
                    for (int i = 0; i < old.s.in.size(); i++) if (old.lane(i) == z + up - 4) { up++; break; }
                }
                Row r = new Row(s, places(s, left, edge, turn), z + up);
                rows.add(r);
                left -= r.xs.length;
                z += up + (s.kind == Kind.WHEELS || s.kind == Kind.FAN ? 3 : mini && s.in.size() == 1 && s.fluids.isEmpty() && s.kind != Kind.SAW && s.kind != Kind.DEPLOYER && !s.node.thing.isFluid() ? 1 : 2);
                if (s.kind != Kind.FAN && s.kind != Kind.CRAFTER) turn = -turn;
            }
        }
        int ze = z;
        busy.add(ze);      // ahi suben los ejes que unen las capas 0 y 2

        // Por donde pasa cada material
        for (Row r : rows) {
            for (int i = 0; i < r.s.in.size(); i++) r.s.in.get(i).taps.add(r.lane(i));
            if (r.s.out != null) { r.s.out.outs.add(r.out()); busy.add(r.out()); }
            if (r.s.kind == Kind.DEPLOYER) busy.add(r.lane(0));
        }
        List<Net> all = new ArrayList<>(nets.values()), apart = new ArrayList<>();
        all.removeIf(n -> { if (local(n)) n.k = -2; else if (direct(n)) apart.add(n); return local(n) || direct(n); });
        for (Net n : all) {
            n.z0 = n.from < 0 ? zn : Collections.min(n.outs);
            n.z1 = n.taps.isEmpty() || n.want ? Math.max(ze, Collections.max(n.outs) + 1) : Collections.max(n.taps) + 1;
            if (n.want) n.z1 = Math.max(n.z1, Collections.max(n.taps) + 1);
        }
        // Ejes que mueven las troncales: que cada una toque alguno, y nunca a mas de media banda
        TreeSet<Integer> lines = new TreeSet<>(List.of(zn));
        int end = all.stream().mapToInt(n -> n.z1).max().orElse(ze);
        List<Integer> can = new ArrayList<>();
        for (int i = zn + 1; i <= end; i++) if (!busy.contains(i)) can.add(i);
        for (int i = 0; i < can.size(); i++) {
            int at = can.get(i), before = lines.last(), next = i + 1 < can.size() ? can.get(i + 1) : Integer.MAX_VALUE;
            if (at < before + (mini ? 2 : 3)) continue;
            if (next != Integer.MAX_VALUE && next - before > REACH - 1 || all.stream().anyMatch(n -> n.z0 > before && n.z1 < next && n.z1 >= at && n.z0 <= at)) lines.add(at);
        }
        for (Net n : all) {
            if (lines.ceiling(n.z0) == null || lines.ceiling(n.z0) > n.z1) n.z0 = lines.floor(n.z0);
            while (lines.contains(n.z1 + 1)) n.z1++;
        }
        all.sort(Comparator.comparingInt((Net n) -> n.z0).thenComparingInt(n -> n.z1));
        List<int[]> cols = new ArrayList<>();
        if (mini) {
            // Pegadas: solo hay que dejar libre, a la derecha de cada una, el lugar del embudo por donde le llega material
            for (Net n : apart) n.z0 = n.z1 = n.outs.get(0);
            List<Net> set = new ArrayList<>(), todo = new ArrayList<>(all);
            todo.addAll(apart);
            for (Net n : todo) {
                for (n.k = -2; ; n.k--) if (n.k % REACH != 0 && (n.k + 1) % REACH != 0 && set.stream().noneMatch(q -> q.k == n.k ? q.z0 <= n.z1 + 2 && n.z0 <= q.z1 + 2
                        : q.k == n.k + 1 ? drops(n, rows).stream().anyMatch(o -> o >= q.z0 && o <= q.z1 + 1) : q.k == n.k - 1 && drops(q, rows).stream().anyMatch(o -> o >= n.z0 && o <= n.z1 + 1))) break;
                set.add(n);
            }
            cols.add(new int[]{set.stream().mapToInt(n -> n.k).min().orElse(-2), 0});
        } else for (Net n : all) {
            int[] c = cols.stream().filter(q -> q[1] < n.z0).findFirst().orElse(null);
            if (c == null) {
                int k = cols.isEmpty() ? -3 : cols.get(cols.size() - 1)[0] - 2;
                if ((k + 1) % REACH == 0) k -= 2;
                cols.add(c = new int[]{k, 0});
            }
            n.k = c[0];
            c[1] = n.z1 + 2;
        }
        int far = cols.isEmpty() ? -3 : cols.get(cols.size() - 1)[0], side = far - 2;      // con un hueco: las cajas que invierten el giro no deben tocar la polea de la ultima troncal

        // Ejes que mueven las bandas de los renglones
        int right = 3, longest = 0;
        for (Row r : rows) {
            int b = r.s.kind == Kind.HAND ? 3 : r.last() + (r.s.kind == Kind.WHEELS || r.s.kind == Kind.BASIN ? 1 : r.s.kind == Kind.CRAFTER ? r.s.wide - 1 : 0);
            right = Math.max(right, b + 1);
            for (Net n : r.s.in) longest = Math.max(longest, b + 2 - n.k);
            if (r.s.out != null) longest = Math.max(longest, b + 2 - r.s.out.k);
        }
        TreeSet<Integer> spines = new TreeSet<>(List.of(0));
        if (longest > LONG - 1) for (int x = REACH; x <= right; x += REACH) spines.add(x);
        if (longest > LONG - 1) for (int x = -REACH; x >= far + 1; x -= REACH) spines.add(x);

        Map<Integer, Integer> low = new HashMap<>();
        this.rows = rows;
        for (Row r : rows) row(r, spines);
        for (Net n : all) trunk(n, lines, rows);
        power(zn, ze, spines, lines, all, side, rows);
        for (Row r : rows) if (r.s.kind != Kind.HAND && !r.s.fluids.isEmpty()) pipes(r, rows);
        draw(tubes);
    }

    /** Donde algo ocupa el lado derecho de una troncal: el embudo por donde le llega material y la tolva que baja al desplegador. */
    private static List<Integer> drops(Net n, List<Row> rows) {
        List<Integer> l = new ArrayList<>(n.outs);
        for (Row r : rows) if (r.s.kind == Kind.DEPLOYER && r.s.in.get(0) == n) l.add(r.lane(0));
        return l;
    }
    /** La banda que entra a un renglon, desde su troncal hasta b. */
    private void lane(Net n, int z, int b, TreeSet<Integer> spines) {
        while (spines.contains(b + 1)) b++;
        if (local(n)) { barrel(n.k, 3, z, "up", n.thing, Uso.RAW); funnel(n.k + 1, 3, z, "east", true, brass(n)); }
        else funnel(n.k, 2, z, "west", false, brass(n));
        belt(n.k + 1, b, 2, z, true, spines);
        put(b + 1, 2, z, "create:andesite_casing");
    }
    private void out(Row r, int from, TreeSet<Integer> spines) {
        Net n = r.s.out;
        int z = r.out();
        belt(from, n.k + 1, 0, z, true, spines);
        funnel(n.k + 1, 1, z, "east", false, brass(n));
        if (direct(n)) barrel(n.k, 1, z, "up", n.thing, Uso.END);
        List<Thing> over = r.s.node.leftovers();
        if (r.s.kind != Kind.HAND && !over.isEmpty()) {
            put(1, 1, z, "create:brass_belt_funnel", "facing", "south", "shape", "retracted");
            data(1, 1, z, except("create:funnel", List.of(n.thing)));
            // Un solo barril, con el nombre de todo lo que le puede caer
            barrel(1, 1, z - 1, "up", over.get(0), Uso.EXTRA);
            for (Thing t : over.subList(1, over.size())) barrels.add(new Traza.Barril(new BlockPos(1, 1, z - 1), t, "extra"));
        }
    }
    /** Un embudo de andesita pasa de uno en uno; si no alcanza se pone el de laton, que pasa pilas. */
    private static boolean brass(Net n) { return n.bulk || n.flow > 100; }

    private void row(Row r, TreeSet<Integer> spines) {
        Step s = r.s;
        step = s.index;
        int z = r.z, last = r.last();
        if (s.kind == Kind.HAND) { handRow(r, spines); return; }
        int b = last + (s.kind == Kind.CRAFTER ? s.wide : 1);
        for (int i = 0; i < s.in.size(); i++) {
            Net n = s.in.get(i);
            int at = r.lane(i);
            if (s.kind == Kind.DEPLOYER && i == 0) {
                // Lo que se trabaja va abajo, en el deposito; lo que trae el desplegador en la mano, arriba
                if (local(n)) barrel(n.k + 1, 3, at, "up", n.thing, Uso.RAW); else funnel(n.k, 2, at, "west", false, brass(n));
                chute(n.k + 1, 2, at); chute(n.k + 1, 1, at);
                int c = b;
                while (spines.contains(c + 1)) c++;
                belt(n.k + 1, c, 0, at, true, spines);
                put(c + 1, 0, at, "create:andesite_casing");
                for (int x : r.xs) funnel(x, 1, at, "north", false, false);
                continue;
            }
            lane(n, at, s.kind == Kind.WHEELS ? last + 2 : b, spines);      // la polea del final no debe tocar el eje de una rueda
            for (int x : r.xs) for (int d = 0; d < (s.kind == Kind.CRAFTER ? s.wide : 1); d++) funnel(x + d, 3, at, at < z ? "north" : "south", false, brass(n));
        }
        List<Thing> raw = s.in.stream().map(n -> n.thing).toList();
        for (int x : r.xs) switch (s.kind) {
            case DEPOT -> { put(x, 3, z, "create:depot"); put(x, 5, z, s.machine, "facing", "east"); sieve(x, z, raw);
                if (Addon.slicer(s) && Addon.knife(s) != null) { put(x, 5, z - 1, "minecraft:hopper", "facing", "south"); barrels.add(new Traza.Barril(new BlockPos(x, 5, z - 1), Addon.knife(s), "raw")); }
            }
            case BASIN -> {
                boolean wet = s.node.thing.isFluid();
                put(x, 3, z, "create:basin", "facing", wet ? "down" : "east");
                // Con lo mismo a veces sale otra cosa (cuatro lingotes son una trampilla): que solo haga lo que toca
                if (!wet) data(x, 3, z, only("create:basin", s.node.lead()));
                put(x, 5, z, s.machine, "facing", "east");
                if (!s.node.heat.isEmpty() && !s.node.heat.equals("none")) put(x, 2, z, "create:blaze_burner");
                if (!wet) { chute(x + 1, 2, z); chute(x + 1, 1, z); }
            }
            case SAW -> {
                put(x, 3, z, s.machine, "facing", "up", "axis_along_first", "true");
                data(x, 3, z, only("create:saw", s.node.thing));
                for (int y = 1; y <= 3; y++) chute(x, y, z + 1);
            }
            case MILL -> { put(x, 3, z, s.machine, "facing", "east"); sieve(x, z, raw); }
            case CRAFTER -> {
                // Todo baja al primer renglon y sale por la primera columna; el de abajo reparte a los de su columna
                for (int d = 0; d < s.wide; d++) for (int h = 0; h < s.high; h++) {
                    put(x + d, 3 + h, z, s.machine, "facing", "south", "pointing", h > 0 || d == 0 ? "down" : "left");
                    if (s.high == 1) continue;
                    ListTag l = new ListTag();
                    for (int q = 0; q < (h == 0 ? s.high : 1); q++) { CompoundTag c = new CompoundTag(); c.putInt("X", 0); c.putInt("Y", h == 0 ? q : -h); c.putInt("Z", 0); l.add(c); }
                    CompoundTag in = new CompoundTag(), t = new CompoundTag();
                    in.putBoolean("Controller", h == 0); in.put("Data", l);
                    t.putString("id", "create:mechanical_crafter"); t.put("ConnectedInput", in);
                    data(x + d, 3 + h, z, t);
                }
                chute(x, 2, z); chute(x, 1, z);
            }
            case FAN -> {
                Traza.Hoja h = new Traza.Hoja();
                Traza.unit(h, s.node, s.stage, s.machine);
                // La tolva junta material y el embudo de encima lo deja en el deposito, por tandas si hace falta
                int many = batch(s);
                put(x, 2, z, "create:depot");
                put(x, 1, z, "create:smart_chute", "powered", "false");
                data(x, 1, z, except("create:smart_chute", raw));
                put(x, 3, z + 1, "minecraft:hopper", "facing", "north");
                funnel(x, 3, z, "north", true, many > 1);
                if (many > 1) { CompoundTag f = only("create:funnel", raw.get(0)); f.putInt("FilterAmount", many); f.putBoolean("UpTo", false); data(x, 3, z, f); }
                put(x, 2, z - 2, s.machine, "facing", "south");
                cog(x, 2, z - 3, "z");
                Traza.Pieza c = h.parts.get(new BlockPos(0, 0, 1));
                if (c == null) break;
                put(x, 2, z - 1, c.state(), c.icon());
                if (c.state().getBlock() instanceof LiquidBlock) {
                    put(x, 1, z - 1, "minecraft:glass");
                    for (int d = -1; d <= 1; d += 2) if (free(x + d, 2, z - 1) && !spines.contains(x + d)) put(x + d, 2, z - 1, "minecraft:glass");     // ahi va el eje, que tambien detiene la lava
                }
            }
            case DEPLOYER -> {
                put(x, 1, z, "create:depot");
                put(x, 3, z, s.machine, "facing", "down", "axis_along_first", "true");
                put(x, 1, z + 1, "create:brass_belt_funnel", "facing", "south", "shape", "pushing");
                data(x, 1, z + 1, except("create:funnel", raw.subList(0, 1)));
            }
            case WHEELS -> {
                for (int d = -1; d <= 1; d += 2) put(x + d, 2, z, Traza.block(s.machine, "axis", "z"), PlanData.stackOf(ResourceLocation.parse(s.machine)));
                chute(x, 3, z); chute(x, 1, z);
            }
            default -> {}
        }
        if (s.out != null) out(r, s.kind == Kind.BASIN || s.kind == Kind.WHEELS ? last + 1 : last, spines);
    }
    /** Tubos por colocar, cada uno con los lados por los que se une. */
    private final Map<BlockPos, Set<Direction>> tubes = new LinkedHashMap<>();
    private void tube(BlockPos from, BlockPos to) {
        BlockPos d = to.subtract(from);
        Direction way = Direction.getNearest(d.getX(), d.getY(), d.getZ());
        for (BlockPos p = from; !p.equals(to); p = p.relative(way)) {
            tubes.computeIfAbsent(p, k -> EnumSet.noneOf(Direction.class)).add(way);
            tubes.computeIfAbsent(p.relative(way), k -> EnumSet.noneOf(Direction.class)).add(way.getOpposite());
        }
    }
    private void draw(Map<BlockPos, Set<Direction>> l) {
        l.forEach((p, d) -> {
            String[] q = new String[12];
            for (Direction w : Direction.values()) { q[w.ordinal() * 2] = w.getName(); q[w.ordinal() * 2 + 1] = String.valueOf(d.contains(w)); }
            put(p.getX(), p.getY(), p.getZ(), "create:fluid_pipe", q);
        });
    }
    /** Hasta donde jala una bomba de Create. */
    private static final int PUMP = 14;
    /** A que altura sale el tubo de un renglon que hace un liquido: derecho si es una cuenca, por abajo si son varias. */
    private static int level(Row r) { return r.xs.length == 1 ? 3 : 1; }

    /** Un tubo a lo largo del renglon y una bomba al final. Las cuencas lo reciben por un lado y los surtidores por arriba.
     *  La bomba jala de un tanque, o por un tubo desde las cuencas del paso que hace ese liquido. */
    private void pipes(Row r, List<Row> rows) {
        step = r.s.index;
        boolean top = r.s.kind == Kind.DEPOT;
        int y = top ? 6 : 3, z = top ? r.z : r.z + 1, last = r.last();
        for (int x : r.xs) tubes.computeIfAbsent(new BlockPos(x, y, z), k -> EnumSet.noneOf(Direction.class)).add(top ? Direction.DOWN : Direction.NORTH);
        tube(new BlockPos(r.xs[0], y, z), new BlockPos(last + 1, y, z));
        tubes.get(new BlockPos(last + 1, y, z)).add(Direction.EAST);
        put(last + 2, y, z, "create:mechanical_pump", "facing", "west");
        List<Row> from = rows.stream().filter(q -> q.s.kind == Kind.BASIN && q.s.node.thing.equals(r.s.fluids.get(0))).toList();
        if (from.isEmpty()) {
            put(last + 3, y, z, "create:fluid_tank", "top", "true", "bottom", "true", "shape", "window");
            barrels.add(new Traza.Barril(new BlockPos(last + 3, y, z), r.s.fluids.get(0), "raw"));
            return;
        }
        // Por la derecha, mas alla de todo lo que hay entre los dos renglones
        int a = z, b = z, side = last + 4;
        for (Row q : from) { a = Math.min(a, q.z); b = Math.max(b, q.z); }
        for (BlockPos p : put.keySet()) if (p.getZ() >= a - 1 && p.getZ() <= b + 1) side = Math.max(side, p.getX() + 2);
        for (BlockPos p : tubes.keySet()) if (p.getZ() >= a - 1 && p.getZ() <= b + 1) side = Math.max(side, p.getX() + 2);
        BlockPos in = new BlockPos(last + 3, y, z), turn = new BlockPos(side, y, z);
        tube(in, turn);
        tubes.get(in).add(Direction.WEST);
        for (Row q : from) {
            // Otra bomba junto a las cuencas: una empuja y la otra jala
            int low = level(q), e = q.last();
            BlockPos down = new BlockPos(side, low, z), at = new BlockPos(side, low, q.z), near = new BlockPos(e + 3, low, q.z), end = new BlockPos(e + 1, low, q.z);
            tube(turn, down); tube(down, at); tube(at, near);
            tubes.get(near).add(Direction.WEST);
            BlockPos pump = new BlockPos(e + 2, low, q.z);
            if (free(pump.getX(), low, q.z)) put(e + 2, low, q.z, "create:mechanical_pump", "facing", "east");
            for (int x : q.xs) {
                BlockPos d = new BlockPos(x + 1, low, q.z), u = new BlockPos(x + 1, 3, q.z);
                tubes.computeIfAbsent(end, k -> EnumSet.noneOf(Direction.class)).add(Direction.EAST);
                tube(end, d); tube(d, u);
                tubes.get(u).add(Direction.WEST);
            }
            int n = side - last - 3 + Math.abs(y - low) + Math.abs(z - q.z) + side - e - 3, m = e - q.xs[0] + 3 - low;
            if ((n > 2 * PUMP || m > PUMP) && clash == null) clash = "tubo muy largo: " + n + ", " + m;
        }
    }
    /** Baja lo que ya esta hecho y deja lo que falta por trabajar. */
    private void sieve(int x, int z, List<Thing> raw) {
        put(x, 2, z, "create:smart_chute", "powered", "false");
        data(x, 2, z, except("create:smart_chute", raw));
        chute(x, 1, z);
    }

    /** Las maquinas de un paso que se conecta a mano, con sus ejes, en hileras. */
    static List<Traza.Dibujo> hand(Step s) {
        List<Acomodo.Etapas> one = List.of(new Acomodo.Etapas(s.node, s.all));
        return List.of(Acomodo.de(one, List.of(), Espacio.FREE, false));
    }
    private final List<BlockPos> loose = new ArrayList<>();
    private final Set<Block> idle = new LinkedHashSet<>();
    private void handRow(Row r, TreeSet<Integer> spines) {
        Step s = r.s;
        for (int i = 0; i < s.in.size(); i++) {
            int z = r.lane(i);
            if (local(s.in.get(i))) { barrel(4, 3, z, "up", s.in.get(i).thing, Uso.RAW); continue; }
            lane(s.in.get(i), z, 3, spines);
            funnel(3, 3, z, "west", false, false);
            barrel(4, 3, z, "up", s.in.get(i).thing, Uso.HAND);
        }
        if (s.out != null) {
            int z = r.out();
            belt(2, s.out.k + 1, 0, z, true, spines);
            funnel(s.out.k + 1, 1, z, "east", false, brass(s.out));
            if (direct(s.out)) barrel(s.out.k, 1, z, "up", s.out.thing, Uso.END);
            funnel(2, 1, z, "west", true, brass(s.out));
            barrel(3, 1, z, "up", s.node.thing, Uso.BACK);
        }
        loose(r.hand, Math.max(7, spines.last() + 3), r.z);
    }
    /** Coloca maquinas sueltas desde left hacia la derecha y desde at hacia el fondo; devuelve donde sigue. */
    int loose(List<Traza.Dibujo> l, int left, int at) {
        for (Traza.Dibujo d : l) {
            BlockPos by = new BlockPos(left + d.size().getX() - 1 - d.size().getX() / 2, 0, at);
            for (Traza.Pieza p : d.parts()) put(p.pos().getX() + by.getX(), p.pos().getY(), p.pos().getZ() + by.getZ(), p.state(), p.icon());
            d.gears().parts().forEach((p, b) -> put(p.getX() + by.getX(), p.getY(), p.getZ() + by.getZ(), b));
            for (BlockPos p : d.gears().ends()) loose.add(p.offset(by));
            idle.addAll(d.gears().idle());
            at += d.size().getZ() + 1;
        }
        return at;
    }

    private void trunk(Net n, TreeSet<Integer> lines, List<Row> rows) {
        step = n.from >= 0 ? n.from : rows.stream().filter(r -> r.s.in.contains(n)).mapToInt(r -> r.s.index).findFirst().orElse(0);
        belt(n.z0, n.z1, 1, n.k, false, lines);
        put(n.k, 1, n.z1 + 1, "create:andesite_casing");
        if (n.from < 0) { barrel(n.k, 2, 1, "up", n.thing, Uso.RAW); funnel(n.k, 2, 2, "south", true, brass(n)); }
        if (n.taps.isEmpty() || n.want) { funnel(n.k, 2, n.z1, "north", false, brass(n)); barrel(n.k, 2, n.z1 + 1, "up", n.thing, Uso.END); }
    }

    // ---------- giro ----------

    final List<BlockPos> ends = new ArrayList<>();

    private void power(int zn, int ze, TreeSet<Integer> spines, TreeSet<Integer> lines, List<Net> all, int side, List<Row> rows) {
        step = -1;      // de nadie: al dibujar se cuenta con el renglon que tenga mas cerca
        // La punta que se mueve: un eje al frente
        shaft(0, 2, zn - 2, "z");
        ends.add(new BlockPos(0, 2, zn - 2));
        boolean machines = rows.stream().anyMatch(r -> r.s.kind != Kind.HAND);
        if (machines) for (int y = 2; y <= 5; y++) cog(0, y, zn - 1, "z"); else shaft(0, 2, zn - 1, "z");

        // Entradas (capa 2) y salidas (capa 0): columnas de eje a lo largo, unidas al fondo por dos cajas que invierten el giro
        gearbox(0, 2, zn, "y");
        cog(-1, 2, zn, "x"); cog(-1, 1, zn, "x");
        for (int way = -1; way <= 1; way += 2) {
            int last = way < 0 ? Math.min(0, spines.first()) : Math.max(0, spines.last());
            for (int x = way; x != last + way && last != 0; x += way) {
                if (x == -1) continue;
                int m = Math.floorMod(x * way, REACH);
                if (m == 0) gearbox(x, 2, zn, "y"); else if (m == 2) gearbox(x, 2, zn, "y"); else shaft(x, 2, zn, "x");
            }
        }
        // La primera z con banda en la capa 0: antes no hace falta eje
        int low = rows.stream().filter(r -> r.s.out != null || r.s.kind == Kind.DEPLOYER).mapToInt(r -> r.s.kind == Kind.DEPLOYER ? r.z - 2 : r.out()).min().orElse(ze);
        Set<Integer> flip = new HashSet<>();
        for (Row r : rows) if (r.s.kind == Kind.DEPLOYER) { flip.add(r.z - 2); flip.add(r.z); }
        for (int x : spines) {
            for (int z = zn + 1; z < ze; z++) if (free(x, 2, z)) shaft(x, 2, z, "z");
            for (int z = low; z < ze; z++) if (free(x, 0, z)) { if (flip.contains(z)) gearbox(x, 0, z, "y"); else shaft(x, 0, z, "z"); }
            gearbox(x, 2, ze, "x"); shaft(x, 1, ze, "y"); gearbox(x, 0, ze, "x");
        }

        // Troncales (capa 1): un eje a lo ancho en cada linea, y otro a un lado que los une
        int before = Integer.MIN_VALUE;
        List<Integer> used = lines.stream().filter(v -> all.stream().anyMatch(n -> n.z0 <= v && v <= n.z1)).toList();
        for (int v : lines) {
            if (v != zn && !used.contains(v)) continue;
            boolean more = used.stream().anyMatch(q -> q > v);
            int from = more || before != Integer.MIN_VALUE ? side : all.stream().filter(n -> n.z0 <= v).mapToInt(n -> n.k).min().orElse(-1);
            int to = v == zn ? -2 : all.stream().filter(n -> n.z0 <= v && v <= n.z1).mapToInt(n -> n.k).max().orElse(side);
            if (before != Integer.MIN_VALUE) for (int z = before + 1; z < v; z++) if (z == before + 1) gearbox(side, 1, z, "y"); else shaft(side, 1, z, "z");
            for (int x = from; x <= to; x++) if (x == side) gearbox(side, 1, v, "y"); else {
                Traza.Pieza old = put.get(new BlockPos(x, 1, v));
                if (old == null || !old.state().is(BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:belt")))) shaft(x, 1, v, "x");
            }
            before = v;
        }

        // Maquinas: un eje a lo largo por arriba y, en cada renglon, lo que lo lleva hasta ellas
        if (!machines) return;
        int m = -1, done = zn - 1;
        for (Row r : rows) {
            if (r.s.kind == Kind.HAND) continue;
            step = r.s.index;
            boolean spout = r.s.kind == Kind.DEPOT && !r.s.fluids.isEmpty();
            int z = r.z + (r.s.kind == Kind.FAN ? -3 : r.s.kind == Kind.WHEELS || spout ? 1 : 0), last = r.last();
            Set<Integer> xs = new HashSet<>();
            for (int x : r.xs) xs.add(x);
            for (int q = done + 1; q < z; q++) shaft(0, 5, q, "z");
            done = z;
            if (r.s.kind == Kind.FAN) {
                for (int y = 3; y <= 5; y++) cog(0, y, z, "z");
                for (int x = 1; x <= last; x++) cog(x, 3, z, "z");
                if ((last % 2 == 0 ? -m : m) < 0 && clash == null) clash = "ventilador al reves";
                continue;
            }
            if (r.s.kind == Kind.CRAFTER) {
                for (int y = 3; y <= 5; y++) cog(0, y, z, "z");
                for (int x = 1; x < last; x++) if (free(x, 3, z)) cog(x, 3, z, "z");
                continue;
            }
            gearbox(0, 5, z, "y");
            int v = m;
            m = -m;
            switch (r.s.kind) {
                case DEPOT -> {
                    if (Addon.slicer(r.s)) { down(z, 4); gearbox(2, 4, z, "z"); for (int x = 2; x <= last; x++) if (!xs.contains(x)) cog(x, 5, z, "y"); break; }
                    if (!spout) { along(1, last, 5, z, xs); break; }
                    along(1, last + 1, 5, z, Set.of());
                    cog(last + 2, 5, z, "x"); cog(last + 2, 6, z, "x");
                }
                case BASIN -> {
                    boolean wet = !r.s.fluids.isEmpty(), made = r.s.node.thing.isFluid();
                    // La bomba es un engrane mas al final de esta columna
                    if (made) for (int y = r.s.machine.endsWith("mixer") ? 4 : 5; y > level(r); y--) cog(last + 2, y, z, "x");
                    if (made && r.s.machine.endsWith("mixer")) { cog(last + 1, 5, z, "y"); gearbox(last + 1, 4, z, "z"); }
                    if (!r.s.machine.endsWith("mixer")) {
                        along(1, wet || made ? last + 1 : last, 5, z, xs);
                        if (wet) for (int y = 5; y >= 3; y--) cog(last + 2, y, z, "x");
                        break;
                    }
                    if (wet) { cog(last + 1, 5, z, "y"); gearbox(last + 1, 4, z, "z"); cog(last + 2, 4, z, "x"); cog(last + 2, 3, z, "x"); }
                    down(z, 4); gearbox(2, 4, z, "z");
                    for (int x = 2; x <= last; x++) if (!xs.contains(x)) cog(x, 5, z, "y");
                }
                case MILL -> { if (Addon.mill(r.s)) { down(z, 3); along(2, last, 3, z, xs); break; } down(z, 4); gearbox(2, 4, z, "z"); for (int x = 2; x <= last; x++) if (!xs.contains(x)) cog(x, 3, z, "y"); }
                case DEPLOYER -> { down(z, 3); along(2, last, 3, z, xs); }
                case SAW -> { down(z, 3); if (v < 0) shaft(2, 3, z, "x"); else gearbox(2, 3, z, "y"); along(3, last, 3, z, xs); }
                case WHEELS -> {
                    down(z, 2);
                    if (v < 0) shaft(2, 2, z, "x"); else gearbox(2, 2, z, "y");
                    gearbox(last - 1, 2, z, "y"); shaft(last, 2, z, "x"); gearbox(last + 1, 2, z, "y");
                }
                default -> {}
            }
        }
    }
    private void along(int from, int to, int y, int z, Set<Integer> skip) { for (int x = from; x <= to; x++) if (!skip.contains(x)) shaft(x, y, z, "x"); }
    private void down(int z, int to) { for (int y = 5; y >= to; y--) cog(1, y, z, "x"); }

    // ---------- resultado ----------

    private List<Row> rows = List.of();
    private int near(Traza.Pieza p) { return p.step() >= 0 ? p.step() : rows.stream().min(Comparator.comparingInt(r -> Math.abs(r.z - p.pos().getZ()))).map(r -> r.s.index).orElse(0); }
    int[] box() {
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (BlockPos p : put.keySet()) {
            int[] c = {p.getX(), p.getY(), p.getZ()};
            for (int i = 0; i < 3; i++) { b[i] = Math.min(b[i], c[i]); b[i + 3] = Math.max(b[i + 3], c[i]); }
        }
        return b;
    }
    boolean within(Espacio e) { BlockPos z = size(); return (e.wide() == 0 || z.getX() <= e.wide()) && (e.deep() == 0 || z.getZ() <= e.deep()) && (e.high() == 0 || z.getY() <= e.high()); }
    /** Mas alta que esto, llenar los barriles de arriba ya es un problema. */
    static final int TALL = 14;
    /** Lo que cuesta armarla: las piezas, el espacio y, si queda muy alta, subir. */
    double score() { BlockPos z = size(); return put.size() + z.getX() * z.getY() * z.getZ() / 6.0 + 25.0 * Math.max(0, z.getY() - TALL); }
    /** Poco terreno, y de lo que ocupe lo mismo, lo mas bajo. */
    double cost() { BlockPos z = size(); return z.getX() * z.getZ() * (30.0 + z.getY()); }
    BlockPos size() { int[] b = box(); return new BlockPos(b[3] - b[0] + 1, b[4] + 1, b[5] - b[2] + 1); }

    private Fuente.Puesto extra = Fuente.Puesto.NADA;
    /** Con la fuente de giro y los pedidos, si se quieren. Ya con ellos puede dejar de caber. */
    private Traza.Dibujo finish(boolean cut, boolean fits, PlanSpec spec, Espacio e) {
        extra = Fuente.de(this, spec);
        if (clash != null) com.mojang.logging.LogUtils.getLogger().warn("Linewright: power source overlaps: {}", clash);
        BlockPos z = size();
        return draw(cut, fits && (e.wide() == 0 || z.getX() <= e.wide()) && (e.deep() == 0 || z.getZ() <= e.deep()) && (e.high() == 0 || z.getY() <= e.high()));
    }
    boolean tower() { return hub; }
    Collection<Traza.Pieza> pieces() { return put.values(); }
    void take(BlockPos p) { put.remove(p); data.remove(p); }

    /** Una hoja en blanco, para lo que no es una linea (ver Motor). */
    static Bandas canvas() { return new Bandas(List.of(), false, false); }
    /** Lo que haya en la hoja como un solo paso. */
    Traza.Dibujo plain(Thing thing, long count, Espacio e) {
        if (put.isEmpty()) return new Traza.Dibujo(List.of(), List.of(), false, new Giro.Red(Map.of(), List.of(), Set.of()), BlockPos.ZERO, List.of(0), true);
        int[] b = box();
        BlockPos z = size();
        Traza.Dibujo d = draw(false, (e.wide() == 0 || z.getX() <= e.wide()) && (e.deep() == 0 || z.getZ() <= e.deep()) && (e.high() == 0 || z.getY() <= e.high()));
        BlockPos sign = new BlockPos(z.getX() / 2 - (b[3] - b[0]) / 2, z.getY() + 1, z.getZ() / 2);
        return new Traza.Dibujo(d.parts(), List.of(new Traza.Paso(thing, count, sign)), false, d.gears(), z, d.floors(), d.fits(), d.data(), d.barrels(), List.of(), 1, Fuente.Puesto.NADA);
    }

    private Traza.Dibujo draw(boolean cut, boolean fits) {
        int[] b = box();
        BlockPos z = size(), by = new BlockPos(z.getX() / 2 - b[3], 0, -b[2]);
        List<Traza.Pieza> parts = new ArrayList<>();
        // De abajo hacia arriba, que es como se construye
        put.values().stream().sorted(Comparator.comparingInt((Traza.Pieza p) -> p.pos().getY())).forEach(p -> parts.add(new Traza.Pieza(p.pos().offset(by), p.state(), p.icon(), near(p))));
        Map<BlockPos, CompoundTag> d = new HashMap<>();
        data.forEach((p, t) -> {
            if (t.contains("Controller")) { int[] c = t.getIntArray("Controller"); t.put("Controller", new IntArrayTag(new int[]{c[0] + by.getX() , c[1], c[2] + by.getZ()})); }
            d.put(p.offset(by), t);
        });
        Traza.Paso[] signs = new Traza.Paso[steps.size() + farms.size()];
        for (Row r : rows) if (signs[r.s.index] == null) signs[r.s.index] = new Traza.Paso(r.s.node.thing, r.s.node.count, new BlockPos(r.xs[0], 7, r.z).offset(by));
        marks.forEach((i, p) -> { Solver.Node n = i < steps.size() ? steps.get(i).node : farms.get(i - steps.size()); signs[i] = new Traza.Paso(n.thing, n.count, p.offset(by)); });
        for (int i = 0; i < signs.length; i++) if (signs[i] == null) { Solver.Node n = i < steps.size() ? steps.get(i).node : farms.get(i - steps.size()); signs[i] = new Traza.Paso(n.thing, n.count, new BlockPos(z.getX() / 2, z.getY() + 1, z.getZ() / 2)); }
        List<BlockPos> e = new ArrayList<>();
        for (BlockPos p : ends) e.add(p.offset(by));
        for (BlockPos p : loose) e.add(p.offset(by));
        List<Thing> hand = new ArrayList<>();
        for (Step s : steps) if (s.kind == Kind.HAND) hand.add(s.node.thing);
        // No se pudo armar con almacen: la materia prima se trae
        for (int i = 0; i < farms.size(); i++) if (!marks.containsKey(steps.size() + i)) hand.add(farms.get(i).thing);
        return new Traza.Dibujo(parts, List.of(signs), cut, new Giro.Red(Map.of(), e, idle), z, floors, fits, d,
                barrels.stream().map(q -> q.at(q.pos().offset(by))).toList(), hand, share, extra);
    }
}
