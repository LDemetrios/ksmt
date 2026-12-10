package io.ksmt.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.KSolverUnsupportedFeatureException
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.bufferedWriter
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BenchmarkScriptTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun testStreamingIndexMatchesQueriesAndVariants() {
        val text = """
            ; COMMAND-LINE: --sets-exp
            ; COMMAND-LINE: --sets-exp --incremental
            ; EXPECT: sat
            ; EXPECT: unsat
            (declare-const |x ; (check-sat)| String)
            (assert (= |x ; (check-sat)| "a""b;(check-sat)"))
            (check-sat)
            (reset)
            ; a comment with unmatched parentheses (((
            (check-sat-assuming (false))
            (exit)
            (check-sat)
        """.trimIndent()
        val path = directory.resolve("queries.smt2").also { it.writeText(text) }
        val script = BenchmarkScript.parse(text)
        assertEquals(
            BenchmarkScriptIndex(script.queries.size, script.commandLines.size),
            BenchmarkScript.readIndex(path)
        )
    }

    @Test
    fun testStreamingIndexOfLargeFormula() {
        val path = directory.resolve("large.smt2")
        path.bufferedWriter().use { writer ->
            writer.write("(assert (and")
            val terms = " true".repeat(1024)
            repeat(4096) { writer.write(terms) }
            writer.write("))\n(check-sat)\n(check-sat-assuming ())")
        }
        assertEquals(BenchmarkScriptIndex(2, 1), BenchmarkScript.readIndex(path))
    }

    @Test
    fun testStreamingIndexRejectsInvalidInput() {
        val path = directory.resolve("invalid.smt2")
        for (text in listOf("(assert true", "; EXPECT: sat\n(check-sat)\n(check-sat)", ")")) {
            path.writeText(text)
            assertFailsWith<IllegalArgumentException> { BenchmarkScript.readIndex(path) }
        }
        path.writeText("; REQUIRES: poly\n(check-sat)")
        assertFailsWith<KSolverUnsupportedFeatureException> { BenchmarkScript.readIndex(path) }
    }

    @Test
    fun testQueriesKeepScopesAndTemporaryAssumptions() {
        val script = BenchmarkScript.parse(
            """
            ; EXPECT: sat
            ; EXPECT: unsat
            ; EXPECT: sat
            (set-logic QF_UF)
            (declare-const p Bool)
            (assert p)
            (push 1)
            (check-sat)
            (check-sat-assuming ((not p)))
            (pop 1)
            (check-sat)
            (assert false)
            """.trimIndent()
        )
        assertEquals(listOf(KSolverStatus.SAT, KSolverStatus.UNSAT, KSolverStatus.SAT), script.queries.map { it.expected })
        assertTrue("(push 1)" in script.queries[0].script)
        assertTrue(script.queries[1].script.endsWith("(assert (not p))"))
        assertFalse("(assert (not p))" in script.queries[2].script)
        assertTrue("(pop 1)" in script.queries[2].script)
        assertTrue(script.queries.none { "(assert false)" in it.script })
    }

    @Test
    fun testResetAndExit() {
        val script = BenchmarkScript.parse(
            """
            (set-info :status unsat)
            (assert false)
            (check-sat)
            (reset)
            (set-info :status sat)
            (check-sat)
            (exit)
            (assert false)
            (check-sat)
            """.trimIndent()
        )
        assertEquals(listOf(KSolverStatus.UNSAT, KSolverStatus.SAT), script.queries.map { it.expected })
        assertFalse("(assert false)" in script.queries[1].script)
    }

    @Test
    fun testQuotedSymbolsStringsAndComments() {
        val commands = SmtLibCommands.split(
            """
            ; a comment with unmatched parentheses (((
            (declare-const |a ; (b)| String)
            (assert (= |a ; (b)| "a;(""b)")) ; another comment
            (check-sat)
            """.trimIndent()
        )
        assertEquals(3, commands.size)
        assertEquals("(check-sat)", commands.last())
        assertEquals(1, BenchmarkScript.parse(commands.joinToString("\n")).queries.size)
    }

    @Test
    fun testCommandLineVariants() {
        val script = BenchmarkScript.parse(
            "; COMMAND-LINE: --sets-exp\n; COMMAND-LINE: --sets-exp --incremental\n(check-sat)"
        )
        assertEquals(listOf("--sets-exp", "--sets-exp --incremental"), script.commandLines)
    }

    @Test
    fun testUnknownDoesNotContradictKnownStatus() {
        val script = BenchmarkScript.parse("; EXPECT: unknown\n(set-info :status sat)\n(check-sat)")
        assertEquals(KSolverStatus.SAT, script.queries.single().expected)
    }

    @Test
    fun testSourceManifestInheritance() {
        val nested = directory.resolve("nested").createDirectories()
        val path = nested.resolve("test.smt2")
        assertEquals(BenchmarkSource.Z3, BenchmarkScript.source(path))
        directory.resolve("benchmark.properties").writeText("source=CVC5")
        assertEquals(BenchmarkSource.CVC5, BenchmarkScript.source(path))
        nested.resolve("benchmark.properties").writeText("source=Z3")
        assertEquals(BenchmarkSource.Z3, BenchmarkScript.source(path))
    }

    @Test
    fun testDirectivesInsideStringsAreNotAnnotations() {
        val script = BenchmarkScript.parse(
            """
            (define-fun text () String "line one
            ; EXPECT: unsat
            line three")
            (check-sat)
            """.trimIndent()
        )
        assertEquals(null, script.queries.single().expected)
    }

    @Test
    fun testInvalidAnnotationsFail() {
        assertFailsWith<IllegalArgumentException> {
            BenchmarkScript.parse("; EXPECT: sat\n(check-sat)\n(check-sat)")
        }
        assertFailsWith<IllegalArgumentException> {
            BenchmarkScript.parse("; EXPECT: sat\n(set-info :status unsat)\n(check-sat)")
        }
        assertFailsWith<KSolverUnsupportedFeatureException> {
            BenchmarkScript.parse("; EXPECT: some-model-output\n(check-sat)")
        }
        assertFailsWith<KSolverUnsupportedFeatureException> {
            BenchmarkScript.parse("; REQUIRES: poly\n(check-sat)")
        }
    }
}
