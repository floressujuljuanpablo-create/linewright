package mx.linewright;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.InputStream;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Herramienta de desarrollo (no va en el jar): recorre botines, generacion del mundo, estructuras y comercio
 * de todos los mods cargados y escribe origenes.json. Volver a correrla cuando cambien los mods del pack.
 */
@EventBusSubscriber(modid = Linewright.MODID)
public class GenOrigenes {
    static final Map<String, LinkedHashSet<String>> out = new TreeMap<>();
    static class Where { Set<String> dims = new TreeSet<>(), biomes = new TreeSet<>(); int lo = 9999, hi = -9999, peak = 9999; boolean ore; }
    static final Map<String, Where> natural = new HashMap<>();
    static final Map<String, Set<String>> structs = new HashMap<>();
    static final Pattern NAME = Pattern.compile("\"(?:Name|block|state|blocks)\":\"([a-z0-9_.-]+:[a-z0-9_/.-]+)\"");
    static RegistryOps<JsonElement> ops;
    static MinecraftServer srv;

    static String place(String id) {
        String s = id.substring(id.indexOf(':') + 1).replaceFirst("^inject/", "").replaceFirst("^(chests|pots|dispensers|spawners|archaeology)/", "").replaceFirst("^ominous/", "").replaceFirst("^fd_", "");
        if (s.startsWith("village")) return "village";
        if (s.startsWith("trial_chamber")) return "trial_chambers";
        for (String k : List.of("underwater_ruin", "shipwreck", "stronghold", "bastion", "ancient_city", "igloo", "ocean_ruin", "trail_ruins", "desert_pyramid", "ruined_portal", "woodland_mansion", "pillager_outpost", "end_city", "buried_treasure", "desert_well", "fossil", "nether_fossils")) if (s.startsWith(k)) return k.equals("ocean_ruin") ? "underwater_ruin" : k;
        return switch (s) { case "nether_bridge", "nether_fortress" -> "nether_fortress"; case "abandoned_mineshaft" -> "mineshaft"; case "simple_dungeon" -> "dungeon"; case "jungle_temple", "jungle_temple_dispenser" -> "jungle_pyramid"; default -> s; };
    }
    static void add(String item, String src) {
        String[] q = src.split("\\|", -1);
        if (Set.of("chest", "arch", "struct").contains(q[0])) src = q[0] + "|" + place(q[1]); if (!item.equals("minecraft:air")) out.computeIfAbsent(item, k -> new LinkedHashSet<>()).add(src); }

    @SubscribeEvent public static void on(ServerStartedEvent ev) throws Exception {
        srv = ev.getServer();
        ops = srv.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        world(); structures(); loot(); modifiers(); trades();
        JsonObject o = new JsonObject();
        out.forEach((k, v) -> { JsonArray a = new JsonArray(); v.forEach(a::add); o.add(k, a); });
        StringBuilder its = new StringBuilder(); for (Item i : BuiltInRegistries.ITEM) its.append(BuiltInRegistries.ITEM.getKey(i)).append("\n");
        Files.writeString(Path.of(System.getenv("ORIGENES")).resolveSibling("items.txt"), its);
        Path p = Path.of(System.getenv("ORIGENES"));
        Files.writeString(p, o.toString());
        System.out.println("GEN objetos " + out.size() + " naturales " + natural.size() + " bytes " + Files.size(p));
    }

    // ---------- mundo ----------
    static void world() {
        var acc = srv.registryAccess();
        for (Holder.Reference<Biome> b : acc.registryOrThrow(Registries.BIOME).holders().toList()) {
            String dim = b.is(BiomeTags.IS_NETHER) ? "nether" : b.is(BiomeTags.IS_END) ? "end" : b.is(BiomeTags.IS_OVERWORLD) ? "overworld" : null;
            if (dim == null) continue;
            String bid = b.key().location().toString();
            for (var step : b.value().getGenerationSettings().features()) for (Holder<PlacedFeature> h : step) try { feature(h.value(), dim, bid); } catch (Exception e) { System.out.println("GEN falla feature " + e); }
        }
        for (var e : acc.registryOrThrow(Registries.NOISE_SETTINGS).entrySet()) {
            String id = e.getKey().location().getPath();
            String dim = switch (id) { case "overworld" -> "overworld"; case "nether" -> "nether"; case "end" -> "end"; default -> null; };
            if (dim == null) continue;
            JsonElement j = NoiseGeneratorSettings.DIRECT_CODEC.encodeStart(ops, e.getValue()).result().orElse(null);
            if (j != null) { Matcher m = NAME.matcher(j.toString()); while (m.find()) where(m.group(1)).dims.add(dim); }
        }
    }
    static Where where(String b) { return natural.computeIfAbsent(b, k -> new Where()); }

