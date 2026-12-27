package mx.linewright;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Una linea convertida en un texto corto para pegarlo en un chat, y de regreso.
 * Lo que se pega puede venir de cualquiera: tiene tamano limitado, solo son datos (nunca se ejecuta nada) y cada campo se revisa.
 */
public final class Codigo {
    private Codigo() {}
    private static final String MARK = "LW1-";
    /** El tamano maximo y las bandas van como la eleccion de un objeto que no existe: una version anterior las salta y abre la linea igual. */
    private static final String SPACE = "i:linewright:space", BELTS = "i:linewright:belts", MINI = "i:linewright:mini", SOURCE = "i:linewright:source", KEEP = "i:linewright:keep", STYLE = "i:linewright:style";
    /** Largo del texto pegado, del codigo, y de lo que sale al descomprimirlo. */
    static final int MAX_PASTE = 20_000, MAX_CODE = 12_000, MAX_RAW = 64 * 1024;
    private static final Pattern CODE = Pattern.compile("LW1-([A-Za-z0-9+/]{8," + MAX_CODE + "}+)");

    public record Leido(PlanSpec spec, int missing) {}
    /** El mensaje es la clave de texto que se le ensena al jugador; what = que objeto falta, si es eso. */
    public static final class Malo extends Exception {
        public final String what;
        Malo(String key, String what) { super(key, null, false, false); this.what = what; }
    }

    public static boolean looksLike(String s) { return s != null && s.length() <= MAX_PASTE && s.contains(MARK); }

    public static String write(PlanSpec p) {
        p = p.sanitized();
        StringBuilder b = new StringBuilder();
        b.append(p.target()).append('\n').append(p.qty()).append('\n').append(p.minutes()).append('\n').append(p.rpm()).append('\n')
                .append(p.manual() ? 1 : 0).append('\n').append(clean(p.name()));
        p.choices().forEach((k, v) -> b.append('\n').append(k).append(' ').append(v));
        Espacio e = p.space();
        if (!e.free()) b.append('\n').append(SPACE).append(' ').append(e.wide()).append('/').append(e.deep()).append('/').append(e.high());
        if (p.belts()) b.append('\n').append(BELTS).append(" 1");
        if (p.mini()) b.append('\n').append(MINI).append(" 1");
        if (p.source()) b.append('\n').append(SOURCE).append(" 1");
        if (p.keep() > 0) b.append('\n').append(KEEP).append(' ').append(p.keep());
        if (!p.style().isEmpty()) b.append('\n').append(STYLE).append(' ').append(p.style());
        Deflater d = new Deflater(9);
        try {
            d.setInput(b.toString().getBytes(StandardCharsets.UTF_8));
            d.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            while (!d.finished()) out.write(buf, 0, d.deflate(buf));
            return MARK + Base64.getEncoder().withoutPadding().encodeToString(out.toByteArray());
        } finally { d.end(); }
    }

