package com.fernandogodinho.teclado.engine

import com.fernandogodinho.teclado.core.PolishStyle

/**
 * Turns what is said into what is written, before the language model sees it: numbers, money,
 * times and dates as digits, spoken punctuation, and corrections made while speaking ("na quinta,
 * não, na sexta"). Exact rules, so the result does not depend on the mood of a small model, and
 * instant. Portuguese only; anything ambiguous is left as it was said.
 */
object SpokenForms {

    fun write(text: String, style: PolishStyle): String {
        var t = text.trim()
        if (t.isEmpty()) return t
        t = numbers(t, style)
        t = corrections(t)
        t = commands(t)
        return t
    }

    // ---------------------------------------------------------------------------------------
    // Numbers
    // ---------------------------------------------------------------------------------------

    private val units = mapOf(
        "zero" to 0L, "um" to 1L, "uma" to 1L, "dois" to 2L, "duas" to 2L, "tres" to 3L, "quatro" to 4L, "cinco" to 5L, "seis" to 6L, "sete" to 7L,
        "oito" to 8L, "nove" to 9L,
    )
    private val teens = mapOf(
        "dez" to 10L, "onze" to 11L, "doze" to 12L, "treze" to 13L, "quatorze" to 14L, "catorze" to 14L, "quinze" to 15L, "dezesseis" to 16L,
        "dezessete" to 17L, "dezoito" to 18L, "dezenove" to 19L,
    )
    private val tens = mapOf(
        "vinte" to 20L, "trinta" to 30L, "quarenta" to 40L, "cinquenta" to 50L, "sessenta" to 60L, "setenta" to 70L, "oitenta" to 80L, "noventa" to 90L,
    )
    private val hundreds = mapOf(
        "cem" to 100L, "cento" to 100L, "duzentos" to 200L, "duzentas" to 200L, "trezentos" to 300L, "trezentas" to 300L, "quatrocentos" to 400L,
        "quatrocentas" to 400L, "quinhentos" to 500L, "quinhentas" to 500L, "seiscentos" to 600L, "seiscentas" to 600L, "setecentos" to 700L,
        "setecentas" to 700L, "oitocentos" to 800L, "oitocentas" to 800L, "novecentos" to 900L, "novecentas" to 900L,
    )
    private val scales = mapOf("mil" to 1_000L, "milhao" to 1_000_000L, "milhoes" to 1_000_000L, "bilhao" to 1_000_000_000L, "bilhoes" to 1_000_000_000L)
    private val months = setOf(
        "janeiro", "fevereiro", "marco", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
    )
    private val periods = setOf("manha", "tarde", "noite", "madrugada")

    private class Token(val raw: String, val gap: String) {
        val key = Quick.fold(raw)
        /** Digits already written by the recogniser ("1.250", "15"). */
        val digits: Long? = if (raw.isNotEmpty() && raw.all { it.isDigit() || it == '.' } && raw.any { it.isDigit() } && !raw.startsWith("0") &&
            Regex("\\d+|\\d{1,3}(\\.\\d{3})+").matches(raw)
        ) raw.replace(".", "").toLongOrNull() else null
        /** True when nothing but spaces separates this word from the previous one. */
        val joined = gap.isNotEmpty() && gap.isBlank() && '\n' !in gap
    }

    private class Value(val value: Long, val count: Int, val half: Boolean = false, val single: Boolean = false)

    private fun isUnit(t: Token) = units.containsKey(t.key)

