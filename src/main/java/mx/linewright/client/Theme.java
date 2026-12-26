package mx.linewright.client;

/** Colores propios del mod: papel de dibujo crema, grafito y cobre. */
public final class Theme {
    private Theme() {}
    public static final int PAPER = 0xFFF5F0E3, PAPER_LOW = 0xFFECE5D3, PANEL = 0xFFE0D9C9, FIELD = 0xFFFAF7EF, HOVER = 0xFFF0E2D0, PICKED = 0xFFF3D3BC;
    public static final int COPPER = 0xFFB9592F, COPPER_LIGHT = 0xFFD98A5B, COPPER_DARK = 0xFF8C3F1E, GRAPHITE = 0xFF33393B, EDGE = 0xFFB3A994, RULE = 0x66857A66;
    public static final int NODE = 0xFFFDFBF5, NODE_BASE = 0xFFEAF2E6, NODE_DONE = 0xFFCDE5CF, NODE_EDGE = 0xFF5F6462, NODE_EDGE_BASE = 0xFF5C9070;
    public static final int TEXT = 0xFF2B2F30, MUTED = 0xFF756D5F, ACCENT = 0xFFA4451D, INFO = 0xFF2D6883, OK = 0xFF2C7A50, WARN = 0xFFB3480F, SPARE = 0xFF75489E, BAD = 0xFFC0301F, ON_COPPER = 0xFFFFF6EA;
    /** Un color por material, para seguir su linea con la vista. */
    public static final int[] LINKS = {0xFF2F7391, 0xFFC4622F, 0xFF4E8C4A, 0xFF8A58AB, 0xFFB98412, 0xFF23898A, 0xFFB63A5E, 0xFF6A7076};
}
