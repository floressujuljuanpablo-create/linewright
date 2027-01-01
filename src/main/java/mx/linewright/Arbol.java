package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/**
 * Varias filas (ver Fila) apiladas, sin almacen: la rama mas larga va abajo, y cada una de las otras queda encima de la maquina que la usa y le deja caer lo suyo por un tubo.
 * Lo que usan dos pasos se hace dos veces, cada quien lo suyo: asi nadie le quita material a nadie y no hay nada que apagar.
 * El giro sube por una columna de cajas con cadena al frente, que mueve todas las filas para el mismo lado.
 */
final class Arbol {
    /** Con mas pasos que estos, repetir lo compartido ya no conviene. */
    private static final int MOST = 60;
    private final List<Bandas.Step> steps;
    private final java.util.function.Supplier<Bandas> fresh;
    private final Map<Bandas.Step, Integer> sizes = new IdentityHashMap<>();
    private Arbol(java.util.function.Supplier<Bandas> fresh) { Bandas first = fresh.get(); this.fresh = first::blank; this.steps = first.steps; }

    /** null si algun paso no se sabe poner en una fila. */
    static Bandas best(java.util.function.Supplier<Bandas> fresh, Espacio e) { return best(fresh, e, 1); }
    /** times = cuantas iguales, una junto a otra, para hacer entre todas lo pedido. */
    static Bandas best(java.util.function.Supplier<Bandas> fresh, Espacio e, int times) {
        Arbol a = new Arbol(fresh);
        a.part = 1.0 / times;
        Bandas one = a.one(e);
        if (one == null || times < 2) return one;
        Bandas all = a.repeat(one, times);
        if (all != null) all.fits = all.within(e);
        return all;
    }
    /** Que tanto de lo pedido hace cada una. */
    private double part = 1;
    private Bandas one(Espacio e) {
        Arbol a = this;
        if (!a.knows()) { com.mojang.logging.LogUtils.getLogger().debug("Linewright: rows do not know {}: {}", a.steps.isEmpty() ? "" : a.steps.get(a.steps.size() - 1).node.thing.id(), a.why); return null; }
        Bandas.Step last = a.steps.get(a.steps.size() - 1);
        List<Bandas.Step> main = a.chain(last);
        // Una sola fila
        for (int pad = 0; pad < Fila.PADS; pad++) {
            Bandas b = fresh.get();
            Fila f = new Fila(b, main, true, pad, a.part, 0);
            if (!f.build()) break;
            if (f.sides.stream().anyMatch(s -> s.from() != null)) break;
            if (f.power(null) && b.clash == null) { f.tip(); b.fits = b.within(e); return b; }
        }
        Bandas best = null;
        for (turn = 0; turn < Fila.TURNS && (best == null || turn < 4 && best.size().getY() > Bandas.TALL); turn++) for (int x = -4; x <= 30; x++) {
            Bandas b = a.lay(main, x);
            if (b == null) { a.reasons.merge(a.why, 1, Integer::sum); continue; }
            b.fits = b.within(e);
            if (best == null || b.fits && !best.fits || b.fits == best.fits && b.score() < best.score()) best = b;
        }
        if (best == null) com.mojang.logging.LogUtils.getLogger().debug("Linewright: no stack of rows for {}: {} {}", last.node.thing.id(), a.reasons, main.stream().map(q -> q.kind + (q.kind == Bandas.Kind.CRAFTER ? q.wide + "x" + q.high : "") + "/" + q.in.size()).toList());
        return best;
    }
    private String why = "";
    private final Map<String, Integer> reasons = new TreeMap<>();

    private boolean knows() {
        if (steps.isEmpty()) return false;
        for (Bandas.Step s : steps) {
            boolean last = s.index == steps.size() - 1;
            if (!Fila.knows(s)) { why = s.kind + "/" + s.in.size() + "/" + s.fluids.size() + " " + s.machine; return false; }
            if (s.out.want && !last || steps.stream().anyMatch(q -> q.in.contains(s.out)) == last) { why = "uses"; return false; }
        }
        why = "size " + size(steps.get(steps.size() - 1));
        return size(steps.get(steps.size() - 1)) <= MOST;
    }
    /** Los pasos que lleva hacer esto, contando los que se repiten. */
    private int size(Bandas.Step s) {
        Integer n = sizes.get(s);
        if (n != null) return n;
        int all = 1;
        for (Bandas.Net i : s.in) if (Fila.made(i)) all = Math.min(1000, all + size(steps.get(i.from)));
        sizes.put(s, all);
        return all;
    }
    /** La fila que termina en ese paso: hacia atras, siempre por la rama mas larga de las que pueden llegar por abajo. */
    private List<Bandas.Step> chain(Bandas.Step s) {
        LinkedList<Bandas.Step> l = new LinkedList<>();
        while (s != null) {
            l.addFirst(s);
            Bandas.Net best = null;
            for (Bandas.Net n : s.in) if (Fila.made(n) && !(s.kind == Bandas.Kind.DEPLOYER && n != s.in.get(0)) && !(s.kind == Bandas.Kind.CRAFTER && !Fila.enters(s, n)) && (best == null || size(steps.get(n.from)) > size(steps.get(best.from)))) best = n;
            s = best == null ? null : steps.get(best.from);
        }
        return new ArrayList<>(l);
    }

