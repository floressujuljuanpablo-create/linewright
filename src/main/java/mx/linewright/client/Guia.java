package mx.linewright.client;

import mx.linewright.PlanData;
import mx.linewright.Traza;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.*;

/** La guia de la fabrica fantasma: que capa sigue, que bloques pide, y cuales de los que ya estan van mal. */
final class Guia {
    private Guia() {}
    /** OTRO = hay otro bloque; GIRADO = es el bloque pero mira a otro lado; AJUSTE = le falta el filtro, la cantidad o la tapa. */
    enum Mal { OTRO, GIRADO, AJUSTE }
    /** stage = capa de cada pieza, en el orden de parts; now = la que toca, o stages si ya no falta nada; need = lo que falta de esa capa. */
    record Estado(int[] stage, int stages, int now, int done, int all, boolean fluid, Map<BlockPos, Mal> bad, List<Map.Entry<Component, Integer>> need, Equipo.Reparto team) {
        boolean ready() { return now >= stages && bad.isEmpty(); }
    }

    private static Traza.Dibujo of;
    private static Estado last;
    private static long at;

    static Estado look(Traza.Dibujo d) {
        long t = Util.getMillis();
        if (d == of && t - at < 250) return last;
        of = d;
        at = t;
        return last = read(d);
    }

    /** La capa de cada pieza no cambia mientras sea el mismo dibujo. */
    private record Capas(Traza.Dibujo of, int[] stage, int stages, boolean wet) {}
    private static Capas layers;
    private static Capas layers(Traza.Dibujo d) {
        if (layers != null && layers.of == d) return layers;
        TreeSet<Integer> ys = new TreeSet<>();
        boolean wet = false;
        for (Traza.Pieza p : d.parts()) if (fluid(p)) wet = true; else ys.add(p.pos().getY());
        // De abajo hacia arriba; el agua y la lava al final, cuando ya no se tiran
        List<Integer> order = new ArrayList<>(ys);
        int[] stage = new int[d.parts().size()];
        for (int i = 0; i < stage.length; i++) stage[i] = fluid(d.parts().get(i)) ? order.size() : Collections.binarySearch(order, d.parts().get(i).pos().getY());
        return layers = new Capas(d, stage, order.size() + (wet ? 1 : 0), wet);
    }
    /** Lo que ya tiene bien puesto su filtro o su cantidad: leer un bloque por dentro es caro, asi que lo que esta bien se revisa cada tanto y no siempre. */
    private static final Map<BlockPos, BlockEntity> GOOD = new HashMap<>();
    private static int turn;

