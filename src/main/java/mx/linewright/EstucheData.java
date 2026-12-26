package mx.linewright;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/** Contenido del portaplanos: las lineas guardadas, las hojas de papel y los cofres y las fabricas que se marcaron. */
public record EstucheData(List<PlanSpec> plans, int paper, List<GlobalPos> links, List<GlobalPos> factories) {
    public static final int MAX_PLANS = 20, MAX_PAPER = 64, MAX_LINKS = 32, MAX_FACTORIES = 8;
    /** Letras entre todos los planos: un objeto con demasiados datos puede sacar del servidor a quien lo vea. */
    private static final int MAX_WEIGHT = 64_000;
    public static final EstucheData EMPTY = new EstucheData(List.of(), 0, List.of(), List.of());
    public static final Codec<EstucheData> CODEC = RecordCodecBuilder.create(i -> i.group(
            PlanSpec.CODEC.listOf().fieldOf("plans").forGetter(EstucheData::plans),
            Codec.INT.optionalFieldOf("paper", 0).forGetter(EstucheData::paper),
            GlobalPos.CODEC.listOf().optionalFieldOf("links", List.of()).forGetter(EstucheData::links),
            GlobalPos.CODEC.listOf().optionalFieldOf("factories", List.of()).forGetter(EstucheData::factories)
    ).apply(i, EstucheData::new));
    public static final StreamCodec<ByteBuf, EstucheData> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    /** index fuera de la lista = plano nuevo. */
    public EstucheData with(int index, PlanSpec s) {
        List<PlanSpec> l = new ArrayList<>(plans);
        if (index >= 0 && index < l.size()) l.set(index, s);
        else if (l.size() < MAX_PLANS) l.add(s);
        else return this;
        if (l.stream().mapToInt(PlanSpec::weight).sum() > MAX_WEIGHT) return this;
        return new EstucheData(l, paper, links, factories);
    }
    public EstucheData without(int index) {
        if (index < 0 || index >= plans.size()) return this;
        List<PlanSpec> l = new ArrayList<>(plans);
        l.remove(index);
        return new EstucheData(l, paper, links, factories);
    }
    public EstucheData withPaper(int n) { return new EstucheData(plans, n, links, factories); }
    public EstucheData withLinks(List<GlobalPos> l) { return new EstucheData(plans, paper, List.copyOf(l), factories); }
    public EstucheData withFactories(List<GlobalPos> l) { return new EstucheData(plans, paper, links, List.copyOf(l)); }
}
