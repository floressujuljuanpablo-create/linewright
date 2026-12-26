package mx.linewright;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Un plano guardado en una hoja: objeto final, cantidad, pasos (con palomita), materiales base, maquinas y el diagrama. */
public record PlanData(ResourceLocation target, int qty, List<Step> steps, List<Entry> base, List<Entry> machines,
                       Optional<PlanSpec> spec, List<GNode> graph) {
    public static final int MAX = 64, MAX_GRAPH = 200;

    /** Plano sin diagrama, como los que guardaba la version 1.x. */
    public PlanData(ResourceLocation target, int qty, List<Step> steps, List<Entry> base, List<Entry> machines) {
        this(target, qty, steps, base, machines, Optional.empty(), List.of());
    }

    public record Step(ResourceLocation item, int count, ResourceLocation machine, boolean done) {
        public static final Codec<Step> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("item").forGetter(Step::item),
                Codec.INT.fieldOf("count").forGetter(Step::count),
                ResourceLocation.CODEC.fieldOf("machine").forGetter(Step::machine),
                Codec.BOOL.optionalFieldOf("done", false).forGetter(Step::done)
        ).apply(i, Step::new));
        public Step withDone(boolean d) { return new Step(item, count, machine, d); }
    }

    public record Entry(ResourceLocation item, int count) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("item").forGetter(Entry::item),
                Codec.INT.fieldOf("count").forGetter(Entry::count)
        ).apply(i, Entry::new));
    }

    /** Un cuadro del diagrama. inputs = posiciones de los cuadros que lo alimentan; amounts = cuanto manda cada uno. */
    public record GNode(ResourceLocation id, boolean fluid, long count, String recipe, List<ResourceLocation> stages, int groups, int loops, float chance,
                        boolean keep, List<Integer> inputs, List<Long> amounts) {
        public static final Codec<GNode> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(GNode::id),
                Codec.BOOL.optionalFieldOf("fluid", false).forGetter(GNode::fluid),
                Codec.LONG.fieldOf("n").forGetter(GNode::count),
                Codec.STRING.optionalFieldOf("recipe", "").forGetter(GNode::recipe),
                ResourceLocation.CODEC.listOf().optionalFieldOf("stages", List.of()).forGetter(GNode::stages),
                Codec.INT.optionalFieldOf("groups", 1).forGetter(GNode::groups),
                Codec.INT.optionalFieldOf("loops", 1).forGetter(GNode::loops),
                Codec.FLOAT.optionalFieldOf("chance", 1f).forGetter(GNode::chance),
                Codec.BOOL.optionalFieldOf("keep", false).forGetter(GNode::keep),
                Codec.INT.listOf().optionalFieldOf("in", List.of()).forGetter(GNode::inputs),
                Codec.LONG.listOf().optionalFieldOf("amounts", List.of()).forGetter(GNode::amounts)
        ).apply(i, GNode::new));
        /** Solo apunta a cuadros posteriores (asi no puede haber vueltas). */
        boolean valid(int index, int size) { return amounts.size() == inputs.size() && inputs.stream().allMatch(k -> k > index && k < size); }
    }

    public static final Codec<PlanData> CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceLocation.CODEC.fieldOf("target").forGetter(PlanData::target),
            Codec.INT.fieldOf("qty").forGetter(PlanData::qty),
            Step.CODEC.listOf().fieldOf("steps").forGetter(PlanData::steps),
            Entry.CODEC.listOf().fieldOf("base").forGetter(PlanData::base),
            Entry.CODEC.listOf().fieldOf("machines").forGetter(PlanData::machines),
            PlanSpec.CODEC.optionalFieldOf("spec").forGetter(PlanData::spec),
            GNode.CODEC.listOf().optionalFieldOf("graph", List.of()).forGetter(PlanData::graph)
    ).apply(i, PlanData::new));

    public static final StreamCodec<ByteBuf, PlanData> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    /** Recorta listas y valores para que un cliente no pueda mandar basura enorme. */
    public PlanData sanitized() {
        boolean ok = graph.size() <= MAX_GRAPH;
        for (int i = 0; ok && i < graph.size(); i++) ok = graph.get(i).valid(i, graph.size()) && graph.get(i).stages().size() <= 32 && graph.get(i).recipe().length() <= 200;
        return new PlanData(target, Math.max(1, Math.min(qty, 1_000_000)), cut(steps), cut(base), cut(machines), spec.map(PlanSpec::sanitized), ok ? graph : List.of());
    }
    private static <T> List<T> cut(List<T> l) { return new ArrayList<>(l.subList(0, Math.min(l.size(), MAX))); }

    public PlanData toggled(int index) {
        if (index < 0 || index >= steps.size()) return this;
        List<Step> s = new ArrayList<>(steps);
        s.set(index, s.get(index).withDone(!s.get(index).done()));
        return new PlanData(target, qty, s, base, machines, spec, graph);
    }

    public int doneCount() { return (int) steps.stream().filter(Step::done).count(); }
    public String title() {
        String n = spec.map(PlanSpec::name).orElse("");
        return n.isBlank() ? stackOf(target).getHoverName().getString() : n;
    }

    public static ItemStack stackOf(ResourceLocation id) { return new ItemStack(BuiltInRegistries.ITEM.get(id)); }
}
