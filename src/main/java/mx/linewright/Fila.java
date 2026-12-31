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
    /** Lugares de mas entre maquinas, cuando pegadas se estorban. */
    private final int pad;
    private Fila(Bandas b, int pad) { this.b = b; this.pad = pad; }

    /** null si la linea no es una cadena, o si lleva algo que aqui no se sabe poner. */
    static Bandas best(java.util.function.Supplier<Bandas> fresh) {
        if (!knows(fresh.get())) return null;
        Bandas best = null;
        for (int pad = 0; pad < 3; pad++) {
            Bandas b = fresh.get();
            Fila f = new Fila(b, pad);
            if (f.build() && b.clash == null) { best = b; break; }
            com.mojang.logging.LogUtils.getLogger().debug("Linewright: row layout {} discarded: {} {}", pad, b.clash == null ? "no way to drive it" : b.clash, b.steps.stream().map(q -> q.kind + (q.kind == Bandas.Kind.CRAFTER ? q.wide + "x" + q.high + "/" + q.in.size() : "")).toList());
        }
        return best;
    }

    private static boolean made(Bandas.Net n) { return n.from >= 0; }
    private static boolean knows(Bandas b) {
        if (b.steps.isEmpty() || !b.farms.isEmpty()) return false;
        for (int i = 0; i < b.steps.size(); i++) {
            Bandas.Step s = b.steps.get(i);
            boolean last = i == b.steps.size() - 1;
            if (s.node.thing.isFluid() || !s.fluids.isEmpty() || s.in.isEmpty() || s.out.want && !last || s.node.loops > 1) return false;
            // Lo que se hace lo usa solo el paso que sigue, y lo que se trae solo uno
            List<Bandas.Net> in = s.in.stream().filter(Fila::made).toList();
            if (in.size() != (i == 0 ? 0 : 1) || i > 0 && in.get(0).from != i - 1) return false;
            for (Bandas.Net n : s.in) if (b.steps.stream().filter(q -> q.in.contains(n)).count() != 1) return false;
            if (s.node.extra() && !last && s.kind != Bandas.Kind.MILL) return false;
            boolean keeps = s.node.children.stream().anyMatch(c -> c.keep);
            switch (s.kind) {
                case SAW, FAN -> { if (keeps) return false; }
                case MILL -> { if (!s.machine.equals("create:millstone")) return false; }
                case DEPOT -> { if (!s.machine.equals("create:mechanical_press")) return false; }
                case BASIN -> { if (s.in.size() > 2) return false; }
                case DEPLOYER -> { if (s.in.size() != 2 || made(s.in.get(1))) return false; }
                case CRAFTER -> { if (s.node.cells.length != s.wide * s.high && s.in.size() > 1) return false; }
                default -> { return false; }
            }
        }
        return true;
    }

    // ---------- lo que se mueve ----------

    /** El siguiente lugar libre; si su parte de arriba ya la ocupa lo que le echa material; donde empezo la banda que sigue abierta (-1 = ninguna); y si junto hay una sierra que se puede vaciar por arriba. */
    private int x, open = -1;
    private boolean top, saw;
    /** Donde quedo lo que ya se saco por un embudo hacia un lado: ahi va lo que lo recibe. */
    private boolean side;
    private final Set<Integer> roofs = new HashSet<>();

    private boolean build() {
        for (Bandas.Step s : b.steps) {
            b.step = s.index;
            Bandas.Net from = s.in.stream().filter(Fila::made).findFirst().orElse(null);
            switch (s.kind) {
                case SAW -> saw(s, from);
                case DEPOT -> press(s, from);
                case FAN -> fan(s, from);
                case MILL -> mill(s, from);
                case BASIN -> basin(s, from);
                case DEPLOYER -> deployer(s, from);
                case CRAFTER -> { if (!crafter(s, from)) return false; }
                default -> { return false; }
            }
        }
        end(b.steps.get(b.steps.size() - 1));
        return power();
    }

    private void mark(Bandas.Step s, int at, int y) { b.marks.put(s.index, new BlockPos(at, y, 0)); }
    private void barrel(int x, int y, int z, Thing t, Bandas.Uso u) {
        b.put(x, y, z, "minecraft:barrel", "facing", "north");
        b.barrels.add(new Traza.Barril(new BlockPos(x, y, z), t, u.name().toLowerCase(Locale.ROOT)));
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
    private int feed(Bandas.Net raw) {
        b.put(x, 1, 0, "minecraft:hopper", "facing", "east");
        barrel(x, 2, 0, raw.thing, Bandas.Uso.RAW);
        return ++x;
    }

    private void saw(Bandas.Step s, Bandas.Net from) {
        boolean first = from == null, over = top;
        if (first) {
            b.put(x, 1, 0, "minecraft:hopper", "facing", "down");
            barrel(x, 2, 0, s.in.get(0).thing, Bandas.Uso.RAW);
        } else {
            boolean side0 = side;
            drop();
            over = side0;
            // Bajo un ensamblador o una cuenca no cabe la sierra: primero una banda
            if (open < 0 && !side0 && !fromSaw && !fromMill) { open = x; if (top) roofs.add(x); x++; }
            if (fromMill) over = true;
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
        up(at, s.index);
        b.put(at, 1, -1, "create:shaft", "axis", "y");
        b.put(at, 2, -1, "create:gearbox", "axis", "x");
        mark(s, at, 4);
        fromSaw = fromMill = false;
    }
    /** Una banda con lo que viene, o con lo que se trae. */
    private void start(Bandas.Step s, Bandas.Net from) {
        if (from == null) {
            barrel(x, 1, 0, s.in.get(0).thing, Bandas.Uso.RAW);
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
        if (from == null) barrel(at, 1, 0, raw, Bandas.Uso.RAW); else b.put(at, 1, 0, "minecraft:hopper", "facing", "down");
        x = at + 1;
        int e = x + 1;
        funnel(x, 0, "east", "pushing", f, true);
        // El aire no pasa del primer lugar de banda que toca: ese es donde la pieza espera
        if (s.index == b.steps.size() - 1) {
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
    private void medium(Traza.Pieza m, int x, int z, int[][] walls) {
        b.put(x, 0, z, m.state(), m.icon());
        if (m.state().getBlock() instanceof LiquidBlock) for (int[] w : walls) b.put(w[0], 0, w[1], "minecraft:glass");
    }

    private void mill(Bandas.Step s, Bandas.Net from) {
        int at = from == null ? feed(s.in.get(0)) : lift(from, null);
        b.put(at, 1, 0, s.machine);
        up(at, s.index);
        b.put(at, 1, -1, "create:cogwheel", "axis", "y");
        mark(s, at, 3);
        x = at + 1;
        fromSaw = false; top = false; saw = false;
        if (s.index == b.steps.size() - 1) return;
        List<Thing> over = s.node.leftovers();
        funnel(x, 0, "east", "pushing", null, brass(s.out));
        fromMill = over.isEmpty();
        if (over.isEmpty()) { top = true; return; }
        // Lo que sale de mas se aparta de la banda
        roofs.add(x); roofs.add(x + 1);
        open = x++;
        funnel(x, 0, "south", "retracted", Bandas.except("create:funnel", List.of(s.node.thing)), true);
        barrel(x, 1, -1, over.get(0), Bandas.Uso.EXTRA);
        for (Thing t : over.subList(1, over.size())) b.barrels.add(new Traza.Barril(new BlockPos(x, 1, -1), t, "extra"));
        x++;
    }

    private void basin(Bandas.Step s, Bandas.Net from) {
        List<Bandas.Net> raw = new ArrayList<>(s.in);
        raw.remove(from);
        int at = from == null ? feed(raw.remove(0)) : lift(from, null);
        b.put(at, 1, 0, "create:basin", "facing", "east");
        b.data(at, 1, 0, Bandas.only("create:basin", s.node.lead()));
        if (!s.node.heat.isEmpty() && !s.node.heat.equals("none")) b.put(at, 0, 0, "create:blaze_burner");
        boolean mixer = s.machine.endsWith("mixer"), pair = !raw.isEmpty();
        b.put(at, 3, 0, s.machine, "facing", "north");
        int k = pair ? at - 1 : at;
        up(k, s.index);
        for (int y = 1; y <= 2; y++) b.put(k, y, -1, "create:shaft", "axis", "y");
        if (pair) {
            b.put(at, 1, -1, "minecraft:hopper", "facing", "south");
            barrel(at, 2, -1, raw.get(0).thing, Bandas.Uso.RAW);
            if (mixer) b.put(k, 3, -1, "create:cogwheel", "axis", "y"); else b.put(k, 3, -1, "create:gearbox", "axis", "z");
        }
        if (mixer) b.put(at, 3, -1, "create:cogwheel", "axis", "y"); else b.put(at, 3, -1, "create:gearbox", "axis", pair ? "y" : "x");
        mark(s, at, 5);
        x = at + 1;
        top = false; saw = false; fromSaw = fromMill = false;
    }

    private void deployer(Bandas.Step s, Bandas.Net from) {
        Thing work = s.in.get(0).thing;
        if (from == null) {
            b.put(x, 0, 0, "minecraft:hopper", "facing", "east");
            barrel(x, 1, 0, work, Bandas.Uso.RAW);
            x++;
        } else {
            drop();
            if (open < 0 && (top || pad > 0)) { if (top) roofs.add(x); open = x++; }
            close();
        }
        int at = x;
        b.put(at, 0, 0, "create:depot");
        b.put(at, 2, 0, s.machine, "facing", "down", "axis_along_first", "true");
        funnel(at, 0, "west", "pulling", Bandas.except("create:funnel", List.of(work)), true);
        b.put(at, 2, -1, "minecraft:hopper", "facing", "south");
        barrel(at, 3, -1, s.in.get(1).thing, Bandas.Uso.RAW);
        up(at - 1, s.index);
        b.put(at - 1, 1, -1, "create:shaft", "axis", "y");
        b.put(at - 1, 2, -1, "create:gearbox", "axis", "x");
        b.put(at - 1, 2, 0, "create:gearbox", "axis", "y");
        mark(s, at, 5);
        x = at + 1;
        top = false; saw = false; side = true; fromSaw = fromMill = false;
    }

    /** Un muro de ensambladores atravesado en la fila: cada material entra por atras a las casillas que se tocan, y la pieza sale por abajo. */
    private boolean crafter(Bandas.Step s, Bandas.Net from) {
        int w = s.wide, h = s.high;
        for (int flip = 0; flip < 2; flip++) {
            // [altura][hacia el frente]
            Thing[][] in = new Thing[h][w];
            for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) in[h - 1 - r][flip == 0 ? c : w - 1 - c] = s.node.cells.length == w * h ? s.node.cells[r * w + c] : s.in.get(0).thing;
            List<List<int[]>> groups = groups(in);
            if (from != null && (in[0][0] == null || !in[0][0].equals(from.thing) || groups.stream().filter(g -> from.thing.equals(in[g.get(0)[0]][g.get(0)[1]])).count() != 1)) continue;
            List<int[]> doors = new ArrayList<>();
            if (from != null) doors.add(new int[]{0, 0});
            List<List<int[]>> todo = groups.stream().filter(g -> from == null || !in[g.get(0)[0]][g.get(0)[1]].equals(from.thing)).toList();
            if (!doors(todo, 0, doors, from != null)) continue;
            int at = from == null ? ++x : lift(from, null);
            for (int i = 0; i < todo.size(); i++) {
                int[] d = doors.get(i + (from == null ? 0 : 1));
                b.put(at - 1, 1 + d[0], -d[1], "minecraft:hopper", "facing", "east");
                barrel(at - 1, 2 + d[0], -d[1], in[d[0]][d[1]], Bandas.Uso.RAW);
            }
            boolean[][] on = new boolean[h][w];
            for (int y = 0; y < h; y++) for (int z = 0; z < w; z++) if (in[y][z] != null) { for (int q = y; q >= 0; q--) on[q][z] = true; for (int q = z; q >= 0; q--) on[0][q] = true; }
            for (int y = 0; y < h; y++) for (int z = 0; z < w; z++) {
                if (!on[y][z]) continue;
                b.put(at, 1 + y, -z, s.machine, "facing", "east", "pointing", y > 0 || z == 0 ? "down" : "left");
                if (in[y][z] == null) { CompoundTag n = new CompoundTag(); n.putString("id", "create:mechanical_crafter"); n.putBoolean("Cover", true); b.data(at, 1 + y, -z, n); }
            }
            for (List<int[]> g : groups) if (g.size() > 1) for (int[] q : g) {
                int[] head = g.get(0);
                ListTag all = new ListTag();
                if (q == head) for (int[] o : g) all.add(offset(o[0] - q[0], q[1] - o[1])); else all.add(offset(head[0] - q[0], q[1] - head[1]));
                CompoundTag c = new CompoundTag(), n = new CompoundTag();
                c.putBoolean("Controller", q == head); c.put("Data", all);
                n.putString("id", "create:mechanical_crafter"); n.put("ConnectedInput", c);
                b.data(at, 1 + q[0], -q[1], n);
            }
            taps.add(new Tap(new int[]{at}, 'C', 0, s.index));
            if (w == 1) b.put(at, 1, -1, "create:cogwheel", "axis", "x");
            mark(s, at, h + 2);
            x = at;
            top = true; saw = false; fromSaw = fromMill = false;
            return true;
        }
        return false;
    }
    private static CompoundTag offset(int y, int z) { CompoundTag c = new CompoundTag(); c.putInt("X", 0); c.putInt("Y", y); c.putInt("Z", z); return c; }
    /** Las casillas que llevan lo mismo y se tocan. */
    private static List<List<int[]>> groups(Thing[][] in) {
        int h = in.length, w = in[0].length;
        boolean[][] seen = new boolean[h][w];
        List<List<int[]>> l = new ArrayList<>();
        for (int y = 0; y < h; y++) for (int z = 0; z < w; z++) {
            if (in[y][z] == null || seen[y][z]) continue;
            List<int[]> g = new ArrayList<>(List.of(new int[]{y, z}));
            seen[y][z] = true;
            for (int i = 0; i < g.size(); i++) for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int a = g.get(i)[0] + d[0], c = g.get(i)[1] + d[1];
                if (a >= 0 && a < h && c >= 0 && c < w && !seen[a][c] && in[y][z].equals(in[a][c])) { seen[a][c] = true; g.add(new int[]{a, c}); }
            }
            l.add(g);
        }
        return l;
    }
    /** Por cual de sus casillas entra cada material: cada entrada lleva su barril encima. */
    private static boolean doors(List<List<int[]>> l, int i, List<int[]> at, boolean belt) {
        if (i == l.size()) return true;
        List<int[]> can = new ArrayList<>(l.get(i));
        can.sort(Comparator.comparingInt((int[] q) -> q[0]).thenComparingInt(q -> -q[1]));
        for (int[] q : can) {
            if (at.stream().anyMatch(o -> o[1] == q[1] && Math.abs(o[0] - q[0]) < 2)) continue;
            at.add(q);
            if (doors(l, i + 1, at, belt)) return true;
            at.remove(at.size() - 1);
        }
        return false;
    }

    /** El barril del resultado. */
    private void end(Bandas.Step s) {
        b.step = s.index;
        if (s.kind == Bandas.Kind.CRAFTER) { barrel(x, 0, 0, s.node.thing, Bandas.Uso.END); return; }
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

    private boolean power() {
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
            if (rest.size() == 1 && rest.get(0).kind == 'S') {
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
        for (int x = from; x <= to; x++) b.put(x, 0, -1, "create:encased_chain_drive", "axis", "z", "axis_along_first", "true", "part", x == from ? "start" : x == to ? "end" : "middle");
        List<Tap> left = rest.stream().filter(t -> t.cells[0] < from).toList(), right = rest.stream().filter(t -> t.cells[0] > to).toList();
        if (!left.isEmpty() && !right.isEmpty() && to - from < 2) return false;
        if (!right.isEmpty() && !branch(right, to, 1)) return false;
        if (!left.isEmpty() && !branch(left, from, -1)) return false;
        tip(left.isEmpty() ? from : right.isEmpty() ? to : from + 1);
        belts();
        return true;
    }
    /** De la cadena a la linea: por el frente, y otra vez a su lugar donde se pueda entrar. Con una caja de mas llega girando al reves. */
    private boolean branch(List<Tap> l, int x, int way) {
        TreeMap<Integer, Caja> line = new TreeMap<>();
        int[] in = solve(l, way > 0 ? x + 1 : Integer.MIN_VALUE, way > 0 ? Integer.MAX_VALUE : x - 1, new int[]{-1, 1}, line);
        if (in == null) return false;
        int at = in[0];
        boolean flip = in[1] > 0;
        if (flip && Math.abs(at - x) < 2) return false;
        b.step = -1;
        b.put(x, 0, -2, "create:gearbox", "axis", "y");
        for (int q = x + way; q != at; q += way) if (flip && q == x + way) b.put(q, 0, -2, "create:gearbox", "axis", "z"); else b.put(q, 0, -2, "create:shaft", "axis", "x");
        b.put(at, 0, -2, "create:gearbox", "axis", "y");
        lay(line);
        return true;
    }
    private void tip(int x) {
        b.step = -1;
        b.put(x, 0, -2, "create:shaft", "axis", "z");
        b.ends.add(new BlockPos(x, 0, -2));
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
        for (int first = 1; first >= -1; first -= 2) place(l, 0, new TreeMap<>(), Integer.MIN_VALUE, first, lo, hi, ways, out);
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
                if (ok) keep(now, e.getKey(), way, 10 * size + 12 * extra, null, out);
            }
            // Una caja solo para entrar, en una orilla
            for (int d = -1; d <= 1; d += 2) {
                int from = d < 0 ? now.firstKey() : now.lastKey();
                Caja near = null;
                for (Caja c : d < 0 ? now.values() : now.descendingMap().values()) if (c.kind != 'C') { near = c; break; }
                for (int k = 1; k <= 3; k++) {
                    int x = from + d * k;
                    if (x < lo || x > hi || faces.contains(x) || near != null && near.way == way) continue;
                    keep(now, x, way, 10 * (size + 1) + 12 * extra + 2 * k + (x < 0 || x > this.x ? 15 : 0), new Caja('E', way, true, -1), out);
                }
            }
        }
    }
    private void keep(TreeMap<Integer, Caja> now, int x, int way, int cost, Caja add, TreeMap<Integer, Caja> out) {
        if (cost >= best) return;
        best = cost;
        entry = new int[]{x, way};
        out.clear(); out.putAll(now);
        Caja c = now.get(x);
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
