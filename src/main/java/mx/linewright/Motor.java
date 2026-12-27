package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import java.util.*;

/**
 * Un motor solo, sin linea: se pide cuanto estres (SU) tiene que aguantar y de que tipo, y sale armado con su punta para conectar.
 * Se guarda como un plano cualquiera, cuyo objeto es la fuente de giro, con el tipo y los SU como la eleccion de un objeto que no existe:
 * asi se comparte, se construye por capas y se exporta igual que una linea.
 */
public final class Motor {
    private final Tipo type;
    private final int su, rpm;
    /** Lleva un par de engranes iguales antes de la punta, para que gire al otro lado. */
    private boolean flip;
    public Motor(Tipo type, int su, int rpm, boolean flip) { this(type, su, rpm); this.flip = flip; }
    public boolean turned() { return flip; }
    public Motor(Tipo type, int su, int rpm) { this.type = type; this.su = su; this.rpm = rpm; }
    public Tipo type() { return type; }
    public int su() { return su; }
    public int rpm() { return rpm; }

    /** Los nombres se guardan en los planos: no se cambian. max = cuantas fuentes como mucho; base = a cuantas rpm gira cada una. */
    public enum Tipo {
        WHEELS("create:large_water_wheel", 192, 4), WINDMILL("create:windmill_bearing", 16, 16), STEAM("create:steam_engine", 72, 64),
        /** De Create Simulated, que viene con Create Aeronautics. */
        PORTABLE("simulated:red_portable_engine", 48, 32);
        public final ResourceLocation id;
        final int max, base;
        Tipo(String id, int max, int base) { this.id = ResourceLocation.parse(id); this.max = max; this.base = base; }
        public String key() { return name().toLowerCase(Locale.ROOT); }
        /** El motor de vapor da por cada rpm la cuarta parte de su capacidad cuando va a 64. */
        double each() { return Energia.capacity(id.toString()) * (this == STEAM ? 16 : base); }
        /** Si el juego lo tiene. */
        public boolean there() { return BuiltInRegistries.BLOCK.containsKey(id) && each() > 0; }
        /** Lo mas que se arma en un solo motor. */
        public int most() { return (int) Math.min(MAX, Math.floor(each() * max)); }
        static Tipo of(String k) { for (Tipo t : values()) if (t.key().equals(k)) return t; return null; }
    }
    public static final int MAX = 9_999_999;
    static final String KEY = "i:linewright:motor";

    /** El motor de un plano, o null si es una linea normal. */
    public static Motor de(PlanSpec p) {
        String v = p.choices().get(KEY);
        if (v == null || !v.matches("[a-z]{1,16}/[0-9]{1,7}(/r)?")) return null;
        boolean flip = v.endsWith("/r");
        if (flip) v = v.substring(0, v.length() - 2);
        int i = v.indexOf('/');
        Tipo t = Tipo.of(v.substring(0, i));
        return t == null || !t.id.equals(p.target()) ? null : new Motor(t, Math.max(1, Integer.parseInt(v.substring(i + 1))), p.rpm(), flip);
    }
    /** La fuente de giro de un plano que es un motor; null si es una linea. */
    public static ResourceLocation idOf(PlanSpec p) { Motor m = de(p); return m == null ? null : m.type.id; }
    /** El mismo plano, con este motor. */
    public PlanSpec spec(String name, String style) {
        return new PlanSpec(type.id, Math.max(1, units()), name, 10, rpm, false, new LinkedHashMap<>(Map.of(KEY, type.key() + "/" + su + (flip ? "/r" : ""))), Espacio.FREE, false, false, false, 0, style).sanitized();
    }
    public static Tipo first() { for (Tipo t : Tipo.values()) if (t.there()) return t; return null; }

