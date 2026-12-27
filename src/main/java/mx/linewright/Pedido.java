package mx.linewright;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.*;

/** Los demas productos de una fabrica que hace varios a la vez. Van entre lo elegido, como una receta de objetos que no existen, para que una version anterior abra al menos el primero. */
public final class Pedido {
    private Pedido() {}
    static final String KEY = "i:linewright:base/";
    /** Contando el primero. */
    public static final int MAX = 8;
    public record Otro(ResourceLocation item, int qty) {}

    public static List<Otro> of(Map<String, String> choices) {
        List<Otro> l = new ArrayList<>();
        for (int i = 0; i < MAX - 1; i++) { Otro o = read(choices.get(KEY + i)); if (o != null) l.add(o); }
        return l;
    }
    static boolean any(Map<String, String> choices) { return choices.keySet().stream().anyMatch(k -> k.startsWith(KEY)); }
    /** "mod:objeto/cantidad"; null si no se entiende o el objeto no existe aqui. */
    static Otro read(String v) {
        int i = v == null ? -1 : v.lastIndexOf('/');
        if (i < 3 || !v.substring(i + 1).matches("[0-9]{1,7}")) return null;
        ResourceLocation id = ResourceLocation.tryParse(v.substring(0, i));
        return id == null || !BuiltInRegistries.ITEM.containsKey(id) || BuiltInRegistries.ITEM.get(id) == Items.AIR ? null : new Otro(id, Math.max(1, Math.min(1_000_000, Integer.parseInt(v.substring(i + 1)))));
    }
    public static void put(Map<String, String> choices, List<Otro> l) {
        choices.keySet().removeIf(k -> k.startsWith(KEY));
        for (int i = 0; i < Math.min(l.size(), MAX - 1); i++) choices.put(KEY + i, l.get(i).item() + "/" + l.get(i).qty());
    }
    /** Todo lo que se pide, el primero al frente. */
    public static Map<Item, Long> all(PlanSpec p) {
        Map<Item, Long> m = new LinkedHashMap<>();
        m.put(BuiltInRegistries.ITEM.get(p.target()), (long) p.qty());
        for (Otro o : of(p.choices())) m.merge(BuiltInRegistries.ITEM.get(o.item()), (long) o.qty(), Long::sum);
        return m;
    }
    /** Varias lineas en una sola fabrica: con el tiempo, el giro y las opciones de la primera. hub = alrededor de un solo almacen. */
    public static PlanSpec join(List<PlanSpec> l, String name, boolean hub) {
        PlanSpec a = l.get(0);
        Map<ResourceLocation, Long> m = new LinkedHashMap<>();
        Map<String, String> c = new LinkedHashMap<>();
        for (PlanSpec p : l) {
            m.merge(p.target(), scaled(p.qty(), p.minutes(), a.minutes()), Long::sum);
            for (Otro o : of(p.choices())) m.merge(o.item(), scaled(o.qty(), p.minutes(), a.minutes()), Long::sum);
            p.choices().forEach((k, v) -> { if (p == a || !k.startsWith("i:linewright:")) c.putIfAbsent(k, v); });
        }
        long first = m.remove(a.target());
        put(c, m.entrySet().stream().map(e -> new Otro(e.getKey(), (int) Math.min(1_000_000, e.getValue()))).toList());
        return new PlanSpec(a.target(), (int) Math.min(1_000_000, first), name, a.minutes(), a.rpm(), l.stream().allMatch(PlanSpec::manual), c, a.space(), a.belts() || hub, a.mini() || hub, l.stream().anyMatch(PlanSpec::source), 0, a.style()).sanitized();
    }
    private static long scaled(int qty, int from, int to) { return Math.max(1, Math.round((double) qty * to / Math.max(1, from))); }
}
