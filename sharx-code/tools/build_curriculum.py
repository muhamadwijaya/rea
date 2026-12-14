#!/usr/bin/env python3
"""Membangun materi bawaan SHARX CODE dari curriculum/*.txt menjadi JSON di assets.

Setiap contoh kode DIJALANKAN dengan compiler/interpreter asli (jika tersedia di mesin)
sehingga output yang tampil di aplikasi adalah hasil eksekusi nyata, bukan tebakan.

Pemakaian:
  python3 tools/build_curriculum.py            # bangun + verifikasi semua bahasa
  python3 tools/build_curriculum.py python go  # hanya bahasa tertentu
  python3 tools/build_curriculum.py --no-run   # bangun tanpa menjalankan kode

Variabel lingkungan opsional untuk lokasi tool: KOTLINC, DART, SCALA_HOME, SWIFT.

Format berkas sumber:
  kunci: nilai               (metadata bahasa, "library: nama | deskripsi | perintah")
  === lesson <id>            (awal pelajaran, diikuti kunci: title, level, summary, exercise,
                              verify: no = jangan dijalankan, stderr: ok = stderr memang bagian materi)
  --- explanation|code|output|html|preview   (blok teks multi-baris)
"""
import atexit
import json
import os
import re
import shutil
import sqlite3
import subprocess
import sys
import tempfile
from datetime import date

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "curriculum")
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "curriculum")
SECTION = re.compile(r"^--- (explanation|code|output|html|preview)$")
ORDER = [
    "html", "css", "javascript", "typescript", "dart", "kotlin", "swift",
    "python", "java", "go", "php", "ruby", "csharp", "rust", "c", "cpp",
    "sql", "bash", "r", "lua", "perl", "scala", "elixir",
]


def parse(path):
    meta = {"libraries": []}
    lessons = []
    current = None
    section = None
    buf = []

    def close_section():
        nonlocal section, buf
        if section and current is not None:
            current[section] = "\n".join(buf).strip("\n")
        section, buf = None, []

    with open(path, encoding="utf-8") as fh:
        for raw in fh.read().split("\n"):
            line = raw.rstrip("\r")
            if line.startswith("=== lesson "):
                close_section()
                current = {"id": line[len("=== lesson "):].strip()}
                lessons.append(current)
                continue
            m = SECTION.match(line)
            if m and current is not None:
                close_section()
                section = m.group(1)
                continue
            if section:
                buf.append(line)
                continue
            if not line.strip() or line.startswith("#"):
                continue
            key, _, value = line.partition(":")
            key, value = key.strip(), value.strip()
            target = current if current is not None else meta
            if key == "library":
                parts = [p.strip() for p in value.split("|")]
                parts += [""] * (3 - len(parts))
                meta["libraries"].append({"name": parts[0], "description": parts[1], "install": parts[2]})
            else:
                target[key] = value
    close_section()
    return meta, lessons


def tool(env, default):
    return os.environ.get(env, default)


def run_cmd(cmd, cwd, timeout=120):
    env = dict(os.environ)
    env.pop("JAVA_TOOL_OPTIONS", None)
    env.pop("_JAVA_OPTIONS", None)
    env["DOTNET_CLI_TELEMETRY_OPTOUT"] = "1"
    env["DOTNET_NOLOGO"] = "1"
    proc = subprocess.run(cmd, cwd=cwd, shell=True, capture_output=True, text=True, timeout=timeout, env=env)
    return proc.returncode, proc.stdout, proc.stderr


def sql_output(code):
    """Jalankan SQL di SQLite; setiap SELECT dicetak sebagai tabel."""
    # Autocommit seperti CLI sqlite3, agar BEGIN/COMMIT/ROLLBACK di materi berjalan apa adanya.
    conn = sqlite3.connect(":memory:", isolation_level=None)
    out = []
    statements = [s.strip() for s in split_sql(code) if s.strip()]
    for stmt in statements:
        cur = conn.execute(stmt)
        if cur.description:
            headers = [d[0] for d in cur.description]
            rows = [["NULL" if v is None else (f"{v:g}" if isinstance(v, float) else str(v)) for v in r] for r in cur.fetchall()]
            widths = [max(len(h), *(len(r[i]) for r in rows)) if rows else len(h) for i, h in enumerate(headers)]
            sep = "+" + "+".join("-" * (w + 2) for w in widths) + "+"
            out.append(sep)
            out.append("| " + " | ".join(h.ljust(w) for h, w in zip(headers, widths)) + " |")
            out.append(sep)
            for r in rows:
                out.append("| " + " | ".join(v.ljust(w) for v, w in zip(r, widths)) + " |")
            out.append(sep)
            out.append(f"({len(rows)} baris)")
            out.append("")
    conn.close()
    return "\n".join(out).rstrip("\n")


