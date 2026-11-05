# Orchestrator extraction, 2026-11-05. Run from this folder: python3 -I extract-license-claims.py
# Reads the raw captures in ./raw and prints, for each, the statements about licence / public domain /
# CC0 / ODC / privacy that the page itself makes (visible text, scripts and styles removed).
# It does NOT decide whether the manifest is right; the comparison is done by a human or in README.md.
import html, json, re, os
KEYS = re.compile(r"(CC0|CC ?BY|Creative Commons|public domain|ODC|Open Data Commons|licen[cs]e|copyright|privacy|publicity)", re.I)
def text_of(path):
    raw = open(path, encoding="utf-8", errors="replace").read()
    if path.endswith(".json"):
        d = json.loads(raw)
        return json.dumps({k: d.get(k) for k in ("title", "version", "published_date", "modified_date", "license", "size", "doi", "files")}, indent=1)[:3000]
    raw = re.sub(r"<script.*?</script>|<style.*?</style>", " ", raw, flags=re.S)
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", raw)))
for f in sorted(os.listdir("raw")):
    t = text_of(os.path.join("raw", f))
    print(f"\n#### {f}  (visible text chars: {len(t)})")
    if f.endswith(".json"):
        print(t); continue
    seen, shown = set(), 0
    for m in KEYS.finditer(t):
        a = max(0, m.start() - 110); s = t[a:m.start() + 220]
        k = s[:60]
        if k in seen: continue
        seen.add(k); shown += 1
        print("  -", s)
        if shown >= 5: break
    if shown == 0: print("  (no licence-related keyword found in visible text)")