    // ---------- apilar ----------

    private record Punta(int x, int y, int z) {}
    private Bandas b;
    private List<Punta> tips;
    private int column, turn;

    /** Todo el arreglo con la columna de giro en ese lugar; null si algo no cabe. */
    private Bandas lay(List<Bandas.Step> main, int x) {
        b = fresh.get();
        tips = new ArrayList<>();
        column = x;
        for (int pad = 0; pad < Fila.PADS; pad++) {
            Hecha r = row(main, true, pad, part, x, false);
            Bandas one = r.sheet;
            Fila f = r.f;
            if (!r.built) { why = "row"; return null; }
            if (!r.turns || one.clash != null) { why = one.clash == null ? "main row, no way to drive it" : one.clash; continue; }
            merge(one, 0, 0, 0);
            tips.add(new Punta(x, 0, 0));
            if (!children(f, 0, 0, 0)) return null;
            return column() ? b : null;
        }
        return null;
    }
    /** Una fila ya armada; turns = si el giro entra por ese lugar. La misma se prueba en muchas alturas y con muchas columnas: se arma una vez. */
    private record Hecha(Fila f, Bandas sheet, boolean built, boolean turns) {}
    private record Cual(Bandas.Step last, boolean root, int pad, double part, int turn, int at, boolean floor) {}
    private final Map<Cual, Hecha> made = new HashMap<>();
    private final Map<Cual, Optional<Fila>> ends = new HashMap<>();
    private Hecha row(List<Bandas.Step> l, boolean root, int pad, double part, int at, boolean floor) {
        return made.computeIfAbsent(new Cual(l.get(l.size() - 1), root, pad, part, turn, at, floor), k -> {
            Bandas one = fresh.get();
            Fila f = new Fila(one, l, root, pad, part, turn);
            boolean ok = f.build(), turns = ok && f.power(at);
            if (turns && floor && one.clash == null) f.floor();
            return new Hecha(f, one, ok, turns);
        });
    }
    /** Donde termina una fila, que no depende de por donde le entre el giro; null si no se puede armar. */
    private Fila ends(List<Bandas.Step> l, int pad, double part) {
        return ends.computeIfAbsent(new Cual(l.get(l.size() - 1), false, pad, part, turn, 0, false), k -> {
            Fila f = new Fila(fresh.get(), l, false, pad, part, turn);
            return f.build() ? Optional.of(f) : Optional.empty();
        }).orElse(null);
    }
    private boolean children(Fila f, int dx, int dy, int dz) {
        for (Fila.Lado s : f.sides.stream().filter(q -> q.from() != null).sorted(Comparator.comparingInt((Fila.Lado q) -> q.x()).thenComparingInt(q -> turn % 2 == 0 ? -size(q.from()) : size(q.from()))).toList())
            if (!child(s, s.x() + dx, s.y() + dy, s.z() + dz)) return false;
        return true;
    }
    /** Pone la fila que llena ese barril: lo mas abajo que se pueda. */
    private boolean child(Fila.Lado s, int x, int y, int z) {
        List<Bandas.Step> l = chain(s.from());
        int high = b.size().getY();
        for (int h = 0; h <= high + 3; h++) for (int pad = 0; pad < Fila.PADS; pad++) {
            Fila f = ends(l, pad, s.part());
            if (f == null) { why = "row"; return false; }
            int dx = x - f.endX;
            if (h + f.endY < y) continue;
            Hecha r = row(l, false, pad, s.part(), column - dx, h > 0);
            f = r.f;
            Bandas one = r.sheet;
            if (!r.turns) { why = "no way to drive a row"; continue; }
            if (one.clash != null) { why = one.clash; continue; }
            if (!fits(one, dx, h, z)) { why = "no room for " + s.from().node.thing.id(); continue; }
            boolean ok = true;
            for (int q = y + 1; q <= h + f.endY && ok; q++) ok = b.free(x, q, z) && (q == h + f.endY || one.free(x - dx, q - h, 0));
            if (!ok) { why = "no room for the chute"; continue; }
            merge(one, dx, h, z);
            b.step = s.from().index;
            for (int q = y + 1; q <= h + f.endY; q++) b.put(x, q, z, "create:chute", "facing", "down", "shape", "normal");
            tips.add(new Punta(column, h, z));
            return children(f, dx, h, z);
        }
        return false;
    }
    private boolean column() {
        int z = tips.stream().mapToInt(Punta::z).min().orElse(0) - 2, top = tips.stream().mapToInt(Punta::y).max().orElse(0);
        b.step = -1;
        for (int y = 0; y <= top; y++) {
            if (!b.free(column, y, z)) { why = "no room for the drive column"; return false; }
            b.put(column, y, z, "create:encased_chain_drive", "axis", "z", "axis_along_first", "false", "part", top == 0 ? "none" : y == 0 ? "start" : y == top ? "end" : "middle");
        }
        for (Punta t : tips) for (int q = z + 1; q <= t.z - 2; q++) {
            if (!b.free(column, t.y, q)) { why = "no room for a drive shaft"; return false; }
            b.put(column, t.y, q, "create:shaft", "axis", "z");
        }
        // Lo que la columna o sus ejes moverian sin querer
        for (int y = 0; y <= top; y++) { BlockPos p = new BlockPos(column, y, z); if (touches(b.piece(p), p.south()) && tips.stream().noneMatch(t -> t.y == p.getY())) { why = "the drive column moves something else"; return false; } }
        for (Punta t : tips) for (int q = z + 1; q <= t.z - 2; q++) for (Direction d : List.of(Direction.UP, Direction.DOWN, Direction.EAST, Direction.WEST)) if (touches(b.piece(new BlockPos(column, t.y, q)), new BlockPos(column, t.y, q).relative(d))) { why = "a drive shaft moves something else"; return false; }
        if (!b.free(column, 0, z - 1)) return false;
        b.put(column, 0, z - 1, "create:shaft", "axis", "z");
        b.ends.add(new BlockPos(column, 0, z - 1));
        return b.clash == null;
    }
    private boolean touches(Traza.Pieza a, BlockPos p) {
        Traza.Pieza o = b.piece(p);
        return a != null && o != null && drives(a.state(), o.state(), Direction.fromDelta(p.getX() - a.pos().getX(), p.getY() - a.pos().getY(), p.getZ() - a.pos().getZ()));
    }

