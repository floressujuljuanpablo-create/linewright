package mx.linewright;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Preferencias de cada jugador, en su juego. */
public final class Ajustes {
    private Ajustes() {}
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();
    /** La lista de materiales suma tambien lo que cuesta fabricar las maquinas que faltan. */
    public static final ModConfigSpec.BooleanValue COSTO_MAQUINAS = B.comment("Add the cost of the missing machines to the materials list").define("machineCost", false);
    public static final ModConfigSpec SPEC = B.build();

    public static boolean flip(ModConfigSpec.BooleanValue v) { boolean n = !v.get(); v.set(n); SPEC.save(); return n; }
}
