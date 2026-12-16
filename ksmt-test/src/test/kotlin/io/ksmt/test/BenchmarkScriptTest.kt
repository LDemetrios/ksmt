package io.ksmt.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.KSolverUnsupportedFeatureException
import java.nio.file.Path
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.TimeUnit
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
    fun testStreamingQueriesMatchParsedSnapshots() {
        val text = """
            ; COMMAND-LINE: --sets-exp
            ; COMMAND-LINE: --sets-exp --incremental
            ; EXPECT: sat
            ; EXPECT: unsat
            ; EXPECT: sat
            ; EXPECT: sat
            (set-logic ALL)
            (set-info :status sat)
            (declare-const |p ; (x)| Bool)
            (declare-const s String)
            (assert (= s "a""b;(x)"))
            (assert |p ; (x)|)
            (push 1)
            (check-sat)
            (set-info :status unsat)
            (check-sat-assuming ((not |p ; (x)|)))
            (pop 1)
            (set-info :status sat)
            (reset-assertions)
            (check-sat)
            (reset)
            (set-info :status sat)
            (check-sat)
            (exit)
            (assert false)
            (check-sat)
        """.trimIndent()
        val source = directory.resolve("stream.smt2").also { it.writeText(text) }
        val script = BenchmarkScript.parse(text)
        for ((index, query) in script.queries.withIndex()) {
            val output = directory.resolve("query-$index.smt2").also { it.writeText("") }
            val metadata = BenchmarkScript.prepareQuery(source, index, output)
            assertEquals(query.expected, metadata.expected)
            assertEquals(script.commandLines, metadata.commandLines)
            assertEquals(SmtLibCommands.split(query.script), SmtLibCommands.split(Files.readAllBytes(output).toString(Charsets.UTF_8)))
        }
    }

    @Test
    fun testStreamingQueryCommentsAndValidation() {
        val source = directory.resolve("comments.smt2")
        val output = directory.resolve("output.smt2").also { it.writeText("") }
        source.writeText("( ; head comment\n assert (and true ; body comment (((\n true))\n(check-sat)")
        BenchmarkScript.prepareQuery(source, 0, output)
        assertEquals("(assert (and true \n true))\n", Files.readAllBytes(output).toString(Charsets.UTF_8))
        for (invalid in listOf(
            "; EXPECT: sat\n; EXPECT: unsat\n(set-info :status sat)\n(check-sat)\n(check-sat)",
            "; EXPECT: sat\n(check-sat)\n(check-sat)",
            "(check-sat)\n(assert true"
        )) {
            source.writeText(invalid)
            assertFailsWith<IllegalArgumentException> { BenchmarkScript.prepareQuery(source, 0, output) }
        }
        source.writeText("(check-sat)\n(get-interpolant true)")
        assertFailsWith<KSolverUnsupportedFeatureException> { BenchmarkScript.prepareQuery(source, 0, output) }
    }

    @Test
    fun testStreamingPreparationOfLargeFormula() {
        val source = directory.resolve("large-query.smt2")
        source.bufferedWriter().use { writer ->
            writer.write("(set-info :status sat)\n(assert (and")
            val terms = " true".repeat(1024)
            repeat(32768) { writer.write(terms) }
            writer.write("))\n(check-sat)\n(assert false)\n(check-sat)")
        }
        val output = directory.resolve("prepared-query.smt2").also { it.writeText("") }
        val log = directory.resolve("preparation.log")
        val process = ProcessBuilder(
            Paths.get(System.getProperty("java.home"), "bin", "java").toString(),
            "-Xmx64m", "-cp", System.getProperty("java.class.path"),
            BenchmarkScriptTest::class.java.name, source.toString(), output.toString()
        ).redirectErrorStream(true).redirectOutput(log.toFile()).start()
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Streaming preparation timed out")
            assertEquals(0, process.exitValue(), log.toFile().readText())
        } finally {
            process.destroyForcibly()
        }
        assertEquals(BenchmarkScriptIndex(1, 1), run {
            // Add a check command solely to inspect the prepared assertion snapshot.
            output.toFile().appendText("(check-sat)")
            BenchmarkScript.readIndex(output)
        })
        assertTrue(Files.size(output) > 160_000_000)
        assertTrue(Files.size(output) < Files.size(source))
    }

    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            val metadata = BenchmarkScript.prepareQuery(Paths.get(args[0]), 0, Paths.get(args[1]))
            check(metadata.expected == KSolverStatus.SAT)
        }
    }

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
