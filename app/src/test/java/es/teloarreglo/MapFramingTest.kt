package es.teloarreglo

import es.teloarreglo.appointments.ArrivalMarker
import es.teloarreglo.appointments.arrivalPoints
import es.teloarreglo.home.distanceMeters
import es.teloarreglo.search.GeoPoint
import es.teloarreglo.search.MAP_CLOSE_ZOOM
import es.teloarreglo.search.mapFrame
import es.teloarreglo.search.around
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Where the maps of the ventana de llegada and of the search point their camera: never left to the map's defaults. */
class MapFramingTest {
    private val home = GeoPoint(43.3637, -5.8520) // C. Uría 40, Oviedo
    private fun frame(vararg points: GeoPoint, anchor: GeoPoint? = home) =
        mapFrame(points.toList(), widthDp = 380f, heightDp = 240f, paddingDp = 48f, minZoom = 8f, anchor = anchor)!!

    /** Width of the visible map in degrees of longitude at [zoom]: 256 dp cover the world at zoom 0. */
    private fun visibleLngSpan(zoom: Float, widthDp: Float = 380f) = 360.0 * widthDp / (256.0 * 2.0.pow(zoom.toDouble()))

    @Test fun pointsAFewMetresApartAreCentredAtTheStreetZoom() {
        // The professional 20–60 m from the address, on its same parallel (as moved with «geo fix» on 30-11-2026).
        for (lng in listOf(-5.8527, -5.8523, -5.8519)) {
            val result = frame(GeoPoint(43.3637, lng), home)
            assertEquals(MAP_CLOSE_ZOOM, result.zoom, 0f)
            assertTrue(distanceMeters(result.center, home) < 40.0)
        }
    }

    @Test fun theSamePointTwiceOrAloneIsCentredAtTheStreetZoom() {
        assertEquals(MAP_CLOSE_ZOOM, frame(home, home).zoom, 0f)
        val alone = frame(home, anchor = null)
        assertEquals(MAP_CLOSE_ZOOM, alone.zoom, 0f)
        assertEquals(home.lat, alone.center.lat, 1e-9)
        assertEquals(home.lng, alone.center.lng, 1e-9)
    }

    @Test fun twoPointsApartAreBothInsideTheFrameWithItsMargin() {
        val professional = GeoPoint(43.3700, -5.8300) // ~1.9 km away
        val result = frame(professional, home)
        assertTrue(result.zoom < MAP_CLOSE_ZOOM && result.zoom > 12f)
        val half = visibleLngSpan(result.zoom, widthDp = 380f - 2 * 48f) / 2
        for (point in listOf(professional, home)) assertTrue(kotlin.math.abs(point.lng - result.center.lng) <= half + 1e-9)
        // One zoom level closer would cut one of them.
        assertTrue(kotlin.math.abs(home.lng - professional.lng) > visibleLngSpan(result.zoom + 1.01f, 380f - 2 * 48f))
    }

    @Test fun aPointImpossiblyFarNeverZoomsOutToTheWorld() {
        // A position at 0,0 next to an address in Oviedo used to frame the whole north of Africa.
        val result = frame(GeoPoint(0.0, 0.0), home)
        assertEquals(8f, result.zoom, 0f)
        assertEquals(home, result.center)
        // Without an anchor the frame stays on the points, at the widest zoom allowed.
        assertEquals(8f, frame(GeoPoint(0.0, 0.0), home, anchor = null).zoom, 0f)
    }

    @Test fun pointsThatAreNotCoordinatesAreLeftOut() {
        val result = frame(GeoPoint(Double.NaN, 0.0), GeoPoint(91.0, 0.0), home)
        assertEquals(MAP_CLOSE_ZOOM, result.zoom, 0f)
        assertEquals(home.lat, result.center.lat, 1e-9)
        assertNull(mapFrame(listOf(GeoPoint(Double.NaN, 0.0)), 380f, 240f, 48f, 8f))
        assertNull(mapFrame(emptyList(), 380f, 240f, 48f, 8f))
    }

    @Test fun aMapNotYetMeasuredStillGetsAFrame() {
        val result = mapFrame(listOf(GeoPoint(43.3700, -5.8300), home), widthDp = 0f, heightDp = 0f, paddingDp = 48f, minZoom = 8f)!!
        assertTrue(result.zoom in 8f..MAP_CLOSE_ZOOM)
    }

    @Test fun theApproximateCircleFitsWhole() {
        val center = GeoPoint(43.40, -5.80)
        val edge = center.around(500)
        assertEquals(4, edge.size)
        for (point in edge) assertEquals(500.0, distanceMeters(center, point), 5.0)
        val result = frame(*edge.toTypedArray(), center, anchor = null)
        assertTrue(result.zoom < 15.5f)
    }

    @Test fun theArrivalMapShowsTheAddressAndTheProfessionalOrItsWholeCircle() {
        val professional = GeoPoint(43.3637, -5.8523)
        assertEquals(listOf(home, professional), arrivalPoints(ArrivalMarker.Exact(professional, 5.0), home))
        assertEquals(listOf(professional), arrivalPoints(ArrivalMarker.Exact(professional, null), null))
        val far = GeoPoint(43.40, -5.80)
        val area = arrivalPoints(ArrivalMarker.Area(far, 500), home)
        assertEquals(listOf(home, far) + far.around(500), area)
        // As on 30-11-2026: the professional 25 m from the address is centred at street level, both on screen.
        val near = mapFrame(arrivalPoints(ArrivalMarker.Exact(professional, 5.0), home), 380f, 240f, 48f, minZoom = 8f, anchor = home)!!
        assertEquals(MAP_CLOSE_ZOOM, near.zoom, 0f)
        assertTrue(distanceMeters(near.center, home) < 15.0)
    }
}
