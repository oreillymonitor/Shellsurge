/*
 * Pure-Kotlin CAM16/HCT hue harmonization, adapted from Google's material-color-utilities
 * (Apache License 2.0, https://github.com/material-foundation/material-color-utilities):
 * Cam16.fromIntInViewingConditions (hue/chroma only), HctSolver.solveToInt (with its
 * critical-planes table), ViewingConditions.make defaults, and the ColorUtils/MathUtils
 * helpers they need. Adapted so :shared-ui carries no com.google.android.material
 * dependency (splitting its API surface left exactly one function behind a @RestrictTo;
 * see SchemeHarmonizer). Formulas and constants are upstream's; errors are ours.
 */
package io.github.lordofpolls.shellwave.ui.design

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt


/** CAM16 hue/chroma + HCT(L*) harmonization, mirroring upstream Blend.harmonize exactly. */
object HctHarmonize {

    fun harmonize(designColor: Int, sourceColor: Int): Int {
        val fromHue = cam16HueChroma(designColor).first
        val fromChroma = cam16HueChroma(designColor).second
        val toHue = cam16HueChroma(sourceColor).first
        val rotationDegrees = minOf(differenceDegrees(fromHue, toHue) * 0.5, 15.0)
        val outputHue = sanitizeDegrees(
            fromHue + rotationDegrees * rotationDirection(fromHue, toHue),
        )
        return solveToInt(outputHue, fromChroma, lstarFromArgb(designColor))
    }

    // ---- MathUtils (subset) ----
    private fun sanitizeDegrees(degrees: Double): Double {
        var d = degrees % 360.0
        if (d < 0) d += 360.0
        return d
    }

    private fun differenceDegrees(a: Double, b: Double): Double = 180.0 - abs(abs(a - b) - 180.0)

    private fun rotationDirection(from: Double, to: Double): Double =
        if (sanitizeDegrees(to - from) <= 180.0) 1.0 else -1.0

    private fun lerp(start: Double, stop: Double, amount: Double): Double =
        (1.0 - amount) * start + amount * stop

    private fun matrixMultiply(row: DoubleArray, matrix: Array<DoubleArray>): DoubleArray = doubleArrayOf(
        row[0] * matrix[0][0] + row[1] * matrix[0][1] + row[2] * matrix[0][2],
        row[0] * matrix[1][0] + row[1] * matrix[1][1] + row[2] * matrix[1][2],
        row[0] * matrix[2][0] + row[1] * matrix[2][1] + row[2] * matrix[2][2],
    )

    // ---- ColorUtils (subset) ----
    private fun linearized(rgbComponent: Int): Double {
        val normalized = rgbComponent / 255.0
        return if (normalized <= 0.040449936) {
            normalized / 12.92 * 100.0
        } else {
            ((normalized + 0.055) / 1.055).pow(2.4) * 100.0
        }
    }

    private fun delinearized(rgbComponent: Double): Int {
        val normalized = rgbComponent / 100.0
        val delinearized =
            if (normalized <= 0.0031308) {
                normalized * 12.92
            } else {
                1.055 * normalized.pow(1.0 / 2.4) - 0.055
            }
        return (delinearized * 255.0).roundToIntCompat().coerceIn(0, 255)
    }

    private fun trueDelinearized(rgbComponent: Double): Double {
        val normalized = rgbComponent / 100.0
        val delinearized =
            if (normalized <= 0.0031308) {
                normalized * 12.92
            } else {
                1.055 * normalized.pow(1.0 / 2.4) - 0.055
            }
        return delinearized * 255.0
    }

    private fun argbFromRgb(red: Int, green: Int, blue: Int): Int =
        255 shl 24 or (red and 255 shl 16) or (green and 255 shl 8) or (blue and 255)

    private fun argbFromLinrgb(linrgb: DoubleArray): Int =
        argbFromRgb(
            delinearized(linrgb[0]),
            delinearized(linrgb[1]),
            delinearized(linrgb[2]),
        )

