"""Imprime capturas de tela no registro da execução, em base64: o ambiente de desenvolvimento não alcança os anexos.

Uso: capturas_no_registro.py PASTA [qualidade] [largura máxima]. Leitura: tools/ler_capturas.py REGISTRO PASTA
"""
import base64, io, pathlib, sys
from PIL import Image

folder = pathlib.Path(sys.argv[1])
quality = int(sys.argv[2]) if len(sys.argv) > 2 else 80
width = int(sys.argv[3]) if len(sys.argv) > 3 else 820
for f in sorted(folder.glob("*.png")):
    im = Image.open(f).convert("RGB")
    im.thumbnail((width, width * 3))
    b = io.BytesIO()
    im.save(b, "WEBP", quality=quality)
    s = base64.b64encode(b.getvalue()).decode()
    print("@@INICIO " + f.stem)
    for i in range(0, len(s), 8000):
        print("@@" + s[i:i + 8000])
    print("@@FIM")
