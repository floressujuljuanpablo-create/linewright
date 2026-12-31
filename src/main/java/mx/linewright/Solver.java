package mx.linewright;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.*;

/**
 * Calcula la cadena de produccion de un objeto a partir de las recetas cargadas (vanilla, Create y addons).
 * Cada objeto recibe un costo estimado (material + trabajo) y por defecto se elige la receta mas barata.
 * Las recetas de "descompactar" (bloque -> 9 lingotes, pepitas -> lingote) se descartan.
 */
public class Solver {
    public static final int MAX_DEPTH = 16, MAX_NODES = 400;
    /** Costo de un objeto que nadie sabe fabricar (botin de cofres, etc.): caro, para no usarlo de atajo. */
    private static final double UNKNOWN = 400;
    /** Sin forma conocida de conseguirlo todavia. */
    private static final double NONE = 1e9;

    /** Entrada de una receta: alternativas posibles y cuantas se gastan por operacion; negativo si una alcanza para varias, como la lija. keep = herramienta o molde: no se gasta. */
    private record In(List<Thing> options, int count, boolean keep) {}

    /** Receta normalizada. yield = piezas promedio por operacion (cuenta la probabilidad). */
    private record Rec(String id, ResourceLocation type, Thing out, double yield, double chance, int loops,
                       List<ResourceLocation> stages, List<In> inputs, String heat, int duration, int slots, Map<Thing, Double> others) {
        Rec(String id, ResourceLocation type, Thing out, double yield, double chance, int loops, List<ResourceLocation> stages, List<In> inputs, String heat) {
            this(id, type, out, yield, chance, loops, stages, inputs, heat, 0, 0, Map.of());
        }
    }
    /** Una forma de fabricar algo, para que se pueda elegir. */
    public record Opcion(String recipe, ResourceLocation type, List<ResourceLocation> stages, List<Thing> inputs) {}

    /** Por que un cuadro ya no se desglosa. */
    public enum Why { SOURCE, CUT, CYCLE, UNKNOWN, MANUAL, OTHER }

    public static class Node {
        public final Thing thing;
        /** Piezas, o mB si es liquido. */
        public long count;
        /** Cuanto de eso es un producto que se pidio, y no material de otro paso. */
        public long want;
        public int depth;
        /** Cuanto manda cada hijo a este cuadro (un mismo hijo puede alimentar a varios). */
        public final List<Long> amounts = new ArrayList<>();
        private final List<Long> per = new ArrayList<>();
        private double yield = 1;
        int duration, slots;
        /** Que casillas usa la receta en los ensambladores mecanicos, de izquierda a derecha y de arriba a abajo; vacio si no importa. */
        public boolean[] shape = {};
        public int shapeWide;
        /** Armado en secuencia: cada proceso con lo que agrega (null = nada), y como se llama lo que va a medias. */
        public record Paso(ResourceLocation stage, Thing with) {}
        public List<Paso> passes = List.of();
        public Thing partial;
        /** Lee la secuencia; se queda vacia si algo no se reconoce o si la herramienta no se gasta. */
        public void passes(JsonObject json, DynamicOps<JsonElement> ops) {
            Item mid = json.get("transitional_item") instanceof JsonObject t ? resultItem(t) : null;
            if (mid == null || !(json.get("sequence") instanceof JsonArray seq)) return;
            List<Paso> l = new ArrayList<>();
            for (JsonElement e : seq) {
                if (!(e instanceof JsonObject step) || step.has("keep_held_item") && step.get("keep_held_item").getAsBoolean()) return;
                Thing with = null;
                List<In> wet = new ArrayList<>();
                readFluids(step.get("ingredients"), wet);
                for (In i : wet) with = children.stream().map(c -> c.thing).filter(i.options()::contains).findFirst().orElse(null);
                if (!wet.isEmpty() && with == null) return;
                if (step.get("ingredients") instanceof JsonArray ings) for (JsonElement i : ings) {
                    Ingredient x = parseIngredient(i, ops).orElse(null);
                    if (x == null || x.isEmpty() || x.test(new ItemStack(mid))) continue;
                    if (with != null) return;
                    with = children.stream().filter(c -> !c.thing.isFluid() && x.test(new ItemStack(c.thing.item()))).map(c -> c.thing).findFirst().orElse(null);
                    if (with == null) return;
                }
                l.add(new Paso(ResourceLocation.parse(step.get("type").getAsString()), with));
            }
            passes = l; partial = Thing.of(mid);
        }
        /** Que lleva cada casilla (null = vacia); no hay si alguna no se reconoce. */
        public Thing[] cells = {};
        /** Reparte en las casillas lo que de verdad usa la linea: primero las que admiten una sola cosa. */
        public void cells(List<net.minecraft.world.item.crafting.Ingredient> l) {
            cells = new Thing[0];
            Thing[] r = new Thing[l.size()];
            long[] left = new long[children.size()];
            for (int i = 0; i < left.length; i++) left[i] = children.get(i).keep || children.get(i).thing.isFluid() ? 0 : i < amounts.size() ? amounts.get(i) / Math.max(1, crafts) : 0;
            for (boolean one : new boolean[]{true, false}) for (int i = 0; i < r.length; i++) {
                if (r[i] != null || l.get(i).isEmpty()) continue;
                int hit = -1, many = 0;
                for (int c = 0; c < left.length; c++) if (left[c] > 0 && l.get(i).test(new ItemStack(children.get(c).thing.item()))) { if (hit < 0) hit = c; many++; }
                if (hit < 0) return;
                if (one && many > 1) continue;
                r[i] = children.get(hit).thing; left[hit]--;
            }
            for (long x : left) if (x > 0) return;
            cells = r;
        }
        /** Juegos de maquinas para terminar a tiempo y piezas de cada una. */
        public int groups = 1;
        /** Cuanto del tiempo pedido trabajaria una sola maquina; con mas de 1 no alcanza a terminar. */
        double load;
        public final Map<ResourceLocation, Integer> need = new LinkedHashMap<>();
        /** Lo que sale de mas, por operacion. */
        private Map<Thing, Double> others = Map.of();
        public boolean extra() { return !others.isEmpty(); }
        /** Las cosas que salen de mas; un liquido no cae en un barril. */
        public List<Thing> leftovers() { return others.keySet().stream().filter(t -> !t.isFluid()).toList(); }
        /** Ademas del objeto sale un liquido, que se queda en la cuenca hasta taparla. */
        boolean spills() { return !thing.isFluid() && others.keySet().stream().anyMatch(Thing::isFluid); }
        /** Lo primero que da la receta, que es en lo que se fija el filtro de una cuenca. */
        Thing lead;
        Thing lead() { return lead == null ? thing : lead; }
        public List<Opcion> options = List.of();
        /** Id de la receta elegida. */
        public String recipe = "";
        public ResourceLocation type;           // null = material base
        public int altIndex, altCount;
        /** Procesos en orden; mas de uno solo en ensamblajes secuenciales. */
        public List<ResourceLocation> stages = List.of();
        public int loops = 1;
        public double chance = 1;
        public long crafts;
        public Why why = Why.UNKNOWN;
        /** Con OTHER: el proceso con que se hace, en una maquina que no se puede poner en la linea. */
        public ResourceLocation how;
        /** Se puede juntar del mundo y ademas hay recetas: un clic cambia entre las dos cosas. */
        public boolean gathered;
        public int recipes;
        /** Se dejo de desglosar solo porque la linea ya es muy grande. */
        public boolean limit;
        /** Herramienta o molde: se necesita, pero no se gasta. */
        public boolean keep;
        /** Lo que tambien sirve en su lugar para todas las recetas que lo piden (cualquier tronco, cualquier hoja). */
        public Set<Thing> any = Set.of();
        /** "heated" o "superheated" si la receta pide Blaze Burner. */
        public String heat = "";
        public final List<Node> children = new ArrayList<>();
        Node(Thing thing, long count, int depth) { this.thing = thing; this.count = count; this.depth = depth; }
        ResourceLocation fixedMachine;
        public boolean isBase() { return type == null; }
        public List<ResourceLocation> machines() {
            if (fixedMachine != null) return List.of(fixedMachine);
            LinkedHashSet<ResourceLocation> m = new LinkedHashSet<>();
            for (ResourceLocation t : stages) m.add(machineFor(t));
            return new ArrayList<>(m);
        }
    }

