package mx.linewright;

import com.mojang.serialization.Codec;

import java.util.List;

/** Lo mas que puede ocupar una linea construida, en bloques, visto por quien la coloca: ancho, largo y alto. 0 = sin limite. */
public record Espacio(int wide, int deep, int high) {
    public static final int MAX = 256;
    public static final Espacio FREE = new Espacio(0, 0, 0);
    public static final Codec<Espacio> CODEC = Codec.INT.listOf().xmap(l -> l.size() == 3 ? new Espacio(l.get(0), l.get(1), l.get(2)).sanitized() : FREE, e -> List.of(e.wide, e.deep, e.high));

    public Espacio sanitized() { return new Espacio(clamp(wide), clamp(deep), clamp(high)); }
    private static int clamp(int v) { return Math.max(0, Math.min(v, MAX)); }
    public boolean free() { return wide == 0 && deep == 0 && high == 0; }
    /** "15 × 10 × 5"; lo que no tiene limite sale con una raya. */
    public String text() { return side(wide) + " × " + side(deep) + " × " + side(high); }
    private static String side(int v) { return v == 0 ? "–" : String.valueOf(v); }
}
