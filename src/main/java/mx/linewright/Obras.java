package mx.linewright;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import mx.linewright.net.ObraPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Las fabricas que se construyen entre varios: el servidor guarda cual es, en donde va y quienes andan en ella. Lo que falta lo cuenta cada juego. */
@EventBusSubscriber(modid = Linewright.MODID)
public final class Obras extends SavedData {
    public static final int MAX = 32, MINE = 3, CREW = 16;
    public record Socio(UUID id, String name) {
        static final Codec<Socio> CODEC = RecordCodecBuilder.create(i -> i.group(UUIDUtil.CODEC.fieldOf("id").forGetter(Socio::id), Codec.STRING.fieldOf("name").forGetter(Socio::name)).apply(i, Socio::new));
    }
    /** crew = quienes la construyen; el primero es quien la compartio. */
    public record Obra(UUID id, PlanSpec spec, GlobalPos at, int look, List<Socio> crew) {
        public static final Codec<Obra> CODEC = RecordCodecBuilder.create(i -> i.group(UUIDUtil.CODEC.fieldOf("id").forGetter(Obra::id), PlanSpec.CODEC.fieldOf("plan").forGetter(Obra::spec),
                GlobalPos.CODEC.fieldOf("at").forGetter(Obra::at), Codec.INT.fieldOf("look").forGetter(Obra::look), Socio.CODEC.listOf().fieldOf("crew").forGetter(Obra::crew)).apply(i, Obra::new));
        public static final StreamCodec<ByteBuf, Obra> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);
        public boolean has(UUID p) { return crew.stream().anyMatch(s -> s.id.equals(p)); }
        public Component name() { return spec.name().isBlank() ? PlanData.stackOf(spec.target()).getHoverName() : Component.literal(spec.name()); }
        Obra with(List<Socio> l) { return new Obra(id, spec, at, look, List.copyOf(l)); }
    }

    private final Map<UUID, Obra> all = new LinkedHashMap<>();

    private static Obras of(MinecraftServer s) { return s.overworld().getDataStorage().computeIfAbsent(new Factory<>(Obras::new, Obras::load), "linewright_obras"); }
    private static Obras load(CompoundTag t, HolderLookup.Provider r) {
        Obras o = new Obras();
        Obra.CODEC.listOf().parse(NbtOps.INSTANCE, t.get("obras")).resultOrPartial().ifPresent(l -> l.forEach(x -> o.all.put(x.id, x)));
        return o;
    }
    @Override public CompoundTag save(CompoundTag t, HolderLookup.Provider r) {
        Obra.CODEC.listOf().encodeStart(NbtOps.INSTANCE, List.copyOf(all.values())).resultOrPartial().ifPresent(x -> t.put("obras", x));
        return t;
    }

    // ---------- lo que piden los jugadores ----------

    public static void ask(ServerPlayer p, ObraPayload q) {
        MinecraftServer s = p.server;
        Obras o = of(s);
        Obra b = o.all.get(q.id());
        Socio me = new Socio(p.getUUID(), p.getGameProfile().getName());
        switch (q.what()) {
            case ObraPayload.SHARE -> {
                Obra n = q.obra().orElse(null);
                if (n == null || !BuiltInRegistries.ITEM.containsKey(n.spec.target())) return;
                PlanSpec c = n.spec.sanitized();
                if (o.all.size() >= MAX || o.all.values().stream().filter(x -> x.crew.get(0).id.equals(me.id)).count() >= MINE) { p.displayClientMessage(Component.translatable("linewright.equipo.muchas"), false); return; }
                o.leave(s, me, null);
                n = new Obra(UUID.randomUUID(), c, n.at, n.look & 3, List.of(me));
                o.all.put(n.id, n);
                for (ServerPlayer x : s.getPlayerList().getPlayers()) if (x != p) x.sendSystemMessage(invite(n, me.name, "linewright.equipo.invita"));
                p.sendSystemMessage(Component.translatable("linewright.equipo.compartida").withStyle(ChatFormatting.GRAY));
            }
            case ObraPayload.JOIN -> {
                if (b == null) { p.displayClientMessage(Component.translatable("linewright.equipo.ya_no"), false); send(p, o); return; }
                if (b.has(me.id)) break;
                if (b.crew.size() >= CREW) { p.displayClientMessage(Component.translatable("linewright.equipo.llena"), false); return; }
                o.leave(s, me, b.id);
                List<Socio> l = new ArrayList<>(b.crew);
                l.add(me);
                o.all.put(b.id, b.with(l));
                tell(s, b, Component.translatable("linewright.equipo.entro", me.name, b.name()));
            }
            case ObraPayload.LEAVE -> o.leave(s, me, null);
            case ObraPayload.DELETE -> {
                if (b == null || !b.crew.get(0).id.equals(me.id) && !p.hasPermissions(2)) return;
                o.all.remove(b.id);
                tell(s, b, Component.translatable("linewright.equipo.borrada", b.name(), me.name));
            }
            case ObraPayload.DONE -> {
                if (b == null || !b.has(me.id)) return;
                o.all.remove(b.id);
                tell(s, b, Component.translatable("linewright.equipo.terminada", b.name(), String.join(", ", b.crew.stream().map(Socio::name).toList())));
            }
            default -> { return; }
        }
        o.setDirty();
        for (ServerPlayer x : s.getPlayerList().getPlayers()) send(x, o);
    }
    /** Se sale de donde ande; si era el ultimo, la obra se acaba. Nadie anda en dos a la vez. */
    private void leave(MinecraftServer s, Socio me, UUID but) {
        for (Obra b : List.copyOf(all.values())) {
            if (!b.has(me.id) || b.id.equals(but)) continue;
            List<Socio> l = new ArrayList<>(b.crew);
            l.removeIf(x -> x.id.equals(me.id));
            if (l.isEmpty()) all.remove(b.id);
            else { Obra n = b.with(l); all.put(b.id, n); tell(s, n, Component.translatable("linewright.equipo.salio", me.name, b.name())); }
        }
    }
    private static void tell(MinecraftServer s, Obra b, Component c) {
        for (Socio k : b.crew) { ServerPlayer x = s.getPlayerList().getPlayer(k.id); if (x != null) x.sendSystemMessage(c.copy().withStyle(ChatFormatting.GRAY)); }
    }
    private static Component invite(Obra b, String who, String key) {
        return Component.translatable(key, who, b.name(), b.at.pos().toShortString()).append(" ").append(Component.translatable("linewright.equipo.entrar")
                .withStyle(x -> x.withColor(ChatFormatting.GOLD).withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/linewright obra " + b.id))));
    }
    private static void send(ServerPlayer p, Obras o) {
        if (p.connection.hasChannel(ObraPayload.Lista.TYPE)) PacketDistributor.sendToPlayer(p, new ObraPayload.Lista(List.copyOf(o.all.values())));
    }

    @SubscribeEvent public static void in(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        Obras o = of(p.server);
        if (o.all.isEmpty()) return;
        send(p, o);
        if (o.all.values().stream().noneMatch(b -> b.has(p.getUUID()))) for (Obra b : o.all.values()) p.sendSystemMessage(invite(b, b.crew.get(0).name, "linewright.equipo.hay"));
    }
}
