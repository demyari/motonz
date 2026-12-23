package nz.motonz

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

data class Ride(val title: String, val route: Route, val id: String = UUID.randomUUID().toString(),
                val options: Options = Options(false,false,true))
data class Saved(val id: String, val title: String, val valid: Boolean)
data class Checkpoint(val id: String, val distance: Double)

class RideStore(private val dir: File) {
    private val resume = File(dir,"resume")
    private fun file(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(dir,"$id.route")
    }
    private fun write(target: File, text: String) {
        check(dir.isDirectory || dir.mkdirs())
        val temp = File.createTempFile("ride", ".tmp",dir)
        try {
            FileOutputStream(temp).use { it.write(text.toByteArray()); it.fd.sync() }
            Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { temp.delete() }
    }
    private fun checksum(raw: String) = MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
    fun save(ride: Ride) {
        val text = JSONObject().put("title",ride.title).put("route",ride.route.source)
            .put("bends",ride.options.bends).put("avoidHighways",ride.options.avoidHighways)
            .put("style",ride.options.style.name).put("offline",ride.options.offline).put("sealed",ride.options.sealed).put("checksum",checksum(ride.route.source)).put("version",1).toString()
        write(file(ride.id),text)
        check(load(ride.id).route.source == ride.route.source)
    }
    fun load(id: String): Ride {
        val stored = JSONObject(file(id).readText())
        require(stored.getInt("version") == 1)
        val raw = stored.getString("route")
        require(checksum(raw) == stored.getString("checksum"))
        return Ride(stored.getString("title"),Route.parse(raw),id,Options(stored.optBoolean("bends"),
            stored.optBoolean("avoidHighways"),stored.optBoolean("sealed",true),
            Style.valueOf(stored.optString("style",if(stored.optBoolean("bends")) "TWISTY" else "DIRECT")),stored.optBoolean("offline")))
    }
    fun list(): List<Saved> = dir.listFiles().orEmpty().filter { it.extension == "route" }
        .sortedByDescending { it.lastModified() }.map { f ->
            val id = f.nameWithoutExtension
            runCatching { Saved(id,load(id).title,true) }.getOrElse { Saved(id,"Damaged route",false) }
        }
    fun checkpoint(ride: Ride, distance: Double) {
        require(distance in 0.0..ride.route.length && file(ride.id).exists())
        write(resume,JSONObject().put("id",ride.id).put("distance",distance).toString())
    }
    fun current(): Checkpoint? {
        if (!resume.isFile) return null
        val record = JSONObject(resume.readText())
        val id = record.getString("id")
        val distance = record.getDouble("distance")
        require(distance in 0.0..load(id).route.length)
        return Checkpoint(id,distance)
    }
    fun finish() { Files.deleteIfExists(resume.toPath()) }
    fun delete(id: String) {
        if (resume.exists() && runCatching { JSONObject(resume.readText()).getString("id") }.getOrNull() == id) finish()
        Files.deleteIfExists(file(id).toPath())
    }
}
