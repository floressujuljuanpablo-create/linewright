package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** El edificio de una linea: piso, paredes con ventanas y puerta, y techo. Se guarda como "material/nivel"; vacio = sin edificio. */
public final class Estilo {
    private Estilo() {}
    public static final int PISO = 1, PAREDES = 2, TECHO = 3;
    /** Mas bloques que esto ya no se dibujan: la linea sale sin edificio. */
    public static final int MAX = 12_000;
    /** Los nombres se guardan en los planos: no se cambian. */
    private record Material(String floor, String edge, String wall, String pillar, String window, String door) {}
    private static final Map<String, Material> ALL = new LinkedHashMap<>();
    static {
        ALL.put("stone", new Material("minecraft:smooth_stone", "minecraft:stone_bricks", "minecraft:stone_bricks", "minecraft:polished_andesite", "minecraft:glass", "minecraft:spruce_door"));
        ALL.put("wood", new Material("minecraft:spruce_planks", "minecraft:stripped_spruce_log", "minecraft:oak_planks", "minecraft:spruce_log", "minecraft:glass", "minecraft:spruce_door"));
        ALL.put("brick", new Material("minecraft:polished_andesite", "minecraft:bricks", "minecraft:bricks", "minecraft:stone_bricks", "minecraft:glass", "minecraft:oak_door"));
        ALL.put("industrial", new Material("minecraft:smooth_stone", "create:andesite_casing", "create:industrial_iron_block", "create:andesite_casing", "minecraft:glass", "minecraft:dark_oak_door"));
        ALL.put("deepslate", new Material("minecraft:polished_deepslate", "minecraft:deepslate_tiles", "minecraft:deepslate_bricks", "minecraft:polished_deepslate", "minecraft:glass", "minecraft:dark_oak_door"));
    }
    private static final String LIGHT = "minecraft:glowstone";

    public static String material(String s) { int i = s.indexOf('/'); return i < 0 ? "" : s.substring(0, i); }
    public static int level(String s) { int i = s.indexOf('/'); return i < 0 ? 0 : s.charAt(i + 1) - '0'; }
    public static String of(String material, int level) { return clean(material + "/" + level); }
    /** Lo que no se reconoce queda sin edificio. */
    public static String clean(String s) { return s != null && s.matches("[a-z]{1,16}/[1-3]") && ALL.containsKey(material(s)) ? s : ""; }
    /** El que sigue de ese, dando la vuelta por "sin edificio". */
    public static String next(String s) {
        List<String> l = new ArrayList<>(ALL.keySet());
        int i = l.indexOf(material(s)) + 1;
        return i >= l.size() ? "" : of(l.get(i), s.isEmpty() ? PAREDES : level(s));
    }
    public static Block icon(String s) { return Traza.block(ALL.get(material(s)).wall).getBlock(); }

    /** Lo que se come el edificio de cada lado, y de alto. */
    private static int side(int level) { return level == PISO ? 1 : 2; }
    private static int tall(int level) { return level == PISO ? 1 : level == PAREDES ? 2 : 3; }
    /** El espacio que le queda a la linea. */
    static Espacio inner(Espacio e, String style) {
        int v = level(style);
        if (v == 0) return e;
        return new Espacio(less(e.wide(), 2 * side(v)), less(e.deep(), 2 * side(v)), less(e.high(), tall(v)));
    }
    private static int less(int limit, int n) { return limit == 0 ? 0 : Math.max(1, limit - n); }

