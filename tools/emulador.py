"""O que o teste no emulador faz (.github/workflows/emulador.yml).

Uso: emulador.py modelos | usar [digitar ditado microfone velocidade download]
O ramo escolhe as partes: emulador/ditado+digitar roda só essas duas; emulador/2.0 roda tudo.
"modelos" baixa os arquivos do catálogo para m/. "usar" instala a versão de ensaio, digita, dita uma gravação,
revisa e roda o teste de velocidade. As telas vão para telas/ e o resumo para telas/log.txt.
"""
import hashlib, html, json, pathlib, re, subprocess, sys, time

P = "com.fernandogodinho.teclado.ensaio"
APP = f"{P}/com.fernandogodinho.teclado.ui.MainActivity"
IME = f"{P}/com.fernandogodinho.teclado.ime.TecladoIme"
D = f"/data/data/{P}/files"
OUT = pathlib.Path("telas"); OUT.mkdir(exist_ok=True)
M = pathlib.Path("m"); M.mkdir(exist_ok=True)
errors = 0


def catalog():
    """Os mesmos arquivos, versões e somas de models/ModelCatalog.kt."""
    t = open("app/src/main/java/com/fernandogodinho/teclado/models/ModelCatalog.kt", encoding="utf-8").read()
    const = dict(re.findall(r'const val (\w+) = "([^"]+)"', t))
    for i in ("parakeet-v3-q8", "gemma-4-e2b-qat"):
        b = t[t.index(f'id = "{i}"'):][:1900]
        def v(k):
            m = re.search(k + r' = (?:"([^"]+)"|(\w+))', b)
            return m[1] or const.get(m[2], m[2])
        yield i, v("repo"), v("revision"), v("fileName"), int(v("sizeBytes").replace("_", "").rstrip("L")), v("sha256")
    m = re.search(r'gemmaCompanion\("(gemma-4-e2b-qat-rascunho)", (\w+), (\w+), "([^"]+)", ([\d_]+)L, "(\w+)"\)', t)
    yield m[1], const[m[2]], const[m[3]], m[4], int(m[5].replace("_", "")), m[6]


def models():
    for i, repo, rev, name, size, sha in catalog():
        f = M / f"{i}.{name.rsplit('.', 1)[1]}"
        subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", f, f"https://huggingface.co/{repo}/resolve/{rev}/{name}"], check=True)
        h = hashlib.sha256()
        with open(f, "rb") as r:
            while b := r.read(1 << 22): h.update(b)
        assert h.hexdigest() == sha and f.stat().st_size == size, f"arquivo diferente do catálogo: {i}"
        print("conferido", f)


# ---- o celular -------------------------------------------------------------------------------------------------

