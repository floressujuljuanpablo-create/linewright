package mx.linewright;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Cuantas maquinas hacen falta para terminar a tiempo. Los tiempos salen de las formulas de Create 6 (en ticks por operacion);
 * para maquinas de otros mods se supone un tiempo fijo, asi que ahi el numero es aproximado.
 */
public final class Ritmo {
    private Ritmo() {}

    /** Ticks por operacion con la maquina a esa velocidad; 0 = se hace a mano, no se cuentan maquinas. */
    static double ticks(ResourceLocation stage, int rpm, int duration, int slots) {
        double press = 240 / Mth.lerp(Mth.clamp(rpm / 512f, 0, 1), 1, 60);
        return switch (stage.toString()) {
            case "create:pressing" -> press;
            case "create:compacting", "linewright:compactar" -> press + 10;
            case "create:mixing", "linewright:sin_forma" -> 40 + Mth.clamp(log2(512 / rpm) * Mth.ceil((duration > 0 ? duration / 100f : 1) * 15) + 1, 1, 512);
            case "create:milling" -> (duration > 0 ? duration : 100) / (double) Mth.clamp(rpm / 16, 1, 512);
            case "create:crushing" -> (duration > 0 ? duration : 100) / Mth.clamp(rpm * 4 / 50f / 6f, 0.25, 20) / 64;     // de 64 en 64
            case "create:cutting" -> (duration > 0 ? duration : 50) / (double) Mth.clamp(rpm / 24f, 1, 128) / 5;
            case "create:deploying", "create:item_application" -> 2500.0 / Mth.clamp(rpm * 2, 8, 512);
            case "create:filling", "create:emptying" -> 20;
            case "linewright:ventilador_lava", "linewright:ventilador_fuego", "create:splashing", "create:haunting" -> 150 * 4 / 64.0;   // 64 a la vez
            case "linewright:crafter", "create:mechanical_crafting" -> (slots + 1) * 1000.0 / Mth.clamp(rpm, 4, 250);
            case "create:sandpaper_polishing" -> 32;
            case "minecraft:crafting", "minecraft:smithing", "minecraft:smithing_transform", "minecraft:stonecutting", "farmersdelight:cutting",
                 "linewright:agua", "linewright:blaze", "linewright:calor", "linewright:servir", "ae2:transform", "ae2:transform_explosion" -> 0;
            default -> stage.getPath().endsWith("_blowing") || Solver.machineFor(stage).toString().equals("create:encased_fan") ? 150 * 4 / 64.0 : duration > 0 ? duration : 100;
        };
    }
    private static int log2(int n) { return n <= 1 ? 0 : 31 - Integer.numberOfLeadingZeros(n); }

    /** Pone en el nodo cuantos juegos de maquinas necesita y cuantas piezas de cada una. */
    static void apply(Solver.Node n, int minutes, int rpm) {
        n.groups = 1;
        n.need.clear();
        if (n.isBase()) return;
        double have = minutes * 1200.0;
        Map<ResourceLocation, Double> load = new LinkedHashMap<>();
        for (ResourceLocation s : n.stages) load.merge(s, ticks(s, rpm, n.duration, n.slots) * n.crafts * n.loops, Double::sum);
        load.forEach((s, t) -> {
            int g = (int) Math.min(9999, Math.max(1, Math.ceil(t / have - 1e-9)));
            n.groups = Math.max(n.groups, g);
            int per = switch (s.toString()) { case "linewright:crafter", "create:mechanical_crafting" -> Math.max(1, n.slots); case "create:crushing" -> 2; default -> 1; };
            add(n, Solver.machineFor(s).toString(), g * per);
            switch (s.toString()) {
                case "create:mixing", "linewright:sin_forma", "create:compacting", "linewright:compactar" -> {
                    add(n, "create:basin", g);
                    if (!n.heat.isEmpty() && !n.heat.equals("none")) add(n, "create:blaze_burner", g);
                }
                case "linewright:ventilador_lava" -> add(n, "minecraft:lava_bucket", g);
                case "linewright:ventilador_fuego" -> add(n, "minecraft:campfire", g);
                case "create:splashing" -> add(n, "minecraft:water_bucket", g);
                case "create:haunting" -> add(n, "minecraft:soul_campfire", g);
                default -> {}
            }
        });
    }
    /** SU por cada rpm segun Create (y su configuracion); 0 si no usa giro o no esta Create. */
    public static double impact(ResourceLocation id) {
        return IMPACT.computeIfAbsent(id, k -> {
            try {
                var b = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(k);
                return (Double) Class.forName("com.simibubi.create.api.stress.BlockStressValues").getMethod("getImpact", net.minecraft.world.level.block.Block.class).invoke(null, b);
            } catch (ReflectiveOperationException | LinkageError e) { return 0.0; }
        });
    }
    private static final Map<ResourceLocation, Double> IMPACT = new java.util.concurrent.ConcurrentHashMap<>();
    /** Cada servidor puede traer sus propios valores. */
    public static void forget() { IMPACT.clear(); }
    private static void add(Solver.Node n, String id, int c) { n.need.merge(ResourceLocation.parse(id), c, Integer::sum); }
}
