"""Monta as imagens do site e do README com as capturas dos testes de tela.

Uso: imagens_do_site.py PASTA_DAS_CAPTURAS (app/build/screenshots ou o que tools/ler_capturas.py recuperou)
"""
import pathlib, sys
from PIL import Image, ImageDraw, ImageFilter

src = pathlib.Path(sys.argv[1])
docs = pathlib.Path(__file__).parent.parent / "docs/assets"


def keyboard(name):
    """Só o teclado, sem a faixa transparente de cima, onde aparecem as letras ampliadas."""
    f = next(p for p in (src / f"{name}.png", src / f"{name}.webp") if p.exists())
    im = Image.open(f).convert("RGB")
    return im.crop((0, round(44 * im.width / 411.43) + 1, im.width, im.height))


def rounded(size, r):
    m = Image.new("L", (size[0] * 3, size[1] * 3), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, m.width - 1, m.height - 1), r * 3, fill=255)
    return m.resize(size, Image.LANCZOS)


def compose(names, out, size, back, width, places):
    c = Image.new("RGB", size, back)
    for name, at in zip(names, places):
        t = keyboard(name)
        t = t.resize((width, round(t.height * width / t.width)), Image.LANCZOS)
        mask = rounded(t.size, round(width * 0.055))
        shadow = Image.new("L", size, 0)
        shadow.paste(mask, (at[0], at[1] + round(width * 0.03)))
        shadow = shadow.filter(ImageFilter.GaussianBlur(width * 0.05)).point(lambda v: v // 2)
        c = Image.composite(Image.new("RGB", size, (6, 3, 1)), c, shadow)
        c.paste(t, at, mask)
    c.save(docs / out, "WEBP", quality=88)


compose(["writing_tools"], "telas/ferramentas.webp", (1200, 840), "#e4c4a3", 820, [(190, 150)])
compose(["dictation_code"], "telas/codigo.webp", (1200, 840), "#6a4729", 820, [(190, 150)])
compose(["dictation_live_dark", "keyboard_dark", "writing_tools"], "capa.webp", (1680, 560), "#4a2f1b", 500, [(45, 105), (590, 105), (1135, 105)])
