package com.fernandogodinho.teclado.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** The colours of one theme in one light mode, from the farthest surface to the text. */
@Immutable
class Tones(
    val dark: Boolean,
    val base: Color, val surface: Color, val raised: Color, val line: Color, val text: Color, val muted: Color,
    val accent: Color, val onAccent: Color, val second: Color, val deep: Color, val swirl: Color,
) {
    val danger: Color get() = if (dark) Color(0xFFFF7A75) else Color(0xFFB3261E)
    val ok: Color get() = if (dark) Color(0xFF7BD69A) else Color(0xFF1B6B3A)
}

/**
 * The themes of FG Launcher, so that the TV and the phone look alike, plus a neutral one and one
 * of high contrast. Each has a light and a dark version, checked by ThemeContrastTest.
 */
enum class FgTheme(val label: String, val note: String, val night: Tones, val day: Tones) {
    CAFE(
        "Café", "Torra escura com crema",
        Tones(true, Color(0xFF1C0F08), Color(0xFF291A11), Color(0xFF3B291F), Color(0xFF534136), Color(0xFFF9EEE4), Color(0xFFC1AFA1), Color(0xFFE4AB6B), Color(0xFF211203), Color(0xFFE18B6A), Color(0xFF0D0401), Color(0xFF6A4729)),
        Tones(false, Color(0xFFF4E7DD), Color(0xFFFBF4EF), Color(0xFFEAD9CD), Color(0xFFCFBDB0), Color(0xFF2A1B12), Color(0xFF634F44), Color(0xFF885716), Color(0xFFFEF9F4), Color(0xFFA25232), Color(0xFFE7D3C6), Color(0xFFE4C4A3)),
    ),
    IPE(
        "Ipê", "Amarelo de agosto no cerrado",
        Tones(true, Color(0xFF15130A), Color(0xFF211E15), Color(0xFF312E23), Color(0xFF49453A), Color(0xFFF1F1E5), Color(0xFFB5B3A7), Color(0xFFF1CF44), Color(0xFF1C1500), Color(0xFF7CB57D), Color(0xFF080602), Color(0xFF604E00)),
        Tones(false, Color(0xFFEBEAE1), Color(0xFFF7F6F1), Color(0xFFDFDDD1), Color(0xFFC4C1B5), Color(0xFF221F16), Color(0xFF585448), Color(0xFF815C00), Color(0xFFFCFAF4), Color(0xFF447B46), Color(0xFFDAD8CB), Color(0xFFDCCB8A)),
    ),
    JALAPAO(
        "Jalapão", "Dunas alaranjadas no fim da tarde",
        Tones(true, Color(0xFF1F0D07), Color(0xFF2D1811), Color(0xFF40261F), Color(0xFF593E35), Color(0xFFFBEDE5), Color(0xFFC5ADA1), Color(0xFFFC984C), Color(0xFF270F00), Color(0xFF58B4C4), Color(0xFF100301), Color(0xFF783D1E)),
        Tones(false, Color(0xFFF9E5DC), Color(0xFFFDF3EF), Color(0xFFF0D6CB), Color(0xFFD6BAAF), Color(0xFF2E1912), Color(0xFF694C43), Color(0xFF974C00), Color(0xFFFFF9F5), Color(0xFF087988), Color(0xFFEED0C4), Color(0xFFF5BD97)),
    ),
    PITANGA(
        "Pitanga", "Vermelho maduro sobre folha",
        Tones(true, Color(0xFF1E0D0E), Color(0xFF2B1819), Color(0xFF3D2727), Color(0xFF563E3E), Color(0xFFFCECE8), Color(0xFFC6ACA8), Color(0xFFFA6865), Color(0xFF290B0A), Color(0xFF83B478), Color(0xFF0F0304), Color(0xFF813235)),
        Tones(false, Color(0xFFF7E5E2), Color(0xFFFDF3F2), Color(0xFFEED6D4), Color(0xFFD3BAB8), Color(0xFF2C191A), Color(0xFF664C4D), Color(0xFFA83636), Color(0xFFFFF8F8), Color(0xFF4B7A40), Color(0xFFEBD0CE), Color(0xFFFDB5B0)),
    ),
    CAJU(
        "Caju", "Coral com castanha",
        Tones(true, Color(0xFF1A100E), Color(0xFF271B19), Color(0xFF382A27), Color(0xFF50413E), Color(0xFFFBEDE6), Color(0xFFBFAFA9), Color(0xFFFF8E61), Color(0xFF280D03), Color(0xFFBEA333), Color(0xFF0C0504), Color(0xFF7A3B2A)),
        Tones(false, Color(0xFFF2E7E3), Color(0xFFFAF4F2), Color(0xFFE7D9D5), Color(0xFFCDBDB9), Color(0xFF281C1A), Color(0xFF60504D), Color(0xFFA3400F), Color(0xFFFFF9F6), Color(0xFF806A00), Color(0xFFE4D3CF), Color(0xFFFAB9A1)),
    ),
    FLAMBOYANT(
        "Flamboyant", "Rosa quente de rua florida",
        Tones(true, Color(0xFF1C0E13), Color(0xFF29181E), Color(0xFF3B272E), Color(0xFF533E45), Color(0xFFFCEBED), Color(0xFFC4ACB0), Color(0xFFFA769C), Color(0xFF280B13), Color(0xFFDF8F48), Color(0xFF0D0407), Color(0xFF7B344D)),
        Tones(false, Color(0xFFF6E4E8), Color(0xFFFCF3F5), Color(0xFFECD6DB), Color(0xFFD1BAC0), Color(0xFF2A1A20), Color(0xFF634D54), Color(0xFFA43459), Color(0xFFFFF8F9), Color(0xFF9F5700), Color(0xFFE9D0D6), Color(0xFFFBB4C4)),
    ),
    ACAI(
        "Açaí", "Roxo profundo com guaraná",
        Tones(true, Color(0xFF1A0C1E), Color(0xFF27172B), Color(0xFF38263D), Color(0xFF503D56), Color(0xFFF8ECF5), Color(0xFFBEACBD), Color(0xFFD993E4), Color(0xFF200E23), Color(0xFFEF806F), Color(0xFF0C030F), Color(0xFF64406C)),
        Tones(false, Color(0xFFF3E4F3), Color(0xFFFAF3FA), Color(0xFFE8D5E9), Color(0xFFCCBACF), Color(0xFF28182D), Color(0xFF604B66), Color(0xFF84478E), Color(0xFFFDF8FD), Color(0xFFAE4538), Color(0xFFE5CFE7), Color(0xFFE2BBE8)),
    ),
    JACARANDA(
        "Jacarandá", "Lilás de copa aberta",
        Tones(true, Color(0xFF13101F), Color(0xFF1E1B2C), Color(0xFF2E2B3F), Color(0xFF454257), Color(0xFFF3EDFA), Color(0xFFB6AEC4), Color(0xFFB9A3FF), Color(0xFF171128), Color(0xFF56B6BB), Color(0xFF070510), Color(0xFF524778)),
        Tones(false, Color(0xFFEBE6F7), Color(0xFFF7F4FD), Color(0xFFDED9ED), Color(0xFFC2BDD4), Color(0xFF1F1C2E), Color(0xFF545067), Color(0xFF6853A2), Color(0xFFFAF9FF), Color(0xFF017B80), Color(0xFFDAD3EB), Color(0xFFCCC2F5)),
    ),
    AZULEJO(
        "Azulejo", "Cobalto sobre louça",
        Tones(true, Color(0xFF0A1223), Color(0xFF141E31), Color(0xFF222E44), Color(0xFF38455C), Color(0xFFEDEFFD), Color(0xFFABB2C8), Color(0xFF69A9FF), Color(0xFF06162C), Color(0xFFC79E41), Color(0xFF020613), Color(0xFF305081)),
        Tones(false, Color(0xFFE3E9FC), Color(0xFFF2F6FE), Color(0xFFD3DCF4), Color(0xFFB6C1D9), Color(0xFF151F32), Color(0xFF46546D), Color(0xFF2562B0), Color(0xFFF7FAFF), Color(0xFF896600), Color(0xFFCCD7F3), Color(0xFFA9CDFF)),
    ),
    NORONHA(
        "Noronha", "Mar raso, areia clara",
        Tones(true, Color(0xFF00161E), Color(0xFF03222B), Color(0xFF11333D), Color(0xFF294A56), Color(0xFFE5F2FB), Color(0xFF9FB7C4), Color(0xFF4ED3E1), Color(0xFF001B1E), Color(0xFFBFA157), Color(0xFF00080F), Color(0xFF0D5A67)),
        Tones(false, Color(0xFFD9EDF8), Color(0xFFEEF8FC), Color(0xFFC6E1EE), Color(0xFFA9C6D3), Color(0xFF04232D), Color(0xFF375A66), Color(0xFF00717A), Color(0xFFF4FCFD), Color(0xFF846817), Color(0xFFBDDDEC), Color(0xFF99D7DE)),
    ),
    GAROA(
        "Garoa", "Cinza-azulado de manhã fria",
        Tones(true, Color(0xFF0D1418), Color(0xFF181F25), Color(0xFF262F36), Color(0xFF3D464D), Color(0xFFEAF1FA), Color(0xFFACB4BC), Color(0xFF99C5DF), Color(0xFF0C181E), Color(0xFFCA9971), Color(0xFF03070B), Color(0xFF3C5362)),
        Tones(false, Color(0xFFE4EAF0), Color(0xFFF3F6F9), Color(0xFFD5DDE5), Color(0xFFB9C2CA), Color(0xFF192026), Color(0xFF4B555D), Color(0xFF42697F), Color(0xFFF5FBFF), Color(0xFF8E603A), Color(0xFFD0D9E1), Color(0xFFB7CFDD)),
    ),
    IGARAPE(
        "Igarapé", "Verde-água em sombra de mata",
        Tones(true, Color(0xFF011715), Color(0xFF082321), Color(0xFF163431), Color(0xFF2E4B49), Color(0xFFE3F4F5), Color(0xFF9CB9BA), Color(0xFF60D9C1), Color(0xFF001C16), Color(0xFFA9AB54), Color(0xFF000908), Color(0xFF105C53)),
        Tones(false, Color(0xFFD9EFEE), Color(0xFFEDF8F8), Color(0xFFC8E3E2), Color(0xFFABC8C6), Color(0xFF092422), Color(0xFF3B5B58), Color(0xFF007463), Color(0xFFF5FCFA), Color(0xFF707110), Color(0xFFC0DFDE), Color(0xFF9ED9CA)),
    ),
    MATA(
        "Mata Atlântica", "Folha molhada e luz filtrada",
        Tones(true, Color(0xFF09160C), Color(0xFF132217), Color(0xFF213325), Color(0xFF384A3C), Color(0xFFE5F4EE), Color(0xFFA2B9AD), Color(0xFF72D48A), Color(0xFF031C09), Color(0xFFBCA341), Color(0xFF010903), Color(0xFF265D36)),
        Tones(false, Color(0xFFDEEEE5), Color(0xFFF0F8F3), Color(0xFFCFE2D6), Color(0xFFB3C7B9), Color(0xFF142418), Color(0xFF465A4A), Color(0xFF0D7737), Color(0xFFF6FCF7), Color(0xFF806A00), Color(0xFFC8DED0), Color(0xFFA7D9B0)),
    ),
    MATE(
        "Chimarrão", "Erva fresca na cuia",
        Tones(true, Color(0xFF111409), Color(0xFF1C2013), Color(0xFF2B3021), Color(0xFF424738), Color(0xFFEBF3E7), Color(0xFFADB6A6), Color(0xFFB9D56D), Color(0xFF131901), Color(0xFFD29570), Color(0xFF050702), Color(0xFF48571D)),
        Tones(false, Color(0xFFE6ECE0), Color(0xFFF4F7F1), Color(0xFFD8DFD1), Color(0xFFBDC4B4), Color(0xFF1D2114), Color(0xFF515746), Color(0xFF586D00), Color(0xFFF9FBF5), Color(0xFF955C38), Color(0xFFD3DBCA), Color(0xFFC2D39D)),
    ),
    GRAFITE(
        "Grafite", "Preto e branco, sem distração",
        Tones(true, Color(0xFF050505), Color(0xFF0E0E0E), Color(0xFF1D1D1D), Color(0xFF333333), Color(0xFFF0F0F0), Color(0xFFB2B2B2), Color(0xFFE9E8E3), Color(0xFF161615), Color(0xFFA3A4A7), Color(0xFF010101), Color(0xFF3B3E3D)),
        Tones(false, Color(0xFFE9E9E9), Color(0xFFF6F6F6), Color(0xFFDCDCDC), Color(0xFFC1C1C1), Color(0xFF1F1F1F), Color(0xFF545454), Color(0xFF656360), Color(0xFFFCFAF4), Color(0xFF6B6C6E), Color(0xFFD7D7D7), Color(0xFFCBCAC8)),
    ),
    CLASSICO(
        "Clássico", "Cinza neutro com azul",
        Tones(true, Color(0xFF131314), Color(0xFF1E1E20), Color(0xFF2F2F32), Color(0xFF454549), Color(0xFFF2F2F0), Color(0xFFB0B0AD), Color(0xFF8FA8FF), Color(0xFF0C1330), Color(0xFF7BD0B0), Color(0xFF070708), Color(0xFF3A4680)),
        Tones(false, Color(0xFFECECEA), Color(0xFFFDFDFC), Color(0xFFDCDCD8), Color(0xFFC4C4BF), Color(0xFF1B1B19), Color(0xFF55554F), Color(0xFF3450D8), Color(0xFFFFFFFF), Color(0xFF0C7A5A), Color(0xFFD6D6D2), Color(0xFFB9C5FB)),
    ),
    CONTRASTE(
        "Alto contraste", "Para enxergar melhor",
        Tones(true, Color(0xFF000000), Color(0xFF141414), Color(0xFF262626), Color(0xFF8C8C8C), Color(0xFFFFFFFF), Color(0xFFE6E6E6), Color(0xFFFFD60A), Color(0xFF000000), Color(0xFF6FE7FF), Color(0xFF000000), Color(0xFF5C4D00)),
        Tones(false, Color(0xFFFFFFFF), Color(0xFFFFFFFF), Color(0xFFE4E4E4), Color(0xFF5C5C5C), Color(0xFF000000), Color(0xFF2E2E2E), Color(0xFF0033A0), Color(0xFFFFFFFF), Color(0xFF7A0060), Color(0xFFE0E0E0), Color(0xFFA9C0FF)),
    ),
    ;

    fun tones(dark: Boolean): Tones = if (dark) night else day

    companion object {
        /** Reads a saved choice. Themes of older versions become the closest new one. */
        fun of(name: String?): FgTheme = entries.firstOrNull { it.name == name } ?: when (name) {
            "CLASSIC" -> CLASSICO
            "GRAPHITE" -> GRAFITE
            "MIDNIGHT" -> NORONHA
            "SAGE" -> MATA
            "SAND" -> CAFE
            "LAVENDER" -> JACARANDA
            "HIGH_CONTRAST" -> CONTRASTE
            else -> CAFE
        }
    }
}

internal fun mix(a: Color, b: Color, t: Float): Color = lerp(a, b, t)
