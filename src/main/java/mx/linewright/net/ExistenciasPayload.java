package mx.linewright.net;

import mx.linewright.Cofres;
import mx.linewright.Linewright;
import mx.linewright.Solver;
import mx.linewright.Thing;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.*;

/** Cliente -> servidor: cuanto hay de cada cosa del plano, en el inventario y en los cofres marcados. */
public record ExistenciasPayload(List<String> want) implements CustomPacketPayload {
    public static final int MAX = 256, EVERY = 20;
    public static final Type<ExistenciasPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "existencias"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ExistenciasPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(200).apply(ByteBufCodecs.list(MAX)).cast(), ExistenciasPayload::want, ExistenciasPayload::new);
    private static final Map<Player, Integer> LAST = new WeakHashMap<>();

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    /** Servidor -> cliente: las cuentas, en el mismo orden. */
    public record Respuesta(List<String> want, List<Long> mine, List<Long> chests, int linked, int away) implements CustomPacketPayload {
        public static final Type<Respuesta> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Linewright.MODID, "existencias_r"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Respuesta> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(200).apply(ByteBufCodecs.list(MAX)).cast(), Respuesta::want,
                ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list(MAX)).cast(), Respuesta::mine,
                ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list(MAX)).cast(), Respuesta::chests,
                ByteBufCodecs.VAR_INT, Respuesta::linked, ByteBufCodecs.VAR_INT, Respuesta::away, Respuesta::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Respuesta p, IPayloadContext ctx) { ctx.enqueueWork(() -> mx.linewright.client.ClientHooks.stock(p)); }
    }

    public static void handle(ExistenciasPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            Player player = ctx.player();
            Integer last = LAST.get(player);
            // Un cliente modificado no puede poner a contar cofres al servidor en cada tick
            if (last != null && player.tickCount >= last && player.tickCount - last < EVERY / 2) return;
            LAST.put(player, player.tickCount);
            List<String> keys = new ArrayList<>();
            List<Thing> want = new ArrayList<>();
            for (String k : p.want()) { Thing t = Solver.thing(k); if (t != null && Solver.key(t).equals(k)) { keys.add(k); want.add(t); } }
            Cofres.Cuenta c = Cofres.count(player, want);
            PacketDistributor.sendToPlayer((net.minecraft.server.level.ServerPlayer) player, new Respuesta(keys,
                    Arrays.stream(c.mine()).boxed().toList(), Arrays.stream(c.chests()).boxed().toList(), c.linked(), c.away()));
        });
    }
}
