package mx.linewright;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Cuantas fuentes de giro hacen falta para un estres dado. La capacidad se lee de Create, asi que respeta la configuracion del servidor. */
public final class Energia {
    private Energia() {}
    /** args: los datos del texto de cada fuente, ya escritos. */
    public record Fuente(ResourceLocation id, long count, int rpm, Object[] args) {}

    /** SU por cada rpm que aporta un bloque; 0 si no es una fuente o no esta Create. */
    static double capacity(String id) { return CAPACITY.computeIfAbsent(id, Energia::read); }
    private static final java.util.Map<String, Double> CAPACITY = new java.util.concurrent.ConcurrentHashMap<>();
    static void forget() { CAPACITY.clear(); sails = 0; }
    private static double read(String id) {
        try {
            Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
            return (Double) Class.forName("com.simibubi.create.api.stress.BlockStressValues").getMethod("getCapacity", Block.class).invoke(null, b);
        } catch (ReflectiveOperationException | LinkageError e) { return 0; }
    }
    /** Velas por cada rpm de un molino; se puede cambiar en la configuracion de Create. */
    static int sailsPerRpm() {
        int n = sails > 0 ? sails : (sails = readSails());
        return n > 0 ? n : 8;          // la configuracion del mundo todavia no carga: se vuelve a preguntar luego
    }
    private static volatile int sails;
    private static int readSails() {
        try {
            Object server = Class.forName("com.simibubi.create.infrastructure.config.AllConfigs").getMethod("server").invoke(null);
            Object kinetics = server.getClass().getField("kinetics").get(server);
            Object v = kinetics.getClass().getField("windmillSailsPerRPM").get(kinetics);
            return Math.max(1, ((Number) v.getClass().getMethod("get").invoke(v)).intValue());
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) { return 0; }
    }

    public static List<Fuente> options(double su) {
        List<Fuente> l = new ArrayList<>();
        wheel(l, "create:large_water_wheel", 4, su);
        wheel(l, "create:water_wheel", 8, su);
        double c = capacity("create:windmill_bearing");
        if (c > 0) {
            // Gira a 1 rpm por cada 8 velas, hasta 16 rpm
            int per = sailsPerRpm();
            long mills = up(su / (c * 16)), rpm = Math.max(1, up(su / c / mills));
            l.add(new Fuente(ResourceLocation.parse("create:windmill_bearing"), mills, (int) rpm, new Object[]{n(rpm * per), rpm, n(c * rpm)}));
        }
        c = capacity("create:steam_engine");
        if (c > 0) {
            // Un motor a tope da 16 veces su capacidad y gasta un nivel de caldera: un Blaze Burner encendido, 4 tanques y 10 mB de agua por tick
            long k = up(su / (c * 16));
            l.add(new Fuente(ResourceLocation.parse("create:steam_engine"), k, 64, new Object[]{n(c * 16), n(k), n(k * 4), n(k * 200)}));
        }
        return l;
    }
    private static void wheel(List<Fuente> l, String id, int rpm, double su) {
        double c = capacity(id) * rpm;
        if (c > 0) l.add(new Fuente(ResourceLocation.parse(id), up(su / c), rpm, new Object[]{n(c), rpm}));
    }
    private static long up(double v) { return Math.max(1, (long) Math.ceil(v - 1e-6)); }
    private static String n(double v) { return String.format(Locale.ROOT, "%,d", Math.round(v)); }
}
