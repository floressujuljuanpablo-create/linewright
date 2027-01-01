package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.*;

/**
 * Las maquinas de un plano como bloques: que piezas lleva cada paso y como van unas junto a otras. En que lugar va cada grupo lo decide Acomodo.
 * Con bandas lo arma Bandas. El dibujo mira al sur; turn() lo gira.
 */
public final class Traza {
    private Traza() {}
    public static final int MAX = 1200;

    /** step = -1 si es del edificio. icon = se dibuja como objeto porque el bloque no tiene un modelo que se vea quieto (lava, ruedas trituradoras). */
    public record Pieza(BlockPos pos, BlockState state, ItemStack icon, int step) {
        /** Un deposito puede ser una banda: sirve para lo mismo. */
        public boolean is(BlockState s) {
            // Lo comun primero: la fantasma pregunta esto por cada pieza en cada cuadro
            if (s.is(state.getBlock())) return true;
            if (s.isAir()) return false;
            // Un eje junto a un motor de vapor se cambia solo por uno que recibe su fuerza
            if (Traza.id(s).equals("create:powered_shaft")) return Traza.id(state).equals("create:shaft");
            // A la tierra le crece pasto
            if (state.is(Blocks.DIRT) && s.is(Blocks.GRASS_BLOCK)) return true;
            return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().equals("depot") && BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().equals("belt");
        }
    }
    /** Un paso: lo que hace y donde poner su letrero. */
    public record Paso(Thing thing, long count, BlockPos sign) {}
    /** Con bandas ademas: data = lo que llevan por dentro los bloques (filtros, largo de cada banda); hand = pasos que se conectan a mano; share = que parte de lo pedido alcanza a hacer (la version mini va mas lento).
     *  gears = ejes que lleva cada grupo; size = lo que ocupa todo, con sus ejes; floors = altura en que empieza cada piso; fits = false si no se pudo acomodar en el espacio pedido. */
    public record Dibujo(List<Pieza> parts, List<Paso> steps, boolean cut, Giro.Red gears, BlockPos size, List<Integer> floors, boolean fits,
                         Map<BlockPos, CompoundTag> data, List<Barril> barrels, List<Thing> hand, double share, Fuente.Puesto extra) {
        Dibujo(List<Pieza> parts, List<Paso> steps, boolean cut, Giro.Red gears, BlockPos size, List<Integer> floors, boolean fits) { this(parts, steps, cut, gears, size, floors, fits, Map.of(), List.of(), List.of(), 1, Fuente.Puesto.NADA); }
        /** Ruedas hidraulicas puestas; -1 si se pidieron y harian falta demasiadas. */
        public int wheels() { return extra.wheels(); }
        public Motor.Tipo engine() { return extra.type(); }
        /** Piezas que se mantienen en el barril del resultado; 0 si nunca para. */
        public int keep() { return extra.keep(); }
        /** Con las bandas puestas. */
        public boolean belts() { return !barrels.isEmpty(); }
        /** Con piso o paredes puestos. */
        public boolean built() { return parts.stream().anyMatch(p -> p.step < 0); }
        /** En torre, alrededor de un almacen por piso. */
        public boolean tower() { return parts.stream().anyMatch(p -> BuiltInRegistries.BLOCK.getKey(p.state.getBlock()).toString().equals("create:item_vault")); }
    }
    /** Un barril de la linea con bandas; use = raw, end, extra, hand o back (ver Bandas.Uso). */
    public record Barril(BlockPos pos, Thing thing, String use, long count) {
        /** count = cuanto de eso va aqui; 0 = todo, que es el unico que lo lleva. */
        public Barril(BlockPos pos, Thing thing, String use) { this(pos, thing, use, 0); }
        /** Con cuanto, si lo mismo va repartido en varios barriles. */
        public net.minecraft.network.chat.Component label() { return count > 0 ? net.minecraft.network.chat.Component.empty().append(thing.name()).append(" ×" + count) : thing.name(); }
        Barril at(BlockPos p) { return new Barril(p, thing, use, count); }
        Barril as(String u) { return new Barril(pos, thing, u, count); }
    }

    static final class Hoja {
        final Map<BlockPos, Pieza> parts = new LinkedHashMap<>();
        int x, step, wide;
        void put(int dx, int y, int dz, String id, String... props) { put(dx, y, dz, block(id, props), ItemStack.EMPTY); }
        void put(int dx, int y, int dz, BlockState s, ItemStack icon) {
            if (s.isAir()) return;
            BlockPos p = new BlockPos(x + dx, y, dz);
            parts.put(p, new Pieza(p, s, icon, step));
            wide = Math.max(wide, x + dx + 1);
        }
    }