def split_sql(code):
    """Pisahkan pernyataan SQL pada ';' di luar tanda kutip (komentar -- diabaikan)."""
    parts, buf, quote = [], [], None
    text = "\n".join(l for l in code.split("\n") if not l.strip().startswith("--"))
    for c in text:
        if quote:
            if c == quote:
                quote = None
        elif c in "'\"":
            quote = c
        elif c == ";":
            parts.append("".join(buf))
            buf = []
            continue
        buf.append(c)
    parts.append("".join(buf))
    return parts


def execute(lang, code, workdir):
    """Kembalikan (output, None, stderr) jika sukses, atau (None, alasan, "") jika gagal/tool tidak tersedia."""
    def write(name):
        path = os.path.join(workdir, name)
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(code + "\n")
        return path

    kotlinc = tool("KOTLINC", "kotlinc")
    dart = tool("DART", "dart")
    scala_home = tool("SCALA_HOME", "")
    swift = tool("SWIFT", "swift")
    cmds = {
        "python": ("main.py", "python3 main.py"),
        "javascript": ("main.js", "node main.js"),
        "typescript": ("main.ts", "node --experimental-transform-types --no-warnings main.ts"),
        "java": ("Main.java", "java Main.java"),
        "kotlin": ("main.kt", f"{kotlinc} main.kt -include-runtime -d main.jar && java -jar main.jar"),
        "go": ("main.go", "go run main.go"),
        "c": ("main.c", "gcc -std=c17 -O1 main.c -o main -lm && ./main"),
        "cpp": ("main.cpp", "g++ -std=c++20 -O1 main.cpp -o main && ./main"),
        "rust": ("main.rs", "rustc --edition 2024 main.rs -o main && ./main"),
        "php": ("main.php", "php main.php"),
        "ruby": ("main.rb", "ruby main.rb"),
        "perl": ("main.pl", "perl main.pl"),
        "bash": ("main.sh", "bash main.sh"),
        "lua": ("main.lua", "lua5.4 main.lua"),
        "r": ("main.R", "Rscript --vanilla main.R"),
        "elixir": ("main.exs", "elixir main.exs"),
        "dart": ("main.dart", f"{dart} run main.dart"),
        "swift": ("main.swift", f"{swift} main.swift"),
        "scala": ("main.scala", f"mkdir -p out && {os.path.join(scala_home, 'bin', 'scalac') if scala_home else 'scalac'} -d out main.scala && "
                                f"{os.path.join(scala_home, 'bin', 'scala') if scala_home else 'scala'} -classpath out main"),
    }
    if lang == "sql":
        try:
            return sql_output(code), None, ""
        except sqlite3.Error as exc:
            return None, f"SQLite: {exc}", ""
    if lang == "csharp":
        proj = os.path.join(os.path.dirname(workdir), "csproj")
        if not os.path.isdir(proj):
            os.makedirs(proj)
            rc, _, err = run_cmd("dotnet new console --force -o .", proj, 300)
            if rc != 0:
                return None, "dotnet tidak tersedia", ""
        with open(os.path.join(proj, "Program.cs"), "w", encoding="utf-8") as fh:
            fh.write(code + "\n")
        rc, out, err = run_cmd("dotnet run", proj, 300)
        return (out, None, err) if rc == 0 else (None, err or out, "")
    if lang not in cmds:
        return None, "tidak didukung", ""
    name, cmd = cmds[lang]
    binary = cmd.split()[0]
    if shutil.which(binary) is None and not os.path.exists(binary):
        return None, f"{binary} tidak ditemukan", ""
    write(name)
    rc, out, err = run_cmd(cmd, workdir, 300)
    if rc != 0:
        return None, (err or out).strip()[-1500:], ""
    return out, None, err


