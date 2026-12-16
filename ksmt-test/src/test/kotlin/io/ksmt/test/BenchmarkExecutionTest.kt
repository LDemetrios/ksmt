package io.ksmt.test

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import io.ksmt.KContext
import io.ksmt.expr.KEqExpr
import io.ksmt.expr.rewrite.simplify.KExprSimplifier
import io.ksmt.solver.KSolverUnsupportedFeatureException
import io.ksmt.solver.bitwuzla.KBitwuzlaSolver
import io.ksmt.solver.cvc5.KCvc5Solver
import io.ksmt.solver.yices.KYicesSolver
import io.ksmt.solver.z3.KZ3Solver
import io.ksmt.sort.KArraySort
import io.ksmt.sort.KBoolSort
import io.ksmt.test.benchmarks.BenchmarksBasedTest
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.assertFailsWith

/** Exercise the same worker protocol and execution code as downloaded corpora, without downloading data. */
class BenchmarkExecutionTest : BenchmarksBasedTest() {
    @TempDir
    lateinit var directory: Path

    @ParameterizedTest
    @EnumSource(BenchmarkSource::class)
    fun testQueriesAcrossSolvers(source: BenchmarkSource) {
        val path = benchmark(source)
        for (index in 0..3) {
            val name = "script#run=0/check=$index"
            testSolver(name, path, KZ3Solver::class)
            testSolver(name, path, KCvc5Solver::class)
            testSolver(name, path, KYicesSolver::class)
            testSolver(name, path, KBitwuzlaSolver::class)
        }
    }

    @ParameterizedTest
    @EnumSource(BenchmarkSource::class)
    fun testConvertersAndModels(source: BenchmarkSource) {
        val path = benchmark(source)
        for (index in 0..3) {
            val name = "script#run=0/check=$index"
            testConverter(name, path) { assertions -> internalizeAndConvertCvc5(assertions) }
            testConverter(name, path) { assertions -> internalizeAndConvertZ3(assertions) }
        }
        testModelConversion("script#run=0/check=0", path, KCvc5Solver::class)
        testModelConversion("script#run=0/check=3", path, KZ3Solver::class)
    }

    @Test
    fun testZ3RoundTripRejectsUnsupportedSetUniverse() = KContext().use { ctx ->
        val assertion = with(ctx) { universe(intSort) eq empty(intSort) }
        testWorkers.withWorker(ctx) { worker ->
            assertFailsWith<KSolverUnsupportedFeatureException> {
                worker.internalizeAndConvertZ3(listOf(assertion))
            }
        }
    }

    @ParameterizedTest
    @EnumSource(BenchmarkSource::class)
    fun testOracleDisagreementIsFailure(source: BenchmarkSource) {
        directory.resolve("benchmark.properties").writeText("source=${source.name}")
        val path = directory.resolve("wrong.smt2")
        path.writeText("; EXPECT: unsat\n(set-logic QF_UF)\n(assert true)\n(check-sat)")
        assertFailsWith<AssertionError> {
            testSolver("wrong#run=0/check=0", path, KZ3Solver::class)
        }
    }

    @ParameterizedTest
    @EnumSource(BenchmarkSource::class)
    fun testConverterDisagreementIsFailure(source: BenchmarkSource) {
        val path = benchmark(source)
        assertFailsWith<AssertionError> {
            testConverter("wrong-conversion#run=0/check=0", path) { listOf(ctx.falseExpr) }
        }
    }

    @Test
    fun testCvc5SetComprehensionSimplification() {
        val path = benchmark(BenchmarkSource.CVC5)
        path.writeText(
            """
            ; COMMAND-LINE: --sets-exp --no-arrays-exp
            ; EXPECT: unsat
            (set-logic ALL)
            (set-option :arrays-exp false)
            (declare-const x (Set Int))
            (assert (set.subset x (set.comprehension ((z Int)) true (* 2 z))))
            (declare-const a Int)
            (declare-const b Int)
            (assert (= a (+ (* 8 b) 1)))
            (assert (set.member a x))
            (check-sat)
            """.trimIndent()
        )
        testConverter("comprehension#run=0/check=0", path) { assertions ->
            val simplifier = KExprSimplifier(ctx)
            assertions.map { simplifier.apply(it) }
        }
    }

