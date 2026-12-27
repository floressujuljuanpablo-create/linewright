package mx.linewright;

import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** La suma de varias lineas que trabajan a la vez: maquinas, estres y lo que gastan por hora. */
public record Conjunto(List<Linea> lines, Map<ResourceLocation, Long> machines, double stress, Map<Thing, Double> hourly, Map<Thing, List<Linea>> makers) {
    public static final Conjunto EMPTY = of(List.of());

    /** Una linea ya calculada. base = lo que pide en una vuelta, sin descontar nada; hourly = lo mismo por hora, sin moldes ni herramientas. */
    public record Linea(PlanSpec spec, List<Solver.Node> nodes, Map<ResourceLocation, Integer> machines, double stress, long steps, Map<Thing, Long> base, Map<Thing, Double> hourly) {
        /** spec ya saneado: minutes y rpm nunca son cero. */
        public static Linea of(PlanSpec spec, List<Solver.Node> nodes) {
            Map<ResourceLocation, Integer> m = Solver.machines(nodes);
            double su = 0;
            for (var e : m.entrySet()) su += Ritmo.impact(e.getKey()) * spec.rpm() * e.getValue();
            Map<Thing, Long> base = new LinkedHashMap<>();
            Map<Thing, Double> hourly = new HashMap<>();
            for (Solver.Node n : nodes) if (n.isBase()) {
                base.merge(n.thing, n.count, Conjunto::sum);
                if (!n.keep) hourly.merge(n.thing, n.count * 60.0 / spec.minutes(), Double::sum);
            }
            return new Linea(spec, nodes, m, su, nodes.stream().filter(n -> !n.isBase()).count(), base, hourly);
        }
        public String title() { return spec.name().isBlank() ? PlanData.stackOf(spec.target()).getHoverName().getString() : spec.name(); }
    }

    public static Conjunto of(List<Linea> lines) {
        Map<ResourceLocation, Long> m = new LinkedHashMap<>();
        Map<Thing, Double> hourly = new HashMap<>();
        Map<Thing, List<Linea>> makers = new HashMap<>();
        double su = 0;
        for (Linea l : lines) {
            l.machines().forEach((id, c) -> m.merge(id, (long) c, Conjunto::sum));
            l.hourly().forEach((t, c) -> hourly.merge(t, c, Double::sum));
            su += l.stress();
            for (Solver.Node root : l.nodes()) if (root.want > 0 && !root.isBase()) makers.computeIfAbsent(root.thing, t -> new ArrayList<>()).add(l);
        }
        return new Conjunto(List.copyOf(lines), m, su, hourly, makers);
    }

    /** Suma de cantidades positivas que se queda en el maximo en vez de dar la vuelta. */
    public static long sum(long a, long b) { return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b; }
}