    private fun labF(t: Double): Double =
        if (t > 216.0 / 24389.0) {
            t.pow(1.0 / 3.0)
        } else {
            (24389.0 / 2700.0 * t + 16.0) / 116.0
        }

    private fun labInvf(t: Double): Double =
        if (t > 6.0 / 29.0) {
            t.pow(3.0)
        } else {
            (116.0 * t - 16.0) * 2700.0 / 24389.0
        }

    private fun yFromLstar(lstar: Double): Double = 100.0 * labInvf((lstar + 16.0) / 116.0)

    private fun lstarFromArgb(argb: Int): Double {
        val r = linearized(argb shr 16 and 255)
        val g = linearized(argb shr 8 and 255)
        val b = linearized(argb and 255)
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return 116.0 * labF(y / 100.0) - 16.0
    }

    private fun argbFromLstar(lstar: Double): Int {
        val component = delinearized(yFromLstar(lstar))
        return argbFromRgb(component, component, component)
    }

    // ---- ViewingConditions.DEFAULT (make with D65 base parameters) ----
    private data class Vc(
        val n: Double, val aw: Double, val nbb: Double, val ncb: Double,
        val c: Double, val nc: Double, val rgbD: DoubleArray,
        val fl: Double, val flRoot: Double, val z: Double,
    )

    private val defaultVc: Vc by lazy { makeVc(doubleArrayOf(95.047, 100.0, 108.883), 200.0 / PI * yFromLstar(50.0) / 100.0, 50.0, 2.0, false) }

    private val xyzToCam16Rgb = arrayOf(
        doubleArrayOf(0.401288, 0.650173, -0.051461),
        doubleArrayOf(-0.250268, 1.204414, 0.045854),
        doubleArrayOf(-0.002079, 0.048952, 0.953127),
    )

    private fun makeVc(
        whitePoint: DoubleArray,
        adaptingLuminance: Double,
        backgroundLstarIn: Double,
        surround: Double,
        discountingIlluminant: Boolean,
    ): Vc {
        val backgroundLstar = max(0.1, backgroundLstarIn)
        val matrix = xyzToCam16Rgb
        val rW = whitePoint[0] * matrix[0][0] + whitePoint[1] * matrix[0][1] + whitePoint[2] * matrix[0][2]
        val gW = whitePoint[0] * matrix[1][0] + whitePoint[1] * matrix[1][1] + whitePoint[2] * matrix[1][2]
        val bW = whitePoint[0] * matrix[2][0] + whitePoint[1] * matrix[2][1] + whitePoint[2] * matrix[2][2]
        val f = 0.8 + surround / 10.0
        val c = if (f >= 0.9) {
            lerp(0.59, 0.69, (f - 0.9) * 10.0)
        } else {
            lerp(0.525, 0.59, (f - 0.8) * 10.0)
        }
        var d = if (discountingIlluminant) {
            1.0
        } else {
            f * (1.0 - 1.0 / 3.6 * exp((-adaptingLuminance - 42.0) / 92.0))
        }
        d = d.coerceIn(0.0, 1.0)
        val nc = f
        val rgbD = doubleArrayOf(
            d * (100.0 / rW) + 1.0 - d,
            d * (100.0 / gW) + 1.0 - d,
            d * (100.0 / bW) + 1.0 - d,
        )
        val k = 1.0 / (5.0 * adaptingLuminance + 1.0)
        val k4 = k * k * k * k
        val k4F = 1.0 - k4
        val fl = k4 * adaptingLuminance + 0.1 * k4F * k4F * cbrt(5.0 * adaptingLuminance)
        val n = yFromLstar(backgroundLstar) / whitePoint[1]
        val z = 1.48 + sqrt(n)
        val nbb = 0.725 / n.pow(0.2)
        val ncb = nbb
        val rgbAFactors = doubleArrayOf(
            (fl * rgbD[0] * rW / 100.0).pow(0.42),
            (fl * rgbD[1] * gW / 100.0).pow(0.42),
            (fl * rgbD[2] * bW / 100.0).pow(0.42),
        )
        val rgbA = doubleArrayOf(
            400.0 * rgbAFactors[0] / (rgbAFactors[0] + 27.13),
            400.0 * rgbAFactors[1] / (rgbAFactors[1] + 27.13),
            400.0 * rgbAFactors[2] / (rgbAFactors[2] + 27.13),
        )
        val aw = (2.0 * rgbA[0] + rgbA[1] + 0.05 * rgbA[2]) * nbb
        return Vc(n, aw, nbb, ncb, c, nc, rgbD, fl, fl.pow(0.25), z)
    }

