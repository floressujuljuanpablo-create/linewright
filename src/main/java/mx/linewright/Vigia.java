package mx.linewright;

import com.simibubi.create.content.fluids.spout.FillingBySpout;
import com.simibubi.create.content.fluids.spout.SpoutBlockEntity;
import com.simibubi.create.content.kinetics.KineticNetwork;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity;
import com.simibubi.create.content.kinetics.crafter.RecipeGridHandler;
import com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity;
import com.simibubi.create.content.kinetics.deployer.DeployerBlockEntity;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity;
import com.simibubi.create.content.kinetics.fan.processing.AllFanProcessingTypes;
import com.simibubi.create.content.kinetics.fan.processing.FanProcessingType;
import com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity;
import com.simibubi.create.content.kinetics.saw.SawBlockEntity;
import com.simibubi.create.content.logistics.depot.DepotBlockEntity;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.basin.BasinOperatingBlockEntity;
import com.simibubi.create.content.processing.basin.BasinRecipe;
import com.simibubi.create.content.processing.recipe.ProcessingInventory;
import com.simibubi.create.content.processing.recipe.ProcessingRecipe;
import com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import mx.linewright.net.AvisoPayload;
import mx.linewright.net.FabricaPayload;
import mx.linewright.net.FuerzaPayload;
import mx.linewright.net.LecturaPayload;
import mx.linewright.net.TableroPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Mira las fabricas marcadas con el portaplanos: que maquina trabaja, cual espera y por que, y cual es la mas lenta.
 * Una fabrica es la red de giro de Create a la que se le hizo clic. Solo se revisan las que trae marcadas algun jugador conectado.
 */
@EventBusSubscriber(modid = Linewright.MODID)
public final class Vigia {
    private Vigia() {}
    /** Cada cuantos ticks se mira. Impar, para no caer siempre en el mismo punto del ciclo de una maquina. */
    private static final int EVERY = 7, REFRESH = 140, WAIT = 400, MAX_GAP = 2400, MAX_NET = 4096, MAX_WATCH = 2 * EstucheData.MAX_FACTORIES;
    public static final int MAX_MACHINES = 128, MAX_KINDS = 24;

    enum Causa { NADA, GIRO, SOBRECARGA, LENTO, BANDA, FALTA, LLENO, MANO, CALOR }

    private static final class Maq {
        final BlockPos pos;
        final Block block;
        int n, rpm, samples, idle, gap;
        double load;
        boolean busy, worked, told, gone;
        Causa causa = Causa.NADA;
        /** what = lo que falta o lo que estorba; in/out = lo ultimo que se le vio procesar y entregar. */
        Thing what, in, out, extra;
        Recipe<?> recipe;
        ItemStack asked = ItemStack.EMPTY;
        Thing answer;
        final Set<Thing> ins = new HashSet<>();
        /** Todo lo que se le ha visto entregar y usar, para poder leer la fabrica. */
        final Set<String> gave = new LinkedHashSet<>(), used = new LinkedHashSet<>();
        int size = 1;
        final Map<BlockPos, Thing> slots = new HashMap<>();
        /** Ticks de una operacion (0 = no se sabe), cuantas piezas da, y que parte del trabajo se va en cada cosa. */
        double op;
        int count = 1;
        final Map<Thing, double[]> made = new HashMap<>();
        void make() {
            for (double[] v : made.values()) v[0] *= 0.99;
            if (out != null && (made.containsKey(out) || made.size() < 8)) { double[] v = made.computeIfAbsent(out, k -> new double[2]); v[0] += 0.01; v[1] = Math.max(1, count); }
        }
        Maq(BlockPos pos, Block block) { this.pos = pos; this.block = block; }

        void stop(Causa c, Thing w) { causa = c; what = w; }
        void took(ItemStack s) { if (!s.isEmpty()) { in = Thing.of(s.getItem()); if (ins.size() < 64) ins.add(in); } }
        String kind() { return BuiltInRegistries.BLOCK.getKey(block) + "|" + (out != null ? Solver.key(out) : in != null ? Solver.key(in) : ""); }
        /** El controlador invisible de las trituradoras se nombra como las ruedas. */
        net.minecraft.network.chat.MutableComponent label() { return (block == com.simibubi.create.AllBlocks.CRUSHING_WHEEL_CONTROLLER.get() ? com.simibubi.create.AllBlocks.CRUSHING_WHEEL.get() : block).getName(); }
        boolean still(int ticks) { return !busy && idle >= ticks && causa != Causa.NADA; }
    }
    private static final class Fabrica {
        final Map<BlockPos, Maq> machines = new LinkedHashMap<>();
        Set<BlockPos> net = Set.of();
        /** Ventiladores vistos en su red; siguen contando aunque ahora no tengan giro. */
        final Set<BlockPos> fans = new LinkedHashSet<>();
        int age = REFRESH, seen, down;
        boolean told;
        final Set<ServerPlayer> watchers = new LinkedHashSet<>();
        /** Quienes tienen enfrente un tablero con esta fabrica. */
        final Set<ServerPlayer> near = new LinkedHashSet<>();
    }
    private static final Map<GlobalPos, Fabrica> ALL = new HashMap<>();

    public static boolean kinetic(Level l, BlockPos p) { return l.getBlockEntity(p) instanceof KineticBlockEntity; }

    // ---------- marcar ----------

