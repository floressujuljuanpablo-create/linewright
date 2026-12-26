package mx.linewright.client;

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

    static void ask(List<Solver.Node> nodes, Collection<ResourceLocation> machines) {
        if (!supported()) return;
        LinkedHashSet<String> k = new LinkedHashSet<>();
        for (Solver.Node n : nodes) k.add(Solver.key(n.thing));
        for (ResourceLocation m : machines) k.add("i:" + m);
        for (Solver.Node n : nodes) n.any.stream().limit(40).forEach(t -> k.add(Solver.key(t)));     // al final: si no caben todos, se pierde lo menos importante
        k.removeIf(s -> s.length() > 200);
        PacketDistributor.sendToServer(new ExistenciasPayload(k.stream().limit(ExistenciasPayload.MAX).toList()));
    }
    static void answer(ExistenciasPayload.Respuesta p) {
        if (p.mine().size() != p.want().size() || p.chests().size() != p.want().size()) return;
        HAVE.clear();
        for (int i = 0; i < p.want().size(); i++) { Thing t = Solver.thing(p.want().get(i)); if (t != null) HAVE.put(t, new long[]{p.mine().get(i), p.chests().get(i)}); }
        linked = p.linked(); away = p.away(); known = true;
    }

    enum Clase { BASE, HECHO, MAQUINA }
    /** need = lo que pide el plano, ya sin lo que cubren las piezas hechas; use = cuanto de eso ya se tiene. */
    record Renglon(Clase clase, Thing thing, long need, long use, long mine, long chest, List<Thing> also) { long missing() { return need - use; } }

    /**
     * Baja desde el objeto final: si ya hay laminas de hierro hechas, pide menos lingotes. El objeto final no se descuenta,
     * porque el plano es para producir esa cantidad. Cada pieza que se tiene se aparta una sola vez.
     * Si las recetas aceptan cualquier tronco, cuentan todos, menos los que el plano pide por su nombre en otra parte.
     */
    static List<Renglon> compare(List<Solver.Node> nodes, Map<ResourceLocation, Integer> machines) {
        Map<Thing, Long> left = new HashMap<>();
        HAVE.forEach((t, h) -> left.put(t, h[0] + h[1]));
        Map<Solver.Node, Long> ask = new IdentityHashMap<>();
        Map<Thing, long[]> base = new LinkedHashMap<>(), made = new LinkedHashMap<>();
        Set<Thing> named = new HashSet<>();
        for (Solver.Node n : nodes) named.add(n.thing);
        Map<Thing, Set<Thing>> also = new HashMap<>();
        for (Solver.Node n : nodes) {
            boolean root = n == nodes.get(0);
            long need = root ? n.count : ask.getOrDefault(n, 0L);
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
            if (n.isBase()) add(base, n.thing, need, use); else if (use > 0) add(made, n.thing, need, use);
            long rest = need - use;
            if (n.isBase() || rest <= 0) continue;
            long crafts = (long) Math.ceil((double) n.crafts * rest / Math.max(1, n.count) - 1e-6);
            for (int i = 0; i < n.children.size(); i++) {
                Solver.Node c = n.children.get(i);
                long a = n.amounts.get(i);
                ask.merge(c, c.keep ? a : (long) Math.ceil((double) a * crafts / Math.max(1, n.crafts) - 1e-6), Long::sum);
            }
        }
        List<Renglon> l = new ArrayList<>();
        rows(l, Clase.BASE, base, also);
        rows(l, Clase.HECHO, made, also);
        Map<Thing, long[]> mac = new LinkedHashMap<>();
        machines.forEach((id, c) -> { Thing t = Thing.of(PlanData.stackOf(id).getItem()); add(mac, t, c, Math.min(c, Math.max(0, left.getOrDefault(t, 0L)))); });
        rows(l, Clase.MAQUINA, mac, Map.of());
        return l;
    }
    private static void add(Map<Thing, long[]> m, Thing t, long need, long use) { long[] v = m.computeIfAbsent(t, k -> new long[2]); v[0] += need; v[1] += use; }
    private static void rows(List<Renglon> l, Clase k, Map<Thing, long[]> m, Map<Thing, Set<Thing>> also) {
        List<Renglon> r = new ArrayList<>();
        m.forEach((t, v) -> {
            long[] h = HAVE.getOrDefault(t, NADA).clone();
            List<Thing> a = List.copyOf(also.getOrDefault(t, Set.of()));
            for (Thing o : a) { h[0] += HAVE.get(o)[0]; h[1] += HAVE.get(o)[1]; }
            r.add(new Renglon(k, t, v[0], v[1], h[0], h[1], a));
        });
        r.sort(Comparator.comparing((Renglon x) -> x.missing() <= 0));     // lo que falta va primero
        l.addAll(r);
    }
}
