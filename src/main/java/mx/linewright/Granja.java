package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * De donde sale la materia prima: un generador de piedra con taladros y una granja de arboles que tala y replanta sola.
 * Van arriba de la fabrica y llenan el barril de lo suyo. Lo demas (grava, arena, hierro lavado...) son pasos normales.
 */
public final class Granja {
    private Granja() {}
    static final String DRILL = "linewright:picar", TREES = "linewright:talar";
    /** Lo que da un taladro por minuto lo dice Ritmo; una tolva no pasa mas de 150. Lo que da la granja se midio en el juego. */
    static final int DRILLS = 3;
    static final double LOGS = 7.5;
    /** Lugares para arboles. */
    static final int SPOTS = 25;

    /** Receta que se elige para cada material cuando se pide que la fabrica tambien lo haga. */
    public static final Map<ResourceLocation, String> ROUTES = new LinkedHashMap<>();
    /** Los que se replantan solos: sueltan mas de un brote por arbol y crecen de uno en uno. */
    static final List<String> WOOD = List.of("oak", "spruce", "birch", "acacia", "cherry");
    static {
        route("cobblestone", "linewright:materia/cobblestone");
        route("gravel", "linewright:materia/gravel");
        route("sand", "create:crushing/gravel");
        route("flint", "create:milling/gravel");
        route("clay_ball", "create:splashing/sand");
        route("iron_nugget", "create:splashing/gravel");
        route("iron_ingot", "minecraft:iron_ingot_from_nuggets");
        for (String w : WOOD) route(w + "_log", "linewright:materia/" + w + "_log");
    }
    private static void route(String item, String recipe) { ROUTES.put(ResourceLocation.withDefaultNamespace(item), recipe); }

    /** Los materiales de un plano que la fabrica tambien sabria hacer. */
    public static boolean can(Solver.Node n) { return ROUTES.containsKey(n.thing.id()) && !n.thing.isFluid(); }
    static boolean is(Solver.Node n) { return n.type != null && (n.type.toString().equals(DRILL) || n.type.toString().equals(TREES)); }
    private static boolean trees(Solver.Node n) { return n.type.toString().equals(TREES); }

    private static final int RISER = 4, BACK = -2;

    /** Pone todas arriba: at = el barril de cada una. top = hasta donde llega ya el eje que sube; -1 si no hay fabrica debajo. */
    static void build(Bandas b, Map<Solver.Node, BlockPos> at, int rpm, int top, java.util.function.ToIntFunction<Solver.Node> sign) {
        Set<Integer> turns = new TreeSet<>();
        int high = 0;
        for (var e : at.entrySet()) if (!trees(e.getKey())) {
            b.step = sign.applyAsInt(e.getKey());
            int h = Math.max(high, e.getValue().getY() + 3);
            stone(b, e.getValue(), h, e.getKey().need.getOrDefault(ResourceLocation.parse("create:mechanical_drill"), 1), e.getKey());
            b.marks.put(b.step, new BlockPos(8, h + 4, e.getValue().getZ()));
            turns.add(h + 1);
            high = h + 4;
        }
        for (var e : at.entrySet()) if (trees(e.getKey())) {
            b.step = sign.applyAsInt(e.getKey());
            int down = 0;
            while (rpm >> down > 8 && down < 6) down++;
            int h = Math.max(high, e.getValue().getY() + 3) + down + 2;
            trees(b, e.getValue(), h, down, e.getKey());
            b.marks.put(b.step, new BlockPos(e.getValue().getX() + 7, h + 5, e.getValue().getZ()));
            turns.add(h - down - 2);
            high = h + 6;
        }
        b.step = -1;
        int last = turns.stream().mapToInt(i -> i).max().orElse(-1);
        for (int y = top + 1; y <= last; y++) if (b.free(RISER, y, BACK)) if (turns.contains(y) || y == 0) b.put(RISER, y, BACK, "create:gearbox", "axis", "x"); else shaft(b, RISER, y, BACK, "y");
        if (top < 0) { shaft(b, RISER, 0, BACK - 1, "z"); b.ends.add(new BlockPos(RISER, 0, BACK - 1)); }
    }
    private static void shaft(Bandas b, int x, int y, int z, String axis) { b.put(x, y, z, "create:shaft", "axis", axis); }
    private static void chute(Bandas b, BlockPos barrel, int to) { for (int y = barrel.getY() + 1; y < to; y++) b.put(barrel.getX(), y, barrel.getZ(), "create:chute", "facing", "down", "shape", "normal"); }