def clean(text):
    lines = [l.rstrip() for l in text.replace("\r\n", "\n").split("\n")]
    return "\n".join(lines).strip("\n")


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    no_run = "--no-run" in sys.argv
    os.makedirs(OUT, exist_ok=True)
    files = sorted(f[:-4] for f in os.listdir(SRC) if f.endswith(".txt"))
    unknown = [f for f in files if f not in ORDER]
    if unknown:
        sys.exit(f"Bahasa belum ada di ORDER: {unknown}")
    languages = []
    failures = []
    warnings = []
    stats = {"verified": 0, "manual": 0, "visual": 0}
    for lang_id in [l for l in ORDER if l in files]:
        meta, lessons = parse(os.path.join(SRC, lang_id + ".txt"))
        assert meta.get("id") == lang_id, f"{lang_id}: id tidak cocok"
        selected = not args or lang_id in args
        out_lessons = []
        seen = set()
        for lesson in lessons:
            lid = lesson["id"]
            assert lid not in seen, f"{lang_id}/{lid}: id ganda"
            seen.add(lid)
            for key in ("title", "level", "explanation", "code"):
                assert lesson.get(key), f"{lang_id}/{lid}: '{key}' kosong"
            output = clean(lesson.get("output", ""))
            console = meta["runner"] == "CONSOLE" or (meta["runner"] == "JAVASCRIPT" and lesson.get("verify") != "no")
            if console and selected and not no_run and lesson.get("verify") != "no":
                with tempfile.TemporaryDirectory(dir=WORK) as tmp:
                    result, error, stderr = execute(lang_id, lesson["code"], tmp)
                if stderr.strip() and lesson.get("stderr") != "ok":
                    warnings.append(f"{lang_id}/{lid}: {stderr.strip()[:600]}")
                if result is None:
                    if not output:
                        failures.append(f"{lang_id}/{lid}: gagal dijalankan: {error}")
                    else:
                        print(f"  ! {lang_id}/{lid}: tidak diverifikasi ({error.splitlines()[0] if error else ''})")
                        stats["manual"] += 1
                else:
                    result = clean(result)
                    if output and output != result:
                        failures.append(f"{lang_id}/{lid}: output berbeda\n--- ditulis ---\n{output}\n--- hasil ---\n{result}")
                    output = result
                    stats["verified"] += 1
            elif meta["runner"] == "CONSOLE" and not output:
                previous = load_previous(lang_id, lid)
                if previous is None:
                    failures.append(f"{lang_id}/{lid}: output kosong dan tidak diverifikasi")
                output = previous or ""
            elif meta["runner"] != "CONSOLE":
                stats["visual"] += 1
            out_lessons.append({
                "id": lid,
                "title": lesson["title"],
                "level": lesson["level"],
                "summary": lesson.get("summary", ""),
                "explanation": lesson["explanation"],
                "code": lesson["code"],
                "output": output,
                "html": lesson.get("html", ""),
                "preview": lesson.get("preview", ""),
                "exercise": lesson.get("exercise", ""),
            })
        with open(os.path.join(OUT, lang_id + ".json"), "w", encoding="utf-8") as fh:
            json.dump({"language": lang_id, "lessons": out_lessons}, fh, ensure_ascii=False, indent=1)
        languages.append({
            "id": lang_id,
            "name": meta["name"],
            "group": meta["group"],
            "tag": meta["tag"],
            "icon": meta["icon"],
            "color": meta["color"],
            "version": meta["version"],
            "runner": meta["runner"],
            "ext": meta["ext"],
            "description": meta["description"],
            "libraries": meta["libraries"],
            "lessonCount": len(out_lessons),
        })
        print(f"{lang_id:11s} {len(out_lessons):3d} materi")
    index = {"version": 1, "generated": date.today().isoformat(), "languages": languages}
    with open(os.path.join(OUT, "index.json"), "w", encoding="utf-8") as fh:
        json.dump(index, fh, ensure_ascii=False, indent=1)
    total = sum(l["lessonCount"] for l in languages)
    print(f"\nTotal: {len(languages)} bahasa, {total} materi. "
          f"Terverifikasi (dijalankan): {stats['verified']}, visual: {stats['visual']}, manual: {stats['manual']}")
    if warnings:
        print("\nPERINGATAN (stderr saat kode berhasil dijalankan):")
        for w in warnings:
            print(" -", w)
    if failures:
        print("\nGAGAL:")
        for f in failures:
            print(" -", f)
        sys.exit(1)


def load_previous(lang_id, lesson_id):
    path = os.path.join(OUT, lang_id + ".json")
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8") as fh:
        for lesson in json.load(fh)["lessons"]:
            if lesson["id"] == lesson_id and lesson.get("output"):
                return lesson["output"]
    return None


WORK = tempfile.mkdtemp(prefix="sharx-curriculum-")
atexit.register(shutil.rmtree, WORK, ignore_errors=True)

if __name__ == "__main__":
    try:
        main()
    finally:
        shutil.rmtree(WORK, ignore_errors=True)