    public static Leido read(String text) throws Malo {
        if (text == null || text.length() > MAX_PASTE) throw new Malo("codigo_no", "");
        Matcher m = CODE.matcher(text);
        if (!m.find()) throw new Malo("codigo_no", "");
        byte[] zip;
        try { zip = Base64.getDecoder().decode(m.group(1)); } catch (IllegalArgumentException e) { throw new Malo("codigo_roto", ""); }
        String[] l = new String(inflate(zip), StandardCharsets.UTF_8).split("\n", PlanSpec.MAX_CHOICES + 14);
        if (l.length < 6) throw new Malo("codigo_roto", "");
        ResourceLocation target = l[0].length() > 200 ? null : ResourceLocation.tryParse(l[0]);
        if (target == null) throw new Malo("codigo_roto", "");
        if (!item(target)) throw new Malo("codigo_falta", target.toString());
        int qty = number(l[1], 1_000_000), minutes = number(l[2], 1440), rpm = number(l[3], 256);
        if (!l[4].equals("0") && !l[4].equals("1")) throw new Malo("codigo_roto", "");
        Map<String, String> choices = new LinkedHashMap<>();
        int missing = 0;
        Espacio space = Espacio.FREE;
        boolean belts = false, mini = false, source = false;
        int keep = 0;
        String style = "";
        for (int i = 6; i < Math.min(l.length, 12 + PlanSpec.MAX_CHOICES); i++) {
            int cut = l[i].indexOf(' ');
            if (cut < 3 || l[i].length() > 401) throw new Malo("codigo_roto", "");
            String key = l[i].substring(0, cut), recipe = l[i].substring(cut + 1);
            if (key.equals(SPACE)) {
                if (!recipe.matches("[0-9]{1,3}/[0-9]{1,3}/[0-9]{1,3}")) throw new Malo("codigo_roto", "");
                String[] v = recipe.split("/");
                space = new Espacio(Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2]));
                continue;
            }
            if (key.equals(BELTS)) { belts = recipe.equals("1"); continue; }
            if (key.equals(MINI)) { mini = recipe.equals("1"); continue; }
            if (key.equals(SOURCE)) { source = recipe.equals("1"); continue; }
            if (key.equals(KEEP)) { keep = number(recipe, 1_000_000); continue; }
            if (key.equals(STYLE)) { style = Estilo.clean(recipe); continue; }
            if (key.equals(Motor.KEY) || key.equals(Motor.DRIVE)) { choices.put(key, recipe); continue; }
            if (key.startsWith(Pedido.KEY)) { if (Pedido.read(recipe) != null) choices.put(key, recipe); else missing++; continue; }
            ResourceLocation id = ResourceLocation.tryParse(key.substring(2));
            boolean fluid = key.startsWith("f:");
            if (id == null || !fluid && !key.startsWith("i:") || !recipe.isEmpty() && ResourceLocation.tryParse(recipe) == null) throw new Malo("codigo_roto", "");
            if (fluid ? BuiltInRegistries.FLUID.containsKey(id) : item(id)) choices.put(key, recipe); else missing++;
        }
        return new Leido(new PlanSpec(target, qty, clean(l[5]), minutes, rpm, l[4].equals("1"), choices, space, belts, mini, source, keep, style).sanitized(), missing);
    }

    private static boolean item(ResourceLocation id) { return BuiltInRegistries.ITEM.containsKey(id) && !id.toString().equals("minecraft:air"); }
    private static int number(String s, int max) throws Malo {
        if (!s.matches("[0-9]{1,7}")) throw new Malo("codigo_roto", "");
        int n = Integer.parseInt(s);
        if (n < 1 || n > max) throw new Malo("codigo_roto", "");
        return n;
    }
    /** Descomprime sin pasar de MAX_RAW, para que un texto corto no pueda llenar la memoria. */
    private static byte[] inflate(byte[] zip) throws Malo {
        Inflater inf = new Inflater();
        try {
            inf.setInput(zip);
            byte[] out = new byte[MAX_RAW];
            int n = 0;
            while (!inf.finished()) {
                int k = n < out.length ? inf.inflate(out, n, out.length - n) : 0;
                if (k == 0 && !inf.finished()) throw new Malo("codigo_roto", "");
                n += k;
            }
            return java.util.Arrays.copyOf(out, n);
        } catch (DataFormatException e) {
            throw new Malo("codigo_roto", "");
        } finally { inf.end(); }
    }
    /** Nombre en una sola linea, sin codigos de color ni letras invisibles. */
    private static String clean(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().filter(c -> c != '\u00a7' && !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT
                && Character.getType(c) != Character.LINE_SEPARATOR && Character.getType(c) != Character.PARAGRAPH_SEPARATOR
                && Character.getType(c) != Character.SURROGATE).limit(PlanSpec.MAX_NAME).forEach(b::appendCodePoint);
        return b.toString().trim();
    }
}
