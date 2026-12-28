package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/**
 * La version mini: un almacen al centro y una maquina por paso pegada a el. Cada una toma de ahi lo suyo con un embudo con filtro y ahi mismo regresa lo que hizo.
 * En pisos: los primeros pasos arriba; lo que otro piso necesita baja solo. Cada piso mide cinco de alto: 1 a 3 el almacen, 4 prensas y mezcladoras, 0 lo que recogen los barriles.
 *
 * Cada lado del almacen se ve igual girado: a = que tan lejos de el (1 = pegado), y = altura en su piso, s = a lo largo. El giro corre por fuera (a = 2, y = 3) y da la vuelta al almacen.
 */
final class Nucleo {
    private static final int PITCH = 5, WIDE = 3, LONGEST = 9, FLOORS = 12;
    /** Lo que ve el lugar de junto: nada, un embudo que se apaga con redstone, el interruptor que lo apaga, o una rueda que no deja nada cerca. */
    private enum Cara { NADA, EMBUDO, INTERRUPTOR, RUEDA }

    /** Algo que va pegado al almacen: la maquina de un paso (s), el barril de lo que sale de mas, o el de lo que se lleva a un paso a mano. */
    private final class Unidad {
        final Bandas.Step s; final Bandas.Uso use; final Thing thing;
        int wide = 1, floor;
        boolean paused;
        /** Donde toma giro, contado desde su primer lugar, y hacia donde debe girar ahi (0 = da igual). */
        int[][] taps = {};
        Cara first = Cara.NADA, last = Cara.NADA;
        // Donde quedo
        int side, at, way;
        final Map<Integer, Integer> turn = new HashMap<>();
        Muro wall;
        /** Lugares que ocupan los depositos de una mezcla con brazo. */
        int depots;
        Unidad(Bandas.Step s, Bandas.Uso use, Thing t) { this.s = s; this.use = use; thing = t; }
        int slot(int k) { return way > 0 ? at + k : at + wide - 1 - k; }
    }