    /** Cuantas fuentes lleva. */
    public int units() { double e = type.each(); return e <= 0 ? 0 : (int) Math.min(type.max, Math.max(1, Math.ceil(su / e - 1e-6))); }
    /** A cuantas rpm gira cada molino: 1, 2, 4, 8 o 16, lo que baste. Los demas siempre van a lo suyo. */
    private int own() {
        if (type != Tipo.WINDMILL) return type.base;
        double c = Energia.capacity(type.id.toString()) * units();
        int r = 1;
        while (r < 16 && r * c < su - 1e-6) r *= 2;
        return r;
    }
    /** Velas de cada molino. */
    public int sails() { return own() * Energia.sailsPerRpm(); }
    /** Los SU que da de verdad. */
    public int gives() { return units() == 0 ? 0 : (int) Math.round(type.each() * units() * own() / type.base); }
    /** Cuantas veces se duplica (o se parte a la mitad, si es negativo) la velocidad con pares de engranes. */
    private int steps() {
        int r = own(), n = 0;
        while (r < rpm && r * 2 <= 256 && !(type == Tipo.WHEELS && n == 6)) { r *= 2; n++; }
        while (r / 2 >= rpm) { r /= 2; n--; }
        return n;
    }
    /** La velocidad de la punta. */
    public int out() { int n = steps(); return n >= 0 ? own() << n : own() >> -n; }

    Traza.Dibujo draw(Espacio space) {
        Bandas b = Bandas.canvas();
        if (units() == 0) return b.plain(null, 0, space);
        build(b);
        if (b.clash != null) com.mojang.logging.LogUtils.getLogger().warn("Linewright: motor overlaps: {}", b.clash);
        return b.plain(Thing.of(BuiltInRegistries.ITEM.get(type.id)), units(), space);
    }
    private void build(Bandas b) {
        switch (type) {
            case WHEELS -> { Fuente.motor(b, out(), units(), flip); b.ends.add(new BlockPos(0, 1, 0)); }
            case WINDMILL -> windmills(b);
            case STEAM -> steam(b);
            case PORTABLE -> portable(b);
        }
    }

    // ---------- piezas ----------

    private static void shaft(Bandas b, int x, int y, int z, String axis) { b.put(x, y, z, "create:shaft", "axis", axis); }
    private static void cog(Bandas b, int x, int y, int z, String axis) { b.put(x, y, z, "create:cogwheel", "axis", axis); }
    private static void large(Bandas b, int x, int y, int z, String axis) { b.put(x, y, z, Traza.block("create:large_cogwheel", "axis", axis), PlanData.stackOf(ResourceLocation.parse("create:large_cogwheel"))); }
    private static void gearbox(Bandas b, int x, int y, int z, String axis) { b.put(x, y, z, "create:gearbox", "axis", axis); }
    private static void fill(Bandas b, int x, int y, int z, String id) { if (b.free(x, y, z)) b.put(x, y, z, id); }

    /** Los pares de engranes que cambian la velocidad, desde `at` hacia `out`; cada uno se recorre un bloque hacia `side`. Termina en la punta. */
    private void gears(Bandas b, BlockPos at, Direction out, Direction side) {
        int n = steps(), k = Math.abs(n);
        String axis = out.getAxis().getName();
        for (int i = 0; i < k; i++) {
            BlockPos a = at.relative(out, i).relative(side, i).above(i % 2), c = at.relative(out, i).relative(side, i + 1).above((i + 1) % 2);
            BlockPos l = n > 0 ? a : c, s = n > 0 ? c : a;
            large(b, l.getX(), l.getY(), l.getZ(), axis);
            cog(b, s.getX(), s.getY(), s.getZ(), axis);
        }
        BlockPos e = at.relative(out, k).relative(side, k).above(k % 2);
        if (flip) {
            cog(b, e.getX(), e.getY(), e.getZ(), axis);
            e = e.relative(side);
            cog(b, e.getX(), e.getY(), e.getZ(), axis);
            e = e.relative(out);
        }
        shaft(b, e.getX(), e.getY(), e.getZ(), axis);
        b.ends.add(e);
    }

    // ---------- molinos ----------

