package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.*;

/** Cofres, bovedas y tanques marcados con el portaplanos: se marcan uno por uno, nunca se leen los de alrededor. Solo servidor, salvo pair(). */
public final class Cofres {
    private Cofres() {}
    private static final int MAX_SLOTS = 20_000;

    /** La otra mitad de un cofre doble, o el mismo bloque. */
    public static BlockPos pair(Level level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof ChestBlock) || s.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return pos;
        BlockPos o = pos.relative(ChestBlock.getConnectedDirection(s));
        return level.isLoaded(o) && level.getBlockState(o).is(s.getBlock()) ? o : pos;
    }

    private static <T> T find(BlockCapability<T, Direction> cap, Level level, BlockPos pos) {
        T h = level.getCapability(cap, pos, null);
        for (Direction d : Direction.values()) if (h == null) h = level.getCapability(cap, pos, d);
        return h;
    }
    private static IItemHandler items(Level l, BlockPos p) { return find(Capabilities.ItemHandler.BLOCK, l, p); }
    private static IFluidHandler fluids(Level l, BlockPos p) { return find(Capabilities.FluidHandler.BLOCK, l, p); }
    /** Un cofre de botin sin abrir no se toca: leerlo generaria el botin. */
    private static boolean unopened(Level l, BlockPos p) { return l.getBlockEntity(p) instanceof RandomizableContainerBlockEntity r && r.getLootTable() != null; }

    /** Marca o desmarca un cofre. Devuelve la clave del aviso, o null si el propio juego ya aviso (cofre con candado). */
    public static String toggle(ServerLevel level, Player player, ItemStack tube, BlockPos pos) {
        EstucheData d = tube.getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY);
        List<GlobalPos> l = new ArrayList<>(d.links());
        GlobalPos a = GlobalPos.of(level.dimension(), pos), b = GlobalPos.of(level.dimension(), pair(level, pos));
        if (l.removeIf(p -> p.equals(a) || p.equals(b))) { tube.set(Linewright.ESTUCHE_DATA.get(), d.withLinks(l)); return "cofre_fuera"; }
        BlockEntity be = level.getBlockEntity(pos);
        if (!level.mayInteract(player, pos) || items(level, pos) == null && fluids(level, pos) == null) return "cofre_no";
        if (be instanceof BaseContainerBlockEntity c && !c.canOpen(player)) return null;
        if (unopened(level, pos) || unopened(level, b.pos())) return "cofre_abrelo";
        l.removeIf(p -> { ServerLevel w = level.getServer().getLevel(p.dimension()); return w == null || w.isLoaded(p.pos()) && w.getBlockEntity(p.pos()) == null; });
        if (l.size() >= EstucheData.MAX_LINKS) return "cofre_lleno";
        l.add(a);
        tube.set(Linewright.ESTUCHE_DATA.get(), d.withLinks(l));
        return "cofre_dentro";
    }

    /** mine/chests van en el mismo orden que lo que se pidio; away = cofres marcados que ahora no estan cargados. */
    public record Cuenta(long[] mine, long[] chests, int linked, int away) {}

    public static Cuenta count(Player player, List<Thing> want) {
        Map<Item, Integer> it = new HashMap<>();
        Map<Fluid, Integer> fl = new HashMap<>();
        for (int i = 0; i < want.size(); i++) if (want.get(i).isFluid()) fl.putIfAbsent(want.get(i).fluid(), i); else it.putIfAbsent(want.get(i).item(), i);
        long[] mine = new long[want.size()], chests = new long[want.size()];
        Set<GlobalPos> links = new LinkedHashSet<>();
        var inv = player.getInventory();
        for (int s = 0; s < inv.getContainerSize(); s++) {
            ItemStack st = inv.getItem(s);
            if (st.isEmpty()) continue;
            Integer i = it.get(st.getItem());
            if (i != null) mine[i] += st.getCount();
            for (var e : fl.entrySet()) if (st.is(Thing.of(e.getKey()).icon()) && e.getKey().getBucket() == st.getItem()) mine[e.getValue()] += 1000L * st.getCount();
            EstucheData d = st.get(Linewright.ESTUCHE_DATA.get());
            if (d != null) d.links().stream().limit(EstucheData.MAX_LINKS).forEach(p -> { if (links.size() < 2 * EstucheData.MAX_LINKS) links.add(p); });
        }
        MinecraftServer server = player.getServer();
        // Una boveda de varios bloques, o las dos mitades de un cofre, son un solo almacen aunque esten marcadas dos veces
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<GlobalPos> done = new HashSet<>();
        int away = 0, slots = 0;
        for (GlobalPos p : links) {
            ServerLevel w = server.getLevel(p.dimension());
            if (w == null || !w.isLoaded(p.pos())) { away++; continue; }
            if (done.contains(p) || unopened(w, p.pos()) || !w.mayInteract(player, p.pos())) continue;
            BlockPos other = pair(w, p.pos());
            if (unopened(w, other)) continue;
            done.add(p);
            done.add(GlobalPos.of(p.dimension(), other));
            IItemHandler h = it.isEmpty() ? null : items(w, p.pos());
            if (h != null && seen.add(h)) for (int s = 0; s < h.getSlots() && slots < MAX_SLOTS; s++, slots++) {
                ItemStack st = h.getStackInSlot(s);
                Integer i = st.isEmpty() ? null : it.get(st.getItem());
                if (i != null) chests[i] += st.getCount();
            }
            IFluidHandler f = fl.isEmpty() ? null : fluids(w, p.pos());
            if (f != null && seen.add(f)) for (int s = 0; s < f.getTanks() && s < 256; s++) {
                FluidStack st = f.getFluidInTank(s);
                Integer i = st.isEmpty() ? null : fl.get(Thing.of(st.getFluid()).fluid());
                if (i != null) chests[i] += st.getAmount();
            }
        }
        return new Cuenta(mine, chests, links.size(), away);
    }
}