    static BlockState block(String id, String... props) {
        Map<List<String>, BlockState> m = BLOCKS.computeIfAbsent(id, k -> new java.util.concurrent.ConcurrentHashMap<>());
        BlockState s = m.get(Arrays.asList(props));
        if (s == null) m.put(List.of(props), s = find(id, props));
        return s;
    }
    /** Los bloques ya buscados: una fabrica pide los mismos miles de veces. */
    private static final Map<String, Map<List<String>, BlockState>> BLOCKS = new java.util.concurrent.ConcurrentHashMap<>();
    private static BlockState find(String id, String... props) {
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        BlockState s = b.defaultBlockState();
        for (int i = 0; i + 1 < props.length; i += 2) {
            Property<?> p = b.getStateDefinition().getProperty(props[i]);
            if (p != null) s = set(s, p, props[i + 1]);
        }
        return s;
    }
    private static <T extends Comparable<T>> BlockState set(BlockState s, Property<T> p, String v) { return p.getValue(v).map(x -> s.setValue(p, x)).orElse(s); }

    /** La linea acomodada, con su edificio si lleva. */
    public static Dibujo draw(List<Solver.Node> nodes, PlanSpec spec) {
        Espacio space = spec.space().sanitized();
        String style = Estilo.clean(spec.style());
        Motor m = Motor.de(spec);
        return Estilo.around(m != null ? m.draw(Estilo.inner(space, style)) : line(nodes, spec, Estilo.inner(space, style)), style, space);
    }
    static String id(BlockState s) { return IDS.computeIfAbsent(s.getBlock(), b -> BuiltInRegistries.BLOCK.getKey(b).toString()); }
    /** Armar el nombre cada vez costaba mas que todo lo demas. */
    private static final Map<Block, String> IDS = new java.util.concurrent.ConcurrentHashMap<>();
    private static Dibujo line(List<Solver.Node> nodes, PlanSpec spec, Espacio space) {
        List<Acomodo.Etapas> steps = new ArrayList<>();
        Map<Solver.Node, Integer> index = new IdentityHashMap<>();
        int room = MAX;
        boolean cut = false;
        for (int i = nodes.size() - 1; i >= 0; i--) {
            Solver.Node n = nodes.get(i);
            if (n.isBase() || n.need.isEmpty()) continue;
            List<Etapa> l = new ArrayList<>();
            Map<ResourceLocation, Integer> left = new HashMap<>(n.need);
            for (ResourceLocation stage : new LinkedHashSet<>(n.stages)) {
                ResourceLocation machine = Solver.machineFor(stage);
                Integer have = left.remove(machine);
                if (have == null) continue;
                Hoja one = new Hoja();
                unit(one, n, stage.toString(), machine.toString());
                if (one.parts.isEmpty()) continue;
                // Un codigo ajeno puede pedir cantidades absurdas
                int many = Math.max(1, have / each(n, machine.toString())), fit = Math.min(many, room / one.parts.size());
                cut |= fit < many;
                room -= fit * one.parts.size();
                if (fit > 0) l.add(new Etapa(stage.toString(), machine.toString(), fit, one.wide));
            }
            if (l.isEmpty()) continue;
            index.put(n, steps.size());
            steps.add(new Acomodo.Etapas(n, l));
        }
        List<int[]> links = new ArrayList<>();
        index.forEach((n, to) -> { for (Solver.Node c : n.children) { Integer from = index.get(c); if (from != null && !from.equals(to)) links.add(new int[]{from, to}); } });
        links.sort(Comparator.<int[]>comparingInt(l -> l[0]).thenComparingInt(l -> l[1]));
        Dibujo d = spec.belts() && !steps.isEmpty() ? Bandas.de(steps, space, cut, spec) : null;
        if (d == null) return Acomodo.de(steps, links, space, cut);
        // Si lo ultimo se hace a mano sin maquina, lo que sale de la linea es para ese paso y no el resultado
        Set<Thing> goal = new HashSet<>();
        for (Solver.Node n : nodes) if (n.want > 0) goal.add(n.thing);
        if (d.barrels.stream().noneMatch(b -> b.use.equals("end") && !goal.contains(b.thing))) return d;
        return new Dibujo(d.parts, d.steps, d.cut, d.gears, d.size, d.floors, d.fits, d.data,
                d.barrels.stream().map(b -> b.use.equals("end") && !goal.contains(b.thing) ? b.as("hand") : b).toList(), d.hand, d.share, d.extra);
    }

    /** many = cuantas veces se repite; wide = lo que ocupa cada una a lo ancho. */
    record Etapa(String stage, String machine, int many, int wide) {}

