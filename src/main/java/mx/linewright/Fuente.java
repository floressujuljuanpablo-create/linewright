package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Lo que hace que la linea trabaje sola: al frente, filas de ruedas hidraulicas grandes sobre un canal de agua, con los engranes que las suben a
 * las rpm del plano; y, si se pide mantener una cantidad, un interruptor en el barril del resultado que avisa por enlace de redstone a un embrague.
 */
final class Fuente {
    /** wheels = ruedas (o motores de ese tipo) puestas, -1 si se pidieron y harian falta demasiadas; keep = cuantas piezas se mantienen, 0 si no se pudo o no se pidio. */
    record Puesto(int wheels, int keep, Motor.Tipo type) { static final Puesto NADA = new Puesto(0, 0, Motor.Tipo.WHEELS); }

    private static final String WHEEL = "create:large_water_wheel";
    private static final int ROWS = 4, WIDE = 48, RPM = 4, Y = 3;

    private final Bandas b;
    /** Para que la punta gire al otro lado: el agua corre al reves. */
    private boolean back;
    private Fuente(Bandas b) { this.b = b; }

    static Puesto de(Bandas b, PlanSpec p) {
        if (!p.source() && p.keep() == 0 || b.ends.isEmpty()) return Puesto.NADA;
        Fuente f = new Fuente(b);
        b.step = -1;
        int keep = p.keep() > 0 ? f.watch(p) : 0;
        Motor.Tipo type = Motor.drive(p.choices());
        int wheels = !p.source() ? 0 : type == Motor.Tipo.WHEELS ? f.wheels(p.rpm(), 0, keep > 0 ? p : null)
                : Motor.attach(b, type, p.rpm(), e -> { if (keep > 0) f.clutch(e, p); else f.shaft(e.getX(), e.getY(), e.getZ(), "z"); });
        if (wheels <= 0 && keep > 0) {
            BlockPos e = b.ends.remove(0);
            b.take(e);
            f.clutch(e, p);
            f.shaft(e.getX(), e.getY(), e.getZ() - 1, "z");
            b.ends.add(0, e.north());
        }
        return new Puesto(wheels, keep, type);
    }

    /** Un motor de puras ruedas: esa cantidad, a esa velocidad, con la punta en 0 1 0. */
    static void motor(Bandas b, int rpm, int many, boolean back) {
        b.ends.add(new BlockPos(0, 1, 0));
        Fuente f = new Fuente(b);
        f.back = back;
        f.wheels(rpm, many, null);
    }
    /** Las ruedas que hagan falta para mover lo que ya esta puesto, conectadas a esa punta. */
    static void motor(Bandas b, BlockPos end, int rpm) {
        b.ends.add(0, end);
        new Fuente(b).wheels(rpm, 0, null);
    }

    private void shaft(int x, int y, int z, String axis) { b.put(x, y, z, "create:shaft", "axis", axis); }
    private void big(int x, int y, int z, String id, String... props) { b.put(x, y, z, Traza.block(id, props), PlanData.stackOf(ResourceLocation.parse(id))); }

    // ---------- pedidos ----------

    /** El barril del resultado con su interruptor y su enlace; devuelve la cantidad que se mantiene, o 0 si no hay barril o no hay lugar. */
    private int watch(PlanSpec p) {
        Traza.Barril end = b.barrels.stream().filter(q -> q.use().equals("end") && q.thing().id().equals(p.target())).findFirst().orElse(null);
        if (end == null) return 0;
        BlockPos at = end.pos();
        for (Direction d : new Direction[]{Direction.NORTH, Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.DOWN, Direction.UP}) {
            BlockPos s = at.relative(d);
            if (s.getY() < 0 || !free(s)) continue;
            for (Direction o : new Direction[]{Direction.UP, Direction.NORTH, Direction.EAST, Direction.WEST, Direction.SOUTH}) {
                BlockPos l = s.relative(o);
                if (o == d.getOpposite() || !free(l)) continue;
                int much = Math.min(p.keep(), 24 * PlanData.stackOf(end.thing().id()).getMaxStackSize());
                boolean wall = d.getAxis().isHorizontal();
                b.put(s.getX(), s.getY(), s.getZ(), "create:stockpile_switch", "facing", (wall ? d.getOpposite() : Direction.NORTH).getName(), "target", wall ? "wall" : d == Direction.UP ? "floor" : "ceiling");
                CompoundTag c = Bandas.only("create:stockpile_switch", end.thing());
                c.putInt("OnAboveAmount", much);
                // Vuelve a arrancar cuando falta una cuarta parte, para que no este prendiendo y apagando
                c.putInt("OffBelowAmount", much - Math.max(1, much / 4));
                b.data(s.getX(), s.getY(), s.getZ(), c);
                link(l, o, false, p);
                return much;
            }
        }
        return 0;
    }
    /** Emisor y receptor se entienden por los mismos dos objetos: el embrague y lo que hace la linea. */
    private void link(BlockPos at, Direction facing, boolean receiver, PlanSpec p) {
        b.put(at.getX(), at.getY(), at.getZ(), "create:redstone_link", "facing", facing.getName(), "receiver", receiver ? "true" : "false");
        CompoundTag c = new CompoundTag();
        c.putString("id", "create:redstone_link");
        c.put("FrequencyFirst", item(ResourceLocation.parse("create:clutch")));
        c.put("FrequencyLast", item(p.target()));
        c.putBoolean("Transmitter", !receiver);
        b.data(at.getX(), at.getY(), at.getZ(), c);
    }
    private static CompoundTag item(ResourceLocation id) { CompoundTag c = new CompoundTag(); c.putString("id", id.toString()); c.putInt("count", 1); return c; }
    private void clutch(BlockPos p, PlanSpec s) {
        b.put(p.getX(), p.getY(), p.getZ(), "create:clutch", "axis", "z");
        link(p.above(), Direction.UP, true, s);
    }
    private boolean free(BlockPos p) { return b.free(p.getX(), p.getY(), p.getZ()); }

