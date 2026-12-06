package com.github.mytv.music.ui.player.stage.modes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

/**
 * 取色（AmllPalette.kt）对上游 AMLL palette/（@4d8e0270）的金样本。
 *
 * 金样本由 Node 24 直接跑上游的 TS 源码得到（createPaletteFromImage，ImageData 直接进 buildColorHistogram → countColors，
 * 只绕过了画布缩放这一步），像素由下面 [pixels] 里同一套 xorshift32 公式生成；生成后没有手改。
 * 场景：暗封面、亮封面、不足四色（含全透明行）、多彩、近白、单色；每个场景跑六种选项组合。
 */
class AmllPaletteTest {
    private class Expected(val palette: List<DoubleArray>, val paletteIsDark: Boolean, val theme: DoubleArray, val themeIsDark: Boolean)

    private class Case(val entries: Int, val seed: Long, val firstRandom: Double, val results: Map<String, Expected>, val okLab: List<DoubleArray>)

    private class Variant(
        val algorithm: AmllPaletteAlgorithm,
        val intent: AmllPaletteIntent,
        val ignoreWhite: Boolean = false,
        val toLab: Boolean = false,
        val useKMeansPP: Boolean = false,
    )

    private val variants = mapOf(
        "autoDominant" to Variant(AmllPaletteAlgorithm.Auto, AmllPaletteIntent.Dominant),
        "kmeansDominant" to Variant(AmllPaletteAlgorithm.KMeans, AmllPaletteIntent.Dominant),
        "octtreeDominant" to Variant(AmllPaletteAlgorithm.OctTree, AmllPaletteIntent.Dominant),
        "autoAccent" to Variant(AmllPaletteAlgorithm.Auto, AmllPaletteIntent.Accent),
        "kmeansLabPP" to Variant(AmllPaletteAlgorithm.KMeans, AmllPaletteIntent.Accent, toLab = true, useKMeansPP = true),
        "autoIgnoreWhite" to Variant(AmllPaletteAlgorithm.Auto, AmllPaletteIntent.Accent, ignoreWhite = true),
    )

