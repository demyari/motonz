package nz.motonz

import org.junit.Test
import org.junit.Assert.*
import java.io.File

class GuidanceTest {
    private val road = Route.parse(File("src/test/resources/thames.json").readText())
    private val ride = Ride("Thames",road,options=Options(true,true,true))
    private fun fix(time: Long, point: Geo = road.origin) = NavFix(point,time,5f,50)
    private val other = Geo(-37.14,175.551)
    private fun detached(nav: Navigator): Long {
        assertNull(nav.update(fix(1000,other),1000))
        assertNull(nav.update(fix(4000,other),4000))
        return nav.update(fix(6000,other),6000)!!
    }
    @Test fun noNetworkWithoutConsent() {
        val nav = Navigator(ride,0.0,false)
        for (i in 1L..70L) assertNull(nav.update(fix(i*1000,other),i*1000))
        assertNull(nav.state.cue)
    }
    @Test fun ignoreReplyAfterRejoining() {
        val nav = Navigator(ride,0.0,true)
        val token = detached(nav)
        nav.update(fix(7000),7000)
        assertFalse(nav.replace(token,road,7000))
        assertSame(ride,nav.state.ride)
        assertNotNull(nav.state.cue)
    }
    @Test fun noSwitchAfterSignalLoss() {
        val nav = Navigator(ride,0.0,true)
        val token = detached(nav)
        nav.pause("GPS lost")
        assertFalse(nav.replace(token,road,8000))
        assertNull(nav.state.cue)
    }
    @Test fun oldAndLowQualityFixes() {
        val nav = Navigator(ride,0.0,true)
        nav.update(fix(7000),7000)
        nav.update(fix(5000,other),7000)
        assertNotNull(nav.state.cue)
        nav.update(fix(8000).copy(accuracy=75f),8000)
        assertNull(nav.state.cue)
        nav.update(fix(10000),17000)
        assertNull(nav.state.cue)
    }
    @Test fun staleReplyRejected() {
        val nav = Navigator(ride,0.0,true)
        val token = detached(nav)
        assertFalse(nav.replace(token,road,13000))
        assertNull(nav.state.cue)
    }
    @Test fun rejectRouteThatMissesRider() {
        val nav = Navigator(ride,0.0,true)
        assertFalse(nav.replace(detached(nav),road,6500))
        assertNull(nav.state.cue)
        assertSame(ride,nav.state.ride)
    }
    @Test fun safeReplacementKeepsPreferencesAndSavedRide() {
        val nav = Navigator(ride,10000.0,true)
        val token = listOf(1000L,4000L,7000L).map { nav.update(fix(it),it) }.last()!!
        assertTrue(nav.replace(token,road,7500))
        assertNotEquals(ride.id,nav.state.ride.id)
        assertEquals(ride.options,nav.state.ride.options)
        assertEquals(0.0,nav.state.distance,0.1)
        assertFalse(nav.replace(token,road,7600))
    }
    @Test fun debounceAndCooldown() {
        val nav = Navigator(ride,0.0,true)
        val first = detached(nav)
        assertFalse(nav.replace(first,null,6000))
        for (t in 11000L..46000L step 5000L) assertNull(nav.update(fix(t,other),t))
        assertNull(nav.update(fix(50000,other),50000))
        assertNotNull(nav.update(fix(51000,other),51000))
        assertNull(nav.update(fix(55000,other),55000))
    }
    @Test fun gapBetweenFixesResetsDeviation() {
        val nav = Navigator(ride,0.0,true)
        for (t in listOf(1000L,3000L,10000L,13000L)) assertNull(nav.update(fix(t,other),t))
        assertNotNull(nav.update(fix(15000L,other),15000L))
    }
    @Test fun differentDestinationIsRejected() {
        val nav = Navigator(ride,10000.0,true)
        val token = listOf(1000L,4000L,7000L).map { nav.update(fix(it),it) }.last()!!
        val wrong = Route(road.source,road.origin,other,road.points,road.metres,road.cues)
        assertFalse(nav.replace(token,wrong,7400))
        assertSame(ride,nav.state.ride)
        assertNull(nav.state.cue)
    }
    @Test fun savedPreferencesSurviveRestart() {
        val dir = java.nio.file.Files.createTempDirectory("rider").toFile()
        try {
            RideStore(dir).save(ride)
            assertEquals(ride.options,RideStore(dir).load(ride.id).options)
        } finally { dir.deleteRecursively() }
    }
    @Test fun speechOncePerStage() {
        val voice = Announcer()
        val cue = Cue(500.0,"Turn left",15)
        val state = Guidance(ride,250.0,cue)
        assertNull(voice.prompt(state.copy(distance=100.0)))
        assertEquals("In 250 metres. Turn left",voice.prompt(state))
        assertNull(voice.prompt(state))
        assertEquals("Turn left",voice.prompt(state.copy(distance=458.0)))
        assertNull(voice.prompt(state.copy(distance=449.0)))
        assertNull(voice.prompt(state.copy(distance=512.0)))
        assertNull(voice.prompt(state.copy(cue=null)))
    }
}
