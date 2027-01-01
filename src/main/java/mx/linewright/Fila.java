package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.LiquidBlock;

import java.util.*;

/**
 * La version mas chica: si cada paso solo le da al que sigue, no hace falta almacen. Las maquinas van en una fila y cada una le pasa lo suyo a la de junto;
 * lo que se trae entra por barriles al frente, junto a la maquina que lo usa. Como por cada lugar pasa una sola cosa, nada se atora y no hay que apagar nada.
 *
 * La fila corre hacia +x en z = 0: abajo (y = 0) lo que se mueve, encima (y = 1) lo que se llena por un lado, y arriba prensas y mezcladoras.
 * El giro va por el frente, a ras de suelo (z = -1), y sube donde haga falta.
 */
final class Fila {
    private final Bandas b;
    /** Los pasos de la fila, en orden: cada uno le da al que sigue. */
    private final List<Bandas.Step> steps;
    /** La que termina en el resultado. Las demas dejan caer lo suyo en otra (ver Arbol). */
    private final boolean root;
    /** Lugares de mas entre maquinas, cuando pegadas se estorban. */
    private final int pad;
    /** Por donde se prefiere que entre cada material: si de un modo no cabe, se prueba otro. */
    private final int turn;
    static final int TURNS = 6;
    private static final int[][] DOORS = {{0, 1, 2, 3, 4}, {2, 0, 3, 1, 4}, {3, 1, 2, 0, 4}, {2, 3, 0, 1, 4}};
    /** Entre dos sierras, una banda: asi no van unidas con cadena y el giro puede llegar a los dos lados. */
    private final boolean split;
    /** Cuantos espaciados se prueban. */
    static final int PADS = 4;
    /** Tambien lo que ya viene por arriba vuelve a bajar a una banda antes de seguir: ocupa mas, pero deja lugar para el giro. */
    private final boolean loose;
    /** Que tanto de lo de cada paso se hace aqui. */
    private final double[] part;
    /** Un barril que llena otra fila: donde, con que paso, y que tanto de lo de ese paso. */
    record Lado(int x, int y, int z, Bandas.Step from, double part) {}
    final List<Lado> sides = new ArrayList<>();
    /** Por donde sale lo de una fila que no es la ultima. */
    int endX, endY;
    Fila(Bandas b, List<Bandas.Step> steps, boolean root, int pad, double part, int turn) {
        this.turn = turn % 4; split = turn > 3;
        this.b = b; this.steps = steps; this.root = root; this.pad = pad > 2 ? 1 : pad; loose = pad > 2;
        this.part = new double[steps.size()];
        this.part[steps.size() - 1] = part;
        for (int i = steps.size() - 2; i >= 0; i--) this.part[i] = this.part[i + 1] * uses(steps.get(i + 1), steps.get(i).out) / Math.max(1, steps.get(i).node.count);
    }

    static boolean made(Bandas.Net n) { return n.from >= 0; }
    /** Cuanto gasta de eso todo el paso. */
    private static double uses(Bandas.Step s, Bandas.Net n) {
        double all = 0;
        for (int i = 0; i < s.node.children.size(); i++) { Solver.Node c = s.node.children.get(i); if (c.thing.equals(n.thing)) all += c.keep ? 1 : i < s.node.amounts.size() ? s.node.amounts.get(i) : c.count; }
        return all;
    }
    static boolean knows(Bandas.Step s) {
        if (s.node.thing.isFluid() || !s.fluids.isEmpty() || s.in.isEmpty() || s.node.loops > 1) return false;
        boolean keeps = s.node.children.stream().anyMatch(c -> c.keep);
        return switch (s.kind) {
            case SAW, FAN -> !keeps;
            case MILL -> s.machine.equals("create:millstone");
            case WHEELS -> !keeps;
            case DEPOT -> s.machine.equals("create:mechanical_press");
            case BASIN -> s.in.size() < 4;
            case DEPLOYER -> s.in.size() == 2;
            case CRAFTER -> s.node.cells.length == s.wide * s.high || s.in.size() == 1;
            default -> false;
        };
    }

    // ---------- lo que se mueve ----------

    /** El siguiente lugar libre; si su parte de arriba ya la ocupa lo que le echa material; donde empezo la banda que sigue abierta (-1 = ninguna); y si junto hay una sierra que se puede vaciar por arriba. */
    private int x, open = -1;
    private boolean top, saw;
    /** Donde quedo lo que ya se saco por un embudo hacia un lado: ahi va lo que lo recibe. */
    private boolean side;
    private final Set<Integer> roofs = new HashSet<>();

    private double now;
    private int at;
    private boolean last() { return at == steps.size() - 1; }
    boolean build() {
        for (at = 0; at < steps.size(); at++) {
            Bandas.Step s = steps.get(at);
            b.step = s.index;
            now = part[at];
            Bandas.Net from = at == 0 ? null : steps.get(at - 1).out;
            switch (s.kind) {
                case SAW -> saw(s, from);
                case DEPOT -> press(s, from);
                case FAN -> fan(s, from);
                case MILL -> mill(s, from);
                case WHEELS -> wheels(s, from);
                case BASIN -> basin(s, from);
                case DEPLOYER -> deployer(s, from);
                case CRAFTER -> { if (!crafter(s, from)) return false; }
                default -> { return false; }
            }
            if (!s.node.leftovers().isEmpty() && s.kind != Bandas.Kind.MILL && !(root && last())) sift(s);
        }
        at--;
        end(steps.get(at));
        return true;
    }

