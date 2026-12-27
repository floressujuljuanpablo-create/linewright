package mx.linewright.net;

import mx.linewright.Linewright;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Servidor -> cliente: el giro de una red marcada: a cuantas rpm va, cuantos SU usa y cuantos aguanta. */
public record FuerzaPayload(BlockPos at, int rpm, int stress, int capacity) implements CustomPacketPayload {
    public static final Type<FuerzaPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "fuerza"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FuerzaPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, FuerzaPayload::at, ByteBufCodecs.VAR_INT, FuerzaPayload::rpm, ByteBufCodecs.VAR_INT, FuerzaPayload::stress, ByteBufCodecs.VAR_INT, FuerzaPayload::capacity, FuerzaPayload::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(FuerzaPayload p, IPayloadContext ctx) { ctx.enqueueWork(() -> mx.linewright.client.ClientHooks.force(p)); }
}
