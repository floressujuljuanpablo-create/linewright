package mx.linewright.client;

import mx.linewright.Conjunto;
import mx.linewright.PlanData;
import mx.linewright.Solver;
import mx.linewright.Thing;
import mx.linewright.net.ExistenciasPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Lo ultimo que contesto el servidor sobre lo que hay, y la resta contra el plano. */
final class Existencias {
    private Existencias() {}
    /** Por cosa: cuanto trae el jugador y cuanto hay en los cofres marcados. */
    private static final Map<Thing, long[]> HAVE = new HashMap<>();
    private static final long[] NADA = new long[2];
    static int linked, away;
    static boolean known;

    static void forget() { HAVE.clear(); linked = away = 0; known = false; }

    /** Un servidor con la version 1.0 no sabe contestar. */
    static boolean supported() { var c = Minecraft.getInstance().getConnection(); return c != null && c.hasChannel(ExistenciasPayload.TYPE); }

    private static int turn;
    private static long sent;
    /** Devuelve en cuantos ticks hay que volver a preguntar. Si no cabe todo en una pregunta, la reparte en varias. */
    static int ask(List<Solver.Node> nodes, Collection<ResourceLocation> machines, List<Costo> costs) { return ask(nodes, machines, costs, true); }
    /** Con prune se olvida lo que ya no se pregunta; sin el, la pantalla de atras conserva sus cuentas. */
    static int ask(List<Solver.Node> nodes, Collection<ResourceLocation> machines, List<Costo> costs, boolean prune) {
        if (!supported()) return 20;
        // El servidor no contesta dos preguntas en menos de medio segundo
        long ago = net.minecraft.Util.getMillis() - sent;
        if (ago < 520) return (int) (520 - ago) / 50 + 1;
        sent += ago;
        LinkedHashSet<String> k = new LinkedHashSet<>();
        for (Solver.Node n : nodes) k.add(Solver.key(n.thing));
        for (ResourceLocation m : machines) k.add("i:" + m);
        for (Costo c : costs) for (Solver.Node n : c.nodes()) k.add(Solver.key(n.thing));
        for (Solver.Node n : nodes) n.any.stream().limit(40).forEach(t -> k.add(Solver.key(t)));     // al final: si no caben todos, se pierde lo menos importante
        for (Costo c : costs) for (Solver.Node n : c.nodes()) n.any.stream().limit(40).forEach(t -> k.add(Solver.key(t)));
        k.removeIf(s -> s.length() > 200);
        int parts = Math.max(1, Math.min(12, (k.size() + ExistenciasPayload.MAX - 1) / ExistenciasPayload.MAX));
        turn = (turn + 1) % parts;
        PacketDistributor.sendToServer(new ExistenciasPayload(k.stream().skip((long) turn * ExistenciasPayload.MAX).limit(ExistenciasPayload.MAX).toList()));
        if (prune) HAVE.keySet().removeIf(t -> !k.contains(Solver.key(t)));
        return parts > 1 ? ExistenciasPayload.EVERY / 2 + 2 : 20;
    }
    static void answer(ExistenciasPayload.Respuesta p) {
        if (p.mine().size() != p.want().size() || p.chests().size() != p.want().size()) return;
        for (int i = 0; i < p.want().size(); i++) { Thing t = Solver.thing(p.want().get(i)); if (t != null) HAVE.put(t, new long[]{p.mine().get(i), p.chests().get(i)}); }
        linked = p.linked(); away = p.away(); known = true;
    }

    enum Clase { BASE, HECHO, MAQUINA }
    /** need = lo que pide el plano, ya sin lo que cubren las piezas hechas; use = cuanto de eso ya se tiene. */
    record Renglon(Clase clase, Thing thing, long need, long use, long mine, long chest, List<Thing> also, long machines) { long missing() { return need - use; } }

    /** Lo que cuesta fabricar una maquina del plano: la cantidad que se pide y sus pasos, desde ella hasta lo que se junta. */
    record Costo(ResourceLocation id, List<Solver.Node> nodes) {}

