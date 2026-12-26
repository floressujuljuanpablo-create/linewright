package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.*;

/**
 * Acomoda en el mundo las maquinas de un plano: los pasos en filas, de la materia prima al objeto final, con las maquinas iguales pegadas
 * para que compartan el giro. No traza bandas ni ejes: eso lo decide quien construye. El dibujo mira al sur; turn() lo gira.
 */
public final class Traza {
    private Traza() {}
    public static final int MAX = 1200;
    private static final int WIDE = 20, GAP = 3;

    /** icon = se dibuja como objeto porque el bloque no tiene un modelo que se vea quieto (lava, ruedas trituradoras). */
    public record Pieza(BlockPos pos, BlockState state, ItemStack icon, int step) {
        /** Un deposito puede ser una banda: sirve para lo mismo. */
        public boolean is(BlockState s) {
            return s.is(state.getBlock()) || BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().equals("depot") && BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().equals("belt");
        }
    }
    /** Un paso: lo que hace y donde poner su letrero. */
    public record Paso(Thing thing, long count, BlockPos sign) {}
    public record Dibujo(List<Pieza> parts, List<Paso> steps, boolean cut) {}

    private static final class Hoja {
        final Map<BlockPos, Pieza> parts = new LinkedHashMap<>();
        int x, step, wide, deep, high;
        boolean cut;
        void put(int dx, int y, int dz, String id, String... props) { put(dx, y, dz, block(id, props), ItemStack.EMPTY); }
        void put(int dx, int y, int dz, BlockState s, ItemStack icon) {
            if (s.isAir()) return;
            if (parts.size() >= MAX) { cut = true; return; }
            BlockPos p = new BlockPos(x + dx, y, dz);
            parts.put(p, new Pieza(p, s, icon, step));
            wide = Math.max(wide, x + dx + 1);
            deep = Math.max(deep, dz + 1);
            high = Math.max(high, y + 1);
        }
    }

    private static BlockState block(String id, String... props) {
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        BlockState s = b.defaultBlockState();
        for (int i = 0; i + 1 < props.length; i += 2) {
            Property<?> p = b.getStateDefinition().getProperty(props[i]);
            if (p != null) s = set(s, p, props[i + 1]);
        }
        return s;
    }
    private static <T extends Comparable<T>> BlockState set(BlockState s, Property<T> p, String v) { return p.getValue(v).map(x -> s.setValue(p, x)).orElse(s); }

    public static Dibujo draw(List<Solver.Node> nodes) {
        List<Pieza> l = new ArrayList<>();
        List<Paso> steps = new ArrayList<>();
        List<Integer> row = new ArrayList<>(), ends = new ArrayList<>();
        int x = 0, z = 0, deep = 0;
        boolean cut = false;
        for (int i = nodes.size() - 1; i >= 0; i--) {
            Solver.Node n = nodes.get(i);
            if (n.isBase() || n.need.isEmpty()) continue;
            Hoja h = new Hoja();
            h.step = steps.size();
            Map<ResourceLocation, Integer> left = new HashMap<>(n.need);
            for (ResourceLocation stage : new LinkedHashSet<>(n.stages)) {
                Integer have = left.remove(Solver.machineFor(stage));
                if (have != null) stage(h, n, stage.toString(), Solver.machineFor(stage).toString(), have);
            }
            if (h.parts.isEmpty()) continue;
            if (x > 0 && x + h.wide > WIDE) { ends.add(x - GAP); x = 0; z += deep + 3; deep = 0; }
            // Quien mira al sur tiene la derecha hacia -x: asi los pasos se leen de izquierda a derecha
            for (Pieza p : h.parts.values()) if (l.size() < MAX) l.add(new Pieza(new BlockPos(-x - p.pos.getX(), p.pos.getY(), z + p.pos.getZ()), p.state, p.icon, p.step)); else cut = true;
            steps.add(new Paso(n.thing, n.count, new BlockPos(-x - h.wide / 2, Math.max(4, h.high + 1) + h.step % 2, z)));
            row.add(ends.size());
            x += h.wide + GAP;
            deep = Math.max(deep, h.deep);
            cut |= h.cut;
        }
        ends.add(x - GAP);
        // Cada fila se centra en el punto que se eligio
        l.replaceAll(p -> new Pieza(p.pos.offset(ends.get(row.get(p.step)) / 2, 0, 0), p.state, p.icon, p.step));
        for (int i = 0; i < steps.size(); i++) steps.set(i, new Paso(steps.get(i).thing, steps.get(i).count, steps.get(i).sign.offset(ends.get(row.get(i)) / 2, 0, 0)));
        return new Dibujo(l, steps, cut);
    }

