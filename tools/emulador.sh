#!/bin/bash
# O que o teste no emulador faz (.github/workflows/emulador.yml). Uso: emulador.sh modelos | usar
P=com.fernandogodinho.teclado.ensaio; HF=https://huggingface.co; mkdir -p telas m; L=telas/log.txt

if [ "$1" = modelos ]; then
  # Os mesmos arquivos, versões e somas do catálogo (models/ModelCatalog.kt).
  python3 - <<'PY' > m/lista.txt
import re
t = open("app/src/main/java/com/fernandogodinho/teclado/models/ModelCatalog.kt", encoding="utf-8").read()
c = dict(re.findall(r'const val (\w+) = "([^"]+)"', t))
for i in ("parakeet-v3-q8", "gemma-4-e2b-qat"):
    b = t[t.index(f'id = "{i}"'):][:1900]
    g = lambda k: re.search(k + r' = (?:"([^"]+)"|(\w+))', b)
    v = lambda k: (lambda m: m[1] or c.get(m[2], m[2]))(g(k))
    print(i, v("repo"), v("revision"), v("fileName"), v("sizeBytes").replace("_", "").rstrip("L"), v("sha256"))
m = re.search(r'gemmaCompanion\("(gemma-4-e2b-qat-rascunho)", (\w+), (\w+), "([^"]+)", ([\d_]+)L, "(\w+)"\)', t)
print(m[1], c[m[2]], c[m[3]], m[4], m[5].replace("_", ""), m[6])
PY
  while read -r id repo rev file size sha; do
    curl -fsSL --retry 3 -o "m/$id.${file##*.}" "$HF/$repo/resolve/$rev/$file" && echo "$sha  m/$id.${file##*.}" | sha256sum -c
  done < m/lista.txt
  exit
fi

tela() { sleep "${2:-1}"; adb exec-out screencap -p > "telas/$1.png"; echo "tela $1"; }
diz() { echo "$*" | tee -a $L; }
teclas() { adb logcat -d -s TECLAS:W | grep -o 'TECLAS.*' | tail -1; }
tecla() { teclas | tr ' ' '\n' | grep -m1 -F -- "$1=" | sed 's/.*=//' | tr ',' ' '; }
toca() { adb shell input tap $1 $2; }
digita() { local k=$(teclas); for c in $(echo "$1" | sed 's/ /_/g' | grep -o .); do [ "$c" = _ ] && c=espaço; toca $(echo "$k" | tr ' ' '\n' | grep -m1 -F -- "$c=" | sed 's/.*=//' | tr ',' ' '); done; }
campo() { adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb exec-out cat /sdcard/u.xml | python3 -c "import sys,re,html; print(next((html.unescape(m[1]) for m in re.finditer(r'text=\"([^\"]*)\"[^>]*class=\"android.widget.EditText\"', sys.stdin.read())), '(sem campo)'))"; }
confere() { local t="$(campo)"; [[ "$t" == $2 ]] && diz "CERTO  $1: $t" || diz "ERRADO $1: «$t» (esperado: $2)"; }

