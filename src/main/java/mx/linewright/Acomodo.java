package mx.linewright;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;
import java.util.stream.IntStream;

/**
 * Busca donde poner cada grupo de maquinas para que la linea ocupe poco, quepa en el espacio pedido y los pasos que se pasan material queden cerca.
 * Cada paso se parte en hileras; las hileras, ya con sus ejes, se acomodan como cajas en el piso, y en otro piso si hace falta.
 * Es una busqueda con suerte fija: el mismo plano da siempre el mismo acomodo. Que no encuentre lugar no prueba que no lo haya.
 */
final class Acomodo {
    /** Un paso y lo que lleva, en orden. */
    record Etapas(Solver.Node node, List<Traza.Etapa> stages) {}
    /** Una hilera con sus ejes, desde la esquina 0 0 0. wet = lleva lava o agua, que arriba se caeria. */
    private record Caja(List<Traza.Pieza> parts, Giro.Red gears, int w, int d, int h, boolean wet) {}
    /** Donde quedo cada caja: a lo ancho, a lo largo, altura. */
    private record Plano(List<Caja> boxes, int[] u, int[] v, int[] y, int w, int d, int h, List<Integer> floors, boolean turned, double cost) {}

    /** Lo mas que mide una hilera de maquinas, y anchos que se prueban cuando no hay limite. */
    private static final int[] CAPS = {1, 2, 3, 4, 5, 6, 8, 10, 13, 16, 20, 26, 40}, WIDES = {6, 8, 10, 12, 14, 16, 18, 20, 24, 28, 32, 40, 52, 64, 96, 128};
    private static final int HUGE = 100_000;

    private final List<Etapas> steps;
    private final List<int[]> links;
    /** Las cajas de cada paso con cada largo de hilera. */
    private final Caja[][][] boxes;

    private Acomodo(List<Etapas> steps, List<int[]> links) {
        this.steps = steps;
        this.links = links;
        boxes = new Caja[steps.size()][CAPS.length][];
        for (int i = 0; i < steps.size(); i++) for (int c = 0; c < CAPS.length; c++) {
            // Un largo mayor que todo el paso da lo mismo que el anterior
            boxes[i][c] = c > 0 && boxes[i][c - 1].length == 1 ? boxes[i][c - 1] : rows(i, CAPS[c]);
        }
    }

    static Traza.Dibujo de(List<Etapas> steps, List<int[]> links, Espacio e, boolean cut) {
        if (steps.isEmpty()) return new Traza.Dibujo(List.of(), List.of(), cut, new Giro.Red(Map.of(), List.of(), Set.of()), BlockPos.ZERO, List.of(0), true);
        Acomodo a = new Acomodo(steps, links);
        int w = e.wide() == 0 ? HUGE : e.wide(), d = e.deep() == 0 ? HUGE : e.deep(), h = e.high() == 0 ? HUGE : e.high();
        // Con dos bloques de paso entre maquinas si se puede, y si no con uno
        Plano p = a.search(w, d, h, 2);
        if (p == null || p.floors.size() > 1) { Plano q = a.search(w, d, h, 1); if (p == null || q != null && q.floors.size() < p.floors.size()) p = q; }
        boolean fits = p != null;
        // No cupo: se busca lo que si haria falta, soltando primero el largo
        if (p == null) p = a.search(w, HUGE, h, 1);
        if (p == null) p = a.search(HUGE, HUGE, h, 1);
        if (p == null) p = a.search(HUGE, HUGE, HUGE, 1);
        return a.build(p, cut, fits);
    }

    // ---------- hileras ----------

    private Caja[] rows(int step, int cap) {
        Etapas s = steps.get(step);
        List<Caja> l = new ArrayList<>();
        Traza.Hoja h = new Traza.Hoja();
        h.step = step;
        for (Traza.Etapa e : s.stages) {
            if (h.wide > 0) h.x = h.wide + 1;       // un hueco entre procesos distintos
            for (int i = 0; i < e.many(); i++) {
                if (h.wide > 0 && h.x + e.wide() > cap) { l.add(box(h)); h = new Traza.Hoja(); h.step = step; }
                Traza.unit(h, s.node, e.stage(), e.machine());
            }
        }
        l.add(box(h));
        return l.toArray(Caja[]::new);
    }
    private static Caja box(Traza.Hoja h) {
        // Quien mira al sur tiene la derecha hacia -x: asi las hileras se leen de izquierda a derecha
        List<Traza.Pieza> parts = h.parts.values().stream().map(p -> move(p, new BlockPos(-2 * p.pos().getX(), 0, 0))).toList();
        return corner(parts, Giro.de(parts));
    }
    private static Traza.Pieza move(Traza.Pieza p, BlockPos by) { return new Traza.Pieza(p.pos().offset(by), p.state(), p.icon(), p.step()); }
    private static Giro.Red move(Giro.Red r, BlockPos by) {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        r.parts().forEach((p, s) -> m.put(p.offset(by), s));
        return new Giro.Red(m, r.ends().stream().map(p -> p.offset(by)).toList(), r.idle());
    }
    /** La lleva a la esquina y la mide. La altura no se toca: las ruedas trituradoras van un bloque arriba del suelo. */
    private static Caja corner(List<Traza.Pieza> parts, Giro.Red r) {
        int[] a = {HUGE, HUGE, HUGE}, b = {-HUGE, -HUGE, -HUGE};
        List<BlockPos> all = new ArrayList<>(r.parts().keySet());
        for (Traza.Pieza p : parts) all.add(p.pos());
        for (BlockPos p : all) {
            int[] c = {p.getX(), p.getY(), p.getZ()};
            for (int i = 0; i < 3; i++) { a[i] = Math.min(a[i], c[i]); b[i] = Math.max(b[i], c[i]); }
        }
        BlockPos by = new BlockPos(-a[0], 0, -a[2]);
        return new Caja(parts.stream().map(p -> move(p, by)).toList(), move(r, by), b[0] - a[0] + 1, b[2] - a[2] + 1, b[1] + 1, parts.stream().anyMatch(p -> p.state().getBlock() instanceof LiquidBlock));
    }

