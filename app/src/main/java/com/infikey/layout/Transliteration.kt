package com.infikey.layout

/**
 * Romanized → Indic script transliteration ("namaste" → नमस्ते).
 * One canonical phonetic key list; every script provides the same-length
 * parallel arrays, so adding a script = adding one table.
 */
object Transliteration {

    // 33 consonant keys, canonical order (retroflexes as tt/tth/dd/ddh/nn).
    private val CONS_KEYS = listOf(
        "k", "kh", "g", "gh", "ng", "ch", "chh", "j", "jh", "ny",
        "t", "th", "d", "dh", "n", "tt", "tth", "dd", "ddh", "nn",
        "p", "ph", "b", "bh", "m", "y", "r", "l", "v", "sh", "ss", "s", "h"
    )

    // 12 vowel keys: a aa i ii u uu e ee ai o oo au
    private val VOWEL_KEYS = listOf(
        "a", "aa", "i", "ii", "u", "uu", "e", "ee", "ai", "o", "oo", "au"
    )

    class Scheme(
        val id: String,
        val cons: List<String>,      // 33 entries, same order as CONS_KEYS
        val vowels: List<String>,    // 12 independent vowels
        val matras: List<String>,    // 12 vowel signs (empty string = none)
        val virama: String,          // halant / killer stroke
        val abjad: Boolean = false   // Urdu: vowel sign = full letter
    )

    val DEVANAGARI = Scheme(
        Layouts.DEVANAGARI,
        // rows follow CONS_KEYS: dentals (t th d dh n) BEFORE retroflexes (tt tth dd ddh nn)
        cons = "क ख ग घ ङ च छ ज झ ञ त थ द ध न ट ठ ड ढ ण प फ ब भ म य र ल व श ष स ह".split(" "),
        vowels = "अ आ इ ई उ ऊ ए ई ऐ ओ ऊ औ".split(" "),
        matras = listOf("", "ा", "ि", "ी", "ु", "ू", "े", "ी", "ै", "ो", "ू", "ौ"),
        virama = "्"
    )

    val GUJARATI = Scheme(
        Layouts.GUJARATI,
        cons = "ક ખ ગ ઘ ઙ ચ છ જ ઝ ઞ ત થ દ ધ ન ટ ઠ ડ ઢ ણ પ ફ બ ભ મ ય ર લ વ શ ષ સ હ".split(" "),
        vowels = "અ આ ઇ ઈ ઉ ઊ એ ઈ ઐ ઓ ઊ ઔ".split(" "),
        matras = listOf("", "ા", "િ", "ી", "ુ", "ૂ", "ે", "ી", "ૈ", "ો", "ૂ", "ૌ"),
        virama = "્"
    )

    val GURMUKHI = Scheme(
        Layouts.GURMUKHI,
        cons = "ਕ ਖ ਗ ਘ ਙ ਚ ਛ ਜ ਝ ਞ ਤ ਥ ਦ ਧ ਨ ਟ ਠ ਡ ਢ ਣ ਪ ਫ ਬ ਭ ਮ ਯ ਰ ਲ ਵ ਸ਼ ਸ ਸ ਹ".split(" "),
        vowels = "ਅ ਆ ਇ ਈ ਉ ਊ ਏ ਈ ਐ ਓ ਊ ਔ".split(" "),
        matras = listOf("", "ਾ", "ਿ", "ੀ", "ੁ", "ੂ", "ੇ", "ੀ", "ੈ", "ੋ", "ੂ", "ੌ"),
        virama = "੍"
    )

    val BENGALI = Scheme(
        Layouts.BENGALI,
        cons = "ক খ গ ঘ ঙ চ ছ জ ঝ ঞ ত থ দ ধ ন ট ঠ ড ঢ ণ প ফ ব ভ ম য র ল ব শ ষ স হ".split(" "),
        vowels = "অ আ ই ঈ উ ঊ এ ঈ ঐ ও ঊ ঔ".split(" "),
        matras = listOf("", "া", "ি", "ী", "ু", "ূ", "ে", "ী", "ৈ", "ো", "ূ", "ৌ"),
        virama = "্"
    )

    val ODIA = Scheme(
        Layouts.ODIA,
        cons = "କ ଖ ଗ ଘ ଙ ଚ ଛ ଜ ଝ ଞ ତ ଥ ଦ ଧ ନ ଟ ଠ ଡ ଢ ଣ ପ ଫ ବ ଭ ମ ୟ ର ଲ ୱ ଶ ଷ ସ ହ".split(" "),
        vowels = "ଅ ଆ ଇ ଈ ଉ ଊ ଏ ଈ ଐ ଓ ଊ ଔ".split(" "),
        matras = listOf("", "ା", "ି", "ୀ", "ୁ", "ୂ", "େ", "ୀ", "ୈ", "ୋ", "ୂ", "ୌ"),
        virama = "୍"
    )

    val TAMIL = Scheme(
        Layouts.TAMIL,
        // Tamil has no aspirates: th/dh fold onto த, t/d/tt/dd fold onto ட.
        cons = "க க க க ங ச ச ஜ ஜ ஞ ட த ட த ன ட த ட ட ண ப ப ப ப ம ய ர ல வ ஷ ஸ ச ஹ".split(" "),
        vowels = "அ ஆ இ ஈ உ ஊ எ ஈ ஐ ஒ ஊ ஔ".split(" "),
        matras = listOf("", "ா", "ி", "ீ", "ு", "ூ", "ெ", "ீ", "ை", "ொ", "ூ", "ௌ"),
        virama = "்"
    )

