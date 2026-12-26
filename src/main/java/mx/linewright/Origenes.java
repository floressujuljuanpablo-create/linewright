package mx.linewright;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * De donde sale lo que no se fabrica: minar, animales, cofres, comercio, cultivos...
 * Los datos (assets/linewright/origenes.json) se sacaron de los botines, la generacion del mundo y el comercio
 * de vanilla, Create y varios addons con la herramienta GenOrigenes; las notas a mano cubren lo que ningun archivo dice.
 * Lo que depende de un mod que no esta instalado se ignora.
 */
public final class Origenes {
    private Origenes() {}
    /** Orden en que conviene contarlo y lo que cuesta conseguirlo asi. */
    private static final Map<String, Double> KINDS = new LinkedHashMap<>();
    static {
        Object[][] k = {{"note", 20.0}, {"mine", 8.0}, {"mob", 15.0}, {"shear", 15.0}, {"knifemob", 15.0}, {"ravage", 60.0}, {"salvage", 80.0}, {"grow", 6.0}, {"break", 15.0}, {"knifeblock", 10.0}, {"unico", 40.0}, {"fish", 40.0}, {"barter", 40.0},
                {"trade", 60.0}, {"wander", 100.0}, {"arch", 300.0}, {"chest", 300.0}, {"struct", 200.0}, {"gift", 300.0}, {"table", 300.0}};
        for (Object[] o : k) KINDS.put((String) o[0], (Double) o[1]);
    }
    private static Map<String, List<String[]>> data;