    private static TagKey<Item> c(String p) { return ItemTags.create(ResourceLocation.fromNamespaceAndPath("c", p)); }
    private static final TagKey<Item> STORAGE = c("storage_blocks"), NUGGETS = c("nuggets"), INGOTS = c("ingots"), GEMS = c("gems"), DUSTS = c("dusts");

    /** Cosas que se consiguen directo del mundo y lo que cuesta juntarlas. */
    private static final Map<TagKey<Item>, Double> GATHER_TAGS = new LinkedHashMap<>();
    private static final Map<Item, Double> GATHER_ITEMS = new HashMap<>();
    static {
        GATHER_TAGS.put(c("cobblestones"), 1.0);
        GATHER_TAGS.put(ItemTags.LOGS, 2.0);
        GATHER_TAGS.put(c("sands"), 1.0);
        GATHER_TAGS.put(c("gravels"), 1.0);
        GATHER_TAGS.put(c("netherracks"), 1.0);
        GATHER_TAGS.put(ItemTags.SAPLINGS, 3.0);
        GATHER_TAGS.put(ItemTags.FLOWERS, 3.0);
        GATHER_TAGS.put(c("crops"), 3.0);
        GATHER_TAGS.put(c("seeds"), 2.0);
        GATHER_TAGS.put(c("raw_materials"), 6.0);
        GATHER_TAGS.put(c("ores"), 100.0);        // en bloque solo salen con toque de seda
        GATHER_TAGS.put(ItemTags.WOOL, 5.0);
        for (String t : List.of("strings", "leathers", "feathers", "eggs", "bones", "gunpowders", "slime_balls")) GATHER_TAGS.put(c(t), 3.0);
        GATHER_TAGS.put(c("ender_pearls"), 20.0);
        for (Item i : List.of(Items.DIRT, Items.ICE, Items.SNOWBALL, Items.CLAY_BALL, Items.FLINT, Items.CACTUS, Items.BAMBOO,
                Items.SUGAR_CANE, Items.KELP, Items.VINE, Items.MOSS_BLOCK,
                Items.SOUL_SAND, Items.SOUL_SOIL,
                Items.APPLE, Items.ROTTEN_FLESH, Items.INK_SAC, Items.HONEYCOMB, Items.BROWN_MUSHROOM, Items.RED_MUSHROOM)) GATHER_ITEMS.put(i, 2.0);
        for (Item i : List.of(Items.COAL, Items.REDSTONE, Items.LAPIS_LAZULI, Items.QUARTZ, Items.GLOWSTONE_DUST)) GATHER_ITEMS.put(i, 3.0);
        for (Item i : List.of(Items.AMETHYST_SHARD,
                Items.OBSIDIAN, Items.MAGMA_BLOCK, Items.PRISMARINE_SHARD, Items.PRISMARINE_CRYSTALS, Items.BEEF, Items.PORKCHOP,
                Items.CHICKEN, Items.MUTTON, Items.RABBIT, Items.COD, Items.SALMON, Items.SPIDER_EYE)) GATHER_ITEMS.put(i, 5.0);
        for (Item i : List.of(Items.BLAZE_ROD, Items.GHAST_TEAR, Items.DIAMOND, Items.EMERALD, Items.PHANTOM_MEMBRANE, Items.CHORUS_FRUIT)) GATHER_ITEMS.put(i, 40.0);
        for (Item i : List.of(Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.TUFF, Items.CALCITE, Items.DRIPSTONE_BLOCK,
                Items.BASALT, Items.BLACKSTONE)) GATHER_ITEMS.put(i, 1.0);
        GATHER_ITEMS.put(Items.ANCIENT_DEBRIS, 150.0);
        // Se sacan con cubeta u ordenando: las recetas que parten de ellos no deben creerlos imposibles
        GATHER_ITEMS.put(Items.WATER_BUCKET, 20.0);
        GATHER_ITEMS.put(Items.LAVA_BUCKET, 20.0);
        GATHER_ITEMS.put(Items.MILK_BUCKET, 20.0);
    }

    private final RegistryAccess access;
    private final Map<Thing, List<Rec>> byOutput = new HashMap<>();
    private final Map<Thing, Double> gather = new HashMap<>();
    private final Map<Thing, Double> cost = new HashMap<>();
    /** Recetas que no se supieron leer, por tipo. Las especiales del juego (tenir, copiar mapas...) no cuentan. */
    public final Map<String, Integer> skipped = new TreeMap<>();
    /** De que objeto eran, cuando la receta lo dice: tipo de cada receta que no se entendio. */
    public final Map<Thing, List<String>> missed = new HashMap<>();
    /** Receta elegida a mano por objeto; "" = tomarlo como material base. */
    public final Map<Thing, String> choices = new HashMap<>();
    /** En modo manual solo se desglosa lo que se elige. */
    public boolean manual;
    /** El plano lleva bandas. */
    private boolean belts, dry;
    private int nodes;

    /** Las que no llevan filtro ni molde que diga cual de dos recetas toca, y lo que ya tiene dueno en cada una. */
    private static final Set<String> ONE = Set.of("create:pressing", "create:milling", "create:crushing", "create:splashing", "create:haunting", "createaddition:rolling");
    private final Map<ResourceLocation, Set<Thing>> taken = new HashMap<>();

    public Solver(RecipeManager manager, RegistryAccess access) {
        this.access = access;
        DynamicOps<JsonElement> ops = access.createSerializationContext(JsonOps.INSTANCE);
        for (RecipeHolder<?> h : manager.getRecipes()) {
            bad = false;
            // Las especiales no dicen que hacen ni en el juego (tenir, copiar mapas...); las de otros mods si cuentan, aunque usen el tipo de la mesa de crafteo
            var made = BuiltInRegistries.RECIPE_SERIALIZER.getKey(h.value().getSerializer());
            quiet = h.value() instanceof net.minecraft.world.item.crafting.CustomRecipe || made == null || made.getNamespace().equals("minecraft");
            try { read(h, ops); } catch (Exception e) { skip(typeId(h)); /* receta rara de algun mod: se ignora, pero se avisa */ }
            if (bad) miss(h, ops);
        }
        Set<Thing> all = new LinkedHashSet<>();
        for (Item it : BuiltInRegistries.ITEM) if (it != Items.AIR) all.add(Thing.of(it));
        for (Fluid f : BuiltInRegistries.FLUID) {
            Thing t = Thing.of(f);
            if (f == Fluids.EMPTY || !all.add(t)) continue;
            // Llenar una cubeta sirve para cualquier liquido, aunque no haya receta escrita
            Item bucket = f.getBucket();
            if (bucket != Items.AIR && bucket != Items.BUCKET && fluidGather(t) == null)
                add(new Rec("linewright:cubeta/" + t.id().toDebugFileName(), ResourceLocation.parse("create:filling"), Thing.of(bucket), 1, 1, 1, List.of(ResourceLocation.parse("create:filling")),
                        List.of(new In(List.of(Thing.of(Items.BUCKET)), 1, false), new In(List.of(t), 1000, false)), ""));
        }
        extras();
        Origenes.made(byOutput.keySet());
        for (Thing t : all) {
            if (t.isFluid()) { if (fluidGather(t) != null) gather.put(t, fluidGather(t)); continue; }
            double g = gatherCost(t.item());
            if (g < UNKNOWN) gather.put(t, g);
            // Sin receta pero con origen conocido: cuesta segun lo dificil que sea conseguirlo
            // Bloque natural que se pica sin mas: vale igual que tenga receta
            else if (Origenes.mined(t)) gather.put(t, 8.0);
            else if (!byOutput.containsKey(t) && Origenes.has(t)) gather.put(t, Origenes.cost(t));
        }
        // Lo que no tiene receta ni se junta del mundo es botin: caro. Lo que si tiene receta empieza sin costo conocido.
        for (Thing t : all) if (!byOutput.containsKey(t)) cost.put(t, t.isFluid() ? 1 : UNKNOWN);
        cost.putAll(gather);
        relax();
        // Lo que solo se obtiene de si mismo (bloque <-> cristal, cosecha <-> semilla) tiene que salir primero del mundo
        for (Thing t : all) if (!cost.containsKey(t) && Origenes.has(t)) gather.put(t, Origenes.cost(t));
        gather.forEach((it, g) -> cost.merge(it, g, Math::min));
        relax();
        byOutput.values().forEach(l -> l.sort(Comparator.<Rec>comparingDouble(this::costOf).thenComparing(Rec::id)));
        materia();
    }