    val TELUGU = Scheme(
        Layouts.TELUGU,
        cons = "క ఖ గ ఘ ఙ చ ఛ జ ఝ ఞ త థ ద ధ న ట ఠ డ ఢ ణ ప ఫ బ భ మ య ర ల వ శ ష స హ".split(" "),
        vowels = "అ ఆ ఇ ఈ ఉ ఊ ఎ ఈ ఐ ఒ ఊ ఔ".split(" "),
        matras = listOf("", "ా", "ి", "ీ", "ు", "ూ", "ె", "ీ", "ై", "ొ", "ు", "ౌ"),
        virama = "్"
    )

    val KANNADA = Scheme(
        Layouts.KANNADA,
        cons = "ಕ ಖ ಗ ಘ ಙ ಚ ಛ ಜ ಝ ಞ ತ ಥ ದ ಧ ನ ಟ ಠ ಡ ಢ ಣ ಪ ಫ ಬ ಭ ಮ ಯ ರ ಲ ವ ಶ ಷ ಸ ಹ".split(" "),
        vowels = "ಅ ಆ ಇ ಈ ಉ ಊ ಎ ಈ ಐ ಒ ಊ ಔ".split(" "),
        matras = listOf("", "ಾ", "ಿ", "ೀ", "ು", "ೂ", "ೆ", "ೀ", "ೈ", "ೊ", "ು", "ೌ"),
        virama = "್"
    )

    val MALAYALAM = Scheme(
        Layouts.MALAYALAM,
        cons = "ക ഖ ഗ ഘ ങ ച ഛ ജ ഝ ഞ ത ഥ ദ ധ ന ട ഠ ഡ ഢ ണ പ ഫ ബ ഭ മ യ ര ല വ ശ ഷ സ ഹ".split(" "),
        vowels = "അ ആ ഇ ഈ ഉ ഊ എ ഈ ഐ ഒ ഊ ഔ".split(" "),
        matras = listOf("", "ാ", "ി", "ീ", "ു", "ൂ", "െ", "ീ", "ൈ", "ൊ", "ു", "ൌ"),
        virama = "്"
    )

    val URDU = Scheme(
        Layouts.URDU,
        cons = "ک خ گ غ نگ چ چھ ج جھ ن ت تھ د دھ ن ٹ ٹھ ڈ ڈھ ن پ پھ ب بھ م ی ر ل و ش س س ہ".split(" "),
        vowels = listOf("ا", "آ", "ی", "ی", "و", "و", "ے", "ی", "ائ", "و", "او", "اؤ"),
        matras = listOf("ا", "آ", "ی", "ی", "و", "و", "ے", "ی", "ائ", "و", "او", "اؤ"),
        virama = "",
        abjad = true
    )

    private val SCHEMES: Map<String, Scheme> = listOf(
        DEVANAGARI, GUJARATI, GURMUKHI, BENGALI, ODIA, TAMIL,
        TELUGU, KANNADA, MALAYALAM, URDU
    ).associateBy { it.id }

    fun supports(scriptLayoutId: String) = SCHEMES.containsKey(scriptLayoutId)

    fun schemes() = SCHEMES.values.toList()

    private sealed interface Token {
        data class Cons(val index: Int) : Token
        data class Vowel(val index: Int) : Token
        /** Characters that are not latin phonetics — kept IN POSITION. */
        data class Raw(val text: String) : Token
    }

    /** Greedy longest-match the latin input into consonant/vowel tokens. */
    private fun tokenize(input: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < input.length) {
            var matched = false
            for (len in 3 downTo 1) {
                if (i + len > input.length) continue
                // match case-insensitively: shift/caps-lock typed "NAMASTE"
                // used to tokenize as nothing and pass through untranslated
                val piece = input.substring(i, i + len).lowercase()
                val ci = CONS_KEYS.indexOf(piece)
                if (ci >= 0) { tokens.add(Token.Cons(ci)); i += len; matched = true; break }
                val vi = VOWEL_KEYS.indexOf(piece)
                if (vi >= 0) { tokens.add(Token.Vowel(vi)); i += len; matched = true; break }
            }
            if (!matched) { tokens.add(Token.Raw(input[i].toString())); i++ }
        }
        return tokens
    }

    /**
     * Transliterate latin text into the script of [layoutId].
     * Consonant clusters get the virama between them ("namaste" → नमस्ते).
     * Unknown characters pass through unchanged, IN POSITION — they used to
     * be collected into one prefix and hoisted to the front of the output
     * ("greetings2u" came out as "2ग्रीतिन्ग्सउ").
     */
    fun translate(input: String, layoutId: String): String {
        val scheme = SCHEMES[layoutId] ?: return input
        val out = StringBuilder()
        val tokens = tokenize(input)
        for ((idx, token) in tokens.withIndex()) {
            when (token) {
                is Token.Raw -> out.append(token.text)
                is Token.Cons -> {
                    out.append(scheme.cons[token.index])
                    val nextIsCons = idx + 1 < tokens.size && tokens[idx + 1] is Token.Cons
                    // implicit schwa deletion: write virama only between consonants
                    if (nextIsCons) out.append(scheme.virama)
                }
                is Token.Vowel -> {
                    val prevIsCons = idx > 0 && tokens[idx - 1] is Token.Cons
                    out.append(if (prevIsCons) scheme.matras[token.index] else scheme.vowels[token.index])
                }
            }
        }
        return out.toString()
    }
}