    private void mark(Bandas.Step s, int at, int y) { b.marks.put(s.index, new BlockPos(at, y, 0)); }
    private void barrel(int x, int y, int z, Thing t, Bandas.Uso u) {
        b.put(x, y, z, "minecraft:barrel", "facing", "north");
        b.barrels.add(new Traza.Barril(new BlockPos(x, y, z), t, u.name().toLowerCase(Locale.ROOT)));
    }
    /** El barril de donde sale algo que no viene por la fila: se llena a mano, o lo llena otra. share = que tanto de eso va aqui. */
    private void bring(int x, int y, int z, Bandas.Step s, Bandas.Net n, double share) {
        double many = now * share * uses(s, n);
        b.put(x, y, z, "minecraft:barrel", "facing", "north");
        if (made(n)) { Bandas.Step q = b.steps.get(n.from); sides.add(new Lado(x, y, z, q, many / Math.max(1, q.node.count))); }
        else { sides.add(new Lado(x, y, z, null, 0)); b.barrels.add(new Traza.Barril(new BlockPos(x, y, z), n.thing, "raw", (long) Math.ceil(many - 1e-6))); }
    }
    private void funnel(int x, int z, String facing, String shape, CompoundTag filter, boolean brass) {
        b.put(x, 1, z, filter != null || brass ? "create:brass_belt_funnel" : "create:andesite_belt_funnel", "facing", facing, "shape", shape);
        if (filter != null) b.data(x, 1, z, filter);
    }
    private static boolean brass(Bandas.Net n) { return n != null && n.flow > 100; }

    /** Termina la banda abierta en el ultimo lugar que ocupa. */
    private void close() {
        if (open < 0) return;
        if (x - open < 2) x++;
        belts.add(new int[]{open, x - 1});
        open = -1;
    }
    private final List<int[]> belts = new ArrayList<>();

    /** Deja lo que viene en un lugar de arriba (y = 1), que es el que devuelve. not = lo que todavia no debe pasar. */
    private int lift(Bandas.Net n, CompoundTag not) {
        if (side && loose) drop();
        if (side) { side = false; return x; }
        if (open >= 0 || top || pad > 0) {
            if (open < 0) { open = x; x++; if (top) roofs.add(open); top = false; saw = false; }
            while (x - open < 2 || roofs.contains(x - 1)) x++;
            x += pad;
            close();
        } else if (saw) saw = false;
        else { b.put(x, 0, 0, "create:depot"); x++; }
        funnel(x - 1, 0, "west", "pulling", not, brass(n));
        return x;
    }
    /** Lo que ya paso por un embudo hacia un lado vuelve a bajar. */
    private void drop() {
        if (!side) return;
        b.put(x, 1, 0, "create:chute", "facing", "down", "shape", "normal");
        side = false; top = true; saw = false;
    }
    /** Lo que se trae entra por un lado a una maquina de arriba. */
    private int feed(Bandas.Step s, Bandas.Net raw) {
        b.put(x, 1, 0, "minecraft:hopper", "facing", "east");
        bring(x, 2, 0, s, raw, 1);
        return ++x;
    }

    private void saw(Bandas.Step s, Bandas.Net from) {
        boolean first = from == null, over = top;
        if (first) {
            b.put(x, 1, 0, "minecraft:hopper", "facing", "down");
            bring(x, 2, 0, s, s.in.get(0), 1);
        } else {
            boolean side0 = side;
            drop();
            over = side0;
            // Bajo un ensamblador o una cuenca no cabe la sierra: primero una banda
            if (open < 0 && !side0 && !fromSaw && !fromMill) { open = x; if (top) roofs.add(x); x++; }
            if (fromMill) over = true;
            if (split && open < 0 && (side0 || fromSaw)) { open = x; if (side0) roofs.add(x); x += 3; over = false; }
            close();
        }
        b.put(x, 0, 0, s.machine, "facing", "up", "axis_along_first", "false");
        b.data(x, 0, 0, Bandas.only("create:saw", s.node.thing));
        taps.add(new Tap(new int[]{x}, 'S', -1, s.index));
        mark(s, x, first ? 4 : 3);
        x++;
        top = false; saw = !first && !over;
        fromSaw = true; fromMill = false;
    }
    private boolean fromSaw, fromMill;

    private void press(Bandas.Step s, Bandas.Net from) {
        start(s, from);
        x += pad;
        int at = x++;
        b.put(at, 2, 0, s.machine, "facing", "north");
        roofs.add(at);
        b.air.add(new BlockPos(at, 1, 0));
        up(at, s.index);
        b.put(at, 1, -1, "create:shaft", "axis", "y");
        b.put(at, 2, -1, "create:gearbox", "axis", "x");
        mark(s, at, 4);
        fromSaw = fromMill = false;
    }
    /** Una banda con lo que viene, o con lo que se trae. */
    private void start(Bandas.Step s, Bandas.Net from) {
        if (from == null) {
            bring(x, 1, 0, s, s.in.get(0), 1);
            x++;
            funnel(x, 0, "east", "pushing", null, brass(s.in.get(0)));
            roofs.add(x);
            open = x++;
            return;
        }
        drop();
        if (open < 0) { if (top) roofs.add(x); open = x++; }
        top = false; saw = false;
    }

