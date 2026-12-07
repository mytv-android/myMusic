package com.github.mytv.music.playback.karaoke

/**
 * Freeverb 式混响（8 个梳状 + 4 个全通，单声道），只加在人声上：耳返实时用、录音合成离线用，参数同一套。
 * 延迟线长度按 44.1kHz 的经典取值换算到 [sampleRate]。同一实例只给一个线程用。
 */
class Reverb(sampleRate: Int) {
    private val scale = sampleRate / 44_100f
    private val combs = COMB_TUNING.map { Comb((it * scale).toInt().coerceAtLeast(1)) }
    private val allpasses = ALLPASS_TUNING.map { Allpass((it * scale).toInt().coerceAtLeast(1)) }
    private var wet = 0f
    private var dry = 1f

    fun setPreset(preset: ReverbPreset) {
        val p = params(preset)
        combs.forEach {
            it.feedback = p.room * 0.28f + 0.7f
            it.damp = p.damp * 0.4f
        }
        wet = p.wet * 3f
        dry = p.dry
    }

    fun reset() {
        combs.forEach { it.clear() }
        allpasses.forEach { it.clear() }
    }

    fun process(input: Float): Float {
        if (wet == 0f) return input * dry
        val x = input * FIXED_GAIN
        var out = 0f
        for (comb in combs) out += comb.process(x)
        for (allpass in allpasses) out = allpass.process(out)
        return out * wet + input * dry
    }

    fun process(buffer: FloatArray, count: Int) {
        for (i in 0 until count) buffer[i] = process(buffer[i])
    }

    private class Comb(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0
        private var store = 0f
        var feedback = 0.84f
        var damp = 0.2f

        fun process(input: Float): Float {
            val output = buffer[index]
            store = output * (1f - damp) + store * damp
            buffer[index] = input + store * feedback
            if (++index == buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
            store = 0f
        }
    }

    private class Allpass(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0

        fun process(input: Float): Float {
            val stored = buffer[index]
            val output = -input + stored
            buffer[index] = input + stored * 0.5f
            if (++index == buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
        }
    }

    private data class Params(val room: Float, val damp: Float, val wet: Float, val dry: Float)

    private companion object {
        val COMB_TUNING = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        val ALLPASS_TUNING = intArrayOf(556, 441, 341, 225)
        const val FIXED_GAIN = 0.015f

        fun params(preset: ReverbPreset) = when (preset) {
            ReverbPreset.Off -> Params(0f, 0f, 0f, 1f)
            ReverbPreset.Ktv -> Params(0.72f, 0.35f, 0.30f, 0.85f)
            ReverbPreset.Studio -> Params(0.45f, 0.55f, 0.16f, 0.95f)
            ReverbPreset.Concert -> Params(0.90f, 0.25f, 0.40f, 0.80f)
        }
    }
}