    /** Cuantas maquinas trae cada unidad: un par de ruedas, una cuadricula completa de ensambladores, o una sola. */
    private static int each(Solver.Node n, String machine) { return switch (machine) { case "create:crushing_wheel" -> 2; case "create:mechanical_crafter" -> slots(n, machine); default -> 1; }; }
    private static int slots(Solver.Node n, String machine) { return Math.max(1, Math.min(MAX, n.need.get(ResourceLocation.parse(machine)) / Math.max(1, n.groups))); }

    /** Pone una unidad en h.x y avanza hasta donde va la que sigue. */
    static void unit(Hoja h, Solver.Node n, String stage, String machine) {
        switch (machine) {
            case "create:mechanical_press", "create:mechanical_mixer" -> {
                boolean basin = !stage.equals("create:pressing"), hot = basin && !n.heat.isEmpty() && !n.heat.equals("none");
                int y = hot ? 1 : 0;
                if (hot) h.put(0, 0, 0, "create:blaze_burner");
                h.put(0, y, 0, basin ? "create:basin" : "create:depot");
                h.put(0, y + 2, 0, machine, "facing", "east");
                h.x++;
            }
            case "create:deployer" -> { h.put(0, 0, 0, "create:depot"); h.put(0, 2, 0, machine, "facing", "down", "axis_along_first", "true"); h.x++; }
            case "create:spout" -> { h.put(0, 0, 0, "create:depot"); h.put(0, 2, 0, machine); h.x++; }
            case "create:mechanical_saw" -> { h.put(0, 0, 0, machine, "facing", "up", "axis_along_first", "true"); h.x++; }
            case "create:crushing_wheel" -> {
                for (int k = 0; k < 3; k += 2) h.put(k + 1, 1, 0, block(machine, "axis", "z"), PlanData.stackOf(ResourceLocation.parse(machine)));
                h.x += 5;
            }
            case "create:mechanical_crafter" -> {
                int slots = slots(n, machine), w = (int) Math.ceil(Math.sqrt(slots));
                boolean[] grid = n.shape;
                if (grid.length > 0) w = n.shapeWide;
                int cells = grid.length > 0 ? grid.length : slots, rows = (cells + w - 1) / w;
                // Con la forma de la receta: el primer renglon va arriba
                for (int i = 0; i < cells; i++) if (grid.length == 0 || grid[i]) h.put(i % w, rows - 1 - i / w, 0, machine, "facing", "north");
                h.x += w + 1;
            }
            case "create:encased_fan" -> {
                Addon.Medio medium = Addon.medium(stage);
                h.put(0, 0, 0, machine, "facing", "south");
                if (medium != null) h.put(0, 0, 1, block(medium.block().toString()), medium.block().equals(medium.item()) ? ItemStack.EMPTY : PlanData.stackOf(medium.item()));
                h.put(0, 0, 2, "create:depot");
                h.x += 2;
            }
            default -> {
                Block b = Block.byItem(BuiltInRegistries.ITEM.get(ResourceLocation.parse(machine)));
                if (b != Blocks.AIR) h.put(0, 0, 0, b.defaultBlockState(), ItemStack.EMPTY);
                h.x += machine.startsWith("create:") ? 1 : 2;
            }
        }
    }

    private static Rotation rotation(Direction look) { return switch (look) { case WEST -> Rotation.CLOCKWISE_90; case NORTH -> Rotation.CLOCKWISE_180; case EAST -> Rotation.COUNTERCLOCKWISE_90; default -> Rotation.NONE; }; }
    public static BlockPos spin(BlockPos p, Direction look) { return p.rotate(rotation(look)); }
    /** Lo gira para que se aleje de quien mira hacia ese lado, y lo pone en su lugar. */
    public static Dibujo turn(Dibujo d, BlockPos at, Direction look) {
        Rotation r = rotation(look);
        // Lo de adentro no se gira: aqui solo sirve para decir que filtro va
        Map<BlockPos, CompoundTag> data = new HashMap<>();
        d.data.forEach((p, t) -> data.put(p.rotate(r).offset(at), t));
        return new Dibujo(d.parts.stream().map(p -> new Pieza(p.pos.rotate(r).offset(at), p.state.rotate(r), p.icon, p.step)).toList(),
                d.steps.stream().map(s -> new Paso(s.thing, s.count, s.sign.rotate(r).offset(at))).toList(), d.cut, d.gears, d.size, d.floors, d.fits, data,
                d.barrels.stream().map(b -> b.at(b.pos.rotate(r).offset(at))).toList(), d.hand, d.share, d.extra);
    }
}