    // ---------- ruedas ----------

    /** Las ruedas dan 4 rpm; cada par de engrane grande y chico lo duplica. A diferencia del controlador, esto gira bien hacia donde sea que quede la fabrica. */
    private int wheels(int rpm, int fixed, PlanSpec stops) {
        double each = Energia.capacity(WHEEL) * RPM;
        if (each <= 0) return -1;
        int n = 0;
        while (RPM << n < rpm && n < 6) n++;
        double su = 0;
        for (Traza.Pieza q : b.pieces()) su += Ritmo.impact(BuiltInRegistries.BLOCK.getKey(q.state().getBlock())) * (RPM << n);
        int many = fixed > 0 ? fixed : Math.max(1, (int) Math.ceil(su / each - 1e-6));

        BlockPos e = b.ends.get(0);
        int x = e.getX(), first = x - Math.max(1, n);      // el engrane grande que mueven las ruedas; ellas van de ahi a la izquierda
        boolean alone = b.pieces().isEmpty();
        int left = alone ? first - 4 : Math.min(first - 4, b.box()[0]);
        while ((first - left) * ROWS < many) if (--left < first - WIDE) return -1;
        left = Math.max(left, first - many);
        b.ends.remove(0);
        b.take(e);
        // Dos de pasillo, para poder llenar los barriles del frente
        int z = (alone ? 0 : b.box()[2]) - 6;

        // Los que multiplican: cada eje lleva un engrane chico y uno grande, y va dando la vuelta para no tocar a los demas
        int[][] line = {{Y, z}, {Y + 1, z + 1}, {Y, z + 2}, {Y - 1, z + 1}};
        for (int k = 0; k < n; k++) {
            int[] a = line[k % 4], c = line[(k + 1) % 4];
            big(first + k, a[0], a[1], "create:large_cogwheel", "axis", "x");
            b.put(first + k, c[0], c[1], "create:cogwheel", "axis", "x");
        }
        int y = line[n % 4][0], at = line[n % 4][1];
        if (n == 0) shaft(first, Y, z, "x");
        // De ahi a la punta de la linea
        b.put(x, y, at, "create:gearbox", "axis", "y");
        if (y == e.getY()) at++; else {
            at++;
            b.put(x, y, at, "create:gearbox", "axis", "x");
            for (int q = Math.min(y, e.getY()) + 1; q < Math.max(y, e.getY()); q++) shaft(x, q, at, "y");
            b.put(x, e.getY(), at, "create:gearbox", "axis", "x");
            at++;
        }
        for (; at < e.getZ(); at++) shaft(x, e.getY(), at, "z");
        if (stops != null) clutch(e, stops); else shaft(x, e.getY(), e.getZ(), "z");

        for (int k = 0, put = 0; put < many; k++) {
            int to = z - 4 * k;
            // De una fila a la siguiente, por la punta izquierda. Cada vuelta invierte el giro, asi que el agua corre al reves
            if (k > 0) {
                if (k == 1) b.put(left - 1, Y, z, "create:gearbox", "axis", "y");
                for (int q = to + 1; q < to + 4; q++) shaft(left - 1, Y, q, "z");
                b.put(left - 1, Y, to, "create:gearbox", "axis", "y");
            }
            List<Integer> l = new ArrayList<>();
            // La primera se llena desde los engranes; las demas, desde la punta por la que se unen
            for (int i = 0; i < first - left && put < many; i++, put++) l.add(k == 0 ? first - 1 - i : left + i);
            row(l, to, ((n + k) % 2 == 0) != back ? -1 : 1);
        }
        for (BlockPos p : pool) for (Direction d : Direction.Plane.HORIZONTAL) if (!pool.contains(p.relative(d))) glass(p.getX() + d.getStepX(), p.getZ() + d.getStepZ());
        return many;
    }

    /** Por donde corre el agua de todas las filas: el vidrio va alrededor. */
    private final java.util.Set<BlockPos> pool = new java.util.LinkedHashSet<>();
    /** Una fila de ruedas con su canal. way = hacia donde corre el agua a lo largo de z. El agua se echa a un lado de las ruedas, no debajo: ahi si llega la cubeta. */
    private void row(List<Integer> xs, int z, int way) {
        int a = xs.stream().mapToInt(q -> q).min().orElseThrow(), e = xs.stream().mapToInt(q -> q).max().orElseThrow();
        for (int q = a; q <= e; q++) {
            big(q, Y, z, WHEEL, "axis", "x", "extension", q > a ? "true" : "false");
            for (int d = -2; d <= 1; d++) { stone(q, z + d * way); pool.add(new BlockPos(q, 1, z + d * way)); }
            // Entre dos fuentes la de en medio se llena sola
            if (((q - a) % 2 == 0 || q == e) && b.free(q, 1, z - 2 * way)) b.put(q, 1, z - 2 * way, "minecraft:water");
        }
    }
    private void stone(int x, int z) { if (b.free(x, 0, z)) b.put(x, 0, z, "minecraft:stone_bricks"); }
    private void glass(int x, int z) { if (b.free(x, 1, z)) b.put(x, 1, z, "minecraft:glass"); }
}
