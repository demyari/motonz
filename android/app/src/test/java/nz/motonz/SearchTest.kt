package nz.motonz

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class SearchTest {
    private val here=Geo(-37.2,174.90)
    private fun withPack(check:(Atlas)->Unit){
        val file=File("src/main/assets/nz.zip")
        assumeTrue("Generate the map with tools/make_map.sh",file.exists())
        Atlas(file).use(check)
    }
    @Test fun normalisation(){
        assertEquals("hunua falls",folded("Hūnua Falls"))
        assertEquals("taupo",folded("Taupō"))
    }
    @Test fun searchWithoutGps()=withPack { m->
        assertEquals("Pukekohe",m.lookup("pukekohe",here).first().title)
        assertEquals("Hūnua",m.lookup("hunua",here).first().title)
        assertEquals("Ramarama",m.lookup("ramarama",here).first().title)
        assertTrue(m.lookup("Queen St Auckland",here).any { it.kind=="street" && it.title=="Queen Street" })
        assertTrue(m.lookup("296A Dominion Road",here).any{it.kind=="address"})
    }
    @Test fun businessesAndCategories()=withPack { m->
        assertTrue(m.lookup("BP Bombay",here).any {it.kind=="fuel"})
        assertTrue(m.lookup("Pukekohe Hill",here).any {it.kind=="viewpoint"})
        for(cat in listOf("fuel","viewpoint","cafe")){
            val rows=m.lookup("",here,cat)
            assertTrue(rows.isNotEmpty())
            assertTrue(rows.all {it.kind==cat})
            assertTrue(rows.zipWithNext().all{(a,b)->a.geo.distance(here)<=b.geo.distance(here)})
        }
    }
    @Test fun routeFromSearchResults()=withPack { m->
        val o=Options(false,false,true,offline=true)
        val start=m.routePlace(m.lookup("Pukekohe",here).first(),o)
        val end=m.routePlace(m.lookup("Hamilton",here).first(),o)
        assertTrue(m.route(start,end,o,emptyList()).length in 70000.0..100000.0)
    }
    @Test fun featuredRoutes()=withPack{m->
        for(i in 0..4){
            val r=Route.parse(m.data("ride$i")!!.bufferedReader().use{it.readText()})
            assertTrue(r.length>30000)
            assertTrue(r.cues.isNotEmpty())
        }
    }
}