    /**
     * Celdas de piedra (g) entre lava (l), en fila: la lava corre a la celda y la toca el agua que cae por atras. El taladro la pica y cae a la tolva de abajo.
     * La lava va una capa mas arriba que el agua: quien construya de abajo hacia arriba ya tendra el agua corriendo cuando la ponga.
     */
    private static void stone(Bandas b, BlockPos to, int y, int drills, Solver.Node n) {
        int z = to.getZ(), x0 = RISER + 2, end = x0 + 2 * drills;
        chute(b, to, y);
        b.put(to.getX(), y, z, "minecraft:hopper", "facing", "down");
        for (int x = to.getX() + 1; x <= end; x++) b.put(x, y, z, "minecraft:hopper", "facing", "west");
        for (int x = x0 - 1; x <= end + 1; x++) {
            boolean g = (x - x0) % 2 == 1 && x > x0 && x < end, l = (x - x0) % 2 == 0 && x <= end && x >= x0;
            b.put(x, y - 1, z - 1, "minecraft:stone_bricks");
            if (g) {
                b.put(x, y, z - 2, "minecraft:glass");
                b.put(x, y + 1, z - 2, Traza.block("minecraft:water"), PlanData.stackOf(ResourceLocation.parse("minecraft:water_bucket")));
                b.put(x, y, z - 3, "minecraft:glass");
                b.put(x, y + 1, z - 3, "minecraft:glass");
                b.put(x, y + 1, z + 1, "create:mechanical_drill", "facing", "north");
                b.put(x, y + 2, z, "minecraft:glass");
                b.put(x, y + 2, z - 1, "minecraft:glass");
            } else {
                b.put(x, y, z - 1, "minecraft:stone_bricks");
                b.put(x, y + 1, z - 1, "minecraft:stone_bricks");
                b.put(x, y + 1, z - 2, "minecraft:glass");
                b.put(x, y + 1, z + 1, "minecraft:stone_bricks");
                if (l) {
                    b.put(x, y + 2, z, Traza.block("minecraft:lava"), PlanData.stackOf(ResourceLocation.parse("minecraft:lava_bucket")));
                    b.put(x, y + 2, z - 1, "minecraft:stone_bricks");
                    b.put(x, y + 2, z + 1, "minecraft:stone_bricks");
                } else {
                    b.put(x, y + 1, z, "minecraft:glass");
                    b.put(x, y + 2, z, "minecraft:glass");
                }
            }
        }
        for (int x = RISER; x < end; x++) b.put(x, y + 1, z + 2, "create:cogwheel", "axis", "z");
        for (int q = BACK + 1; q < z + 2; q++) shaft(b, RISER, y + 1, q, "z");
    }