    /** Cuanto entra de una vez al aire: tarda lo mismo con una pieza que con dieciseis. */
    private static final int BATCH = 16;
    private void fan(Bandas.Step s, Bandas.Net from) {
        Thing raw = s.in.get(0).thing;
        Traza.Hoja h = new Traza.Hoja();
        Traza.unit(h, s.node, s.stage, s.machine);
        Traza.Pieza m = h.parts.get(new BlockPos(0, 0, 1));
        CompoundTag f = Bandas.only("create:funnel", raw);
        f.putInt("FilterAmount", BATCH); f.putBoolean("UpTo", true);
        // La tolva junta lo que va llegando, para que entre por tandas
        int at = from == null ? x : lift(from, null);
        if (from == null) bring(at, 1, 0, s, s.in.get(0), 1); else b.put(at, 1, 0, "minecraft:hopper", "facing", "down");
        x = at + 1;
        int e = x + 1;
        funnel(x, 0, "east", "pushing", f, true);
        // El aire no pasa del primer lugar de banda que toca: ese es donde la pieza espera
        if (root && last()) {
            // Al final de la fila sopla de regreso, debajo del barril de salida
            belts.add(new int[]{x, e});
            if (m != null) medium(m, e + 1, 0, new int[][]{{e + 1, 1}});
            int g = m == null ? e + 1 : e + 2;
            b.put(g, 0, 0, s.machine, "facing", "west");
            b.put(g + 1, 0, 0, "create:gearbox", "axis", "y");
            taps.add(new Tap(new int[]{g + 1}, 'G', -1, s.index));
        } else {
            belts.add(new int[]{x, e, e});      // la caja del giro, al frente, detiene el aire
            if (m != null) medium(m, e, 1, new int[][]{{e + 1, 1}});
            b.put(e, 0, 2, s.machine, "facing", "north");
            b.put(x, 0, 1, "create:shaft", "axis", "z");
            b.put(x, 0, 2, "create:gearbox", "axis", "x");
            b.put(x, 0, 3, "create:gearbox", "axis", "y");
            b.put(e, 0, 3, "create:gearbox", "axis", "y");
        }
        funnel(e, 0, "west", "pulling", Bandas.except("create:funnel", List.of(raw)), true);
        mark(s, e, 3);
        x = e + 1;
        open = -1; top = false; saw = false; side = true; fromSaw = fromMill = false;
    }
    private final List<int[]> wet = new ArrayList<>();
    /** Si la fila va en alto, lo que lleva lumbre o liquido necesita un piso. */
    void floor() { for (int[] w : wet) b.put(w[0], -1, w[1], "create:andesite_casing"); }
    private void medium(Traza.Pieza m, int x, int z, int[][] walls) {
        wet.add(new int[]{x, z});
        b.put(x, 0, z, m.state(), m.icon());
        if (m.state().getBlock() instanceof LiquidBlock) for (int[] w : walls) b.put(w[0], 0, w[1], "minecraft:glass");
    }

    private void mill(Bandas.Step s, Bandas.Net from) {
        int at = from == null ? feed(s, s.in.get(0)) : lift(from, null);
        b.put(at, 1, 0, s.machine);
        up(at, s.index);
        b.put(at, 1, -1, "create:cogwheel", "axis", "y");
        mark(s, at, 3);
        x = at + 1;
        fromSaw = false; top = false; saw = false;
        List<Thing> over = s.node.leftovers();
        if (last() && (root || over.isEmpty())) return;
        funnel(x, 0, "east", "pushing", null, brass(s.out));
        fromMill = over.isEmpty();
        if (over.isEmpty()) { top = true; return; }
        roofs.add(x);
        open = x++;
        sift(s);
    }
    /** Las dos ruedas a los lados de la fila. Muelen igual de rapido muchas piezas que una: entran por tandas. */
    private void wheels(Bandas.Step s, Bandas.Net from) {
        Thing raw = s.in.get(0).thing;
        if (from == null) {
            x++;
            b.put(x, 2, 0, "create:smart_chute", "powered", "false");
            b.data(x, 2, 0, Bandas.only("create:smart_chute", raw));
            bring(x, 3, 0, s, s.in.get(0), 1);
        } else {
            int at = lift(from, null);
            b.put(at, 1, 0, "minecraft:hopper", "facing", "down");
            CompoundTag f = Bandas.only("create:funnel", raw);
            f.putInt("FilterAmount", BATCH); f.putBoolean("UpTo", true);
            funnel(at + 1, 0, "east", "pushing", f, true);
            funnel(at + 2, 0, "west", "pulling", null, true);
            belts.add(new int[]{at + 1, at + 2});
            x = at + 3;
        }
        int at = x;
        for (int z = -1; z <= 1; z += 2) b.put(at, 1, z, Traza.block(s.machine, "axis", "x"), PlanData.stackOf(ResourceLocation.parse(s.machine)));
        // El giro llega a la de enfrente, la cruza, y pasa por atras de la tolva a la otra: asi giran al reves una de otra
        taps.add(new Tap(new int[]{at - 1}, 'U', -1, s.index));
        b.put(at - 1, 1, -1, "create:gearbox", "axis", "z");
        b.put(at + 1, 1, -1, "create:gearbox", "axis", "y");
        b.put(at + 1, 1, 0, "create:shaft", "axis", "z");
        b.put(at + 1, 1, 1, "create:gearbox", "axis", "y");
        b.air.add(new BlockPos(at, 1, 0));
        mark(s, at, 4);
        fromSaw = fromMill = false; top = false; saw = false;
        roofs.add(at); roofs.add(at + 1);
        if (root && last()) { b.put(at, 0, 0, "minecraft:hopper", "facing", "east"); x = at + 1; return; }
        open = at; x = at + 1;
    }
    /** Lo que sale de mas se aparta de la banda. */
    private void sift(Bandas.Step s) {
        drop();
        if (open < 0) { if (top) roofs.add(x); open = x++; }
        while (roofs.contains(x)) x++;
        top = false; saw = false; fromSaw = fromMill = false;
        roofs.add(x);
        funnel(x, 0, "south", "retracted", Bandas.except("create:funnel", List.of(s.node.thing)), true);
        b.put(x, 1, -1, "minecraft:barrel", "facing", "north");
        for (Thing t : s.node.leftovers()) b.barrels.add(new Traza.Barril(new BlockPos(x, 1, -1), t, "extra"));
        x++;
    }

