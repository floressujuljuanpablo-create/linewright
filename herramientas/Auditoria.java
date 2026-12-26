package mx.linewright;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import java.util.*;

@EventBusSubscriber(modid = Linewright.MODID)
public class Auditoria {
    static Map<Thing, String> bad = new TreeMap<>(Comparator.comparing(t -> t.id().toString() + t.isFluid()));
    static int cut, cyc, src, total;
    static Map<String, Integer> weak = new HashMap<>();
    static Map<String, Integer> cuts = new HashMap<>();
    static Map<String, String> types = new TreeMap<>();
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void on(ServerStartedEvent ev) {
        var s = ev.getServer(); long t0 = System.currentTimeMillis();
        // Igual que en el juego: las recetas pasan por la red antes de leerse
        List<net.minecraft.world.item.crafting.RecipeHolder<?>> rt = new ArrayList<>(); int bad2 = 0;
        for (var h : s.getRecipeManager().getRecipes()) try {
            var buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), s.registryAccess());
            net.minecraft.world.item.crafting.RecipeHolder.STREAM_CODEC.encode(buf, h); rt.add(net.minecraft.world.item.crafting.RecipeHolder.STREAM_CODEC.decode(buf));
        } catch (Exception e) { bad2++; }
        System.out.println("AUD red " + rt.size() + " fallan " + bad2);
        s.getRecipeManager().replaceRecipes(rt);
        for (var h : rt) if (h.id().toString().equals("create:mixing/chocolate")) System.out.println("AUD json " + Solver.encode(h.value(), s.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE)));
        Solver sv = new Solver(s.getRecipeManager(), s.registryAccess());
        System.out.println("AUD solver " + (System.currentTimeMillis() - t0) + " ms; sin leer " + sv.skipped);
        for (Item it : BuiltInRegistries.ITEM) { if (it == Items.AIR) continue; total++; Solver.Node r = sv.solve(it, 64); visit(r, r); }
        System.out.println("AUD items " + total + " hojas con origen " + src + " cortadas " + cut + " ciclo " + cyc);
        cuts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(40).forEach(e -> System.out.println("AUD corte " + e));
        weak.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).forEach(e -> System.out.println("AUD debil " + e));
        types.forEach((k, v) -> System.out.println("AUD tipo " + k + " -> " + v));
        StringBuilder b = new StringBuilder(); bad.forEach((k, v) -> b.append(k.isFluid() ? "fluid:" : "").append(k.id()).append("<").append(v).append(" "));
        try { java.nio.file.Files.writeString(java.nio.file.Path.of(System.getenv("ORIGENES") + ".faltan"), b.toString().replace(' ', '\n')); } catch (Exception e) { }
        Cuadra.todo(sv);
        System.out.println("AUD faltan " + bad.size());
        for (String id : System.getenv().getOrDefault("VER", "").split(",")) if (!id.isEmpty()) { System.out.println("AUD ==== " + id); print(sv.solve(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id)), 64), 0); }
        for (String id : System.getenv().getOrDefault("LIN", "").split(",")) if (!id.isEmpty()) { System.out.println("AUD ---- " + id); for (var c : Origenes.lines(Thing.of(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id))))) System.out.println("AUD      " + c.getString()); }
    }
    static void visit(Solver.Node n, Solver.Node root) {
        if (n.isBase()) switch (n.why) {
            case SOURCE -> { src++; if (Origenes.weak(n.thing)) weak.merge(n.thing.id() + "=" + Origenes.first(n.thing).getString(), 1, Integer::sum); } case CUT -> { cut++; cuts.merge(n.thing.id() + "", 1, Integer::sum); } case CYCLE -> { cyc++; cuts.merge("ciclo " + n.thing.id(), 1, Integer::sum); }
            case UNKNOWN -> bad.putIfAbsent(n.thing, root == n ? "" : root.thing.id().toString()); }
        else for (var t : n.stages) types.putIfAbsent(t.toString(), Origenes.process(t).getString() + " [" + Solver.machineFor(t) + "]");
        for (var c : n.children) visit(c, root);
    }
    static void print(Solver.Node n, int d) {
        var f = Origenes.first(n.thing);
        System.out.println("AUD " + "   ".repeat(d) + n.thing.amount(n.count) + " " + n.thing.name().getString() + (n.keep ? " (no se gasta)" : "") + " <- " + (n.isBase() ? n.why + ": " + (f == null ? "?" : f.getString()) : Origenes.process(n.type).getString() + (n.heat.isEmpty() ? "" : " " + n.heat) + (n.chance < 1 ? " " + n.chance : "")));
        for (var c : n.children) print(c, d + 1);
    }
}