    // ---------- busqueda ----------

    private Plano search(int w, int d, int h, int gap) {
        int n = steps.size();
        int[] flow = new int[n], dry = new int[n];
        for (int i = 0; i < n; i++) flow[i] = i;
        // Los liquidos no pueden ir arriba: tambien se prueba con ellos primero
        int k = 0;
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < n; i++) if (Arrays.stream(boxes[i][0]).anyMatch(Caja::wet) == (pass == 0)) dry[k++] = i;
        List<Intento> all = new ArrayList<>();
        for (int turn = 0; turn < 2; turn++) {
            int a = turn == 0 ? w : d, b = turn == 0 ? d : w;
            for (int wide : a == HUGE ? WIDES : IntStream.concat(Arrays.stream(WIDES).filter(x -> x < a), IntStream.of(a)).toArray()) for (int c = 0; c < CAPS.length; c++) {
                if (CAPS[c] > wide && c > 0) break;
                int[] caps = new int[n];
                Arrays.fill(caps, c);
                for (int[] order : Arrays.equals(flow, dry) ? List.of(flow) : List.of(flow, dry)) {
                    Plano p = pack(order, caps, wide, b, h, gap, turn == 1);
                    if (p != null) all.add(new Intento(p, order, caps, wide, b, turn == 1));
                }
            }
        }
        if (all.isEmpty()) return null;
        all.sort(Comparator.comparingDouble(i -> i.p.cost));
        Plano best = all.get(0).p;
        Random r = new Random(7);
        // Se mejora el mejor de cada ancho: si no, todos los intentos parten casi del mismo
        Set<Integer> done = new HashSet<>();
        for (Intento t : all) {
            if (done.size() >= 8) break;
            if (!done.add(t.wide * 2 + (t.turned ? 1 : 0))) continue;
            // El tope se cuenta en trabajo y no en tiempo, para que el resultado no dependa de la computadora
            long work = 1;
            for (Caja b : t.p.boxes) work += (long) t.wide * (b.w + gap);
            int tries = (int) Math.min(2000, 10_000_000L / work);
            Plano now = t.p;
            int[] order = t.order.clone(), caps = t.caps.clone();
            for (int i = 0; i < tries; i++) {
                int[] o = order.clone(), c = caps.clone();
                int x = r.nextInt(n), y = r.nextInt(n);
                switch (r.nextInt(3)) {
                    case 0 -> { int z = o[x]; o[x] = o[y]; o[y] = z; }
                    case 1 -> { int z = o[x]; if (x < y) System.arraycopy(o, x + 1, o, x, y - x); else System.arraycopy(o, y, o, y + 1, x - y); o[y] = z; }
                    default -> c[x] = r.nextInt(CAPS.length);
                }
                Plano p = pack(o, c, t.wide, t.deep, h, gap, t.turned);
                // Al principio acepta empeorar un poco, para no atorarse
                if (p == null || p.cost > now.cost + 6 * (1 - (double) i / tries) * r.nextDouble()) continue;
                now = p; order = o; caps = c;
                if (p.cost < best.cost) best = p;
            }
        }
        return best;
    }
    private record Intento(Plano p, int[] order, int[] caps, int wide, int deep, boolean turned) {}

    /** Pone las cajas en ese orden, cada una lo mas al frente que se pueda; null si no caben. */
    private Plano pack(int[] order, int[] caps, int wide, int deep, int high, int gap, boolean turned) {
        List<Caja> l = new ArrayList<>();
        int count = 0;
        for (int i : order) count += boxes[i][caps[i]].length;
        int[] u = new int[count], v = new int[count], y = new int[count], sky = new int[wide + gap];
        double[][] mid = new double[steps.size()][3];
        List<Integer> floors = new ArrayList<>(List.of(0));
        int base = 0, tall = 0, w = 0, d = 0, h = 0, last = 0;
        double spread = 0;
        for (int s : order) {
            Caja[] row = boxes[s][caps[s]];
            int from = l.size();
            for (Caja b : row) {
                if (b.w > wide || b.d > deep || b.h > high) return null;
                int bu = -1, bv = 0;
                for (int pass = 0; pass < 2 && bu < 0; pass++) {
                    if (pass == 1) { base += Math.max(tall + 1, 3); tall = 0; floors.add(base); Arrays.fill(sky, 0); }
                    if (base > 0 && b.wet || base + b.h > high) return null;
                    for (int at = 0; at + b.w <= wide; at++) {
                        int z = 0;
                        for (int i = at; i < at + b.w + gap && (bu < 0 || z <= bv); i++) z = Math.max(z, sky[i]);
                        if (z + b.d <= deep && (bu < 0 || z < bv || z == bv && Math.abs(at - last) < Math.abs(bu - last))) { bu = at; bv = z; }
                    }
                }
                if (bu < 0) return null;
                for (int i = bu; i < bu + b.w + gap; i++) sky[i] = bv + b.d + gap;
                int k = l.size();
                u[k] = bu; v[k] = bv; y[k] = base; last = bu;
                l.add(b);
                tall = Math.max(tall, b.h);
                w = Math.max(w, bu + b.w); d = Math.max(d, bv + b.d); h = Math.max(h, base + b.h);
                mid[s][0] += (bu + b.w / 2.0) / row.length; mid[s][1] += (bv + b.d / 2.0) / row.length; mid[s][2] += (double) base / row.length;
            }
            for (int i = from + 1; i < l.size(); i++) spread += Math.abs(u[i] - u[i - 1]) + Math.abs(v[i] - v[i - 1]) + 2 * Math.abs(y[i] - y[i - 1]);
        }
        double walk = 0;
        for (int[] k : links) walk += Math.abs(mid[k[0]][0] - mid[k[1]][0]) + Math.abs(mid[k[0]][1] - mid[k[1]][1]) + 2 * Math.abs(mid[k[0]][2] - mid[k[1]][2]);
        // Poco terreno, sin quedar como una tira; pocos pisos; material que camina poco; pocas puntas de eje que conectar
        double cost = 0.6 * w * d + 0.4 * Math.max(w, d) * Math.max(w, d) + 400 * (floors.size() - 1) + 8 * walk / Math.max(12, links.size()) + 6 * spread / Math.max(15, count) + 3 * count;
        return new Plano(l, u, v, y, w, d, h, floors, turned, cost);
    }

    // ---------- resultado ----------

    /** Junta las cajas ya puestas: centrado a lo ancho en x = 0 y desde z = 0 hacia el fondo. */
    private Traza.Dibujo build(Plano p, boolean cut, boolean fits) {
        int w = p.turned ? p.d : p.w, d = p.turned ? p.w : p.d;
        List<Traza.Pieza> parts = new ArrayList<>();
        Traza.Paso[] signs = new Traza.Paso[steps.size()];
        Map<BlockPos, BlockState> gears = new LinkedHashMap<>();
        List<BlockPos> ends = new ArrayList<>();
        Set<Block> idle = new LinkedHashSet<>();
        for (int i = 0; i < p.boxes.size(); i++) {
            Caja b = p.boxes.get(i);
            BlockPos by = new BlockPos(-p.u[i] - b.w + 1, p.y[i], p.v[i]);
            for (Traza.Pieza q : b.parts) parts.add(new Traza.Pieza(place(q.pos().offset(by), p.turned, w), p.turned ? q.state().rotate(Rotation.COUNTERCLOCKWISE_90) : q.state(), q.icon(), q.step()));
            b.gears.parts().forEach((q, s) -> gears.put(place(q.offset(by), p.turned, w), p.turned ? s.rotate(Rotation.COUNTERCLOCKWISE_90) : s));
            for (BlockPos q : b.gears.ends()) ends.add(place(q.offset(by), p.turned, w));
            idle.addAll(b.gears.idle());
            int s = b.parts.get(0).step();
            if (signs[s] == null) {
                int top = p.floors.size() > 1 ? b.h : Math.max(4, b.h) + s % 2;
                signs[s] = new Traza.Paso(steps.get(s).node.thing, steps.get(s).node.count, place(by.offset(b.w / 2, top, b.d / 2), p.turned, w));
            }
        }
        return new Traza.Dibujo(parts, List.of(signs), cut, new Giro.Red(gears, ends, idle), new BlockPos(w, p.h, d), p.floors, fits);
    }
    /** Del plano (x de 0 hacia abajo, z de 0 hacia arriba) al dibujo centrado; girado, lo ancho pasa a ser lo largo. */
    private static BlockPos place(BlockPos p, boolean turned, int w) { return turned ? new BlockPos(p.getZ() - (w - 1) + w / 2, p.getY(), -p.getX()) : p.offset(w / 2, 0, 0); }
}
