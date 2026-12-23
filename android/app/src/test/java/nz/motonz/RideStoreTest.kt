package nz.motonz

import java.io.File
import java.io.StringWriter
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.*
import org.junit.Assert.*

class RideStoreTest {
    private val dir = Files.createTempDirectory("rides").toFile()
    private val store = RideStore(dir)
    private val route = Route.parse(File("src/test/resources/thames.json").readText())
    private val ride = Ride("Coast & <hills>", route)
    @After fun clean() { dir.deleteRecursively() }

    @Test fun recoverFromDisk() {
        store.save(ride)
        store.checkpoint(ride,5000.0)
        val reopened = RideStore(dir)
        val checkpoint = reopened.current()!!
        assertEquals(ride.id,checkpoint.id)
        val copy = reopened.load(checkpoint.id)
        assertEquals(route.cues,copy.route.cues)
        val progress = Progress(copy.route,checkpoint.distance)
        assertEquals(route.next(5000.0),progress.update(route.point(5000.0),1000))
    }
    @Test fun rejectDamagedData() {
        store.save(ride)
        val file = dir.listFiles()!!.single()
        file.writeText(file.readText().replace("Queen Street","Bad data"))
        assertFalse(store.list().single().valid)
        assertTrue(runCatching { store.load(ride.id) }.isFailure)
        file.writeText("{")
        assertFalse(store.list().single().valid)
        store.delete(ride.id)
        assertTrue(store.list().isEmpty())
    }
    @Test fun noLeftovers() {
        store.save(ride)
        store.checkpoint(ride,10.0)
        store.delete(ride.id)
        assertNull(store.current())
        assertTrue(dir.listFiles()!!.isEmpty())
    }
    @Test fun differentRideCannotClearCheckpoint() {
        val second = Ride("Other",route)
        store.save(ride)
        store.save(second)
        store.checkpoint(ride,100.0)
        store.delete(second.id)
        assertEquals(ride.id, store.current()!!.id)
        store.finish()
        assertNull(store.current())
        assertEquals(1,store.list().size)
    }
    @Test fun exportCompleteTrack() {
        val text = StringWriter().also { ride.writeGpx(it) }.toString()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(text.byteInputStream())
        assertEquals(ride.title,doc.getElementsByTagName("name").item(0).textContent)
        val points = doc.getElementsByTagName("trkpt")
        assertEquals(route.points.size,points.length)
        val last = points.item(points.length-1)
        assertEquals(route.end.lon,last.attributes.getNamedItem("lon").nodeValue.toDouble(),0.000001)
    }
}
