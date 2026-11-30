package es.teloarreglo.search

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sinh
import kotlin.math.tan

/** Where a map points its camera. */
data class MapFrame(val center: GeoPoint, val zoom: Float)

/** Street level: the closest a frame gets, also for points a few metres apart or a single point. */
const val MAP_CLOSE_ZOOM = 17f

/** Side of the world in dp at zoom 0 (Google Maps tiles). */
private const val WORLD_DP = 256.0
/** Web Mercator has no poles. */
private const val MERCATOR_MAX_LAT = 85.0

/**
 * The camera that shows every one of [points] inside a map of [widthDp] x [heightDp] with [paddingDp] free on each
 * side, computed here instead of asking the map to fit some bounds: with points a few metres apart, a single point
 * or a map not yet measured, that request could fail or leave the camera on a view of the world (30-11-2026).
 *
 * The zoom never passes [maxZoom] (points very close are centred at street level) and never goes below [minZoom]: if
 * the points do not fit even there, the frame is [anchor] (or their centre) at [minZoom]. Points that are not
 * coordinates are left out; null only when none is left.
 */
fun mapFrame(points: List<GeoPoint>, widthDp: Float, heightDp: Float, paddingDp: Float, minZoom: Float,
    maxZoom: Float = MAP_CLOSE_ZOOM, anchor: GeoPoint? = null): MapFrame? {
    val usable = points.filter { it.valid && it.lat in -MERCATOR_MAX_LAT..MERCATOR_MAX_LAT }
    if (usable.isEmpty()) return null
    val xs = usable.map { (it.lng + 180.0) / 360.0 }
    val ys = usable.map { mercatorY(it.lat) }
    val center = GeoPoint(latitudeOf((ys.min() + ys.max()) / 2), ((xs.min() + xs.max()) / 2) * 360.0 - 180.0)
    val fit = minOf(fitZoom(xs.max() - xs.min(), widthDp, paddingDp), fitZoom(ys.max() - ys.min(), heightDp, paddingDp))
    if (fit < minZoom) return MapFrame(anchor?.takeIf { it.valid } ?: center, minZoom)
    // Tenths of a level, rounded down: everything still fits and a jitter of centimetres does not move the camera.
    val zoom = (floor(minOf(fit, maxZoom.toDouble()) * 10) / 10).toFloat().coerceIn(minZoom, maxZoom)
    return MapFrame(center, zoom)
}

/** The four points [radiusMeters] north, south, east and west of this one: what a frame needs to show its circle. */
fun GeoPoint.around(radiusMeters: Int): List<GeoPoint> {
    val dLat = radiusMeters / 111_320.0
    val dLng = radiusMeters / (111_320.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.01))
    return listOf(GeoPoint(lat + dLat, lng), GeoPoint(lat - dLat, lng), GeoPoint(lat, lng + dLng), GeoPoint(lat, lng - dLng))
}

/** The zoom at which [span] (a fraction of the world) fills the side left by the padding; infinite for no span. */
private fun fitZoom(span: Double, sideDp: Float, paddingDp: Float): Double {
    // A map not measured yet counts as one tile; a padding larger than the map never leaves less than half of it.
    val side = if (sideDp > 0f) sideDp.toDouble() else WORLD_DP
    val free = maxOf(side - 2 * paddingDp, side / 2)
    return if (span <= 0.0) Double.POSITIVE_INFINITY else log2(free / (WORLD_DP * span))
}

private fun mercatorY(lat: Double): Double {
    val radians = Math.toRadians(lat)
    return (1 - ln(tan(radians) + 1 / cos(radians)) / PI) / 2
}

private fun latitudeOf(y: Double): Double = Math.toDegrees(atan(sinh(PI * (1 - 2 * y))))