    /** Molinos acostados: las velas giran arriba y todos empujan el mismo eje de abajo. Los engranes grandes en escuadra hacen que ninguno gire al reves. */
    private void windmills(Bandas b) {
        int mills = units(), cols = (int) Math.ceil(Math.sqrt(mills)), rows = (mills + cols - 1) / cols;
        List<int[]> plate = new ArrayList<>();
        int half = (int) Math.ceil(Math.sqrt(sails()));
        for (int x = -half; x <= half; x++) for (int z = -half; z <= half; z++) plate.add(new int[]{x, z});
        plate.sort(Comparator.<int[]>comparingInt(c -> c[0] * c[0] + c[1] * c[1]).thenComparingInt(c -> Math.max(Math.abs(c[0]), Math.abs(c[1]))).thenComparingInt(c -> c[0]).thenComparingInt(c -> c[1]));
        plate = plate.subList(0, sails());
        int far = plate.stream().mapToInt(c -> Math.max(Math.abs(c[0]), Math.abs(c[1]))).max().orElse(0), pitch = Math.max(6, 2 * far + 2);
        int last = pitch * (cols - 1) + 3;
        for (int r = 0, put = 0; r < rows; r++) {
            int z = pitch * r;
            Set<Integer> cogs = new HashSet<>();
            for (int c = 0; c < cols && put < mills; c++, put++) {
                int x = pitch * c;
                large(b, x - 1, 0, z, "x");
                cogs.add(x - 1);
                large(b, x, 1, z, "y");
                b.put(x, 2, z, "create:windmill_bearing", "facing", "up");
                for (int[] s : plate) b.put(x + s[0], 3, z + s[1], "create:sail_frame", "facing", "up");
            }
            int to = rows > 1 ? last : cogs.stream().mapToInt(q -> q).max().orElse(-1);
            if (rows > 1) { large(b, last, 0, z, "x"); large(b, last + 1, 0, z + 1, "z"); }
            for (int x = -1; x <= to; x++) if (!cogs.contains(x) && (rows == 1 || x != last)) shaft(b, x, 0, z, "x");
        }
        if (rows > 1) for (int z = 2; z <= pitch * (rows - 1); z++) if (b.free(last + 1, 0, z)) shaft(b, last + 1, 0, z, "z");
        gears(b, new BlockPos(-2, 0, 0), Direction.WEST, Direction.SOUTH);
    }

    // ---------- vapor ----------

    private static final int BOILER = 9, PITCH = 5;

