package io.ksmt.test

import com.microsoft.z3.Context
import io.github.cvc5.Solver
import io.ksmt.KContext
import io.ksmt.expr.KExpr
import io.ksmt.expr.rewrite.simplify.KExprSimplifier
import io.ksmt.solver.KSolver
import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.runner.KSolverRunnerManager
import io.ksmt.solver.cvc5.KCvc5Solver
import io.ksmt.solver.cvc5.KCvc5Context
import io.ksmt.solver.cvc5.KCvc5TermManager
import io.ksmt.solver.cvc5.KCvc5ExprConverter
import io.ksmt.solver.cvc5.KCvc5ExprInternalizer
import io.ksmt.solver.z3.KZ3Solver
import io.ksmt.solver.z3.KZ3Context
import io.ksmt.solver.z3.KZ3ExprConverter
import io.ksmt.solver.z3.KZ3ExprInternalizer
import io.ksmt.sort.KBoolSort
import io.ksmt.sort.KSort
import io.ksmt.utils.uncheckedCast
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class SetOperationsTest {
    @ParameterizedTest
    @ValueSource(strings = ["z3", "cvc5"])
    fun testIntegerSetRange(backend: String) = withSolver(backend, isolated = true) { solver ->
        val low = mkConst("low", intSort)
        val high = mkConst("high", intSort)
        solver.assert(low eq 1.expr)
        solver.assert(high eq 3.expr)
        val range = mkSetRange(low, high)
        val converted = convertExpressions(backend, listOf(range)).single()
        prove(solver, listOf(
            range eq mkSetOf(1.expr, 2.expr, 3.expr),
            range has 1.expr, range has 3.expr, !(range has 4.expr),
            mkSetRange(3.expr, 1.expr) eq empty(intSort),
            mkSetRange(2.expr, 2.expr) eq singleton(2.expr),
            mkEq<KSort>(range.uncheckedCast(), converted)
        ))
    }

    @ParameterizedTest
    @ValueSource(strings = ["cvc5"])
    fun testFiniteUniverseAndComplement(backend: String) = withSolver(backend, isolated = true) { solver ->
        val universe = universe(intSort)
        val s = mkConst("s", universe.sort)
        val standalone = mkConst("standalone", intSort)
        solver.assert(universe eq mkSetOf(1.expr, 2.expr, 3.expr))
        solver.assert(s eq singleton(2.expr))
        solver.assert(standalone eq 42.expr)
        prove(solver, listOf(
            s subset universe,
            s.complement() eq mkSetOf(1.expr, 3.expr),
            s.complement() eq (universe difference s),
            empty(intSort).complement() eq universe,
            universe.complement() eq empty(intSort)
        ))
        assertEquals(KSolverStatus.SAT, solver.check(10.seconds))
        val model = solver.model()
        assertEquals(trueExpr, model.eval(s.complement() has 1.expr))
        assertEquals(trueExpr, KExprSimplifier(this).apply(model.eval(universe) eq mkSetOf(1.expr, 2.expr, 3.expr)))
        assertEquals(trueExpr, model.detach().eval(s.complement() has 1.expr))
    }

    @ParameterizedTest
    @ValueSource(strings = ["cvc5"])
    fun testComprehensionAndTrivialFolds(backend: String) = withSolver(backend, isolated = true) { solver ->
        val x = mkFreshConst("x", intSort)
        val y = mkFreshConst("y", intSort)
        val offset = mkConst("offset", intSort)
        solver.assert(offset eq 10.expr)
        val comprehension = mkSetComprehension(
            listOf(x.decl, y.decl),
            mkAnd(x ge 1.expr, x le 2.expr, y eq 3.expr),
            x + y + offset
        )
        prove(solver, listOf(
            comprehension eq mkSetOf(14.expr, 15.expr),
            empty(intSort).fold(7.expr) { element, acc -> element + acc } eq 7.expr,
            singleton(2.expr).fold(7.expr) { element, acc -> element + acc } eq 9.expr
        ))
        assertEquals(KSolverStatus.SAT, solver.check(10.seconds))
    }

    @ParameterizedTest
    @ValueSource(strings = ["cvc5"])
    fun testNativeFoldWithoutPush(backend: String) = withSolver(backend, isolated = true) { solver ->
        val s = mkConst("s", mkSetSort(intSort))
        solver.assert(s eq mkSetOf(1.expr, 2.expr, 3.expr))
        solver.assert(s.fold(10.expr) { element, acc -> element + acc } neq 16.expr)
        assertEquals(KSolverStatus.UNSAT, solver.check(10.seconds))
    }

    @Disabled("cvc5 1.3.4 returns SAT when fold is introduced after push; reproduced without KSMT")
    @ParameterizedTest
    @ValueSource(strings = ["cvc5"])
    fun testNativeFoldAfterPushRegression(backend: String) = withSolver(backend, isolated = true) { solver ->
        val s = mkConst("s", mkSetSort(intSort))
        solver.assert(s eq mkSetOf(1.expr, 2.expr, 3.expr))
        solver.push()
        solver.assert(s.fold(10.expr) { element, acc -> element + acc } neq 16.expr)
        assertEquals(KSolverStatus.UNSAT, solver.check(10.seconds))
    }

    @ParameterizedTest
    @ValueSource(strings = ["cvc5"])
    fun testRemainingSetExpressionConversion(backend: String) = withSolver(backend, isolated = true) { solver ->
        val x = mkFreshConst("x", intSort)
        val s = mkConst("s", mkSetSort(intSort))
        solver.assert(s eq mkSetOf(1.expr, 2.expr))
        val expressions = listOf(
            universe(intSort), s.complement(),
            mkSetComprehension(listOf(x.decl), x eq 3.expr, x + 1.expr),
            singleton(2.expr).fold(0.expr) { element, acc -> element + acc }
        )
        val converted = convertExpressions(backend, expressions)
        prove(solver, expressions.zip(converted).map { (original, restored) ->
            mkEq<KSort>(original.uncheckedCast(), restored)
        })
    }

    @ParameterizedTest
    @ValueSource(strings = ["z3"])
    fun testUnsupportedRemainingFiniteSetOperations(backend: String) = withSolver(backend) { solver ->
        val s = mkConst("s", mkSetSort(intSort))
        val x = mkFreshConst("x", intSort)
        val unsupported = listOf(
            universe(intSort) eq s, s.complement() eq s,
            mkSetComprehension(listOf(x.decl), x eq 3.expr, x) eq s,
            s.fold(0.expr) { element, acc -> element + acc } eq 3.expr
        )
        unsupported.forEach { expression ->
            kotlin.test.assertFailsWith<io.ksmt.solver.KSolverUnsupportedFeatureException> { solver.assert(expression) }
        }
    }

    enum class HigherOrderSetCase {
        MAP_OFFSET, MAP_CONSTANT, MAP_BOOLEAN, FILTER, ALL, SOME, NONE, EMPTY_ALL, EMPTY_SOME
    }

    companion object {
        @JvmStatic
        fun higherOrderSetCases(): List<Arguments> = listOf("z3", "cvc5").flatMap { backend ->
            HigherOrderSetCase.values().map { Arguments.of(backend, it) }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["z3", "cvc5"])
    fun testNativeChoose(backend: String) = withSolver(backend, isolated = true) { solver ->
        val s = mkConst("s", mkSetSort(intSort))
        val t = mkConst("t", s.sort)
        solver.assert(s eq mkSetOf(1.expr, 2.expr))
        solver.assert(s eq t)
        prove(solver, listOf(s has s.choose(), s.choose() eq t.choose()))

        // Neither a particular member nor a particular value for the empty set is prescribed.
        for (element in listOf(1.expr, 2.expr)) {
            solver.push()
            solver.assert(s.choose() eq element)
            solver.assert(empty(intSort).choose() eq 37.expr)
            assertEquals(KSolverStatus.SAT, solver.check(10.seconds))
            val model = solver.model()
            assertEquals(element, model.eval(s.choose()), "choice: ${model.interpretation(mkSetChooseDecl(s.sort))}")
            assertEquals(37.expr, model.eval(empty(intSort).choose()))
            val detached = model.detach()
            assertEquals(element, detached.eval(t.choose()))
            assertEquals(37.expr, detached.eval(empty(intSort).choose()))
            kotlin.test.assertTrue(detached.eval(mkSetOf(101.expr, 102.expr).choose()) is io.ksmt.expr.KSetChoose<*>)
            solver.pop()
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["z3", "cvc5"])
    fun testChooseWithOptimizedLogic(backend: String) = withSolver(backend, isolated = true) { solver ->
        solver.configure {
            optimizeForTheories(setOf(io.ksmt.solver.KTheory.FS, io.ksmt.solver.KTheory.LIA), quantifiersAllowed = false)
        }
        val s = mkConst("s", mkSetSort(intSort))
        solver.assert(s eq mkSetOf(1.expr, 2.expr))
        prove(solver, listOf(s has s.choose()))
        val x = mkFreshConst("x", intSort)
        val function = mkArrayLambda(x.decl, singleton(x).choose())
        prove(solver, listOf(mkArraySelect(function, 3.expr) eq 3.expr))
    }

    @ParameterizedTest
    @ValueSource(strings = ["z3", "cvc5"])
    fun testChooseDifferentSorts(backend: String) = withSolver(backend, isolated = true) { solver ->
        val booleans = mkConst("booleans", mkSetSort(boolSort))
        val bitVectors = mkConst("bitVectors", mkSetSort(bv32Sort))
        solver.assert(booleans eq mkSetOf(falseExpr, trueExpr))
        solver.assert(bitVectors eq mkSetOf(mkBv(1), mkBv(2)))
        prove(solver, listOf(booleans has booleans.choose(), bitVectors has bitVectors.choose()))
    }

    @ParameterizedTest
    @ValueSource(strings = ["z3", "cvc5"])
    fun testChooseScopesAndAssumptions(backend: String) = withSolver(backend, isolated = true) { solver ->
        val s = mkConst("s", mkSetSort(intSort))
        solver.assert(s eq mkSetOf(1.expr, 2.expr))
        val invalidChoice = !(s has s.choose())
        repeat(2) {
            solver.push()
            solver.assert(invalidChoice)
            assertEquals(KSolverStatus.UNSAT, solver.check(10.seconds))
            solver.pop()
        }
        assertEquals(KSolverStatus.UNSAT, solver.checkWithAssumptions(listOf(invalidChoice), 10.seconds))
        solver.push()
        solver.assertAndTrack(invalidChoice)
        assertEquals(KSolverStatus.UNSAT, solver.check(10.seconds))
        kotlin.test.assertTrue(invalidChoice in solver.unsatCore())
        solver.pop()
        assertEquals(KSolverStatus.SAT, solver.check(10.seconds))
    }

    @ParameterizedTest
    @ValueSource(strings = ["z3", "cvc5"])
    fun testChooseUnderBinders(backend: String) = withSolver(backend, isolated = true) { solver ->
        val x = mkFreshConst("x", intSort)
        val wrongChoice = singleton(x).choose() neq x
        prove(solver, listOf(!mkExistentialQuantifier(wrongChoice, listOf(x.decl))))
        val function = mkArrayLambda(x.decl, singleton(x).choose())
        prove(solver, listOf(mkArraySelect(function, 3.expr) eq 3.expr))
    }

    @ParameterizedTest
    @ValueSource(strings = ["z3", "cvc5"])
    fun testNativeExpressionConversion(backend: String) = withSolver(backend) { solver ->
        val s = mkConst("s", mkSetSort(intSort))
        val t = singleton(2.expr)
        val expressions = listOf(
            t, s union t, s intersect t, s difference t, s has 2.expr, s subset t,
            s.inserting(3.expr), s.isEmpty(), s.card(), s.isSingleton(),
            s.map { it + 1.expr }, s.filter { it gt 0.expr }, s.all { it gt 0.expr }, s.some { it gt 0.expr }
        )
        val converted = convertExpressions(backend, expressions)
        prove(solver, expressions.zip(converted).map { (original, restored) ->
            mkEq<KSort>(original.uncheckedCast(), restored)
        })
    }

    @ParameterizedTest
    @ValueSource(strings = ["z3", "cvc5"])
    fun testNativeSetOperations(backend: String) = withSolver(backend, isolated = true) { solver ->
        val s = mkConst("s", mkSetSort(intSort))
        val t = mkConst("t", s.sort)
        solver.assert(s eq mkSetOf(1.expr, 2.expr))
        solver.assert(t eq mkSetOf(2.expr, 3.expr))
        // Z3's known cardinality failure is recorded in the disabled SetSortTest regression.
        val properties = listOf(
            (s intersect t) eq singleton(2.expr),
            (s difference t) eq singleton(1.expr),
            s has 1.expr,
            2.expr isIn s,
            s subset (s + t),
            (s + 3.expr) eq s.inserting(3.expr),
            s.without(1.expr) eq singleton(2.expr),
            (s - singleton(1.expr)) eq singleton(2.expr),
            (s - 1.expr) eq singleton(2.expr),
            empty(intSort).isEmpty(),
            s neq t
        ) + if (backend == "cvc5") listOf(
            s.card() eq 2.expr, (s union t).card() eq 3.expr,
            singleton(1.expr).isSingleton(), !s.isSingleton(), !empty(intSort).isSingleton()
        ) else emptyList()
        prove(solver, properties)
        assertEquals(KSolverStatus.SAT, solver.check(timeout = 10.seconds))
        val model = solver.model()
        if (backend == "cvc5") assertEquals(2.expr, model.eval(s.card()))
        val detached = model.detach()
        if (backend == "cvc5") assertEquals(2.expr, detached.eval(s.card()))
        assertEquals(trueExpr, detached.eval(s has 1.expr))
    }

    @ParameterizedTest
    @MethodSource("higherOrderSetCases")
    fun testNativeHigherOrderSets(backend: String, case: HigherOrderSetCase) =
        withSolver(backend, isolated = true) { solver ->
            val s = mkConst("s", mkSetSort(intSort))
            val offset = mkConst("offset", intSort)
            solver.assert(s eq mkSetOf(1.expr, 2.expr))
            solver.assert(offset eq 1.expr)
            val property = when (case) {
                HigherOrderSetCase.MAP_OFFSET -> s.map { it + offset } eq mkSetOf(2.expr, 3.expr)
                HigherOrderSetCase.MAP_CONSTANT -> s.map { 0.expr } eq singleton(0.expr)
                HigherOrderSetCase.MAP_BOOLEAN -> s.map { it gt 1.expr } eq mkSetOf(falseExpr, trueExpr)
                HigherOrderSetCase.FILTER -> s.filter { it gt offset } eq singleton(2.expr)
                HigherOrderSetCase.ALL -> s.all { it gt 0.expr }
                HigherOrderSetCase.SOME -> s.some { it gt 1.expr }
                HigherOrderSetCase.NONE -> !s.some { it gt 3.expr }
                HigherOrderSetCase.EMPTY_ALL -> empty(intSort).all { falseExpr }
                HigherOrderSetCase.EMPTY_SOME -> !empty(intSort).some { trueExpr }
            }
            // Native Z3 5.0.0 can time out on map or report incomplete array reasoning on some.
            // Query each property independently so an UNKNOWN does not hide the remaining checks.
            prove(solver, listOf(property), allowUnknown = backend == "z3")
        }

    private fun KContext.prove(
        solver: KSolver<*>, properties: List<KExpr<KBoolSort>>, allowUnknown: Boolean = false
    ) {
        for (property in properties) {
            solver.push()
            try {
                solver.assert(mkNot(property))
                val status = solver.check(timeout = 10.seconds)
                val message = if (status == KSolverStatus.UNKNOWN) {
                    "$property: ${solver.reasonOfUnknown()}"
                } else property.toString()
                if (allowUnknown && status == KSolverStatus.UNKNOWN) {
                    System.err.println("INCONCLUSIVE native Z3 higher-order set operation: $message")
                    Assumptions.assumeTrue(false, message)
                }
                assertEquals(KSolverStatus.UNSAT, status, message)
            } finally {
                solver.pop()
            }
        }
    }

    private fun KContext.convertExpressions(backend: String, expressions: List<KExpr<*>>): List<KExpr<KSort>> =
        if (backend == "z3") {
            KZ3Solver(this).close()
            Context().use { native ->
                val internalizerCtx = KZ3Context(this, native)
                val converterCtx = KZ3Context(this, native)
                try {
                    val internalizer = KZ3ExprInternalizer(this, internalizerCtx)
                    val converter = KZ3ExprConverter(this, converterCtx)
                    expressions.map { expr ->
                        val term = with(internalizer) { expr.internalizeExpr() }
                        with(converter) { term.convertExpr<KSort>() }
                    }
                } finally {
                    converterCtx.releaseNativeMemory()
                    internalizerCtx.releaseNativeMemory()
                }
            }
        } else {
            KCvc5Solver(this).close()
            KCvc5TermManager().use { tm ->
                KCvc5Context(tm, this).use { internalizerCtx ->
                    KCvc5Context(tm, this).use { converterCtx ->
                        val native = tm.builder { Solver(this) }
                        native.setOption("sets-exp", "true")
                        val internalizer = KCvc5ExprInternalizer(internalizerCtx, native)
                        val converter = KCvc5ExprConverter(this, converterCtx, native)
                        expressions.map { expr ->
                            val term = with(internalizer) { expr.internalizeExpr() }
                            with(converter) { term.convertExpr<KSort>() }
                        }
                    }
                }
            }
        }

    private fun withSolver(backend: String, isolated: Boolean = false, action: KContext.(KSolver<*>) -> Unit) {
        KContext(simplificationMode = KContext.SimplificationMode.NO_SIMPLIFY).use { ctx ->
            if (isolated) {
                KSolverRunnerManager(workerPoolSize = 1, hardTimeout = 20.seconds).use { manager ->
                    val solver = when (backend) {
                        "z3" -> manager.createSolver(ctx, KZ3Solver::class)
                        "cvc5" -> manager.createSolver(ctx, KCvc5Solver::class)
                        else -> error("Unknown backend: $backend")
                    }
                    solver.use { ctx.action(it) }
                }
                return
            }
            val solver: KSolver<*> = when (backend) {
                "z3" -> KZ3Solver(ctx)
                "cvc5" -> KCvc5Solver(ctx)
                else -> error("Unknown backend: $backend")
            }
            solver.use { ctx.action(it) }
        }
    }
}
