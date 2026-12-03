// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.geo

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One line of Peter Bird's PB2002 plate-boundary model (Bird 2003, G-cubed, doi:10.1029/2001GC000252), as
 * converted to GeoJSON by Hugo Ahlenius / Nordpil (github.com/fraxen/tectonicplates, ODC-By 1.0). [plateA] and
 * [plateB] are PB2002's two-letter plate codes; [subduction] is true where PB2002 marks one plate sinking
 * under the other.
 */
data class PlateBoundary(
    val name: String,
    val plateA: String,
    val plateB: String,
    val subduction: Boolean,
    val points: List<LatLon>,
)

/** One dot of a drawn boundary line. */
data class BoundaryDot(val lat: Double, val lon: Double, val subduction: Boolean)

/** The boundary nearest to a point, and how far away it is along the surface. */
data class NearestBoundary(val boundary: PlateBoundary, val distanceKm: Double)

/**
 * A small reader for the PB2002 boundaries GeoJSON (a FeatureCollection of LineStrings with properties Name,
 * PlateA, PlateB and Type, where Type is "subduction" or empty). No JSON library: the file's structure is
 * fixed and simple, and this keeps the parser testable on the plain JVM. Exact repeats (some lines that cross
 * the date line appear twice) are kept once. Pure Kotlin, unit tested.
 */
object PlateGeoJson {
    private val FEATURE = Regex("\"type\"\\s*:\\s*\"Feature\"")
    private val COORDINATES = Regex("\"coordinates\"\\s*:")
    private val PAIR = Regex("\\[\\s*(-?[0-9][0-9.eE+-]*)\\s*,\\s*(-?[0-9][0-9.eE+-]*)\\s*(?:,\\s*-?[0-9][0-9.eE+-]*\\s*)?\\]")

    private fun field(key: String) = Regex("\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val NAME = field("Name")
    private val PLATE_A = field("PlateA")
    private val PLATE_B = field("PlateB")
    private val TYPE = field("Type")

    fun parse(text: String): List<PlateBoundary> {
        val out = ArrayList<PlateBoundary>()
        val seen = HashSet<String>()
        // Each chunk after a "type": "Feature" marker holds one feature's properties and geometry.
        for (chunk in text.split(FEATURE).drop(1)) {
            val c = COORDINATES.find(chunk) ?: continue
            val pts = PAIR.findAll(chunk, c.range.last).mapNotNull { m ->
                val lon = m.groupValues[1].toDoubleOrNull()
                val lat = m.groupValues[2].toDoubleOrNull()
                if (lon == null || lat == null || abs(lat) > 90.0 || abs(lon) > 180.0) null else LatLon(lat, lon)
            }.toList()
            if (pts.size < 2) continue
            val name = unescape(NAME.find(chunk)?.groupValues?.get(1) ?: "")
            val a = unescape(PLATE_A.find(chunk)?.groupValues?.get(1) ?: "")
            val b = unescape(PLATE_B.find(chunk)?.groupValues?.get(1) ?: "")
            val sub = (TYPE.find(chunk)?.groupValues?.get(1) ?: "").equals("subduction", ignoreCase = true)
            val key = "$name|${pts.size}|${pts.first()}|${pts.last()}"
            if (!seen.add(key)) continue
            out += PlateBoundary(name, a, b, sub, pts)
        }
        return out
    }

    internal fun unescape(s: String): String = s.replace("\\/", "/").replace("\\\\", "\\").replace("\\\"", "\"")
}

/** Plate-boundary geometry on a spherical Earth: dots along the lines and the nearest boundary to a point. */
object Plates {
    /** Spacing of the drawn boundary dots, in degrees of arc (about 83 km). */
    const val DOT_STEP_DEG = 0.75

    /** PB2002's 52 plates (Bird 2003, table 1), by two-letter code. */
    val NAMES: Map<String, String> = mapOf(
        "AF" to "Africa", "AM" to "Amur", "AN" to "Antarctica", "AP" to "Altiplano", "AR" to "Arabia", "AS" to "Aegean Sea",
        "AT" to "Anatolia", "AU" to "Australia", "BH" to "Birds Head", "BR" to "Balmoral Reef", "BS" to "Banda Sea",
        "BU" to "Burma", "CA" to "Caribbean", "CL" to "Caroline", "CO" to "Cocos", "CR" to "Conway Reef",
        "EA" to "Easter", "EU" to "Eurasia", "FT" to "Futuna", "GP" to "Galapagos", "IN" to "India",
        "JF" to "Juan de Fuca", "JZ" to "Juan Fernandez", "KE" to "Kermadec", "MA" to "Mariana", "MN" to "Manus",
        "MO" to "Maoke", "MS" to "Molucca Sea", "NA" to "North America", "NB" to "North Bismarck",
        "ND" to "North Andes", "NH" to "New Hebrides", "NI" to "Niuafo'ou", "NZ" to "Nazca", "OK" to "Okhotsk",
        "ON" to "Okinawa", "PA" to "Pacific", "PM" to "Panama", "PS" to "Philippine Sea", "RI" to "Rivera",
        "SA" to "South America", "SB" to "South Bismarck", "SC" to "Scotia", "SL" to "Shetland", "SO" to "Somalia",
        "SS" to "Solomon Sea", "SU" to "Sunda", "SW" to "Sandwich", "TI" to "Timor", "TO" to "Tonga",
        "WL" to "Woodlark", "YA" to "Yangtze",
    )

