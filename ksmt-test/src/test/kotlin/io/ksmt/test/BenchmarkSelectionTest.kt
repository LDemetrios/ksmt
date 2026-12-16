package io.ksmt.test

import io.ksmt.test.benchmarks.includeBenchmark
import org.junit.jupiter.api.Test
import java.nio.file.Paths
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BenchmarkSelectionTest {
    @Test
    fun testCachedAndPreparedBigBenchmarksAreExcluded() {
        for (name in listOf(
            "smtlib-2025.08.04/QF_BV/family/query.smt2",
            "QF_BV/family/query.smt2",
            "QF_BV_family_query.smt2"
        )) {
            val path = Paths.get(name)
            assertFalse(includeBenchmark(path, BenchmarkSource.Z3, setOf("QF_BV")))
            assertTrue(includeBenchmark(path, BenchmarkSource.Z3, emptySet()))
        }
    }

    @Test
    fun testOtherLogicsAndCvc5ArePreserved() {
        for (name in listOf(
            "smtlib-2025.08.04/QF_BVFP/query.smt2",
            "QF_BVFP_family_query.smt2",
            "QF_ABV/query.smt2"
        )) {
            assertTrue(includeBenchmark(Paths.get(name), BenchmarkSource.Z3, setOf("QF_BV")))
        }
        assertTrue(includeBenchmark(Paths.get("QF_BV/query.smt2"), BenchmarkSource.CVC5, setOf("QF_BV")))
    }
}
