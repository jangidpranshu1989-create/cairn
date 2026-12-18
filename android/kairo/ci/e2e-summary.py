"""Summarises the end-to-end proof: for each case the reply text, live steps, distinct sources, files and checks."""
import json, os, re, sys

out = sys.argv[1]
print("## Kairo end-to-end proof (emulator, real Kairo Cloud model, web search through the Cairn browser)\n")
timing = open(os.path.join(out, "timing.txt")).read() if os.path.exists(os.path.join(out, "timing.txt")) else ""
for name in ["lang_english", "lang_hinglish", "brief", "research", "file"]:
    p = os.path.join(out, name + ".json")
    if not os.path.exists(p):
        print(f"### {name}\nNO REPLY (see {name}-timeout.png)\n"); continue
    msgs = json.load(open(p))["m"]
    ask = [m for m in msgs if m["r"] == "user"][-1]
    rep = msgs[-1]
    steps = rep.get("st", [])
    kinds = {}
    for s in steps: kinds[s["k"]] = kinds.get(s["k"], 0) + 1
    urls = {s["u"] for s in rep.get("s", [])}
    cites = sorted({int(n) for n in re.findall(r"\[(\d+)\]", rep["t"])})
    print(f"### {name}")
    print(f"- asked: {ask['t']}")
    print(f"- reply role: {rep['r']}, kind: {rep.get('k')}, offers: {rep.get('of', [])}")
    print(f"- {next((l for l in timing.splitlines() if l.startswith(name + ':')), '')}")
    print(f"- live steps: {len(steps)} {kinds}")
    print(f"- distinct sources: {len(urls)}; citation numbers used: {cites}")
    for f in rep.get("f", []): print(f"- file: {f['n']} {f['sz']} bytes {f['m']}")
    last = rep["t"].strip().splitlines()[-1] if rep["t"].strip() else ""
    print(f"- last line ends with '?': {last.rstrip().endswith('?')}")
    print("\n```\n" + rep["t"][:1800] + ("\n…" if len(rep["t"]) > 1800 else "") + "\n```\n")
for f in ["settings-after-tap.json", "made-file-header.txt"]:
    q = os.path.join(out, f)
    if os.path.exists(q): print(f"- {f}: `{open(q, errors='replace').read().strip()[:200]}`")
