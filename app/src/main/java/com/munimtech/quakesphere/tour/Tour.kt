// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
package com.munimtech.quakesphere.tour

import com.munimtech.quakesphere.data.Catalog
import com.munimtech.quakesphere.data.Quake
import com.munimtech.quakesphere.geo.CrossSection
import com.munimtech.quakesphere.geo.DipFit
import com.munimtech.quakesphere.geo.GlobeMath
import com.munimtech.quakesphere.geo.LatLon
import com.munimtech.quakesphere.geo.NearestBoundary
import com.munimtech.quakesphere.geo.PlateBoundary
import com.munimtech.quakesphere.geo.Plates
import com.munimtech.quakesphere.geo.SectionMath
import com.munimtech.quakesphere.geo.SectionPoint
import com.munimtech.quakesphere.geo.Sections
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One stop of the guided tour: a caption plus what the globe should do while it is shown. Pure data, so the
 * script can be built and checked on the JVM; the UI applies it (GlobeScreen.showTourStep).
 */
data class TourStep(
    val id: String,
    val title: String,
    val body: String,
    val seconds: Double,
    /** Quake to select (halo and floating label); null keeps the selection unless [clearSelection]. */
    val select: Quake? = null,
    val clearSelection: Boolean = false,
    /** Turn the globe so this surface point faces the viewer. */
    val face: LatLon? = null,
    /** Cross-section to open (the window turns the globe to the slice by itself). */
    val section: CrossSection? = null,
    /** Depth stretch to set (1 = true scale). */
    val stretch: Float? = null,
    /** Start the 2000-to-now replay (with its sound) from the beginning. */
    val startReplay: Boolean = false,
    val spin: Boolean? = null,
) {
    override fun equals(other: Any?): Boolean = other is TourStep && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

/** What a slice through the catalogue shows: how many quakes, the deepest, and the fitted dip. */
data class SliceSummary(val section: CrossSection, val count: Int, val deepestKm: Double, val fit: DipFit?) {
    /** "towards the west", or null when there are too few deep quakes to fit a line. */
    fun dipWords(): String? = fit?.let { "towards the " + SectionMath.dipDirection(section, it) }
}

/** The quake farthest from any plate boundary, and that boundary. */
data class FarQuake(val quake: Quake, val nearest: NearestBoundary)

/**
 * Builds the guided tour from the catalogue itself, so every number in a caption is the app's own data and
 * the tour adapts when the catalogue changes. Stops whose data is missing are left out. About 100 seconds.
 */
object TourScript {
    /** Quakes within this distance (km) of the Japan stop's centre count as "here" for the Japan caption. */
    const val JAPAN_RADIUS_KM = 600.0
    val JAPAN_CENTRE = LatLon(40.0, 143.0)

    /** The "far from any plate edge" stop is shown only when its quake is at least this far (km) from a boundary. */
    const val FAR_MIN_KM = 500.0

    /** How many quakes the quick nearest-dot pass hands on to the exact boundary distance. */
    const val FAR_SHORTLIST = 12

    private val DAY: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US).withZone(ZoneOffset.UTC)

    /**
     * [minMag] is the smallest magnitude the globe and the slice window show, so slice counts in the captions
     * match what the user sees. [plates] are the PB2002 boundaries; without them the "far from any plate edge"
     * stop is left out.
     */
    fun build(catalog: Catalog, minMag: Double = 6.0, plates: List<PlateBoundary> = emptyList()): List<TourStep> {
        val steps = ArrayList<TourStep>()
        val quakes = catalog.quakes
        if (quakes.isEmpty()) return steps
        val y0 = yearOf(catalog.startMillis)
        val y1 = yearOf(catalog.endMillis)

        // 1. Orientation.
        steps += TourStep(
            id = "welcome",
            title = "Every big earthquake since $y0",
            body = String.format(
                Locale.US,
                "This Earth holds the %,d earthquakes of magnitude 6 or more recorded from %d to %d. Each dot " +
                    "sits at its true place and depth; depth is stretched three times so you can see inside.",
                quakes.size, y0, y1,
            ) + shownWords(quakes, minMag),
            seconds = 11.0,
            clearSelection = true,
            stretch = 3.0f,
            spin = true,
        )

        // 2. Most are shallow, but not all.
        val shallow = quakes.count { it.depthKm < 70.0 }
        val deep = quakes.count { it.depthKm >= 300.0 }
        steps += TourStep(
            id = "depths",
            title = "Most quakes are shallow",
            body = String.format(
                Locale.US,
                "%d%% of them broke less than 70 km down, in brittle rock. Yet %,d struck deeper than 300 km, " +
                    "where rock is hot enough to flow. Those blue dots never scatter at random: they all lie in " +
                    "plates sinking into the mantle.",
                percent(shallow, quakes.size), deep,
            ),
            seconds = 11.0,
            spin = true,
        )

        // 3. The largest (ties named together).
        val top = catalog.largest!!
        val tied = quakes.filter { it.mag == top.mag }
        val energy = energyVsM7(top.mag)
        val energyWords = if (energy >= 2.0) " A magnitude ${fmt1(top.mag)} releases about ${roundWords(energy)} times the energy of a magnitude 7." else ""
        steps += TourStep(
            id = "largest",
            title = "The largest",
            body = if (tied.size >= 2) {
                "Two quakes tie for the top at magnitude ${fmt1(top.mag)}: ${placeOf(tied[0])} on ${day(tied[0])}, " +
                    "and ${placeOf(tied[1])} on ${day(tied[1])}.$energyWords"
            } else {
                "Magnitude ${fmt1(top.mag)}, ${placeOf(top)}, on ${day(top)}, ${top.depthKm.roundToInt()} km down.$energyWords"
            },
            seconds = 11.0,
            select = top,
            face = LatLon(top.lat, top.lon),
            spin = false,
        )

        // 4. Tonga: the classic sinking plate, sliced open.
        Sections.named("Tonga-Fiji")?.let { s ->
            val sum = summarise(catalog, s, minMag)
            if (sum.count >= 10) {
                val dip = sum.fit?.let { f ->
                    " Below 70 km they fit a sheet dipping about ${f.dipDeg.roundToInt()}° ${sum.dipWords()}: the Pacific plate, " +
                        "sinking under Fiji."
                } ?: ""
                steps += TourStep(
                    id = "tonga",
                    title = "Slice open a sinking plate",
                    body = "This window slices through Tonga at true scale. It holds ${sum.count} quakes within 150 km of the cut, " +
                        "the deepest ${sum.deepestKm.roundToInt()} km down.$dip",
                    seconds = 14.0,
                    clearSelection = true,
                    section = s,
                    spin = false,
                )
            }
        }

        // 5. The deepest.
        val deepest = catalog.deepest!!
        val where660 = when {
            deepest.depthKm > GlobeMath.D660_KM -> ", below the 660 km boundary, where earthquakes almost never happen"
            deepest.depthKm >= 600.0 -> ", just above the 660 km boundary; below it, earthquakes all but stop"
            else -> ""
        }
        steps += TourStep(
            id = "deepest",
            title = "The deepest",
            body = "Magnitude ${fmt1(deepest.mag)}, ${placeOf(deepest)}, on ${day(deepest)}: " +
                "${deepest.depthKm.roundToInt()} km down$where660. How rock can break at this pressure is still debated.",
            seconds = 11.0,
            select = deepest,
            face = LatLon(deepest.lat, deepest.lon),
            spin = false,
        )

        // 6. Japan: the same plate, diving the other way, and its giant.
        Sections.named("Japan-Kurils")?.let { s ->
            val sum = summarise(catalog, s, minMag)
            val giant = quakes.filter { SectionMath.distanceKm(LatLon(it.lat, it.lon), JAPAN_CENTRE) <= JAPAN_RADIUS_KM }
                .maxByOrNull { it.mag }
            if (giant != null) {
                val dip = sum.dipWords()?.let { " Here the Pacific plate dives $it, under Japan." } ?: ""
                val depthWords = if (giant.depthKm < 70.0) {
                    "only ${giant.depthKm.roundToInt()} km down, where the two plates lock together"
                } else {
                    "${giant.depthKm.roundToInt()} km down"
                }
                steps += TourStep(
                    id = "japan",
                    title = "Japan",
                    body = "The biggest quake near northern Japan was magnitude ${fmt1(giant.mag)}, ${placeOf(giant)}, on " +
                        "${day(giant)}, $depthWords.$dip",
                    seconds = 12.0,
                    select = giant,
                    section = s,
                    spin = false,
                )
            }
        }

        // 7. Far from any plate edge: the exception that shows the rule.
        farthestFromBoundaries(quakes.filter { it.mag >= minMag }, plates)?.let { far ->
            if (far.nearest.distanceKm >= FAR_MIN_KM) {
                val q = far.quake
                val why = if (q.place.contains("Hawaii", ignoreCase = true)) {
                    " Hawaii sits in the middle of the Pacific plate, over a hotspot: its big quakes come from the " +
                        "weight and movement of its own volcanoes."
                } else {
                    " Quakes inside a plate are rarer, and what sets them off differs from place to place."
                }
                steps += TourStep(
                    id = "far",
                    title = "Far from any plate edge",
                    body = String.format(
                        Locale.US,
                        "Most big quakes strike where plates meet. This one did not: magnitude %s, %s, on %s, " +
                            "%,.0f km from the nearest plate boundary.",
                        fmt1(q.mag), placeOf(q), day(q), far.nearest.distanceKm,
                    ) + why,
                    seconds = 11.0,
                    select = q,
                    face = LatLon(q.lat, q.lon),
                    spin = false,
                )
            }
        }

        // 8. The replay, with sound.
        val m7 = quakes.count { it.mag >= 7.0 }
        steps += TourStep(
            id = "replay",
            title = "$y0 to $y1 in 45 seconds",
            body = String.format(
                Locale.US,
                "Watch the quakes arrive. Each of the %,d quakes of magnitude 7 or more rings from where it struck: " +
                    "high notes are shallow, low notes deep. The slice fills in as the years pass.",
                m7,
            ),
            seconds = 13.0,
            clearSelection = true,
            startReplay = true,
            spin = true,
        )

        // 9. Hand back to the user (the replay keeps playing).
        steps += TourStep(
            id = "yours",
            title = "Now it's yours",
            body = "Tap any dot to read about it. Pick another plate to slice, or draw your own slice through two quakes. " +
                "Live shows the past seven days. Grab the base to turn the Earth.",
            seconds = 8.0,
            spin = true,
        )
        return steps
    }

    /**
     * Said after the welcome when the magnitude filter hides part of the catalogue, so the tour's opening numbers
     * match the dots on show (the app opens at M6.3+). Empty at M6.0, where every quake is shown.
     */
    fun shownWords(quakes: List<Quake>, minMag: Double): String {
        if (minMag <= 6.0 + 1e-6) return ""
        val shown = quakes.count { it.mag >= minMag }
        if (shown == quakes.size) return ""
        return String.format(
            Locale.US,
            " Now the %,d of magnitude %.1f or more are on show; lower the magnitude slider to see them all.",
            shown, minMag,
        )
    }

    fun summarise(catalog: Catalog, s: CrossSection, minMag: Double): SliceSummary {
        val pts: List<SectionPoint> = SectionMath.select(s, catalog.lats, catalog.lons, catalog.depths)
            .filter { catalog.mags[it.index] >= minMag }
        return SliceSummary(s, pts.size, pts.maxOfOrNull { it.depthKm } ?: 0.0, SectionMath.fitDip(pts))
    }

    /**
     * The quake farthest from any boundary line. A quick pass ranks every quake by its distance to the nearest
     * boundary dot (dots lie on the lines, at most half a dot spacing, about 42 km, from any point of them); the
     * [shortlist] farthest then get the exact distance. The answer is the true farthest quake or one within
     * half a dot spacing of it. About 4,000 quakes x 3,000 dots: tens of milliseconds, once per tour.
     */
    fun farthestFromBoundaries(quakes: List<Quake>, plates: List<PlateBoundary>, shortlist: Int = FAR_SHORTLIST): FarQuake? {
        if (quakes.isEmpty() || plates.isEmpty()) return null
        val dots = Plates.dots(plates).map { Plates.unit(LatLon(it.lat, it.lon)) }
        if (dots.isEmpty()) return null
        // Cosine of the angle to the nearest dot: the smaller, the farther.
        val nearestCos = DoubleArray(quakes.size)
        for (i in quakes.indices) {
            val u = Plates.unit(LatLon(quakes[i].lat, quakes[i].lon))
            var best = -2.0
            for (d in dots) {
                val c = u[0] * d[0] + u[1] * d[1] + u[2] * d[2]
                if (c > best) best = c
            }
            nearestCos[i] = best
        }
        return quakes.indices.sortedBy { nearestCos[it] }.take(shortlist.coerceAtLeast(1))
            .mapNotNull { i -> Plates.nearest(LatLon(quakes[i].lat, quakes[i].lon), plates)?.let { FarQuake(quakes[i], it) } }
            .maxByOrNull { it.nearest.distanceKm }
    }

    fun totalSeconds(steps: List<TourStep>): Double = steps.sumOf { it.seconds }

    /** Energy released relative to a magnitude 7 (radiated energy grows 10^1.5 per magnitude unit). */
    fun energyVsM7(mag: Double): Double = 10.0.pow(1.5 * (mag - 7.0))

    /** Rounds to two significant figures with thousands separators: 1412.5 -> "1,400". */
    fun roundWords(x: Double): String {
        if (x < 10.0) return String.format(Locale.US, "%.0f", x)
        val p = 10.0.pow(floor(log10(x)) - 1)
        return String.format(Locale.US, "%,.0f", Math.round(x / p) * p)
    }

    internal fun percent(part: Int, whole: Int): Int = if (whole == 0) 0 else Math.round(100.0 * part / whole).toInt()

    internal fun placeOf(q: Quake): String = q.place.trim().ifEmpty { "in an unnamed region" }

    internal fun day(q: Quake): String = DAY.format(Instant.ofEpochMilli(q.timeMillis))

    internal fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)

    private fun yearOf(millis: Long): Int = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).year
}

