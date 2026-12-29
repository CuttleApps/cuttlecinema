package io.github.shoalapps.cuttlecinema.skip

import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Turns sound into one number for every eleventh of a second, which stays nearly the same when the same
 * sound is stored in another quality. Each bit says whether one pitch gained on its neighbour. It's the
 * method Haitsma and Kalker published in 2002. The sound can't be got back from it.
 */
class SoundPrints {
    private val window = FloatArray(SIZE)
    private var filled = 0
    private var before = FloatArray(BANDS)
    private var started = false
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)

    /** [samples] are 16-bit, one channel, [RATE] a second. Gives a print for every [HOP] of them. 0 stands for silence. */
    fun add(samples: ShortArray, count: Int, out: (Int) -> Unit) {
        var at = 0
        while (at < count) {
            val take = minOf(SIZE - filled, count - at)
            for (i in 0 until take) window[filled + i] = samples[at + i].toFloat()
            filled += take
            at += take
            if (filled < SIZE) return
            out(print())
            window.copyInto(window, 0, HOP, SIZE)
            filled = SIZE - HOP
        }
    }

    private fun print(): Int {
        var loud = 0f
        for (i in 0 until SIZE) { re[i] = window[i] * HANN[i]; im[i] = 0f; loud += window[i] * window[i] }
        fft(re, im)
        val now = FloatArray(BANDS)
        for (b in 0 until BANDS) {
            var sum = 0f
            for (k in EDGES[b] until EDGES[b + 1]) sum += re[k] * re[k] + im[k] * im[k]
            now[b] = sum
        }
        var bits = 0
        for (b in 0 until 32) if ((now[b] - now[b + 1]) - (before[b] - before[b + 1]) > 0) bits = bits or (1 shl b)
        before = now
        val first = !started
        started = true
        // Next to no sound has no pitch worth comparing.
        return if (first || loud / SIZE < QUIET * QUIET) 0 else if (bits == 0) 1 else bits
    }

    companion object {
        const val RATE = 5512
        const val SIZE = 4096
        const val HOP = 512
        private const val BANDS = 33
        private const val QUIET = 30f

        fun toMs(print: Int) = print * 1000L * HOP / RATE
        fun toPrint(ms: Long) = (ms * RATE / 1000 / HOP).toInt()

        private val HANN = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / SIZE)).toFloat() }
        /** Between 300 and 2000 Hz, where music and voices have most to tell. */
        private val EDGES = IntArray(BANDS + 1) { (exp(ln(300.0) + (ln(2000.0) - ln(300.0)) * it / BANDS) * SIZE / RATE).toInt() }
        private val COS = FloatArray(SIZE / 2) { cos(2 * PI * it / SIZE).toFloat() }
        private val SIN = FloatArray(SIZE / 2) { sin(2 * PI * it / SIZE).toFloat() }

        private fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j or bit
                if (i < j) { val r = re[i]; re[i] = re[j]; re[j] = r }
            }
            var len = 2
            while (len <= n) {
                val step = n / len
                for (i in 0 until n step len) for (k in 0 until len / 2) {
                    val c = COS[k * step]; val s = -SIN[k * step]
                    val a = i + k; val b = a + len / 2
                    val r = re[b] * c - im[b] * s; val m = re[b] * s + im[b] * c
                    re[b] = re[a] - r; im[b] = im[a] - m
                    re[a] += r; im[a] += m
                }
                len = len shl 1
            }
        }
    }
}
