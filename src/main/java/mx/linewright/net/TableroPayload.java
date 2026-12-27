package mx.linewright.net;

import mx.linewright.Linewright;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/** Servidor -> cliente: el resumen de una fabrica para los tableros que se tienen cerca. made = lo que sale de ella; line = por que esta parada, o vacio. */
public record TableroPayload(GlobalPos at, Cuenta count, List<Sale> made, Component line, Giro force) implements CustomPacketPayload {
    /** state: 0 trabaja, 1 espera, 2 parada, 3 lejos (no esta cargada), 4 midiendo. */
    public record Cuenta(int state, int busy, int all) {
        static final StreamCodec<RegistryFriendlyByteBuf, Cuenta> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Cuenta::state, ByteBufCodecs.VAR_INT, Cuenta::busy, ByteBufCodecs.VAR_INT, Cuenta::all, Cuenta::new);
    }
    /** thing = clave de Solver; rate = decimas por minuto, o -1 si no se puede saber. */
    public record Sale(String thing, int rate) {
        static final StreamCodec<RegistryFriendlyByteBuf, Sale> CODEC = StreamCodec.composite(ByteBufCodecs.STRING_UTF8, Sale::thing, ByteBufCodecs.VAR_INT, Sale::rate, Sale::new);
    }
    public record Giro(int rpm, int stress, int capacity) {
        static final StreamCodec<RegistryFriendlyByteBuf, Giro> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Giro::rpm, ByteBufCodecs.VAR_INT, Giro::stress, ByteBufCodecs.VAR_INT, Giro::capacity, Giro::new);
    }
    public static final Type<TableroPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "tablero"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TableroPayload> STREAM_CODEC = StreamCodec.composite(
            GlobalPos.STREAM_CODEC, TableroPayload::at, Cuenta.CODEC, TableroPayload::count, Sale.CODEC.apply(ByteBufCodecs.list(6)), TableroPayload::made,
            ComponentSerialization.TRUSTED_STREAM_CODEC, TableroPayload::line, Giro.CODEC, TableroPayload::force, TableroPayload::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(TableroPayload p, IPayloadContext ctx) { ctx.enqueueWork(() -> mx.linewright.client.ClientHooks.board(p)); }
}