    private void basin(Bandas.Step s, Bandas.Net from) {
        List<Bandas.Net> raw = new ArrayList<>(s.in);
        raw.remove(from);
        // Lo que hace otra fila entra por atras, que por ahi no estorba nada para que caiga; lo que se trae, por el frente
        raw.sort(Comparator.comparing(Fila::made));
        int at = from == null ? feed(s, raw.remove(0)) : lift(from, null);
        Bandas.Net back = raw.isEmpty() || raw.size() == 1 && !made(raw.get(0)) ? null : raw.remove(raw.size() - 1);
        if (back != null) { b.put(at, 1, 1, "minecraft:hopper", "facing", "north"); bring(at, 2, 1, s, back, 1); }
        b.put(at, 1, 0, "create:basin", "facing", "east");
        b.data(at, 1, 0, Bandas.only("create:basin", s.node.lead()));
        if (!s.node.heat.isEmpty() && !s.node.heat.equals("none")) b.put(at, 0, 0, "create:blaze_burner");
        boolean mixer = s.machine.endsWith("mixer"), pair = !raw.isEmpty();
        b.put(at, 3, 0, s.machine, "facing", "north");
        b.air.add(new BlockPos(at, 2, 0)); b.air.add(new BlockPos(at + 1, 1, 0));
        int k = pair ? at - 1 : at;
        up(k, s.index);
        for (int y = 1; y <= 2; y++) b.put(k, y, -1, "create:shaft", "axis", "y");
        if (pair) {
            b.put(at, 1, -1, "minecraft:hopper", "facing", "south");
            // Lo que cae de otra fila, un lugar mas al frente: aqui encima va el giro
            if (made(raw.get(0))) { b.put(at, 1, -2, "minecraft:hopper", "facing", "south"); bring(at, 2, -2, s, raw.get(0), 1); }
            else bring(at, 2, -1, s, raw.get(0), 1);
            if (mixer) b.put(k, 3, -1, "create:cogwheel", "axis", "y"); else b.put(k, 3, -1, "create:gearbox", "axis", "z");
        }
        if (mixer) b.put(at, 3, -1, "create:cogwheel", "axis", "y"); else b.put(at, 3, -1, "create:gearbox", "axis", pair ? "y" : "x");
        mark(s, at, 5);
        x = at + 1;
        top = false; saw = false; fromSaw = fromMill = false;
    }

    /** Sobre una banda y no sobre un deposito: ahi la pieza ya hecha que espera su turno la volveria a trabajar, y un engrane acabaria en engrane grande. */
    private void deployer(Bandas.Step s, Bandas.Net from) {
        start(s, from);
        if (x - open < 1 || roofs.contains(x)) x++;
        x += pad;
        int at = x++;
        roofs.add(at);
        b.air.add(new BlockPos(at, 1, 0));
        b.put(at, 2, 0, s.machine, "facing", "down", "axis_along_first", "true");
        int hold = made(s.in.get(1)) && turn < 2 ? 1 : -1;
        b.put(at, 2, hold, "minecraft:hopper", "facing", hold > 0 ? "north" : "south");
        bring(at, 3, hold, s, s.in.get(1), 1);
        up(at - 1, s.index);
        b.put(at - 1, 1, -1, "create:shaft", "axis", "y");
        b.put(at - 1, 2, -1, "create:gearbox", "axis", "x");
        b.put(at - 1, 2, 0, "create:gearbox", "axis", "y");
        mark(s, at, 5);
        fromSaw = fromMill = false;
    }

