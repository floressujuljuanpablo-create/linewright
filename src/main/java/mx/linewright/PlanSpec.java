package mx.linewright;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

/** Lo que se eligio para armar un plano: con esto se vuelve a calcular igual. source = con su fuente de giro; keep = piezas a mantener en el barril del resultado, 0 para que nunca pare; style = el edificio (ver Estilo). */
public record PlanSpec(ResourceLocation target, int qty, String name, int minutes, int rpm, boolean manual, Map<String, String> choices, Espacio space, boolean belts, boolean mini, boolean source, int keep, String style) {
    public PlanSpec(ResourceLocation target, int qty, String name, int minutes, int rpm, boolean manual, Map<String, String> choices, Espacio space, boolean belts, boolean mini, boolean source, int keep) { this(target, qty, name, minutes, rpm, manual, choices, space, belts, mini, source, keep, ""); }
    public PlanSpec(ResourceLocation target, int qty, String name, int minutes, int rpm, boolean manual, Map<String, String> choices) { this(target, qty, name, minutes, rpm, manual, choices, Espacio.FREE, false, false, false, 0); }
    public static final int MAX_NAME = 40, MAX_CHOICES = 200;
    public static final Codec<PlanSpec> CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceLocation.CODEC.fieldOf("target").forGetter(PlanSpec::target),
            Codec.INT.fieldOf("qty").forGetter(PlanSpec::qty),
            Codec.STRING.optionalFieldOf("name", "").forGetter(PlanSpec::name),
            Codec.INT.optionalFieldOf("minutes", 10).forGetter(PlanSpec::minutes),
            Codec.INT.optionalFieldOf("rpm", 128).forGetter(PlanSpec::rpm),
            Codec.BOOL.optionalFieldOf("manual", false).forGetter(PlanSpec::manual),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("choices", Map.of()).forGetter(PlanSpec::choices),
            Espacio.CODEC.optionalFieldOf("space", Espacio.FREE).forGetter(PlanSpec::space),
            Codec.BOOL.optionalFieldOf("belts", false).forGetter(PlanSpec::belts),
            Codec.BOOL.optionalFieldOf("mini", false).forGetter(PlanSpec::mini),
            Codec.BOOL.optionalFieldOf("source", false).forGetter(PlanSpec::source),
            Codec.INT.optionalFieldOf("keep", 0).forGetter(PlanSpec::keep),
            Codec.STRING.optionalFieldOf("style", "").forGetter(PlanSpec::style)
    ).apply(i, PlanSpec::new));

    /** Lo mismo, en compacto. */
    PlanSpec compact() { return new PlanSpec(target, qty, name, minutes, rpm, manual, choices, space, belts, true, source, keep, style); }

    /** Letras que ocupa lo elegido. */
    int weight() { return choices.entrySet().stream().mapToInt(e -> e.getKey().length() + e.getValue().length()).sum(); }

    public PlanSpec sanitized() {
        Map<String, String> c = new LinkedHashMap<>();
        for (var e : choices.entrySet()) {
            if (c.size() >= MAX_CHOICES) break;
            if (e.getKey().length() <= 200 && e.getValue().length() <= 200) c.put(e.getKey(), e.getValue());
        }
        return new PlanSpec(target, Math.max(1, Math.min(qty, 1_000_000)), name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name,
                Math.max(1, Math.min(minutes, 1440)), Math.max(1, Math.min(rpm, 256)), manual, c, space.sanitized(), belts, belts && mini, belts && source, belts && !Pedido.any(c) ? Math.max(0, Math.min(keep, 1_000_000)) : 0, Estilo.clean(style));
    }
}
