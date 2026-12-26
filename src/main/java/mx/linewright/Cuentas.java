package mx.linewright;

import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.ToDoubleFunction;

/** Cuentas sobre lineas ya calculadas: que falta para producir mas y que cuesta cada receta. Aqui no se dibuja nada. */
public final class Cuentas {
    private Cuentas() {}
    /** Tope de juegos de maquinas por paso (ver Ritmo): de ahi en adelante el numero ya no dice la verdad. */
    private static final int TOPE = 9999;

    // ---------- ampliar una linea ----------

    public record Cambio(ResourceLocation id, int have, int need) { public int add() { return need - have; } }
    /** Un paso que necesita mas maquinas, con el detalle de cada una. */
    public record Paso(Thing thing, int have, int need, List<Cambio> machines) {}
    /** have y need son totales de maquinas; igual = pasos que alcanzan como estan; tope = la cuenta se quedo corta. */
    public record Ampliacion(List<Cambio> machines, List<Paso> steps, int igual, long have, long add, double su, double suMas, boolean tope) {}

    /** La misma linea calculada con dos cantidades. Nunca pide quitar maquinas. */
    public static Ampliacion ampliar(List<Solver.Node> now, List<Solver.Node> want, int rpm) {
        List<Paso> steps = new ArrayList<>();
        Map<ResourceLocation, Integer> have = Solver.machines(now), plus = new LinkedHashMap<>();
        int igual = 0;
        boolean tope = false;
        for (int i = 0; i < Math.min(now.size(), want.size()); i++) {       // mismas recetas: los pasos salen en el mismo orden
            Solver.Node a = now.get(i), b = want.get(i);
            if (b.isBase()) continue;
            tope |= b.groups >= TOPE || b.count < 0;
            List<Cambio> c = new ArrayList<>();
            b.need.forEach((id, n) -> { int h = a.need.getOrDefault(id, 0); if (n > h) { c.add(new Cambio(id, h, n)); plus.merge(id, n - h, Integer::sum); } });
            if (c.isEmpty()) igual++;
            else steps.add(new Paso(b.thing, total(a), Math.max(total(a), total(b)), c));
        }
        List<Cambio> l = new ArrayList<>();
        double su = 0, mas = 0;
        long sum = 0, add = 0;
        for (var e : have.entrySet()) {
            int p = plus.getOrDefault(e.getKey(), 0);
            sum += e.getValue(); add += p;
            su += Ritmo.impact(e.getKey()) * rpm * e.getValue();
            mas += Ritmo.impact(e.getKey()) * rpm * p;
            if (p > 0) l.add(new Cambio(e.getKey(), e.getValue(), e.getValue() + p));
        }
        l.sort(Comparator.comparingInt(Cambio::add).reversed());
        return new Ampliacion(l, steps, igual, sum, add, su, mas, tope);
    }
    private static int total(Solver.Node n) { return n.need.values().stream().mapToInt(i -> i).sum(); }

    // ---------- comparar recetas ----------

    /** Lo que cuesta la linea entera con una receta. unknown = materiales que no se sabe de donde sacar; circular = los que salen de esta misma linea; corta = la cadena no se pudo desglosar completa. */
    public record Alternativa(Solver.Opcion op, boolean posible, boolean corta, Map<Thing, Long> materials, Set<Thing> tools, Set<Thing> unknown, Set<Thing> circular,
                              double items, double mb, long machines, double su) {
        /** Un solo numero para comparar: una cubeta vale como una pieza. */
        double raw() { return items + mb / 1000; }
        Set<Thing> doubts() { Set<Thing> s = new HashSet<>(unknown); s.addAll(circular); return s; }
    }

    /** all = la linea ya calculada eligiendo op para esa cosa. */
    public static Alternativa medir(Solver.Opcion op, Thing thing, List<Solver.Node> all, int rpm) {
        boolean posible = false, corta = false;
        Map<Thing, Long> mat = new LinkedHashMap<>();
        Set<Thing> tools = new LinkedHashSet<>(), unknown = new LinkedHashSet<>(), circular = new LinkedHashSet<>();
        double items = 0, mb = 0, su = 0;
        long machines = 0;
        for (Solver.Node n : all) {
            if (n.thing.equals(thing) && n.recipe.equals(op.recipe())) posible = true;
            corta |= n.limit || n.count < 0;            // negativo: la cantidad ya no cupo en un long
            if (!n.isBase()) continue;
            if (n.why == Solver.Why.UNKNOWN) unknown.add(n.thing);
            if (n.why == Solver.Why.CYCLE) circular.add(n.thing);
            if (n.keep) { tools.add(n.thing); continue; }
            mat.merge(n.thing, n.count, Long::sum);
            if (n.thing.isFluid()) mb += n.count; else items += n.count;
        }
        tools.removeAll(mat.keySet());
        for (var e : Solver.machines(all).entrySet()) { machines += e.getValue(); su += Ritmo.impact(e.getKey()) * rpm * e.getValue(); }
        return new Alternativa(op, posible, corta, mat, tools, unknown, circular, items, mb, machines, su);
    }

    /** Por alternativa: si es la mejor en materiales, maquinas y SU. Si todas empatan no se marca ninguna. */
    public static boolean[][] mejores(List<Alternativa> l) {
        boolean[][] best = new boolean[l.size()][3];
        // Lo que ninguna receta evita no cuenta en contra de una sola
        Set<Thing> common = null;
        for (Alternativa a : l) if (a.posible()) { if (common == null) common = a.doubts(); else common.retainAll(a.doubts()); }
        List<Integer> ok = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) if (l.get(i).posible() && !l.get(i).corta() && common.containsAll(l.get(i).doubts())) ok.add(i);
        List<ToDoubleFunction<Alternativa>> by = List.of(Alternativa::raw, Alternativa::machines, Alternativa::su);
        for (int k = 0; k < 3; k++) {
            var f = by.get(k);
            double min = ok.stream().mapToDouble(i -> f.applyAsDouble(l.get(i))).min().orElse(0), max = ok.stream().mapToDouble(i -> f.applyAsDouble(l.get(i))).max().orElse(0);
            if (max - min > 1e-6) for (int i : ok) best[i][k] = f.applyAsDouble(l.get(i)) - min <= 1e-6;
        }
        return best;
    }
}