    /**
     * Baja desde el objeto final: si ya hay laminas de hierro hechas, pide menos lingotes. El objeto final no se descuenta,
     * porque el plano es para producir esa cantidad. Cada pieza que se tiene se aparta una sola vez.
     * Si las recetas aceptan cualquier tronco, cuentan todos, menos los que el plano pide por su nombre en otra parte.
     * Con costs, las maquinas que faltan tambien se bajan hasta lo que hay que juntar, una sola vez.
     */
    static List<Renglon> compare(List<Solver.Node> nodes, Map<ResourceLocation, Integer> machines, List<Costo> costs) { return compareAll(List.of(nodes), machines, costs); }
    /** Lo mismo con varias lineas, una tras otra: lo que aparta una ya no lo tiene la siguiente. */
    static List<Renglon> compareAll(List<List<Solver.Node>> lines, Map<ResourceLocation, ? extends Number> machines, List<Costo> costs) {
        Cuenta c = new Cuenta();
        for (List<Solver.Node> l : lines) for (Solver.Node n : l) c.named.add(n.thing);
        for (List<Solver.Node> l : lines) c.walk(l, l.isEmpty() ? 0 : l.get(0).count, false);
        Map<Thing, long[]> mac = new LinkedHashMap<>();
        Map<ResourceLocation, Long> lack = new HashMap<>();
        machines.forEach((id, count) -> {
            long n = count.longValue();
            Thing t = Thing.of(PlanData.stackOf(id).getItem());
            long use = Math.min(n, Math.max(0, c.left.getOrDefault(t, 0L)));
            c.left.merge(t, -use, Long::sum);
            add(mac, t, n, use);
            lack.put(id, n - use);
        });
        // Primero elige el plano; lo que piden las maquinas se aparta despues, con lo que sobro
        costs = costs.stream().filter(k -> lack.getOrDefault(k.id(), 0L) > 0 && !k.nodes().get(0).isBase()).toList();
        for (Costo k : costs) for (Solver.Node n : k.nodes()) c.named.add(n.thing);
        for (Costo k : costs) c.walk(k.nodes(), lack.get(k.id()), true);
        List<Renglon> l = new ArrayList<>();
        c.rows(l, Clase.BASE, c.base);
        c.rows(l, Clase.HECHO, c.made);
        c.also.clear();
        c.rows(l, Clase.MAQUINA, mac);
        return l;
    }
    private static final class Cuenta {
        final Map<Thing, Long> left = new HashMap<>(), extra = new HashMap<>();
        final Map<Thing, long[]> base = new LinkedHashMap<>(), made = new LinkedHashMap<>();
        final Set<Thing> named = new HashSet<>();
        final Map<Thing, Set<Thing>> also = new HashMap<>();
        Cuenta() { HAVE.forEach((t, h) -> left.put(t, h[0] + h[1])); }

        void walk(List<Solver.Node> nodes, long count, boolean machine) {
            Map<Solver.Node, Long> ask = new IdentityHashMap<>();
            for (Solver.Node n : nodes) {
                boolean root = n.want > 0;
                long need = (root ? machine ? count : n.want : 0) + ask.getOrDefault(n, 0L);
                if (need <= 0) continue;
                long use = root && !n.isBase() ? 0 : Math.min(need, left.getOrDefault(n.thing, 0L));
                left.merge(n.thing, -use, Long::sum);
                if (!root) for (Thing t : n.any) {
                    if (named.contains(t) || HAVE.getOrDefault(t, NADA)[0] + HAVE.getOrDefault(t, NADA)[1] <= 0) continue;
                    also.computeIfAbsent(n.thing, x -> new LinkedHashSet<>()).add(t);
                    long more = Math.min(need - use, left.getOrDefault(t, 0L));
                    left.merge(t, -more, Long::sum);
                    use += more;
                }
                if (n.isBase()) { add(base, n.thing, need, use); if (machine) extra.merge(n.thing, need, Long::sum); }
                else if (use > 0) add(made, n.thing, need, use);
                long rest = need - use;
                if (n.isBase() || rest <= 0) continue;
                long crafts = (long) Math.ceil((double) n.crafts * rest / Math.max(1, n.count) - 1e-6);
                for (int i = 0; i < n.children.size(); i++) {
                    Solver.Node c = n.children.get(i);
                    long a = n.amounts.get(i);
                    ask.merge(c, c.keep ? a : (long) Math.ceil((double) a * crafts / Math.max(1, n.crafts) - 1e-6), Long::sum);
                }
            }
        }
        void rows(List<Renglon> l, Clase k, Map<Thing, long[]> m) {
            List<Renglon> r = new ArrayList<>();
            m.forEach((t, v) -> {
                long[] h = HAVE.getOrDefault(t, NADA).clone();
                List<Thing> a = List.copyOf(also.getOrDefault(t, Set.of()));
                for (Thing o : a) { h[0] += HAVE.get(o)[0]; h[1] += HAVE.get(o)[1]; }
                r.add(new Renglon(k, t, v[0], v[1], h[0], h[1], a, k == Clase.BASE ? extra.getOrDefault(t, 0L) : 0));
            });
            r.sort(Comparator.comparing((Renglon x) -> x.missing() <= 0));     // lo que falta va primero
            l.addAll(r);
        }
    }
    private static void add(Map<Thing, long[]> m, Thing t, long need, long use) { long[] v = m.computeIfAbsent(t, k -> new long[2]); v[0] = Conjunto.sum(v[0], need); v[1] += use; }
}