    private static Map<String, List<String[]>> data() {
        if (data != null) return data;
        Map<String, List<String[]>> m = new HashMap<>();
        try (var in = Origenes.class.getResourceAsStream("/assets/linewright/origenes.json")) {
            JsonObject o = JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8)).getAsJsonObject();
            for (var e : o.entrySet()) {
                List<String[]> l = new ArrayList<>();
                for (JsonElement s : (JsonArray) e.getValue()) { String[] p = usable(s.getAsString()); if (p != null) l.add(p); }
                if (l.isEmpty()) continue;
                List<String> order = new ArrayList<>(KINDS.keySet());
                l.sort(Comparator.comparingInt(a -> order.indexOf(a[0]) * 10 + (a[0].equals("mine") ? (a[2].isEmpty() ? 0 : 3) + (a[4].isEmpty() ? 1 : 0) : 0)));
                m.put(e.getKey(), l);
            }
        } catch (Exception e) { com.mojang.logging.LogUtils.getLogger().warn("linewright: no se pudo leer origenes.json", e); }
        return data = m;
    }

    /** El renglon ya partido, o null si depende de un mod, bloque, mob o aldeano que aqui no existe. */
    private static String[] usable(String s) {
        if (s.startsWith("@")) {
            String need = s.substring(1, s.indexOf('|'));
            if (need.contains(":") ? !BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(need)) : !ModList.get().isLoaded(need)) return null;
            s = s.substring(s.indexOf('|') + 1);
        }
        String[] p = s.split("\\|", -1);
        ResourceLocation id = p.length > 1 ? ResourceLocation.tryParse(p[1]) : null;
        boolean ok = switch (p[0]) {
            case "mine", "break", "grow", "knifeblock" -> BuiltInRegistries.BLOCK.containsKey(id);
            case "mob", "shear", "knifemob", "ravage", "salvage" -> BuiltInRegistries.ENTITY_TYPE.containsKey(id);
            case "trade" -> BuiltInRegistries.VILLAGER_PROFESSION.containsKey(id);
            default -> true;
        };
        return ok ? p : null;
    }

    /** Lo que tiene receta en este mundo: ahi ya no aplica la nota de "no se puede conseguir". */
    private static Set<Thing> made = Set.of();
    static void made(Set<Thing> s) { made = Set.copyOf(s); }
    private static List<String[]> of(Thing t) {
        List<String[]> l = data().getOrDefault((t.isFluid() ? "fluid:" : "") + t.id(), List.of());
        return made.contains(t) ? l.stream().filter(s -> !(s[0].equals("note") && s[1].equals("apagado"))).toList() : l;
    }
    public static boolean has(Thing t) { return !of(t).isEmpty(); }
    /** Se recoge del mundo picando un bloque que se genera solo, sin Silk Touch ni tijeras. */
    static boolean mined(Thing t) { return of(t).stream().anyMatch(s -> s[0].equals("mine") && s[2].isEmpty()); }
    public static double cost(Thing t) {
        double c = 400;
        // Son otro objeto que ya se fabrico y se dejo cambiar: no son materia prima barata
        for (String[] s : of(t)) if (s[0].equals("note") && Set.of("oxidado", "yunque", "apagado", "creativo", "interno", "incompleto", "encasar", "no_recoge", "singularidad").contains(s[1])) return 400;
        for (String[] s : of(t)) c = Math.min(c, KINDS.getOrDefault(s[0], 300.0));
        return t.isFluid() ? c / 1000 : c;
    }

    /** Para la revision de desarrollo: solo se conoce por cofres, comercio y cosas asi. */
    static boolean weak(Thing t) { return of(t).stream().noneMatch(s -> Set.of("note", "mine", "mob", "shear", "knifemob", "grow", "ravage", "salvage", "knifeblock").contains(s[0])); }

    /** Todas las formas conocidas de conseguirlo, una por renglon, la mas practica primero. */
    public static List<Component> lines(Thing t) { return lines(t, 6); }
    /** La forma mas practica, corta para que quepa en el cuadro. */
    public static Component first(Thing t) {
        List<String[]> all = of(t);
        if (!all.isEmpty() && all.get(0)[0].equals("mine")) {
            // "Iron Ore · Y 16": sin repetir la version deepslate ni los biomas, que van en el tooltip
            String[] s = all.stream().filter(x -> x[0].equals("mine") && x[2].equals(all.get(0)[2]) && !x[1].contains("deepslate")).findFirst().orElse(all.get(0));
            MutableComponent r = Component.translatable(s[2].isEmpty() ? "linewright.origen.mine" : "linewright.origen.mine_" + s[2], name(s));
            if (!s[4].isEmpty()) r.append(" · Y " + (s[6].isEmpty() ? Component.translatable("linewright.origen.rango", s[4], s[5]).getString() : s[6]));
            if (!s[3].contains("overworld")) r.append(" · ").append(Component.translatable("linewright.dim." + s[3].split(",")[0]));
            return r;
        }
        List<Component> l = lines(t, 2); return l.isEmpty() ? null : l.get(0);
    }

    private static List<Component> lines(Thing t, int names) {
        LinkedHashMap<String, List<String[]>> groups = new LinkedHashMap<>();
        for (String[] s : of(t)) groups.computeIfAbsent(switch (s[0]) {
            case "mine" -> "mine|" + String.join("|", Arrays.copyOfRange(s, 2, s.length));
            case "break", "grow" -> s[0] + "|" + s[2];
            case "note" -> "note|" + s[1];
            default -> s[0];
        }, k -> new ArrayList<>()).add(s);
        List<Component> out = new ArrayList<>();
        groups.forEach((k, l) -> out.add(line(l, names)));
        return out;
    }

    private static Component line(List<String[]> l, int names) {
        String[] s = l.get(0);
        LinkedHashMap<String, Component> what = new LinkedHashMap<>();
        for (String[] x : l) { Component c = name(x); what.putIfAbsent(c.getString(), c); }
        MutableComponent list = Component.empty();
        int i = 0;
        for (Component c : what.values()) {
            if (i == names) { list.append(" +" + (what.size() - names)); break; }
            if (i++ > 0) list.append(", ");
            list.append(c);
        }
        String key = "linewright.origen." + s[0];
        MutableComponent r = s[0].equals("note") ? Component.translatable("linewright.nota." + s[1]) : Component.translatable(key, list);
        if (s[0].equals("mine")) {
            if (!s[2].isEmpty()) r = Component.translatable("linewright.origen.mine_" + s[2], list);
            if (!s[4].isEmpty()) {
                r.append(" · Y ").append(s[4].equals(s[5]) ? s[4] : Component.translatable("linewright.origen.rango", s[4], s[5]).getString());
                if (!s[6].isEmpty()) r.append(" ").append(Component.translatable("linewright.origen.mejor", s[6]));
            }
            if (!s[7].isEmpty()) r.append(" · ").append(biomes(s[7]));
            if (!s[3].equals("overworld")) {
                MutableComponent d = Component.empty();
                int n = 0;
                for (String x : s[3].split(",")) { if (n++ > 0) d.append(", "); d.append(Component.translatable("linewright.dim." + x)); }
                r.append(" · ").append(d);
            }
        } else if ((s[0].equals("break") || s[0].equals("grow")) && !s[2].isEmpty()) r.append(" ").append(Component.translatable("linewright.origen.con_" + s[2]));
        return r;
    }

    private static Component biomes(String s) {
        MutableComponent c = Component.empty();
        int i = 0;
        for (String b : s.split(",")) {
            if (b.equals("+")) { c.append("…"); break; }
            if (i++ > 0) c.append(", ");
            c.append(Component.translatable("biome." + b.replace(':', '.')));
        }
        return c;
    }

    private static Component name(String[] s) {
        if (s.length < 2) return Component.empty();
        ResourceLocation id = ResourceLocation.tryParse(s[1]);
        return switch (s[0]) {
            case "mine", "break", "grow", "knifeblock" -> BuiltInRegistries.BLOCK.get(id).getName();
            case "mob", "shear", "knifemob", "ravage", "salvage" -> BuiltInRegistries.ENTITY_TYPE.get(id).getDescription();
            case "unico" -> Component.literal(s[1]);
            case "trade", "gift" -> profession(id);
            case "chest", "struct", "arch" -> Component.translatableWithFallback("linewright.lugar." + s[1], pretty(s[1]));
            case "table" -> Component.translatableWithFallback("linewright.tabla." + s[1], pretty(s[1]));
            default -> Component.empty();
        };
    }
    private static Component profession(ResourceLocation id) {
        String ns = id.getNamespace().equals("minecraft") ? "" : id.getNamespace() + ".";
        return Component.translatableWithFallback("entity.minecraft.villager." + ns + id.getPath(), pretty(id.getPath()));
    }
    private static String pretty(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.substring(s.lastIndexOf('/') + 1).replaceFirst("^.*:", "").split("_")) if (!w.isEmpty()) b.append(b.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return b.toString();
    }

    /** Como se hace: el proceso si hay algo que aclarar (ventilador con agua, lanzar al agua...) o el nombre de la maquina. */
    public static Component process(ResourceLocation type) {
        ResourceLocation m = Solver.machineFor(type);
        String key = type.getPath().endsWith("_dye_blowing") ? "garnished.dye_blowing" : type.getNamespace() + "." + type.getPath();
        String fb = PlanData.stackOf(m).getHoverName().getString();
        if (key.equals("garnished.dye_blowing")) {
            ResourceLocation resin = ResourceLocation.fromNamespaceAndPath("garnished", type.getPath().replace("_dye_blowing", "_mastic_resin"));
            return Component.translatable("linewright.proc." + key, Thing.of(BuiltInRegistries.FLUID.get(resin)).name());
        }
        return Component.translatableWithFallback("linewright.proc." + key, fb);
    }
}