    /** Pone el edificio alrededor. La linea sube un bloque, para que el piso quede sobre el suelo sin tener que escarbar. */
    static Traza.Dibujo around(Traza.Dibujo d, String style, Espacio limit) {
        int v = level(style);
        if (v == 0 || d.parts().isEmpty()) return d;
        Material m = ALL.get(material(style));
        int s = side(v), wide = d.size().getX() + 2 * s, deep = d.size().getZ() + 2 * s, x1 = wide / 2, x0 = x1 - wide + 1, z1 = deep - 1;
        int top = Math.max(d.size().getY() + 1, 4);                        // hasta donde llega la pared
        long many = (long) wide * deep * (v == TECHO ? 2 : 1) + (v == PISO ? 0 : 2L * (wide + deep) * top);
        if (many > MAX) return d;
        BlockPos by = new BlockPos(0, 1, s);
        Map<BlockPos, BlockState> b = new LinkedHashMap<>();
        Set<BlockPos> busy = new HashSet<>();
        for (Traza.Pieza p : d.parts()) busy.add(p.pos().offset(by));
        for (BlockPos p : d.gears().parts().keySet()) busy.add(p.offset(by));

        // A lo ancho va un numero non de tramos, para que la puerta quede entre dos columnas
        int[] far = far(wide, Math.max(1, (wide - 1) / 6 | 1)), deepFar = far(deep, Math.max(1, Math.round((deep - 1) / 6f)));
        for (int x = x0; x <= x1; x++) for (int z = 0; z <= z1; z++) {
            boolean edge = x == x0 || x == x1 || z == 0 || z == z1;
            // Luz en el piso donde no estorba ninguna maquina
            boolean light = !edge && top(far, x - x0) && top(deepFar, z) && !busy.contains(new BlockPos(x, 1, z));
            b.put(new BlockPos(x, 0, z), Traza.block(light ? LIGHT : edge ? m.edge : m.floor));
        }
        if (v >= PAREDES) {
            for (int x = x0; x <= x1; x++) for (int z : new int[]{0, z1}) column(b, m, x, z, far[x - x0], top);
            for (int z = 1; z < z1; z++) for (int x : new int[]{x0, x1}) column(b, m, x, z, deepFar[z], top);
            // La puerta, al frente y en medio
            int c = (x0 + x1) / 2;
            // Si por ahi entra un eje, la puerta se hace a un lado
            Set<Integer> taken = new HashSet<>();
            for (BlockPos e : d.gears().ends()) if (e.getY() < 3) taken.add(e.getX());
            for (int i = 0, m0 = c; i < wide && (taken.contains(c) || taken.contains(c + 1)); i++) {
                int t = m0 + (i % 2 == 0 ? 1 : -1) * (i / 2 + 1);
                if (t > x0 && t + 1 < x1) c = t;
            }
            for (int i = 0; i < 2; i++) for (int y = 1; y <= 2; y++)
                b.put(new BlockPos(c + i, y, 0), Traza.block(m.door, "facing", "south", "half", y == 1 ? "lower" : "upper", "hinge", i == 0 ? "right" : "left"));
            for (int i = -1; i <= 2; i++) for (int y = 1; y <= 3; y++) if ((i < 0 || i > 1 || y == 3) && far[c + i - x0] > 0) b.put(new BlockPos(c + i, y, 0), Traza.block(m.wall));
        }
        if (v == TECHO) for (int x = x0; x <= x1; x++) for (int z = 0; z <= z1; z++) {
            boolean edge = x == x0 || x == x1 || z == 0 || z == z1;
            b.put(new BlockPos(x, top + 1, z), Traza.block(edge ? m.edge : top(far, x - x0) && top(deepFar, z) ? LIGHT : far[x - x0] >= 2 && deepFar[z] >= 2 ? m.window : m.wall));
        }
        // Por donde entra el giro queda un hueco
        for (BlockPos e : d.gears().ends()) {
            BlockPos p = e.offset(by);
            BlockState at = d.gears().parts().get(e);
            if (at == null) for (Traza.Pieza q : d.parts()) if (q.pos().equals(e)) at = q.state();
            Direction.Axis a = at == null ? null : axis(at);
            for (Direction w : Direction.values()) {
                if (a != null && w.getAxis() != a || w == Direction.DOWN) continue;
                BlockPos q = p.relative(w);
                while (!busy.contains(q) && !b.containsKey(q) && q.getX() >= x0 && q.getX() <= x1 && q.getZ() >= 0 && q.getZ() <= z1 && q.getY() <= top + 1) q = q.relative(w);
                if (b.containsKey(q) && !(b.get(q).getBlock() instanceof net.minecraft.world.level.block.DoorBlock)) b.remove(q);
            }
        }

        List<Traza.Pieza> parts = new ArrayList<>();
        for (Traza.Pieza p : d.parts()) parts.add(new Traza.Pieza(p.pos().offset(by), p.state(), p.icon(), p.step()));
        b.forEach((p, t) -> { if (!t.isAir()) parts.add(new Traza.Pieza(p, t, ItemStack.EMPTY, -1)); });
        parts.sort(Comparator.comparingInt(p -> p.pos().getY()));
        Map<BlockPos, BlockState> gears = new LinkedHashMap<>();
        d.gears().parts().forEach((p, t) -> gears.put(p.offset(by), t));
        Map<BlockPos, CompoundTag> data = new HashMap<>();
        d.data().forEach((p, t) -> {
            CompoundTag c = t.copy();
            if (c.contains("Controller")) { int[] k = c.getIntArray("Controller"); c.put("Controller", new IntArrayTag(new int[]{k[0], k[1] + 1, k[2] + s})); }
            data.put(p.offset(by), c);
        });
        BlockPos size = new BlockPos(wide, v == PISO ? d.size().getY() + 1 : top + (v == TECHO ? 2 : 1), deep);
        boolean fits = d.fits() && (limit.wide() == 0 || wide <= limit.wide()) && (limit.deep() == 0 || deep <= limit.deep()) && (limit.high() == 0 || size.getY() <= limit.high());
        return new Traza.Dibujo(parts, d.steps().stream().map(p -> new Traza.Paso(p.thing(), p.count(), p.sign().offset(by))).toList(), d.cut(),
                new Giro.Red(gears, d.gears().ends().stream().map(p -> p.offset(by)).toList(), d.gears().idle()), size, d.floors().stream().map(y -> y + 1).toList(), fits, data,
                d.barrels().stream().map(p -> new Traza.Barril(p.pos().offset(by), p.thing(), p.use())).toList(), d.hand(), d.share(), d.extra());
    }
    private static Direction.Axis axis(BlockState s) {
        for (var p : s.getProperties()) if (p.getName().equals("axis") && s.getValue(p) instanceof Direction.Axis a && !Traza.id(s).equals("create:gearbox")) return a;
        return null;
    }
    /** Que tan lejos queda cada bloque de la columna mas cercana, con las columnas repartidas parejo. */
    private static int[] far(int length, int bays) {
        int[] f = new int[length];
        Arrays.fill(f, length);
        for (int k = 0; k <= bays; k++) {
            // Desde las dos orillas hacia el centro: los dos lados quedan iguales
            int c = 2 * k <= bays ? Math.round(k * (length - 1f) / bays) : length - 1 - Math.round((bays - k) * (length - 1f) / bays);
            for (int i = 0; i < length; i++) f[i] = Math.min(f[i], Math.abs(i - c));
        }
        return f;
    }
    /** El centro de un tramo; si son dos, el primero. */
    private static boolean top(int[] f, int i) { return i > 0 && i < f.length - 1 && f[i] > f[i - 1] && f[i] >= f[i + 1]; }
    /** Columna, marco o ventana. */
    private static void column(Map<BlockPos, BlockState> b, Material m, int x, int z, int far, int top) {
        for (int y = 1; y <= top; y++) b.put(new BlockPos(x, y, z), Traza.block(far == 0 ? m.pillar : far > 1 && y >= 2 && y < top ? m.window : m.wall));
    }

    /** Cuantos de cada bloque lleva el edificio, de mas a menos; vacio si no trae. */
    public static Map<Block, Integer> count(Traza.Dibujo d) {
        Map<Block, Integer> m = new LinkedHashMap<>();
        for (Traza.Pieza p : d.parts()) if (p.step() < 0 && !(p.state().hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF)
                && p.state().getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER)) m.merge(p.state().getBlock(), 1, Integer::sum);
        List<Map.Entry<Block, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort(Map.Entry.<Block, Integer>comparingByValue().reversed());
        Map<Block, Integer> r = new LinkedHashMap<>();
        for (var e : l) r.put(e.getKey(), e.getValue());
        return r;
    }
}
