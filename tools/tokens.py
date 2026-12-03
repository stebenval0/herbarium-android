#!/usr/bin/env python3
"""Write Tokens.java from tokens.json (Herbarium's shared colours), and say where the computer's copy differs.

  tools/tokens.py OUT_DIR            writes OUT_DIR/com/herbarium/home/Tokens.java
The computer's copy is looked for at ~/src/herbarium-arch/desktop/home/.local/share/herbarium/tokens.json (or
$HERBARIUM_TOKENS). A difference is reported, never fatal: one side may simply be ahead of the other.
"""
import json, os, re, sys

here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
mine = json.load(open(os.path.join(here, "tokens.json")))


def const(look, key):
    return f"{look.upper()}_{re.sub('[^A-Z0-9]', '_', key.upper())}"


lines = ["package com.herbarium.home;", "",
         "/** Herbarium's shared colours, written by tools/tokens.py from tokens.json. Don't edit: change tokens.json. */",
         "final class Tokens {", "    private Tokens() {}"]
for look in ("day", "night"):
    for key, val in mine[look].items():
        lines.append(f"    static final int {const(look, key)} = 0xff{val.lstrip('#').lower()};")
lines.append("}")
out = os.path.join(sys.argv[1], "com", "herbarium", "home")
os.makedirs(out, exist_ok=True)
with open(os.path.join(out, "Tokens.java"), "w") as f:
    f.write("\n".join(lines) + "\n")

theirs_path = os.environ.get("HERBARIUM_TOKENS") or os.path.expanduser("~/src/herbarium-arch/desktop/home/.local/share/herbarium/tokens.json")
if os.path.exists(theirs_path):
    theirs = json.load(open(theirs_path))
    diff = [f"{look}.{k}: phone {mine[look].get(k)}, computer {theirs.get(look, {}).get(k)}"
            for look in ("day", "night") for k in sorted(set(mine[look]) | set(theirs.get(look, {})))
            if mine[look].get(k) != theirs.get(look, {}).get(k)]
    print("tokens: the phone and the computer differ (" + "; ".join(diff) + ")" if diff else "tokens: the same as the computer's")