    /** 与金样本脚本同一套公式：64×64，xorshift32，全是整数运算。返回 ARGB。 */
    private fun pixels(kind: String): IntArray {
        var s = 0x9E3779B9.toInt() xor (kind.length * 7919)
        if (s == 0) s = 1
        val out = IntArray(SIZE * SIZE)
        for (y in 0 until SIZE) {
            for (x in 0 until SIZE) {
                s = s xor (s shl 13)
                s = s xor (s ushr 17)
                s = s xor (s shl 5)
                val n = s
                var a = 255
                var r: Int
                var g: Int
                var b: Int
                when (kind) {
                    "dark" -> {
                        r = 10 + ((x * 20) shr 6) + (n and 7)
                        g = 12 + ((y * 15) shr 6) + ((n ushr 3) and 7)
                        b = 30 + (((x + y) * 25) shr 7) + ((n ushr 6) and 15)
                    }
                    "bright" -> {
                        r = 200 + ((x * 40) shr 6) + (n and 15)
                        g = 180 + ((y * 50) shr 6) + ((n ushr 4) and 15)
                        b = 150 + (((x + y) * 60) shr 7) + ((n ushr 8) and 31)
                    }
                    "fewColors" -> if (y < 8) {
                        r = 0
                        g = 0
                        b = 0
                        a = 0
                    } else if (x < 40) {
                        r = 200
                        g = 30
                        b = 40
                    } else {
                        r = 20
                        g = 40
                        b = 160
                    }
                    "colorful" -> {
                        val base = QUADRANTS[(x shr 5) + 2 * (y shr 5)]
                        r = (base[0] + ((n and 31) - 16)).coerceIn(0, 255)
                        g = (base[1] + (((n ushr 5) and 31) - 16)).coerceIn(0, 255)
                        b = (base[2] + (((n ushr 10) and 31) - 16)).coerceIn(0, 255)
                    }
                    "nearWhite" -> {
                        r = 240 + (n and 15)
                        g = 240 + ((n ushr 4) and 15)
                        b = if (x < 6) 200 + ((n ushr 8) and 15) else 240 + ((n ushr 8) and 15)
                    }
                    "single" -> {
                        r = 90
                        g = 60
                        b = 140
                    }
                    else -> error(kind)
                }
                out[y * SIZE + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    private var maxError = 0.0

    private fun assertVec(message: String, expected: DoubleArray, actual: DoubleArray) {
        assertEquals(message, expected.size, actual.size)
        for (i in expected.indices) {
            val scale = max(1.0, abs(expected[i]))
            maxError = max(maxError, abs(expected[i] - actual[i]) / scale)
            assertEquals("$message[$i]", expected[i], actual[i], TOLERANCE * scale)
        }
    }

    @Test
    fun histogramAndSeedMatchUpstream() {
        for ((kind, case) in GOLDEN) {
            val entries = amllCountColors(pixels(kind))
            assertEquals("$kind entries", case.entries, entries.size)
            val seed = amllSeedFromHistogram(entries)
            assertEquals("$kind seed", case.seed, seed.toLong() and 0xFFFFFFFFL)
            assertEquals("$kind first random", case.firstRandom, AmllPaletteRandom(seed).next(), 0.0)
        }
    }

    @Test
    fun palettesMatchUpstream() {
        for ((kind, case) in GOLDEN) {
            val entries = amllCountColors(pixels(kind))
            for ((name, expected) in case.results) {
                val v = variants.getValue(name)
                val result = amllPaletteFromEntries(entries, AMLL_PALETTE_COLORS, v.algorithm, v.intent, v.ignoreWhite, v.toLab, v.useKMeansPP)
                assertEquals("$kind/$name size", expected.palette.size, result.palette.size)
                expected.palette.forEachIndexed { i, color -> assertVec("$kind/$name palette[$i]", color, result.palette[i]) }
                assertEquals("$kind/$name paletteIsDark", expected.paletteIsDark, result.paletteIsDark)
                assertVec("$kind/$name theme", expected.theme, result.themeColor.color)
                assertEquals("$kind/$name themeIsDark", expected.themeIsDark, result.themeColor.colorIsDark)
            }
            val main = amllPaletteFromEntries(entries, AMLL_PALETTE_COLORS, AmllPaletteAlgorithm.Auto, AmllPaletteIntent.Dominant)
            main.palette.forEachIndexed { i, c ->
                assertVec("$kind okLab[$i]", case.okLab[i], amllSrgbToOkLab(c[0] / 255, c[1] / 255, c[2] / 255))
            }
        }
        println("AmllPalette 金样本最大相对误差 $maxError")
        assertTrue(maxError <= TOLERANCE)
    }

    @Test
    fun sampleSizeRoundsLikeUpstream() {
        for (row in SAMPLE_SIZES) {
            val size = amllPaletteSampleSize(row[0], row[1])!!
            assertEquals("${row[0]}x${row[1]}", row[2], size[0])
            assertEquals("${row[0]}x${row[1]}", row[3], size[1])
        }
    }

    @Test
    fun mulberryMatchesUpstream() {
        for ((seed, values) in MULBERRY) {
            val random = AmllPaletteRandom(seed.toInt())
            for (v in values) assertEquals("seed $seed", v, random.next(), 0.0)
        }
    }

    private companion object {
        const val SIZE = 64

        /** 允许的相对误差：cbrt / pow 在 V8 与 JVM 上可能差最后一位。 */
        const val TOLERANCE = 1e-12
        val QUADRANTS = arrayOf(intArrayOf(220, 40, 60), intArrayOf(40, 200, 90), intArrayOf(50, 80, 230), intArrayOf(240, 200, 40))

        val GOLDEN = mapOf(
            // dark: 3247 色
            "dark" to Case(entries = 3247, seed = 1566838187L, firstRandom = 0.016775992698967457, results = mapOf(
                "autoDominant" to Expected(listOf(doubleArrayOf(28.173416407061268, 26.173416407061268, 57.56178608515057), doubleArrayOf(27.645968489341982, 19.093605189990733, 48.63762743280815), doubleArrayOf(17.659067357512953, 18.58238341968912, 40.97409326424871), doubleArrayOf(18.078971533516988, 25.834710743801654, 49.817263544536274)), true, doubleArrayOf(22.87353515625, 22.429931640625, 49.243896484375), true),
                "kmeansDominant" to Expected(listOf(doubleArrayOf(27.646296296296295, 19.105555555555554, 48.648148148148145), doubleArrayOf(28.19082377476538, 26.1866527632951, 57.57872784150156), doubleArrayOf(17.66357069143447, 18.577915376676987, 41.002063983488135), doubleArrayOf(18.089154411764707, 25.84926470588235, 49.82904411764706)), true, doubleArrayOf(22.87353515625, 22.429931640625, 49.243896484375), true),
                "octtreeDominant" to Expected(listOf(doubleArrayOf(22.73644952759821, 22.317503729487818, 48.95101939333665), doubleArrayOf(30.324324324324323, 28.54054054054054, 65.16216216216216), doubleArrayOf(22.73644952759821, 22.317503729487818, 48.95101939333665), doubleArrayOf(30.324324324324323, 28.54054054054054, 65.16216216216216)), true, doubleArrayOf(22.715217170741784, 22.183789536997814, 48.944127266087015), true),
                "autoAccent" to Expected(listOf(doubleArrayOf(28.173416407061268, 26.173416407061268, 57.56178608515057), doubleArrayOf(27.645968489341982, 19.093605189990733, 48.63762743280815), doubleArrayOf(17.659067357512953, 18.58238341968912, 40.97409326424871), doubleArrayOf(18.078971533516988, 25.834710743801654, 49.817263544536274)), true, doubleArrayOf(22.87353515625, 22.429931640625, 49.243896484375), true),
                "kmeansLabPP" to Expected(listOf(doubleArrayOf(27.46730208073359, 16.55183492918346, 50.28342200995815), doubleArrayOf(17.155884692176087, 27.068093410592446, 46.501820176043424), doubleArrayOf(24.42459760449566, 20.30188514061999, 49.289362518647444), doubleArrayOf(21.712904296570215, 24.220701370723777, 49.32672935383885)), true, doubleArrayOf(22.715217170741784, 22.183789536997814, 48.944127266087015), true),
                "autoIgnoreWhite" to Expected(listOf(doubleArrayOf(28.173416407061268, 26.173416407061268, 57.56178608515057), doubleArrayOf(27.645968489341982, 19.093605189990733, 48.63762743280815), doubleArrayOf(17.659067357512953, 18.58238341968912, 40.97409326424871), doubleArrayOf(18.078971533516988, 25.834710743801654, 49.817263544536274)), true, doubleArrayOf(22.87353515625, 22.429931640625, 49.243896484375), true),
            ), okLab = listOf(doubleArrayOf(0.23925648301362343, 0.014115783288275341, -0.056964773728149454), doubleArrayOf(0.21554661217395987, 0.023484527113912912, -0.051476788514448785), doubleArrayOf(0.1973869724121188, 0.007499628626173302, -0.043818496934701495), doubleArrayOf(0.22352747339995788, -0.001040307300275406, -0.04824193633214027))),
            // bright: 4012 色
            "bright" to Case(entries = 4012, seed = 3636119686L, firstRandom = 0.5096754627302289, results = mapOf(
                "autoDominant" to Expected(listOf(doubleArrayOf(223.25525525525526, 187.27327327327328, 176.43243243243242), doubleArrayOf(236.85454545454544, 186.98181818181817, 198.63636363636363), doubleArrayOf(220.3481894150418, 207.90877437325906, 181.1441504178273), doubleArrayOf(230.83355886332882, 218.8403247631935, 205.56427604871448)), false, doubleArrayOf(226.703125, 211.5859375, 194.448486328125), false),
                "kmeansDominant" to Expected(listOf(doubleArrayOf(237.09262948207171, 200.10458167330677, 195.7340637450199), doubleArrayOf(236.8069989395546, 225.36055143160127, 213.20572640509013), doubleArrayOf(217.47292418772562, 223.0658844765343, 194.3673285198556), doubleArrayOf(217.35446685878964, 197.96253602305475, 176.30355427473583)), false, doubleArrayOf(226.703125, 211.5859375, 194.448486328125), false),
                "octtreeDominant" to Expected(listOf(doubleArrayOf(223.25525525525526, 187.27327327327328, 176.43243243243242), doubleArrayOf(236.85454545454544, 186.98181818181817, 198.63636363636363), doubleArrayOf(220.3481894150418, 207.90877437325906, 181.1441504178273), doubleArrayOf(230.83355886332882, 218.8403247631935, 205.56427604871448)), false, doubleArrayOf(226.74498457063206, 211.31460369385678, 194.07667321872967), false),
                "autoAccent" to Expected(listOf(doubleArrayOf(236.76988335100742, 225.3796394485684, 213.21951219512195), doubleArrayOf(217.35446685878964, 197.96253602305475, 176.30355427473583), doubleArrayOf(217.45610859728507, 223.07692307692307, 194.3447963800905), doubleArrayOf(237.0873882820258, 200.14299900695133, 195.7418073485601)), false, doubleArrayOf(226.703125, 211.5859375, 194.448486328125), false),
                "kmeansLabPP" to Expected(listOf(doubleArrayOf(230.38886987206018, 221.26609622163758, 208.5570565464835), doubleArrayOf(217.41676552727353, 224.32357979705236, 189.9604393335552), doubleArrayOf(223.20877451810628, 200.0409419571052, 179.19817307801378), doubleArrayOf(236.0943652716598, 197.19021673751507, 197.5456750071155)), false, doubleArrayOf(226.74498457063206, 211.31460369385678, 194.07667321872967), false),
                "autoIgnoreWhite" to Expected(listOf(doubleArrayOf(236.76988335100742, 225.3796394485684, 213.21951219512195), doubleArrayOf(217.35446685878964, 197.96253602305475, 176.30355427473583), doubleArrayOf(217.45610859728507, 223.07692307692307, 194.3447963800905), doubleArrayOf(237.0873882820258, 200.14299900695133, 195.7418073485601)), false, doubleArrayOf(226.703125, 211.5859375, 194.448486328125), false),
            ), okLab = listOf(doubleArrayOf(0.821266599008349, 0.035144843019273786, 0.026885389623036438), doubleArrayOf(0.8396540145325913, 0.059114196791173024, 0.002937756920589285), doubleArrayOf(0.8603773619276197, 0.0026591963780554506, 0.038383307770251895), doubleArrayOf(0.8969237494552198, 0.007482258795945607, 0.02095638555279211))),
            // fewColors: 2 色
            "fewColors" to Case(entries = 2, seed = 3054082151L, firstRandom = 0.17926907795481384, results = mapOf(
                "autoDominant" to Expected(listOf(doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(200.0, 30.0, 40.0), doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(200.0, 30.0, 40.0)), true, doubleArrayOf(132.5, 33.75, 85.0), true),
                "kmeansDominant" to Expected(listOf(doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(200.0, 30.0, 40.0), doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(200.0, 30.0, 40.0)), true, doubleArrayOf(132.5, 33.75, 85.0), true),
                "octtreeDominant" to Expected(listOf(doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(200.0, 30.0, 40.0), doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(200.0, 30.0, 40.0)), true, doubleArrayOf(130.46352858000915, 34.458198059499466, 74.05420195179283), true),
                "autoAccent" to Expected(listOf(doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(20.0, 40.0, 160.0)), true, doubleArrayOf(132.5, 33.75, 85.0), true),
                "kmeansLabPP" to Expected(listOf(doubleArrayOf(20.003540400000006, 40.00077579999995, 160.0010523999999), doubleArrayOf(20.003540400000006, 40.00077579999995, 160.0010523999999), doubleArrayOf(20.003540400000006, 40.00077579999995, 160.0010523999999), doubleArrayOf(20.003540400000006, 40.00077579999995, 160.0010523999999)), true, doubleArrayOf(130.46352858000915, 34.458198059499466, 74.05420195179283), true),
                "autoIgnoreWhite" to Expected(listOf(doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(20.0, 40.0, 160.0), doubleArrayOf(20.0, 40.0, 160.0)), true, doubleArrayOf(132.5, 33.75, 85.0), true),
            ), okLab = listOf(doubleArrayOf(0.36394363948311403, -0.010586725128232666, -0.19053120915849941), doubleArrayOf(0.5358453057454833, 0.18232283793031964, 0.0861883996703019), doubleArrayOf(0.36394363948311403, -0.010586725128232666, -0.19053120915849941), doubleArrayOf(0.5358453057454833, 0.18232283793031964, 0.0861883996703019))),
            // colorful: 4030 色
            "colorful" to Case(entries = 4030, seed = 2059910477L, firstRandom = 0.30722826230339706, results = mapOf(
                "autoDominant" to Expected(listOf(doubleArrayOf(39.2822265625, 198.9111328125, 89.7158203125), doubleArrayOf(239.4150390625, 199.5146484375, 39.7763671875), doubleArrayOf(49.7099609375, 78.62109375, 229.865234375), doubleArrayOf(219.5869140625, 39.408203125, 59.4580078125)), false, doubleArrayOf(136.99853515625, 129.11376953125, 104.703857421875), false),
                "kmeansDominant" to Expected(listOf(doubleArrayOf(229.5009765625, 119.46142578125, 49.6171875), doubleArrayOf(38.77906976744186, 206.9496124031008, 90.23062015503876), doubleArrayOf(49.7099609375, 78.62109375, 229.865234375), doubleArrayOf(39.79330708661417, 190.74606299212599, 89.19291338582677)), false, doubleArrayOf(136.99853515625, 129.11376953125, 104.703857421875), false),
                "octtreeDominant" to Expected(listOf(doubleArrayOf(49.7099609375, 78.62109375, 229.865234375), doubleArrayOf(39.2822265625, 198.9111328125, 89.7158203125), doubleArrayOf(219.5869140625, 39.408203125, 59.4580078125), doubleArrayOf(239.4150390625, 199.5146484375, 39.7763671875)), false, doubleArrayOf(143.42050663997384, 119.07517983022359, 94.1970117037578), false),
                "autoAccent" to Expected(listOf(doubleArrayOf(39.2822265625, 198.9111328125, 89.7158203125), doubleArrayOf(237.30789473684212, 209.1342105263158, 40.89473684210526), doubleArrayOf(248.7683284457478, 194.42228739002934, 38.83284457478006), doubleArrayOf(231.53135313531354, 193.18151815181517, 39.43564356435643)), false, doubleArrayOf(136.99853515625, 129.11376953125, 104.703857421875), false),
                "kmeansLabPP" to Expected(listOf(doubleArrayOf(37.529081104620595, 202.59901475652214, 84.393444258621), doubleArrayOf(239.89321170348947, 200.920713866294, 31.354892801254252), doubleArrayOf(41.239000898675805, 194.2726398758706, 95.81968433791435), doubleArrayOf(239.07946609235944, 198.2251663639593, 46.315417387812715)), false, doubleArrayOf(143.42050663997384, 119.07517983022359, 94.1970117037578), false),
                "autoIgnoreWhite" to Expected(listOf(doubleArrayOf(39.2822265625, 198.9111328125, 89.7158203125), doubleArrayOf(237.30789473684212, 209.1342105263158, 40.89473684210526), doubleArrayOf(248.7683284457478, 194.42228739002934, 38.83284457478006), doubleArrayOf(231.53135313531354, 193.18151815181517, 39.43564356435643)), false, doubleArrayOf(136.99853515625, 129.11376953125, 104.703857421875), false),
            ), okLab = listOf(doubleArrayOf(0.7279317995897945, -0.16761502915891713, 0.10323554117156425), doubleArrayOf(0.8419148327037285, -0.009574260177507343, 0.16375107846163817), doubleArrayOf(0.509034427098605, -0.0076659952964291955, -0.22894545802771427), doubleArrayOf(0.5796341723532841, 0.19643582174139376, 0.0797745945585921))),
            // nearWhite: 2806 色
            "nearWhite" to Case(entries = 2806, seed = 665029185L, firstRandom = 0.6443841189611703, results = mapOf(
                "autoDominant" to Expected(listOf(doubleArrayOf(246.45505617977528, 244.38202247191012, 204.37078651685394), doubleArrayOf(251.38816134101623, 248.0471451021477, 247.5353588266108), doubleArrayOf(249.0, 250.09223300970874, 210.08252427184465), doubleArrayOf(243.51192457016083, 246.8447032723239, 247.59290072102053)), false, doubleArrayOf(247.586669921875, 247.46142578125, 243.80126953125), false),
                "kmeansDominant" to Expected(listOf(doubleArrayOf(247.8203125, 247.4453125, 207.43489583333334), doubleArrayOf(251.67179487179487, 249.18974358974359, 250.32136752136753), doubleArrayOf(243.55632582322357, 246.41161178509532, 250.72876949740035), doubleArrayOf(247.4293948126801, 246.88184438040346, 242.60662824207492)), false, doubleArrayOf(247.586669921875, 247.46142578125, 243.80126953125), false),
                "octtreeDominant" to Expected(listOf(doubleArrayOf(247.8203125, 247.4453125, 207.43489583333334), doubleArrayOf(247.5625, 247.46309267241378, 247.56330818965517), doubleArrayOf(247.8203125, 247.4453125, 207.43489583333334), doubleArrayOf(247.5625, 247.46309267241378, 247.56330818965517)), false, doubleArrayOf(247.6577138796223, 247.45055403146176, 243.60572089774217), false),
                "autoAccent" to Expected(listOf(doubleArrayOf(246.45505617977528, 244.38202247191012, 204.37078651685394), doubleArrayOf(251.38816134101623, 248.0471451021477, 247.5353588266108), doubleArrayOf(249.0, 250.09223300970874, 210.08252427184465), doubleArrayOf(243.51192457016083, 246.8447032723239, 247.59290072102053)), false, doubleArrayOf(247.586669921875, 247.46142578125, 243.80126953125), false),
                "kmeansLabPP" to Expected(listOf(doubleArrayOf(247.91458194517588, 244.29694523069801, 249.24517999028453), doubleArrayOf(247.1309394507693, 250.38898444658017, 205.67463049309438), doubleArrayOf(248.53791974960046, 244.34351583736253, 209.24381240223434), doubleArrayOf(247.18422888423873, 250.857504309649, 245.72451670282246)), false, doubleArrayOf(247.6577138796223, 247.45055403146176, 243.60572089774217), false),
                "autoIgnoreWhite" to Expected(listOf(doubleArrayOf(247.8203125, 247.4453125, 207.43489583333334), doubleArrayOf(243.73552983081032, 243.96170970614426, 248.95013357079253), doubleArrayOf(246.3074459567654, 252.03602882305844, 246.80064051240993), doubleArrayOf(251.81391450125733, 245.2883487007544, 246.3679798826488)), false, doubleArrayOf(247.3866801721955, 247.25500126614332, 243.45327931121804), false),
            ), okLab = listOf(doubleArrayOf(0.9597981660073618, -0.013374180726528906, 0.050288309539674), doubleArrayOf(0.9816859134416396, 0.003217059294996494, 0.0017038492482623901), doubleArrayOf(0.9744355253992656, -0.01655926566985072, 0.0491786883299814), doubleArrayOf(0.9733618423714379, -0.003109054777109821, -0.001993217033309125))),
            // single: 1 色
            "single" to Case(entries = 1, seed = 71116679L, firstRandom = 0.2192001084331423, results = mapOf(
                "autoDominant" to Expected(listOf(doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0)), true, doubleArrayOf(90.0, 60.0, 140.0), true),
                "kmeansDominant" to Expected(listOf(doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0)), true, doubleArrayOf(90.0, 60.0, 140.0), true),
                "octtreeDominant" to Expected(listOf(doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0)), true, doubleArrayOf(90.00249899999996, 60.003257900000015, 140.00124640000004), true),
                "autoAccent" to Expected(listOf(doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0)), true, doubleArrayOf(90.0, 60.0, 140.0), true),
                "kmeansLabPP" to Expected(listOf(doubleArrayOf(90.00249899999996, 60.003257900000015, 140.00124640000004), doubleArrayOf(90.00249899999996, 60.003257900000015, 140.00124640000004), doubleArrayOf(90.00249899999996, 60.003257900000015, 140.00124640000004), doubleArrayOf(90.00249899999996, 60.003257900000015, 140.00124640000004)), true, doubleArrayOf(90.00249899999996, 60.003257900000015, 140.00124640000004), true),
                "autoIgnoreWhite" to Expected(listOf(doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0), doubleArrayOf(90.0, 60.0, 140.0)), true, doubleArrayOf(90.0, 60.0, 140.0), true),
            ), okLab = listOf(doubleArrayOf(0.4311014884369207, 0.06049074183975928, -0.11314808380614894), doubleArrayOf(0.4311014884369207, 0.06049074183975928, -0.11314808380614894), doubleArrayOf(0.4311014884369207, 0.06049074183975928, -0.11314808380614894), doubleArrayOf(0.4311014884369207, 0.06049074183975928, -0.11314808380614894))),
        )

        // sampleSize: 128x128->64x64 128x96->64x48 600x337->64x36 50x40->50x40 1x1000->1x64 127x85->64x43 128x71->64x36
        val SAMPLE_SIZES = listOf(intArrayOf(128, 128, 64, 64), intArrayOf(128, 96, 64, 48), intArrayOf(600, 337, 64, 36), intArrayOf(50, 40, 50, 40), intArrayOf(1, 1000, 1, 64), intArrayOf(127, 85, 64, 43), intArrayOf(128, 71, 64, 36))
        val MULBERRY = listOf(0L to doubleArrayOf(0.26642920868471265, 0.0003297457005828619, 0.2232720274478197, 0.1462021479383111), 1L to doubleArrayOf(0.6270739405881613, 0.002735721180215478, 0.5274470399599522, 0.9810509674716741), 3735928559L to doubleArrayOf(0.9413696140982211, 0.26719574979506433, 0.772033357527107, 0.35816076025366783))
    }
}