    /** Lo que se junta del mundo tambien se puede hacer con maquinas. Van al final: nunca salen solas, solo si se piden. */
    private void materia() {
        ResourceLocation picar = ResourceLocation.parse(Granja.DRILL), talar = ResourceLocation.parse(Granja.TREES), moler = ResourceLocation.parse("create:crushing"), juntar = ResourceLocation.parse("linewright:compactar");
        late(new Rec("linewright:materia/cobblestone", picar, Thing.of(Items.COBBLESTONE), 1, 1, 1, List.of(picar), List.of(), ""));
        late(new Rec("linewright:materia/gravel", moler, Thing.of(Items.GRAVEL), 1, 1, 1, List.of(moler), List.of(new In(List.of(Thing.of(Items.COBBLESTONE)), 1, false)), "", 250, 0, Map.of()));
        late(new Rec("minecraft:iron_ingot_from_nuggets", ResourceLocation.parse("minecraft:crafting"), Thing.of(Items.IRON_INGOT), 1, 1, 1, List.of(juntar), List.of(new In(List.of(Thing.of(Items.IRON_NUGGET)), 9, false)), ""));
        for (String w : Granja.WOOD) {
            Item log = BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(w + "_log")), sapling = BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(w + "_sapling"));
            late(new Rec("linewright:materia/" + w + "_log", talar, Thing.of(log), 1, 1, 1, List.of(talar), List.of(new In(List.of(Thing.of(sapling)), Granja.SPOTS, true)), ""));
        }
    }
    private static boolean raw(Rec r) { return r.id().startsWith("linewright:materia/"); }
    /** Lo primero que da cada receta con varias salidas. */
    private final Map<String, Thing> leads = new HashMap<>();
    private void late(Rec r) {
        List<Rec> l = byOutput.computeIfAbsent(r.out(), k -> new ArrayList<>());
        if (l.stream().noneMatch(q -> q.id().equals(r.id()))) l.add(r);
    }

    /** Pasos que se hacen a mano en el mundo o con recetas especiales, que el juego no publica como receta normal. */
    private void extras() {
        for (DyeColor c : DyeColor.values()) {
            Item dye = DyeItem.byColor(c);
            hand("minecraft:crafting", "minecraft:" + c + "_shulker_box", 1, "minecraft:shulker_box", 1, dye, 1);
            hand("minecraft:crafting", "create:" + c + "_toolbox", 1, "create:brown_toolbox", 1, dye, 1);
            hand("minecraft:crafting", "simulated:" + c + "_portable_engine", 1, "simulated:red_portable_engine", 1, dye, 1);
            hand("linewright:agua", "minecraft:" + c + "_concrete", 1, "minecraft:" + c + "_concrete_powder", 1, null, 0);
        }
        hand("minecraft:crafting", "minecraft:firework_star", 1, "minecraft:gunpowder", 1, Items.WHITE_DYE, 1);
        levitite();
        hand("linewright:blaze", "create:blaze_burner", 1, "create:empty_blaze_burner", 1, null, 0);
        for (String f : List.of("roast_chicken", "stuffed_pumpkin", "honey_glazed_ham", "shepherds_pie", "gleaming_salad"))
            hand("linewright:servir", "farmersdelight:" + f, 4, "farmersdelight:" + f + "_block", 1, Items.BOWL, 4);
    }
    private void levitite() {
        ResourceLocation f = ResourceLocation.parse("aeronautics:levitite_blend"), i = ResourceLocation.parse("aeronautics:levitite"), t = ResourceLocation.parse("linewright:calor");
        if (BuiltInRegistries.FLUID.containsKey(f) && BuiltInRegistries.ITEM.containsKey(i))
            add(new Rec("linewright:a_mano/levitite", t, Thing.of(BuiltInRegistries.ITEM.get(i)), 1, 1, 1, List.of(t), List.of(new In(List.of(Thing.of(BuiltInRegistries.FLUID.get(f))), 1000, false)), ""));
    }
    private void hand(String type, String out, int yield, String from, int n, Item with, int m) {
        ResourceLocation o = ResourceLocation.parse(out), f = ResourceLocation.parse(from), t = ResourceLocation.parse(type);
        if (!BuiltInRegistries.ITEM.containsKey(o) || !BuiltInRegistries.ITEM.containsKey(f) || out.equals(from)) return;
        Thing o2 = Thing.of(BuiltInRegistries.ITEM.get(o));
        if (byOutput.containsKey(o2)) return;
        List<In> in = new ArrayList<>(List.of(new In(List.of(Thing.of(BuiltInRegistries.ITEM.get(f))), n, false)));
        if (with != null) in.add(new In(List.of(Thing.of(with)), m, false));
        // Tenir y las demas recetas especiales de la mesa las hacen los ensambladores mecanicos, con dos casillas; la mezcladora no
        boolean grid = CREATE && with != null && type.equals("minecraft:crafting");
        add(new Rec("linewright:a_mano/" + o.getPath(), t, o2, yield, 1, 1, List.of(grid ? ResourceLocation.parse("linewright:crafter") : t), in, "", 0, grid ? slots(in) : 0, Map.of()));
    }

    private boolean bad, quiet;
    private void skip(ResourceLocation type) {
        if (quiet) return;
        bad = true;
        skipped.merge(type.toString(), 1, Integer::sum);
    }
    /** Apunta que hacia una receta que no se entendio, si se alcanza a ver. */
    private void miss(RecipeHolder<?> h, DynamicOps<JsonElement> ops) {
        Set<Thing> made = new LinkedHashSet<>();
        try { ItemStack o = h.value().getResultItem(access); if (o != null && !o.isEmpty()) made.add(Thing.of(o.getItem())); } catch (Exception e) { /* hay mods que aqui truenan */ }
        try {
            JsonObject json = made.isEmpty() ? encode(h.value(), ops) : null;
            if (json != null) for (var e : json.entrySet()) if (e.getKey().startsWith("result") || e.getKey().contains("output")) products(e.getValue(), made, 0);
        } catch (Exception e) { /* no dice que hace: solo cuenta en skipped */ }
        String type = typeId(h).toString();
        for (Thing t : made) missed.computeIfAbsent(t, k -> new ArrayList<>()).add(type);
    }
    private static void products(JsonElement e, Set<Thing> made, int deep) {
        if (deep > 6 || made.size() >= 16) return;
        if (e instanceof JsonArray a) for (JsonElement x : a) products(x, made, deep + 1);
        else if (e instanceof JsonObject o) for (var x : o.entrySet()) {
            if (x.getValue().isJsonObject() || x.getValue().isJsonArray() || List.of("id", "item", "fluid").contains(x.getKey())) products(x.getValue(), made, deep + 1);
        } else if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            ResourceLocation id = ResourceLocation.tryParse(e.getAsString());
            if (id == null) return;
            if (BuiltInRegistries.ITEM.containsKey(id) && BuiltInRegistries.ITEM.get(id) != Items.AIR) made.add(Thing.of(BuiltInRegistries.ITEM.get(id)));
            else if (BuiltInRegistries.FLUID.containsKey(id) && BuiltInRegistries.FLUID.get(id) != Fluids.EMPTY) made.add(Thing.of(BuiltInRegistries.FLUID.get(id)));
        }
    }

    private static Double fluidGather(Thing t) {
        return switch (t.id().toString()) { case "minecraft:water" -> 0.001; case "minecraft:lava", "minecraft:milk" -> 0.01; default -> null; };
    }

    private static double gatherCost(Item it) {
        String key = BuiltInRegistries.ITEM.getKey(it).toString();
        if (key.equals("ae2:certus_quartz_crystal") || key.equals("ae2:sky_stone_block")) return 6;
        Double d = GATHER_ITEMS.get(it);
        if (d != null) return d;
        ItemStack s = new ItemStack(it);
        if (BuiltInRegistries.ITEM.getKey(it).getPath().startsWith("stripped_")) return UNKNOWN;
        double best = UNKNOWN;
        for (Map.Entry<TagKey<Item>, Double> e : GATHER_TAGS.entrySet()) if (e.getValue() < best && s.is(e.getKey())) best = e.getValue();
        return best;
    }

    // ---------- lectura de recetas ----------

    private void read(RecipeHolder<?> h, DynamicOps<JsonElement> ops) {
        final ResourceLocation type;
        ResourceLocation tipo = typeId(h);
        String id = h.id().toString();
        List<Ingredient> ing = h.value().getIngredients();
        ItemStack out = h.value().getResultItem(access);
        boolean vanilla = tipo.getNamespace().equals("minecraft");
        JsonObject json = !vanilla || !hasItems(ing) ? encode(h.value(), ops) : null;
        // AE2: unas transformaciones son en agua y otras con explosion
        if (tipo.toString().equals("ae2:transform") && json != null && String.valueOf(json.get("circumstance")).contains("explosion")) tipo = ResourceLocation.parse("ae2:transform_explosion");
        type = tipo;
        if (type.toString().equals("create:sequenced_assembly")) { if (json != null) readSequenced(id, type, json, ops); else skip(type); return; }

        List<In> inputs = new ArrayList<>(group(ing));
        String heat = "";
        int duration = 0;
        if (json != null) {
            if (json.get("ingredients") instanceof JsonObject o && o.has("middle")) {
                // Inscriber de AE2: en modo "inscribe" lo de arriba y abajo es molde y no se gasta
                boolean keep = !json.has("mode") || !json.get("mode").getAsString().equals("press");
                inputs.clear();
                for (String k : List.of("middle", "top", "bottom")) { boolean kp = keep && !k.equals("middle"); parseIngredient(o.get(k), ops).ifPresent(i -> inputs.add(new In(options(i), 1, kp))); }
            }
            if (inputs.isEmpty()) {
                List<Ingredient> found = new ArrayList<>();
                for (String k : List.of("template", "base", "addition", "ingredient", "input", "dye")) parseIngredient(json.get(k), ops).ifPresent(found::add);
                for (String k : List.of("input_cell", "input_component", "upgrade_item")) if (json.has(k)) found.add(Ingredient.of(BuiltInRegistries.ITEM.get(ResourceLocation.parse(json.get(k).getAsString()))));
                if (type.toString().equals("ae2:crafting_unit_transform")) found.add(Ingredient.of(BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:crafting_unit"))));
                inputs.addAll(group(found));
            }
            if (json.has("tool")) tool(json.get("tool"), ops).ifPresent(i -> inputs.add(new In(options(i), 1, true)));
            if (json.has("keep_held_item") && json.get("keep_held_item").getAsBoolean() && inputs.size() > 1) inputs.set(1, new In(inputs.get(1).options(), 1, true));
            readFluids(json.get("ingredients"), inputs);
            for (String k : List.of("processing_time", "processingTime", "cookingtime", "energy")) if (json.has(k) && json.get(k).isJsonPrimitive() && !k.equals("energy")) duration = json.get(k).getAsInt();
            for (String k : List.of("heat_requirement", "heatRequirement")) if (json.has(k)) heat = json.get(k).getAsString();
        }
        if (type.toString().equals("create:sandpaper_polishing") && inputs.size() == 1) {
            // El desplegador lija con el papel en la mano; cada papel aguanta ocho piezas
            Item paper = BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:sand_paper"));
            inputs.add(new In(List.of(Thing.of(paper)), -Math.max(1, new ItemStack(paper).getMaxDamage()), false));
        }
        if (inputs.isEmpty()) { skip(type); return; }

        // Dos mods que le hacen cosas distintas al mismo objeto en la misma maquina: la maquina siempre usa la primera
        if (ONE.contains(type.toString()) && inputs.size() == 1 && !inputs.get(0).options().get(0).isFluid()) {
            Set<Thing> used = taken.computeIfAbsent(type, k -> new HashSet<>());
            List<Thing> left = inputs.get(0).options().stream().filter(t -> !used.contains(t)).toList();
            if (left.isEmpty()) return;
            used.addAll(left);
            inputs.set(0, new In(left, inputs.get(0).count(), inputs.get(0).keep()));
        }

        // Recetas con varias salidas o con probabilidad (triturar, lavar, cortar...)
        JsonArray arr = json == null ? null : json.get("results") instanceof JsonArray a ? a : json.get("result") instanceof JsonArray a2 ? a2 : null;
        if (arr != null) {
            boolean any = false;
            Map<Thing, Double> all = new LinkedHashMap<>();
            for (JsonElement e : arr) if (e instanceof JsonObject o && resultThing(o) != null) all.merge(resultThing(o), (resultThing(o).isFluid() ? o.get("amount").getAsInt() : resultCount(o)) * Math.min(1, o.has("chance") ? o.get("chance").getAsDouble() : 1), Double::sum);
            all.keySet().stream().filter(t -> !t.isFluid()).findFirst().ifPresent(t -> leads.put(id, t));
            for (JsonElement e : arr) {
                if (!(e instanceof JsonObject o)) continue;
                Thing t = resultThing(o);
                double chance = o.has("chance") ? o.get("chance").getAsDouble() : 1;
                if (t == null || chance <= 0) continue;
                any = true;
                int n = t.isFluid() ? o.get("amount").getAsInt() : resultCount(o);
                add(new Rec(id, type, t, n * Math.min(1, chance), Math.min(1, chance), 1, List.of(type), inputs, heat, duration, slots(inputs), others(all, t)));
            }
            if (!any) skip(type);
            return;
        }
        if ((out == null || out.isEmpty()) && json != null) for (String k : List.of("result", "output", "result_cell", "upgraded_block")) {
            if (!json.has(k)) continue;
            JsonObject o = json.get(k) instanceof JsonObject x ? x : new JsonObject();
            if (json.get(k).isJsonPrimitive()) o.add("id", json.get(k));
            Item it = resultItem(o);
            if (it != null) { out = new ItemStack(it, resultCount(o)); break; }
        }
        if (out == null || out.isEmpty()) { skip(type); return; }
        if (isUncraft(type, ing, out)) return;
        add(new Rec(id, type, Thing.of(out.getItem()), out.getCount(), 1, 1, List.of(automated(h.value(), type, inputs, out)), inputs, heat, duration, slots(inputs), Map.of()));
    }

    private static int slots(List<In> l) { return l.stream().mapToInt(i -> i.options().get(0).isFluid() ? 0 : i.count()).sum(); }
    private static Map<Thing, Double> others(Map<Thing, Double> all, Thing main) { Map<Thing, Double> m = new LinkedHashMap<>(all); m.remove(main); return m; }

    /** La maquina de Create que hace lo mismo que la mesa de trabajo o el horno. */
    private static ResourceLocation automated(Recipe<?> r, ResourceLocation type, List<In> inputs, ItemStack out) {
        if (!CREATE) return type;
        String s = switch (type.toString()) {
            case "minecraft:crafting" -> inputs.size() == 1 && !inputs.get(0).keep() && (slots(inputs) == 4 || slots(inputs) == 9) ? "linewright:compactar" : r instanceof net.minecraft.world.item.crafting.ShapelessRecipe && slots(inputs) > 1 ? "linewright:sin_forma" : "linewright:crafter";
            case "minecraft:smelting", "minecraft:blasting" -> out.has(net.minecraft.core.component.DataComponents.FOOD) ? "linewright:ventilador_fuego" : "linewright:ventilador_lava";
            case "minecraft:smoking", "minecraft:campfire_cooking" -> "linewright:ventilador_fuego";
            default -> null;
        };
        return s == null ? type : ResourceLocation.parse(s);
    }
    private static final boolean CREATE = BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("create:mechanical_crafter"));

    /** La herramienta puede venir como lista de alternativas ("cualquier cuchillo"): se prefiere la que nombra objetos concretos. */
    private static Optional<Ingredient> tool(JsonElement e, DynamicOps<JsonElement> ops) {
        if (e instanceof JsonArray a) for (JsonElement x : a) if (x instanceof JsonObject o && (o.has("tag") || o.has("item"))) { var i = parseIngredient(x, ops); if (i.isPresent()) return i; }
        return parseIngredient(e, ops);
    }

    /** Ensamblaje secuencial de Create: pieza inicial + lo que agrega cada proceso, repetido "loops" vueltas. */
    private void readSequenced(String id, ResourceLocation type, JsonObject json, DynamicOps<JsonElement> ops) {
        if (!(json.get("results") instanceof JsonArray results) || results.isEmpty()) { skip(type); return; }
        int loops = json.has("loops") ? Math.max(1, json.get("loops").getAsInt()) : 1;
        Item transitional = json.get("transitional_item") instanceof JsonObject t ? resultItem(t) : null;
        List<Ingredient> first = new ArrayList<>(), perLoop = new ArrayList<>();
        parseIngredient(json.get("ingredient"), ops).ifPresent(first::add);
        List<ResourceLocation> stages = new ArrayList<>();
        List<In> fluids = new ArrayList<>(), held = new ArrayList<>();
        if (json.get("sequence") instanceof JsonArray seq) for (JsonElement e : seq) {
            if (!(e instanceof JsonObject step)) continue;
            stages.add(ResourceLocation.parse(step.get("type").getAsString()));
            boolean keep = step.has("keep_held_item") && step.get("keep_held_item").getAsBoolean();
            if (!keep && step.get("ingredients") instanceof JsonArray ings) for (JsonElement i : ings)
                parseIngredient(i, ops).filter(x -> options(x).stream().noneMatch(o -> o.item() == transitional)).ifPresent(perLoop::add);
            if (keep && step.get("ingredients") instanceof JsonArray ings) for (JsonElement i : ings)
                parseIngredient(i, ops).filter(x -> options(x).stream().noneMatch(o -> o.item() == transitional)).ifPresent(x -> held.add(new In(options(x), 1, true)));
            readFluids(step.get("ingredients"), fluids);
        }
        if (first.isEmpty() || stages.isEmpty()) { skip(type); return; }
        List<In> inputs = new ArrayList<>(group(first));
        for (In i : group(perLoop)) inputs.add(new In(i.options(), i.count() * loops, false));
        for (In i : fluids) inputs.add(new In(i.options(), i.count() * loops, false));
        inputs.addAll(held);
        double total = 0;
        for (JsonElement e : results) total += weight(e.getAsJsonObject());
        // Solo cuenta la salida principal; las demas son sobras de un ensamblaje fallido
        JsonObject main = results.get(0).getAsJsonObject();
        Item item = resultItem(main);
        if (item == null || total <= 0) { skip(type); return; }
        double chance = weight(main) / total;
        Map<Thing, Double> scrap = new LinkedHashMap<>();
        for (JsonElement e : results) if (e != results.get(0) && resultThing(e.getAsJsonObject()) != null) scrap.merge(resultThing(e.getAsJsonObject()), weight(e.getAsJsonObject()) / total * resultCount(e.getAsJsonObject()), Double::sum);
        scrap.remove(Thing.of(item));
        add(new Rec(id, type, Thing.of(item), chance * resultCount(main), chance, loops, stages, inputs, "", 0, 0, scrap));
    }

    private static double weight(JsonObject o) { return o.has("chance") ? o.get("chance").getAsDouble() : 1; }
    private static int resultCount(JsonObject o) { if (!o.has("count") && o.get("item") instanceof JsonObject in) return resultCount(in); return o.has("count") ? Math.max(1, o.get("count").getAsInt()) : 1; }
    /** Salida de una receta: {id,count}, {id,amount} (liquido) o {item:{id,count},chance}. */
    private static Thing resultThing(JsonObject o) {
        if (o.has("amount") && o.has("id")) {
            ResourceLocation rl = ResourceLocation.tryParse(o.get("id").getAsString());
            return rl == null || !BuiltInRegistries.FLUID.containsKey(rl) || BuiltInRegistries.FLUID.get(rl) == Fluids.EMPTY ? null : Thing.of(BuiltInRegistries.FLUID.get(rl));
        }
        Item i = resultItem(o);
        return i == null ? null : Thing.of(i);
    }
    private static Item resultItem(JsonObject o) {
        if (o.get("item") instanceof JsonObject in) return resultItem(in);
        String k = o.has("id") ? "id" : "item";
        if (!o.has(k) || !o.get(k).isJsonPrimitive() || o.has("amount")) return null;
        ResourceLocation rl = ResourceLocation.tryParse(o.get(k).getAsString());
        Item it = rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
        return it == Items.AIR ? null : it;
    }

    @SuppressWarnings("unchecked")
    public static JsonObject encode(Recipe<?> r, DynamicOps<JsonElement> ops) {
        MapCodec<Recipe<?>> codec = (MapCodec<Recipe<?>>) r.getSerializer().codec();
        return codec.codec().encodeStart(ops, r).result().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject).orElseGet(() -> CREATE ? rebuilt(r, ops) : null);
    }
    /** Las que Slice & Dice convierte con sobras no pasan su propia revision y no se pueden escribir: se arman con lo que traen. */
    private static JsonObject rebuilt(Recipe<?> r, DynamicOps<JsonElement> ops) {
        if (!(r instanceof com.simibubi.create.content.processing.recipe.ProcessingRecipe<?, ?> p) || !p.getFluidIngredients().isEmpty() || !p.getFluidResults().isEmpty()) return null;
        JsonObject o = new JsonObject();
        JsonArray in = new JsonArray(), out = new JsonArray();
        for (Ingredient i : p.getIngredients()) Ingredient.CODEC.encodeStart(ops, i).result().ifPresent(in::add);
        for (var x : p.getRollableResults()) {
            JsonObject e = new JsonObject();
            e.addProperty("id", BuiltInRegistries.ITEM.getKey(x.getStack().getItem()).toString()); e.addProperty("count", x.getStack().getCount());
            if (x.getChance() < 1) e.addProperty("chance", x.getChance());
            out.add(e);
        }
        o.add("ingredients", in); o.add("results", out);
        try {
            Object q = r.getClass().getMethod("getParams").invoke(r);
            Ingredient.CODEC.encodeStart(ops, (Ingredient) q.getClass().getMethod("getTool").invoke(q)).result().ifPresent(t -> o.add("tool", t));
        } catch (ReflectiveOperationException | ClassCastException e) { /* no lleva herramienta */ }
        return o;
    }

    private static Optional<Ingredient> parseIngredient(JsonElement e, DynamicOps<JsonElement> ops) {
        if (e == null || (e instanceof JsonObject o && (o.has("amount") || o.has("fluid") || o.has("fluid_tag")))) return Optional.empty();
        return Ingredient.CODEC.parse(ops, e).result().filter(i -> !options(i).isEmpty());
    }

    private static void readFluids(JsonElement list, List<In> into) {
        if (!(list instanceof JsonArray arr)) return;
        for (JsonElement e : arr) {
            if (!(e instanceof JsonObject o) || !o.has("amount")) continue;
            LinkedHashSet<Thing> opts = new LinkedHashSet<>();
            for (String k : List.of("children", "ingredients")) if (o.get(k) instanceof JsonArray parts) for (JsonElement x : parts) if (x instanceof JsonObject xo) { xo.addProperty("amount", 1); JsonArray one = new JsonArray(); one.add(xo); List<In> l = new ArrayList<>(); try { readFluids(one, l); } catch (IllegalArgumentException e2) { continue; } l.forEach(i -> opts.addAll(i.options())); }
            for (String k : List.of("fluid", "fluid_tag", "fluids", "tag")) if (o.has(k)) {
                List<JsonElement> vals = o.get(k) instanceof JsonArray a ? a.asList() : List.of(o.get(k));
                for (JsonElement v : vals) if (v.isJsonPrimitive()) {
                    String id = v.getAsString();
                    boolean tag = id.startsWith("#") || k.contains("tag");
                    ResourceLocation rl = ResourceLocation.tryParse(id.replace("#", ""));
                    if (rl == null) continue;
                    if (tag) for (Holder<Fluid> h : BuiltInRegistries.FLUID.getTagOrEmpty(TagKey.create(Registries.FLUID, rl))) opts.add(Thing.of(h.value()));
                    else if (BuiltInRegistries.FLUID.containsKey(rl)) opts.add(Thing.of(BuiltInRegistries.FLUID.get(rl)));
                }
                break;
            }
            opts.remove(Thing.of(Fluids.EMPTY));
            // Un liquido que no se reconoce no puede desaparecer del plano: la receta entera se descarta
            if (opts.isEmpty()) throw new IllegalArgumentException("liquido " + o);
            into.add(new In(new ArrayList<>(opts), o.get("amount").getAsInt(), false));
        }
    }

    private static boolean hasItems(List<Ingredient> l) { return l.stream().anyMatch(i -> !options(i).isEmpty()); }

    private static List<Thing> options(Ingredient i) {
        LinkedHashSet<Thing> s = new LinkedHashSet<>();
        if (!i.isEmpty()) for (ItemStack st : i.getItems()) if (!st.isEmpty() && st.getItem() != Items.BARRIER) s.add(Thing.of(st.getItem()));
        // Hay mods que aceptan la losa donde piden el bloque: seguir eso inventa material de la nada
        List<Thing> whole = s.stream().filter(x -> !isPart(x)).toList();
        return new ArrayList<>(whole.isEmpty() ? s : whole);
    }

    private static boolean is(Thing t, TagKey<Item> tag) { return !t.isFluid() && new ItemStack(t.item()).is(tag); }
    private static boolean isPart(Thing t) { return is(t, ItemTags.SLABS) || is(t, ItemTags.STAIRS) || is(t, ItemTags.WALLS); }

    private static List<In> group(List<Ingredient> list) {
        LinkedHashMap<List<Thing>, Integer> m = new LinkedHashMap<>();
        for (Ingredient i : list) { List<Thing> o = options(i); if (!o.isEmpty()) m.merge(o, 1, Integer::sum); }
        List<In> out = new ArrayList<>();
        m.forEach((o, n) -> {
            // Lo que regresa igual de la mesa (cuchillo de cuarzo, martillos...) no se gasta
            ItemStack st = new ItemStack(o.get(0).item());
            boolean back = st.hasCraftingRemainingItem() && st.getCraftingRemainingItem().getItem() == st.getItem();
            out.add(new In(o, back ? 1 : n, back));
        });
        return out;
    }

    private void add(Rec r) {
        // Una receta que se gasta a si misma no explica nada
        for (In i : r.inputs()) if (i.options().size() == 1 && i.options().get(0).equals(r.out())) return;
        if (r.type().toString().equals("minecraft:stonecutting") && isPart(r.inputs().get(0).options().get(0)) && !isPart(r.out())) return;
        byOutput.computeIfAbsent(r.out(), k -> new ArrayList<>()).add(r);
    }

    public static ResourceLocation typeId(RecipeHolder<?> h) {
        ResourceLocation id = BuiltInRegistries.RECIPE_TYPE.getKey(h.value().getType());
        return id == null ? ResourceLocation.withDefaultNamespace("crafting") : id;
    }

    private static boolean isUncraft(ResourceLocation type, List<Ingredient> list, ItemStack out) {
        if (!type.toString().equals("minecraft:crafting")) return false;
        List<ItemStack> ing = new ArrayList<>();
        for (Ingredient i : list) if (!i.isEmpty() && i.getItems().length > 0) ing.add(i.getItems()[0]);
        if (ing.isEmpty()) return true;
        boolean allSame = ing.stream().allMatch(s -> s.getItem() == ing.get(0).getItem());
        if (allSame && ing.size() == 1 && ing.get(0).is(STORAGE)) return true;               // bloque -> 9
        return allSame && ing.get(0).is(NUGGETS) && out.is(INGOTS);                          // pepitas -> lingote
    }

    // ---------- costos ----------

    /** Baja los costos hasta que ninguna receta mejore a otra. */
    private void relax() {
        for (int pass = 0; pass < 60; pass++) {
            boolean changed = false;
            for (Map.Entry<Thing, List<Rec>> e : byOutput.entrySet()) {
                double best = cost.getOrDefault(e.getKey(), NONE);
                for (Rec r : e.getValue()) best = Math.min(best, costOf(r));
                if (best < NONE / 1e3 && best < cost.getOrDefault(e.getKey(), NONE) - 1e-6) { cost.put(e.getKey(), best); changed = true; }
            }
            if (!changed) return;
        }
    }

    private double costOf(Rec r) {
        double sum = 0;
        for (In i : r.inputs()) {
            double c = cost.getOrDefault(cheapest(i, Set.of()), NONE);
            sum += c >= NONE ? NONE : i.keep() ? c * 0.01 : i.count() < 0 ? c / -i.count() : i.count() * c;
        }
        if (r.heat().equals("superheated")) sum += 5;
        if (r.inputs().size() == 1 && block(r.inputs().get(0).options().get(0))) sum += 5 * r.yield();   // compactar para descompactar
        for (ResourceLocation t : r.stages()) sum += work(t) * r.loops();
        return sum / r.yield();
    }

    // Esto se pregunta miles de veces al leer las recetas y al armar cada linea, y nunca cambia
    private final Map<Thing, Double> likes = new HashMap<>();
    private final Map<Thing, Boolean> blocks = new HashMap<>();
    private boolean block(Thing t) { return blocks.computeIfAbsent(t, k -> is(k, STORAGE)); }
    private double preference(Thing i) { return likes.computeIfAbsent(i, Solver::liking); }
    /** Desempate minimo: entre equivalentes, lo de vanilla y lo mas comun. */
    private static double liking(Thing i) {
        if (i.isFluid()) return 0;
        ResourceLocation id = i.id();
        double p = id.getNamespace().equals("minecraft") ? 0 : 0.002;
        if (id.getPath().contains("oak") && !id.getPath().contains("dark")) p -= 0.001;
        return p;
    }

    /** Trabajo por operacion: poco, solo para desempatar rutas con el mismo material. */
    private static double work(ResourceLocation t) {
        return switch (t.toString()) {
            case "createaddition:rolling", "sliceanddice:cutting", "create:pressing", "create:mixing", "create:milling", "create:cutting", "create:compacting", "create:deploying", "create:filling" -> 0.2;
            case "minecraft:blasting", "minecraft:smelting", "linewright:ventilador_lava" -> 0.3;
            case "linewright:ventilador_fuego" -> 0.29;
            case "linewright:crafter", "linewright:sin_forma", "linewright:compactar" -> 0.4;
            case "minecraft:crafting", "minecraft:stonecutting" -> 0.4;
            case "minecraft:smoking", "minecraft:campfire_cooking", "create:sandpaper_polishing" -> 0.6;
            default -> 0.5;
        };
    }

    private Thing cheapest(In in, Set<Thing> avoid) {
        Thing best = in.options().get(0);
        double b = Double.MAX_VALUE;
        for (Thing i : in.options()) {
            double v = avoid.contains(i) ? NONE * 10 : cost.getOrDefault(i, NONE) + preference(i);
            if (v < b) { b = v; best = i; }
        }
        return best;
    }

    // ---------- arbol ----------

    public List<Node> solve(Item target, long count) { return solve(Map.of(target, count)); }
    public List<Node> solve(PlanSpec p) {
        belts = p.belts();
        try {
            // La compacta mueve todo menos liquidos: los que se harian en otro paso se traen, como el agua
            dry = p.mini();
            return solve(Pedido.all(p));
        } finally { belts = dry = false; }
    }
    /** Todos los cuadros que hacen falta, cada uno antes de los que lo alimentan. Con varios productos comparten los pasos que tengan en comun. */
    private List<Node> solve(Map<Item, Long> ask) {
        nodes = 0;
        Map<String, Node> done = new HashMap<>();
        List<Node> roots = new ArrayList<>();
        ask.forEach((target, count) -> {
            Node root = build(Thing.of(target), count, new HashSet<>(), 0);
            // Si su receta parte de si mismo (esponja seca <-> mojada), explica mejor de donde sale
            if (hasCycle(root) && Origenes.has(root.thing) && !choices.containsKey(root.thing) && !manual) { root = new Node(root.thing, count, 0); root.why = Why.SOURCE; }
            root = merge(root, done, new ArrayDeque<>());
            root.want += count;
            root.keep = false;
            roots.add(root);
        });
        List<Node> all = order(roots);
        spread(all);
        return all;
    }

    /** Con tope: una cadena larga de recetas con una cantidad enorme no se sale de un long. */
    private static long crafts(long count, double yield) { return Math.max(1, (long) Math.min(1e11, Math.ceil(count / yield - 1e-6))); }

    private static boolean hasCycle(Node n) { return n.isBase() ? n.why == Why.CYCLE : n.children.stream().anyMatch(Solver::hasCycle); }

    private Node build(Thing item, long count, Set<Thing> path, int depth) {
        Node n = new Node(item, count, depth);
        List<Rec> all = byOutput.getOrDefault(item, List.of());
        boolean known = Origenes.has(item);
        String choice = choices.get(item);
        n.options = all.stream().map(r -> new Opcion(r.id(), r.type(), r.stages(), r.inputs().stream().map(i -> cheapest(i, path)).toList())).toList();
        n.why = known ? Why.SOURCE : all.isEmpty() ? Why.UNKNOWN : Why.CUT;
        // Material base: juntarlo del mundo cuesta lo mismo o menos que fabricarlo
        n.recipes = all.size();
        n.gathered = known && gather.containsKey(item);
        if (choice != null && choice.isEmpty()) return n;
        if (manual && depth > 0 && choice == null) { if (!all.isEmpty()) n.why = Why.MANUAL; return n; }
        if ((depth > 0 || known) && gather.containsKey(item) && choice == null
                && (all.isEmpty() || raw(all.get(0)) || gather.get(item) <= costOf(all.get(0)) + 1e-6)) return n;
        if (++nodes > MAX_NODES || depth >= MAX_DEPTH) { if (!all.isEmpty()) { n.why = Why.CUT; n.limit = true; } return n; }
        Set<Thing> p2 = new HashSet<>(path);
        p2.add(item);
        List<Rec> alts = new ArrayList<>();
        for (Rec r : all) {
            boolean cyc = false;
            for (In i : r.inputs()) if (p2.contains(cheapest(i, p2))) { cyc = true; break; }
            if (!cyc) alts.add(r);
        }
        if (choice == null) alts.removeIf(Solver::raw);
        if (alts.isEmpty()) { if (!all.isEmpty() && !known) n.why = Why.CYCLE; return n; }
        int idx = 0;
        for (int i = 0; choice != null && i < alts.size(); i++) if (alts.get(i).id().equals(choice)) { idx = i; break; }
        Rec r = alts.get(idx);
        n.recipe = r.id(); n.type = r.type(); n.altIndex = idx; n.altCount = alts.size();
        n.stages = r.stages(); n.loops = r.loops(); n.chance = r.chance(); n.heat = r.heat();
        n.yield = r.yield(); n.duration = r.duration(); n.slots = r.slots(); n.others = r.others(); n.lead = leads.get(r.id());
        n.crafts = crafts(count, r.yield());
        LinkedHashMap<Thing, Long> occ = new LinkedHashMap<>();
        Set<Thing> tools = new HashSet<>();
        Map<Thing, Long> lasts = new HashMap<>();
        Map<Thing, Set<Thing>> any = new HashMap<>();
        for (In i : r.inputs()) {
            Thing t = cheapest(i, p2);
            any.merge(t, new LinkedHashSet<>(i.options()), (a, b) -> { a.retainAll(b); return a; });
            if (i.keep()) { if (occ.putIfAbsent(t, 1L) == null) tools.add(t); }
            else if (i.count() < 0) { if (occ.putIfAbsent(t, Math.ceilDiv(n.crafts, (long) -i.count())) == null) lasts.put(t, (long) i.count()); }
            else { if (tools.remove(t) | lasts.remove(t) != null) occ.remove(t); occ.merge(t, n.crafts * i.count(), Long::sum); }
        }
        for (Map.Entry<Thing, Long> e : occ.entrySet()) {
            Node c = build(e.getKey(), e.getValue(), p2, depth + 1);
            c.keep = tools.contains(e.getKey());
            c.any = any.get(e.getKey());
            c.any.remove(c.thing);
            n.children.add(c);
            n.per.add(c.keep ? 0L : lasts.containsKey(e.getKey()) ? lasts.get(e.getKey()) : (Long) (e.getValue() / n.crafts));
        }
        // En una fabrica conectada, lo que sale de otra clase de maquina se trae ya hecho, con lo demas. Tambien los liquidos que llevan otro liquido, que no se saben entubar
        boolean blend = item.isFluid() && (dry || n.children.size() > 2 || n.children.stream().anyMatch(c -> c.thing.isFluid()));
        if (belts && depth > 0 && choice == null && (blend || r.stages().stream().anyMatch(q -> !Bandas.connects(q)))) {
            Node b = new Node(item, count, depth);
            b.options = n.options; b.recipes = n.recipes; b.gathered = n.gathered;
            b.why = Why.OTHER;
            b.how = r.stages().stream().filter(q -> !Bandas.connects(q)).findFirst().orElse(r.stages().get(0));
            return b;
        }
        return n;
    }

    // ---------- diagrama: un solo cuadro por objeto ----------

    /** Junta los cuadros iguales (mismo objeto y misma receta). Nunca forma una vuelta: si la fuera a formar, deja el cuadro aparte. */
    private static Node merge(Node t, Map<String, Node> done, Deque<Node> stack) {
        String key = (t.thing.isFluid() ? "f:" : "i:") + t.thing.id() + "|" + t.recipe + "|";
        int k = 0;
        for (Node e; (e = done.get(key + k)) != null; k++) {
            Node f = e;
            if (stack.stream().noneMatch(s -> reaches(f, s))) { e.keep &= t.keep; if (e != t && !e.any.isEmpty()) e.any.retainAll(t.any); return e; }
        }
        done.put(key + k, t);
        stack.push(t);
        t.children.replaceAll(c -> merge(c, done, stack));
        stack.pop();
        return t;
    }
    private static boolean reaches(Node from, Node to) { return reaches(from, to, Collections.newSetFromMap(new IdentityHashMap<>())); }
    /** Un cuadro que usan varios se revisa una sola vez: en lineas grandes los caminos se cuentan por millones. */
    private static boolean reaches(Node from, Node to, Set<Node> seen) {
        if (from == to) return true;
        if (seen.add(from)) for (Node c : from.children) if (reaches(c, to, seen)) return true;
        return false;
    }

    /** Todos los cuadros, cada uno antes de los que lo alimentan. */
    private static List<Node> order(List<Node> roots) {
        LinkedList<Node> l = new LinkedList<>();
        Set<Node> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = roots.size() - 1; i >= 0; i--) visit(roots.get(i), seen, l);
        return new ArrayList<>(l);
    }
    private static void visit(Node n, Set<Node> seen, LinkedList<Node> l) {
        if (!seen.add(n)) return;
        for (int i = n.children.size() - 1; i >= 0; i--) visit(n.children.get(i), seen, l);
        l.addFirst(n);
    }

    /** Reparte cantidades desde el objeto final: cada cuadro suma lo que le piden todos los que lo usan. */
    private static void spread(List<Node> all) {
        for (Node n : all) { n.count = n.want; n.depth = 0; }
        for (Node n : all) {
            n.amounts.clear();
            if (n.isBase()) continue;
            n.crafts = crafts(n.count, n.yield);
            for (int i = 0; i < n.children.size(); i++) {
                Node c = n.children.get(i);
                long per = n.per.get(i), a = per == 0 ? n.type.toString().equals(Granja.TREES) ? Granja.SPOTS : 1 : per < 0 ? Math.ceilDiv(n.crafts, -per) : n.crafts * per;
                n.amounts.add(a);
                c.count = per == 0 ? Math.max(a, c.count) : c.count + a;
                c.depth = Math.max(c.depth, n.depth + 1);
            }
        }
    }

    /** Lo que se produce de mas: subproductos y redondeos. */
    public static Map<Thing, Long> leftovers(List<Node> all) {
        Map<Thing, Double> m = new LinkedHashMap<>();
        for (Node n : all) {
            if (n.isBase()) continue;
            n.others.forEach((t, x) -> m.merge(t, x * n.crafts, Double::sum));
            if (n.chance > 0.999) m.merge(n.thing, n.crafts * n.yield - n.count, Double::sum);
        }
        Map<Thing, Long> out = new LinkedHashMap<>();
        m.forEach((t, x) -> { long v = (long) Math.floor(x + 1e-6); if (v > 0) out.put(t, v); });
        return out;
    }

    public static Map<ResourceLocation, Integer> machines(List<Node> all) {
        Map<ResourceLocation, Integer> m = new LinkedHashMap<>();
        for (Node n : all) n.need.forEach((id, c) -> m.merge(id, c, Integer::sum));
        return m;
    }

    public static void pace(List<Node> all, PlanSpec p) { boolean one = p.mini() || all.stream().anyMatch(Granja::is); for (Node n : all) Ritmo.apply(n, p.minutes(), p.rpm(), one);
        if (all.stream().noneMatch(Granja::is)) return;
        // Lavar la grava es lo mas lento: lleva hasta tres ventiladores, los mismos que pone Bandas
        double share = 1;
        ResourceLocation fan = ResourceLocation.parse("create:encased_fan");
        for (Node n : all) if (!n.isBase()) share = Math.min(share, 1 / Math.max(1, n.need.containsKey(fan) ? n.crafts / (Bandas.FAN * Bandas.FANS * p.minutes()) : n.load));
        for (Node n : all) if (n.stages.size() == 1 && n.need.containsKey(fan)) {
            int many = Bandas.copies(n.crafts * share / p.minutes());
            n.need.replaceAll((id, c) -> many);
        }
    }

    /** La sierra de Create hace las recetas del cortapiedras, salvo que el servidor lo tenga apagado. */
    static boolean sawsStone() {
        try { return com.simibubi.create.infrastructure.config.AllConfigs.server().recipes.allowStonecuttingOnSaw.get(); }
        catch (RuntimeException e) { return true; }      // la configuracion del mundo todavia no carga
    }

    public static ResourceLocation machineFor(ResourceLocation type) {
        String m = switch (type.toString()) {
            case "create:pressing" -> "create:mechanical_press";
            case "create:compacting" -> "create:mechanical_press";
            case "create:mixing" -> "create:mechanical_mixer";
            case "create:crushing" -> "create:crushing_wheel";
            case "create:milling" -> "create:millstone";
            case "create:cutting" -> "create:mechanical_saw";
            case "create:splashing", "create:haunting" -> "create:encased_fan";
            case "create:deploying", "create:item_application", "create:sequenced_assembly", "create:sandpaper_polishing" -> "create:deployer";
            case "create:filling" -> "create:spout";
            case "create:emptying" -> "create:item_drain";
            case "create:mechanical_crafting" -> "create:mechanical_crafter";
            case "linewright:crafter" -> "create:mechanical_crafter";
            case "linewright:sin_forma" -> "create:mechanical_mixer";
            case "linewright:compactar" -> "create:mechanical_press";
            case Granja.DRILL -> "create:mechanical_drill";
            case Granja.TREES -> "create:mechanical_saw";
            case "linewright:ventilador_lava", "linewright:ventilador_fuego" -> "create:encased_fan";
            case "minecraft:smelting" -> "minecraft:furnace";
            case "minecraft:blasting" -> "minecraft:blast_furnace";
            case "minecraft:smoking" -> "minecraft:smoker";
            case "minecraft:campfire_cooking" -> "minecraft:campfire";
            case "minecraft:stonecutting" -> sawsStone() ? "create:mechanical_saw" : "minecraft:stonecutter";
            case "minecraft:smithing" -> "minecraft:smithing_table";
            case "minecraft:crafting" -> "minecraft:crafting_table";
            case "minecraft:smithing_transform", "sophisticatedbackpacks:smithing_backpack_upgrade" -> "minecraft:smithing_table";
            case "sliceanddice:cutting" -> "sliceanddice:slicer";
            case "farmersdelight:cooking" -> "farmersdelight:cooking_pot";
            case "farmersdelight:cutting" -> "farmersdelight:cutting_board";
            case "createaddition:charging" -> "createaddition:tesla_coil";
            case "createaddition:rolling" -> "createaddition:rolling_mill";
            case "ae2:entropy" -> "ae2:entropy_manipulator";
            case "ae2:transform", "linewright:agua" -> "minecraft:water_bucket";
            case "ae2:transform_explosion" -> "minecraft:tnt";
            case "linewright:blaze" -> "minecraft:blaze_powder";
            case "linewright:calor" -> "minecraft:campfire";
            case "linewright:servir" -> "minecraft:bowl";
            case "create_enchantment_industry:grinding" -> "create_enchantment_industry:mechanical_grindstone";
            case "create_enchantment_industry:infusing" -> "minecraft:enchanting_table";
            default -> null;
        };
        if (m != null && BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(m))) return ResourceLocation.parse(m);
        String path = type.getPath();
        // Procesos de ventilador de los addons (tenir, congelar...)
        if (path.endsWith("_dye_blowing") || path.equals("freezing") || path.equals("ending") || path.equals("sanding")) return ResourceLocation.parse("create:encased_fan");
        // Addons: intenta "<mod>:<tipo>" como bloque; si no existe, mesa de crafteo
        if (BuiltInRegistries.ITEM.containsKey(type)) return type;
        return ResourceLocation.withDefaultNamespace("crafting_table");
    }

    /** Convierte el diagrama en lo que se guarda en una hoja. */
    public static PlanData toPlan(List<Node> all, PlanSpec spec) {
        LinkedHashMap<Thing, PlanData.Step> steps = new LinkedHashMap<>();
        LinkedHashMap<Thing, Integer> base = new LinkedHashMap<>();
        Map<Node, Integer> index = new IdentityHashMap<>();
        for (Node n : all) index.put(n, index.size());
        List<PlanData.GNode> graph = new ArrayList<>();
        for (Node n : all) {
            int c = pieces(n.thing, n.count);
            if (n.isBase()) base.merge(n.thing, c, Integer::sum);
            else steps.merge(n.thing, new PlanData.Step(iconId(n.thing), c, n.machines().get(0), false), (a, b) -> new PlanData.Step(a.item(), a.count() + b.count(), a.machine(), false));
            graph.add(new PlanData.GNode(n.thing.id(), n.thing.isFluid(), n.count, n.recipe, n.stages, n.groups, n.loops, (float) n.chance, n.keep,
                    n.children.stream().map(index::get).toList(), List.copyOf(n.amounts)));
        }
        List<PlanData.Entry> b = new ArrayList<>(), m = new ArrayList<>();
        base.forEach((t, c) -> b.add(new PlanData.Entry(iconId(t), c)));
        machines(all).forEach((id, c) -> m.add(new PlanData.Entry(id, c)));
        return new PlanData(spec.target(), spec.qty(), new ArrayList<>(steps.values()), b, m, Optional.of(spec), graph).sanitized();
    }

    /** Vuelve a armar los cuadros de una hoja guardada; el primero es el objeto final. Los planos viejos no traen diagrama: salen sueltos. */
    public static List<Node> fromPlan(PlanData p) {
        List<Node> l = new ArrayList<>();
        if (p.graph().isEmpty()) {
            for (PlanData.Step s : p.steps()) {
                Node n = new Node(Thing.of(BuiltInRegistries.ITEM.get(s.item())), s.count(), l.size() / 6);
                n.type = ResourceLocation.withDefaultNamespace("crafting"); n.fixedMachine = s.machine();
                l.add(n);
            }
            return l;
        }
        for (PlanData.GNode g : p.graph()) {
            Node n = new Node(g.fluid() ? Thing.of(BuiltInRegistries.FLUID.get(g.id())) : Thing.of(BuiltInRegistries.ITEM.get(g.id())), g.count(), 0);
            n.recipe = g.recipe(); n.stages = g.stages(); n.groups = g.groups(); n.loops = g.loops(); n.chance = g.chance(); n.keep = g.keep();
            n.type = g.stages().isEmpty() ? null : g.stages().size() > 1 ? ResourceLocation.parse("create:sequenced_assembly") : g.stages().get(0);
            if (n.isBase()) n.why = Origenes.has(n.thing) ? Why.SOURCE : Why.UNKNOWN;
            l.add(n);
        }
        for (int i = 0; i < l.size(); i++) for (int k = 0; k < p.graph().get(i).inputs().size(); k++) {
            Node c = l.get(p.graph().get(i).inputs().get(k));
            l.get(i).children.add(c);
            l.get(i).amounts.add(p.graph().get(i).amounts().get(k));
            c.depth = Math.max(c.depth, l.get(i).depth + 1);
        }
        p.spec().ifPresent(s -> Pedido.all(s).forEach((it, q) -> l.stream().filter(n -> n.thing.equals(Thing.of(it))).findFirst().ifPresent(n -> n.want = q)));
        return l;
    }
    private static ResourceLocation iconId(Thing t) { return BuiltInRegistries.ITEM.getKey(t.icon()); }
    /** Los pasos guardados solo conocen objetos: los liquidos se anotan en cubetas. */
    private static int pieces(Thing t, long n) { return (int) Math.min(Integer.MAX_VALUE, t.isFluid() ? (n + 999) / 1000 : n); }

    public static String key(Thing t) { return (t.isFluid() ? "f:" : "i:") + t.id(); }
    public static Thing thing(String key) {
        ResourceLocation id = ResourceLocation.tryParse(key.length() > 2 ? key.substring(2) : "");
        if (id == null) return null;
        return key.startsWith("f:") ? Thing.of(BuiltInRegistries.FLUID.get(id)) : Thing.of(BuiltInRegistries.ITEM.get(id));
    }
}
