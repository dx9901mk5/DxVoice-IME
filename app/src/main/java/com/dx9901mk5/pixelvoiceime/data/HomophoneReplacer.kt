package com.dx9901mk5.pixelvoiceime.data

import android.icu.text.Transliterator
import android.os.Build
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * 把自定義詞彙自動當成替換規則使用（不依賴辨識引擎，160ms 串流也有效）：
 * - 中文詞：辨識結果中「讀音相同」的片段換成詞庫寫法。兩字詞要求聲調也相同，三字以上不比聲調。
 * - 英數詞：忽略大小寫與字母間多餘空格（dx voice → DxVoice）。
 * 中文比對需要 Android 10 以上（內建拼音轉換）；單字詞不處理，避免誤換。
 */
object HomophoneReplacer {

    private val pinyinCache = ConcurrentHashMap<Char, String>()
    private val toneMarks = Regex("\\p{Mn}+")

    private val transliterator: Any? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { Transliterator.getInstance("Han-Latin") }.getOrNull()
        } else {
            null
        }
    }

    private fun isHan(c: Char): Boolean = c in '㐀'..'鿿'

    private fun pinyin(c: Char): String = pinyinCache.getOrPut(c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val t = transliterator as? Transliterator
            t?.let { synchronized(it) { it.transliterate(c.toString()) } } ?: c.toString()
        } else {
            c.toString()
        }
    }

    private fun toneless(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(toneMarks, "")

    /**
     * 這個詞和這句話有沒有關係：句中直接出現，或有連續片段「只差一個字」且拼音（不分聲調）相同。
     * 用來決定要不要把詞庫裡的詞放進雲端 AI 的提示詞（沒關係的不送）。
     */
    fun isRelevant(text: String, word: String): Boolean {
        if (text.isEmpty() || word.isEmpty()) return false
        if (text.contains(word, ignoreCase = true)) return true
        if (word.length < 2 || !word.all(::isHan) || transliterator == null || text.length < word.length) return false
        fun key(c: Char) = toneless(pinyin(c))
        val target = word.map(::key)
        val allowedMiss = if (word.length >= 3) 1 else 0
        var i = 0
        while (i + word.length <= text.length) {
            var miss = 0
            for (j in word.indices) {
                val c = text[i + j]
                if (!(isHan(c) && key(c) == target[j])) {
                    miss++
                    if (miss > allowedMiss) break
                }
            }
            if (miss <= allowedMiss) return true
            i++
        }
        return false
    }

    fun apply(text: String, words: List<String>): String {
        if (text.isEmpty() || words.isEmpty()) return text
        var out = text
        val exact = words.toHashSet()
        // 長詞優先，避免短詞先吃掉長詞的一部分
        for (word in words.sortedByDescending { it.length }) {
            out = when {
                word.length >= 2 && word.all(::isHan) -> replaceChinese(out, word, exact)
                word.length >= 3 && word.all { it.code < 128 && it.isLetterOrDigit() } -> replaceLatin(out, word)
                else -> out
            }
        }
        return out
    }

    private fun replaceChinese(text: String, word: String, exact: Set<String>): String {
        if (transliterator == null || text.length < word.length) return text
        val ignoreTone = word.length >= 3
        fun key(c: Char) = pinyin(c).let { if (ignoreTone) toneless(it) else it }
        val target = word.map(::key)
        val sb = StringBuilder(text)
        var i = 0
        while (i + word.length <= sb.length) {
            val matches = word.indices.all { j ->
                val c = sb[i + j]
                isHan(c) && key(c) == target[j]
            }
            if (matches) {
                val segment = sb.substring(i, i + word.length)
                // 本身就是詞庫裡的另一個詞時保留原樣
                if (segment !in exact) sb.replace(i, i + word.length, word)
                i += word.length
            } else {
                i++
            }
        }
        return sb.toString()
    }

    private fun replaceLatin(text: String, word: String): String {
        val body = word.map { Regex.escape(it.toString()) }.joinToString(" ?")
        val pattern = Regex("(?<![A-Za-z0-9])$body(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
        return pattern.replace(text) { word }
    }
}