/**
 * Plays a tour: advances through the steps on a clock, with next/previous/stop. Holds no SDK or Compose
 * types; the UI calls [tick] from its animation loop and applies whatever step it returns.
 */
class TourPlayer(private val steps: List<TourStep>) {
    var index = -1
        private set
    private var elapsed = 0.0

    val running: Boolean get() = index in steps.indices
    val current: TourStep? get() = steps.getOrNull(index)
    val size: Int get() = steps.size

    /** Starts from the first step and returns it (null for an empty tour). */
    fun start(): TourStep? = jump(0)

    fun stop() {
        index = -1
        elapsed = 0.0
    }

    fun next(): TourStep? = if (running) jump(index + 1) else null

    fun previous(): TourStep? = if (running) jump((index - 1).coerceAtLeast(0)) else null

    /** Advances the clock; returns the new step when one begins, otherwise null. Ends after the last step. */
    fun tick(dt: Double): TourStep? {
        val s = current ?: return null
        elapsed += dt
        if (elapsed < s.seconds) return null
        return jump(index + 1)
    }

    /** Fraction of the current step already shown, 0..1. */
    fun progress(): Double = current?.let { (elapsed / it.seconds).coerceIn(0.0, 1.0) } ?: 0.0

    private fun jump(i: Int): TourStep? {
        elapsed = 0.0
        if (i !in steps.indices) {
            index = -1
            return null
        }
        index = i
        return steps[i]
    }
}
