package mx.linewright.client;

import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.foundation.utility.CreatePaths;
import mx.linewright.Giro;
import mx.linewright.Motor;
import mx.linewright.PlanData;
import mx.linewright.PlanSpec;
import mx.linewright.Traza;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;

/** Guarda la fabrica fantasma, con sus ejes, como esquema de Create: un .nbt de estructura en la carpeta schematics del juego. */
final class Esquema {
    private Esquema() {}

    /** Devuelve el nombre del archivo, o null si el plano no tiene ninguna maquina que poner. Los detalles van al chat. */
    static String save(PlanSpec p) throws IOException {
        Traza.Dibujo d = Traza.draw(PlannerScreen.nodes(p), p);
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        int fluids = 0;
        for (Traza.Pieza x : d.parts()) {
            BlockState s = x.state();
            // El canon de Create no puede poner liquidos: los marca como imposibles
            if (s.getBlock() instanceof LiquidBlock) { fluids++; continue; }
            // Apagado seria la jaula vacia, que no calienta: se pide el quemador con su blaze
            if (s.hasProperty(BlazeBurnerBlock.HEAT_LEVEL)) s = s.setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING);
            blocks.put(x.pos(), s);
        }
        if (blocks.isEmpty()) return null;
        Giro.Red r = d.gears();
        blocks.putAll(r.parts());
        Map<BlockPos, CompoundTag> data = new HashMap<>(d.data());
        Carteles.add(d, blocks, data);
        boolean links = tune(data);
        String title = p.name().isBlank() ? PlanData.stackOf(p.target()).getHoverName().getString() : p.name();
        Path f = write(CreatePaths.SCHEMATICS_DIR, slug(title, p.target().getPath()), structure(blocks, data));

