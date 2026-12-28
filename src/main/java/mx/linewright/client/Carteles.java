package mx.linewright.client;

import mx.linewright.PlanData;
import mx.linewright.Traza;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Los letreros del esquema: que se mete en cada barril, donde sale el resultado y donde va el agua o la lava. */
final class Carteles {
    private Carteles() {}
    /** Lo que cabe de ancho en un letrero, y de lejos cuanto se busca que se pueda leer. */
    private static final int WIDTH = 88, SEE = 4;

    static void add(Traza.Dibujo d, Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> data) {
        Set<BlockPos> taken = new HashSet<>(blocks.keySet());
        for (Traza.Pieza p : d.parts()) taken.add(p.pos());
        // Frente a la trampilla de un liquido no va letrero: por ahi entra la cubeta
        for (Traza.Pieza p : d.parts()) if (p.state().getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock) for (Direction f : Direction.Plane.HORIZONTAL) for (int i = 1; i <= 2; i++) taken.add(p.pos().relative(f, i));
        Map<BlockPos, List<Traza.Barril>> at = new LinkedHashMap<>();
        for (Traza.Barril b : d.barrels()) at.computeIfAbsent(b.pos(), k -> new ArrayList<>()).add(b);
        at.forEach((p, l) -> {
            StringBuilder names = new StringBuilder();
            for (Traza.Barril b : l) names.append(names.isEmpty() ? "" : ", ").append(b.thing().name().getString());
            String use = l.get(0).use();
            put(p, "cartel." + use, names.toString(), switch (use) { case "raw", "back" -> "lime"; case "end" -> "yellow"; default -> "light_blue"; }, blocks, data, taken);
        });
        // El canon no pone liquidos: un letrero junto a cada hueco
        for (Traza.Pieza p : d.parts()) {
            if (!(p.state().getBlock() instanceof LiquidBlock) || !p.state().getFluidState().isSource()) continue;
            String bucket = PlanData.stackOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(p.state().getFluidState().getType().getBucket())).getHoverName().getString();
            Direction door = null;
            for (Direction f : Direction.Plane.HORIZONTAL) if (blocks.get(p.pos().relative(f)) instanceof BlockState s && s.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock) door = f;
            BlockPos in = door == null ? null : p.pos().relative(door);
            if (in != null && beside(p.pos(), in, door, bucket, blocks, data, taken)) continue;
            for (Direction f : Direction.values()) {
                BlockState s = blocks.get(p.pos().relative(f));
                if (f != Direction.UP && s != null && s.isSolid() && !(s.getBlock() instanceof net.minecraft.world.level.block.EntityBlock) && !(s.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock)
                        && put(p.pos().relative(f), "cartel.liquido", bucket, "orange", blocks, data, taken, in)) break;
            }
        }
    }

    /** El letrero de un liquido, viendo hacia donde se para uno a echarlo: pegado a lo que haya junto a la trampilla. */
    private static boolean beside(BlockPos wet, BlockPos in, Direction door, String name, Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> data, Set<BlockPos> taken) {
        Direction a = door.getClockWise(), z = door.getCounterClockWise();
        for (BlockPos on : List.of(wet.below(), in.below(), in.relative(a), in.relative(z), wet.above(), in.above(), in.below().relative(a), in.below().relative(z), wet.below().relative(a), wet.below().relative(z), in.above().relative(a), in.above().relative(z))) {
            BlockState s = blocks.get(on);
            BlockPos p = on.relative(door);
            if (s == null || !s.isSolid() || s.getBlock() instanceof LiquidBlock || s.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock || taken.contains(p) || taken.contains(p.relative(door))) continue;
            write(p, door, "cartel.liquido", name, "orange", blocks, data, taken, in);
            return true;
        }
        return false;
    }

    private static boolean put(BlockPos on, String key, String name, String color, Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> data, Set<BlockPos> taken) { return put(on, key, name, color, blocks, data, taken, null); }
    /** En la cara mas despejada. */
    private static boolean put(BlockPos on, String key, String name, String color, Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> data, Set<BlockPos> taken, BlockPos in) {
        BlockState base = blocks.get(on);
        if (base == null || !base.isSolid()) return false;
        Direction best = null;
        // Un barril acostado: del lado de su tapa, que es por donde se abre
        var face = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
        if (base.hasProperty(face) && base.getValue(face).getAxis().isHorizontal() && !taken.contains(on.relative(base.getValue(face)))) best = base.getValue(face);
        int most = best == null ? 0 : SEE + 1;
        for (Direction f : List.of(Direction.SOUTH, Direction.NORTH, Direction.EAST, Direction.WEST)) {
            int free = 0;
            while (free < SEE && !taken.contains(on.relative(f, free + 1))) free++;
            if (free > most) { most = free; best = f; }
        }
        if (best == null) return false;
        write(on.relative(best), best, key, name, color, blocks, data, taken, in);
        return true;
    }

    private static final String[] ARROWS = {"↙", "↓", "↘", "←", "", "→", "↖", "↑", "↗"};
    /** in = la trampilla por donde entra el liquido, para apuntarle con una flecha; null si no hay. */
    private static void write(BlockPos p, Direction best, String key, String name, String color, Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> data, Set<BlockPos> taken, BlockPos in) {
        taken.add(p);
        blocks.put(p, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, best));
        Font font = Minecraft.getInstance().font;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("linewright." + key).copy());
        List<String> l = font.getSplitter().splitLines(name, WIDTH, Style.EMPTY).stream().map(t -> t.getString().strip()).toList();
        int most = in == null ? 3 : 1;
        for (int i = 0; i < l.size() && i < most; i++) lines.add(Component.literal(i == most - 1 && l.size() > most ? l.get(i) + "…" : l.get(i)));
        if (in != null) {
            BlockPos v = in.subtract(p);
            Direction right = best.getCounterClockWise();
            int x = Integer.signum(v.getX() * right.getStepX() + v.getZ() * right.getStepZ()), y = Integer.signum(v.getY());
            String arrow = ARROWS[(y + 1) * 3 + x + 1];
            lines.add(Component.translatable("linewright.cartel.trampilla"));
            lines.add(Component.literal(arrow + "  " + arrow + "  " + arrow));
        }
        while (lines.size() < 4) lines.add(Component.empty());
        ListTag text = new ListTag(), blank = new ListTag();
        for (Component c : lines) { text.add(StringTag.valueOf(json(c))); blank.add(StringTag.valueOf(json(Component.empty()))); }
        CompoundTag t = new CompoundTag(), front = new CompoundTag(), back = new CompoundTag();
        front.put("messages", text); front.putString("color", color); front.putBoolean("has_glowing_text", true);
        back.put("messages", blank); back.putString("color", "black"); back.putBoolean("has_glowing_text", false);
        t.putString("id", "minecraft:sign"); t.put("front_text", front); t.put("back_text", back); t.putBoolean("is_waxed", false);
        data.put(p, t);
    }
    private static String json(Component c) { return Component.Serializer.toJson(c, Minecraft.getInstance().level.registryAccess()); }
}