    /**
     * Ensambladores en un muro paralelo al almacen (a = 3). Cada material sale a su deposito (a = 1) y un brazo lo reparte por los embudos con filtro de atras del muro (a = 2).
     * Con tolvas cada una guardaria cinco pilas antes de entregar; asi solo espera lo de una pieza.
     */
    private static final class Muro {
        /** Lo que lleva cada lugar [desde el primero][altura]; el que solo deja pasar lleva tapa. */
        final Thing[][] in; final boolean[][] on;
        /** Lugar por donde entra el giro, y altura de la salida. */
        int tap, exit = 2;
        final List<Thing> all = new ArrayList<>();
        final List<Integer> many = new ArrayList<>();
        /** Los que llevan lo mismo y se tocan se surten juntos. */
        final List<List<int[]>> groups = new ArrayList<>();
        /** Donde va cada deposito {lugar, altura}. */
        final List<int[]> depots = new ArrayList<>();
        Muro(int w) { in = new Thing[w][3]; on = new boolean[w][3]; }
        Cara edge(int k) { return depots.stream().anyMatch(d -> d[0] == k) ? Cara.EMBUDO : Cara.NADA; }
    }
    private static Muro wall(Bandas.Step s, boolean paused) {
        int w = s.wide, h = s.high;
        Muro m = new Muro(w);
        for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) {
            Thing t = s.node.cells[r * w + c];
            if (t == null) continue;
            m.in[c][2 - r] = t;
            for (int q = c; q < w; q++) m.on[q][2 - r] = true;
            for (int y = 2 - r; y <= m.exit; y++) m.on[w - 1][y] = true;
            int i = m.all.indexOf(t);
            if (i < 0) { m.all.add(t); m.many.add(1); } else m.many.set(i, m.many.get(i) + 1);
        }
        for (int k = 0; k < w; k++) if (m.on[k][2]) m.tap = k;
        boolean[][] seen = new boolean[w][3];
        for (int y = 2; y >= 0; y--) for (int k = 0; k < w; k++) {
            if (m.in[k][y] == null || seen[k][y]) continue;
            List<int[]> g = new ArrayList<>(List.of(new int[]{k, y}));
            seen[k][y] = true;
            for (int i = 0; i < g.size(); i++) for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = g.get(i)[0] + d[0], v = g.get(i)[1] + d[1];
                if (x >= 0 && x < w && v >= 0 && v < 3 && !seen[x][v] && m.in[k][y].equals(m.in[x][v])) { seen[x][v] = true; g.add(new int[]{x, v}); }
            }
            m.groups.add(g);
        }
        // En el lugar del brazo va el interruptor y lo que regresa al almacen
        for (int k = 0; k < w + 2; k++) for (int y = 0; y <= 2; y += 2) if (m.depots.size() < m.all.size() && !(paused && k == w)) m.depots.add(new int[]{k, y});
        return m.depots.size() < m.all.size() ? null : m;
    }
    private void wall(Unidad u, Bandas.Uso use) {
        Muro m = u.wall;
        int f = u.side, w = m.in.length, z = u.slot(w);
        String go = u.way > 0 ? "right" : "left";
        BlockPos arm = at(f, 2, 1, z);
        ListTag points = new ListTag();
        for (int i = 0; i < m.all.size(); i++) points.add(depot(f, u, m.depots.get(i), m.all.get(i), m.many.get(i), true, arm));
        CompoundTag[][] nbt = new CompoundTag[w][3];
        for (List<int[]> g : m.groups) {
            int[] c = g.get(0);
            set(f, 2, c[1], u.slot(c[0]), "create:brass_funnel", "facing", "west", "extracting", "false");
            nbt(f, 2, c[1], u.slot(c[0]), Bandas.only("create:funnel", m.in[c[0]][c[1]]));
            points.add(point("create:funnel", "DEPOSIT", at(f, 2, c[1], u.slot(c[0])).subtract(arm)));
            BlockPos head = at(f, 3, c[1], u.slot(c[0]));
            if (g.size() > 1) for (int[] q : g) {
                BlockPos me = at(f, 3, q[1], u.slot(q[0]));
                ListTag all = new ListTag();
                if (me.equals(head)) for (int[] o : g) all.add(offset(at(f, 3, o[1], u.slot(o[0])).subtract(me))); else all.add(offset(head.subtract(me)));
                CompoundTag in = new CompoundTag(), n = new CompoundTag();
                in.putBoolean("Controller", me.equals(head)); in.put("Data", all);
                n.putString("id", "create:mechanical_crafter"); n.put("ConnectedInput", in);
                nbt[q[0]][q[1]] = n;
            }
        }
        for (int k = 0; k < w; k++) for (int y = 0; y < 3; y++) {
            if (!m.on[k][y]) continue;
            set(f, 3, y, u.slot(k), u.s.machine, "facing", "west", "pointing", k < w - 1 || y == m.exit ? go : "up");
            CompoundTag n = nbt[k][y];
            if (m.in[k][y] == null) { n = new CompoundTag(); n.putString("id", "create:mechanical_crafter"); n.putBoolean("Cover", true); }
            if (n != null) nbt(f, 3, y, u.slot(k), n);
        }
        arm(f, z, points);
        if (use != null) barrel(f, 3, m.exit, z, List.of(u.thing), use);
        else {
            for (int a = 1; a <= 3; a++) set(f, a, m.exit, z, "minecraft:hopper", "facing", "west");
            // Con bastante en el almacen se para el brazo
            pause(f, 1, z, u.s);
        }
    }
    /** Un deposito con lo que el brazo se lleva de un viaje, y como lo ve el. */
    private CompoundTag depot(int f, Unidad u, int[] d, Thing t, int many, boolean upTo, BlockPos arm) {
        int z = u.slot(d[0]);
        set(f, 1, d[1], z, "create:depot");
        set(f, 1, d[1] + 1, z, "create:brass_belt_funnel", "facing", "east", "shape", "pushing");
        CompoundTag c = Bandas.only("create:funnel", t);
        c.putInt("FilterAmount", Math.clamp(many, 1, 64)); c.putBoolean("UpTo", upTo);
        nbt(f, 1, d[1] + 1, z, c);
        return point("create:depot", "TAKE", at(f, 1, d[1], z).subtract(arm));
    }
    private void arm(int f, int z, ListTag points) {
        set(f, 2, 1, z, "create:mechanical_arm", "ceiling", "false");
        CompoundTag c = new CompoundTag();
        c.putString("id", "create:mechanical_arm"); c.put("InteractionPoints", points);
        nbt(f, 2, 1, z, c);
    }
    private void basin(Unidad u, int z, int z1, Bandas.Uso use) {
        Bandas.Step s = u.s;
        int f = u.side;
        set(f, 1, 2, z, "create:basin", "facing", ahead(u.way).getName());
        nbt(f, 1, 2, z, Bandas.only("create:basin", s.node.lead()));
        set(f, 1, 4, z, s.machine, "facing", "east");
        if (!s.node.heat.isEmpty() && !s.node.heat.equals("none")) set(f, 1, 1, z, "create:blaze_burner");
        if (use != null) { chute(f, 1, 1, z1); barrel(f, 1, 0, z1, List.of(s.node.thing), use); }
        else { set(f, 1, 1, z1, "create:depot"); give(f, 2, z1); }
    }
    /** Un recipiente con tres cosas o mas: un brazo se las lleva. */
    private void mix(Unidad u, Bandas.Uso use) {
        Bandas.Step s = u.s;
        int f = u.side, z = u.slot(u.depots), z1 = u.slot(u.depots + 1);
        BlockPos arm = at(f, 2, 1, u.slot(0));
        ListTag points = new ListTag();
        for (int i = 0; i < s.in.size(); i++) {
            Thing t = s.in.get(i).thing;
            long n = 1;
            for (int k = 0; k < s.node.children.size(); k++) if (s.node.children.get(k).thing.equals(t) && k < s.node.amounts.size()) n = (s.node.amounts.get(k) + Math.max(1, s.node.crafts) - 1) / Math.max(1, s.node.crafts);
            points.add(depot(f, u, new int[]{i / 2, i % 2 * 2}, t, (int) Math.min(64, n), false, arm));
        }
        points.add(point("create:basin", "DEPOSIT", at(f, 1, 2, z).subtract(arm)));
        arm(f, u.slot(0), points);
        // Uno de cada uno, en orden: si uno falta no junta de los demas, que otras maquinas pueden estar esperando
        b.data().get(at(f, 2, 1, u.slot(0))).putInt("ScrollValue", 1);
        if (u.paused) pause(f, 3, u.slot(u.depots - 1), s);
        basin(u, z, z1, use);
    }
    /** Una banda pegada al almacen que pasa bajo todas las maquinas. Lo que sale a medias regresa al almacen y vuelve a entrar, hasta completar las vueltas. */
    private void sequence(Unidad u) {
        Bandas.Step s = u.s;
        List<Solver.Node.Paso> l = s.node.passes;
        int f = u.side, a = u.paused ? 3 : 2, last = u.wide - 1;
        // La sierra parte la banda: lo que corta sigue en la de adelante
        int[] spots = spots(s, a);
        Set<Integer> saws = new TreeSet<>();
        for (int i = 0; i < spots.length; i++) if (cuts(l.get(i))) saws.add(spots[i]);
        for (int k = 1, start = 1; k <= last; k++) {
            if (saws.contains(k)) { set(f, 1, 2, u.slot(k), "create:mechanical_saw", "facing", "up", "axis_along_first", "true"); start = k + 1; continue; }
            int stop = start;
            while (stop < last && !saws.contains(stop + 1)) stop++;
            BlockPos head = at(f, 1, 2, u.slot(start));
            CompoundTag c = new CompoundTag();
            c.putString("id", "create:belt");
            c.putBoolean("IsController", k == start);
            c.putInt("Length", stop - start + 1);
            c.putInt("Index", k - start);
            c.put("Controller", new IntArrayTag(new int[]{head.getX(), head.getY(), head.getZ()}));
            set(f, 1, 2, u.slot(k), Traza.block("create:belt", "facing", ahead(u.way).getName(), "slope", "horizontal", "part", k == start ? "start" : k == stop ? "end" : "middle"), PlanData.stackOf(ResourceLocation.parse("create:belt_connector")), c);
        }
        // Con varias a medias ya no entra otra: si no, se juntan mas de las que alcanza a terminar
        set(f, 1, 3, u.slot(0), "create:stockpile_switch", "facing", "west", "target", "wall");
        nbt(f, 1, 3, u.slot(0), gauge(s.node.partial, 4));
        take(f, 3, u.slot(1), List.of(Bandas.first(s)), true);
        if (u.paused) pause(f, 3, u.slot(2), s);
        take(f, 3, u.slot(a), List.of(s.node.partial), true);
        give(f, 3, u.slot(last));
        List<Thing> hold = l.stream().filter(p -> p.with() != null && !p.with().isFluid()).map(Solver.Node.Paso::with).distinct().toList();
        int turn = armed(u);
        BlockPos arm = at(f, 2, 1, u.slot(turn + 1));
        ListTag points = new ListTag();
        for (int i = 0; i < hold.size(); i++) points.add(depot(f, u, new int[]{i + 1, 0}, hold.get(i), 16, true, arm));
        for (int i = 0; i < l.size(); i++) {
            int z = u.slot(spots[i]);
            switch (l.get(i).stage().getPath()) {
                case "deploying" -> {
                    set(f, 1, 4, z, "create:deployer", "facing", "down", "axis_along_first", "true");
                    CompoundTag c = Bandas.only("create:deployer", l.get(i).with());
                    // Sin esto se lee como si golpeara
                    c.putString("Mode", "USE");
                    nbt(f, 1, 4, z, c);
                    points.add(point("create:deployer", "DEPOSIT", at(f, 1, 4, z).subtract(arm)));
                }
                case "filling" -> set(f, 1, 4, z, "create:spout");
                case "cutting" -> {}
                default -> set(f, 1, 4, z, "create:mechanical_press", "facing", "east");
            }
        }
        if (!hold.isEmpty()) arm(f, u.slot(turn + 1), points);
    }
    static boolean cuts(Solver.Node.Paso p) { return p.stage().getPath().equals("cutting"); }
    /** Donde va cada maquina de una secuencia: despues de una sierra se deja un lugar para que arranque la otra banda. */
    private static int[] spots(Bandas.Step s, int a) {
        int[] r = new int[s.node.passes.size()];
        for (int i = 0, p = a + 1; i < r.length; i++, p++) { r[i] = p; if (cuts(s.node.passes.get(i))) p++; }
        return r;
    }
    /** En que lugar de una secuencia baja el giro para el brazo: bajo la ultima maquina que lo lleva. */
    private static int armed(Unidad u) { return u.taps[u.taps.length - 1][0]; }
    static CompoundTag point(String type, String mode, BlockPos p) {
        CompoundTag c = new CompoundTag();
        c.putString("Type", type); c.putString("Mode", mode); c.put("Pos", new IntArrayTag(new int[]{p.getX(), p.getY(), p.getZ()}));
        return c;
    }

    /** Todo lo que se trae entra por una fila de barriles al frente; una banda lo junta y un tiro de aire lo sube al almacen. */
    private boolean front = true;
    private static final int LINE = 17;
    private final Bandas b;
    private final int L;
    private final List<Bandas.Step> steps;
    /** Cada piso, de arriba hacia abajo. */
    private final List<List<Unidad>> floors = new ArrayList<>();
    private int top, rpm;
    /** El barril que llena cada granja. */
    private final Map<Solver.Node, BlockPos> farms = new LinkedHashMap<>();

    private Nucleo(Bandas b, int length) { this.b = b; this.L = length; steps = b.steps.stream().filter(s -> s.kind != Bandas.Kind.HAND).toList(); }

    /** Lo que no se sabe pegar al almacen. */
    static boolean knows(Bandas b) {
        int n = 0;
        for (Bandas.Step s : b.steps) {
            if (s.node.thing.isFluid() && s.kind != Bandas.Kind.HAND) return false;
            if (s.kind == Bandas.Kind.HAND) continue;
            n++;
            if (s.kind == Bandas.Kind.CRAFTER && !s.mixed && s.high > 2 || s.in.isEmpty()) return false;
        }
        return n > 0;
    }

    /** El arreglo que menos terreno ocupa de los que caben; null si ninguno se pudo. */
    static Bandas best(java.util.function.Supplier<Bandas> fresh, Espacio e, int rpm) {
        Bandas best = best(fresh, e, rpm, true);
        if (best != null && best.fits) return best;
        // Sin la fila del frente ocupa menos
        Bandas small = best(fresh, e, rpm, false);
        return best == null || small != null && small.fits ? small : best;
    }
    private static Bandas best(java.util.function.Supplier<Bandas> fresh, Espacio e, int rpm, boolean front) {
        Bandas best = null;
        double cost = 0;
        for (int l = 1; l <= LONGEST; l++) {
            Bandas b = fresh.get();
            Nucleo n = new Nucleo(b, l);
            n.front = front;
            n.rpm = rpm;
            if (!n.plan()) { com.mojang.logging.LogUtils.getLogger().debug("Linewright: hub layout {} does not fit", l); continue; }
            n.build();
            if (b.clash != null) { com.mojang.logging.LogUtils.getLogger().debug("Linewright: hub layout {} discarded: {}", l, b.clash); continue; }
            BlockPos z = b.size();
            boolean ok = (e.wide() == 0 || z.getX() <= e.wide()) && (e.deep() == 0 || z.getZ() <= e.deep()) && (e.high() == 0 || z.getY() <= e.high());
            double c = z.getX() * z.getZ() * (30.0 + z.getY());
            if (best == null || ok && !best.fits || ok == best.fits && c < cost) { best = b; b.fits = ok; cost = c; }
        }
        return best;
    }

    // ---------- que va en cada piso ----------

    private boolean plan() {
        List<Unidad> now = new ArrayList<>();
        int from = 0;
        while (from < steps.size()) {
            List<Unidad> fit = null;
            int to = from;
            while (to < steps.size()) {
                List<Unidad> l = units(from, to + 1);
                if (l == null || !pack(l)) break;
                fit = l; to++;
            }
            if (fit == null || floors.size() >= FLOORS) {
                com.mojang.logging.LogUtils.getLogger().debug("Linewright: hub {} long stops at floor {} step {} of {}: {} {}", L, floors.size(), from, steps.size(), steps.get(from).kind, steps.get(from).node.thing.id());
                return false;
            }
            pack(fit);
            for (Unidad u : fit) u.floor = floors.size();
            low.clear();
            for (Unidad u : fit) if (u.s != null && u.use == null && u.s.kind == Bandas.Kind.DEPLOYER) for (int[] t : u.taps) low.add(ground(u.side, u.slot(t[0])));
            floors.add(fit);
            from = to;
        }
        top = floors.size() - 1;
        return true;
    }

    /** Donde el giro del piso anterior llega hasta su suelo: debajo no puede subir otro, porque se tocarian girando al reves. */
    private final Set<BlockPos> low = new HashSet<>();
    private BlockPos ground(int side, int s) { return at(side, 2, 0, s).atY(0); }

    /** Lo que se trae y solo usa una maquina que lo puede recibir de un barril encima: no pasa por el almacen. */
    private boolean near(Bandas.Step s, Bandas.Net n) {
        if (front || !raw(n) || b.farmed(n.thing) || steps.stream().filter(q -> q.in.contains(n)).count() != 1) return false;
        return s.kind == Bandas.Kind.SAW || s.kind == Bandas.Kind.MILL || pair(s) && feeds(s).get(1) == n;
    }
    /** No lo hace ninguna maquina de la linea: se trae, o sale de un paso a mano. */
    private boolean raw(Bandas.Net n) { return steps.stream().noneMatch(q -> q.out == n); }
    /** Los dos materiales de una cuenca: el que se trae va al final, que es el que puede tener su propio barril. */
    private List<Bandas.Net> feeds(Bandas.Step s) { return s.in.stream().sorted(Comparator.comparing((Bandas.Net n) -> raw(n) && steps.stream().filter(q -> q.in.contains(n)).count() == 1)).toList(); }

    /** El barril en que cae lo que hace un paso; null = regresa al almacen. */
    private Bandas.Uso use(Bandas.Step s) {
        if (s.out.taps.isEmpty() && b.steps.stream().noneMatch(q -> q.index > s.index && q.in.contains(s.out))) return Bandas.Uso.END;
        return steps.stream().noneMatch(q -> q.index > s.index && q.in.contains(s.out)) ? s.out.want ? Bandas.Uso.END : Bandas.Uso.HAND : null;
    }

    private List<Unidad> units(int from, int to) {
        List<Unidad> l = new ArrayList<>();
        List<Bandas.Step> mine = steps.subList(from, to);
        for (Bandas.Step s : mine) if (s.kind == Bandas.Kind.SEQUENCE && use(s) != null) l.add(new Unidad(s, use(s), s.node.thing));
        for (Bandas.Step s : mine) { Unidad u = machine(s); if (s.mixed && s.kind == Bandas.Kind.CRAFTER && u.wall == null) return null; l.add(u); for (int i = 1; i < b.copies(s); i++) l.add(machine(s)); }
        // La materia prima que ademas es un producto
        if (from == 0) for (Solver.Node n : b.farms) if (n.want > 0) l.add(new Unidad(null, Bandas.Uso.END, n.thing));
        // Si todo lo que sale de mas lo usa otro paso, no hace falta barril
        List<Thing> over = over(mine);
        if (!over.isEmpty()) l.add(new Unidad(null, Bandas.Uso.EXTRA, over.get(0)));
        // Lo que ademas se lleva a un paso a mano
        for (Bandas.Step s : mine) if (use(s) == null && b.steps.stream().anyMatch(q -> q.kind == Bandas.Kind.HAND && q.index > s.index && q.in.contains(s.out))) l.add(new Unidad(s, Bandas.Uso.HAND, s.node.thing));
        for (Bandas.Step s : mine) if (use(s) == null && s.out.want) l.add(new Unidad(s, Bandas.Uso.END, s.node.thing));
        return l;
    }
    /** Una cuenca con dos materiales: cada uno entra por su lado, para que uno que sobra no le tape el paso al otro. */
    private static boolean pair(Bandas.Step s) { return s.kind == Bandas.Kind.BASIN && !s.mixed && s.in.size() > 1; }
    private Unidad machine(Bandas.Step s) {
        Unidad u = new Unidad(s, null, s.node.thing);
        boolean wet = !s.fluids.isEmpty();
        // Todo lo que regresa al almacen lleva tope: si no, lo que sobra de una cosa lo llena y ya no cabe lo demas
        u.paused = use(s) == null;
        u.first = Cara.EMBUDO;
        if (s.mixed && s.kind == Bandas.Kind.BASIN) {
            // Depositos, recipiente y salida; si lleva interruptor, va en el ultimo lugar de los depositos
            u.depots = Math.max(2, (s.in.size() + (u.paused ? 2 : 1)) / 2);
            u.wide = u.depots + 2;
            u.taps = wet ? new int[][]{{1, 0}, {u.depots, 0}, {u.depots + 1, 0}} : new int[][]{{1, 0}, {u.depots, 0}};
            u.last = Cara.EMBUDO;
            return u;
        } else if (s.mixed) {
            u.wall = wall(s, u.paused);
            u.wide = s.wide + 2;
            if (u.wall != null) { u.taps = new int[][]{{u.wall.tap, 0}, {s.wide + 1, 0}}; u.last = u.wall.edge(u.wide - 1); }
            return u;
        } else switch (s.kind) {
            case MILL, CRAFTER -> {
                u.wide = u.paused ? 2 : 1;
                u.taps = s.kind == Bandas.Kind.MILL ? new int[][]{{0, 0}} : new int[][]{{0, 0, 1}};
            }
            case SAW -> { u.wide = 2; u.taps = new int[][]{{0, 2}}; }
            case FAN -> { u.wide = 2; u.taps = new int[][]{{0, 1}}; }
            case BASIN -> { u.wide = pair(s) ? 3 : 2; u.taps = wet ? new int[][]{{0, 0}, {1, 0}} : new int[][]{{pair(s) ? 1 : 0, 0}}; }
            case DEPOT -> { u.wide = 2; u.taps = wet ? new int[][]{{1, 0}} : new int[][]{{0, Addon.slicer(s) ? 1 : 0}}; }
            case DEPLOYER -> { u.wide = 3; u.taps = s.in.size() > 1 ? new int[][]{{0, 0}, {1, 2}, {2, 0}} : new int[][]{{0, 0}, {2, 0}}; u.first = Cara.NADA; u.last = s.in.size() > 1 ? Cara.EMBUDO : Cara.NADA; }
            case SEQUENCE -> {
                // Interruptor, lo que empieza, interruptor si regresa, lo que va a medias, las maquinas, y la vuelta al almacen
                int n = s.node.passes.size(), a = u.paused ? 3 : 2;
                u.wide = a + n + 2;
                List<int[]> l = new ArrayList<>(List.of(new int[]{1, 4}));
                if (wet) l.add(new int[]{a, 0});
                int p = a + 1;
                for (Solver.Node.Paso x : s.node.passes) {
                    if (cuts(x)) { l.add(new int[]{p++, 2}); l.add(new int[]{p, 4}); }
                    else if (!x.stage().getPath().equals("filling")) l.add(new int[]{p, 0});
                    p++;
                }
                u.wide = p + 1;
                u.taps = l.toArray(int[][]::new);
                u.first = Cara.INTERRUPTOR; u.last = Cara.EMBUDO;
                return u;
            }
            case WHEELS -> { u.wide = 3; u.taps = new int[][]{{0, 3}, {2, 0}}; u.first = u.last = Cara.RUEDA; }
            default -> {}
        }
        if (u.first == Cara.EMBUDO) u.last = u.paused ? Cara.INTERRUPTOR : u.wide == 1 ? Cara.EMBUDO : Cara.NADA;
        return u;
    }

    private int length(int side) { return side % 2 == 0 ? L : WIDE; }

    /** Reparte las unidades en los cuatro lados: las anchas primero, y cada una donde sobre menos. */
    private boolean pack(List<Unidad> units) {
        List<Unidad> l = new ArrayList<>(units);
        l.sort(Comparator.comparingInt((Unidad u) -> -u.wide));
        List<List<Unidad>> sides = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        return pack(l, 0, sides, new int[]{800});
    }
    private boolean pack(List<Unidad> l, int i, List<List<Unidad>> sides, int[] tries) {
        if (i == l.size()) {
            for (int s = 0; s < 4; s++) if (!line(sides.get(s), s)) return false;
            return true;
        }
        if (tries[0]-- < 0) return false;
        for (int s = 0; s < 4; s++) {
            List<Unidad> q = sides.get(s);
            if (q.stream().mapToInt(u -> u.wide).sum() + l.get(i).wide > length(s)) continue;
            // Un lado vacio igual a otro ya probado da lo mismo
            final int now = s;
            if (q.isEmpty() && java.util.stream.IntStream.range(0, s).anyMatch(o -> sides.get(o).isEmpty() && length(o) == length(now))) continue;
            q.add(l.get(i));
            if (line(q, s) && pack(l, i + 1, sides, tries)) return true;
            q.remove(q.size() - 1);
        }
        return false;
    }

    /** Pone en fila las de un lado: en que orden, hacia donde mira cada una y donde invertir el giro. El giro se cuenta desde que entra al lado. */
    private boolean line(List<Unidad> l, int side) { return line(new ArrayList<>(l), side, 0, Cara.NADA, -2, 1); }
    private boolean line(List<Unidad> left, int side, int from, Cara before, int busy, int turn) {
        if (left.isEmpty()) return true;
        int need = left.stream().mapToInt(u -> u.wide).sum();
        for (int at = from; at + need <= length(side); at++) for (int i = 0; i < left.size(); i++) for (int way = 1; way >= -1; way -= 2) {
            Unidad u = left.get(i);
            Cara near = way > 0 ? u.first : u.last, far = way > 0 ? u.last : u.first;
            if (at == from && at > 0 && (near == Cara.RUEDA || before == Cara.RUEDA || near == Cara.EMBUDO && before == Cara.INTERRUPTOR || near == Cara.INTERRUPTOR && before == Cara.EMBUDO)) continue;
            Unidad old = new Unidad(null, null, null);
            old.at = u.at; old.way = u.way; old.side = u.side; old.turn.putAll(u.turn);
            u.at = at; u.way = way; u.side = side; u.turn.clear();
            int last = busy, now = turn;
            boolean ok = true;
            for (int k = 0; k < u.taps.length && ok; k++) {
                int[] t = u.taps[way > 0 ? k : u.taps.length - 1 - k];
                // Cada caja de engranes invierte el giro de lo que sigue: 1 = hacia adelante, 2 = hacia donde mira, 3 = la primera al reves
                int s = u.slot(t[0]), want = switch (t[1]) { case 1 -> 1; case 2 -> way; case 4 -> -way; default -> 0; };
                if (u.first == Cara.RUEDA) want = k == 0 ? -1 : 1;
                boolean free = s - 1 > last;
                if (u.s != null && (u.s.kind == Bandas.Kind.DEPOT || u.s.kind == Bandas.Kind.BASIN || u.s.kind == Bandas.Kind.SEQUENCE) && low.contains(ground(side, s))) ok = false;
                if (want != 0 && now != want) { if (!free) ok = false; else { u.turn.put(s - 1, 0); now = -now; } }
                u.turn.put(s, now);
                if (t.length == 2) now = -now;
                last = s;
            }
            if (ok) {
                left.remove(i);
                if (line(left, side, at + u.wide, far, last, now)) { left.add(i, u); return true; }
                left.add(i, u);
            }
            u.at = old.at; u.way = old.way; u.side = old.side; u.turn.clear(); u.turn.putAll(old.turn);
        }
        return false;
    }

    // ---------- armado ----------

    private int floor;
    private static final Rotation[] TURNS = {Rotation.NONE, Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_180, Rotation.COUNTERCLOCKWISE_90};
    private BlockPos at(int side, int a, int y, int s) {
        int h = (top - floor) * PITCH + y;
        return switch (side) { case 0 -> new BlockPos(2 + a, h, s); case 1 -> new BlockPos(2 - s, h, L - 1 + a); case 2 -> new BlockPos(-a, h, L - 1 - s); default -> new BlockPos(s, h, -a); };
    }
    /** Hacia donde queda, ya girado: el almacen al oeste, afuera al este, adelante al sur. */
    private static String way(int side, Direction d) { return TURNS[side].rotate(d).getName(); }
    private static final Direction IN = Direction.WEST, OUT = Direction.EAST;
    private static Direction ahead(int way) { return way > 0 ? Direction.SOUTH : Direction.NORTH; }

    /** Pone una pieza vista desde el primer lado y la gira al que toca. */
    private void set(int side, int a, int y, int s, BlockState st, ItemStack icon, CompoundTag nbt) {
        BlockPos p = at(side, a, y, s);
        b.put(p.getX(), p.getY(), p.getZ(), st.rotate(TURNS[side]), icon);
        if (nbt != null) b.data(p.getX(), p.getY(), p.getZ(), nbt);
    }
    private void set(int side, int a, int y, int s, String id, String... props) {
        boolean flat = id.equals("create:shaft") || id.equals("create:cogwheel");
        set(side, a, y, s, Traza.block(id, props), flat ? PlanData.stackOf(ResourceLocation.parse(id)) : ItemStack.EMPTY, null);
    }
    private void nbt(int side, int a, int y, int s, CompoundTag t) { BlockPos p = at(side, a, y, s); b.data(p.getX(), p.getY(), p.getZ(), t); }
    private void shaft(int side, int a, int y, int s, String axis) { set(side, a, y, s, "create:shaft", "axis", axis); }
    private void cog(int side, int a, int y, int s, String axis) { set(side, a, y, s, "create:cogwheel", "axis", axis); }
    private void gearbox(int side, int a, int y, int s, String axis) { set(side, a, y, s, "create:gearbox", "axis", axis); }
    private void barrel(int side, int a, int y, int s, Collection<Thing> l, Bandas.Uso u) {
        BlockPos p = at(side, a, y, s);
        set(side, a, y, s, "minecraft:barrel", "facing", "east");
        for (Thing t : l) b.barrels.add(new Traza.Barril(p, t, u.name().toLowerCase(Locale.ROOT)));
    }

    /** Embudo que saca del almacen solo lo que lleva el filtro. */
    private void take(int side, int y, int s, List<Thing> l) { take(side, y, s, l, false); }
    private void take(int side, int y, int s, List<Thing> l, boolean one) {
        set(side, 1, y, s, "create:brass_belt_funnel", "facing", "east", "shape", "pushing");
        CompoundTag c = filter("create:funnel", l);
        // De una en una: la sierra solo acepta una pieza, y si el embudo ofrece un monton no entra ninguna
        if (one) { c.putInt("FilterAmount", 1); c.putBoolean("UpTo", true); }
        nbt(side, 1, y, s, c);
    }
    /** Lo mismo para lo que no admite un embudo encima: lo suelta y cae adentro. */
    private void drop(int side, int y, int s, Thing t) {
        set(side, 1, y, s, "create:brass_funnel", "facing", "east", "extracting", "true");
        nbt(side, 1, y, s, Bandas.only("create:funnel", t));
    }
    private static CompoundTag filter(String id, List<Thing> l) { return l.size() == 1 ? Bandas.only(id, l.get(0)) : Bandas.list(id, l, false); }
    /** Embudo que mete al almacen lo que haya en el deposito de abajo. */
    private void give(int side, int y, int s) { set(side, 1, y, s, "create:andesite_belt_funnel", "facing", "east", "shape", "pulling"); }
    private void hopper(int side, int y, int s, boolean down) { set(side, 1, y, s, "minecraft:hopper", "facing", down ? "down" : "west"); }
    private void chute(int side, int a, int y, int s) { set(side, a, y, s, "create:chute", "facing", "down", "shape", "normal"); }

    private void build() {
        b.floors = new ArrayList<>();
        for (int i = 0; i <= top; i++) b.floors.add(i * PITCH);
        for (floor = 0; floor <= top; floor++) {
            b.step = -1;
            for (int y = 1; y <= 3; y++) for (int z = 0; z < L; z++) for (int x = 0; x < WIDE; x++) b.put(x, (top - floor) * PITCH + y, z, Traza.block("create:item_vault", "axis", "z", "large", "true"), ItemStack.EMPTY);
            for (Unidad u : floors.get(floor)) { b.step = u.s == null ? -1 : u.s.index; unit(u); }
            b.step = -1;
            power();
            if (floor < top) down();
            if (floor == 0) fill();
        }
        b.step = -1;
        glass();
        riser();
        if (front) entry();
        // Una tolva bajo la banda que trae los materiales se los quedaria: ahi los cuchillos entran por arriba
        for (BlockPos[] k : knives) if (b.is(k[1].above(), "create:belt")) {
            BlockPos p = k[0].above();
            Thing t = b.barrels.stream().filter(q -> q.pos().equals(k[1])).findFirst().orElseThrow().thing();
            b.clear(k[1]);
            b.put(p.getX(), p.getY(), p.getZ(), "minecraft:hopper", "facing", "down");
            b.barrels.removeIf(q -> q.pos().equals(k[1]));
            b.barrels.add(new Traza.Barril(p, t, "raw"));
        }
        Granja.build(b, farms, rpm, top * PITCH + 3, b::sign);
        apart();
        hatches();
    }

    private void unit(Unidad u) {
        int f = u.side, k = u.s != null && u.use == null && pair(u.s) ? 1 : 0, z = u.slot(k), z1 = u.slot(k + 1), z2 = u.slot(2);
        if (u.use != null) {
            // Cae a la tolva y de ahi al barril
            set(f, 1, 2, z, "create:brass_funnel", "facing", "east", "extracting", "true");
            nbt(f, 1, 2, z, u.use == Bandas.Uso.EXTRA ? Bandas.except("create:funnel", known()) : Bandas.only("create:funnel", u.thing));
            hopper(f, 1, z, true);
            barrel(f, 1, 0, z, u.use == Bandas.Uso.EXTRA ? over(floors.get(floor).stream().filter(q -> q.s != null).map(q -> q.s).distinct().toList()) : List.of(u.thing), u.use);
            return;
        }
        Bandas.Step s = u.s;
        b.marks.put(s.index, at(f, s.mixed && s.kind == Bandas.Kind.CRAFTER ? 4 : 3, 2, z));
        if (s.mixed) { if (s.kind == Bandas.Kind.BASIN) mix(u, use(s)); else wall(u, use(s)); return; }
        if (s.kind == Bandas.Kind.SEQUENCE) { sequence(u); return; }
        List<Bandas.Net> l = pair(s) ? feeds(s) : s.in;
        List<Thing> raw = l.stream().map(n -> n.thing).toList();
        Bandas.Uso use = use(s);
        boolean end = use != null, wet = !s.fluids.isEmpty();
        if ((s.kind == Bandas.Kind.SAW || s.kind == Bandas.Kind.MILL) && near(s, l.get(0))) { hopper(f, 3, z, true); barrel(f, 1, 4, z, raw, Bandas.Uso.RAW); }
        else switch (s.kind) { case DEPOT, FAN, SAW -> take(f, 3, z, raw, s.kind == Bandas.Kind.SAW); case DEPLOYER -> {} default -> drop(f, 3, s.kind == Bandas.Kind.WHEELS ? z1 : z, raw.get(0)); }
        if (u.paused) pause(f, s.kind == Bandas.Kind.DEPLOYER ? 1 : 3, s.kind == Bandas.Kind.WHEELS ? z2 : z1, s);
        switch (s.kind) {
            case DEPOT, FAN -> {
                set(f, 1, 2, z, "create:depot");
                if (s.kind == Bandas.Kind.DEPOT) {
                    set(f, 1, 4, z, s.machine, "facing", "east");
                    // Cuchillos de repuesto: el que se gasta se cambia solo
                    if (Addon.slicer(s) && Addon.knife(s) != null) { knives.add(new BlockPos[]{at(f, 1, 4, z), at(f, 1, 4, z1)}); set(f, 1, 4, z1, "minecraft:hopper", "facing", ahead(-u.way).getName()); b.barrels.add(new Traza.Barril(at(f, 1, 4, z1), Addon.knife(s), "raw")); }
                }
                else {
                    CompoundTag c = Bandas.only("create:funnel", raw.get(0));
                    c.putInt("FilterAmount", (int) Math.clamp(Math.ceilDiv(s.node.count, 4L), 1, 16)); c.putBoolean("UpTo", true);
                    nbt(f, 1, 3, z, c);
                    Traza.Hoja h = new Traza.Hoja();
                    Traza.unit(h, s.node, s.stage, s.machine);
                    Traza.Pieza m = h.parts.get(new BlockPos(0, 0, 1));
                    if (m != null) {
                        set(f, 2, 2, z, m.state(), m.icon(), null);
                        if (m.state().getBlock() instanceof LiquidBlock) wet(f, z);
                    }
                    set(f, 3, 2, z, s.machine, "facing", "west");
                }
                // Solo lo que ya esta hecho; lo que falta se queda en el deposito
                set(f, 1, 2, z1, "create:brass_funnel", "facing", ahead(u.way).getName(), "extracting", "true");
                nbt(f, 1, 2, z1, Bandas.except("create:funnel", raw));
                hopper(f, 1, z1, end);
                if (end) barrel(f, 1, 0, z1, List.of(s.node.thing), use);
            }
            case BASIN -> {
                if (pair(s)) { if (near(s, l.get(1))) barrel(f, 1, 3, u.slot(0), raw.subList(1, 2), Bandas.Uso.RAW); else drop(f, 3, u.slot(0), raw.get(1)); set(f, 1, 2, u.slot(0), "minecraft:hopper", "facing", ahead(u.way).getName()); }
                basin(u, z, z1, use);
            }
            case SAW -> {
                set(f, 1, 2, z, s.machine, "facing", "up", "axis_along_first", "true");
                nbt(f, 1, 2, z, Bandas.only("create:saw", s.node.thing));
                chute(f, 1, 2, z1);
                if (end) { chute(f, 1, 1, z1); barrel(f, 1, 0, z1, List.of(s.node.thing), use); } else hopper(f, 1, z1, false);
            }
            case MILL -> {
                set(f, 1, 2, z, s.machine, "facing", "east");
                hopper(f, 1, z, end);
                if (end) barrel(f, 1, 0, z, List.of(s.node.thing), use);
            }
            case CRAFTER -> {
                // Todos comparten lo que cae en el de arriba a la izquierda; el ultimo entrega al almacen, o al barril de afuera
                Thing t0 = raw.get(0);
                if (!raw(l.get(0)) || steps.stream().filter(q -> q.in.stream().anyMatch(n -> n.thing.equals(t0))).count() > 1) {
                    // Una tolva juntaria cinco pilas, y para hacerlas se gastaria lo que otros pasos esperan: un tubo solo guarda lo de un par de tandas
                    chute(f, 1, 2, z);
                    CompoundTag c = Bandas.only("create:funnel", t0);
                    c.putInt("FilterAmount", Math.min(64, 2 * s.high * s.wide)); c.putBoolean("UpTo", true);
                    nbt(f, 1, 3, z, c);
                } else hopper(f, 2, z, true);
                int low = 2 - s.high;
                // Con uno de ancho, por fuera baja el giro: la pieza sale por el de hasta abajo
                boolean thin = end && s.wide == 1;
                BlockPos head = at(f, 1, 1, z);
                for (int y = low; y <= 1; y++) for (int a = 1; a <= s.wide; a++) {
                    boolean turn = y < 1 && a == (end ? s.wide : 1);
                    set(f, a, y, z, s.machine, "facing", "south", "pointing", thin ? y > low || s.high == 1 ? "down" : "right" : turn ? "up" : end ? "right" : "left");
                    if (s.high * s.wide == 1) continue;
                    BlockPos me = at(f, a, y, z);
                    ListTag all = new ListTag();
                    if (me.equals(head)) { for (int h = 1; h >= low; h--) for (int c = 1; c <= s.wide; c++) all.add(offset(at(f, c, h, z).subtract(me))); } else all.add(offset(head.subtract(me)));
                    CompoundTag in = new CompoundTag(), t = new CompoundTag();
                    in.putBoolean("Controller", me.equals(head)); in.put("Data", all);
                    t.putString("id", "create:mechanical_crafter"); t.put("ConnectedInput", in);
                    nbt(f, a, y, z, t);
                }
                if (thin) barrel(f, s.high, 0, z, List.of(s.node.thing), use);
                else if (end) barrel(f, s.wide + 1, 1, z, List.of(s.node.thing), use);
            }
            case WHEELS -> {
                for (int q : new int[]{z, z2}) set(f, 1, 2, q, Traza.block(s.machine, "axis", "x"), PlanData.stackOf(ResourceLocation.parse(s.machine)), null);
                hopper(f, 1, z1, end);
                if (end) barrel(f, 1, 0, z1, List.of(s.node.thing), use);
            }
            case DEPLOYER -> {
                // Abajo lo que se trabaja: entra por la banda y sale por el embudo de encima. Arriba, lo que lleva en la mano
                set(f, 1, 0, z, "create:depot");
                set(f, 1, 2, z, s.machine, "facing", "down", "axis_along_first", "true");
                set(f, 1, 1, z, "create:brass_belt_funnel", "facing", end ? "west" : "east", "shape", "pulling");
                nbt(f, 1, 1, z, Bandas.except("create:funnel", raw.subList(0, 1)));
                if (end) barrel(f, 2, 1, z, List.of(s.node.thing), use);
                belt(f, 0, z2, z1, u.way);
                take(f, 1, z2, raw.subList(0, 1));
                if (raw.size() > 1) {
                    belt(f, 2, z2, z1, u.way);
                    take(f, 3, z2, raw.subList(1, 2));
                    set(f, 1, 3, z1, "create:andesite_belt_funnel", "facing", ahead(u.way).getName(), "shape", "retracted");
                    chute(f, 1, 3, z);
                }
            }
            default -> {}
        }
    }
    private static CompoundTag offset(BlockPos p) { CompoundTag c = new CompoundTag(); c.putInt("X", p.getX()); c.putInt("Y", p.getY()); c.putInt("Z", p.getZ()); return c; }

    /** Una banda de dos que lleva hacia el deposito. */
    private void belt(int f, int y, int from, int to, int way) {
        BlockPos head = at(f, 1, y, from);
        for (int i = 0; i < 2; i++) {
            CompoundTag c = new CompoundTag();
            c.putString("id", "create:belt");
            c.putBoolean("IsController", i == 0);
            c.putInt("Length", 2);
            c.putInt("Index", i);
            c.put("Controller", new IntArrayTag(new int[]{head.getX(), head.getY(), head.getZ()}));
            set(f, 1, y, i == 0 ? from : to, Traza.block("create:belt", "facing", ahead(-way).getName(), "slope", "horizontal", "part", i == 0 ? "start" : "end"), PlanData.stackOf(ResourceLocation.parse("create:belt_connector")), c);
        }
    }

    /** Cuanto juntar de algo antes de parar: lo de un par de tandas, sin pasarse de lo que se pidio. */
    private int enough(Thing t, long count) {
        long most = 1;
        for (Bandas.Step s : steps) for (int i = 0; i < s.node.children.size(); i++) if (s.node.children.get(i).thing.equals(t) && i < s.node.amounts.size()) most = Math.max(most, (s.node.amounts.get(i) + Math.max(1, s.node.crafts) - 1) / Math.max(1, s.node.crafts));
        // Mientras menos se guarde, menos se le quita a los demas pasos que usan lo mismo
        return (int) Math.max(Math.min(64, 2 * most), Math.min(16, Math.ceilDiv(count, 4L)));
    }
    /** Cuanto gastan de algo estos pasos en todo el pedido. */
    private static long used(Thing t, List<Bandas.Step> l) {
        long need = 0;
        for (Bandas.Step s : l) for (int k = 0; k < s.node.children.size(); k++) if (s.node.children.get(k).thing.equals(t) && k < s.node.amounts.size()) need += s.node.amounts.get(k);
        return need;
    }
    private CompoundTag gauge(Thing t, int much) {
        CompoundTag c = Bandas.only("create:stockpile_switch", t);
        c.putInt("OnAboveAmount", much);
        c.putInt("OffBelowAmount", Math.max(0, much - Math.max(1, much / 4)));
        return c;
    }
    private void pause(int f, int y, int s, Bandas.Step q) {
        set(f, 1, y, s, "create:stockpile_switch", "facing", "west", "target", "wall");
        nbt(f, 1, y, s, gauge(q.node.thing, enough(q.node.thing, q.node.count)));
    }

    /** Lo que sale de mas en esos pasos y nadie mas usa. */
    private List<Thing> over(List<Bandas.Step> l) {
        Set<Thing> r = new LinkedHashSet<>();
        for (Bandas.Step s : l) if (s.node.extra() && (use(s) == null || s.kind == Bandas.Kind.SEQUENCE)) r.addAll(s.node.leftovers());
        r.removeAll(known());
        return List.copyOf(r);
    }
    private List<Thing> known() {
        Set<Thing> l = new LinkedHashSet<>();
        for (Bandas.Step s : steps) { for (Bandas.Net n : s.in) l.add(n.thing); l.add(s.node.thing); if (s.kind == Bandas.Kind.SEQUENCE) l.add(s.node.partial); }
        for (Solver.Node n : b.farms) l.add(n.thing);
        return List.copyOf(l);
    }

    // ---------- de un piso a otro ----------

    /** Lo que usan los pisos de abajo y todavia no se hace: cada cosa baja por su tolva, que se apaga cuando abajo ya hay bastante. */
    private void down() {
        Set<Thing> l = new LinkedHashSet<>();
        for (int i = floor + 1; i <= top; i++) for (Unidad u : floors.get(i)) if (u.s != null && u.use == null) for (Bandas.Net n : u.s.in) if (!near(u.s, n)) l.add(n.thing);
        for (int i = floor + 1; i <= top; i++) for (Unidad u : floors.get(i)) if (u.s != null && u.use == null) l.remove(u.s.node.thing);
        // El desplegador a veces le pone otra tabla al engrane que acaba de hacer, y sale uno grande: que baje a donde se usan
        if (makes(0, floor, "create:cogwheel", Bandas.Kind.DEPLOYER)) for (int i = floor + 1; i <= top; i++) for (Unidad u : floors.get(i))
            if (u.s != null && u.use == null && use(u.s) == null && u.s.node.thing.id().toString().equals("create:large_cogwheel")) l.add(u.s.node.thing);
        int y = (top - floor) * PITCH;
        // Baja solo un poco de lo que se usa abajo, de pocos en pocos: si no, el piso de arriba se queda sin su parte
        List<Bandas.Step> below = new ArrayList<>();
        for (int i = floor + 1; i <= top; i++) for (Unidad u : floors.get(i)) if (u.s != null && u.use == null) below.add(u.s);
        java.util.function.ToIntFunction<Thing> some = t -> enough(t, used(t, below));
        cells(List.copyOf(l), y - 1, some, (t, p) -> {
            for (int h = 0; h <= 1; h++) {
                CompoundTag c = Bandas.only("create:smart_chute", t);
                c.putInt("FilterAmount", Math.clamp(some.applyAsInt(t) / 2, 1, 16)); c.putBoolean("UpTo", true);
                b.put(p.getX(), y - 1 + h, p.getZ(), "create:smart_chute", "powered", "false"); b.data(p.getX(), y - 1 + h, p.getZ(), c);
            }
        });
    }
    private boolean makes(int from, int to, String id, Bandas.Kind how) {
        for (int i = from; i <= to; i++) for (Unidad u : floors.get(i)) if (u.s != null && u.s.kind == how && u.s.node.thing.id().toString().equals(id)) return true;
        return false;
    }
    /** Hasta arriba, un barril para cada cosa que se trae y va al almacen. */
    private void fill() {
        Set<Thing> l = new LinkedHashSet<>();
        for (Bandas.Step s : steps) for (Bandas.Net n : s.in) if (raw(n) && !near(s, n)) l.add(n.thing);
        // Los que se llenan solos al final, y la piedra despues de la madera: asi sus tolvas no se estorban
        for (int k = b.farms.size() - 1; k >= 0; k--) { Thing t = b.farms.get(k).thing; if (b.farms.get(k).type.toString().equals(Granja.TREES)) { l.remove(t); l.add(t); } }
        for (Solver.Node n : b.farms) if (n.type.toString().equals(Granja.DRILL)) { l.remove(n.thing); l.add(n.thing); }
        int y = top * PITCH + 4;
        if (front) {
            for (Thing t : l) if (!b.farmed(t)) line.add(t);
            l.removeAll(line);
            if (line.size() > LINE) { if (b.clash == null) b.clash = "demasiados materiales para la fila del frente"; return; }
        }
        cells(List.copyOf(l), y, this::much, (t, p) -> {
            for (Solver.Node n : b.farms) if (n.thing.equals(t)) farms.put(n, new BlockPos(p.getX(), y + 1, p.getZ()));
            b.put(p.getX(), y, p.getZ(), "minecraft:hopper", "facing", "down");
            b.put(p.getX(), y + 1, p.getZ(), "minecraft:barrel", "facing", "up");
            if (!b.farmed(t)) b.barrels.add(new Traza.Barril(new BlockPos(p.getX(), y + 1, p.getZ()), t, "raw"));
        });
        if (!line.isEmpty()) eyes(y);
    }
    /** Las rebanadoras y la tolva de sus cuchillos. */
    private final List<BlockPos[]> knives = new ArrayList<>();
    /** Lo que se mete por el frente. */
    private final List<Thing> line = new ArrayList<>();
    private static final BlockPos MOUTH = new BlockPos(1, 0, 0);
    /** Un interruptor por material encima del almacen: cuando ya hay bastante, avisa por enlace a su barril del frente. */
    private void eyes(int y) {
        List<BlockPos> free = new ArrayList<>();
        for (int z = 0; z < L; z++) for (int x = 0; x < WIDE; x++) {
            BlockPos p = new BlockPos(x, y, z);
            boolean ok = !p.atY(0).equals(MOUTH) && b.free(x, y, z);
            // Junto a la tolva de una granja la apagaria
            for (Direction d : Direction.Plane.HORIZONTAL) ok &= !b.is(p.relative(d), "minecraft:hopper");
            if (ok) free.add(p);
        }
        if (free.size() < line.size()) { if (b.clash == null) b.clash = "no caben los interruptores"; return; }
        for (int i = 0; i < line.size(); i++) {
            BlockPos p = free.get(i);
            Thing t = line.get(i);
            b.put(p.getX(), y, p.getZ(), Traza.block("create:stockpile_switch", "facing", "north", "target", "floor"), ItemStack.EMPTY);
            b.data(p.getX(), y, p.getZ(), gauge(t, much(t)));
            link(p.above(), t, false);
        }
    }
    /** Cuanto se junta en el almacen de algo que se trae. */
    private int much(Thing t) {
        long need = used(t, steps);
        return Math.max(enough(t, need), (int) Math.min(64, need));
    }
    private void link(BlockPos p, Thing t, boolean receiver) {
        b.put(p.getX(), p.getY(), p.getZ(), "create:redstone_link", "facing", "up", "receiver", receiver ? "true" : "false");
        CompoundTag c = new CompoundTag();
        c.putString("id", "create:redstone_link");
        c.put("FrequencyFirst", Bandas.item(t));
        c.put("FrequencyLast", Bandas.item(steps.get(steps.size() - 1).node.thing));
        c.putBoolean("Transmitter", !receiver);
        b.data(p.getX(), p.getY(), p.getZ(), c);
    }
    /**
     * La fila del frente. De los barriles a una banda, de ahi por un embudo a un tiro con ventilador que sube todo hasta otra banda que lo deja caer en el almacen.
     * Columnas fijas: 1 el tiro, 2 el embudo que lo llena, 4 en adelante los barriles. El giro sale de la misma punta, que ahora queda al frente de todo.
     */
    private void entry() {
        if (line.isEmpty()) return;
        b.step = -1;
        int f = b.box()[2], z = f - 2, high = top * PITCH + 5, n = Math.max(2, line.size());
        BlockPos e = b.ends.remove(0);
        for (int q = e.getZ() - 1; q >= z - 2; q--) if (q == f - 1) piece(4, 0, q, "create:cogwheel", "z"); else piece(4, 0, q, "create:shaft", "z");
        b.ends.add(new BlockPos(4, 0, z - 2));
        for (int x : new int[]{1, 2, 3, 5}) piece(x, 0, f - 1, "create:cogwheel", "z");
        piece(5, 1, f - 1, "create:cogwheel", "z");
        // Los barriles y su banda
        run(new BlockPos(4 + n - 1, 1, z), Direction.WEST, n + 2, 5);
        for (int i = 0; i < line.size(); i++) {
            int x = 4 + i;
            Thing t = line.get(i);
            b.put(x, 1, z - 1, "create:andesite_casing");
            b.put(x, 2, z - 1, "minecraft:barrel", "facing", "north");
            b.barrels.add(new Traza.Barril(new BlockPos(x, 2, z - 1), t, "raw"));
            b.put(x, 2, z, "create:brass_belt_funnel", "facing", "south", "shape", "pushing");
            CompoundTag c = Bandas.only("create:funnel", t);
            c.putInt("FilterAmount", Math.clamp(much(t) / 4, 1, 16)); c.putBoolean("UpTo", true);
            b.data(x, 2, z, c);
            link(new BlockPos(x, 3, z), t, true);
        }
        // El tiro: por abajo, donde sopla el ventilador, solo se le mete con un embudo
        b.put(2, 2, z, "create:andesite_belt_funnel", "facing", "east", "shape", "pulling");
        piece(1, 0, z, "create:gearbox", "x");
        b.put(1, 1, z, "create:encased_fan", "facing", "up");
        for (int y = 2; y < high; y++) b.put(1, y, z, "create:chute", "facing", "down", "shape", "normal");
        run(new BlockPos(1, high, z), Direction.SOUTH, -z, -2);
        for (int y = high; y >= high - 1; y--) b.put(1, y, 0, "create:chute", "facing", "down", "shape", "normal");
        piece(4, high - 1, -2, "create:shaft", "y");
        piece(4, high, -2, "create:gearbox", "z");
        piece(2, high, -2, "create:shaft", "x");
        // Cada piso invierte el giro que sube: con un numero non de cajas de mas, otra lo endereza
        piece(3, high, -2, top % 2 == 0 ? "create:shaft" : "create:gearbox", top % 2 == 0 ? "x" : "z");
    }
    private void piece(int x, int y, int z, String id, String axis) { b.put(x, y, z, id, "axis", axis); }
    /** Una banda desde head hacia way. pulley = la x o la z donde ademas recibe giro. */
    private void run(BlockPos head, Direction way, int length, int pulley) {
        for (int i = 0; i < length; i++) {
            BlockPos p = head.relative(way, i);
            CompoundTag c = new CompoundTag();
            c.putString("id", "create:belt");
            c.putBoolean("IsController", i == 0);
            c.putInt("Length", length);
            c.putInt("Index", i);
            c.put("Controller", new IntArrayTag(new int[]{head.getX(), head.getY(), head.getZ()}));
            boolean mid = (way.getAxis() == Direction.Axis.X ? p.getX() : p.getZ()) == pulley;
            b.put(p.getX(), p.getY(), p.getZ(), Traza.block("create:belt", "facing", way.getName(), "slope", "horizontal", "part", i == 0 ? "start" : i == length - 1 ? "end" : mid ? "pulley" : "middle"), PlanData.stackOf(ResourceLocation.parse("create:belt_connector")));
            b.data(p.getX(), p.getY(), p.getZ(), c);
        }
    }
    /** Encima del almacen, para cada cosa una entrada y junto el interruptor que la apaga, sin que uno apague la de otro. */
    private void cells(List<Thing> l, int y, java.util.function.ToIntFunction<Thing> amount, java.util.function.BiConsumer<Thing, BlockPos> entry) {
        BlockPos[][] at = new BlockPos[l.size()][];
        looks = 3000;
        if (!cells(at, 0) && !comb(at)) { if (b.clash == null) b.clash = "no cabe lo que baja"; return; }
        for (int i = 0; i < at.length; i++) {
            Thing t = l.get(i);
            entry.accept(t, at[i][0]);
            b.put(at[i][1].getX(), y, at[i][1].getZ(), Traza.block("create:stockpile_switch", "facing", "north", "target", "floor"), ItemStack.EMPTY);
            b.data(at[i][1].getX(), y, at[i][1].getZ(), gauge(t, amount.applyAsInt(t)));
        }
    }
    private int looks;
    /** El acomodo mas apretado: renglones de entradas y de interruptores, de dos en dos, para que cada entrada solo toque el suyo. */
    private boolean comb(BlockPos[][] at) {
        int i = 0;
        for (int z = 0; z < L; z++) {
            if (z % 4 == 1 || z % 4 == 2) continue;
            int eye = z % 4 == 0 ? z + 1 : z - 1;
            if (eye < L) for (int x = 0; x < WIDE && i < at.length; x++) at[i++] = new BlockPos[]{new BlockPos(x, 0, z), new BlockPos(x, 0, eye)};
        }
        return i == at.length;
    }
    private boolean cells(BlockPos[][] at, int i) {
        if (i == at.length) return true;
        if (looks-- < 0) return false;
        if (at.length * 2 > WIDE * L) return false;
        for (int z = 0; z < L; z++) for (int x = 0; x < WIDE; x++) for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos in = new BlockPos(x, 0, z), eye = in.relative(d);
            if (eye.getX() < 0 || eye.getX() >= WIDE || eye.getZ() < 0 || eye.getZ() >= L) continue;
            boolean ok = true;
            for (int k = 0; k < i && ok; k++) ok = !at[k][0].equals(in) && !at[k][1].equals(in) && !at[k][0].equals(eye) && !at[k][1].equals(eye) && at[k][1].distManhattan(in) > 1 && at[k][0].distManhattan(eye) > 1;
            if (!ok) continue;
            at[i] = new BlockPos[]{in, eye};
            if (cells(at, i + 1)) return true;
        }
        return false;
    }

    // ---------- giro ----------

    /** El eje que rodea el almacen de este piso, con una caja en cada maquina. */
    private void power() {
        List<Unidad> l = floors.get(floor).stream().filter(u -> u.taps.length > 0).toList();
        int far = l.stream().mapToInt(u -> u.side * 100 + Arrays.stream(u.taps).mapToInt(t -> u.slot(t[0])).max().orElse(0)).max().orElse(-1);
        // Cada piso y cada caja de atras cambian el sentido con que llega; se corrige en la esquina de cada lado
        int turn = floor0();
        for (int f = 0; f < 4 && far >= f * 100; f++) {
            final int side = f;
            Map<Integer, Integer> taps = new HashMap<>();
            Map<Integer, Unidad> who = new HashMap<>();
            for (Unidad u : l) if (u.side == side) for (int[] t : u.taps) { taps.put(u.slot(t[0]), t.length == 2 ? 1 : 2); who.put(u.slot(t[0]), u); }
            Set<Integer> flips = new HashSet<>();
            for (Unidad u : l) if (u.side == side) u.turn.forEach((s, v) -> { if (v == 0) flips.add(s); });
            // Las cuentas del lado suponen que el giro entra en 1
            if (turn < 0 && !l.stream().filter(u -> u.side == side).allMatch(u -> Arrays.stream(u.taps).allMatch(t -> t[1] == 0))) { if (flips.contains(-1)) flips.remove(-1); else flips.add(-1); }
            boolean last = far < (f + 1) * 100;
            int stop = last ? far - f * 100 : length(f);
            for (int s = -1; s <= stop; s++) {
                b.step = who.containsKey(s) ? who.get(s).s.index : -1;
                int k = taps.getOrDefault(s, 0);
                // Los ensambladores son engranes: se les llega con otros, sin caja
                if (k == 2) for (int y = 3; y >= (who.get(s).s.wide > 1 ? 2 : 1); y--) cog(f, 2, y, s, "z");
                else if (k == 1) { tap(who.get(s), s, turn); turn = -turn; }
                else if (flips.contains(s)) { gearbox(f, 2, 3, s, "y"); turn = -turn; }
                else shaft(f, 2, 3, s, "z");
            }
            if (!last) gearbox(f, 2, 3, length(f) + 1, "y");
        }
    }
    /** Con que sentido llega el giro a este piso: cada caja del eje que sube lo invierte. */
    private int floor0() { return (top - floor) % 2 == 0 ? 1 : -1; }

    /** Lo que lleva el giro desde el eje hasta una maquina. turn = como gira ahi, visto hacia adelante. */
    private void tap(Unidad u, int s, int turn) {
        int f = u.side, k = u.way > 0 ? s - u.at : u.at + u.wide - 1 - s;
        boolean wet = !u.s.fluids.isEmpty();
        switch (u.s.kind) {
            case CRAFTER -> {
                // El ultimo giro es el del brazo
                if (k < u.s.wide) { gearbox(f, 2, 3, s, "y"); cog(f, 3, 3, s, "x"); }
                else armed(f, s, turn);
            }
            case MILL -> { gearbox(f, 2, 3, s, "x"); if (Addon.mill(u.s)) gearbox(f, 2, 2, s, "z"); else cog(f, 2, 2, s, "y"); }
            case SAW, WHEELS -> { gearbox(f, 2, 3, s, "x"); gearbox(f, 2, 2, s, "z"); }
            case SEQUENCE -> {
                int a = u.paused ? 3 : 2;
                if (k == a) { pump(f, s, u.slot(a + 1), 4, u.s); return; }
                gearbox(f, 2, 3, s, "x");
                int[] spots = spots(u.s, a);
                boolean flat = k == 1;
                for (int i = 0; i < spots.length; i++) if (cuts(u.s.node.passes.get(i)) && (k == spots[i] || k == spots[i] + 1)) flat = true;
                if (flat) { gearbox(f, 2, 2, s, "z"); return; }
                gearbox(f, 2, 4, s, "z");
                if (k == armed(u) && u.s.node.passes.stream().anyMatch(p -> p.with() != null && !p.with().isFluid())) down(f, s, turn);
            }
            case DEPOT, BASIN -> {
                if (u.s.mixed && k == 1) { armed(f, s, turn); return; }
                if (wet && k == (u.s.mixed ? u.depots + 1 : 1)) {
                    // La bomba: un engrane junto al suyo, a la altura de lo que surte
                    pump(f, s, u.slot(k - 1), u.s.kind == Bandas.Kind.BASIN ? 2 : 4, u.s);
                    return;
                }
                gearbox(f, 2, 3, s, "x");
                if (u.s.machine.endsWith("mixer") || Addon.slicer(u.s)) cog(f, 2, 4, s, "y"); else gearbox(f, 2, 4, s, "z");
            }
            case FAN -> { gearbox(f, 2, 3, s, "y"); shaft(f, 3, 3, s, "x"); gearbox(f, 4, 3, s, "z"); gearbox(f, 4, 2, s, "z"); }
            case DEPLOYER -> {
                gearbox(f, 2, 3, s, "x");
                if (k < 2) { gearbox(f, 2, 2, s, "z"); return; }
                shaft(f, 2, 2, s, "y");
                // La caja va cerrada hacia los lados: junto puede bajar una columna de engranes
                if (turn == u.way) shaft(f, 2, 1, s, "y"); else gearbox(f, 2, 1, s, "z");
                gearbox(f, 2, 0, s, "z");
            }
            default -> {}
        }
    }

    private void pump(int f, int s, int z, int y, Bandas.Step q) {
        gearbox(f, 2, 3, s, "y"); gearbox(f, 3, 3, s, "z"); gearbox(f, 3, y, s, "z"); cog(f, 2, y, s, "x");
        set(f, 2, y, z, "create:mechanical_pump", "facing", "west");
        set(f, 3, y, z, "create:fluid_tank", "top", "true", "bottom", "true", "shape", "window");
        b.barrels.add(new Traza.Barril(at(f, 3, y, z), q.fluids.get(0), "raw"));
    }
    /** El engrane que mueve el brazo de junto. */
    private void armed(int f, int s, int turn) { gearbox(f, 2, 3, s, "x"); down(f, s, turn); }
    /** Un brazo tambien engrana con el engrane del paso de junto: los de casillas pares giran a un lado y los de nones al otro, y asi nunca se traban. */
    private void down(int f, int s, int turn) {
        if (turn == ((s & 1) == 0 ? 1 : -1)) shaft(f, 2, 2, s, "y"); else gearbox(f, 2, 2, s, "z");
        cog(f, 2, 1, s, "y");
    }

    /** La esquina del frente por donde sube el giro, y la punta que se mueve. */
    private void riser() {
        floor = top;
        b.step = -1;
        int x = 2 + 2, z = -2;
        for (int y = 0; y <= top * PITCH + 3; y++) {
            boolean box = y == 0 || y % PITCH == 3;
            if (box) b.put(x, y, z, "create:gearbox", "axis", "x"); else b.put(x, y, z, Traza.block("create:shaft", "axis", "y"), PlanData.stackOf(ResourceLocation.parse("create:shaft")));
        }
        b.put(x, 0, z - 1, Traza.block("create:shaft", "axis", "z"), PlanData.stackOf(ResourceLocation.parse("create:shaft")));
        b.ends.add(new BlockPos(x, 0, z - 1));
    }

    /** Un hueco con agua o lava: donde va, sus dos lados y hacia donde queda afuera. */
    private record Charco(BlockPos at, BlockPos[] sides, Direction out) {}
    private final List<Charco> pools = new ArrayList<>();
    private void wet(int f, int s) { pools.add(new Charco(at(f, 2, 2, s), new BlockPos[]{at(f, 2, 2, s - 1), at(f, 2, 2, s + 1)}, TURNS[f].rotate(OUT))); }
    /** Vidrio abajo y a los lados, para que no se salga. */
    private void glass() {
        for (Charco c : pools) for (BlockPos p : new BlockPos[]{c.at.below(), c.sides[0], c.sides[1]}) if (b.free(p.getX(), p.getY(), p.getZ())) b.put(p.getX(), p.getY(), p.getZ(), "minecraft:glass");
    }
    /**
     * Del lado mas despejado, el vidrio se cambia por una trampilla abierta pegada adentro: detiene el liquido y deja ver el vidrio del fondo,
     * que es donde se le da clic con la cubeta. Una puerta de valla no sirve, porque el clic le pega a ella. Esa madera no se quema.
     */
    private void hatches() {
        for (Charco c : pools) {
            BlockPos best = null;
            int most = 0;
            for (BlockPos p : c.sides) {
                Direction d = Direction.fromDelta(p.getX() - c.at.getX(), 0, p.getZ() - c.at.getZ());
                if (d == null || !b.is(p, "minecraft:glass") || pools.stream().anyMatch(o -> o != c && o.at.distManhattan(p) == 1)) continue;
                int n = 0;
                for (int side = 0; side <= 2; side++) for (int y = -1; y <= 1; y++) for (int i = 1; i <= 3; i++) {
                    BlockPos q = p.relative(d, i).relative(c.out, side).above(y);
                    if (!b.free(q.getX(), q.getY(), q.getZ())) break;
                    n += side == 0 || y == 0 ? 3 : 1;
                }
                if (n > most) { most = n; best = p; }
            }
            if (best == null) continue;
            b.clear(best);
            b.put(best.getX(), best.getY(), best.getZ(), "minecraft:crimson_trapdoor", "facing", c.out.getName(), "half", "bottom", "open", "true");
        }
    }

    /** Las maquinas de los pasos a mano, a un lado. */
    private void apart() {
        int right = b.box()[3] + 3, z = 0;
        for (Bandas.Step s : b.steps) {
            if (s.kind != Bandas.Kind.HAND) continue;
            b.step = s.index;
            if (s.apart == null) s.apart = Bandas.hand(s);
            b.marks.put(s.index, new BlockPos(right, 4, z));
            z = b.loose(s.apart, right, z);
        }
    }
}