    /** Las mismas filas varias veces, unidas al frente con cajas de cadena: una sola punta mueve todas. */
    private Bandas repeat(Bandas one, int times) {
        b = fresh.get();
        BlockPos end = one.ends.get(0);
        one.ends.clear();
        int[] box = one.box();
        int wide = box[3] - box[0] + 1, step = Math.max(1, wide / 2);
        List<Integer> at = new ArrayList<>();
        for (int i = 0, x = 0; i < times; i++, x += step) {
            while (i > 0 && !fits(one, x, 0, 0)) if (++x > 4 * wide * times + 20) return null;
            // merge ajusta las bandas de la copia: cada vez se usa otra
            merge(copy(one), x, 0, 0);
            at.add(x + end.getX());
        }
        b.step = -1;
        int z = box[2] - 1, first = at.get(0), last = at.get(at.size() - 1);
        for (int x : at) for (int q = z + 1; q < end.getZ(); q++) b.put(x, 0, q, "create:shaft", "axis", "z");
        for (int x = first; x <= last; x++) b.put(x, 0, z, "create:encased_chain_drive", "axis", "z", "axis_along_first", "true", "part", x == first ? "start" : x == last ? "end" : "middle");
        int mid = at.get(at.size() / 2);
        b.put(mid, 0, z - 1, "create:shaft", "axis", "z");
        b.ends.add(new BlockPos(mid, 0, z - 1));
        for (int x = first; x <= last; x++) { BlockPos p = new BlockPos(x, 0, z); if (touches(b.piece(p), p.south()) && !at.contains(x)) return null; }
        return b.clash == null ? b : null;
    }
    private Bandas copy(Bandas one) {
        Bandas c = fresh.get();
        for (Traza.Pieza p : one.pieces()) { c.step = p.step(); c.put(p.pos().getX(), p.pos().getY(), p.pos().getZ(), p.state(), p.icon()); }
        one.data().forEach((p, t) -> c.data(p.getX(), p.getY(), p.getZ(), t.copy()));
        c.barrels.addAll(one.barrels); c.marks.putAll(one.marks); c.air.addAll(one.air);
        return c;
    }
    private void merge(Bandas one, int dx, int dy, int dz) {
        BlockPos by = new BlockPos(dx, dy, dz);
        for (Traza.Pieza p : one.pieces()) { b.step = p.step(); BlockPos q = p.pos().offset(by); b.put(q.getX(), q.getY(), q.getZ(), p.state(), p.icon()); }
        one.data().forEach((p, own) -> {
            CompoundTag t = own.copy();     // la misma fila se pone varias veces
            if (t.contains("Controller")) { int[] c = t.getIntArray("Controller"); t.put("Controller", new IntArrayTag(new int[]{c[0] + dx, c[1] + dy, c[2] + dz})); }
            BlockPos q = p.offset(by);
            b.data(q.getX(), q.getY(), q.getZ(), t);
        });
        for (BlockPos p : one.air) b.air.add(p.offset(by));
        for (Traza.Barril q : one.barrels) b.barrels.add(q.at(q.pos().offset(by)));
        one.marks.forEach((i, p) -> b.marks.putIfAbsent(i, p.offset(by)));
    }
    /** Que no se encime con lo que ya esta, ni lo mueva, ni le quite cosas. */
    private boolean fits(Bandas one, int dx, int dy, int dz) {
        for (Traza.Pieza p : one.pieces()) {
            BlockPos q = p.pos().offset(dx, dy, dz);
            if (!b.free(q.getX(), q.getY(), q.getZ())) return false;
            for (Direction d : Direction.values()) {
                Traza.Pieza o = b.piece(q.relative(d));
                if (o == null) continue;
                if (drives(p.state(), o.state(), d) || d == Direction.DOWN && takes(o.state(), p.state()) || d == Direction.UP && takes(p.state(), o.state())) return false;
            }
        }
        for (BlockPos p : one.air) if (b.piece(p.offset(dx, dy, dz)) != null) return false;
        return true;
    }
    /** low jala por arriba lo que tenga high, o high le deja caer algo; o a lo de abajo le estorba tener algo encima. */
    private static boolean takes(BlockState low, BlockState high) { return holds(low) && holds(high); }
    private static boolean holds(BlockState s) {
        String k = Traza.id(s);
        return k.endsWith("hopper") || k.endsWith("chute") || k.endsWith("barrel") || k.endsWith("funnel") || switch (k) { case "create:depot", "create:belt", "create:basin", "create:millstone", "create:mechanical_saw", "create:mechanical_crafter", "create:deployer" -> true; default -> false; };
    }

