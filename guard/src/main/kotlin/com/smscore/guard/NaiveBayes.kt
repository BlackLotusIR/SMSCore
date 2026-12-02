package com.smscore.guard

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * V1.8 on-device learner: a small Naive Bayes model trained only from the user's own answers
 * ("Mark as spam", "Not spam", deleting from Spam) and, when the user asks, from their own
 * history on the phone.
 *
 * Privacy: messages are reduced to hashed features (word, word pair and 3-letter pieces)
 * that are counted in fixed buckets. No text, number or sender is stored, and the counts
 * cannot be turned back into messages. The model is a fixed 512 KB, whatever is learned.
 *
 * Not thread-safe by itself; [learn], [points] and [write] are synchronized.
 */
class NaiveBayes(val buckets: Int = DEFAULT_BUCKETS) {
    private val spam = IntArray(buckets)
    private val ham = IntArray(buckets)
    var spamDocs = 0
        private set
    var hamDocs = 0
        private set

    /** True once there are enough examples of both kinds for the score to mean something. */
    val ready: Boolean get() = spamDocs >= MIN_DOCS && hamDocs >= MIN_DOCS

    @Synchronized
    fun learn(body: String, isSpam: Boolean) {
        val f = features(body, buckets)
        if (f.isEmpty()) return
        val counts = if (isSpam) spam else ham
        for (i in f) if (counts[i] < Int.MAX_VALUE) counts[i]++
        if (isSpam) spamDocs++ else hamDocs++
    }

    /** Takes back an earlier [learn] of the same text and label, e.g. when the user changes their answer. */
    @Synchronized
    fun unlearn(body: String, wasSpam: Boolean) {
        val f = features(body, buckets)
        if (f.isEmpty()) return
        val counts = if (wasSpam) spam else ham
        for (i in f) if (counts[i] > 0) counts[i]--
        if (wasSpam) { if (spamDocs > 0) spamDocs-- } else { if (hamDocs > 0) hamDocs-- }
    }

    /**
     * Score points from the model, -[MAX_POINTS]..[MAX_POINTS]; 0 until the model is [ready].
     * Average log-likelihood ratio per feature, scaled, so long and short messages compare.
     */
    @Synchronized
    fun points(body: String): Int {
        if (!ready) return 0
        val f = features(body, buckets)
        if (f.isEmpty()) return 0
        val s = spamDocs + 2.0
        val h = hamDocs + 2.0
        var sum = 0.0
        for (i in f) sum += ln((spam[i] + 1) / s) - ln((ham[i] + 1) / h)
        val scaled = sum / sqrt(f.size.toDouble()) * SCALE
        return scaled.coerceIn(-MAX_POINTS.toDouble(), MAX_POINTS.toDouble()).roundToInt()
    }

    @Synchronized
    fun write(out: OutputStream) {
        val d = DataOutputStream(out.buffered())
        d.writeInt(MAGIC); d.writeInt(buckets); d.writeInt(spamDocs); d.writeInt(hamDocs)
        for (v in spam) d.writeInt(v)
        for (v in ham) d.writeInt(v)
        d.flush()
    }

    companion object {
        const val DEFAULT_BUCKETS = 1 shl 16
        const val MIN_DOCS = 20
        const val MAX_POINTS = 30
        private const val SCALE = 6.0
        private const val MAGIC = 0x534D4E42 // "SMNB"

        /** Reads a model written by [write]; null when the data is not a model. */
        fun read(input: InputStream): NaiveBayes? = runCatching {
            val d = DataInputStream(input.buffered())
            if (d.readInt() != MAGIC) return null
            val n = d.readInt()
            if (n <= 0 || n > (1 shl 20)) return null
            val m = NaiveBayes(n)
            m.spamDocs = d.readInt(); m.hamDocs = d.readInt()
            for (i in 0 until n) m.spam[i] = d.readInt()
            for (i in 0 until n) m.ham[i] = d.readInt()
            m
        }.getOrNull()

        private val SPLIT = Regex("[^\\p{L}\\p{N}]+")
        private val DIGITS = Regex("[0-9]+")

        /**
         * Distinct feature buckets: words, word pairs and 3-letter pieces of words, after
         * [SpamScorer.forScoring]. Numbers become "0" so amounts and codes do not become features.
         */
        fun features(body: String, buckets: Int = DEFAULT_BUCKETS): IntArray {
            val text = DIGITS.replace(SpamScorer.forScoring(body), "0")
            val words = text.split(SPLIT).filter { it.isNotEmpty() }.take(200)
            val out = HashSet<Int>()
            fun add(s: String) { out += (s.hashCode() and 0x7fffffff) % buckets }
            for ((i, w) in words.withIndex()) {
                add("w:$w")
                if (i > 0) add("b:${words[i - 1]} $w")
                val p = " $w "
                if (p.length > 3) for (j in 0..p.length - 3) add("c:" + p.substring(j, j + 3))
            }
            return out.toIntArray()
        }
    }
}
