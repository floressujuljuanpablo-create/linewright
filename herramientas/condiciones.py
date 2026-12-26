"""Marca en origenes.json lo que solo vale con cierto mod. Uso: condiciones.py final.json solo_create.json salida.json
Un renglon "@modid|..." solo se usa si ese mod esta instalado; "@mod:objeto|..." solo si ese objeto existe."""
import json, sys
f, b = (json.load(open(p)) for p in sys.argv[1:3])
FD = "farmersdelight"
n = {}
def tag(k, s, m): n[m] = n.get(m, 0) + 1; return f"@{m}|{s}"
for k, l in f.items():
    base, out = b.get(k, []), []
    vanilla = k.replace("fluid:", "").split(":")[0] in ("minecraft", "create")
    for s in l:
        p = s.split("|")
        if p[0] == "unico": s = tag(k, s, "kubejs:bloque_unico")
        elif p[0] in ("knifemob", "knifeblock"): s = tag(k, s, FD)
        elif vanilla and p[0] != "note" and s not in base:
            ns = p[1].split(":")[0] if len(p) > 1 and ":" in p[1] else ""
            if p[0] == "mine" and ns in ("minecraft", "create"):   # mismo bloque, pero otros mods lo ponen en mas lugares
                s = next(x for x in base if x.startswith("|".join(p[:3]) + "|"))
            elif p[0] == "struct": s = tag(k, s, FD)
            elif ns in ("", "minecraft", "create"): print("fuera", k, s); continue
        if s not in out: out.append(s)
    f[k] = out
for k in "chromatic_compound refined_radiance refined_radiance_casing shadow_steel shadow_steel_casing".split(): f.setdefault("create:" + k, ["note|apagado"])
f = {k: v for k, v in f.items() if v}
json.dump(f, open(sys.argv[3], "w"), separators=(",", ":"), ensure_ascii=False, sort_keys=True)
print(n)
