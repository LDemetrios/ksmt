import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.tasks.TaskProvider
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile

data class Cvc5OracleLibrary(val task: TaskProvider<Task>, val library: File)

/** Official JNI library used only by the Linux benchmark oracle process. */
fun Project.prepareCvc5OracleLibrary(): Cvc5OracleLibrary {
    val version = "1.3.4"
    val checksum = "b38e8d6bc70b5aaec3e00933de4c1037b0029d4a424fb28d73928cc2e94a9c1f"
    val directory = layout.buildDirectory.dir("cvc5-oracle/$version/linux-x64").get().asFile
    val jar = directory.resolve("cvc5-Linux-x86_64-java-api.jar")
    val library = directory.resolve("libcvc5jni.so")
    val url = "https://github.com/cvc5/cvc5/releases/download/cvc5-$version/${jar.name}"
    val task = tasks.register("prepareCvc5OracleLibrary") {
        inputs.property("version", version)
        inputs.property("sha256", checksum)
        outputs.file(library)
        doLast {
            download(url, jar)
            val digest = MessageDigest.getInstance("SHA-256").digest(jar.readBytes())
                .joinToString("") { "%02x".format(it) }
            check(digest == checksum) { "Unexpected checksum for $jar (source: $url)" }
            val partial = directory.resolve("libcvc5jni.so.part")
            ZipFile(jar).use { archive ->
                val entry = archive.getEntry("cvc5-libs/linux/x86_64/libcvc5jni.so")
                    ?: error("Linux JNI library is missing in $jar")
                archive.getInputStream(entry).use { input ->
                    partial.outputStream().use { output -> input.copyTo(output) }
                }
            }
            Files.move(partial.toPath(), library.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
    return Cvc5OracleLibrary(task, library)
}
