package nz.motonz

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest

// The manifest travels inside the signed APK. Only replace a working map after validation.
object Pack {
    @Synchronized fun open(dir:File,expected:String,source:()->InputStream):Atlas {
        require(expected.matches(Regex("[0-9a-f]{64}")))
        val target=File(dir,"nz-$expected.zip")
        if(target.isFile) {
            try { return Atlas(target) } catch (_:Exception) { /* Reinstall a damaged index. */ }
        }
        val tmp=File.createTempFile("maps",".part",dir)
        try {
            val digest=MessageDigest.getInstance("SHA-256")
            java.security.DigestInputStream(source(),digest).use { input ->
                FileOutputStream(tmp).use { out -> input.copyTo(out,131072);out.fd.sync() }
            }
            check(digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }==expected)
            Atlas(tmp).use { check(it.towns.isNotEmpty()) }
            Files.move(tmp.toPath(),target.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
            dir.listFiles()?.filter { it!=target && it.name.matches(Regex("nz-[0-9a-f]{64}\\.zip")) }?.forEach { it.delete() }
            return Atlas(target)
        } finally { tmp.delete() }
    }
}
