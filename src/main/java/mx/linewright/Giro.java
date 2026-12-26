package mx.linewright;

import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.simpleRelays.ICogWheel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/**
 * Ejes y engranes para que las maquinas iguales de un paso compartan el giro y solo haya que mover una punta.
 * Trabaja sobre el dibujo sin girar (de frente al sur, cada renglon empieza en la x mas alta). Lo que no se puede unir con certeza se deja sin ejes.
 */
public final class Giro {
    /** parts = lo que se agrega; ends = puntas que se conectan a la fuente; idle = maquinas que quedan sin giro. */
    public record Red(Map<BlockPos, BlockState> parts, List<BlockPos> ends, Set<Block> idle) {}

    private final Map<BlockPos, BlockState> all = new HashMap<>();
    private final Red red = new Red(new LinkedHashMap<>(), new ArrayList<>(), new LinkedHashSet<>());
    private Giro() {}

    public static Red de(Traza.Dibujo d) {
        Giro g = new Giro();
        for (Traza.Pieza p : d.parts()) g.all.put(p.pos(), p.state());
        for (int i = 0; i < d.steps().size(); i++) {
            Map<String, List<BlockPos>> rows = new LinkedHashMap<>();
            for (Traza.Pieza p : d.parts()) {
                if (p.step() != i || !(p.state().getBlock() instanceof IRotate)) continue;
                String m = BuiltInRegistries.BLOCK.getKey(p.state().getBlock()).toString(), at = ":" + p.pos().getY() + ":" + p.pos().getZ();
                String row = switch (m) {
                    case "create:mechanical_press", "create:deployer", "create:mechanical_saw" -> "eje" + at;
                    case "create:mechanical_mixer", "create:millstone" -> "engrane" + at;
                    case "create:encased_fan" -> "ventilador";
                    case "create:crushing_wheel" -> "rueda";
                    case "create:mechanical_crafter" -> "fabricador";
                    default -> null;
                };
                if (row == null) g.red.idle.add(p.state().getBlock()); else rows.computeIfAbsent(row, k -> new ArrayList<>()).add(p.pos());
            }
            rows.forEach((k, l) -> {
                l.sort(Comparator.comparingInt((BlockPos p) -> -p.getX()).thenComparingInt(BlockPos::getY));
                switch (k.split(":")[0]) {
                    case "eje" -> g.split(l, 2, g::shafts);
                    case "engrane" -> g.split(l, 1, g::cogs);
                    case "ventilador" -> g.split(l, 2, g::fans);
                    case "rueda" -> g.wheels(l);
                    default -> g.crafters(l);
                }
            });
        }
        return g.red;
    }

    /** Parte un renglon en donde el hueco es mas grande de lo que se puede unir. */
    private void split(List<BlockPos> l, int reach, java.util.function.Consumer<List<BlockPos>> each) {
        int from = 0;
        for (int i = 1; i <= l.size(); i++) if (i == l.size() || l.get(i - 1).getX() - l.get(i).getX() > reach) { each.accept(l.subList(from, i)); from = i; }
    }
    private static BlockState shaft(String axis) { return Traza.block("create:shaft", "axis", axis); }
    private static BlockState cog(String axis) { return Traza.block("create:cogwheel", "axis", axis); }