    fun plateName(code: String): String = NAMES[code.uppercase()] ?: code

    /** "the Pacific and Australia plates" for a boundary. */
    fun describe(b: PlateBoundary): String = "the ${plateName(b.plateA)} and ${plateName(b.plateB)} plates"

    /** Unit vector of a latitude/longitude (any right-handed frame; only angles between vectors are used). */
    fun unit(p: LatLon): DoubleArray {
        val phi = Math.toRadians(p.lat)
        val lam = Math.toRadians(p.lon)
        return doubleArrayOf(cos(phi) * cos(lam), cos(phi) * sin(lam), sin(phi))
    }

    private fun toLatLon(v: DoubleArray): LatLon {
        val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        return LatLon(Math.toDegrees(asin((v[2] / n).coerceIn(-1.0, 1.0))), Math.toDegrees(atan2(v[1], v[0])))
    }

    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )

    private fun norm(a: DoubleArray) = sqrt(dot(a, a))

    /** Angle between two unit vectors, radians (stable for tiny and near-antipodal angles). */
    fun angle(a: DoubleArray, b: DoubleArray): Double = atan2(norm(cross(a, b)), dot(a, b))

    /** The point a fraction [t] of the way from [a] to [b] along the great circle (unit vectors). */
    private fun slerp(a: DoubleArray, b: DoubleArray, t: Double): DoubleArray {
        val th = angle(a, b)
        if (th < 1e-9) return a.copyOf()
        val s = sin(th)
        val wa = sin((1 - t) * th) / s
        val wb = sin(t * th) / s
        return doubleArrayOf(wa * a[0] + wb * b[0], wa * a[1] + wb * b[1], wa * a[2] + wb * b[2])
    }

    /** Length of a boundary line along the surface, km. */
    fun lengthKm(b: PlateBoundary): Double {
        var sum = 0.0
        for (i in 1 until b.points.size) sum += angle(unit(b.points[i - 1]), unit(b.points[i]))
        return sum * GlobeMath.EARTH_RADIUS_KM
    }

    /**
     * Dots spaced evenly every [stepDeg] of arc along each boundary line (the spacing carries over from one
     * vertex to the next, so short segments do not crowd the dots), starting at each line's first point.
     */
    fun dots(boundaries: List<PlateBoundary>, stepDeg: Double = DOT_STEP_DEG): List<BoundaryDot> {
        require(stepDeg > 0.0)
        val step = Math.toRadians(stepDeg)
        val out = ArrayList<BoundaryDot>()
        for (b in boundaries) {
            val first = b.points.first()
            out += BoundaryDot(first.lat, first.lon, b.subduction)
            var carry = 0.0 // arc from the last dot to the start of the current segment
            for (i in 1 until b.points.size) {
                val u = unit(b.points[i - 1])
                val v = unit(b.points[i])
                val len = angle(u, v)
                var s = step - carry
                while (s <= len + 1e-12) {
                    val p = toLatLon(slerp(u, v, if (len > 0) s / len else 0.0))
                    out += BoundaryDot(p.lat, p.lon, b.subduction)
                    s += step
                }
                carry = len - (s - step)
            }
        }
        return out
    }

    /** Shortest surface distance (radians) from [p] to the great-circle arc from [a] to [b] (unit vectors). */
    fun arcDistance(p: DoubleArray, a: DoubleArray, b: DoubleArray): Double {
        val n = cross(a, b)
        val nn = norm(n)
        if (nn < 1e-12) return angle(p, a)
        val nu = doubleArrayOf(n[0] / nn, n[1] / nn, n[2] / nn)
        val off = dot(p, nu)
        // Foot of the perpendicular on the great circle; is it between a and b?
        val f = doubleArrayOf(p[0] - off * nu[0], p[1] - off * nu[1], p[2] - off * nu[2])
        if (norm(f) > 1e-12 && dot(cross(a, f), nu) >= 0.0 && dot(cross(f, b), nu) >= 0.0) {
            return asin(abs(off).coerceAtMost(1.0))
        }
        return minOf(angle(p, a), angle(p, b))
    }

    /**
     * The quake card's line: "120 km from the boundary between the Pacific and Australia plates, where one
     * sinks under the other." (or "On the boundary ..." within 10 km).
     */
    fun cardLine(n: NearestBoundary): String {
        val between = describe(n.boundary)
        val where = if (n.boundary.subduction) ", where one sinks under the other" else ""
        return if (n.distanceKm < 10.0) {
            "On the boundary between $between$where."
        } else {
            String.format(java.util.Locale.US, "%,.0f km from the boundary between %s%s.", n.distanceKm, between, where)
        }
    }

    /** The nearest boundary to [p] and its distance in km, or null when there are no boundaries. */
    fun nearest(p: LatLon, boundaries: List<PlateBoundary>): NearestBoundary? {
        val q = unit(p)
        var best: PlateBoundary? = null
        var bestRad = Double.MAX_VALUE
        for (b in boundaries) {
            var prev = unit(b.points[0])
            for (i in 1 until b.points.size) {
                val cur = unit(b.points[i])
                val d = arcDistance(q, prev, cur)
                if (d < bestRad) {
                    bestRad = d
                    best = b
                }
                prev = cur
            }
        }
        return best?.let { NearestBoundary(it, bestRad * GlobeMath.EARTH_RADIUS_KM) }
    }
}
