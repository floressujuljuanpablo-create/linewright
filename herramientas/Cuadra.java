package mx.linewright;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import java.util.*;
public class Cuadra {
  static void todo(Solver sv) {
    int bad = 0, maxN = 0, maxB = 0, dup = 0, graphless = 0; String big = ""; Map<String,Integer> cero = new TreeMap<>(); long t0 = System.currentTimeMillis();
    for (Item it : BuiltInRegistries.ITEM) { if (it == Items.AIR) continue;
      var root = sv.solve(it, 64); var all = Solver.order(root); Solver.pace(all, 10, 128);
      Map<Solver.Node, Long> in = new IdentityHashMap<>(); Set<Solver.Node> seen = Collections.newSetFromMap(new IdentityHashMap<>()); Set<Thing> th = new HashSet<>();
      String err = "";
      for (var n : all) { if (!th.add(n.thing)) dup++; seen.add(n); if (n.amounts.size() != n.children.size()) err = "amounts " + n.thing.id();
        for (int i = 0; i < n.children.size(); i++) { var c = n.children.get(i); if (seen.contains(c)) err = "orden " + c.thing.id(); if (c.depth <= n.depth) err = "columna"; in.merge(c, n.amounts.get(i), Long::sum); }
        if (!n.isBase() && n.need.isEmpty()) err = "sin maquina " + n.thing.id();
        if (n.groups > 500) cero.merge(n.stages + "", 1, Integer::sum); }
      for (var n : all) if (n != root && !(in.get(n) >= n.count && (n.keep || in.get(n) - n.count <= 3))) err = "cantidad " + n.thing.id() + " " + in.get(n) + " vs " + n.count;
      var p = Solver.toPlan(root, new PlanSpec(BuiltInRegistries.ITEM.getKey(it), 64, "", 10, 128, false, Map.of()));
      var b = io.netty.buffer.Unpooled.buffer(); PlanData.STREAM_CODEC.encode(b, p); int sz = b.readableBytes(); var q = PlanData.STREAM_CODEC.decode(b);
      if (!q.equals(p)) err = "codec"; if (p.graph().isEmpty()) graphless++; else if (Solver.fromPlan(q).size() != all.size()) err = "vuelta";
      if (all.size() > maxN) maxN = all.size(); if (sz > maxB) { maxB = sz; big = it + " " + all.size(); }
      if (!err.isEmpty() && bad++ < 15) System.out.println("AUD mal " + it + ": " + err); }
    System.out.println("AUD cuadra mal " + bad + " max cuadros " + maxN + " bytes " + maxB + " " + big + " repetidos " + dup + " sin diagrama " + graphless + " muchas " + cero + " ms " + (System.currentTimeMillis() - t0));
    for (String id : List.of("create:precision_mechanism", "create:mechanical_press", "create:fluid_pipe")) { var all = Solver.order(sv.solve(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id)), 64)); Solver.pace(all, 10, 128);
      System.out.println("AUD == " + id); for (var n : all) System.out.println("AUD   " + n.thing.id() + " " + n.count + " op " + n.crafts + "x" + n.loops + " <- " + n.stages + " x" + n.groups + " " + n.need + " amounts " + n.amounts);
      System.out.println("AUD   sobra " + Solver.leftovers(all).entrySet().stream().map(e -> e.getKey().id() + "=" + e.getValue()).toList()); }
  }
}