    /** Marca o desmarca la fabrica de esa pieza. Devuelve la clave del aviso. */
    public static String toggle(ServerLevel level, Player player, ItemStack tube, BlockPos pos) {
        if (!level.mayInteract(player, pos) || !(level.getBlockEntity(pos) instanceof KineticBlockEntity k)) return "fabrica_no";
        EstucheData d = tube.getOrDefault(Linewright.ESTUCHE_DATA.get(), EstucheData.EMPTY);
        List<GlobalPos> l = new ArrayList<>(d.factories());
        boolean out = l.removeIf(g -> {
            if (g.dimension() != level.dimension()) return false;
            Fabrica f = ALL.get(g);
            return g.pos().equals(pos) || f != null && f.net.contains(pos)
                    || k.network != null && level.isLoaded(g.pos()) && level.getBlockEntity(g.pos()) instanceof KineticBlockEntity o && k.network.equals(o.network);
        });
        if (out) { tube.set(Linewright.ESTUCHE_DATA.get(), d.withFactories(l)); return "fabrica_fuera"; }
        if (!k.hasNetwork()) return "fabrica_sin_giro";
        GlobalPos g = GlobalPos.of(level.dimension(), pos.immutable());
        Fabrica f = ALL.getOrDefault(g, new Fabrica());      // si otro jugador ya la vigila, se comparte lo medido
        discover(level, k, f);
        // Un motor solo tambien se marca, para poder ampliarlo; un juego con la 1.8 no sabria que hacer con el
        if (f.machines.isEmpty() && !(force(g, f, level) != null && player instanceof ServerPlayer sp && sp.connection.hasChannel(FuerzaPayload.TYPE))) return "fabrica_vacia";
        l.removeIf(x -> { ServerLevel w = level.getServer().getLevel(x.dimension()); return w == null || w.isLoaded(x.pos()) && !kinetic(w, x.pos()); });
        if (l.size() >= EstucheData.MAX_FACTORIES) return "fabrica_llena";
        l.add(g);
        ALL.put(g, f);
        f.age = 0;
        tube.set(Linewright.ESTUCHE_DATA.get(), d.withFactories(l));
        return "fabrica_dentro";
    }
    public static int size(ServerLevel level, BlockPos pos) { Fabrica f = ALL.get(GlobalPos.of(level.dimension(), pos)); return f == null ? 0 : f.machines.size(); }