    // ---- Cam16: hue + chroma from ARGB in default viewing conditions ----
    private fun cam16HueChroma(argb: Int): Pair<Double, Double> {
        val vc = defaultVc
        val redL = linearized(argb shr 16 and 255)
        val greenL = linearized(argb shr 8 and 255)
        val blueL = linearized(argb and 255)
        val x = 0.41233895 * redL + 0.35762064 * greenL + 0.18051042 * blueL
        val y = 0.2126 * redL + 0.7152 * greenL + 0.0722 * blueL
        val z = 0.01932141 * redL + 0.11916382 * greenL + 0.95034478 * blueL
        val matrix = xyzToCam16Rgb
        val rT = x * matrix[0][0] + y * matrix[0][1] + z * matrix[0][2]
        val gT = x * matrix[1][0] + y * matrix[1][1] + z * matrix[1][2]
        val bT = x * matrix[2][0] + y * matrix[2][1] + z * matrix[2][2]
        val rD = vc.rgbD[0] * rT
        val gD = vc.rgbD[1] * gT
        val bD = vc.rgbD[2] * bT
        fun adapt(v: Double): Double {
            val af = (vc.fl * abs(v) / 100.0).pow(0.42)
            return sign(v) * 400.0 * af / (af + 27.13)
        }
        val rA = adapt(rD)
        val gA = adapt(gD)
        val bA = adapt(bD)
        val a = (11.0 * rA + -12.0 * gA + bA) / 11.0
        val b = (rA + gA - 2.0 * bA) / 9.0
        val u = (20.0 * rA + 20.0 * gA + 21.0 * bA) / 20.0
        val p2 = (40.0 * rA + 20.0 * gA + bA) / 20.0
        val hue = sanitizeDegrees(Math.toDegrees(atan2(b, a)))
        val ac = p2 * vc.nbb
        val j = 100.0 * (ac / vc.aw).pow(vc.c * vc.z)
        val huePrime = if (hue < 20.14) hue + 360 else hue
        val eHue = 0.25 * (cos(Math.toRadians(huePrime) + 2.0) + 3.8)
        val p1 = 50000.0 / 13.0 * eHue * vc.nc * vc.ncb
        val t = p1 * hypot(a, b) / (u + 0.305)
        val alpha = (1.64 - 0.29.pow(vc.n)).pow(0.73) * t.pow(0.9)
        val chroma = alpha * sqrt(j / 100.0)
        return hue to chroma
    }

    // ---- HctSolver (solveToInt path only) ----
    private val scaledDiscountFromLinrgb = arrayOf(
        doubleArrayOf(0.001200833568784504, 0.002389694492170889, 0.0002795742885861124),
        doubleArrayOf(0.0005891086651375999, 0.0029785502573438758, 0.0003270666104008398),
        doubleArrayOf(0.00010146692491640572, 0.0005364214359186694, 0.0032979401770712076),
    )
    private val linrgbFromScaledDiscount = arrayOf(
        doubleArrayOf(1373.2198709594231, -1100.4251190754821, -7.278681089101213),
        doubleArrayOf(-271.815969077903, 559.6580465940733, -32.46047482791194),
        doubleArrayOf(1.9622899599665666, -57.173814538844006, 308.7233197812385),
    )
    private val yFromLinrgb = doubleArrayOf(0.2126, 0.7152, 0.0722)

