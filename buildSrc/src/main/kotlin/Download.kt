import de.undercouch.gradle.tasks.download.DownloadExtension
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

fun Project.download(url: String, target: File) {
    if (!target.exists()) {
        check(!gradle.startParameter.isOffline) { "Offline mode: missing $target (source: $url)" }
        target.parentFile.mkdirs()
        downloadWithRetries(url, target, downloadRetries = 3)
    }
}

private fun Project.download(): DownloadExtension =
    (this as ExtensionAware).extensions.getByName("download") as DownloadExtension


private fun Project.downloadWithRetries(url: String, target: File, downloadRetries: Int) {
    val partial = target.resolveSibling("${target.name}.part")
    for (attempt in 0..downloadRetries) {
        try {
            if (attempt != 0) {
                println("Download attempt $attempt")
            }
            download().run {
                src(url)
                dest(partial)
                overwrite(true)
            }
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return
        } catch (ex: Exception) {
            partial.delete()
            println("Download failed with: ${ex.message}")
            if (attempt == downloadRetries) {
                throw ex
            }
        }
    }
}
