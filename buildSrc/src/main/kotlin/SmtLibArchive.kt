import com.github.luben.zstd.ZstdInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.nio.file.Files

/** Extract SMT-LIB files in one pass, preserving paths and avoiding an intermediate uncompressed tar. */
internal fun extractSmtLibBenchmarks(archive: File, destination: File): Long {
    val root = destination.toPath().toAbsolutePath().normalize()
    Files.createDirectories(root)
    var count = 0L
    TarArchiveInputStream(ZstdInputStream(archive.inputStream().buffered())).use { input ->
        while (true) {
            val entry = input.nextEntry ?: break
            if (!entry.isFile || !entry.name.endsWith(".smt2")) continue

            val target = root.resolve(entry.name.replace('\\', '/')).normalize()
            require(target.startsWith(root)) { "Archive entry escapes the destination: ${entry.name}" }
            Files.createDirectories(target.parent)
            Files.newOutputStream(target).buffered().use { output -> input.copyTo(output) }
            count++
        }
    }
    return count
}
