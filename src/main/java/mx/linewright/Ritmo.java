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
            case Granja.DRILL -> 10 * (1 + 200 / Math.max(1, rpm)) + 4;
            case Granja.TREES -> 1200 / Granja.LOGS;
            case "create:pressing", "sliceanddice:cutting" -> press + 3;
            case "createaddition:rolling" -> Math.ceil(120.0 / Mth.clamp(rpm / 16, 1, 512)) + 1;
            case "create:compacting", "linewright:compactar" -> press + 10;
            case "create:mixing", "linewright:sin_forma" -> 40 + Mth.clamp(log2(512 / rpm) * Mth.ceil((duration > 0 ? duration / 100f : 1) * 15) + 1, 1, 512);
            case "create:milling" -> (duration > 0 ? duration : 100) / (double) Mth.clamp(rpm / 16, 1, 512);
            case "create:crushing" -> (duration > 0 ? duration : 100) / Mth.clamp(rpm * 4 / 50f / 6f, 0.25, 20) / 64;     // de 64 en 64
            case "create:cutting" -> ((duration > 0 ? duration : 50) + 20) / (double) Mth.clamp(rpm / 24f, 1, 128) + 2;     // de una en una
            case "minecraft:stonecutting" -> Solver.sawsStone() ? ticks(ResourceLocation.parse("create:cutting"), rpm, 50, slots) : 0;
            case "create:deploying", "create:item_application", "create:sandpaper_polishing" -> 2500.0 / Mth.clamp(rpm * 2, 8, 512);
            case "create:filling", "create:emptying" -> 26;
            case "linewright:ventilador_lava", "linewright:ventilador_fuego", "create:splashing", "create:haunting" -> 150 * 4 / 64.0;   // 64 a la vez
            case "linewright:crafter", "create:mechanical_crafting" -> (slots + 1) * 1000.0 / Mth.clamp(rpm, 4, 250);
            case "minecraft:crafting", "minecraft:smithing", "minecraft:smithing_transform", "farmersdelight:cutting",
                 "linewright:agua", "linewright:blaze", "linewright:calor", "linewright:servir", "ae2:transform", "ae2:transform_explosion" -> 0;
            default -> stage.getPath().endsWith("_blowing") || Solver.machineFor(stage).toString().equals("create:encased_fan") ? 150 * 4 / 64.0 : duration > 0 ? duration : 100;
        };
    }
    /** Lo que cambia con una sola maquina siempre surtida, medido en el juego: la mezcladora ya no sube entre tandas, y a los ensambladores una tolva les entrega de una en una. */
    private static double alone(Solver.Node n, ResourceLocation s) {
        return switch (s.toString()) {
            case "create:mixing", "linewright:sin_forma" -> -40;
            case "linewright:crafter", "create:mechanical_crafting" -> 5 * n.slots;
            default -> 0;
        };
    }
    private static int log2(int n) { return n <= 1 ? 0 : 31 - Integer.numberOfLeadingZeros(n); }

    /** Pone en el nodo cuantos juegos de maquinas necesita y cuantas piezas de cada una. */
    static void apply(Solver.Node n, int minutes, int rpm, boolean one) {
        n.groups = 1;
        n.load = 0;
        n.need.clear();
        if (n.isBase()) return;
        double have = minutes * 1200.0;
        Map<ResourceLocation, Double> load = new LinkedHashMap<>();
        // En una secuencia cada paso lleva su propia maquina, aunque se repita: cada desplegador trae otra cosa en la mano
        for (ResourceLocation s : n.stages) {
            double t = (ticks(s, rpm, n.duration, n.slots) + (one ? alone(n, s) : 0)) * n.crafts * n.loops;
            n.load = Math.max(n.load, load.merge(s, t, Double::sum) / have);
            if (Granja.is(n)) {
                int many = s.toString().equals(Granja.DRILL) ? (int) Math.max(1, Math.min(Granja.DRILLS, Math.ceil(n.load - 1e-9))) : 1;
                // La tolva no pasa mas de 150 por minuto
                n.load = Math.max(n.load / many, n.crafts / (150.0 * minutes));
                add(n, Solver.machineFor(s).toString(), many);
                if (!s.toString().equals(Granja.DRILL)) { add(n, "create:deployer", 1); add(n, "create:mechanical_bearing", 1); }
                continue;
            }
            int g = one ? 1 : (int) Math.min(9999, Math.max(1, Math.ceil(t / have - 1e-9)));
            n.groups = Math.max(n.groups, g);
            int per = switch (s.toString()) { case "linewright:crafter", "create:mechanical_crafting" -> Math.max(1, n.slots); case "create:crushing" -> 2; default -> 1; };
            add(n, Solver.machineFor(s).toString(), g * per);
            switch (s.toString()) {
                case "create:mixing", "linewright:sin_forma", "create:compacting", "linewright:compactar" -> {
                    add(n, "create:basin", g);
                    if (!n.heat.isEmpty() && !n.heat.equals("none")) add(n, "create:blaze_burner", g);
                }
                default -> {
                    Addon.Medio m = Solver.machineFor(s).toString().equals("create:encased_fan") ? Addon.medium(s.toString()) : null;
                    if (m != null) add(n, m.item().toString(), g);
                }
            }
        }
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
    public static void forget() { IMPACT.clear(); Energia.forget(); Addon.forget(); }
    private static void add(Solver.Node n, String id, int c) { n.need.merge(ResourceLocation.parse(id), c, Integer::sum); }
}
