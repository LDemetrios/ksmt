import org.gradle.api.Project
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.kotlin.dsl.get
import java.io.File

fun Project.mkSmtLibBenchmarkTestData(name: String) = tasks.register("smtLibBenchmark-$name") {
    val destination = testResourceDir()!!.resolve("testData/smtlib-$SMT_LIB_RELEASE/$name")
    inputs.property("release", SMT_LIB_RECORD)
    inputs.property("logic", name)
    outputs.dir(destination)

    doLast {
        val archive = buildDir.resolve("smtLibBenchmark/$SMT_LIB_RELEASE/$name.tar.zst")
        val url = "https://zenodo.org/records/$SMT_LIB_RECORD/files/$name.tar.zst?download=1"
        download(url, archive)

        val staging = destination.resolveSibling("$name.partial")
        delete(staging)
        try {
            val count = extractSmtLibBenchmarks(archive, staging)
            check(count > 0) { "No SMT-LIB benchmarks found in $archive" }
            staging.resolve("benchmark.properties").writeText(
                "source=Z3\nversion=$SMT_LIB_RELEASE\nupstream=https://zenodo.org/records/$SMT_LIB_RECORD\n"
            )
            delete(destination)
            java.nio.file.Files.move(staging.toPath(), destination.toPath())
            logger.lifecycle("Prepared $count $name benchmarks from SMT-LIB $SMT_LIB_RELEASE")
        } finally {
            delete(staging)
        }
    }
}

fun Project.usePreparedSmtLibBenchmarkTestData(path: File) = tasks.register("smtLibBenchmark-data-use") {
    doLast {
        check(path.isDirectory) {
            "No prepared SMT-LIB data at $path. Use -PusePreparedBenchmarks=false to download the corpus."
        }
        val testResources = testResourceDir() ?: error("No resource directory found for benchmarks")
        val testData = testResources.resolve("testData")

        testData.executeIfNotReady("test-data-ready") {
            copy {
                from(path)
                into(testData)
                duplicatesStrategy = DuplicatesStrategy.EXCLUDE
            }
        }
    }
}

/** Preserve upstream paths: regression files in different directories may have identical names. */
fun Project.mkCvc5BenchmarkTestData(version: String) = tasks.register("cvc5Benchmark-data") {
    val destination = testResourceDir()!!.resolve("testData/cvc5-$version")
    inputs.property("version", version)
    outputs.dir(destination)
    doLast {
        val archive = buildDir.resolve("cvc5Benchmark/cvc5-$version.zip")
        download("https://codeload.github.com/cvc5/cvc5/zip/refs/tags/cvc5-$version", archive)
        delete(destination)
        copy {
            from(zipTree(archive)) {
                include("*/test/regress/cli/regress0/sets/**/*.smt2")
                include("*/test/regress/cli/regress1/sets/**/*.smt2")
                includeEmptyDirs = false
                eachFile { path = path.substringAfter("/test/regress/cli/") }
            }
            into(destination)
        }
        destination.resolve("benchmark.properties").writeText(
            "source=CVC5\nversion=$version\n" +
                "upstream=https://github.com/cvc5/cvc5/tree/cvc5-$version/test/regress/cli\n"
        )
    }
}

fun Project.downloadPreparedSmtLibBenchmarkTestData(downloadPath: File, testDataPath: File, version: String) =
    tasks.register("downloadPreparedSmtLibBenchmarkTestData") {
        doLast {
            val benchmarksUrl = "https://github.com/UnitTestBot/ksmt/releases/download/$version/benchmarks.zip"

            download(benchmarksUrl, downloadPath)

            copy {
                from(zipTree(downloadPath))
                into(testDataPath)
                duplicatesStrategy = DuplicatesStrategy.EXCLUDE
            }
        }
    }

private fun Project.testResourceDir(): File? {
    val sourceSets = (this as ExtensionAware).extensions.getByName("sourceSets") as SourceSetContainer
    return sourceSets["test"]?.output?.resourcesDir
}

// Official non-incremental release, linked from https://smt-lib.org/benchmarks.shtml.
private const val SMT_LIB_RECORD = "16740866"
private const val SMT_LIB_RELEASE = "2025.08.04"

private inline fun File.executeIfNotReady(markerName: String, body: () -> Unit) {
    val marker = this.resolve(markerName)
    if (marker.exists()) return

    body()

    marker.createNewFile()
}