    private static boolean known(Level l, BlockEntity be) {
        if (be instanceof MechanicalCrafterBlockEntity c) return l.isAreaLoaded(be.getBlockPos(), 1) && RecipeGridHandler.getTargetingCrafter(c) == null;     // de cada grupo, solo el que entrega
        if (be instanceof SawBlockEntity) return be.getBlockState().getValue(BlockStateProperties.FACING) == Direction.UP;
        return be instanceof BasinOperatingBlockEntity || be instanceof DeployerBlockEntity || be instanceof MillstoneBlockEntity
                || be instanceof SpoutBlockEntity || be instanceof CrushingWheelControllerBlockEntity || id(be).equals(Addon.MILL);
    }
    private static String id(BlockEntity be) { return BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).toString(); }

    /** Un surtidor o unas trituradoras son de esta fabrica si las mueve o las alimenta una pieza de su red. */
    private static boolean ours(Level l, Set<BlockPos> net, BlockEntity be) {
        BlockPos p = be.getBlockPos();
        if (be instanceof CrushingWheelControllerBlockEntity) return Direction.stream().anyMatch(d -> net.contains(p.relative(d)));
        if (!(be instanceof SpoutBlockEntity)) return false;
        if (l.getBlockEntity(p.below(2)) instanceof BeltBlockEntity b && b.hasNetwork()) return net.contains(p.below(2));
        return BlockPos.betweenClosedStream(p.offset(-3, -3, -3), p.offset(3, 3, 3)).anyMatch(net::contains);
    }
    /** Una maquina que ya se vigilaba y se quedo sin giro, o cuyo chunk no esta cargado, sigue en la lista. */
    private static boolean stays(ServerLevel l, Maq m) {
        if (!l.isLoaded(m.pos)) return true;
        BlockEntity be = l.getBlockEntity(m.pos);
        if (be == null || be.getBlockState().getBlock() != m.block) return false;
        if (be instanceof KineticBlockEntity k) return !k.hasNetwork();
        return be instanceof CrushingWheelControllerBlockEntity && Direction.stream().map(d -> m.pos.relative(d)).filter(l::isLoaded)
                .noneMatch(p -> l.getBlockEntity(p) instanceof KineticBlockEntity k && k.hasNetwork());
    }

    private static void discover(ServerLevel l, KineticBlockEntity anchor, Fabrica f) {
        KineticNetwork net = anchor.getOrCreateNetwork();
        if (net == null) return;
        Set<BlockPos> all = new HashSet<>();
        List<BlockEntity> found = new ArrayList<>();
        int x0 = Integer.MAX_VALUE, z0 = x0, y0 = x0, x1 = Integer.MIN_VALUE, z1 = x1, y1 = x1;
        Set<KineticBlockEntity> parts = new LinkedHashSet<>(net.members.keySet());
        parts.addAll(net.sources.keySet());
        for (KineticBlockEntity k : parts) {
            if (all.size() >= MAX_NET) break;
            BlockPos p = k.getBlockPos();
            if (k.isRemoved() || !all.add(p)) continue;
            x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY()); z0 = Math.min(z0, p.getZ());
            x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY()); z1 = Math.max(z1, p.getZ());
            if (known(l, k)) found.add(k);
            if (k instanceof EncasedFanBlockEntity && f.fans.size() < MAX_MACHINES) f.fans.add(p.immutable());
        }
        // Surtidores y ruedas trituradoras no son parte de la red de giro: se buscan entre las demas piezas
        if (!all.isEmpty()) for (int cx = x0 - 3 >> 4; cx <= x1 + 3 >> 4 && cx - (x0 >> 4) < 12; cx++) for (int cz = z0 - 3 >> 4; cz <= z1 + 3 >> 4 && cz - (z0 >> 4) < 12; cz++) {
            var chunk = l.getChunkSource().getChunkNow(cx, cz);
            if (chunk != null) for (BlockEntity be : chunk.getBlockEntities().values()) {
                BlockPos p = be.getBlockPos();
                if ((be instanceof SpoutBlockEntity || be instanceof CrushingWheelControllerBlockEntity) && !be.isRemoved()
                        && p.getX() >= x0 - 3 && p.getX() <= x1 + 3 && p.getY() >= y0 - 3 && p.getY() <= y1 + 3 && p.getZ() >= z0 - 3 && p.getZ() <= z1 + 3 && ours(l, all, be)) found.add(be);
            }
        }
        found.sort(Comparator.comparing(BlockEntity::getBlockPos));
        Map<BlockPos, Maq> old = new LinkedHashMap<>(f.machines);
        f.machines.clear();
        f.net = all;
        Set<BlockPos> seen = new HashSet<>();
        for (BlockEntity be : found) seen.add(be.getBlockPos());
        // Las conocidas conservan su numero aunque se agreguen o quiten otras
        for (Maq m : old.values()) if (seen.contains(m.pos) ? l.getBlockState(m.pos).is(m.block) : stays(l, m)) f.machines.put(m.pos, m);
        Map<Block, Set<Integer>> used = new HashMap<>();
        for (Maq m : f.machines.values()) used.computeIfAbsent(m.block, k -> new HashSet<>()).add(m.n);
        for (BlockEntity be : found) {
            if (f.machines.size() >= MAX_MACHINES) break;
            Block b = be.getBlockState().getBlock();
            if (f.machines.containsKey(be.getBlockPos())) continue;
            Maq m = new Maq(be.getBlockPos().immutable(), b);
            Set<Integer> u = used.computeIfAbsent(b, k -> new HashSet<>());
            for (m.n = 1; !u.add(m.n); ) m.n++;
            f.machines.put(m.pos, m);
        }
    }

    // ---------- revisar ----------

    @SubscribeEvent public static void stopped(ServerStoppedEvent e) { ALL.clear(); }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post e) {
        MinecraftServer server = e.getServer();
        int now = server.getTickCount();
        if (now % EVERY != 0) return;
        for (Fabrica f : ALL.values()) { f.watchers.clear(); f.near.clear(); }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            var inv = p.getInventory();
            Set<GlobalPos> mine = new HashSet<>();      // con muchos portaplanos encima no se puede poner al servidor a vigilar de mas
            for (int i = 0; i < inv.getContainerSize(); i++) {
                EstucheData d = inv.getItem(i).get(Linewright.ESTUCHE_DATA.get());
                if (d != null) for (GlobalPos g : d.factories()) if (mine.contains(g) || mine.size() < MAX_WATCH && mine.add(g)) ALL.computeIfAbsent(g, k -> new Fabrica()).watchers.add(p);
            }
        }
        for (TableroBlockEntity b : TableroBlockEntity.LOADED) {
            if (b.getLevel() == null || b.factories().isEmpty()) continue;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) if (p.level() == b.getLevel() && b.getBlockPos().distToCenterSqr(p.position()) < 64 * 64)
                for (GlobalPos g : b.factories()) ALL.computeIfAbsent(g, k -> new Fabrica()).near.add(p);
        }
        for (Iterator<Map.Entry<GlobalPos, Fabrica>> it = ALL.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Fabrica f = en.getValue();
            if (!f.watchers.isEmpty() || !f.near.isEmpty()) f.seen = now;
            else { if (now - f.seen > 1200) it.remove(); continue; }
            ServerLevel l = server.getLevel(en.getKey().dimension());
            if (l == null || !l.isLoaded(en.getKey().pos())) {
                if (now % (EVERY * 3) == 0) show(f, new TableroPayload(en.getKey(), new TableroPayload.Cuenta(3, 0, f.machines.size()), List.of(), Component.empty(), new TableroPayload.Giro(0, 0, 0)));
                continue;
            }
            check(l, en.getKey(), f);
            if (now % (EVERY * 3) == 0) {
                FabricaPayload pay = null;
                FuerzaPayload force = force(en.getKey(), f, l);
                if (!f.near.isEmpty()) show(f, sum(en.getKey(), f, l, force));
                if (force != null) for (ServerPlayer p : f.watchers) if (p.level() == l && holds(p, en.getKey()) && p.connection.hasChannel(FuerzaPayload.TYPE)) PacketDistributor.sendToPlayer(p, force);
                for (ServerPlayer p : f.watchers) {
                    if (p.level() != l || !holds(p, en.getKey()) || !p.connection.hasChannel(FabricaPayload.TYPE)) continue;
                    if (pay == null) pay = report(en.getKey(), f);
                    PacketDistributor.sendToPlayer(p, pay);
                }
            }
        }
    }
    private static void show(Fabrica f, TableroPayload p) { for (ServerPlayer x : f.near) if (x.connection.hasChannel(TableroPayload.TYPE)) PacketDistributor.sendToPlayer(x, p); }

    private static RecipeManager halfOf;
    private static Map<String, String> half = Map.of();
    /** Lo que va a medias en un armado en secuencia, y lo que sale al final. */
    private static Map<String, String> half(ServerLevel l) {
        if (halfOf == l.getRecipeManager()) return half;
        Map<String, String> m = new HashMap<>();
        for (var h : l.getRecipeManager().getRecipes()) if (h.value() instanceof SequencedAssemblyRecipe r && !r.getTransitionalItem().isEmpty())
            m.put(Solver.key(Thing.of(r.getTransitionalItem().getItem())), Solver.key(Thing.of(r.getResultItem(l.registryAccess()).getItem())));
        halfOf = l.getRecipeManager();
        FROM.clear();
        return half = m;
    }
    private static final Map<String, Set<String>> FROM = new HashMap<>();
    /** De que se puede hacer una cosa, juntando todas sus recetas. */
    private static Set<String> from(ServerLevel l, String key) {
        return FROM.computeIfAbsent(key, k -> {
            Thing t = Solver.thing(k);
            Set<String> r = new HashSet<>();
            if (t == null || t.isFluid()) return r;
            for (var h : l.getRecipeManager().getRecipes()) {
                try {
                    if (!h.value().getResultItem(l.registryAccess()).is(t.item())) continue;
                    List<Ingredient> in = new ArrayList<>(h.value().getIngredients());
                    if (h.value() instanceof SequencedAssemblyRecipe s) { in.add(s.getIngredient()); s.getSequence().forEach(q -> in.addAll(q.getRecipe().getIngredients())); }
                    for (Ingredient g : in) for (ItemStack st : g.getItems()) if (r.size() < 400) r.add(Solver.key(Thing.of(st.getItem())));
                } catch (RuntimeException e) { /* una receta rara de otro mod: no cuenta */ }
            }
            r.remove(k);
            return r;
        });
    }
    /** El resumen para los tableros: que sale de la fabrica y a que ritmo, cuantas trabajan, y que la tiene parada. */
    private static TableroPayload sum(GlobalPos at, Fabrica f, ServerLevel l, FuerzaPayload force) {
        Map<String, String> half = half(l);
        Map<String, double[]> made = new LinkedHashMap<>();      // [por minuto, 1 si de alguna no se sabe]
        Set<String> used = new HashSet<>();
        int busy = 0, all = 0, samples = 0;
        for (Maq m : f.machines.values()) {
            if (m.gone) continue;
            all++;
            samples = Math.max(samples, m.samples);
            if (!m.still(WAIT / 2) && (m.busy || m.idle < 60)) busy++;
            used.addAll(m.used);
            double sum = m.made.values().stream().mapToDouble(v -> v[0]).sum();
            m.made.forEach((t, v) -> {
                String k = Solver.key(t);
                if (half.containsKey(k) || sum <= 0) return;
                double[] r = made.computeIfAbsent(k, x -> new double[2]);
                if (m.op > 0) r[0] += m.load * 1200 / m.op * v[1] * v[0] / sum; else r[1] = 1;
            });
        }
        // Lo que otra maquina usa no sale de la fabrica; si todo se usa, se dice todo
        Map<String, double[]> last = new LinkedHashMap<>(made);
        last.keySet().removeAll(used);
        // Recien prendida todavia no se ve quien usa que: lo que sirve para hacer otra cosa de aqui tampoco es lo ultimo
        for (String k : List.copyOf(last.keySet())) if (last.size() > 1 && made.keySet().stream().anyMatch(o -> !o.equals(k) && from(l, o).contains(k) && !from(l, k).contains(o))) last.remove(k);
        if (last.isEmpty()) last = made;
        List<TableroPayload.Sale> out = new ArrayList<>();
        last.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue()[0], a.getValue()[0])).limit(6)
                .forEach(e -> out.add(new TableroPayload.Sale(e.getKey(), e.getValue()[1] > 0 ? -1 : (int) Math.min(1e8, Math.round(e.getValue()[0] * 10)))));
        // Una que ya lleno su salida mientras las demas trabajan no es un problema
        Maq root = root(f);
        if (root != null && busy > 0 && (root.causa == Causa.LLENO || !root.worked)) root = null;
        Component line = f.down > 0 || f.machines.isEmpty() && force == null ? Component.translatable(force != null && force.stress() > force.capacity() ? "linewright.causa.sobrecarga" : "linewright.fabrica.parada")
                : root != null ? Component.translatable("linewright.tablero.frena", name(f, root), why(root)) : Component.empty();
        int state = f.machines.isEmpty() ? force == null ? 2 : 0 : f.down > 0 ? 2 : samples < 20 ? 4 : busy == 0 && root != null && root.worked ? 2 : busy > 0 && root == null ? 0 : 1;
        return new TableroPayload(at, new TableroPayload.Cuenta(state, busy, all), out, line, force == null ? new TableroPayload.Giro(0, 0, 0) : new TableroPayload.Giro(force.rpm(), force.stress(), force.capacity()));
    }
    /** Cuanto da y cuanto pide la red de esa pieza; null si nada la mueve. */
    private static FuerzaPayload force(GlobalPos at, Fabrica f, ServerLevel l) {
        KineticBlockEntity a = l.getBlockEntity(at.pos()) instanceof KineticBlockEntity k && k.hasNetwork() ? k : null;
        if (a == null) for (BlockPos p : f.net) if (l.isLoaded(p) && l.getBlockEntity(p) instanceof KineticBlockEntity k && k.hasNetwork()) { a = k; break; }
        KineticNetwork n = a == null ? null : a.getOrCreateNetwork();
        if (n == null || n.sources.isEmpty()) return null;
        return new FuerzaPayload(at.pos(), Math.round(Math.abs(a.getTheoreticalSpeed())), (int) Math.min(Integer.MAX_VALUE, Math.round((double) n.calculateStress())), (int) Math.min(Integer.MAX_VALUE, Math.round((double) n.calculateCapacity())));
    }
    private static boolean holds(ServerPlayer p, GlobalPos g) {
        for (ItemStack s : List.of(p.getMainHandItem(), p.getOffhandItem())) { EstucheData d = s.get(Linewright.ESTUCHE_DATA.get()); if (d != null && d.factories().contains(g)) return true; }
        return false;
    }

    private static void check(ServerLevel l, GlobalPos at, Fabrica f) {
        KineticBlockEntity a = l.getBlockEntity(at.pos()) instanceof KineticBlockEntity k ? k : null;
        // La pieza marcada se quedo sin giro: si otra maquina de la fabrica sigue girando, la fabrica no esta parada
        if (a == null || !a.isOverStressed() && a.getSpeed() == 0) for (BlockPos p : f.machines.keySet()) if (l.isLoaded(p) && l.getBlockEntity(p) instanceof KineticBlockEntity k && k.hasNetwork() && k.getSpeed() != 0) { a = k; break; }
        if (a == null) for (BlockPos p : f.net) if (l.isLoaded(p) && l.getBlockEntity(p) instanceof KineticBlockEntity k) { a = k; break; }    // quitaron la pieza marcada
        if (a == null) return;
        f.age += EVERY;
        if (f.age >= REFRESH && a.hasNetwork()) { f.age = 0; discover(l, a, f); }
        for (Maq m : f.machines.values()) {
            if (!l.isLoaded(m.pos)) { m.gone = true; continue; }
            BlockEntity be = l.getBlockEntity(m.pos);
            m.gone = be == null || be.getBlockState().getBlock() != m.block;
            if (m.gone) continue;
            m.busy = false;
            m.stop(Causa.NADA, null);
            look(l, m, be);
            if (m.busy) m.make();
            if (m.out != null && m.gave.size() < MAX_KINDS) m.gave.add(Solver.key(m.out));
            for (Thing t : m.ins) if (m.used.size() < MAX_KINDS) m.used.add(Solver.key(t));
            m.samples++;
            m.load += ((m.busy ? 1 : 0) - m.load) / Math.min(m.samples, 170);      // promedio del ultimo minuto
            if (m.busy) {
                m.gap = Math.max(0, m.idle > m.gap && m.idle < MAX_GAP ? m.idle : m.gap - 1);
                m.idle = 0;
                m.worked = true;
                m.told = false;
            } else m.idle += EVERY;
        }
        // Si se paro toda la red, es un solo aviso
        boolean over = a.isOverStressed(), down = over || a.getSpeed() == 0;
        f.down = down ? f.down + EVERY : 0;
        if (!down) {
            if (f.told) for (Maq m : f.machines.values()) { m.told = false; m.idle = 0; }      // volvio el giro: la que no arranque merece su propio aviso
            f.told = false;
            alerts(l, f);
            return;
        }
        if (f.told || f.down < WAIT / 2) return;
        f.told = true;
        boolean worked = false;
        for (Maq m : f.machines.values()) { worked |= m.worked; m.told = true; }
        if (worked) say(l, f, at.pos(), Component.translatable(over ? "linewright.aviso.sobrecarga" : "linewright.aviso.sin_giro"));
    }

    private static void alerts(ServerLevel l, Fabrica f) {
        for (Maq m : f.machines.values()) {
            if (m.gone || !m.worked || m.told || !m.still(Math.max(WAIT, m.gap * 2))) continue;
            m.told = true;
            if (cause(f, m) != null) continue;           // para por culpa de otra: de esa ya se avisa
            int same = 1;
            boolean before = false;
            for (Maq o : f.machines.values()) if (o != m && o.block == m.block && o.causa == m.causa && Objects.equals(o.what, m.what) && o.still(WAIT / 4) && o.worked) {
                if (o.told) before = true;
                o.told = true;
                same++;
            }
            if (before) continue;                        // otra igual ya aviso lo mismo
            int more = 0;
            for (Maq o : f.machines.values()) if (o != m && o.still(WAIT / 2) && cause(f, o) != null) more++;
            var t = same == 1 ? Component.translatable("linewright.aviso.una", name(f, m), why(m)) : Component.translatable("linewright.aviso.varias", same, m.label(), why(m));
            if (more > 0) t.append(" ").append(Component.translatable("linewright.aviso.mas", more));
            say(l, f, m.pos, t);
        }
    }
    /** La maquina parada que explica por que para esta, o null si el problema empieza aqui. */
    private static Maq cause(Fabrica f, Maq m) {
        if (m.what == null) return null;
        for (Maq o : f.machines.values()) {
            if (o == m || !o.still(WAIT / 2)) continue;
            if (m.causa == Causa.FALTA && m.what.equals(o.out) && o.causa != Causa.LLENO) return o;
            if (m.causa == Causa.LLENO && o.ins.contains(m.what) && o.causa != Causa.FALTA) return o;
        }
        return null;
    }
    private static void say(ServerLevel l, Fabrica f, BlockPos pos, Component text) {
        for (ServerPlayer p : f.watchers) if (p.connection.hasChannel(AvisoPayload.TYPE)) PacketDistributor.sendToPlayer(p, new AvisoPayload(text, pos));
    }

    // ---------- que decir ----------

    private static Component name(Fabrica f, Maq m) {
        boolean one = f.machines.values().stream().noneMatch(o -> o != m && o.block == m.block);
        return one ? m.label() : m.label().append(" " + m.n);
    }
    private static Component why(Maq m) {
        String k = "linewright.causa." + m.causa.name().toLowerCase(Locale.ROOT);
        return m.what == null ? Component.translatable(k) : Component.translatable(k + "_de", m.what.name());
    }

    /** La que esta parada sin culpa de otra; null si no hay. */
    private static Maq root(Fabrica f) {
        return f.machines.values().stream().filter(m -> !m.gone && m.still(WAIT / 2) && cause(f, m) == null && !(m.causa == Causa.FALTA && m.what != null && f.machines.values().stream().anyMatch(o -> m.what.equals(o.out))))
                .min(Comparator.comparing((Maq m) -> !m.worked)).orElse(null);
    }
    private static FabricaPayload report(GlobalPos at, Fabrica f) {
        Map<String, List<Maq>> kinds = new LinkedHashMap<>();
        int samples = 0;
        for (Maq m : f.machines.values()) if (!m.gone) { if (!m.still(WAIT / 2)) kinds.computeIfAbsent(m.kind(), k -> new ArrayList<>()).add(m); samples = Math.max(samples, m.samples); }
        List<Maq> slow = List.of();
        double top = 0, low = 1;
        for (var l : kinds.values()) {
            double v = l.stream().mapToDouble(m -> m.load).average().orElse(0);
            if (v > top) { top = v; slow = l; }
            low = Math.min(low, v);
        }
        List<Component> say = new ArrayList<>();
        if (f.machines.isEmpty()) {
            say.add(Component.translatable(f.down > 0 ? "linewright.fabrica.parada" : "linewright.fabrica.motor"));
            return new FabricaPayload(at.pos(), List.of(), say, "", "", 0);
        }
        // Primero lo que esta parado sin culpa de otra; luego la que nunca descansa mientras las demas esperan
        Maq root = root(f);
        boolean found = !slow.isEmpty() && samples >= 85 && top >= 0.6 && (kinds.size() == 1 || low < top - 0.15);
        if (f.down > 0) { say.add(Component.translatable("linewright.fabrica.parada")); slow = List.of(); }
        else if (root != null) say.add(Component.translatable("linewright.fabrica.frena", name(f, root), why(root)));
        if (f.down == 0 && found) {
            Maq m = slow.get(0);
            say.add(Component.translatable("linewright.fabrica.lenta", slow.size() == 1 ? name(f, m) : Component.literal(slow.size() + " × ").append(m.label()), Math.round(top * 100)));
            say.add(m.rpm > 0 && m.rpm < 256 ? Component.translatable("linewright.fabrica.sube", m.rpm) : Component.translatable("linewright.fabrica.otra"));
        } else {
            slow = List.of();
            if (say.isEmpty() || samples < 85 && f.down == 0) say.add(Component.translatable(samples < 85 ? "linewright.fabrica.midiendo" : "linewright.fabrica.sobra"));
        }
        List<FabricaPayload.M> l = new ArrayList<>();
        for (Maq m : f.machines.values()) {
            if (m.gone) continue;
            int s = m.still(WAIT / 2) ? FabricaPayload.PARADA : m.busy || m.idle < 60 ? FabricaPayload.TRABAJA : FabricaPayload.ESPERA;
            l.add(new FabricaPayload.M(m.pos, s, slow.contains(m), (int) Math.round(m.load * 100), name(f, m), s == FabricaPayload.TRABAJA || m.causa == Causa.NADA ? Component.empty() : why(m)));
        }
        Maq m = slow.isEmpty() ? null : slow.get(0);
        return new FabricaPayload(at.pos(), l, say, m == null ? "" : BuiltInRegistries.BLOCK.getKey(m.block).toString(), m == null || m.out == null ? "" : Solver.key(m.out), slow.size());
    }

    // ---------- leer la fabrica como plano ----------

    /** Que hace cada maquina de las fabricas que ese jugador trae marcadas y estan cargadas. */
    public static List<LecturaPayload.Respuesta> read(ServerPlayer player) {
        List<LecturaPayload.Respuesta> l = new ArrayList<>();
        ServerLevel level = player.serverLevel();
        // Lo que va a medias en un armado en secuencia cuenta como el resultado
        Map<String, String> half = half(level);
        for (var e : ALL.entrySet()) {
            if (e.getKey().dimension() != level.dimension() || !holds(player, e.getKey()) || !level.isLoaded(e.getKey().pos())) continue;
            Map<String, LecturaPayload.Grupo> groups = new LinkedHashMap<>();
            for (Maq m : e.getValue().machines.values()) {
                if (m.gone) continue;
                boolean wheels = m.block == com.simibubi.create.AllBlocks.CRUSHING_WHEEL_CONTROLLER.get();
                String block = BuiltInRegistries.BLOCK.getKey(wheels ? com.simibubi.create.AllBlocks.CRUSHING_WHEEL.get() : m.block).toString();
                Set<String> outs = new TreeSet<>(), ins = new TreeSet<>();
                for (String k : m.gave) outs.add(half.getOrDefault(k, k));
                for (String k : m.used) if (!half.containsKey(k)) ins.add(k);
                add(groups, block, "", wheels ? 2 : m.size, m.rpm, outs, ins);
            }
            e.getValue().fans.removeIf(p -> level.isLoaded(p) && !(level.getBlockEntity(p) instanceof EncasedFanBlockEntity));
            for (BlockPos p : e.getValue().fans) {
                if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof EncasedFanBlockEntity fan)) continue;
                String stage = blows(level, fan);
                if (stage != null) add(groups, "create:encased_fan", stage, 1, Math.round(Math.abs(fan.getSpeed())), Set.of(), Set.of());
            }
            l.add(new LecturaPayload.Respuesta(e.getKey().pos(), List.copyOf(groups.values())));
        }
        return l;
    }
    private static void add(Map<String, LecturaPayload.Grupo> to, String block, String stage, int n, int rpm, Set<String> outs, Set<String> ins) {
        to.merge(block + stage + outs, new LecturaPayload.Grupo(block, stage, n, rpm, List.copyOf(outs), List.copyOf(ins)), (a, b) -> {
            Set<String> all = new TreeSet<>(a.ins());
            for (String k : b.ins()) if (all.size() < MAX_KINDS) all.add(k);
            return new LecturaPayload.Grupo(block, stage, a.count() + b.count(), Math.max(a.rpm(), b.rpm()), a.outs(), List.copyOf(all));
        });
    }
    /** Que proceso hace un ventilador, segun lo que tiene enfrente. */
    private static String blows(ServerLevel l, EncasedFanBlockEntity fan) {
        Direction d = fan.getBlockState().getValue(BlockStateProperties.FACING);
        for (int i = 1; i <= 4; i++) {
            BlockPos p = fan.getBlockPos().relative(d, i);
            if (!l.isLoaded(p)) return null;
            FanProcessingType t = FanProcessingType.getAt(l, p);
            if (t == AllFanProcessingTypes.SPLASHING) return "create:splashing";
            if (t == AllFanProcessingTypes.HAUNTING) return "create:haunting";
            if (t == AllFanProcessingTypes.BLASTING) return "linewright:ventilador_lava";
            if (t == AllFanProcessingTypes.SMOKING) return "linewright:ventilador_fuego";
            var other = t == null ? null : com.simibubi.create.api.registry.CreateBuiltInRegistries.FAN_PROCESSING_TYPE.getKey(t);
            if (other != null && Solver.machineFor(other).toString().equals("create:encased_fan")) return other.toString();
        }
        return null;
    }

    // ---------- cada maquina ----------

    private static void look(ServerLevel l, Maq m, BlockEntity be) {
        if (be instanceof KineticBlockEntity k) {
            m.rpm = Math.round(Math.abs(k.getSpeed()));
            if (k.isOverStressed()) { m.stop(Causa.SOBRECARGA, null); return; }
            if (k.getSpeed() == 0) { m.stop(Causa.GIRO, null); return; }
            if (!k.isSpeedRequirementFulfilled()) { m.stop(Causa.LENTO, null); return; }
        }
        if (be instanceof BasinOperatingBlockEntity b) {
            m.busy = Boolean.TRUE.equals(call(BasinOperatingBlockEntity.class, "isRunning", b));
            if (l.getBlockEntity(m.pos.below(2)) instanceof BasinBlockEntity basin) basin(l, m, b, basin);
            else if (b instanceof MechanicalPressBlockEntity press) {
                ItemStack st = under(l, m, m.pos.below(2));
                if (!ItemStack.isSameItemSameComponents(st, m.asked) || st.isEmpty()) {
                    m.asked = st.copy();
                    ItemStack o = st.isEmpty() ? ItemStack.EMPTY : press.getRecipe(st).map(r -> r.value().getResultItem(l.registryAccess())).orElse(ItemStack.EMPTY);
                    m.answer = o.isEmpty() ? null : Thing.of(o.getItem());
                    m.count = Math.max(1, o.getCount());
                    m.op = op("create:pressing", m.rpm, 0, 0);
                }
                belt(m, st);
            } else if (id(be).equals(Addon.SLICER)) {
                IItemHandler hand = l.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, m.pos, null);
                ItemStack tool = hand == null || hand.getSlots() == 0 ? ItemStack.EMPTY : hand.getStackInSlot(0), st = under(l, m, m.pos.below(2));
                if (!ItemStack.isSameItemSameComponents(st, m.asked) || st.isEmpty()) {
                    m.asked = st.copy();
                    ItemStack o = ItemStack.EMPTY;
                    if (!st.isEmpty()) for (var h : l.getRecipeManager().getRecipes()) if (BuiltInRegistries.RECIPE_TYPE.getKey(h.value().getType()) instanceof net.minecraft.resources.ResourceLocation t && t.toString().equals("sliceanddice:cutting")
                            && !h.value().getIngredients().isEmpty() && h.value().getIngredients().get(0).test(st)) { o = h.value().getResultItem(l.registryAccess()); break; }
                    m.answer = o.isEmpty() ? null : Thing.of(o.getItem());
                    m.count = Math.max(1, o.getCount());
                    m.op = op("sliceanddice:cutting", m.rpm, 0, 0);
                }
                if (!tool.isEmpty()) m.extra = Thing.of(tool.getItem());
                else if (!st.isEmpty()) { m.stop(Causa.FALTA, m.extra); return; }
                belt(m, st);
            }
        } else if (id(be).equals(Addon.MILL)) {
            IItemHandler inv = l.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, m.pos, null);
            if (inv == null || inv.getSlots() == 0) return;
            ItemStack in = inv.getStackInSlot(0);
            for (int i = 1; i < inv.getSlots(); i++) {
                ItemStack o = inv.getStackInSlot(i);
                if (o.isEmpty()) continue;
                m.out = Thing.of(o.getItem());
                m.op = op("createaddition:rolling", m.rpm, 0, 0);
                if (o.getCount() >= Math.min(o.getMaxStackSize(), inv.getSlotLimit(i))) { m.stop(Causa.LLENO, m.out); return; }
            }
            if (in.isEmpty()) m.stop(Causa.FALTA, m.in);
            else { m.busy = true; m.took(in); }
        } else if (be instanceof DeployerBlockEntity d) deployer(l, m, d);
        else if (be instanceof MillstoneBlockEntity mill) {
            ItemStack in = mill.inputInv.getStackInSlot(0);
            for (int i = 0; i < mill.outputInv.getSlots(); i++) {
                ItemStack o = mill.outputInv.getStackInSlot(i);
                if (o.isEmpty()) continue;
                m.out = Thing.of(o.getItem());
                m.op = op("create:milling", m.rpm, field(MillstoneBlockEntity.class, "lastRecipe", mill) instanceof ProcessingRecipe<?, ?> r ? r.getProcessingDuration() : 0, 0);
                if (o.getCount() >= Math.min(o.getMaxStackSize(), mill.outputInv.getSlotLimit(i))) { m.stop(Causa.LLENO, m.out); return; }
            }
            if (in.isEmpty()) m.stop(Causa.FALTA, m.in);
            else { m.busy = true; m.took(in); }
        } else if (be instanceof SawBlockEntity saw) { inside(m, saw.inventory); m.op = op("create:cutting", m.rpm, 0, 0); }
        else if (be instanceof CrushingWheelControllerBlockEntity c) {
            m.rpm = 0;
            if (c.crushingspeed == 0) m.stop(Causa.GIRO, null); else inside(m, c.inventory);
        } else if (be instanceof SpoutBlockEntity s) spout(l, m, s);
        else if (be instanceof MechanicalCrafterBlockEntity c && l.isAreaLoaded(m.pos, 16)) crafter(m, c);
    }

    private static double op(String stage, int rpm, int duration, int slots) { return rpm <= 0 ? 0 : Ritmo.ticks(net.minecraft.resources.ResourceLocation.parse(stage), rpm, duration, slots); }
    private static void basin(ServerLevel l, Maq m, BasinOperatingBlockEntity b, BasinBlockEntity basin) {
        if (field(BasinOperatingBlockEntity.class, "currentRecipe", b) instanceof Recipe<?> r && r != m.recipe) {
            m.recipe = r;
            m.ins.clear();
            ItemStack o = r.getResultItem(l.registryAccess());
            m.count = Math.max(1, o.getCount());
            m.op = op(b instanceof MechanicalPressBlockEntity ? "create:compacting" : "create:mixing", m.rpm, r instanceof ProcessingRecipe<?, ?> p ? p.getProcessingDuration() : 0, 0);
            if (o.isEmpty()) m.op = 0;
            m.out = !o.isEmpty() ? Thing.of(o.getItem()) : r instanceof ProcessingRecipe<?, ?> p && !p.getFluidResults().isEmpty() ? Thing.of(p.getFluidResults().get(0).getFluid()) : null;
        }
        if (m.busy) {
            IItemHandler inv = basin.getInputInventory();
            if (m.recipe != null) for (int i = 0; i < inv.getSlots(); i++) {
                ItemStack st = inv.getStackInSlot(i);
                if (!st.isEmpty() && m.recipe.getIngredients().stream().anyMatch(g -> g.test(st))) m.took(st);
            }
            return;
        }
        if (!basin.canContinueProcessing()) { m.stop(Causa.LLENO, m.out); return; }
        if (m.recipe == null) { m.stop(Causa.FALTA, null); return; }
        IItemHandler inv = basin.getInputInventory();
        int[] left = new int[inv.getSlots()];
        for (int i = 0; i < left.length; i++) left[i] = inv.getStackInSlot(i).getCount();
        for (Ingredient g : m.recipe.getIngredients()) {
            if (g.isEmpty()) continue;
            boolean ok = false;
            for (int i = 0; i < left.length && !ok; i++) if (left[i] > 0 && g.test(inv.getStackInSlot(i))) { left[i]--; ok = true; }
            if (ok) continue;
            Thing t = m.ins.stream().filter(x -> !x.isFluid() && g.test(new ItemStack(x.item()))).findFirst().orElse(null);
            m.stop(Causa.FALTA, t != null || g.getItems().length == 0 ? t : Thing.of(g.getItems()[0].getItem()));
            return;
        }
        if (m.recipe instanceof ProcessingRecipe<?, ?> p) {
            IFluidHandler tank = basin.inputTank.getCapability();
            for (var g : p.getFluidIngredients()) {
                boolean ok = false;
                for (int i = 0; i < tank.getTanks() && !ok; i++) ok = g.test(tank.getFluidInTank(i));
                if (!ok) { m.stop(Causa.FALTA, g.getFluids().length == 0 ? null : Thing.of(g.getFluids()[0].getFluid())); return; }
            }
            if (!p.getRequiredHeat().testBlazeBurner(BasinBlockEntity.getHeatLevelOf(l.getBlockState(m.pos.below(3))))) { m.stop(Causa.CALOR, null); return; }
        }
        if (!BasinRecipe.match(basin, m.recipe)) m.stop(Causa.LLENO, m.out);
    }
    /** Maquinas que trabajan sobre una banda o un deposito; answer = lo que sale de lo que tienen debajo. */
    private static void belt(Maq m, ItemStack st) {
        if (m.busy) { if (m.answer != null) { m.took(st); m.out = m.answer; } return; }
        if (m.causa != Causa.NADA) return;
        if (st.isEmpty()) m.stop(Causa.FALTA, m.in);
        else if (m.answer == null) m.stop(Causa.LLENO, Thing.of(st.getItem()));
    }
    /** Lo que hay en la banda o deposito; si la banda no se mueve, lo deja anotado. */
    private static ItemStack under(Level l, Maq m, BlockPos p) {
        BlockEntity be = l.getBlockEntity(p);
        if (be instanceof DepotBlockEntity d) return d.getHeldItem();
        if (be instanceof BeltBlockEntity b) {
            if (!m.busy && b.getSpeed() == 0) m.stop(Causa.BANDA, null);
            BeltBlockEntity c = b.getControllerBE();
            var t = c == null || c.getInventory() == null ? null : c.getInventory().getStackAtOffset(b.index);
            if (t != null) return t.stack;
        }
        return ItemStack.EMPTY;
    }
    private static void deployer(ServerLevel l, Maq m, DeployerBlockEntity d) {
        m.busy = !"WAITING".equals(String.valueOf(field(DeployerBlockEntity.class, "state", d)));
        BlockPos aim = m.pos.relative(d.getBlockState().getValue(BlockStateProperties.FACING), 2);
        if (!l.isLoaded(aim)) return;
        boolean line = l.getBlockEntity(aim) instanceof DepotBlockEntity || l.getBlockEntity(aim) instanceof BeltBlockEntity;
        ItemStack hand = d.getPlayer() == null ? ItemStack.EMPTY : d.getPlayer().getMainHandItem();
        if (!hand.isEmpty()) { m.extra = Thing.of(hand.getItem()); m.ins.add(m.extra); }
        ItemStack st = under(l, m, aim);
        if (!line) { if (!m.busy && hand.isEmpty()) m.stop(Causa.MANO, m.extra); return; }
        if (hand.isEmpty()) { m.busy = false; m.stop(Causa.MANO, m.extra); return; }
        if (!ItemStack.isSameItemSameComponents(st, m.asked) || m.answer == null) {
            m.asked = st.copy();
            var r = st.isEmpty() || hand.isEmpty() ? null : d.getRecipe(st);
            m.answer = r == null ? null : Thing.of(r.value().getResultItem(l.registryAccess()).getItem());
            m.count = r == null ? 1 : Math.max(1, r.value().getResultItem(l.registryAccess()).getCount());
            m.op = op("create:deploying", m.rpm, 0, 0);
        }
        m.busy &= m.answer != null;      // sin receta solo golpea al aire
        belt(m, st);
    }
    private static void inside(Maq m, ProcessingInventory inv) {
        if (inv.isEmpty()) { m.stop(Causa.FALTA, m.in); return; }
        ItemStack first = ItemStack.EMPTY;
        for (int i = 0; i < inv.getSlots() && first.isEmpty(); i++) first = inv.getStackInSlot(i);
        if (inv.appliedRecipe) { m.out = Thing.of(first.getItem()); m.count = first.getCount(); } else m.took(first);
        if (inv.appliedRecipe && inv.remainingTime <= 0) m.stop(Causa.LLENO, m.out); else m.busy = true;
    }
    private static void spout(ServerLevel l, Maq m, SpoutBlockEntity s) {
        m.busy = s.processingTicks > 0;
        ItemStack st = under(l, m, m.pos.below(2));
        FluidStack fl = s.getBehaviour(SmartFluidTankBehaviour.TYPE).getPrimaryHandler().getFluid();
        if (!fl.isEmpty()) { m.extra = Thing.of(fl.getFluid()); m.ins.add(m.extra); }
        if (m.busy) {
            m.took(st);
            if (!st.isEmpty() && !fl.isEmpty() && !ItemStack.isSameItemSameComponents(st, m.asked)) {
                m.asked = st.copy();
                int need = FillingBySpout.getRequiredAmountForItem(l, st, fl);
                ItemStack full = need > 0 ? FillingBySpout.fillItem(l, need, st.copyWithCount(1), fl.copy()) : ItemStack.EMPTY;
                if (!full.isEmpty()) { m.out = Thing.of(full.getItem()); m.op = 26; }
            }
            return;
        }
        if (m.causa != Causa.NADA) return;
        if (fl.isEmpty()) m.stop(Causa.FALTA, m.extra);
        else if (st.isEmpty()) m.stop(Causa.FALTA, m.in);
        else if (FillingBySpout.canItemBeFilled(l, st)) m.stop(Causa.FALTA, m.extra);
        else m.stop(Causa.LLENO, Thing.of(st.getItem()));
    }
    private static void crafter(Maq m, MechanicalCrafterBlockEntity root) {
        List<MechanicalCrafterBlockEntity> chain = RecipeGridHandler.getAllCraftersOfChain(root);
        if (chain == null) chain = List.of(root);
        m.size = chain.size();
        String phase = String.valueOf(field(MechanicalCrafterBlockEntity.class, "phase", root));
        for (var c : chain) {
            // Lo que ya junto: antes de armar son los ingredientes, al entregar es el resultado
            String ph = String.valueOf(field(MechanicalCrafterBlockEntity.class, "phase", c));
            if (ph.equals("IDLE") || ph.equals("CRAFTING") || !(field(RecipeGridHandler.GroupedItems.class, "grid", field(MechanicalCrafterBlockEntity.class, "groupedItems", c)) instanceof Map<?, ?> g)) continue;
            for (Object o : g.values()) if (o instanceof ItemStack st && !st.isEmpty()) if (ph.equals("INSERTING")) { m.out = Thing.of(st.getItem()); m.count = st.getCount(); m.op = op("linewright:crafter", m.rpm, 0, m.size); } else m.took(st);
        }
        if (phase.equals("INSERTING")) { m.stop(Causa.LLENO, m.out); return; }
        for (var c : chain) m.busy |= !"IDLE".equals(String.valueOf(field(MechanicalCrafterBlockEntity.class, "phase", c)));
        Thing lack = null;
        boolean empty = true;
        for (var c : chain) {
            ItemStack st = c.getInventory().getStackInSlot(0);
            if (!st.isEmpty()) { m.took(st); m.slots.put(c.getBlockPos(), m.in); empty = false; }
            else if (lack == null) lack = m.slots.get(c.getBlockPos());
        }
        if (!m.busy && (lack != null || empty)) m.stop(Causa.FALTA, lack != null || m.ins.size() != 1 ? lack : m.in);
    }

    // ---------- lo que Create no deja leer directo ----------

    private static final Map<String, AccessibleObject> OPEN = new HashMap<>();
    private static Object field(Class<?> c, String name, Object o) {
        try {
            AccessibleObject a = OPEN.get(c.getName() + name);
            if (a == null) { a = c.getDeclaredField(name); a.setAccessible(true); OPEN.put(c.getName() + name, a); }
            return ((Field) a).get(o);
        } catch (ReflectiveOperationException | RuntimeException e) { return null; }
    }
    private static Object call(Class<?> c, String name, Object o) {
        try {
            AccessibleObject a = OPEN.get(c.getName() + name);
            if (a == null) { a = c.getDeclaredMethod(name); a.setAccessible(true); OPEN.put(c.getName() + name, a); }
            return ((Method) a).invoke(o);
        } catch (ReflectiveOperationException | RuntimeException e) { return null; }
    }
}
