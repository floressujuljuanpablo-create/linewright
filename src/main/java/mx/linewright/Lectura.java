package mx.linewright;

import mx.linewright.net.LecturaPayload.Grupo;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Function;

/** Convierte lo que se vio hacer a una fabrica en un plano: que produce, con que recetas y cuanto. Aqui no se dibuja nada. */
public final class Lectura {
    private Lectura() {}
    public static final int MINUTES = 10;
    /** spec = null si todavia no se sabe que produce; idle = maquinas que no se han visto trabajar, y cuantas; all = todas. */
    public record Plano(PlanSpec spec, Map<String, Integer> idle, int all) {}

    public static Plano plan(List<Grupo> groups, Function<PlanSpec, List<Solver.Node>> solve) {
        int all = 0;
        Map<String, Integer> idle = new LinkedHashMap<>();
        Map<String, List<Grupo>> made = new LinkedHashMap<>();
        Map<String, Integer> fans = new HashMap<>(), rpms = new TreeMap<>(Comparator.reverseOrder());
        Set<String> used = new HashSet<>();
        for (Grupo g : groups) {
            all += g.count();
            if (g.rpm() > 0) rpms.merge(String.format(Locale.ROOT, "%03d", g.rpm()), g.count(), Integer::sum);
            if (!g.stage().isEmpty()) { fans.merge(g.stage(), g.count(), Integer::sum); continue; }
            if (g.outs().isEmpty()) idle.merge(g.block(), g.count(), Integer::sum);
            for (String o : g.outs()) made.computeIfAbsent(o, k -> new ArrayList<>()).add(g);
            for (String i : g.ins()) if (!g.outs().contains(i)) used.add(i);
        }
        int rpm = rpms.entrySet().stream().max(Map.Entry.comparingByValue()).map(e -> Integer.parseInt(e.getKey())).orElse(128);
        List<String> ends = new ArrayList<>(made.keySet());
        ends.removeIf(k -> k.startsWith("f:"));
        if (ends.stream().anyMatch(k -> !used.contains(k))) ends.removeIf(used::contains);
        PlanSpec best = null;
        int most = -1;
        // Con varios productos, el plano es del que ocupa mas pasos de la fabrica
        for (String k : ends.subList(0, Math.min(6, ends.size()))) {
            Thing t = Solver.thing(k);
            if (t == null || t.item() == null) continue;
            PlanSpec p = recipes(new PlanSpec(t.id(), 1, "", MINUTES, Math.max(1, Math.min(256, rpm)), false, Map.of()), made, fans.keySet(), solve);
            Set<String> in = new HashSet<>();
            for (Solver.Node n : solve.apply(p)) if (!n.isBase()) in.add(Solver.key(n.thing));
            int score = (int) made.keySet().stream().filter(in::contains).count();
            if (score > most) { most = score; best = p; }
        }
        return new Plano(best == null || most == 0 ? null : amount(best, made, fans, solve), idle, all);
    }

    /** Elige en cada paso la receta que se vio. Lo que la fabrica usa pero no hace, le llega de fuera. */
    private static PlanSpec recipes(PlanSpec p, Map<String, List<Grupo>> made, Set<String> fans, Function<PlanSpec, List<Solver.Node>> solve) {
        Map<String, String> choices = new LinkedHashMap<>();
        Set<String> known = new HashSet<>();
        String target = "i:" + p.target();
        for (int turn = 0; turn < 40 && choices.size() < PlanSpec.MAX_CHOICES; turn++) {
            boolean more = false;
            for (Solver.Node n : solve.apply(with(p, p.qty(), choices))) {
                String key = Solver.key(n.thing);
                if (known.contains(key)) continue;
                known.add(key);
                String pick = option(n, made.getOrDefault(key, List.of()), fans, made.keySet());
                if (pick == null && !made.containsKey(key) && !key.equals(target)) pick = n.isBase() ? null : "";
                if (pick == null || pick.equals(n.recipe) && !n.isBase()) continue;
                choices.put(key, pick);
                more = true;
                break;                  // con otra receta cambia todo lo que sigue
            }
            if (!more) break;
        }
        return with(p, p.qty(), choices);
    }
    private static String option(Solver.Node n, List<Grupo> by, Set<String> fans, Set<String> made) {
        String best = null;
        int top = 0;
        for (Solver.Opcion o : n.options) {
            int score = 0;
            for (Grupo g : by) {
                if (o.stages().stream().noneMatch(s -> Solver.machineFor(s).toString().equals(g.block()))) continue;
                int same = (int) o.inputs().stream().map(Solver::key).filter(g.ins()::contains).count();
                score = Math.max(score, 10 + 20 * same - 5 * (o.inputs().size() - same));
            }
            // A los ventiladores no se les ve el objeto: cuentan si soplan lo que pide la receta
            if (by.isEmpty() && o.stages().stream().anyMatch(s -> fans.contains(s.toString()))) score = o.inputs().stream().map(Solver::key).anyMatch(made::contains) ? 40 : 5;
            if (score > top) { top = score; best = o.recipe(); }
        }
        return best;
    }

    /** Lo mas que alcanzan a hacer esas maquinas en el tiempo del plano. */
    private static PlanSpec amount(PlanSpec p, Map<String, List<Grupo>> made, Map<String, Integer> fans, Function<PlanSpec, List<Solver.Node>> solve) {
        Map<String, Integer> have = new HashMap<>();
        for (Solver.Node n : solve.apply(p)) n.need.forEach((id, least) -> {
            int c = made.getOrDefault(Solver.key(n.thing), List.of()).stream().filter(g -> g.block().equals(id.toString())).mapToInt(Grupo::count).sum();
            if (id.toString().equals("create:encased_fan")) for (ResourceLocation s : n.stages) c = Math.max(c, fans.getOrDefault(s.toString(), 0));
            if (c > 0) have.put(Solver.key(n.thing) + "|" + id, Math.max(c, least));
        });
        int low = 1, high = 1_000_000;
        if (have.isEmpty()) return p;
        while (low < high) {
            int mid = (int) (((long) low + high + 1) / 2);
            boolean ok = solve.apply(with(p, mid, p.choices())).stream().allMatch(n -> n.need.entrySet().stream().allMatch(e -> e.getValue() <= have.getOrDefault(Solver.key(n.thing) + "|" + e.getKey(), Integer.MAX_VALUE)));
            if (ok) low = mid; else high = mid - 1;
        }
        return with(p, low, p.choices());
    }
    private static PlanSpec with(PlanSpec p, int qty, Map<String, String> choices) { return new PlanSpec(p.target(), qty, p.name(), p.minutes(), p.rpm(), p.manual(), new LinkedHashMap<>(choices)); }
}
