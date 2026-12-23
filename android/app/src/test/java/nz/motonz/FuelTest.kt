package nz.motonz

import org.junit.Assert.*
import org.junit.Test

class FuelTest {
    private val bike = Bike("Cruiser",250,40,98,Options(true,true,false))

    @Test fun fullTankAndPartialTankDiffer() {
        assertEquals(0,bike.plan(160000.0,250).minimumStops)
        assertEquals(1,bike.plan(160000.0,100).minimumStops)
        assertEquals(60,bike.plan(160000.0,100).usableKm)
    }
    @Test fun exactReserveBoundary() {
        assertEquals(0,bike.plan(210000.0,250).minimumStops)
        assertEquals(1,bike.plan(210000.1,250).minimumStops)
        assertEquals(40,bike.plan(210000.0,250).arrivalWithoutStopKm)
    }
    @Test fun refuelBeforeDeparture() {
        for (remaining in listOf(0,10,40))
            assertTrue(bike.plan(1000.0,remaining).describe().contains("before departure"))
    }
    @Test fun longJourney() {
        assertEquals(2,bike.plan(480000.0,100).minimumStops)
        assertEquals(3,bike.plan(480001.0,100).minimumStops)
    }
    @Test fun invalidRanges() {
        assertThrows(IllegalArgumentException::class.java) { bike.plan(50000.0,251) }
        assertThrows(IllegalArgumentException::class.java) { bike.plan(Double.NaN,120) }
        assertThrows(IllegalArgumentException::class.java) { bike.plan(0.0,-1) }
        assertThrows(IllegalArgumentException::class.java) { bike.copy(reserveKm=250) }
    }
    @Test fun gradeAndPreferencesRoundTrip() {
        val restored = Bike.decode(bike.encode())
        assertEquals(bike,restored)
        assertEquals(98,restored.plan(42000.0,110).grade)
        assertThrows(IllegalArgumentException::class.java) { Bike.decode(org.json.JSONObject(bike.encode()).put("grade",89).toString()) }
    }
    @Test fun independentBikes() {
        val other = Bike("Tourer",340,50,95,Options(false,false,true))
        assertNotEquals(other.id,bike.id)
        assertEquals(95,Bike.decode(other.encode()).grade)
        assertEquals(98,Bike.decode(bike.encode()).grade)
    }
}
