package mx.linewright.net;

import mx.linewright.Linewright;
import mx.linewright.Vigia;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/** Servidor -> cliente: como va una fabrica marcada. block/out/count = las maquinas mas lentas, para compararlas con el plano. */
public record FabricaPayload(BlockPos at, List<M> machines, List<Component> lines, Lenta slow) implements CustomPacketPayload {
    public static final int TRABAJA = 0, ESPERA = 1, PARADA = 2;
    public record Lenta(String block, String out, int count) {
        static final StreamCodec<RegistryFriendlyByteBuf, Lenta> CODEC = StreamCodec.composite(ByteBufCodecs.STRING_UTF8, Lenta::block, ByteBufCodecs.STRING_UTF8, Lenta::out, ByteBufCodecs.VAR_INT, Lenta::count, Lenta::new);
    }
    public FabricaPayload(BlockPos at, List<M> machines, List<Component> lines, String block, String out, int count) { this(at, machines, lines, new Lenta(block, out, count)); }

    /** flags = estado + 4 si es de las mas lentas; load = porcentaje del ultimo minuto que estuvo trabajando. */
    public record M(BlockPos pos, int flags, int load, Component name, Component why) {
        static final StreamCodec<RegistryFriendlyByteBuf, M> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, M::pos, ByteBufCodecs.VAR_INT, M::flags, ByteBufCodecs.VAR_INT, M::load,
                ComponentSerialization.TRUSTED_STREAM_CODEC, M::name, ComponentSerialization.TRUSTED_STREAM_CODEC, M::why, M::new);
        public M(BlockPos pos, int state, boolean slow, int load, Component name, Component why) { this(pos, state + (slow ? 4 : 0), load, name, why); }
        public int state() { return flags & 3; }
        public boolean slow() { return flags >= 4; }
    }

    public static final Type<FabricaPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "fabrica"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FabricaPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FabricaPayload::at, M.CODEC.apply(ByteBufCodecs.list(Vigia.MAX_MACHINES)), FabricaPayload::machines,
            ComponentSerialization.TRUSTED_STREAM_CODEC.apply(ByteBufCodecs.list(8)), FabricaPayload::lines, Lenta.CODEC, FabricaPayload::slow, FabricaPayload::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(FabricaPayload p, IPayloadContext ctx) { ctx.enqueueWork(() -> mx.linewright.client.ClientHooks.factory(p)); }
}