    private static void stage(Hoja h, Solver.Node n, String stage, String machine, int count) {
        if (h.wide > 0) h.x = h.wide + 1;
        if (count > MAX) { count = MAX; h.cut = true; }      // un codigo ajeno puede pedir cantidades absurdas
        switch (machine) {
            case "create:mechanical_press", "create:mechanical_mixer" -> {
                boolean basin = !stage.equals("create:pressing"), hot = basin && !n.heat.isEmpty() && !n.heat.equals("none");
                int y = hot ? 1 : 0;
                for (int i = 0; i < count; i++, h.x++) {
                    if (hot) h.put(0, 0, 0, "create:blaze_burner");
                    h.put(0, y, 0, basin ? "create:basin" : "create:depot");
                    h.put(0, y + 2, 0, machine, "facing", "east");
                }
            }
            case "create:deployer" -> { for (int i = 0; i < count; i++, h.x++) { h.put(0, 0, 0, "create:depot"); h.put(0, 2, 0, machine, "facing", "down", "axis_along_first", "true"); } }
            case "create:spout" -> { for (int i = 0; i < count; i++, h.x++) { h.put(0, 0, 0, "create:depot"); h.put(0, 2, 0, machine); } }
            case "create:mechanical_saw" -> { for (int i = 0; i < count; i++, h.x++) h.put(0, 0, 0, machine, "facing", "up", "axis_along_first", "true"); }
            case "create:crushing_wheel" -> {
                for (int i = 0; i < count / 2; i++, h.x += 5) for (int k = 0; k < 3; k += 2) h.put(k + 1, 1, 0, block(machine, "axis", "z"), PlanData.stackOf(ResourceLocation.parse(machine)));
            }
            case "create:mechanical_crafter" -> {
                int slots = Math.max(1, n.need.get(ResourceLocation.parse(machine)) / Math.max(1, n.groups)), w = (int) Math.ceil(Math.sqrt(slots));
                boolean[] grid = n.shape;
                if (grid.length > 0) w = n.shapeWide;
                int cells = grid.length > 0 ? grid.length : slots, rows = (cells + w - 1) / w;
                // Con la forma de la receta: el primer renglon va arriba
                for (int g = 0; g < Math.max(1, count / slots); g++, h.x += w + 1) for (int i = 0; i < cells; i++) if (grid.length == 0 || grid[i]) h.put(i % w, rows - 1 - i / w, 0, machine, "facing", "north");
            }
            case "create:encased_fan" -> {
                String[] medium = switch (stage) {
                    case "linewright:ventilador_lava" -> new String[]{"minecraft:lava", "minecraft:lava_bucket"};
                    case "create:splashing" -> new String[]{"minecraft:water", "minecraft:water_bucket"};
                    case "linewright:ventilador_fuego" -> new String[]{"minecraft:campfire", ""};
                    case "create:haunting" -> new String[]{"minecraft:soul_campfire", ""};
                    default -> null;
                };
                for (int i = 0; i < count; i++, h.x += 2) {
                    h.put(0, 0, 0, machine, "facing", "south");
                    if (medium != null) h.put(0, 0, 1, block(medium[0]), medium[1].isEmpty() ? ItemStack.EMPTY : PlanData.stackOf(ResourceLocation.parse(medium[1])));
                    h.put(0, 0, 2, "create:depot");
                }
            }
            default -> {
                Block b = Block.byItem(BuiltInRegistries.ITEM.get(ResourceLocation.parse(machine)));
                int gap = machine.startsWith("create:") ? 1 : 2;
                if (b != Blocks.AIR) for (int i = 0; i < count; i++, h.x += gap) h.put(0, 0, 0, b.defaultBlockState(), ItemStack.EMPTY);
            }
        }
    }

    /** Lo gira para que se aleje de quien mira hacia ese lado, y lo pone en su lugar. */
    public static Dibujo turn(Dibujo d, BlockPos at, Direction look) {
        Rotation r = switch (look) { case WEST -> Rotation.CLOCKWISE_90; case NORTH -> Rotation.CLOCKWISE_180; case EAST -> Rotation.COUNTERCLOCKWISE_90; default -> Rotation.NONE; };
        return new Dibujo(d.parts.stream().map(p -> new Pieza(p.pos.rotate(r).offset(at), p.state.rotate(r), p.icon, p.step)).toList(),
                d.steps.stream().map(s -> new Paso(s.thing, s.count, s.sign.rotate(r).offset(at))).toList(), d.cut);
    }
}
