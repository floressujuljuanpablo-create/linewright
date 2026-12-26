package mx.linewright;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/** Contenido del portaplanos: las lineas guardadas y las hojas de papel. */
public record EstucheData(List<PlanSpec> plans, int paper) {
    public static final int MAX_PLANS = 20, MAX_PAPER = 64;
    public static final EstucheData EMPTY = new EstucheData(List.of(), 0);
    public static final Codec<EstucheData> CODEC = RecordCodecBuilder.create(i -> i.group(
            PlanSpec.CODEC.listOf().fieldOf("plans").forGetter(EstucheData::plans),
            Codec.INT.optionalFieldOf("paper", 0).forGetter(EstucheData::paper)
    ).apply(i, EstucheData::new));
    public static final StreamCodec<ByteBuf, EstucheData> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    /** index fuera de la lista = plano nuevo. */
    public EstucheData with(int index, PlanSpec s) {
        List<PlanSpec> l = new ArrayList<>(plans);
        if (index >= 0 && index < l.size()) l.set(index, s);
        else if (l.size() < MAX_PLANS) l.add(s);
        else return this;
        return new EstucheData(l, paper);
    }
    public EstucheData without(int index) {
        if (index < 0 || index >= plans.size()) return this;
        List<PlanSpec> l = new ArrayList<>(plans);
        l.remove(index);
        return new EstucheData(l, paper);
    }
    public EstucheData withPaper(int n) { return new EstucheData(plans, n); }
}