    /**
     * Calderas de 3 x 3 en fila. Al oeste los motores, en renglones que comparten eje; al este la bomba con su charco de agua, y un brazo que
     * reparte el carbon de un barril. La bomba y el brazo se mueven con sus propias ruedas hidraulicas: si dependieran del vapor nunca arrancaria.
     */
    private void steam(Bandas b) {
        int all = units(), many = (all + BOILER - 1) / BOILER, most = (all + many - 1) / many;
        int rows = (most + 2) / 3, high = Math.max((4 * most + 8) / 9, rows), end = PITCH * (many - 1);
        List<int[]> grid = new ArrayList<>();
        for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) grid.add(new int[]{x, z});
        grid.sort(Comparator.comparingInt(c -> (3 - c[0]) * (3 - c[0]) + (c[1] + 1) * (c[1] + 1)));
        for (int i = 0; i < many; i++) {
            int z = PITCH * i, level = all / many + (i < all % many ? 1 : 0);
            for (int y = 1; y <= high; y++) for (int[] c : grid) b.put(c[0], y, z + c[1], "create:fluid_tank");
            BlockPos arm = new BlockPos(3, 0, z - 1);
            ListTag points = new ListTag();
            points.add(Nucleo.point("create:depot", "TAKE", new BlockPos(5, 0, z - 1).subtract(arm)));
            for (int[] c : grid.subList(0, level)) {
                b.put(c[0], 0, z + c[1], "create:blaze_burner");
                points.add(Nucleo.point("create:blaze_burner", "DEPOSIT", new BlockPos(c[0], 0, z + c[1]).subtract(arm)));
            }
            for (int k = 0; k < level; k++) b.put(-1, 1 + k / 3, z + k % 3, "create:steam_engine", "face", "wall", "facing", "west");

            // El carbon: barril, tolva, deposito y brazo
            b.put(5, 2, z - 1, "minecraft:barrel", "facing", "up");
            b.barrels.add(new Traza.Barril(new BlockPos(5, 2, z - 1), Thing.of(net.minecraft.world.item.Items.COAL), "raw"));
            b.put(5, 1, z - 1, "minecraft:hopper", "facing", "down");
            b.put(5, 0, z - 1, "create:depot");
            b.put(3, 0, z - 1, "create:mechanical_arm", "ceiling", "false");
            CompoundTag c = new CompoundTag();
            c.putString("id", "create:mechanical_arm"); c.put("InteractionPoints", points);
            b.data(3, 0, z - 1, c);
            // El giro que baja al brazo y pasa sobre la bomba
            gearbox(b, 4, 2, z - 1, "x");
            shaft(b, 4, 1, z - 1, "y");
            cog(b, 4, 0, z - 1, "y");
            shaft(b, 4, 2, z, "z");
            cog(b, 4, 2, z + 1, "z");
            if (i < many - 1) { shaft(b, 4, 2, z + 2, "z"); shaft(b, 4, 2, z + 3, "z"); }

            // El agua: tubo abierto sobre tres bloques, dos fuentes y la de en medio que se llena sola
            b.put(3, 1, z, "create:fluid_pipe", "west", "true", "east", "true", "north", "false", "south", "false", "up", "false", "down", "false");
            b.put(4, 1, z, "create:fluid_pipe", "west", "true", "east", "false", "north", "false", "south", "true", "up", "false", "down", "false");
            b.put(4, 1, z + 1, "create:mechanical_pump", "facing", "north");
            b.put(4, 1, z + 2, "create:fluid_pipe", "north", "true", "south", "true", "east", "false", "west", "false", "up", "false", "down", "false");
            for (int x = 3; x <= 5; x++) { b.put(x, 0, z + 3, "minecraft:stone_bricks"); b.put(x, 1, z + 3, "minecraft:water"); }
        }
        for (int i = 0; i < many; i++) {
            int z = PITCH * i;
            fill(b, 2, 1, z + 3, "minecraft:glass"); fill(b, 6, 1, z + 3, "minecraft:glass");
            fill(b, 3, 1, z + 2, "minecraft:glass"); fill(b, 5, 1, z + 2, "minecraft:glass");
            for (int x = 3; x <= 5; x++) fill(b, x, 1, z + 4, "minecraft:glass");
        }
        // Los ejes de los motores; los renglones se unen al frente
        for (int y = 1; y <= rows; y++) {
            for (int z = 0; z <= end + 2; z++) shaft(b, -3, y, z, "z");
            if (rows > 1) cog(b, -3, y, -1, "z"); else shaft(b, -3, y, -1, "z");
        }
        gearbox(b, -3, 1, -2, "y");
        gears(b, new BlockPos(-4, 1, -2), Direction.WEST, Direction.SOUTH);

