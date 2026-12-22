"""Gera ui/theme/Ic.kt a partir dos SVGs do Phosphor Icons (MIT), a mesma família do FG Launcher.

Uso: npm pack @phosphor-icons/core && tar xzf *.tgz && python3 tools/gerar_icones.py package/assets
"""
import pathlib, re, sys

# nome no código : nome no Phosphor : peso
NAMES = """
sparkle sparkleFill:sparkle:fill x tv:television lock gauge smiley trash clipboard check:check:bold translate mic:microphone micFill:microphone:fill bookmark:bookmark-simple
undo:arrow-counter-clockwise swap:arrows-left-right expand:arrows-out-simple original:text-align-left cpu info heart copy download:cloud-arrow-down clock stop:stop:fill checkCircle:check-circle:fill
right:caret-right left:caret-left down:caret-down up:caret-up backspace backspaceFill:backspace:fill warning warningCircle:warning-circle eyeOff:eye-slash eye shield:shield-check timer headset article ruler ball:soccer-ball
gear:gear-six speak:megaphone-simple question chats:chats-circle checks:list-checks pin:push-pin pinFill:push-pin:fill hand:hand-pointing oneHand:hand-swipe-right palette book:book-open-text lightbulb hide:caret-line-down keyboard
hourglass:hourglass-medium height:arrows-vertical person:person-arms-spread leaf coffee flag symbols:asterisk objects:lamp envelope:envelope-simple compose:note-pencil car:car-profile broom calculator briefcase bolt:lightning at plus
synonyms:books search:magnifying-glass:bold send:paper-plane-right:fill sendLine:paper-plane-right reply:arrow-bend-up-left bullets:list-bullets back:arrow-left return:arrow-elbow-down-left:bold next:arrow-right:bold
shift:arrow-fat-up shiftOn:arrow-fat-up:fill shiftLock:arrow-fat-line-up:fill incognito:detective incognitoOn:detective:fill dots:dots-three grid:squares-four pencil:pencil-simple-line shorter:arrows-in-line-vertical longer:arrows-out-line-vertical
kind:hand-heart wink:smiley-wink quotes link:arrow-square-out vibrate speaker:speaker-high sun moon phone:device-mobile wifi:wifi-high play:play:fill globe:globe-hemisphere-west textSize:text-aa github:github-logo youtube:youtube-logo waveform refresh:arrows-clockwise
""".split()

src = pathlib.Path(sys.argv[1])
out = pathlib.Path(__file__).parent.parent / "app/src/main/java/com/fernandogodinho/teclado/ui/theme/Ic.kt"
lines = []
for item in NAMES:
    parts = item.split(":")
    key = parts[0]
    name = parts[1] if len(parts) > 1 else key
    weight = parts[2] if len(parts) > 2 else "regular"
    svg = (src / weight / (name + ("" if weight == "regular" else "-" + weight) + ".svg")).read_text()
    d = "".join(re.findall(r'\sd="([^"]+)"', svg))
    safe = f"`{key}`" if key in ("return",) else key
    lines.append(f'    val {safe} by icon("{d}")')
out.write_text('''// Arquivo gerado por tools/gerar_icones.py. Desenhos: Phosphor Icons, licença MIT.
package com.fernandogodinho.teclado.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun icon(d: String): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 256f, viewportHeight = 256f)
        .addPath(addPathNodes(d), fill = SolidColor(Color.Black)).build()
}

/** Every icon of the keyboard and of the app. */
object Ic {
''' + "\n".join(lines) + "\n}\n", encoding="utf-8")
print(len(NAMES), "ícones")