def adb(*a, raw=False, timeout=120):
    try:
        r = subprocess.run(["adb", *map(str, a)], stdin=subprocess.DEVNULL, capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return b"" if raw else "(demorou)"
    return r.stdout if raw else (r.stdout + r.stderr).decode("utf-8", "replace").strip()


def sh(c, **k): return adb("shell", c, **k)


def say(*a):
    s = " ".join(map(str, a)); print(s, flush=True)
    with open(OUT / "log.txt", "a", encoding="utf-8") as f: f.write(s + "\n")


def screen(name, wait=1.0):
    time.sleep(wait); (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", raw=True))


def nodes():
    """Tudo o que os serviços de acessibilidade enxergam, inclusive na janela do teclado."""
    for _ in range(3):
        sh("rm -f /sdcard/u.xml; uiautomator dump --windows /sdcard/u.xml", timeout=40)
        x = adb("exec-out", "cat", "/sdcard/u.xml", raw=True).decode("utf-8", "replace")
        if "<node" in x: break
        time.sleep(1)
    out = []
    for m in re.finditer(r"<node ([^>]*)", x):
        a = {k: html.unescape(v) for k, v in re.findall(r'([\w-]+)="([^"]*)"', m[1])}
        b = list(map(int, re.findall(r"-?\d+", a.get("bounds", "0 0 0 0"))))
        out.append((a, ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)))
    return out


def find(name):
    ns = nodes()
    for test in (lambda t: t == name, lambda t: name in t):
        for a, c in ns:
            if test(a.get("content-desc", "")) or test(a.get("text", "")): return c


def press(name, wait=0.6):
    at = find(name)
    if at: tap(*at); time.sleep(wait)
    else: say(f"ERRADO não achei «{name}» na tela"); fail()
    return at is not None


def fail():
    global errors; errors += 1


def tap(x, y): sh(f"input tap {x} {y}")


def field():
    return next((a["text"] for a, _ in nodes() if a.get("class") == "android.widget.EditText"), "(sem campo)")


def keys():
    """Onde está cada tecla: a versão de ensaio conta no registro (KeyGrid.tellTests)."""
    lines = re.findall(r"TECLAS\s*: (.*)", sh("logcat -d -s TECLAS:W"))
    return {k.rsplit("=", 1)[0]: tuple(map(int, k.rsplit("=", 1)[1].split(","))) for k in lines[-1].split()} if lines else {}


def key(name, wait=0.0):
    k = keys().get(name)
    if k: tap(*k); time.sleep(wait)
    else: say(f"ERRADO não achei a tecla «{name}»"); fail()


def typing(text):
    k = keys()
    miss = [c for c in text if c != " " and c not in k]
    if miss: say(f"ERRADO teclas que faltam: {miss}; há {list(k)[:40]}"); fail(); return
    # Vários toques num comando só: chegam rápido, como quem digita de verdade.
    pts = [k["espaço" if c == " " else c] for c in text]
    for i in range(0, len(pts), 12): sh("; ".join(f"input tap {x} {y}" for x, y in pts[i:i + 12]))


def check(what, expected, got=None):
    got = field() if got is None else got
    ok = got == expected or re.fullmatch(expected, got, re.S) is not None
    say(f"CERTO  {what}: {got}" if ok else f"ERRADO {what}: «{got}» (esperado: {expected})")
    if not ok: fail()
    return ok


def open_app(route=None, fresh=False):
    if fresh:
        # Parar o aplicativo à força faz o Android voltar ao teclado dele, e isso leva um instante.
        sh(f"am force-stop {P}"); time.sleep(3)
        for _ in range(6):
            sh(f"ime enable {IME}; ime set {IME}"); time.sleep(1.5)
            if P in sh("settings get secure default_input_method"): break
    r = sh(f"am start -W -n {APP}" + (f" --es route {route}" if route else ""))
    return re.search(r"TotalTime: (\d+)", r)


def keyboard_shown(): return "mInputShown=true" in sh("dumpsys input_method | grep mInputShown")


def open_keyboard():
    ns = nodes()
    at = next((c for a, c in ns if a.get("class") == "android.widget.EditText"), None)
    if not at: say("ERRADO a tela inicial não mostra o campo de teste"); fail(); return False
    tap(*at)
    for _ in range(25):
        time.sleep(0.6)
        if keyboard_shown() and "q" in keys(): time.sleep(1.2); return True
    say("ERRADO o teclado não abriu"); fail(); return False


def frames(what):
    g = sh(f"dumpsys gfxinfo {P}"); f = lambda k: (re.search(k + r": ([^\n]+)", g) or ["", "?"])[1]
    say(f"quadros, {what}: total {f('Total frames rendered')}, atrasados {f('Janky frames')}, metade em {f('50th percentile')}, 90% em {f('90th percentile')}")
    sh(f"dumpsys gfxinfo {P} reset")


def wait_dictation(minimum, limit=420):
    t0 = time.time(); last = ""
    while time.time() - t0 < limit:
        last = field()
        if len(last) >= minimum and not last.startswith("Toque aqui"): break
        time.sleep(0.5)
    return last, time.time() - t0


def setup():
    adb("root"); time.sleep(3); adb("wait-for-device")
    # O sistema do emulador se engasga ao ligar e cobre a tela com avisos que não são do teclado.
    sh("settings put global hide_error_dialogs 1; settings put secure immersive_mode_confirmations confirmed")
    sh("pm disable-user --user 0 com.google.android.apps.nexuslauncher; pm disable-user --user 0 com.google.android.googlequicksearchbox")
    time.sleep(20); sh("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS; input keyevent 82")
    say(adb("install", "-r", "-g", "app/build/outputs/apk/ensaio/app-ensaio.apk", timeout=300).splitlines()[-1])
    sh(f"cmd locale set-app-locales {P} --user 0 --locales pt-BR")
    open_app(); screen("00-boas-vindas", 3)
    sh(f"mkdir -p {D}/models")
    for i, _, _, name, size, sha in catalog():
        f = f"{i}.{name.rsplit('.', 1)[1]}"
        adb("push", M / f, f"{D}/models/{f}", timeout=600)
        sh(f"touch -d @1790000000 {D}/models/{f}; printf '%s %s 1790000000000' {sha} {size} > {D}/models/{f}.verified")
    adb("push", "app/src/main/assets/benchmark/alienista.wav", f"{D}/ditado.wav")
    sh(f"echo 2 > {D}/nucleos"); u = sh(f"stat -c %u {D}"); sh(f"chown -R {u}:{u} {D}; restorecon -R {D}"); say(sh(f"ls -la {D}/models"))


def type_test():
    m = open_app(fresh=True); say("abriu em", m[1] if m else "?", "ms"); screen("01-inicio", 3)
    if not open_keyboard(): screen("02-sem-teclado"); say(sh("dumpsys input_method | grep -E 'mCurMethodId|mInputShown'")); return False
    screen("02-teclado", 0); before = keys(); say("teclas:", len(before)); sh(f"dumpsys gfxinfo {P} reset")
    typing("nao posso ir amanha. "); check("o teclado não se mexeu", str(before["a"]), str(keys()["a"])); check("correção automática", r"Não posso ir amanhã\. ?"); screen("03-digitou", 0)
    typing("voce"); screen("04-sugestoes", 0.6)
    for _ in range(4): key("backspace")
    check("apagar", r"Não posso ir amanhã\. ?")
    typing("teste rapido " * 5); check("digitação rápida", r"Não posso ir amanhã\. ?Teste( rápido teste){4} rápido ?")
    frames("digitando")
    typing(" "); k = keys(); (x0, y0), (x1, y1) = k["e"], k["u"]
    sh(f"input swipe {x0} {y0} {x1} {y1} 260"); time.sleep(1); screen("05-deslize", 0); check("deslize", r".* [Ee]\w*u ?")
    key("?123", 0.6); screen("06-simbolos", 0); typing("1"); key("ABC", 0.6); check("símbolo", r".*1", field())
    key("emoji", 1.2); screen("07-emojis", 0.8); frames("emojis")
    sh("input keyevent 4"); time.sleep(1)
    screen("08-voltou", 0)
    return True


def light_screen(on):
    """O emulador desenha a tela no processador, e a onda da voz animada rouba a vez da IA. Num celular quem desenha é a GPU."""
    sh("wm size 540x1200; wm density 210; settings put global animator_duration_scale 0" if on else "wm size reset; wm density reset; settings put global animator_duration_scale 1"); time.sleep(3)


def timings(): return re.findall(r"TEMPOS\s*: (.*)", sh("logcat -d -s TEMPOS:W"))


def dictation_test():
    light_screen(True)
    open_app("dictation", fresh=True); time.sleep(2)
    # Escolher um estilo prepara a revisão em segundo plano, como acontece depois do download.
    press("Norma-padrão", 1)
    for _ in range(80):
        if any("instructions" in t for t in timings()): break
        time.sleep(3)
    say("preparo:", timings())
    open_app(fresh=True); time.sleep(3)
    if not open_keyboard(): return
    enter = keys()["enter"]; mic = find("Ditar")
    if not mic: say("ERRADO não achei o botão Ditar"); fail(); return
    tap(*mic); screen("10-ouvindo", 1.2); screen("11-ao-vivo", 3); screen("12-ao-vivo", 4); time.sleep(6); say("rascunhos na primeira fala:", timings())
    t0 = time.time(); tap(enter[0], enter[1]); screen("13-revisando", 0.1)
    text, _ = wait_dictation(40); say(f"ditado no campo {time.time() - t0:.1f} s depois de Concluir (inclui a leitura da tela): {text}")
    say("tempos:", timings()); check("ditado", r".{40,}", text); screen("14-inserido", 0.3)
    key_ok = press("Ver como falei") if find("Ver como falei") else None
    if key_ok: say("como falou:", field()); screen("15-como-falei", 0); press("Usar o revisado")

    # Ferramenta de IA sobre o texto do campo.
    if not find("Ferramentas de IA"): press("Dispensar")
    if press("Ferramentas de IA", 1): screen("16-ferramentas", 0)
    if press("Mais curto", 1.5): screen("17-escrevendo", 0)
    for _ in range(140):
        if find("Substituir"): break
        time.sleep(1)
    screen("18-resultado", 0)
    if press("Substituir", 1): short = field(); say("mais curto:", short); check("ferramenta trocou o texto", r".{15,}", short); screen("19-trocado", 0)

    # Agora com os modelos já na memória, como no dia a dia: as palavras têm de aparecer durante a fala.
    n0 = len(timings()); tap(*(find("Ditar") or mic))
    for i in range(1, 6): screen(f"20-ao-vivo-{i}", 2.4)
    now = timings()[n0:]; live = [t for t in now if "of voice" in t]; say("rascunhos durante a fala:", now)
    check("rascunhos ao vivo", "sim", "sim" if len(live) >= 3 else f"só {len(live)}")

    # Fechar o teclado no meio da fala não pode perder o que foi dito.
    sh("input keyevent 4"); time.sleep(25)
    if open_keyboard():
        screen("20-guardado", 0.5); n = len(field())
        if press("Inserir ditado", 1.5): check("ditado guardado", rf".{{{n + 20},}}", field())
    # Cancelar não escreve nada.
    before = field(); mic = find("Ditar")
    if mic: tap(*mic); time.sleep(4); press("Cancelar", 1); check("cancelar", re.escape(before))
    sh("cmd uimode night yes"); time.sleep(3); open_keyboard(); screen("21-escuro", 1)
    sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(4); open_keyboard(); screen("22-deitado", 1)
    sh("settings put system user_rotation 0; cmd uimode night no"); light_screen(False)


def real_microphone_test():
    """Sem a gravação, o microfone do emulador (mudo): abre, escuta e avisa que não ouviu nada."""
    sh(f"rm {D}/ditado.wav"); open_app(fresh=True); time.sleep(3)
    if not open_keyboard(): return
    if press("Ditar", 3):
        screen("25-microfone", 0); check("microfone aberto", r"Ouvindo.*", next((a["text"] for a, _ in nodes() if a.get("text", "").startswith("Ouvindo")), "(nada)"))
        press("Concluir", 2); screen("26-nada-ouvido", 0); check("silêncio não escreve nada", r"(Toque aqui.*)?", field())


def speed_test():
    open_app("benchmark"); screen("30-teste", 3)
    press("Iniciar teste"); screen("31-testando", 12)
    for _ in range(80):
        if "No such" not in sh(f"ls {D}/benchmark.json"): break
        time.sleep(5)
    screen("32-resultado", 2); say(sh(f"cat {D}/benchmark.json"))
    for r in ("models", "keyboard", "dictation", "about", "support"): open_app(r); screen(f"4-{r}", 2)


def download_test():
    """O caminho de quem instala pela primeira vez: apaga tudo e baixa os modelos recomendados pelo aplicativo."""
    sh(f"am force-stop {P}; rm -rf {D}/models/*"); time.sleep(2); open_app("models"); screen("50-sem-modelos", 3)
    n = next((a["text"] for a, _ in nodes() if re.match(r"Baixar [\d,]+ GB", a.get("text", ""))), None)
    if not n: say("ERRADO não achei o botão de baixar os recomendados"); fail(); return
    t0 = time.time(); press(n, 6); screen("51-baixando", 0); want = 3
    while time.time() - t0 < 1200:
        done = sh(f"ls {D}/models | grep -c verified")
        if done == str(want): break
        time.sleep(5)
    screen("52-baixados", 1); say(f"baixou em {time.time() - t0:.0f} s:", sh(f"ls -la {D}/models"))
    check("modelos baixados e conferidos", str(want), sh(f"ls {D}/models | grep -c verified"))
    say("registro:", sh("logcat -d -s ModelDownload:W ModelRepository:W WM-WorkerWrapper:W")[-2500:])


def main():
    setup()
    parts = {"digitar": type_test, "ditado": dictation_test, "microfone": real_microphone_test, "velocidade": speed_test, "download": download_test}
    only = [parts[a] for a in " ".join(sys.argv[2:]).replace("+", " ").split() if a in parts]
    for part in only or parts.values():
        try: part()
        except Exception as e: say(f"ERRADO {part.__name__} parou: {e!r}"); fail(); screen(f"erro-{part.__name__}", 0)
    say("bordas:", sh("logcat -d -s BORDAS:W | tail -12"))
    say("registro:", sh("logcat -d -s DictationSession:W EngineManager:W TextPolisher:W teclado:I TecladoNative:I AndroidRuntime:E | grep -v 'load: \\|llama_kv'")[-3000:])
    say(sh(f"dumpsys meminfo {P} | grep -E 'TOTAL PSS|Native Heap'"))
    alive = sh(f"pidof {P}"); say("vivo" if alive else "ERRADO o processo morreu")
    crash = sh("logcat -b crash -d")[-6000:]; say("quedas:", crash or "nenhuma")
    say("não respondeu:", sh(f"ls /data/anr") or "nunca")
    say(f"{errors} erro(s)"); sys.exit(1 if errors or P in crash else 0)


{"modelos": models, "usar": main}[sys.argv[1]]()