    /** Reads a cardinal number starting at [i]: "dois mil trezentos e cinco". */
    private fun cardinal(t: List<Token>, i: Int): Value? {
        t.getOrNull(i)?.digits?.let { d ->
            val scale = t.getOrNull(i + 1)?.takeIf { it.joined }?.let { scales[it.key] } ?: return Value(d, 1)
            return Value(d * scale, 2)
        }
        var total = 0L
        var group = 0L
        var last = Long.MAX_VALUE // the next part of a group must be smaller than the previous one
        var j = i
        var end = i
        var parts = 0
        while (j < t.size) {
            if (j > i && !t[j].joined) break
            var k = j
            if (t[k].key == "e" && j > i) {
                k++
                if (k >= t.size || !t[k].joined) break
            }
            val key = t[k].key
            val part = units[key] ?: teens[key] ?: tens[key] ?: hundreds[key]
            val scale = scales[key]
            if (part != null) {
                val size = when { part >= 100 -> 100L; part >= 20 -> 10L; else -> 1L }
                if (size >= last) break
                // "vinte cinco" is not a number in Portuguese; "mil duzentos" and "cento e vinte" are.
                if (parts > 0 && k == j && group > 0) break
                if (part == 0L && parts > 0) break
                group += part
                last = if (part in 10..19) 1L else size
            } else if (scale != null) {
                if (scale == 1_000L && group == 0L && parts > 0 && total == 0L) break
                if (total != 0L && scale >= smallestScale(total)) break
                total += (if (group == 0L) 1L else group) * scale
                group = 0L
                last = Long.MAX_VALUE
            } else {
                break
            }
            parts++
            j = k + 1
            end = j
        }
        if (end == i) return null
        // "dois milhões e meio"
        val tail = t.getOrNull(end - 1)?.key
        val half = tail != null && scales[tail]?.let { it >= 1_000_000L } == true && group == 0L &&
            t.getOrNull(end)?.let { it.joined && it.key == "e" } == true && t.getOrNull(end + 1)?.let { it.joined && it.key == "meio" } == true
        return Value(total + group, end - i + if (half) 2 else 0, half, single = parts == 1 && (isUnit(t[i])))
    }

    private fun smallestScale(v: Long): Long = when {
        v % 1_000_000_000L == 0L -> 1_000_000_000L
        v % 1_000_000L == 0L -> 1_000_000L
        else -> 1_000L
    }

    private fun group(v: Long): String = if (v < 10_000 && v < 1_000) v.toString() else v.toString().reversed().chunked(3).joinToString(".").reversed()

    /** 2 500 000 → "2,5 milhões"; null when the short form would not be exact. */
    private fun big(v: Long, half: Boolean): String? {
        for ((scale, one, many) in listOf(Triple(1_000_000_000L, "bilhão", "bilhões"), Triple(1_000_000L, "milhão", "milhões"))) {
            if (v < scale) continue
            val tenths = v / (scale / 10) + if (half) 5 else 0
            if (v % (scale / 10) != 0L) return null
            val whole = tenths / 10
            return whole.toString() + (if (tenths % 10 != 0L) ",${tenths % 10}" else "") + " " + if (whole < 2) one else many
        }
        return null
    }

    private fun plain(n: Value): String = big(n.value, n.half) ?: when {
        n.value >= 10_000 && n.value % 1_000 == 0L -> "${group(n.value / 1_000)} mil"
        else -> group(n.value)
    }

    private fun numbers(text: String, style: PolishStyle): String {
        val matches = Regex("[\\p{L}]+(?:-[\\p{L}]+)*|\\d+(?:[.,:]\\d+)*").findAll(text).toList()
        if (matches.isEmpty()) return text
        val t = matches.mapIndexed { i, m -> Token(m.value, if (i == 0) "" else text.substring(matches[i - 1].range.last + 1, m.range.first)) }
        val out = StringBuilder(text.substring(0, matches[0].range.first))
        var i = 0
        fun next(k: Int, vararg keys: String) = t.getOrNull(k)?.let { it.joined && it.key in keys } == true
        while (i < t.size) {
            if (i > 0) out.append(t[i].gap)
            val r = digitRun(t, i) ?: special(t, i, style, ::next) ?: number(t, i, style, ::next)
            if (r == null) {
                out.append(t[i].raw)
                i++
            } else {
                out.append(r.first)
                i += r.second
            }
        }
        return out.append(text.substring(matches.last().range.last + 1)).toString()
    }

    /** Phone numbers, codes, CPF: four or more digits said one by one ("meia" is six). */
    private fun digitRun(t: List<Token>, i: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var j = i
        while (j < t.size && (j == i || t[j].joined || t[j].gap.trim() in setOf(",", "-"))) {
            val d = if (t[j].key == "meia") 6L else units[t[j].key] ?: t[j].digits?.takeIf { it < 10 } ?: break
            sb.append(d)
            j++
        }
        return if (sb.length >= 5) sb.toString() to (j - i) else null
    }