    /** Prensa, desplegador y sierra hacia arriba: el eje las cruza a lo largo del renglon, asi que pegadas se pasan el giro. */
    private void shafts(List<BlockPos> l) {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        for (int i = 1; i < l.size(); i++) if (l.get(i - 1).getX() - l.get(i).getX() == 2) m.put(l.get(i).east(), shaft("x"));
        BlockPos end = l.get(0).east();
        m.put(end, shaft("x"));
        join(l, m, end);
    }
    /** Mezcladora y piedra de molino son engranes chicos acostados: pegadas engranan. El primero se mueve con otro engrane. */
    private void cogs(List<BlockPos> l) {
        BlockPos c = l.get(0).east();
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        m.put(c, cog("y"));
        m.put(c.above(), shaft("y"));
        join(l, m, c.above());
    }
    /** El ventilador toma el giro por atras. Un engrane de por medio hace que todos giren, y soplen, hacia el mismo lado. */
    private void fans(List<BlockPos> l) {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        for (int x = l.get(0).getX(); x >= l.get(l.size() - 1).getX(); x--) m.put(new BlockPos(x, l.get(0).getY(), l.get(0).getZ() - 1), cog("z"));
        BlockPos end = l.get(0).north(2);
        m.put(end, shaft("z"));
        join(l, m, end);
    }
    /** Las dos ruedas de un par giran al reves una de la otra: la caja de engranes invierte el giro al atravesarla. */
    private void wheels(List<BlockPos> l) {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        BlockPos end = l.get(0).offset(1, 0, -1);
        for (int x = end.getX(); x >= l.get(l.size() - 1).getX(); x--) m.put(new BlockPos(x, end.getY(), end.getZ()), shaft("x"));
        for (BlockPos p : l) m.put(p.north(), Traza.block("create:gearbox", "axis", "y"));
        boolean pairs = l.size() % 2 == 0;
        for (int i = 0; pairs && i < l.size(); i += 2) pairs = l.get(i).getX() - l.get(i + 1).getX() == 2;
        if (pairs) join(l, m, end); else idle(l);
    }
    /** Los fabricadores son engranes parados: los de una misma cuadricula engranan, y una columna de engranes la une con la que sigue. */
    private void crafters(List<BlockPos> l) {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        Set<BlockPos> left = new LinkedHashSet<>(l);
        List<BlockPos> before = null;
        while (!left.isEmpty()) {
            List<BlockPos> grid = new ArrayList<>(List.of(left.iterator().next()));
            left.remove(grid.get(0));
            for (int i = 0; i < grid.size(); i++) for (Direction d : Direction.values()) if (left.remove(grid.get(i).relative(d))) grid.add(grid.get(i).relative(d));
            if (before != null) {
                int gap = grid.stream().mapToInt(BlockPos::getX).max().orElseThrow() + 1;
                BlockPos a = null, b = null;
                for (BlockPos p : before) for (BlockPos q : grid)
                    if (p.getX() == gap + 1 && q.getX() == gap - 1 && (a == null || Math.abs(p.getY() - q.getY()) < Math.abs(a.getY() - b.getY()))) { a = p; b = q; }
                if (a == null) { idle(l); return; }
                for (int y = Math.min(a.getY(), b.getY()); y <= Math.max(a.getY(), b.getY()); y++) m.put(new BlockPos(gap, y, a.getZ()), cog("z"));
            }
            before = grid;
        }
        BlockPos c = l.get(0).east();
        m.put(c, cog("z"));
        m.put(c.north(), shaft("z"));
        join(l, m, c.north());
    }

    private void idle(List<BlockPos> l) { for (BlockPos p : l) red.idle.add(all.get(p).getBlock()); }

    /** Pone las piezas solo si caben y si, segun el propio Create, el giro que entra por la punta llega a todas las maquinas. */
    private void join(List<BlockPos> machines, Map<BlockPos, BlockState> extra, BlockPos end) {
        if (extra.keySet().stream().anyMatch(all::containsKey)) { idle(machines); return; }
        Map<BlockPos, BlockState> net = new HashMap<>(extra);
        for (BlockPos p : machines) net.put(p, all.get(p));
        List<BlockPos> seen = new ArrayList<>(List.of(end));
        Set<BlockPos> left = new HashSet<>(net.keySet());
        left.remove(end);
        for (int i = 0; i < seen.size(); i++) for (Direction d : Direction.values()) {
            BlockPos p = seen.get(i), q = p.relative(d);
            if (left.contains(q) && turns(p, net.get(p), q, net.get(q), d)) { left.remove(q); seen.add(q); }
        }
        if (!left.isEmpty()) { idle(machines); return; }
        all.putAll(extra);
        red.parts.putAll(extra);
        red.ends.add(end);
    }
    /** La regla de RotationPropagator para piezas pegadas: eje con eje, o dos engranes chicos del mismo eje, lado a lado. */
    private static boolean turns(BlockPos p, BlockState a, BlockPos q, BlockState b, Direction d) {
        if (!(a.getBlock() instanceof IRotate x) || !(b.getBlock() instanceof IRotate y)) return false;
        if (x.hasShaftTowards(null, p, a, d) && y.hasShaftTowards(null, q, b, d.getOpposite())) return true;
        return ICogWheel.isSmallCog(a) && ICogWheel.isSmallCog(b) && x.getRotationAxis(a) == y.getRotationAxis(b) && x.getRotationAxis(a) != d.getAxis();
    }
}