    /** Las casillas de una receta vistas desde la fila, [altura][hacia el frente]. */
    private static Thing[][] cells(Bandas.Step s, boolean flip) {
        int w = s.wide, h = s.high;
        Thing[][] in = new Thing[h][w];
        for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) in[h - 1 - r][flip ? w - 1 - c : c] = s.node.cells.length == w * h ? s.node.cells[r * w + c] : s.in.get(0).thing;
        return in;
    }
    /** Si eso puede llegar por la fila: a la casilla de abajo de atras, o a una vacia que lo pase a las suyas. */
    static boolean enters(Bandas.Step s, Bandas.Net n) { return groups(cells(s, false), n.thing) != null || groups(cells(s, true), n.thing) != null; }

    /** Un muro de ensambladores atravesado en la fila: cada material entra por atras a las casillas que se tocan, y la pieza sale por abajo. */
    private boolean crafter(Bandas.Step s, Bandas.Net from) {
        int w = s.wide, h = s.high;
        for (int flip = 0; flip < 2; flip++) {
            Thing[][] in = cells(s, flip > 0 ^ turn % 2 > 0);
            List<List<int[]>> groups = groups(in, from == null ? null : from.thing);
            if (groups == null) continue;
            List<List<int[]>> todo = from == null ? groups : groups.subList(1, groups.size());
            List<Bandas.Net> what = todo.stream().map(g -> s.in.stream().filter(n -> n.thing.equals(what(in, g))).findFirst().orElseThrow()).toList();
            List<Puerta> doors = new ArrayList<>();
            if (!doors(todo, what, w, h, from != null, doors)) continue;
            // Si nada entra por atras, la fila empieza en el muro
            int at = from != null ? lift(from, null) : doors.stream().anyMatch(d -> d.x < 0) ? ++x : x;
            for (int i = 0; i < todo.size(); i++) {
                Puerta d = doors.get(i);
                b.put(at + d.x, 1 + d.y, d.z, "minecraft:hopper", "facing", d.facing);
                bring(at + d.x, 2 + d.y, d.z, s, what.get(i), share(in, todo.get(i)));
            }
            boolean[][] on = new boolean[h][w];
            for (int y = 0; y < h; y++) for (int z = 0; z < w; z++) if (in[y][z] != null) flow(on, y, z);
            for (List<int[]> g : groups) for (int[] q : g) flow(on, q[0], q[1]);
            Map<BlockPos, CompoundTag> data = new LinkedHashMap<>();
            for (int y = 0; y < h; y++) for (int z = 0; z < w; z++) {
                if (!on[y][z]) continue;
                b.put(at, 1 + y, -z, s.machine, "facing", "east", "pointing", y > 0 || z == 0 ? "down" : "left");
                if (in[y][z] == null) { CompoundTag n = new CompoundTag(); n.putString("id", "create:mechanical_crafter"); n.putBoolean("Cover", true); data.put(new BlockPos(at, 1 + y, -z), n); }
            }
            for (List<int[]> g : groups) if (g.size() > 1) for (int[] q : g) {
                int[] head = g.get(0);
                ListTag all = new ListTag();
                if (q == head) for (int[] o : g) all.add(offset(o[0] - q[0], q[1] - o[1])); else all.add(offset(head[0] - q[0], q[1] - head[1]));
                CompoundTag c = new CompoundTag(), n = data.computeIfAbsent(new BlockPos(at, 1 + q[0], -q[1]), k -> new CompoundTag());
                c.putBoolean("Controller", q == head); c.put("Data", all);
                n.putString("id", "create:mechanical_crafter"); n.put("ConnectedInput", c);
            }
            data.forEach((p, n) -> b.data(p.getX(), p.getY(), p.getZ(), n));
            taps.add(new Tap(new int[]{at}, 'C', 0, s.index));
            if (w == 1) b.put(at, 1, -1, "create:cogwheel", "axis", "x");
            mark(s, at, h + 2);
            x = at;
            top = true; saw = false; fromSaw = fromMill = false;
            return true;
        }
        return false;
    }
    /** La pieza baja por su columna y luego corre hacia la fila. */
    private static void flow(boolean[][] on, int y, int z) { for (int q = y; q >= 0; q--) on[q][z] = true; for (int q = z; q >= 0; q--) on[0][q] = true; }
    private static Thing what(Thing[][] in, List<int[]> g) { for (int[] q : g) if (in[q[0]][q[1]] != null) return in[q[0]][q[1]]; return null; }
    /** Que tanto de ese material va a esas casillas. */
    private static double share(Thing[][] in, List<int[]> g) {
        Thing t = what(in, g);
        double all = 0, here = 0;
        for (Thing[] r : in) for (Thing c : r) if (t.equals(c)) all++;
        for (int[] q : g) if (in[q[0]][q[1]] != null) here++;
        return here / all;
    }
    private static CompoundTag offset(int y, int z) { CompoundTag c = new CompoundTag(); c.putInt("X", 0); c.putInt("Y", y); c.putInt("Z", z); return c; }
    /**
     * Las casillas que llevan lo mismo y se tocan, o que se unen por casillas tapadas: esas pasan el material sin quedarselo.
     * first = lo que llega por la fila, que va en el primer grupo; null si no puede llegar.
     */
    private static List<List<int[]>> groups(Thing[][] in, Thing first) {
        int h = in.length, w = in[0].length;
        boolean[][] used = new boolean[h][w];
        List<List<int[]>> l = new ArrayList<>();
        if (first != null) {
            if (in[0][0] != null && !in[0][0].equals(first)) return null;
            l.add(spread(in, used, 0, 0, first));
            if (what(in, l.get(0)) == null) return null;
        }
        for (int y = 0; y < h; y++) for (int z = 0; z < w; z++) if (in[y][z] != null && !used[y][z]) l.add(spread(in, used, y, z, in[y][z]));
        return l;
    }
    private static List<int[]> spread(Thing[][] in, boolean[][] used, int y0, int z0, Thing t) {
        int h = in.length, w = in[0].length;
        List<int[]> g = new ArrayList<>(List.of(new int[]{y0, z0}));
        used[y0][z0] = true;
        while (true) {
            // El camino mas corto por casillas vacias hasta otra que lleve lo mismo
            int[][] from = new int[h * w][];
            boolean[] seen = new boolean[h * w];
            Deque<int[]> next = new ArrayDeque<>(g);
            for (int[] q : g) seen[q[0] * w + q[1]] = true;
            int[] hit = null;
            while (!next.isEmpty() && hit == null) {
                int[] q = next.poll();
                for (int[] d : new int[][]{{-1, 0}, {0, -1}, {1, 0}, {0, 1}}) {
                    int a = q[0] + d[0], c = q[1] + d[1];
                    if (a < 0 || a >= h || c < 0 || c >= w || seen[a * w + c] || used[a][c] || in[a][c] != null && !in[a][c].equals(t)) continue;
                    seen[a * w + c] = true; from[a * w + c] = q;
                    if (in[a][c] != null) { hit = new int[]{a, c}; break; }
                    next.add(new int[]{a, c});
                }
            }
            if (hit == null) return g;
            for (int[] q = hit; q != null; q = from[q[0] * w + q[1]]) if (!used[q[0]][q[1]]) { used[q[0]][q[1]] = true; g.add(q); }
        }
    }
    /** Una tolva que surte a un ensamblador, con su barril encima; contado desde la casilla de abajo de atras. */
    private record Puerta(int x, int y, int z, String facing) {
        boolean hits(Puerta o) { return x == o.x && z == o.z && Math.abs(y - o.y) < 2; }
    }
    /** Por donde entra cada material: por atras del muro, por un lado, por arriba o, si ya no sigue nada, por delante. */
    private boolean doors(List<List<int[]>> l, List<Bandas.Net> what, int w, int h, boolean belt, List<Puerta> at) {
        if (at.size() == l.size()) return true;
        boolean falls = made(what.get(at.size()));
        List<Puerta> can = new ArrayList<>();
        for (int[] q : l.get(at.size())) {
            int y = q[0], z = q[1];
            if (!belt || y > 0 || z > 0) can.add(new Puerta(-1, y, -z, "east"));
            if (z == 0) can.add(new Puerta(0, y, 1, "north"));
            if (z == w - 1 && (w > 1 || y > 0)) can.add(new Puerta(0, y, -w, "south"));
            if (y == h - 1) can.add(new Puerta(0, h, -z, "down"));
            if (root && last() || z > 0) can.add(new Puerta(1, y, -z, "west"));
        }
        // Lo que se trae, a la mano: por atras y abajo. Lo que cae de otra fila, por donde no haya nada encima
        can.sort(Comparator.comparingInt((Puerta d) -> DOORS[turn][d.x == -1 ? 0 : d.x == 0 && d.z == 1 ? 1 : d.x == 0 && d.z == -w ? 2 : d.x == 0 ? 3 : 4]).thenComparingInt(d -> falls ? -d.y : d.y).thenComparingInt(d -> d.z));
        for (Puerta d : can) {
            boolean ok = true;
            for (int i = 0; i < at.size() && ok; i++) { Puerta o = at.get(i); ok = !d.hits(o) && !(d.x == o.x && d.z == o.z && (falls ? o.y > d.y : made(what.get(i)) && d.y > o.y)); }
            if (!ok) continue;
            at.add(d);
            if (doors(l, what, w, h, belt, at)) return true;
            at.remove(at.size() - 1);
        }
        return false;
    }

    /** El barril del resultado. */
    private void end(Bandas.Step s) {
        b.step = s.index;
        if (!root) {
            // Lo que sigue es un tubo hacia la fila que lo usa
            if (s.kind == Bandas.Kind.CRAFTER) { endX = x; endY = 0; }
            else if (s.kind == Bandas.Kind.MILL && open < 0) { endX = x - 1; endY = 0; }
            else { endX = lift(s.out, null); endY = 1; }
            return;
        }
        if (s.kind == Bandas.Kind.CRAFTER) { barrel(x, 0, 0, s.node.thing, Bandas.Uso.END); return; }
        if (s.kind == Bandas.Kind.WHEELS) { barrel(x, 0, 0, s.node.thing, Bandas.Uso.END); return; }
        if (s.kind == Bandas.Kind.MILL) {
            b.put(x - 1, 0, 0, "minecraft:hopper", "facing", "east");
            barrel(x, 0, 0, s.node.thing, Bandas.Uso.END);
            return;
        }
        int at = lift(s.out, null);
        barrel(at, 1, 0, s.node.thing, Bandas.Uso.END);
    }

    // ---------- giro ----------

    /**
     * Algo que toma giro de la linea del frente. kind: G = de frente y hacia un lado fijo, S = una sierra, U = hacia arriba, C = un engrane.
     * way = hacia donde debe girar su caja (0 = da igual); cells = donde puede ir.
     */
    private record Tap(int[] cells, char kind, int way, int step) {}
    private final List<Tap> taps = new ArrayList<>();
    private void up(int x, int step) { taps.add(new Tap(new int[]{x}, 'U', 0, step)); }

    /** Lo que va en un lugar de la linea. way = como gira su caja; add = solo endereza. */
    private record Caja(char kind, int way, boolean add, int step) {}
    /** Lugares de la fila cuyo eje mira al frente: una caja abierta hacia ellos los moveria. */
    private final Set<Integer> faces = new HashSet<>();

    /** Donde debe entrar el giro; null = donde salga mas barato. */
    private Integer want;
    private int entry0;
    /** Pone el eje que se conecta, si la fila va sola. */
    void tip() {
        b.step = -1;
        b.put(entry0, 0, -2, "create:shaft", "axis", "z");
        b.ends.add(new BlockPos(entry0, 0, -2));
    }
    private void tip(int x) { entry0 = x; }
    boolean power(Integer want) {
        this.want = want;
        for (int[] t : belts) {
            int[] can = t.length > 2 ? new int[]{t[2]} : java.util.stream.IntStream.rangeClosed(t[0], t[1]).toArray();
            taps.add(new Tap(can, 'G', 1, -1));
            faces.add(t[0]); faces.add(t[1]);
        }
        for (Tap t : taps) if (t.kind == 'S') faces.add(t.cells[0]);
        for (Tap t : taps) if (t.kind == 'G' && t.way < 0) faces.add(t.cells[0]);
        // Sierras seguidas giran todas igual: se unen con cadena
        List<Integer> saws = new ArrayList<>(taps.stream().filter(t -> t.kind == 'S').map(t -> t.cells[0]).sorted().toList());
        int a = 0, z = -1;
        for (int i = 1; i < saws.size(); i++) if (saws.get(i) == saws.get(i - 1) + 1) {
            if (z >= a && saws.get(i - 1) != z) return false;
            if (z < a) a = saws.get(i - 1);
            z = saws.get(i);
        }
        final int from = a, to = z;
        final boolean linked = z > a;
        List<Tap> rest = new ArrayList<>(taps.stream().filter(t -> !(linked && t.kind == 'S' && t.cells[0] >= from && t.cells[0] <= to)).toList());
        rest.sort(Comparator.comparingInt((Tap t) -> t.cells[0]));
        TreeMap<Integer, Caja> line = new TreeMap<>();
        if (!linked) {
            if (rest.size() == 1 && rest.get(0).kind == 'S' && (want == null || want == rest.get(0).cells[0])) {
                // Una sola sierra: derecho desde la punta
                b.step = rest.get(0).step;
                int x = rest.get(0).cells[0];
                b.put(x, 0, -1, "create:shaft", "axis", "z");
                tip(x);
                belts();
                return true;
            }
            int[] in = solve(rest, Integer.MIN_VALUE, Integer.MAX_VALUE, new int[]{1}, line);
            if (in == null) return false;
            lay(line);
            tip(in[0]);
            belts();
            return true;
        }
        List<Tap> left = rest.stream().filter(t -> t.cells[0] < from).toList(), right = rest.stream().filter(t -> t.cells[0] > to).toList();
        if (!left.isEmpty() && !right.isEmpty() && to - from < 2) return false;
        // La cadena tambien llega hasta la entrada, si de ese lado no hay nada mas
        int c0 = want != null && left.isEmpty() && want < from ? want : from, c1 = want != null && right.isEmpty() && want > to ? want : to;
        for (int x = c0; x <= c1; x++) b.put(x, 0, -1, "create:encased_chain_drive", "axis", "z", "axis_along_first", "true", "part", x == c0 ? "start" : x == c1 ? "end" : "middle");
        if (!right.isEmpty() && !branch(right, to, 1)) return false;
        if (!left.isEmpty() && !branch(left, from, -1)) return false;
        if (want != null) {
            // Del otro lado de la cadena se entra por la linea (ver join)
            if (want < c0 && left.isEmpty() || want > c1 && right.isEmpty() || !left.isEmpty() && want == from || !right.isEmpty() && want == to) return false;
            tip(want);
        } else tip(left.isEmpty() ? from : right.isEmpty() ? to : from + 1);
        belts();
        return true;
    }
    /** De la cadena a la linea: por el frente, y otra vez a su lugar donde se pueda entrar. Con una caja de mas llega girando al reves. */
    private boolean branch(List<Tap> l, int x, int way) {
        TreeMap<Integer, Caja> line = new TreeMap<>();
        Integer keep = want;
        want = null;
        int[] in = solve(l, way > 0 ? x + 1 : Integer.MIN_VALUE, way > 0 ? Integer.MAX_VALUE : x - 1, new int[]{-1, 1}, line);
        want = keep;
        if (in == null) return false;
        int at = in[0];
        boolean flip = in[1] > 0;
        if (flip && Math.abs(at - x) < 2) return false;
        if (want != null && (want - x) * way > 0 && !join(line, want, at, way)) return false;
        b.step = -1;
        b.put(x, 0, -2, "create:gearbox", "axis", "y");
        for (int q = x + way; q != at; q += way) if (flip && q == x + way) b.put(q, 0, -2, "create:gearbox", "axis", "z"); else b.put(q, 0, -2, "create:shaft", "axis", "x");
        b.put(at, 0, -2, "create:gearbox", "axis", "y");
        lay(line);
        return true;
    }
    /** La entrada va en la linea, pasando de donde la cadena se conecta con ella. */
    private boolean join(TreeMap<Integer, Caja> line, int x, int at, int way) {
        if ((x - at) * way <= 0) return false;
        Caja c = line.get(x);
        if (c != null) return c.way > 0 && (c.kind == 'G' || c.kind == 'S' || c.kind == 'E');
        int end = way > 0 ? line.lastKey() : line.firstKey();
        if ((x - end) * way <= 0 || faces.contains(x)) return false;
        Caja near = null;
        for (Caja q : way > 0 ? line.descendingMap().values() : line.values()) if (q.kind != 'C') { near = q; break; }
        if (near != null && near.way > 0) { if (Math.abs(x - end) < 2) return false; line.put(x - way, new Caja('F', -1, true, -1)); }
        line.put(x, new Caja('E', 1, true, -1));
        return true;
    }
    private void lay(TreeMap<Integer, Caja> line) {
        for (int x = line.firstKey(); x <= line.lastKey(); x++) {
            Caja c = line.get(x);
            b.step = c == null ? -1 : c.step;
            if (c != null && c.kind == 'G' && c.way > 0) pulleys.add(x);
            if (c == null) b.put(x, 0, -1, "create:shaft", "axis", "x");
            else switch (c.kind) {
                case 'C' -> b.put(x, 0, -1, "create:cogwheel", "axis", "x");
                case 'U', 'F' -> b.put(x, 0, -1, "create:gearbox", "axis", "z");
                default -> b.put(x, 0, -1, "create:gearbox", "axis", "y");
            }
        }
    }

    private int best;
    private int[] entry;
    /**
     * Cada caja de engranes invierte lo que sigue, asi que se van alternando; donde no coincide, se mete otra en un lugar libre.
     * Devuelve por donde entra el giro y con que sentido {lugar, sentido}; ways = los sentidos con que puede llegar, el mejor primero.
     */
    private int[] solve(List<Tap> l, int lo, int hi, int[] ways, TreeMap<Integer, Caja> out) {
        best = Integer.MAX_VALUE; entry = null; looks = 40_000;
        // Una banda larga se puede mover antes o despues de lo que tiene encima
        List<Tap> late = new ArrayList<>(l);
        late.sort(Comparator.comparingInt((Tap t) -> t.cells[t.cells.length - 1]));
        for (int first = 1; first >= -1; first -= 2) place(l, 0, new TreeMap<>(), Integer.MIN_VALUE, first, lo, hi, ways, out);
        looks = 40_000;
        if (!late.equals(l)) for (int first = 1; first >= -1; first -= 2) place(late, 0, new TreeMap<>(), Integer.MIN_VALUE, first, lo, hi, ways, out);
        return entry;
    }
    private int looks;
    /** next = como debe girar la caja que sigue. gear = donde quedo la ultima caja. */
    private void place(List<Tap> l, int i, TreeMap<Integer, Caja> now, int gear, int next, int lo, int hi, int[] ways, TreeMap<Integer, Caja> out) {
        if (looks-- < 0) return;
        if (i == l.size()) { enter(now, lo, hi, ways, out); return; }
        Tap t = l.get(i);
        for (int x : t.cells) {
            if (now.containsKey(x) || x < lo || x > hi) continue;
            // Los que pueden ir en varios lugares se cruzan con los de en medio: solo se prueba en orden
            if (!now.isEmpty() && x < now.lastKey()) continue;
            if (t.kind == 'C') { now.put(x, new Caja('C', 0, false, t.step)); place(l, i + 1, now, gear, next, lo, hi, ways, out); now.remove(x); continue; }
            if (t.way == 0 || t.way == next) { now.put(x, new Caja(t.kind, next, false, t.step)); place(l, i + 1, now, x, -next, lo, hi, ways, out); now.remove(x); }
            // Con una de mas en medio
            if (gear != Integer.MIN_VALUE && (t.way == 0 || t.way == -next)) for (int q = gear + 1; q < x; q++) {
                if (now.containsKey(q)) continue;
                now.put(q, new Caja('F', next, true, -1));
                now.put(x, new Caja(t.kind, -next, false, t.step));
                place(l, i + 1, now, x, next, lo, hi, ways, out);
                now.remove(x); now.remove(q);
                break;
            }
        }
    }
    private void enter(TreeMap<Integer, Caja> now, int lo, int hi, int[] ways, TreeMap<Integer, Caja> out) {
        int size = (int) now.values().stream().filter(c -> c.kind != 'C').count();
        for (int way : ways) {
            int extra = way == ways[0] ? 0 : 1;
            for (var e : now.entrySet()) {
                Caja c = e.getValue();
                boolean ok = c.way == way && (c.kind == 'G' || c.kind == 'S' || c.kind == 'F' && !faces.contains(e.getKey()));
                if (ok) keep(now, e.getKey(), way, 10 * size + 12 * extra, null, null, 0, out);
            }
            // Una caja solo para entrar, en una orilla
            for (int d = -1; d <= 1; d += 2) {
                int from = d < 0 ? now.firstKey() : now.lastKey();
                Caja near = null;
                for (Caja c : d < 0 ? now.values() : now.descendingMap().values()) if (c.kind != 'C') { near = c; break; }
                for (int k = 1; k <= (want == null ? 3 : 20); k++) {
                    int x = from + d * k;
                    if (x < lo || x > hi || faces.contains(x) || want != null && x != want) continue;
                    if (near == null || near.way != way) keep(now, x, way, 10 * (size + 1) + 12 * extra + 2 * k + (x < 0 || x > this.x ? 15 : 0), new Caja('E', way, true, -1), null, 0, out);
                    // Para que entre con el sentido que toca, otra en medio
                    else if (k > 1 && want != null) keep(now, x, way, 10 * (size + 2) + 12 * extra + 2 * k, new Caja('E', way, true, -1), new Caja('F', -way, true, -1), x - d, out);
                }
            }
        }
    }
    private void keep(TreeMap<Integer, Caja> now, int x, int way, int cost, Caja add, Caja mid, int midX, TreeMap<Integer, Caja> out) {
        if (cost >= best || want != null && x != want) return;
        best = cost;
        entry = new int[]{x, way};
        out.clear(); out.putAll(now);
        Caja c = now.get(x);
        if (mid != null) out.put(midX, mid);
        if (add != null) out.put(x, add); else if (c.kind == 'F') out.put(x, new Caja('E', way, true, -1));
    }

    /** Ya se sabe por donde recibe giro cada banda. */
    private void belts() {
        for (int[] t : belts) {
            b.step = owner(t);
            int n = t[1] - t[0] + 1;
            for (int i = 0; i < n; i++) {
                int x = t[0] + i;
                boolean mid = line(x);
                b.put(x, 0, 0, Traza.block("create:belt", "facing", "east", "slope", "horizontal", "part", i == 0 ? "start" : i == n - 1 ? "end" : mid ? "pulley" : "middle"), PlanData.stackOf(ResourceLocation.parse("create:belt_connector")));
                CompoundTag c = new CompoundTag();
                c.putString("id", "create:belt");
                c.putBoolean("IsController", i == 0);
                c.putInt("Length", n);
                c.putInt("Index", i);
                c.put("Controller", new IntArrayTag(new int[]{t[0], 0, 0}));
                b.data(x, 0, 0, c);
            }
        }
    }
    /** Por donde se mueve cada banda. Junto a otra caja no lleva polea: esa solo pasa de largo. */
    private final Set<Integer> pulleys = new HashSet<>();
    private boolean line(int x) { return pulleys.contains(x); }
    /** De que paso es una banda: del que quedo mas cerca. */
    private int owner(int[] t) {
        int best = 0, far = Integer.MAX_VALUE;
        for (var e : b.marks.entrySet()) { int d = Math.abs(2 * e.getValue().getX() - t[0] - t[1]); if (d < far) { far = d; best = e.getKey(); } }
        return best;
    }
}