    static final Map<String, String[]> CODED = Map.ofEntries(
            Map.entry("minecraft:kelp", new String[]{"minecraft:kelp", "minecraft:kelp_plant"}), Map.entry("minecraft:seagrass", new String[]{"minecraft:seagrass", "minecraft:tall_seagrass"}),
            Map.entry("minecraft:sea_pickle", new String[]{"minecraft:sea_pickle"}), Map.entry("minecraft:vines", new String[]{"minecraft:vine"}),
            Map.entry("minecraft:coral_tree", corals()), Map.entry("minecraft:coral_claw", corals()), Map.entry("minecraft:coral_mushroom", corals()),
            Map.entry("minecraft:glowstone_blob", new String[]{"minecraft:glowstone"}), Map.entry("minecraft:chorus_plant", new String[]{"minecraft:chorus_plant", "minecraft:chorus_flower"}),
            Map.entry("minecraft:bamboo", new String[]{"minecraft:bamboo"}), Map.entry("minecraft:twisting_vines", new String[]{"minecraft:twisting_vines", "minecraft:twisting_vines_plant"}),
            Map.entry("minecraft:weeping_vines", new String[]{"minecraft:weeping_vines", "minecraft:weeping_vines_plant"}), Map.entry("minecraft:ice_spike", new String[]{"minecraft:packed_ice"}),
            Map.entry("minecraft:blue_ice", new String[]{"minecraft:blue_ice"}), Map.entry("minecraft:fossil", new String[]{"minecraft:bone_block"}),
            Map.entry("minecraft:monster_room", new String[]{"minecraft:mossy_cobblestone"}), Map.entry("minecraft:end_spike", new String[]{"minecraft:obsidian"}),
            Map.entry("minecraft:pointed_dripstone", new String[]{"minecraft:pointed_dripstone"}), Map.entry("minecraft:dripstone_cluster", new String[]{"minecraft:pointed_dripstone", "minecraft:dripstone_block"}),
            Map.entry("minecraft:large_dripstone", new String[]{"minecraft:dripstone_block"}), Map.entry("minecraft:basalt_columns", new String[]{"minecraft:basalt"}),
            Map.entry("minecraft:basalt_pillar", new String[]{"minecraft:basalt"}), Map.entry("minecraft:sculk_patch", new String[]{"minecraft:sculk", "minecraft:sculk_vein", "minecraft:sculk_sensor", "minecraft:sculk_shrieker", "minecraft:sculk_catalyst"}),
            Map.entry("minecraft:freeze_top_layer", new String[]{"minecraft:snow", "minecraft:ice"}));
    static String[] corals() {
        List<String> l = new ArrayList<>();
        for (String c : List.of("tube", "brain", "bubble", "fire", "horn")) { l.add("minecraft:" + c + "_coral_block"); l.add("minecraft:" + c + "_coral"); l.add("minecraft:" + c + "_coral_fan"); l.add("minecraft:" + c + "_coral_wall_fan"); }
        return l.toArray(String[]::new);
    }