        MutableComponent name = Component.literal("schematics/" + f.getFileName()).withStyle(s -> s.withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, f.getParent().toAbsolutePath().toString())));
        tell("guardado", name);
        BlockPos z = d.size();
        // Lo primero que hay que saber: si algo queda sin conectar
        if (!d.hand().isEmpty()) Minecraft.getInstance().gui.getChat().addMessage(Component.translatable("linewright.esquema.mano", Fantasma.names(d.hand())).withStyle(ChatFormatting.YELLOW));
        tell(d.fits() ? "ocupa" : "no_cabe", z.getX() + " × " + z.getZ() + " × " + z.getY(), p.space().text());
        Motor m = Motor.de(p);
        if (m != null) {
            tell("motor", String.format(Locale.ROOT, "%,d", m.gives()), m.out());
            if (fluids > 0) tell("liquidos", fluids);
            Minecraft.getInstance().gui.getChat().addMessage(Component.translatable("linewright.motor.arranca_" + m.type().key()).withStyle(ChatFormatting.GRAY));
            return f.getFileName().toString();
        }
        if (d.wheels() != 0 && d.engine() != Motor.Tipo.WHEELS) Minecraft.getInstance().gui.getChat().addMessage(Medidas.engine(d).copy().withStyle(ChatFormatting.GRAY));
        else if (d.wheels() != 0) tell(d.wheels() > 0 ? "ruedas" : "ruedas_no", d.wheels());
        if (d.wheels() > 0) tell("ruedas_canon");
        if (p.keep() > 0 && d.belts()) tell(d.keep() > 0 ? "mantiene" : "mantiene_no", d.keep());
        if (links) tell("enlaces");
        if (!r.ends().isEmpty()) tell(d.belts() ? "puntas_bandas" : "puntas", r.ends().size());
        if (!r.idle().isEmpty()) {
            MutableComponent l = Component.empty();
            for (Block b : r.idle()) l.append(l.getSiblings().isEmpty() ? "" : ", ").append(b.getName());
            tell("sin_giro", l);
        }
        if (fluids > 0) tell("liquidos", fluids);
        if (p.mini() && d.belts()) Minecraft.getInstance().gui.getChat().addMessage(Medidas.makes(p, d).copy().withStyle(ChatFormatting.GRAY));
        if (d.cut()) tell("corta", Traza.MAX);
        if (p.belts() && !d.belts()) tell("sin_bandas");
        tell(!d.belts() ? "resto" : d.tower() ? "resto_mini" : "resto_bandas");
        if (blocks.values().stream().anyMatch(b -> b.is(net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:blaze_burner"))))) tell("quemadores");
        return f.getFileName().toString();
    }
    static void tell(String k, Object... a) { Minecraft.getInstance().gui.getChat().addMessage(Component.translatable("linewright.esquema." + k, a).withStyle(k.equals("guardado") ? ChatFormatting.GOLD : ChatFormatting.GRAY)); }

    /**
     * Los enlaces alcanzan 256 bloques: dos fabricas de lo mismo se apagarian entre si. Create distingue las frecuencias tambien por el color
     * del objeto, asi que cada archivo lleva uno al azar. Devuelve si habia enlaces.
     */
    private static boolean tune(Map<BlockPos, CompoundTag> data) {
        int color = new Random().nextInt(1 << 24);
        boolean any = false;
        for (Map.Entry<BlockPos, CompoundTag> e : data.entrySet()) {
            if (!e.getValue().contains("FrequencyLast")) continue;
            CompoundTag c = e.getValue().copy(), item = c.getCompound("FrequencyLast"), parts = item.getCompound("components"), dye = new CompoundTag();
            dye.putInt("rgb", color);
            dye.putBoolean("show_in_tooltip", false);
            parts.put("minecraft:dyed_color", dye);
            item.put("components", parts);
            e.setValue(c);
            any = true;
        }
        return any;
    }

    /** El mismo formato que guarda StructureTemplate, desde la esquina 0 0 0. */
    static CompoundTag structure(Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> data) {
        int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE}, max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (BlockPos p : blocks.keySet()) {
            int[] c = {p.getX(), p.getY(), p.getZ()};
            for (int i = 0; i < 3; i++) { min[i] = Math.min(min[i], c[i]); max[i] = Math.max(max[i], c[i]); }
        }
        Map<BlockState, Integer> ids = new LinkedHashMap<>();
        ListTag palette = new ListTag(), list = new ListTag();
        blocks.forEach((p, s) -> {
            Integer id = ids.get(s);
            if (id == null) { ids.put(s, id = ids.size()); palette.add(NbtUtils.writeBlockState(s)); }
            CompoundTag b = new CompoundTag();
            b.put("pos", ints(p.getX() - min[0], p.getY() - min[1], p.getZ() - min[2]));
            b.putInt("state", id);
            if (data.containsKey(p)) b.put("nbt", data.get(p));
            list.add(b);
        });
        CompoundTag t = new CompoundTag();
        t.put("size", ints(max[0] - min[0] + 1, max[1] - min[1] + 1, max[2] - min[2] + 1));
        t.put("palette", palette);
        t.put("blocks", list);
        t.put("entities", new ListTag());
        return NbtUtils.addCurrentDataVersion(t);
    }
    private static ListTag ints(int... v) { ListTag l = new ListTag(); for (int i : v) l.add(IntTag.valueOf(i)); return l; }

    /** El nombre puede venir del codigo de un desconocido: solo quedan letras sin acento y numeros. El prefijo evita los nombres reservados de Windows. */
    static String slug(String name, String fallback) {
        String s = plain(name);
        if (s.isEmpty()) s = plain(fallback);
        return "lw_" + (s.isEmpty() ? "plan" : s);
    }
    private static String plain(String v) {
        String s = Normalizer.normalize(v, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        s = s.substring(0, Math.min(24, s.length()));
        return s.replaceAll("^_|_$", "");
    }

    /** Nunca encima de otro archivo: si el nombre esta ocupado se numera; si es exactamente el mismo esquema, se queda el que ya estaba. */
    static Path write(Path dir, String name, CompoundTag t) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        NbtIo.writeCompressed(t, o);
        byte[] data = o.toByteArray();
        Files.createDirectories(dir);
        for (int i = 1; i < 1000; i++) {
            Path f = dir.resolve(name + (i == 1 ? "" : "_" + i) + ".nbt");
            try { Files.write(f, data, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE); return f; }
            catch (FileAlreadyExistsException e) { if (Files.isRegularFile(f) && Files.size(f) == data.length && Arrays.equals(Files.readAllBytes(f), data)) return f; }
        }
        throw new FileAlreadyExistsException(name);
    }
}