    /** Hours after "às", "das", "até as"…; noon and midnight. */
    private fun special(t: List<Token>, i: Int, style: PolishStyle, next: (Int, Array<out String>) -> Boolean): Pair<String, Int>? {
        fun nx(k: Int, vararg keys: String) = next(k, keys)
        val raw = t[i].raw
        val key = t[i].key
        if ((key == "meio-dia" || key == "meia-noite") && nx(i + 1, "e") && nx(i + 2, "meia")) return (if (key == "meio-dia") "12h30" else "0h30") to 3
        val certain = raw.equals("às", true)
        if (!(certain || key in setOf("as", "das", "ate", "umas", "pelas", "la"))) return null
        var j = i + 1
        val lead = StringBuilder(raw)
        while (t.getOrNull(j)?.let { it.joined && it.key in setOf("as", "pelas", "umas") } == true) {
            lead.append(' ').append(t[j].raw)
            j++
        }
        if (t.getOrNull(j)?.joined != true) return null
        val hour = cardinal(t, j)?.takeIf { !it.half } ?: return null
        // cardinal() reads "sete e quinze" as separate parts only when they cannot be one number.
        var h = hour.value
        var k = j + hour.count
        var minutes = 0L
        var explicit = false
        if (nx(k, "horas", "hora")) { k++; explicit = true }
        if (nx(k, "e") && t.getOrNull(k + 1)?.joined == true) {
            if (t[k + 1].key == "meia") {
                minutes = 30; k += 2; explicit = true
            } else {
                val m = cardinal(t, k + 1)
                if (m != null && m.value in 1..59) {
                    minutes = m.value; k += 1 + m.count; explicit = true
                    if (nx(k, "minutos")) k++
                }
            }
        }
        if (h !in 0..24) return null
        var period: String? = null
        if (nx(k, "da", "de") && t.getOrNull(k + 1)?.let { it.joined && it.key in periods } == true) period = t[k + 1].key
        // "as três meninas", "das duas empresas": without a sign of time, it is not an hour.
        if (!certain && !explicit && period == null) return null
        // "às duas pessoas que…": something is being counted.
        if (certain && !explicit && period == null && t.getOrNull(k)?.let { it.joined && it.key.length > 3 && it.key.endsWith("s") && it.key !in timeFollowers } == true) return null
        if (period != null) {
            if (style == PolishStyle.FORMAL) {
                if ((period == "tarde" || period == "noite") && h in 1..11) h += 12
                k += 2
            } else if (minutes == 0L) {
                return "$lead $h ${t[k].raw} ${t[k + 1].raw}" to (k + 2 - i)
            }
        }
        val clock = if (minutes == 0L) "${h}h" else "%dh%02d".format(h, minutes)
        val prefix = if (lead.toString() == "as" && (explicit || period != null)) "às" else lead.toString()
        return "$prefix $clock" to (k - i)
    }

    private val timeFollowers = setOf("mas", "depois", "antes", "nos", "nas", "dos", "das", "aos", "pois", "apos", "quintas", "sextas", "segundas", "tercas", "quartas", "todos", "todas")
    private val currencies = mapOf("reais" to "R$ ", "real" to "R$ ", "dolares" to "US$ ", "dolar" to "US$ ", "euros" to "€ ", "euro" to "€ ")
    private val yearLeads = setOf("em", "de", "desde", "ate", "ano", "anos", "para", "a", "entre", "e")