    private static final int[][] TURN = {{0, 0}, {1, 1}, {2, 0}, {1, -1}}, RING = {{5, 0}, {5, 1}, {4, 2}, {4, 3}, {3, 4}, {2, 4}, {1, 5}, {0, 5}};
    /**
     * Un brazo que da vueltas despacio: de un lado la sierra tala lo que ya crecio y del otro el desplegador planta en el hueco. Lo que junta sale por arriba:
     * los troncos a la fabrica, y lo demas y los brotes que sobran (de 64 en 64) a otro barril.
     */
    private static void trees(Bandas b, BlockPos to, int y, int down, Solver.Node n) {
        int x = to.getX() + 7, z = to.getZ();
        Thing log = n.thing, sapling = n.children.get(0).thing;
        // Baja la velocidad: cada par la parte a la mitad, y termina bajo el centro
        int k = (4 - down % 4) % 4, low = y - down - 1;
        int[] c = TURN[k];
        for (int q = BACK + 1; q < z + c[1]; q++) shaft(b, RISER, low - 1, q, "z");
        b.put(RISER, low - 1, z + c[1], "create:gearbox", "axis", "y");
        for (int q = RISER + 1; q < x + c[0]; q++) shaft(b, q, low - 1, z + c[1], "x");
        b.put(x + c[0], low - 1, z + c[1], "create:gearbox", "axis", "z");
        for (int i = 0; i < down; i++) {
            int[] a = TURN[(k + i) % 4], o = TURN[(k + i + 1) % 4];
            b.put(x + a[0], low + i, z + a[1], "create:cogwheel", "axis", "y");
            b.put(x + o[0], low + i, z + o[1], Traza.block("create:large_cogwheel", "axis", "y"), PlanData.stackOf(ResourceLocation.parse("create:large_cogwheel")));
        }
        if (down == 0) shaft(b, x, low, z, "y"); else shaft(b, x, y - 1, z, "y");
        b.put(x, y, z, "create:mechanical_bearing", "facing", "up");
        for (int q = -3; q <= 2; q++) b.put(x + q, y + 1, z, "minecraft:slime_block");
        b.put(x - 4, y + 1, z, "create:mechanical_saw", "facing", "west");
        b.put(x + 3, y + 1, z, "create:deployer", "facing", "east");
        CompoundTag t = Bandas.only("create:deployer", sapling);
        t.putString("Mode", "USE");
        b.data(x + 3, y + 1, z, t);
        for (int d = -1; d <= 1; d += 2) b.put(x, y + 1, z + d, "minecraft:barrel", "facing", "up");
        b.barrels.add(new Traza.Barril(new BlockPos(x, y + 1, z + 1), sapling, "raw"));
        b.put(x, y + 2, z, "create:portable_storage_interface", "facing", "up");
        b.put(x, y + 4, z, "create:portable_storage_interface", "facing", "down");
        out(b, x - 1, y + 4, z, "west", Bandas.only("create:funnel", log), true);
        out(b, x + 1, y + 4, z, "east", Bandas.except("create:funnel", List.of(log, sapling)), true);
        out(b, x, y + 4, z + 1, "south", Bandas.only("create:funnel", sapling), false);
        for (int q = x - 1; q > to.getX(); q--) b.put(q, y + 3, z, "minecraft:hopper", "facing", "west");
        b.put(to.getX(), y + 3, z, "minecraft:hopper", "facing", "down");
        chute(b, to, y + 3);
        b.put(x + 1, y + 3, z, "minecraft:hopper", "facing", "east");
        b.put(x, y + 3, z + 1, "minecraft:hopper", "facing", "east");
        b.put(x + 1, y + 3, z + 1, "minecraft:hopper", "facing", "north");
        b.put(x + 2, y + 3, z, "minecraft:barrel", "facing", "up");
        List<Thing> over = new ArrayList<>(List.of(Thing.of(net.minecraft.world.item.Items.STICK)));
        if (sapling.item() == net.minecraft.world.item.Items.OAK_SAPLING || sapling.item() == net.minecraft.world.item.Items.DARK_OAK_SAPLING) over.add(Thing.of(net.minecraft.world.item.Items.APPLE));
        for (Thing o : over) b.barrels.add(new Traza.Barril(new BlockPos(x + 2, y + 3, z), o, "extra"));
        for (int i = 0; i < 4; i++) for (int[] r : RING) {
            int dx = i % 2 == 0 ? r[0] : -r[0], dz = i < 2 ? r[1] : -r[1];
            // Por ahi pasan las tolvas
            if (dx < 0 && Math.abs(dz) <= 1 || !b.free(x + dx, y, z + dz)) continue;
            b.put(x + dx, y, z + dz, "minecraft:dirt");
        }
        // De noche tambien crecen
        for (int i = 0; i < 4; i++) { int dx = i % 2 == 0 ? 4 : -4, dz = i < 2 ? 4 : -4; b.put(x + dx, y, z + dz, "minecraft:dirt"); b.put(x + dx, y + 1, z + dz, "minecraft:torch"); }
    }
    private static void out(Bandas b, int x, int y, int z, String facing, CompoundTag t, boolean any) {
        b.put(x, y, z, "create:brass_funnel", "facing", facing, "extracting", "true");
        t.putInt("FilterAmount", 64);
        t.putBoolean("UpTo", any);
        b.data(x, y, z, t);
    }
}
