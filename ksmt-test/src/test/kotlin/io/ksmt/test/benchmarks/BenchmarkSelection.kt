package io.ksmt.test.benchmarks

import io.ksmt.test.BenchmarkSource
import java.nio.file.Path

internal fun includeBenchmark(path: Path, source: BenchmarkSource, excludedSmtLibLogics: Set<String>): Boolean {
    if (source == BenchmarkSource.CVC5) return true
    val parts = path.map { it.toString() }
    val logicOrFilename = parts.dropWhile { it.startsWith("smtlib-") }.firstOrNull() ?: return true
    // Downloaded corpora have a logic directory; legacy prepared files have a logic prefix.
    return excludedSmtLibLogics.none { logic ->
        logicOrFilename == logic || logicOrFilename.startsWith("${logic}_")
    }
}