    private fun number(t: List<Token>, i: Int, style: PolishStyle, next: (Int, Array<out String>) -> Boolean): Pair<String, Int>? {
        fun nx(k: Int, vararg keys: String) = next(k, keys)
        val n = cardinal(t, i) ?: return null
        val alreadyDigits = t[i].digits != null
        var k = i + n.count
        var decimals: String? = null
        // "três vírgula cinco"
        if (nx(k, "virgula") && t.getOrNull(k + 1)?.joined == true) {
            val d = cardinal(t, k + 1)
            if (d != null && d.value < 1000) { decimals = d.value.toString(); k += 1 + d.count }
        }
        val body = if (decimals != null) "${group(n.value)},$decimals" else null

        // Money
        var c = k
        if ((n.half || n.value >= 1_000_000) && nx(c, "de")) c++
        val money = t.getOrNull(c)?.takeIf { it.joined }?.let { currencies[it.key] }
        if (money != null) {
            c++
            var cents: Long? = null
            if (nx(c, "e") && decimals == null) cardinal(t, c + 1)?.let { m ->
                val after = c + 1 + m.count
                if (m.value in 1..99 && t.getOrNull(after)?.let { it.joined && it.key in setOf("centavos", "centavo") } == true) {
                    cents = m.value
                    c = after + 1
                }
            }
            val amount = when {
                cents != null -> "${group(n.value)},%02d".format(cents)
                body != null -> body
                n.value >= 1_000_000 || n.value >= 10_000 && n.value % 1_000 == 0L -> plain(n)
                else -> "${group(n.value)},00"
            }
            return money + amount to (c - i)
        }
        // Percentages
        if (nx(k, "por") && nx(k + 1, "cento")) return "${body ?: group(n.value)}%" to (k + 2 - i)
        if (nx(k, "porcento")) return "${body ?: group(n.value)}%" to (k + 1 - i)
        if (body != null) return body to (k - i)
        // Dates: "três de maio", "dia quinze"
        if (n.value in 1..31 && nx(k, "de") && t.getOrNull(k + 1)?.let { it.joined && it.key in months } == true) {
            val day = if (n.value == 1L) "1º" else n.value.toString()
            return day to n.count
        }
        val before = t.getOrNull(i - 1)?.takeIf { t[i].joined }?.key
        if (before == "dia" && n.value in 1..31) return n.value.toString() to n.count
        // Years
        if (n.value in 1900..2099 && !n.half && (before == null || before in yearLeads)) return n.value.toString() to n.count
        if (alreadyDigits) return null
        // Ordinary amounts: up to ten in words, as good style asks; larger ones in digits.
        if (n.value <= 10 || t[i].key == "mil" && n.count == 1) return null
        if (t[i].key in setOf("cem", "cento") && n.count == 1 && style != PolishStyle.FORMAL) return null
        return plain(n) to n.count
    }

    // ---------------------------------------------------------------------------------------
    // Corrections made while speaking
    // ---------------------------------------------------------------------------------------

    private const val WEEKDAY = "(?:segunda|terça|terca|quarta|quinta|sexta|sábado|sabado|domingo)(?:-feira)?"
    private const val MONTH = "(?:janeiro|fevereiro|março|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro)"
    private const val AMOUNT = "(?:R\\$|US\\$|€) ?\\d[\\d.,]*\\d(?: mil| milh(?:ão|ões)| bilh(?:ão|ões))?"
    private const val CLOCK = "\\d{1,2}h(?:\\d{2})?"
    private const val NUMBER = "\\d[\\d.,]*\\d%?|\\d%?|(?:um|uma|dois|duas|três|quatro|cinco|seis|sete|oito|nove|dez)"
    /** Words that announce a correction. A bare "não" only counts between pauses: "às 8h, não às 7h" is a contrast. */
    private const val CUE = "(?:[,.…]*\\s+(?:não|nao)\\s*[,.…]+\\s*(?:(?:pera|peraí|espera|desculpa|desculpe|digo|aliás|quer dizer|ou melhor)\\s*[,.…]*\\s*)?" +
        "|[,.…]*\\s+(?:(?:não|nao)\\s+)?(?:pera|peraí|desculpa|desculpe|digo|aliás|quer dizer|ou melhor|corrigindo)\\s*[,.…]*\\s*)"
    private const val PREP = "(?:(?:em|no|na|nos|nas|de|do|da|dos|das|às|as|a|ao|para|pra|pro|por|pelo|pela|com|o|os|é|são|foi|dia|até)\\s+){0,2}"