    static void feature(PlacedFeature pf, String dim, String biome) {
        int[] y = null; // lo, hi, peak
        JsonElement pj = PlacedFeature.DIRECT_CODEC.encodeStart(ops, pf).result().orElse(null);
        if (pj != null && pj.getAsJsonObject().get("placement") instanceof JsonArray pl) for (JsonElement e : pl) {
            JsonObject o = e.getAsJsonObject();
            if (o.get("type").getAsString().equals("minecraft:height_range") && o.get("height") instanceof JsonObject h && h.has("min_inclusive") && h.has("max_inclusive")) {
                int lo = anchor(h.get("min_inclusive"), dim), hi = anchor(h.get("max_inclusive"), dim);
                y = new int[]{lo, hi, h.get("type").getAsString().contains("trapezoid") ? (lo + hi) / 2 : 9999};
            }
        }
        for (ConfiguredFeature<?, ?> cf : pf.getFeatures().toList()) {
            String fid = String.valueOf(BuiltInRegistries.FEATURE.getKey(cf.feature()));
            Set<String> blocks = new HashSet<>(Arrays.asList(CODED.getOrDefault(fid, new String[0])));
            JsonElement j = ConfiguredFeature.DIRECT_CODEC.encodeStart(ops, cf).result().orElse(null);
            if (j != null) {
                boolean ore = fid.contains("ore");
                if (biome.contains("jungle") && j.toString().contains("\"minecraft:cocoa\"")) blocks.add("minecraft:cocoa");
                if (j.toString().contains("minecraft:beehive")) blocks.add("minecraft:bee_nest");
                if (j.toString().contains("minecraft:leave_vine") || j.toString().contains("minecraft:trunk_vine")) blocks.add("minecraft:vine");
                strip(j);
                Matcher m = NAME.matcher(j.toString()); while (m.find()) blocks.add(m.group(1));
                for (String b : blocks) {
                    Where w = where(b); w.dims.add(dim); w.biomes.add(biome);
                    if (ore && y != null) { w.ore = true; w.lo = Math.min(w.lo, y[0]); w.hi = Math.max(w.hi, y[1]); if (y[2] != 9999) w.peak = Math.min(w.peak, y[2]); }
                }
            }
        }
    }
    /** Quita las condiciones ("reemplaza a tal bloque", "se puede poner sobre...") para no confundirlas con lo que se genera. */
    static void strip(JsonElement e) {
        if (e instanceof JsonArray a) a.forEach(GenOrigenes::strip);
        if (e instanceof JsonObject o) {
            for (String k : List.of("target", "predicate", "can_place_on", "replaceable", "ignore_vines", "cannot_replace", "invalid_blocks", "valid_blocks", "can_be_placed_on", "contents_predicate", "whitelist", "valid_base_block", "can_replace")) if (o.has(k) && !(k.equals("target") && o.get(k).isJsonPrimitive())) o.remove(k);
            o.entrySet().forEach(x -> strip(x.getValue()));
        }
    }
    static int anchor(JsonElement e, String dim) {
        int bottom = dim.equals("overworld") ? -64 : 0, top = dim.equals("overworld") ? 320 : 128;
        int v = 0;
        if (e instanceof JsonObject o) { if (o.has("absolute")) v = o.get("absolute").getAsInt(); else if (o.has("above_bottom")) v = bottom + o.get("above_bottom").getAsInt(); else if (o.has("below_top")) v = top - 1 - o.get("below_top").getAsInt(); }
        return v;
    }

    // ---------- estructuras ----------
    static void structures() {
        srv.getResourceManager().listResources("structure", r -> r.getPath().endsWith(".nbt")).forEach((rl, res) -> {
            String path = rl.getPath().substring("structure/".length()).replace(".nbt", "");
            if (path.contains("ponder") || path.contains("gametest") || path.contains("test")) return;
            String root = rl.getNamespace() + ":" + (path.contains("/") ? path.substring(0, path.indexOf('/')) : path);
            try (InputStream in = res.open()) {
                CompoundTag t = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
                List<ListTag> pals = new ArrayList<>(); pals.add(t.getList("palette", Tag.TAG_COMPOUND));
                ListTag many = t.getList("palettes", Tag.TAG_LIST); for (int i = 0; i < many.size(); i++) pals.add(many.getList(i));
                for (ListTag p : pals) for (int i = 0; i < p.size(); i++) structs.computeIfAbsent(p.getCompound(i).getString("Name"), k -> new TreeSet<>()).add(root);
            } catch (Exception e) { System.out.println("GEN falla estructura " + rl + " " + e); }
        });
        String[][] coded = {{"minecraft:mineshaft", "cobweb rail oak_planks dark_oak_planks oak_fence spawner"}, {"minecraft:stronghold", "stone_bricks mossy_stone_bricks cracked_stone_bricks infested_stone_bricks iron_bars bookshelf end_portal_frame"},
                {"minecraft:nether_fortress", "nether_bricks nether_brick_fence nether_brick_stairs nether_wart soul_sand spawner"}, {"minecraft:ocean_monument", "prismarine prismarine_bricks dark_prismarine sea_lantern gold_block wet_sponge"},
                {"minecraft:desert_pyramid", "sandstone cut_sandstone chiseled_sandstone tnt blue_terracotta orange_terracotta"}, {"minecraft:jungle_pyramid", "mossy_cobblestone cobblestone chiseled_stone_bricks sticky_piston dispenser"},
                {"minecraft:end_city", "purpur_block purpur_pillar purpur_stairs end_stone_bricks end_rod dragon_head"}, {"minecraft:swamp_hut", "spruce_planks cauldron potted_red_mushroom"}};
        for (String[] c : coded) for (String b : c[1].split(" ")) structs.computeIfAbsent("minecraft:" + b, k -> new TreeSet<>()).add(c[0]);
        for (var e : structs.entrySet()) {
            ResourceLocation b = ResourceLocation.tryParse(e.getKey());
            if (b == null || !BuiltInRegistries.BLOCK.containsKey(b)) continue;
            Item it = BuiltInRegistries.BLOCK.get(b).asItem();
            if (it != Items.AIR) for (String s : e.getValue()) add(BuiltInRegistries.ITEM.getKey(it).toString(), "struct|" + s);
        }
    }