    private fun sanitizeRadians(angle: Double): Double = (angle + PI * 8) % (PI * 2)

    private fun chromaticAdaptation(component: Double): Double {
        val af = abs(component).pow(0.42)
        return sign(component) * 400.0 * af / (af + 27.13)
    }

    private fun hueOf(linrgb: DoubleArray): Double {
        val scaledDiscount = matrixMultiply(linrgb, scaledDiscountFromLinrgb)
        val rA = chromaticAdaptation(scaledDiscount[0])
        val gA = chromaticAdaptation(scaledDiscount[1])
        val bA = chromaticAdaptation(scaledDiscount[2])
        val a = (11.0 * rA + -12.0 * gA + bA) / 11.0
        val b = (rA + gA - 2.0 * bA) / 9.0
        return atan2(b, a)
    }

    private fun areInCyclicOrder(a: Double, b: Double, c: Double): Boolean {
        val deltaAB = sanitizeRadians(b - a)
        val deltaAC = sanitizeRadians(c - a)
        return deltaAB < deltaAC
    }

    private fun intercept(source: Double, mid: Double, target: Double): Double =
        (mid - source) / (target - source)

    private fun lerpPoint(source: DoubleArray, t: Double, target: DoubleArray): DoubleArray =
        doubleArrayOf(
            source[0] + (target[0] - source[0]) * t,
            source[1] + (target[1] - source[1]) * t,
            source[2] + (target[2] - source[2]) * t,
        )

    private fun setCoordinate(
        source: DoubleArray,
        coordinate: Double,
        target: DoubleArray,
        axis: Int,
    ): DoubleArray {
        val t = intercept(source[axis], coordinate, target[axis])
        return lerpPoint(source, t, target)
    }

    private fun isBounded(x: Double): Boolean = 0.0 <= x && x <= 100.0

    private fun nthVertex(y: Double, n: Int): DoubleArray? {
        val kR = yFromLinrgb[0]
        val kG = yFromLinrgb[1]
        val kB = yFromLinrgb[2]
        val coordA = if (n % 4 <= 1) 0.0 else 100.0
        val coordB = if (n % 2 == 0) 0.0 else 100.0
        return when {
            n < 4 -> {
                val g = coordA
                val b = coordB
                val r = (y - g * kG - b * kB) / kR
                if (isBounded(r)) doubleArrayOf(r, g, b) else null
            }
            n < 8 -> {
                val b = coordA
                val r = coordB
                val g = (y - r * kR - b * kB) / kG
                if (isBounded(g)) doubleArrayOf(r, g, b) else null
            }
            else -> {
                val r = coordA
                val g = coordB
                val b = (y - r * kR - g * kG) / kB
                if (isBounded(b)) doubleArrayOf(r, g, b) else null
            }
        }
    }

    private fun bisectToSegment(y: Double, targetHue: Double): Array<DoubleArray> {
        var left: DoubleArray? = null
        var right: DoubleArray? = null
        var leftHue = 0.0
        var rightHue = 0.0
        var initialized = false
        var uncut = true
        for (n in 0..11) {
            val mid = nthVertex(y, n)
            if (mid != null) {
                val midHue = hueOf(mid)
                if (!initialized) {
                    left = mid
                    right = mid
                    leftHue = midHue
                    rightHue = midHue
                    initialized = true
                } else if (uncut || areInCyclicOrder(leftHue, midHue, rightHue)) {
                    uncut = false
                    if (areInCyclicOrder(leftHue, targetHue, midHue)) {
                        right = mid
                        rightHue = midHue
                    } else {
                        left = mid
                        leftHue = midHue
                    }
                }
            }
        }
        return arrayOf(left!!, right!!)
    }

