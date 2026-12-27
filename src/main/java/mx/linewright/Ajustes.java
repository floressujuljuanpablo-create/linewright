package mx.linewright;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Preferencias de cada jugador, en su juego. */
public final class Ajustes {
    private Ajustes() {}
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();
    /** La lista de materiales suma tambien lo que cuesta fabricar las maquinas que faltan. */
    public static final ModConfigSpec.BooleanValue COSTO_MAQUINAS = B.comment("Add the cost of the missing machines to the materials list").define("machineCost", false);
    /** Avisa en el chat cuando se para una maquina de una fabrica marcada. */
    public static final ModConfigSpec.BooleanValue AVISOS = B.comment("Tell in chat when a machine of a marked factory stops, and why").define("alerts", true);
    /** La fabrica fantasma ensena solo la capa que sigue. */
    public static final ModConfigSpec.BooleanValue CAPAS = B.comment("The ghost factory shows only the layer you are building").define("layers", true);
    public static final ModConfigSpec SPEC = B.build();

    public static boolean flip(ModConfigSpec.BooleanValue v) { boolean n = !v.get(); v.set(n); SPEC.save(); return n; }
}