    private val categoryFixes = listOf(WEEKDAY, MONTH, CLOCK, NUMBER).map { v ->
        Regex("\\b($v)$CUE$PREP($v)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
    }
    private val moneyFix = Regex("($AMOUNT)$CUE$PREP($AMOUNT)", RegexOption.IGNORE_CASE)
    /** "para o João, não, para o Pedro": same preposition, both proper names. */
    private val nameFix = Regex("\\b((?:para o|para a|pro|pra|com o|com a|do|da|ao|à|o|a|em|no|na|para|com|de)\\s+)(\\p{Lu}[\\p{L}]+(?: \\p{Lu}[\\p{L}]+)?)$CUE\\1(\\p{Lu}[\\p{L}]+(?: \\p{Lu}[\\p{L}]+)?)")

    private fun corrections(text: String): String {
        var t = text
        repeat(3) {
            val before = t
            t = moneyFix.replace(t) { it.groupValues[2] }
            for (r in categoryFixes) t = r.replace(t) { it.groupValues[2] }
            t = nameFix.replace(t) { it.groupValues[1] + it.groupValues[3] }
            if (t == before) return t
        }
        return t
    }

    // ---------------------------------------------------------------------------------------
    // Spoken punctuation
    // ---------------------------------------------------------------------------------------

    private const val AROUND = "[ \\t]*[,.;:!?…]*[ \\t]*"
    private val commands: List<Pair<Regex, String>> = listOf(
        "(?:ponto$AROUND)?(?:novo parágrafo|abre parágrafo|outro parágrafo)" to "¶¶",
        "(?:ponto$AROUND)?(?:nova linha|próxima linha|pula(?:r)? (?:uma )?linha|quebra de linha)" to "¶",
        "ponto final" to ".",
        "ponto de interrogação|interrogação" to "?",
        "ponto de exclamação|exclamação" to "!",
        "ponto e vírgula" to ";",
        "abre aspas" to " “",
        "fecha aspas" to "”",
        "abre parênteses|abre parêntese" to " (",
        "fecha parênteses|fecha parêntese" to ")",
        "dois[ -]pontos(?! (?:de|percentuais|a|na|no|em|por|por cento)\\b)" to ":",
        "vírgula" to ",",
    ).map { (p, r) -> Regex("$AROUND(?<![\\p{L}\\d-])(?<!(?<!\\p{L})(?:uma|a|essa|esta|sem|com|de|da|na|cada|o|um|do) )(?:$p)(?![\\p{L}\\d])$AROUND", RegexOption.IGNORE_CASE) to r }
    private val finalStop = Regex("$AROUND\\bponto[.]?\\s*$", RegexOption.IGNORE_CASE)

    private fun commands(text: String): String {
        if (!Regex("ponto|vírgula|parágrafo|linha|aspas|parêntese|interrogação|exclamação", RegexOption.IGNORE_CASE).containsMatchIn(text)) return text
        var t = text
        var used = false
        for ((r, to) in commands) {
            t = r.replace(t) { m ->
                used = true
                // A command that closes the sentence before a new paragraph: "… ponto, novo parágrafo".
                if (to.startsWith("¶")) (if (m.value.contains("ponto", true) || m.value.trimStart().startsWith(".")) "." else "") + to else "$to "
            }
        }
        if (used) t = finalStop.replace(t, ".")
        if (!used) return text
        t = t.replace(Regex("([,.;:!?])\\s*([.!?])"), "$2").replace(Regex("[ \\t]*¶"), "\n").replace(Regex("\n[ \\t]+"), "\n")
        t = t.replace(Regex(" +([,.;:!?)”])"), "$1").replace(Regex("([(“]) +"), "$1").replace(Regex(" {2,}"), " ").replace(Regex("\n{3,}"), "\n\n")
        t = Regex("([.!?]\\s+|\n)(\\p{Ll})").replace(t) { it.groupValues[1] + it.groupValues[2].uppercase() }
        return t.trim()
    }

    // ---------------------------------------------------------------------------------------
    // Language
    // ---------------------------------------------------------------------------------------

    private val marks = mapOf(
        "português" to "de que não o a para com uma um você eu está é em do da os as mais mas por no na se foi isso muito então aqui ele ela".split(' '),
        "inglês" to "the and you to of is that it for on this with are have just be was not i my we your but what so can".split(' '),
        "espanhol" to "el la los las y que en es por con una un para pero está muy usted yo del al lo como más hay gracias también".split(' '),
        "francês" to "le la les et je vous est pas que des une un pour dans ce il nous avec sur mais merci être".split(' '),
        "italiano" to "il che di e la per non è un una sono con mi ti ma anche grazie questo della come".split(' '),
        "alemão" to "der die das und ich nicht ist ein eine wir sie mit für auf zu den dem aber auch danke".split(' '),
    )

    /** The language of [text] when it is clearly not Portuguese, or null. */
    fun foreignLanguage(text: String): String? {
        val words = Quick.words(text).map { it.lowercase() }
        if (words.size < 3) return null
        val scores = marks.mapValues { (_, list) -> words.count { it in list } }
        val best = scores.maxByOrNull { it.value } ?: return null
        val portuguese = scores.getValue("português")
        return best.key.takeIf { it != "português" && best.value >= 2 && best.value >= portuguese * 2 && best.value * 6 >= words.size }
    }
}