    @Test
    fun testCvc5ConstantArrayDisagreementIsFailure() {
        val path = benchmark(BenchmarkSource.CVC5)
        path.writeText(
            """
            ; COMMAND-LINE: --no-arrays-exp
            (set-logic ALL)
            (set-option :arrays-exp false)
            (declare-const a (Array Bool Bool))
            (declare-const b (Array Bool Bool))
            (assert (= a b))
            (check-sat)
            """.trimIndent()
        )
        assertFailsWith<AssertionError> {
            testConverter("constant-array#run=0/check=0", path) { assertions ->
                @Suppress("UNCHECKED_CAST")
                val equality = assertions.single() as KEqExpr<KArraySort<KBoolSort, KBoolSort>>
                val constant = ctx.mkArrayConst(equality.lhs.sort, ctx.falseExpr)
                listOf(ctx.mkEq(equality.lhs, constant))
            }
        }
    }

    @ParameterizedTest
    @EnumSource(BenchmarkSource::class)
    fun testUninterpretedDeclarationsAndSorts(source: BenchmarkSource) {
        val path = benchmark(source)
        path.writeText(
            """
            (set-logic QF_UF)
            (set-info :status sat)
            (declare-sort U 0)
            (declare-const a U)
            (declare-const b U)
            (declare-fun f (U) U)
            (assert (distinct a b))
            (assert (= (f a) b))
            (check-sat)
            """.trimIndent()
        )
        testConverter("uf#run=0/check=0", path) { assertions -> internalizeAndConvertCvc5(assertions) }
        testModelConversion("uf#run=0/check=0", path, KCvc5Solver::class)
        testSolver("uf#run=0/check=0", path, KZ3Solver::class)
    }

    @Test
    fun testNativeSetFunctions() = checkCvc5Script(
        """
        ; EXPECT: sat
        ; EXPECT: unsat
        (set-logic HO_ALL)
        (declare-fun f (Int) Int)
        (declare-fun p (Int) Bool)
        (declare-const s (Set Int))
        (assert (= s (set.singleton 0)))
        (assert (set.all p s))
        (check-sat)
        (assert (not (set.member (f 0) (set.map f (set.filter p s)))))
        (check-sat)
        """.trimIndent()
    )

    @Test
    fun testNativeMixedArithmeticComparison() = checkCvc5Script(
        """
        (set-logic ALL)
        (set-info :status sat)
        (declare-const s (Set Real))
        (assert (= s (set.singleton (- 1.0))))
        (assert (forall ((x Real)) (=> (set.member x s) (< x 0))))
        (check-sat)
        """.trimIndent()
    )

    @Test
    fun testNativeChoiceUnderBinder() = checkCvc5Script(
        """
        (set-logic ALL)
        (set-info :status sat)
        (assert (forall ((b Bool))
            (set.member (set.choose (set.union (set.singleton b) (set.singleton (not b))))
                        (set.union (set.singleton b) (set.singleton (not b))))))
        (check-sat)
        """.trimIndent(),
        checkStatus = false // The test checks conversion; native quantified SAT may be incomplete.
    )

    @Test
    fun testNativeSingletonChoice() = checkCvc5Script(
        """
        (set-logic ALL)
        (set-info :status sat)
        (assert (= (set.choose (set.singleton 1)) 1))
        (check-sat)
        """.trimIndent()
    )

    private fun checkCvc5Script(script: String, checkStatus: Boolean = true) {
        val path = benchmark(BenchmarkSource.CVC5)
        path.writeText(script)
        for (index in 0 until BenchmarkScript.readIndex(path).queryCount) {
            val name = "sets#run=0/check=$index"
            testConverter(name, path) { assertions -> internalizeAndConvertCvc5(assertions) }
            if (checkStatus) testSolver(name, path, KCvc5Solver::class)
        }
    }

    private fun benchmark(source: BenchmarkSource): Path {
        directory.resolve("benchmark.properties").writeText("source=${source.name}")
        return directory.resolve("script.smt2").also { path ->
            path.writeText(
                """
                ; COMMAND-LINE: --incremental
                ; EXPECT: sat
                ; EXPECT: unsat
                ; EXPECT: unsat
                ; EXPECT: sat
                (set-logic QF_UF)
                (declare-const p Bool)
                (assert p)
                (check-sat)
                (check-sat-assuming ((not p)))
                (push 1)
                (assert (not p))
                (check-sat)
                (pop 1)
                (check-sat)
                """.trimIndent()
            )
        }
    }
}