    private fun midpoint(a: DoubleArray, b: DoubleArray): DoubleArray =
        doubleArrayOf((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2)

    private fun criticalPlaneBelow(x: Double): Int = floor(x - 0.5).toInt()
    private fun criticalPlaneAbove(x: Double): Int = ceil(x - 0.5).toInt()

    private fun bisectToLimit(y: Double, targetHue: Double): DoubleArray {
        val segment = bisectToSegment(y, targetHue)
        var left = segment[0]
        var leftHue = hueOf(left)
        var right = segment[1]
        for (axis in 0..2) {
            if (left[axis] != right[axis]) {
                var lPlane = if (left[axis] < right[axis]) {
                    criticalPlaneBelow(trueDelinearized(left[axis]))
                } else {
                    criticalPlaneAbove(trueDelinearized(left[axis]))
                }
                var rPlane = if (left[axis] < right[axis]) {
                    criticalPlaneAbove(trueDelinearized(right[axis]))
                } else {
                    criticalPlaneBelow(trueDelinearized(right[axis]))
                }
                for (i in 0..7) {
                    if (abs((rPlane - lPlane).toDouble()) <= 1) {
                        break
                    } else {
                        val mPlane = floor((lPlane + rPlane) / 2.0).toInt()
                        val midPlaneCoordinate = criticalPlanes[mPlane]
                        val mid = setCoordinate(left, midPlaneCoordinate, right, axis)
                        val midHue = hueOf(mid)
                        if (areInCyclicOrder(leftHue, targetHue, midHue)) {
                            right = mid
                            rPlane = mPlane
                        } else {
                            left = mid
                            leftHue = midHue
                            lPlane = mPlane
                        }
                    }
                }
            }
        }
        return midpoint(left, right)
    }

    private fun inverseChromaticAdaptation(adapted: Double): Double {
        val adaptedAbs = abs(adapted)
        val base = max(0.0, 27.13 * adaptedAbs / (400.0 - adaptedAbs))
        return sign(adapted) * base.pow(1.0 / 0.42)
    }

    private fun findResultByJ(hueRadians: Double, chroma: Double, y: Double): Int {
        var j = sqrt(y) * 11.0
        val vc = defaultVc
        val tInnerCoeff = 1 / (1.64 - 0.29.pow(vc.n)).pow(0.73)
        val eHue = 0.25 * (cos(hueRadians + 2.0) + 3.8)
        val p1 = eHue * (50000.0 / 13.0) * vc.nc * vc.ncb
        val hSin = sin(hueRadians)
        val hCos = cos(hueRadians)
        for (iterationRound in 0..4) {
            val jNormalized = j / 100.0
            val alpha = if (chroma == 0.0 || j == 0.0) 0.0 else chroma / sqrt(jNormalized)
            val t = (alpha * tInnerCoeff).pow(1.0 / 0.9)
            val ac = vc.aw * jNormalized.pow(1.0 / vc.c / vc.z)
            val p2 = ac / vc.nbb
            val gamma = 23.0 * (p2 + 0.305) * t / (23.0 * p1 + 11 * t * hCos + 108.0 * t * hSin)
            val a = gamma * hCos
            val b = gamma * hSin
            val rA = (460.0 * p2 + 451.0 * a + 288.0 * b) / 1403.0
            val gA = (460.0 * p2 - 891.0 * a - 261.0 * b) / 1403.0
            val bA = (460.0 * p2 - 220.0 * a - 6300.0 * b) / 1403.0
            val rCScaled = inverseChromaticAdaptation(rA)
            val gCScaled = inverseChromaticAdaptation(gA)
            val bCScaled = inverseChromaticAdaptation(bA)
            val linrgb = matrixMultiply(
                doubleArrayOf(rCScaled, gCScaled, bCScaled),
                linrgbFromScaledDiscount,
            )
            if (linrgb[0] < 0 || linrgb[1] < 0 || linrgb[2] < 0) {
                return 0
            }
            val kR = yFromLinrgb[0]
            val kG = yFromLinrgb[1]
            val kB = yFromLinrgb[2]
            val fnj = kR * linrgb[0] + kG * linrgb[1] + kB * linrgb[2]
            if (fnj <= 0) {
                return 0
            }
            if (iterationRound == 4 || abs(fnj - y) < 0.002) {
                return if (linrgb[0] > 100.01 || linrgb[1] > 100.01 || linrgb[2] > 100.01) {
                    0
                } else {
                    argbFromLinrgb(linrgb)
                }
            }
            j -= (fnj - y) * j / (2 * fnj)
        }
        return 0
    }

    private fun solveToInt(hueDegrees: Double, chroma: Double, lstar: Double): Int {
        if (chroma < 0.0001 || lstar < 0.0001 || lstar > 99.9999) {
            return argbFromLstar(lstar)
        }
        val hueRadians = sanitizeDegrees(hueDegrees) / 180 * PI
        val y = yFromLstar(lstar)
        val exactAnswer = findResultByJ(hueRadians, chroma, y)
        if (exactAnswer != 0) {
            return exactAnswer
        }
        val linrgb = bisectToLimit(y, hueRadians)
        return argbFromLinrgb(linrgb)
    }

    private fun Double.roundToIntCompat(): Int = kotlin.math.round(this).toInt()
}

/** Upstream HctSolver critical planes (delinearized RGB values at gamut boundaries). */
private val criticalPlanes = doubleArrayOf(
0.015176349177441876,
      0.045529047532325624,
      0.07588174588720938,
      0.10623444424209313,
      0.13658714259697685,
      0.16693984095186062,
      0.19729253930674434,
      0.2276452376616281,
      0.2579979360165119,
      0.28835063437139563,
      0.3188300904430532,
      0.350925934958123,
      0.3848314933096426,
      0.42057480301049466,
      0.458183274052838,
      0.4976837250274023,
      0.5391024159806381,
      0.5824650784040898,
      0.6277969426914107,
      0.6751227633498623,
      0.7244668422128921,
      0.775853049866786,
      0.829304845476233,
      0.8848452951698498,
      0.942497089126609,
      1.0022825574869039,
      1.0642236851973577,
      1.1283421258858297,
      1.1946592148522128,
      1.2631959812511864,
      1.3339731595349034,
      1.407011200216447,
      1.4823302800086415,
      1.5599503113873272,
      1.6398909516233677,
      1.7221716113234105,
      1.8068114625156377,
      1.8938294463134073,
      1.9832442801866852,
      2.075074464868551,
      2.1693382909216234,
      2.2660538449872063,
      2.36523901573795,
      2.4669114995532007,
      2.5710888059345764,
      2.6777882626779785,
      2.7870270208169257,
      2.898822059350997,
      3.0131901897720907,
      3.1301480604002863,
      3.2497121605402226,
      3.3718988244681087,
      3.4967242352587946,
      3.624204428461639,
      3.754355295633311,
      3.887192587735158,
      4.022731918402185,
      4.160988767090289,
      4.301978482107941,
      4.445716283538092,
      4.592217266055746,
      4.741496401646282,
      4.893568542229298,
      5.048448422192488,
      5.20615066083972,
      5.3666897647573375,
      5.5300801301023865,
      5.696336044816294,
      5.865471690767354,
      6.037501145825082,
      6.212438385869475,
      6.390297286737924,
      6.571091626112461,
      6.7548350853498045,
      6.941541251256611,
      7.131223617812143,
      7.323895587840543,
      7.5195704746346665,
      7.7182615035334345,
      7.919981813454504,
      8.124744458384042,
      8.332562408825165,
      8.543448553206703,
      8.757415699253682,
      8.974476575321063,
      9.194643831691977,
      9.417930041841839,
      9.644347703669503,
      9.873909240696694,
      10.106627003236781,
      10.342513269534024,
      10.58158024687427,
      10.8238400726681,
      11.069304815507364,
      11.317986476196008,
      11.569896988756009,
      11.825048221409341,
      12.083451977536606,
      12.345119996613247,
      12.610063955123938,
      12.878295467455942,
      13.149826086772048,
      13.42466730586372,
      13.702830557985108,
      13.984327217668513,
      14.269168601521828,
      14.55736596900856,
      14.848930523210871,
      15.143873411576273,
      15.44220572664832,
      15.743938506781891,
      16.04908273684337,
      16.35764934889634,
      16.66964922287304,
      16.985093187232053,
      17.30399201960269,
      17.62635644741625,
      17.95219714852476,
      18.281524751807332,
      18.614349837764564,
      18.95068293910138,
      19.290534541298456,
      19.633915083172692,
      19.98083495742689,
      20.331304511189067,
      20.685334046541502,
      21.042933821039977,
      21.404114048223256,
      21.76888489811322,
      22.137256497705877,
      22.50923893145328,
      22.884842241736916,
      23.264076429332462,
      23.6469514538663,
      24.033477234264016,
      24.42366364919083,
      24.817520537484558,
      25.21505769858089,
      25.61628489293138,
      26.021211842414342,
      26.429848230738664,
      26.842203703840827,
      27.258287870275353,
      27.678110301598522,
      28.10168053274597,
      28.529008062403893,
      28.96010235337422,
      29.39497283293396,
      29.83362889318845,
      30.276079891419332,
      30.722335150426627,
      31.172403958865512,
      31.62629557157785,
      32.08401920991837,
      32.54558406207592,
      33.010999283389665,
      33.4802739966603,
      33.953417292456834,
      34.430438229418264,
      34.911345834551085,
      35.39614910352207,
      35.88485700094671,
      36.37747846067349,
      36.87402238606382,
      37.37449765026789,
      37.87891309649659,
      38.38727753828926,
      38.89959975977785,
      39.41588851594697,
      39.93615253289054,
      40.460400508064545,
      40.98864111053629,
      41.520882981230194,
      42.05713473317016,
      42.597404951718396,
      43.141702194811224,
      43.6900349931913,
      44.24241185063697,
      44.798841244188324,
      45.35933162437017,
      45.92389141541209,
      46.49252901546552,
      47.065252796817916,
      47.64207110610409,
      48.22299226451468,
      48.808024568002054,
      49.3971762874833,
      49.9904556690408,
      50.587870934119984,
      51.189430279724725,
      51.79514187861014,
      52.40501387947288,
      53.0190544071392,
      53.637271562750364,
      54.259673423945976,
      54.88626804504493,
      55.517063457223934,
      56.15206766869424,
      56.79128866487574,
      57.43473440856916,
      58.08241284012621,
      58.734331877617365,
      59.39049941699807,
      60.05092333227251,
      60.715611475655585,
      61.38457167773311,
      62.057811747619894,
      62.7353394731159,
      63.417162620860914,
      64.10328893648692,
      64.79372614476921,
      65.48848194977529,
      66.18756403501224,
      66.89098006357258,
      67.59873767827808,
      68.31084450182222,
      69.02730813691093,
      69.74813616640164,
      70.47333615344107,
      71.20291564160104,
      71.93688215501312,
      72.67524319850172,
      73.41800625771542,
      74.16517879925733,
      74.9167682708136,
      75.67278210128072,
      76.43322770089146,
      77.1981124613393,
      77.96744375590167,
      78.74122893956174,
      79.51947534912904,
      80.30219030335869,
      81.08938110306934,
      81.88105503125999,
      82.67721935322541,
      83.4778813166706,
      84.28304815182372,
      85.09272707154808,
      85.90692527145302,
      86.72564993000343,
      87.54890820862819,
      88.3767072518277,
      89.2090541872801,
      90.04595612594655,
      90.88742016217518,
      91.73345337380438,
      92.58406282226491,
      93.43925555268066,
      94.29903859396902,
      95.16341895893969,
      96.03240364439274,
      96.9059996312159,
      97.78421388448044,
      98.6670533535366,
      99.55452497210776,
)
