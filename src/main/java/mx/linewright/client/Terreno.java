package mx.linewright.client;

import mx.linewright.Espacio;
import mx.linewright.PlanSpec;
import mx.linewright.Traza;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.*;

/** El lugar donde se quiere construir: que estorba, cuanto espacio libre hay, y como acomodar ahi la fabrica. */
final class Terreno {
    private Terreno() {}
    /** Hasta donde se busca a los lados y hacia arriba. */
    private static final int REACH = 40, SKY = 48;

    // ---------- lo que estorba ----------

    /** block = bloques que hay que quitar; air = piezas de abajo que quedarian sin piso. */
    record Estado(List<BlockPos> block, int air) {}
    private static Traza.Dibujo of;
    private static Estado last;
    private static long at;
    static Estado look(Traza.Dibujo d) {
        long t = Util.getMillis();
        if (d == of && t - at < 500) return last;
        of = d; at = t;
        return last = read(d);
    }
    private static Estado read(Traza.Dibujo d) {
        var level = Minecraft.getInstance().level;
        List<BlockPos> block = new ArrayList<>();
        int low = d.parts().stream().mapToInt(p -> p.pos().getY()).min().orElse(0), air = 0;
        for (Traza.Pieza p : d.parts()) {
            if (!level.isLoaded(p.pos())) continue;
            var now = level.getBlockState(p.pos());
            if (!now.canBeReplaced() && !Guia.here(p, now)) block.add(p.pos());
            if (p.pos().getY() == low && level.getBlockState(p.pos().below()).canBeReplaced()) air++;
        }
        return new Estado(block, air);
    }

    // ---------- acomodarla ----------

    /** Donde y como queda: el plano (tal vez con otro tamano), su lugar y hacia donde mira. */
    record Lugar(PlanSpec spec, Traza.Dibujo base, BlockPos at, Direction look, boolean same) {}
    /** Un pedazo libre visto por quien coloca: de left a right a los lados y de near a far al frente, todo relativo a donde apunta. */
    record Hueco(int left, int right, int near, int far, int high, boolean floor) {
        int wide() { return right - left + 1; }
        int deep() { return far - near + 1; }
        boolean fits(BlockPos s) { return s.getX() <= wide() && s.getZ() <= deep() && s.getY() <= high; }
        /** El ancla mas cercana a donde se apunta para algo de ese tamano; el ancla va a la mitad del frente. */
        BlockPos anchor(BlockPos s) {
            int w = s.getX(), a = left - (w / 2 - w + 1), b = right - w / 2;
            return new BlockPos(Math.max(a, Math.min(0, b)), 0, Math.max(near, Math.min(0, far - s.getZ() + 1)));
        }
    }
    /** El hueco mas grande que se encontro la ultima vez, para decirlo cuando nada cabe. */
    static Hueco biggest;

