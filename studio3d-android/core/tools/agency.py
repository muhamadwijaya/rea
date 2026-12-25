"""Menyarikan katalog The Agency (MIT) menjadi data/agency.json. Pakai: agency.py <folder repo> <commit>"""
import json, pathlib, re, sys
root, commit = pathlib.Path(sys.argv[1]), sys.argv[2]
divisions = json.loads((root / "divisions.json").read_text())
divisions = divisions.get("divisions", divisions)
out = []
def strip(t):
    t = re.sub(r"```.*?(```|\Z)", "", t, flags=re.S)
    t = re.sub(r"[\U0001F000-\U0001FFFF\u2600-\u27BF\uFE0F\u200D]", "", t)
    return re.sub(r"\n{2,}", "\n", t).strip()
def cut(t, n):
    return t if len(t) <= n else t[:n].rsplit("\n", 1)[0]
for d, info in divisions.items():
    if not isinstance(info, dict): continue
    for f in sorted((root / d).rglob("*.md")):
        t = f.read_text(encoding="utf-8")
        m = re.match(r"---\n(.*?)\n---\n(.*)", t, re.S)
        if not m: continue
        meta = dict(re.findall(r"^(\w+):\s*(.*)$", m[1], re.M))
        if "name" not in meta or "description" not in meta: continue
        parts = {}
        for s in re.split(r"^## ", m[2], flags=re.M)[1:]:
            h, _, b = s.partition("\n")
            parts[strip(h).lower()] = strip(b)
        pick = lambda *k: next((b for h, b in parts.items() if any(x in h for x in k) and b), "")
        body = "\n".join(filter(None, [cut(pick("mission", "core capab", "identity", "role"), 800), cut(pick("critical", "rule", "specialized skill", "decision"), 800)]))
        q = lambda s: s.strip().strip('"').strip("'")
        out.append({"id": f.stem, "name": q(meta["name"]), "division": info.get("label", d), "about": q(meta["description"])[:260], "guide": body})
print(json.dumps({"source": "https://github.com/msitarzewski/agency-agents", "commit": commit, "license": "MIT, Copyright (c) 2025 AgentLand Contributors", "agents": out}, ensure_ascii=False, indent=0))