        // Medio bloque de agua por tick por cada rpm: 10 mB por nivel piden 20 rpm
        int turn = 32;
        while (turn < 20 * most) turn *= 2;
        b.step = 0;
        Fuente.motor(b, new BlockPos(4, 2, -2), turn);
    }

    // ---------- portatiles ----------

    /** Cuantas columnas de motores alcanza un brazo. */
    private static final int REACH = 9;

    /**
     * Dos filas de motores, una a cada lado de una hilera de engranes, cada uno con su canaleta encima. Los brazos, parados sobre los engranes,
     * reparten el combustible de un barril; se mueven con su propia rueda hidraulica, para que arranque solo.
     */
    private void portable(Bandas b) {
        int all = units(), pairs = (all + 1) / 2, arms = (pairs + REACH - 1) / REACH, last = pairs;
        for (int k = 0; k < all; k++) {
            int x = k / 2, z = k % 2 == 0 ? 1 : -1;
            b.put(x, 0, z, type.id.toString(), "facing", z > 0 ? "north" : "south", "lit", "false");
            b.put(x, 1, z, "create:chute", "facing", "down", "shape", "normal");
            // Los que quedan en contra de los demas traen el giro al reves; si no, manda el primero que prenda
            if ((x + (z > 0 ? 0 : 1)) % 2 != 0) {
                CompoundTag c = new CompoundTag();
                c.putString("id", "simulated:portable_engine"); c.putInt("ScrollValue", 1);
                b.data(x, 0, z, c);
            }
        }
        for (int x = -1; x < pairs; x++) cog(b, x, 0, 0, "z");
        Set<Integer> at = new HashSet<>();
        for (int i = 0; i < arms; i++) {
            int from = pairs * i / arms, to = pairs * (i + 1) / arms, x = (from + to - 1) / 2;
            BlockPos arm = new BlockPos(x, 1, 0);
            ListTag points = new ListTag();
            points.add(Nucleo.point("create:depot", "TAKE", new BlockPos(1, 1, 0)));
            for (int k = 2 * from; k < Math.min(all, 2 * to); k++) points.add(Nucleo.point("create:chute", "DEPOSIT", new BlockPos(k / 2, 1, k % 2 == 0 ? 1 : -1).subtract(arm)));
            b.put(x, 1, 0, "create:mechanical_arm", "ceiling", "false");
            CompoundTag c = new CompoundTag();
            c.putString("id", "create:mechanical_arm"); c.put("InteractionPoints", points);
            b.data(x, 1, 0, c);
            b.put(x + 1, 2, 0, "create:depot");
            b.put(x + 1, 3, 0, "minecraft:hopper", "facing", "down");
            b.put(x + 1, 4, 0, "minecraft:barrel", "facing", "up");
            b.barrels.add(new Traza.Barril(new BlockPos(x + 1, 4, 0), Thing.of(net.minecraft.world.item.Items.COAL), "raw"));
            at.add(x);
            last = Math.max(last, x + 2);
        }
        // El brazo es un engrane acostado: una hilera de engranes acostados los mueve a todos
        for (int x = at.stream().mapToInt(q -> q).min().orElse(0); x <= last; x++) if (!at.contains(x)) cog(b, x, 1, 0, "y");
        gearbox(b, last, 2, 0, "x");
        shaft(b, last, 2, -1, "z");
        gears(b, new BlockPos(-1, 0, 1), Direction.SOUTH, Direction.WEST);
        b.step = 0;
        Fuente.motor(b, new BlockPos(last, 2, -2), 64);
    }

    // ---------- combustible ----------

    /** Carbon que quema en una hora: cada quemador o motor portatil gasta uno cada 80 segundos. */
    public int coal() { return coal(type, units()); }
    public static int coal(Tipo t, int units) { return t == Tipo.STEAM || t == Tipo.PORTABLE ? units * 45 : 0; }
    /** Horas que aguanta con sus barriles llenos de carbon; 0 si no lleva. */
    public int hours(int barrels) { return coal() == 0 ? 0 : (int) Math.floor(barrels * 27.0 * 64 / coal()); }

    // ---------- en una linea ----------

    /** Que tipo de motor lleva una linea que trae el suyo. */
    static final String DRIVE = "i:linewright:fuente";
    public static Tipo drive(Map<String, String> choices) {
        Tipo t = Tipo.of(choices.getOrDefault(DRIVE, ""));
        return t == null || !t.there() ? Tipo.WHEELS : t;
    }
    public static void drive(Map<String, String> choices, Tipo t) { if (t == null || t == Tipo.WHEELS) choices.remove(DRIVE); else choices.put(DRIVE, t.key()); }

    /** Lo pone al frente de una linea, a la izquierda de su punta, y lo conecta. Devuelve cuantas fuentes lleva, o -1 si pide demasiado. */
    static int attach(Bandas b, Tipo type, int rpm, java.util.function.Consumer<BlockPos> last) {
        Motor m = new Motor(type, 1, rpm);
        double su = 0;
        for (Traza.Pieza q : b.pieces()) su += Ritmo.impact(BuiltInRegistries.BLOCK.getKey(q.state().getBlock()));
        // La velocidad de la punta de un molino depende de cuantas velas lleva, y eso de lo que pida la linea
        for (int i = 0; i < 4; i++) m = new Motor(type, (int) Math.max(1, Math.ceil(su * m.out() - 1e-6)), rpm);
        if (m.su > type.most()) return -1;

        Bandas c = Bandas.canvas();
        m.flip = m.backwards();
        m.build(c);
        if (c.clash != null) com.mojang.logging.LogUtils.getLogger().warn("Linewright: motor overlaps: {}", c.clash);
        Rotation r = type == Tipo.PORTABLE ? Rotation.COUNTERCLOCKWISE_90 : Rotation.CLOCKWISE_180;
        int front = b.box()[2], far = Integer.MIN_VALUE;
        for (Traza.Pieza p : c.pieces()) far = Math.max(far, p.pos().rotate(r).getZ());
        BlockPos e = b.ends.remove(0), end = c.ends.get(0).rotate(r), by = new BlockPos(e.getX() - 1 - end.getX(), 0, front - 3 - far);
        b.take(e);
        for (Traza.Pieza p : c.pieces()) { BlockPos q = p.pos().rotate(r).offset(by); b.put(q.getX(), q.getY(), q.getZ(), p.state().rotate(r), p.icon()); }
        for (Traza.Barril q : c.barrels) b.barrels.add(new Traza.Barril(q.pos().rotate(r).offset(by), q.thing(), q.use()));
        for (var d : c.data().entrySet()) {
            BlockPos q = d.getKey().rotate(r).offset(by);
            CompoundTag t = d.getValue().copy();
            for (net.minecraft.nbt.Tag k : t.getList("InteractionPoints", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                int[] v = ((CompoundTag) k).getIntArray("Pos");
                BlockPos w = new BlockPos(v[0], v[1], v[2]).rotate(r);
                ((CompoundTag) k).putIntArray("Pos", new int[]{w.getX(), w.getY(), w.getZ()});
            }
            b.data(q.getX(), q.getY(), q.getZ(), t);
        }
        // De la punta del motor a la de la linea
        int x = e.getX(), y = end.getY(), z = end.getZ() + by.getZ();
        gearbox(b, x, y, z++, "y");
        if (y != e.getY()) {
            gearbox(b, x, y, z, "x");
            for (int q = Math.min(y, e.getY()) + 1; q < Math.max(y, e.getY()); q++) shaft(b, x, q, z, "y");
            gearbox(b, x, e.getY(), z++, "x");
        }
        for (; z < e.getZ(); z++) shaft(b, x, e.getY(), z, "z");
        last.accept(e);
        return m.units();
    }
    /** Si la punta gira al reves de como lo necesita una linea. Cada par de engranes lo invierte. Medido en el juego. */
    private boolean backwards() { return (Math.floorMod(steps(), 2) == 0) == BACK.contains(type); }
    private static final Set<Tipo> BACK = Set.of(Tipo.WINDMILL, Tipo.STEAM);

    /** Todo lo que hay que juntar, de mas a menos. */
    public static Map<net.minecraft.world.item.Item, Integer> needs(Traza.Dibujo d) {
        Map<net.minecraft.world.item.Item, Integer> m = new LinkedHashMap<>();
        for (Traza.Pieza p : d.parts()) {
            Block k = p.state().getBlock();
            boolean top = p.state().getValues().entrySet().stream().anyMatch(e -> e.getKey().getName().equals("half") && e.getValue().toString().equalsIgnoreCase("upper"));
            net.minecraft.world.item.Item i = k == Blocks.WATER ? net.minecraft.world.item.Items.WATER_BUCKET : k.asItem();
            if (!top && i != net.minecraft.world.item.Items.AIR) m.merge(i, 1, Integer::sum);
        }
        List<Map.Entry<net.minecraft.world.item.Item, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort(Map.Entry.<net.minecraft.world.item.Item, Integer>comparingByValue().reversed());
        m = new LinkedHashMap<>();
        for (var e : l) m.put(e.getKey(), e.getValue());
        return m;
    }
}