adb root; sleep 2; adb wait-for-device; adb shell settings put secure immersive_mode_confirmations confirmed; adb shell input keyevent 82
adb install -r -g app/build/outputs/apk/ensaio/app-ensaio.apk | tail -1
D=/data/data/$P/files; adb shell am start -W -n $P/com.fernandogodinho.teclado.ui.MainActivity > /dev/null; sleep 3
tela 00-boas-vindas 1
adb shell mkdir -p $D/models
while read -r id repo rev file size sha; do
  a=$id.${file##*.}; adb push "m/$a" $D/models/$a > /dev/null; adb shell "touch -d @1790000000 $D/models/$a; printf '%s %s 1790000000000' $sha $size > $D/models/$a.verified"
done < m/lista.txt
adb push app/src/main/assets/benchmark/alienista.wav $D/ditado.wav > /dev/null
U=$(adb shell stat -c %u $D | tr -d '\r'); adb shell "chown -R $U:$U $D; restorecon -R $D"; adb shell ls -la $D $D/models | tee -a $L
adb shell am force-stop $P; I=$P/com.fernandogodinho.teclado.ime.TecladoIme; adb shell ime enable $I; adb shell ime set $I
adb logcat -c; adb shell am start -W -n $P/com.fernandogodinho.teclado.ui.MainActivity | grep -E "TotalTime" | tee -a $L
tela 01-inicio 3
toca 540 620; tela 02-teclado 3; diz "$(teclas | cut -c1-400)"

# Digitação: acentos, correção no espaço e na pontuação, desfazer, maiúscula automática.
digita "nao posso ir amanha. "; tela 03-digitou 1; confere "correção automática" "Não posso ir amanhã. *"
digita "voce"; tela 04-sugestoes 1
toca $(tecla backspace); toca $(tecla backspace); toca $(tecla backspace); toca $(tecla backspace); confere "apagar" "Não posso ir amanhã. *"
for i in 1 2 3 4 5 6; do digita "teste rapido "; done; sleep 1; confere "sequência" "Não posso ir amanhã. *este rápido teste rápido teste rápido teste rápido teste rápido teste rápido *"
X=$(tecla q | cut -d' ' -f1); Y=$(tecla a | cut -d' ' -f2); set -- $(tecla o); OX=$1; OY=$2; set -- $(tecla l); adb shell input swipe $OX $OY $1 $2 160; sleep 1; tela 05-deslize 1; diz "deslize: $(campo | tail -c 40)"
toca $(tecla '?123'); tela 06-simbolos 1; toca $(tecla ABC)
toca $(tecla emoji); tela 07-emojis 3
B=$(adb shell dumpsys gfxinfo $P | grep -E "Janky|90th|50th|Total frames"); diz "quadros: $(echo $B)"

# Um campo limpo para o ditado.
adb shell am force-stop $P; adb shell am start -W -n $P/com.fernandogodinho.teclado.ui.MainActivity > /dev/null; sleep 3; adb logcat -c
toca 540 620; sleep 4; set -- $(tecla p); PX=$1; PY=$2; set -- $(tecla enter); EX=$1; EY=$2; H=$(( ($(tecla a | cut -d' ' -f2) - PY) ))
MX=$((PX - 40)); MY=$((PY - H / 2 - 63))
toca $MX $MY; tela 10-ouvindo 2; tela 11-ao-vivo 4; tela 12-ao-vivo 5; sleep 6
toca $((EX - 20)) $((EY)); S=$(date +%s%N); tela 13-revisando 0
for i in $(seq 1 60); do t="$(campo)"; [ ${#t} -gt 40 ] && [[ "$t" != Toque* ]] && break; sleep 1; done
diz "ditado pronto em $(( ($(date +%s%N) - S) / 1000000 )) ms (com a leitura da tela): $t"; tela 14-inserido 1
adb logcat -d -s DictationSession:W EngineManager:W teclado:I | tail -20 | tee -a $L

# Fechar o teclado no meio da fala não pode perder o que foi dito.
toca $MX $MY; sleep 9; adb shell input keyevent 4; sleep 12; toca 540 620; tela 15-guardado 3

# Ferramenta de IA sobre o texto do campo.
adb shell am start -W -n $P/com.fernandogodinho.teclado.ui.MainActivity --es route benchmark > /dev/null; tela 20-teste 3
adb shell uiautomator dump /sdcard/u.xml > /dev/null; B=$(adb exec-out cat /sdcard/u.xml | grep -oE 'text="Iniciar teste"[^>]*' | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr '[],' '   '); set -- $B; toca $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
tela 21-testando 12
for i in $(seq 1 60); do sleep 5; adb shell ls $D/benchmark.json > /dev/null 2>&1 && break; done; tela 22-resultado 2
adb exec-out cat $D/benchmark.json | tee -a $L; echo >> $L
for r in models keyboard dictation about; do adb shell am start -W -n $P/com.fernandogodinho.teclado.ui.MainActivity --es route $r > /dev/null; tela 3-$r 2; done
adb shell dumpsys meminfo $P | grep -E "TOTAL|Native Heap" | head -4 | tee -a $L
adb shell pidof $P > /dev/null && diz "VIVO" || diz "FECHOU"
adb logcat -d | grep -E "FATAL|AndroidRuntime|libc    : |DEBUG   :|tombstone" | head -60 | tee -a $L
true