    // ---------- que mueve a que ----------

    /** Si una pieza le pasa giro a la que tiene junto, en esa direccion. */
    static boolean drives(BlockState a, BlockState b, Direction d) {
        if (shaft(a, d) && shaft(b, d.getOpposite())) return true;
        Direction.Axis x = cog(a), y = cog(b);
        if (x != null && x == y && d.getAxis() != x) return true;
        return Traza.id(a).equals("create:encased_chain_drive") && a.getBlock() == b.getBlock() && axis(a) == axis(b) && d.getAxis() != axis(a);
    }
    private static Direction.Axis axis(BlockState s) { return s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS); }
    private static Direction facing(BlockState s) { return s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING); }
    private static Direction flat(BlockState s) { return s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING); }
    private static Direction.Axis cog(BlockState s) {
        return switch (Traza.id(s)) {
            case "create:cogwheel" -> axis(s);
            case "create:mechanical_mixer", "create:millstone" -> Direction.Axis.Y;
            case "create:mechanical_crafter" -> flat(s).getAxis();
            default -> null;
        };
    }
    private static final Map<BlockState, Boolean> MIDDLE = new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean shaft(BlockState s, Direction d) {
        return switch (Traza.id(s)) {
            case "create:shaft", "create:cogwheel", "create:crushing_wheel", "create:encased_chain_drive" -> axis(s) == d.getAxis();
            case "create:gearbox" -> axis(s) != d.getAxis();
            case "create:mechanical_press" -> flat(s).getAxis() == d.getAxis();
            case "create:encased_fan" -> facing(s).getOpposite() == d;
            case "create:millstone" -> d == Direction.DOWN;
            case "create:belt" -> d.getAxis() == flat(s).getClockWise().getAxis() && !MIDDLE.computeIfAbsent(s, k -> k.toString().contains("part=middle"));
            case "create:mechanical_saw" -> d.getAxis() == Direction.Axis.Z;
            case "create:deployer" -> d.getAxis() == Direction.Axis.X;
            default -> false;
        };
    }
}