    // ---------- botin ----------
    static final Map<String, JsonElement> tables = new HashMap<>();
    static final Map<String, List<String[]>> tableUse = new HashMap<>();
    static void loot() {
        HolderLookup.RegistryLookup<LootTable> reg = srv.reloadableRegistries().get().lookupOrThrow(Registries.LOOT_TABLE);
        var lops = RegistryOps.create(JsonOps.INSTANCE, srv.reloadableRegistries().get());
        reg.listElements().forEach(h -> LootTable.DIRECT_CODEC.encodeStart(lops, h.value()).result().ifPresent(j -> tables.put(h.key().location().toString(), j)));
        System.out.println("GEN tablas " + tables.size());
        Map<String, Block> blocks = new HashMap<>();
        for (Block b : BuiltInRegistries.BLOCK) blocks.put(b.getLootTable().location().toString(), b);
        Map<String, EntityType<?>> ents = new HashMap<>();
        for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) ents.put(t.getDefaultLootTable().location().toString(), t);
        for (String id : new TreeSet<>(tables.keySet())) {
            Block b = blocks.get(id);
            if (b != null) { block(b, id); continue; }
            String src = source(id, ents);
            for (Drop d : drops(id, new HashSet<>())) add(d.item, src);
        }
    }
    static String source(String id, Map<String, EntityType<?>> ents) {
        String path = id.substring(id.indexOf(':') + 1), ns = id.substring(0, id.indexOf(':'));
        if (ents != null && ents.containsKey(id)) return "mob|" + BuiltInRegistries.ENTITY_TYPE.getKey(ents.get(id));
        if (path.startsWith("entities/")) return "mob|" + ns + ":" + path.split("/")[1];
        if (path.startsWith("gameplay/fishing")) return "fish";
        if (path.equals("gameplay/piglin_bartering")) return "barter";
        if (path.startsWith("shearing/")) return "shear|" + ns + ":" + path.split("/")[1];
        if (path.startsWith("archaeology/")) return "arch|" + id;
        if (path.startsWith("gameplay/hero_of_the_village/")) return "gift|" + ns + ":" + path.substring(path.lastIndexOf('/') + 1).replaceFirst("_gifts?$", "");
        if (path.startsWith("inject/")) return "chest|" + id;
        if (path.startsWith("equipment/")) return "table|trial_equipment";
        if (path.startsWith("chests/") || path.startsWith("spawners/") || path.startsWith("pots/") || path.startsWith("dispensers/")) return "chest|" + id;
        return "table|" + path.substring(path.lastIndexOf('/') + 1);
    }
    record Drop(String item, boolean silk, boolean shears) {}
    static List<Drop> drops(String id, Set<String> seen) {
        List<Drop> l = new ArrayList<>();
        if (seen.add(id) && tables.get(id) != null) walk(tables.get(id), false, false, l, seen);
        return l;
    }
    static void walk(JsonElement e, boolean silk, boolean shears, List<Drop> l, Set<String> seen) {
        if (e instanceof JsonArray a) { for (JsonElement x : a) walk(x, silk, shears, l, seen); return; }
        if (!(e instanceof JsonObject o)) return;
        if (o.has("conditions")) {
            String c = o.get("conditions").toString();
            if (!c.contains("inverted")) { boolean s = c.contains("silk_touch"), h = c.contains("shears"); if (s && !h) silk = true; if (h) shears = true; }
        }
        String type = o.has("type") && o.get("type").isJsonPrimitive() ? o.get("type").getAsString() : "";
        if (type.equals("minecraft:item") && o.has("name")) l.add(new Drop(o.get("name").getAsString(), silk, shears));
        else if (type.equals("minecraft:tag") && o.has("name")) {
            for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, ResourceLocation.parse(o.get("name").getAsString())))) l.add(new Drop(BuiltInRegistries.ITEM.getKey(h.value()).toString(), silk, shears));
        } else if (type.equals("minecraft:loot_table") && o.has("value")) {
            JsonElement v = o.get("value");
            if (v.isJsonPrimitive()) l.addAll(drops(v.getAsString(), seen)); else walk(v, silk, shears, l, seen);
        }
        for (var x : o.entrySet()) if (Set.of("pools", "entries", "children").contains(x.getKey())) walk(x.getValue(), silk, shears, l, seen);
    }
    static void block(Block b, String table) {
        String bid = BuiltInRegistries.BLOCK.getKey(b).toString();
        Where w = natural.get(bid);
        // Bloques de cultivo y parecidos que crecen de algo plantado
        boolean grows = b instanceof CropBlock || b instanceof StemBlock || b instanceof AttachedStemBlock || b instanceof BushBlock || b instanceof LeavesBlock || b instanceof GrowingPlantBlock;
        String self = BuiltInRegistries.ITEM.getKey(b.asItem()).toString();
        for (Drop d : drops(table, new HashSet<>())) {
            if (w != null && bid.endsWith("_plant") && natural.containsKey(bid.replace("_plant", ""))) continue;
            if (w != null) add(d.item, "mine|" + bid + "|" + (d.silk ? "silk" : d.shears ? "shears" : "") + "|" + String.join(",", w.dims) + "|" + (w.ore ? ys(w) : "||") + "|" + bio(w));
            else if (!d.item.equals(self) && (grows || structs.containsKey(bid) || !structs.containsKey(bid) && b.asItem() == Items.AIR)) add(d.item, (grows ? "grow|" : "break|") + bid + "|" + (d.silk ? "silk" : d.shears ? "shears" : ""));
        }
    }

    static String ys(Where w) {
        boolean ow = w.dims.contains("overworld");
        int lo = Math.max(w.lo, ow ? -64 : 0), hi = Math.min(w.hi, ow ? 320 : 128);
        return lo + "|" + hi + "|" + (w.peak == 9999 ? "" : Math.max(ow ? -59 : 8, w.peak));
    }
    static String bio(Where w) {
        int total = 0;
        for (var b : srv.registryAccess().registryOrThrow(Registries.BIOME).holders().toList())
            if ((w.dims.contains("overworld") && b.is(BiomeTags.IS_OVERWORLD)) || (w.dims.contains("nether") && b.is(BiomeTags.IS_NETHER)) || (w.dims.contains("end") && b.is(BiomeTags.IS_END))) total++;
        if (w.biomes.isEmpty() || w.biomes.size() * 3 > total * 2 || w.biomes.size() > 12) return "";
        List<String> l = new ArrayList<>(w.biomes);
        // Primero los biomas faciles de encontrar; las cuevas comparten casi todo con la superficie
        List<String> easy = List.of("plains", "forest", "birch_forest", "taiga", "desert", "savanna", "jungle", "swamp", "flower_forest", "dark_forest", "ocean", "river", "beach", "badlands", "snowy_plains");
        l.sort(Comparator.comparingInt((String b) -> { String x = b.replace("minecraft:", ""); int i = easy.indexOf(x); return i >= 0 ? i : Set.of("deep_dark", "dripstone_caves", "lush_caves").contains(x) ? 99 : 50; }));
        if (l.size() == 1 && l.get(0).equals("minecraft:the_end")) return "";
        return l.size() <= 3 ? String.join(",", l) : String.join(",", l.subList(0, 3)) + ",+";
    }

    static void knife(JsonElement e, Set<String> mobs, Set<String> blocks) {
        if (e instanceof JsonArray a) a.forEach(x -> knife(x, mobs, blocks));
        if (!(e instanceof JsonObject o)) return;
        if (o.has("block") && o.get("block").isJsonPrimitive()) blocks.add(o.get("block").getAsString());
        if (o.has("entity") && o.get("entity").getAsString().equals("this") && o.get("predicate") instanceof JsonObject p && p.has("type")) {
            if (p.get("type") instanceof JsonArray a) a.forEach(x -> mobs.add(x.getAsString())); else mobs.add(p.get("type").getAsString());
        }
        o.entrySet().forEach(x -> knife(x.getValue(), mobs, blocks));
    }
    static void modifiers() {
        srv.getResourceManager().listResources("loot_modifiers", r -> r.getPath().endsWith(".json")).forEach((rl, res) -> {
            if (rl.getPath().endsWith("global_loot_modifiers.json")) return;
            try (var in = res.openAsReader()) {
                JsonElement j = JsonParser.parseReader(in);
                Set<String> to = new TreeSet<>(), items = new TreeSet<>(), tabs = new TreeSet<>();
                scan(j, "", to, items, tabs);
                for (String t : tabs) for (Drop d : drops(t, new HashSet<>())) items.add(d.item);
                for (String t : to) for (String i : items) {
                    Block b = t.contains(":blocks/") ? BuiltInRegistries.BLOCK.get(ResourceLocation.parse(t.replace(":blocks/", ":"))) : null;
                    add(i, b != null ? "break|" + BuiltInRegistries.BLOCK.getKey(b) + "|" : source(t, null));
                }
                Set<String> mobs = new TreeSet<>(), blks = new TreeSet<>();
                JsonObject o = j.getAsJsonObject();
                if (to.isEmpty()) {
                    knife(o.get("conditions"), mobs, blks);
                    boolean kn = o.toString().contains("knives") || o.toString().contains("straw_harvesters");
                    for (String k : List.of("item", "added_item", "slice")) if (o.has(k)) {
                        String it = o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : o.getAsJsonObject(k).get("id").getAsString();
                        for (String m : mobs) for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE)
                            if (m.startsWith("#") ? t.is(TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.parse(m.substring(1)))) : BuiltInRegistries.ENTITY_TYPE.getKey(t).toString().equals(m)) add(it, (kn ? "knifemob|" : "mob|") + BuiltInRegistries.ENTITY_TYPE.getKey(t));
                        for (String b : blks) add(it, (kn ? "knifeblock|" : "break|") + b + (kn ? "" : "|"));
                    }
                }
                if (to.isEmpty() && mobs.isEmpty() && blks.isEmpty()) System.out.println("GEN modificador sin destino " + rl + " " + j);
            } catch (Exception e) { System.out.println("GEN falla modificador " + rl + " " + e); }
        });
    }
    static void scan(JsonElement e, String key, Set<String> to, Set<String> items, Set<String> tabs) {
        if (e instanceof JsonArray a) { for (JsonElement x : a) scan(x, key, to, items, tabs); return; }
        if (e instanceof JsonObject o) { for (var x : o.entrySet()) scan(x.getValue(), x.getKey(), to, items, tabs); return; }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) return;
        String v = e.getAsString(); ResourceLocation r = ResourceLocation.tryParse(v);
        if (key.contains("loot_table") || (key.equals("tables"))) to.add(v);
        else if (key.equals("table") || key.equals("lootTable")) tabs.add(v);
        else if (!key.equals("type") && !key.equals("condition") && r != null && v.contains(":") && BuiltInRegistries.ITEM.containsKey(r)) items.add(v);
    }

    // ---------- comercio ----------
    static void trades() {
        ServerLevel lvl = srv.overworld();
        Villager v = EntityType.VILLAGER.create(lvl);
        VillagerTrades.TRADES.forEach((prof, map) -> map.forEach((level, list) -> { for (var t : list) offer(t, v, "trade|" + BuiltInRegistries.VILLAGER_PROFESSION.getKey(prof) + "|" + level); }));
        VillagerTrades.WANDERING_TRADER_TRADES.forEach((level, list) -> { for (var t : list) offer(t, v, "wander"); });
    }
    static void offer(VillagerTrades.ItemListing t, Villager v, String src) {
        if (t.getClass().getSimpleName().contains("Map")) { return; }
        for (int i = 0; i < 24; i++) try {
            MerchantOffer o = t.getOffer(v, v.getRandom());
            if (o != null) add(BuiltInRegistries.ITEM.getKey(o.getResult().getItem()).toString(), src);
        } catch (Exception e) { return; }
    }
}