    /** Busca como meterla en el espacio libre de alrededor; null si de ninguna forma cabe. */
    static Lugar fit(PlanSpec spec, Traza.Dibujo base, BlockPos aim, Direction look) {
        biggest = null;
        Direction[] turns = {look, look.getClockWise(), look.getCounterClockWise(), look.getOpposite()};
        Map<Direction, int[][][]> maps = new EnumMap<>(Direction.class);
        for (Direction k : turns) maps.put(k, columns(aim, k));
        // Primero tal cual es: con piso, girada, y al final sobre desniveles
        for (boolean floor : new boolean[]{true, false}) for (Direction k : turns) {
            Hueco h = hole(maps.get(k), base.size().getY(), floor);
            if (h != null && base.fits() && h.fits(base.size())) return new Lugar(spec, base, Traza.spin(h.anchor(base.size()), k).offset(aim), k, true);
        }
        // Si no, con el tamano del hueco; cada altura da un hueco distinto
        Lugar l = resize(spec, base, aim, turns, maps, spec.mini());
        return l != null || !spec.belts() || spec.mini() || mx.linewright.Motor.de(spec) != null ? l : resize(spec, base, aim, turns, maps, true);
    }
    private static Lugar resize(PlanSpec spec, Traza.Dibujo base, BlockPos aim, Direction[] turns, Map<Direction, int[][][]> maps, boolean mini) {
        // Los pasos no dependen del espacio: se calculan una vez y no con cada hueco
        List<mx.linewright.Solver.Node> steps = null;
        for (boolean floor : new boolean[]{true, false}) for (Direction k : new Direction[]{turns[0], turns[1]}) {
            Set<Hueco> seen = new HashSet<>();
            for (int high : new int[]{base.size().getY(), 6, 9, 13, 18, 26, SKY, 4}) {
                Hueco h = hole(maps.get(k), high, floor);
                if (h == null) continue;
                h = new Hueco(h.left, h.right, h.near, h.far, tall(maps.get(k), h), floor);
                if (!seen.add(h)) continue;
                if (biggest == null || (long) h.wide() * h.deep() * h.high > (long) biggest.wide() * biggest.deep() * biggest.high) biggest = h;
                PlanSpec p = new PlanSpec(spec.target(), spec.qty(), spec.name(), spec.minutes(), spec.rpm(), spec.manual(), spec.choices(),
                        new Espacio(h.wide(), h.deep(), h.high), spec.belts(), mini, spec.source(), spec.keep(), spec.style());
                if (steps == null) steps = PlannerScreen.nodes(p);
                Traza.Dibujo d = Traza.draw(steps, p);
                if (d.parts().isEmpty() || !d.fits() || !h.fits(d.size())) continue;
                return new Lugar(p, d, Traza.spin(h.anchor(d.size()), k).offset(aim), k, false);
            }
        }
        return null;
    }

    /** Por columna alrededor de donde se apunta: [0] bloques libres hacia arriba, [1] 1 si tiene piso. */
    private static int[][][] columns(BlockPos aim, Direction k) {
        var level = Minecraft.getInstance().level;
        int n = REACH * 2 + 1;
        int[][][] m = new int[2][n][n];
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            BlockPos p = Traza.spin(new BlockPos(x - REACH, 0, z - REACH), k).offset(aim);
            if (!level.isLoaded(p)) continue;
            int h = 0;
            while (h < SKY && !level.isOutsideBuildHeight(p.getY() + h) && level.getBlockState(p.above(h)).canBeReplaced()) h++;
            m[0][z][x] = h;
            m[1][z][x] = level.getBlockState(p.below()).canBeReplaced() ? 0 : 1;
        }
        return m;
    }
    /** El rectangulo mas grande que incluye donde se apunta y tiene esa altura libre. */
    private static Hueco hole(int[][][] m, int high, boolean floor) {
        int n = m[0].length, c = REACH;
        int[] l = new int[n], r = new int[n];
        for (int z = 0; z < n; z++) {
            if (!free(m, z, c, high, floor)) { l[z] = 1; r[z] = 0; continue; }
            int a = c, b = c;
            while (a > 0 && free(m, z, a - 1, high, floor)) a--;
            while (b < n - 1 && free(m, z, b + 1, high, floor)) b++;
            l[z] = a; r[z] = b;
        }
        if (l[c] > r[c]) return null;
        Hueco best = null;
        int a = 0, b = n - 1;
        for (int up = c; up >= 0 && l[up] <= r[up]; up--) {
            a = Math.max(a, l[up]); b = Math.min(b, r[up]);
            int x = a, y = b;
            for (int dn = c; dn < n && l[dn] <= r[dn]; dn++) {
                x = Math.max(x, l[dn]); y = Math.min(y, r[dn]);
                if (best == null || (y - x + 1) * (dn - up + 1) > best.wide() * best.deep()) best = new Hueco(x - c, y - c, up - c, dn - c, high, floor);
            }
        }
        return best;
    }
    private static boolean free(int[][][] m, int z, int x, int high, boolean floor) { return m[0][z][x] >= high && (!floor || m[1][z][x] == 1); }
    /** Lo que de verdad hay libre hacia arriba en todo el hueco. */
    private static int tall(int[][][] m, Hueco h) {
        int t = SKY;
        for (int z = h.near; z <= h.far; z++) for (int x = h.left; x <= h.right; x++) t = Math.min(t, m[0][z + REACH][x + REACH]);
        return t;
    }
}
