"""Recupera as capturas impressas por capturas_no_registro.py. Uso: ler_capturas.py REGISTRO PASTA"""
import base64, pathlib, re, sys

out = pathlib.Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)
name, data = None, []
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    m = re.search(r"@@(.*)$", line.rstrip("\n"))
    if not m:
        continue
    t = m[1]
    if t.startswith("INICIO "):
        name, data = t[7:].strip(), []
    elif t == "FIM" and name:
        (out / (name + ".webp")).write_bytes(base64.b64decode("".join(data)))
        name = None
    elif name:
        data.append(t.strip())
print(len(list(out.glob("*.webp"))), "capturas em", out)
