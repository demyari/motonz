package nz.motonz

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class RouteTest {
    private val route = Route.parse(File("src/test/resources/thames.json").readText())
    @Test fun coastRoute() {
        assertEquals(1953, route.points.size)
        assertEquals(53942.0, route.length, 200.0)
        assertEquals(4, route.cues.size)
    }
    @Test fun keepTurnUntilPassed() {
        val turn = route.cues[2]
        assertEquals(10, turn.type)
        assertEquals(turn, route.next(turn.at - 11))
        assertEquals(turn, route.next(turn.at))
        assertEquals(route.cues.last(), route.next(turn.at + 1))
    }
    @Test fun clampReplay() {
        assertEquals(route.points.first(), route.point(-5.0))
        assertEquals(route.points.last(), route.point(route.length + 5))
    }
    @Test fun rejectBrokenInput() {
        assertTrue(runCatching { Route.parse("""{"trip":{"status":1}}""") }.isFailure)
    }
    @Test fun accuracyAndTimeout() {
        assertTrue(reliable(500, 6f))
        assertFalse(reliable(6500, 3f))
        assertFalse(reliable(20, 40f))
        assertFalse(reliable(-1, 5f))
    }
    @Test fun recogniseStartAndEnd() {
        assertEquals(0.0, route.match(Point(0.0,0.0),0.0,100.0)!!, 0.01)
        assertEquals(route.length,route.match(route.end.relativeTo(route.origin),route.length-50,100.0)!!,0.01)
    }
    @Test fun rejectJump() {
        assertNull(route.match(route.points.last(),0.0,100.0))
        assertNull(route.match(Point(400.0,500.0),0.0,120.0))
    }
    @Test fun requireConfirmation() {
        val progress = Progress(route)
        val first = route.cues.first()
        assertEquals(first, progress.update(route.point(first.at-11),1000))
        assertEquals(first, progress.update(route.point(first.at+7),2000))
        assertEquals(route.cues[1], progress.update(route.point(first.at+10),3000))
    }
    @Test fun requestOptions() {
        val request = Routing.request(route.origin,route.end,Options(true,true,true))
        assertEquals("motorcycle",request.getString("costing"))
        val o = request.getJSONObject("costing_options").getJSONObject("motorcycle")
        assertTrue(o.getBoolean("exclude_unpaved"))
        assertEquals(0.0,o.getDouble("use_highways"),0.0)
        assertTrue(o.getDouble("use_curvature") > 0.5)
    }
}