    private static Estado read(Traza.Dibujo d) {
        var level = Minecraft.getInstance().level;
        if (layers == null || layers.of != d) GOOD.clear();
        Capas c0 = layers(d);
        boolean wet = c0.wet;
        int n = d.parts().size(), stages = c0.stages;
        int[] stage = c0.stage, left = new int[stages], all = new int[stages];
        turn++;
        boolean[] miss = new boolean[n];
        turning = sails(d);
        Map<BlockPos, Mal> bad = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            Traza.Pieza p = d.parts().get(i);
            all[stage[i]]++;
            if (!level.isLoaded(p.pos())) { miss[i] = true; left[stage[i]]++; continue; }
            BlockState now = level.getBlockState(p.pos());
            Mal m = null;
            if (!here(p, now)) {
                miss[i] = true;
                if (!now.canBeReplaced() && !(path(p.state()).equals("belt") && path(now).equals("shaft"))) m = Mal.OTRO;
            } else if (turned(p.state(), now) != null) m = Mal.GIRADO;
            else if (d.data().get(p.pos()) instanceof CompoundTag want) {
                BlockEntity be = level.getBlockEntity(p.pos());
                if (be != null && GOOD.get(p.pos()) == be && (i + turn) % 6 != 0) continue;
                if (set(want, be)) GOOD.put(p.pos(), be); else { m = Mal.AJUSTE; GOOD.remove(p.pos()); }
            }
            if (m != null) bad.put(p.pos(), m);
            if (miss[i] || m == Mal.GIRADO) left[stage[i]]++;
        }
        int now = 0;
        while (now < stages && left[now] == 0) now++;
        Equipo.Reparto team = Equipo.split(d, stage, miss, now);
        Map<String, Map.Entry<Component, Integer>> need = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) if (miss[i] && stage[i] == now && !team.other(i)) {
            Traza.Pieza p = d.parts().get(i);
            if ("upper".equals(value(p.state(), "half"))) continue;       // la puerta es un solo objeto
            // De una banda se pide el conector, no cada bloque
            if (path(p.state()).equals("belt") && !"start".equals(value(p.state(), "part"))) continue;
            Component c = name(p);
            need.merge(c.getString(), Map.entry(c, 1), (a, b) -> Map.entry(a.getKey(), a.getValue() + 1));
        }
        List<Map.Entry<Component, Integer>> l = new ArrayList<>(need.values());
        l.sort(Comparator.comparingInt((Map.Entry<Component, Integer> e) -> e.getValue()).reversed());
        return new Estado(stage, stages, now, now < stages ? all[now] - left[now] : 0, now < stages ? all[now] : 0, wet && now == stages - 1, bad, l, team);
    }

    static Component name(Traza.Pieza p) {
        if (!p.icon().isEmpty()) return p.icon().getHoverName();
        var item = p.state().getBlock().asItem();
        return item == Items.AIR ? p.state().getBlock().getName() : PlanData.stackOf(BuiltInRegistries.ITEM.getKey(item)).getHoverName();
    }
    private static boolean fluid(Traza.Pieza p) { return p.state().liquid(); }
    /** Ya esta puesta, mire a donde mire. El agua cuenta si es una fuente. */
    static boolean here(Traza.Pieza p, BlockState now) { return p.is(now) && (!fluid(p) || now.getFluidState().isSource()) || now.isAir() && turning.contains(p.pos()); }
    /** Las velas de los molinos que ya giran: dejan de ser bloques, pero estan puestas. */
    private static Set<BlockPos> turning = Set.of();
    private static Set<BlockPos> sails(Traza.Dibujo d) {
        List<BlockPos> mills = new ArrayList<>();
        for (Traza.Pieza p : d.parts()) if (path(p.state()).endsWith("_bearing")) mills.add(p.pos());
        if (mills.isEmpty()) return Set.of();
        var level = Minecraft.getInstance().level;
        Set<BlockPos> on = new HashSet<>(), r = new HashSet<>();
        for (BlockPos p : mills) {
            BlockEntity be = level.isLoaded(p) ? level.getBlockEntity(p) : null;
            try { if (be != null && be.saveWithoutMetadata(level.registryAccess()).getBoolean("Running")) on.add(p); } catch (RuntimeException e) { /* sin leerlo, cuenta como parado */ }
        }
        if (on.isEmpty()) return Set.of();
        // Lo que da vueltas en la granja de arboles
        for (Traza.Pieza p : d.parts()) if (Set.of("slime_block", "mechanical_saw", "deployer", "barrel", "portable_storage_interface").contains(path(p.state()))) for (BlockPos m : on) {
            BlockPos q = p.pos().subtract(m);
            if (q.getY() >= 1 && q.getY() <= 2 && Math.abs(q.getX()) + Math.abs(q.getZ()) <= (q.getY() == 1 ? 4 : 0)) r.add(p.pos());
        }
        for (Traza.Pieza p : d.parts()) if (path(p.state()).equals("sail_frame")
                && on.contains(Collections.min(mills, Comparator.comparingDouble(m -> m.above().distSqr(p.pos()))))) r.add(p.pos());
        return r;
    }

    private static String path(BlockState s) { return BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath(); }
    private static String value(BlockState s, String prop) {
        for (Property<?> p : s.getProperties()) if (p.getName().equals(prop)) return text(s, p);
        return null;
    }
    private static <T extends Comparable<T>> String text(BlockState s, Property<T> p) { return p.getName(s.getValue(p)); }

    /** La propiedad que esta distinta y cambia lo que hace el bloque; null si esta bien. */
    static String turned(BlockState want, BlockState now) {
        if (want.getBlock() != now.getBlock() || want == now) return null;
        String id = path(want);
        // A estos les da igual hacia donde miren, o se acomodan solos
        if (Set.of("basin", "blaze_burner", "glowstone", "barrel", "campfire", "soul_campfire", "depot", "mechanical_arm").contains(id)) return null;
        for (String k : List.of("facing", "axis", "axis_along_first", "pointing", "target", "receiver", "extracting", "shape", "open")) {
            String a = value(want, k), b = value(now, k);
            if (a == null || a.equals(b)) continue;
            if (k.equals("facing") && Set.of("mechanical_press", "belt").contains(id) && axis(a) == axis(b)) continue;
            // El embudo de banda se estira y se encoge solo; lo que importa es si mete o saca
            if (k.equals("shape") && !(Set.of("pushing", "pulling").contains(a) && Set.of("pushing", "pulling").contains(b))) continue;
            if (id.endsWith("_trapdoor") && k.equals("facing") && axis(a) == axis(b)) continue;
            if (id.equals("large_water_wheel") && !k.equals("axis")) continue;
            return k;
        }
        return null;
    }
    private static Direction.Axis axis(String d) { Direction x = Direction.byName(d); return x == null ? null : x.getAxis(); }

    /** Trae por dentro lo que pide el plano: filtro, cantidades, frecuencia, tapa, y los ensambladores unidos. */
    private static boolean set(CompoundTag want, BlockEntity be) {
        if (be == null) return true;
        CompoundTag now;
        try { now = be.saveWithoutMetadata(be.getLevel().registryAccess()); } catch (RuntimeException e) { return true; }
        for (String k : List.of("Filter", "FrequencyFirst", "FrequencyLast"))
            if (want.contains(k) && !want.getCompound(k).getString("id").equals(now.getCompound(k).getString("id"))) return false;
        if (want.contains("Filter") && !list(want.getCompound("Filter")).equals(list(now.getCompound("Filter")))) return false;
        boolean gate = want.contains("OnAboveAmount");
        for (String k : List.of("OnAboveAmount", "OffBelowAmount")) if (want.contains(k) && Math.round(now.getFloat(k)) != want.getInt(k)) return false;
        if (!gate && want.contains("FilterAmount") && (now.getInt("FilterAmount") != want.getInt("FilterAmount") || now.getBoolean("UpTo") != want.getBoolean("UpTo"))) return false;
        if (want.getBoolean("Cover") && !now.getBoolean("Cover")) return false;
        if (want.contains("ConnectedInput") && joined(want.getCompound("ConnectedInput")) != joined(now.getCompound("ConnectedInput"))) return false;
        return !want.contains("InteractionPoints") || now.getList("InteractionPoints", Tag.TAG_COMPOUND).size() >= want.getList("InteractionPoints", Tag.TAG_COMPOUND).size();
    }
    /** Lo que trae un filtro de lista: sus objetos y si es de todo menos eso. */
    private static Set<String> list(CompoundTag filter) {
        CompoundTag c = filter.getCompound("components");
        Set<String> l = new HashSet<>();
        for (CompoundTag x : mx.linewright.Bandas.inside(c)) l.add(x.getString("id"));
        if (c.getBoolean("create:filter_items_blacklist")) l.add("!");
        return l;
    }
    private static boolean joined(CompoundTag c) { return !c.isEmpty() && (!c.getBoolean("Controller") || c.getList("Data", Tag.TAG_COMPOUND).size() > 1); }

    /** Que hacer con esa pieza, o null si esta bien. */
    static Component fix(Traza.Pieza p, Mal m) {
        if (m == Mal.OTRO) return Component.translatable("linewright.guia.otro", name(p));
        if (m != Mal.GIRADO) return null;
        String k = turned(p.state(), Minecraft.getInstance().level.getBlockState(p.pos()));
        if (k == null) return null;
        String v = value(p.state(), k);
        return switch (k) {
            case "facing" -> Component.translatable("linewright.guia.mira", Component.translatable("linewright.lado." + v));
            case "axis" -> Component.translatable("linewright.guia.eje", Component.translatable("linewright.eje." + v));
            case "extracting", "shape" -> Component.translatable(v.equals("true") || v.equals("pulling") ? "linewright.guia.saca" : "linewright.guia.mete");
            case "receiver" -> Component.translatable(v.equals("true") ? "linewright.guia.recibe" : "linewright.guia.manda");
            case "open" -> Component.translatable("linewright.guia.abre");
            default -> Component.translatable("linewright.guia.gira");
        };
    }
}
