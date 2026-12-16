package io.ksmt.solver.z3

import com.microsoft.z3.Context
import com.microsoft.z3.Native
import com.microsoft.z3.enumerations.Z3_sort_kind
import io.ksmt.KContext
import io.ksmt.expr.KExpr
import io.ksmt.sort.KSort
import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.KTheory
import kotlin.time.Duration.Companion.seconds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.Ignore
import kotlin.test.assertTrue

class SetSortTest {
    companion object {
        init {
            KZ3Solver(KContext()).close()
        }
    }

    @Test
    fun testSetSortConversion() = KContext().use { ctx ->
        Context().use { native ->
            val internalizerCtx = KZ3Context(ctx, native)
            val converterCtx = KZ3Context(ctx, native)
            val internalizer = KZ3SortInternalizer(internalizerCtx)
            try {
                val converter = KZ3ExprConverter(ctx, converterCtx)
                val sorts = with(ctx) {
                    listOf(
                        mkSetSort(intSort),
                        mkSetSort(mkSetSort(bv8Sort)),
                        mkSetSort(mkUninterpretedSort("Element")),
                        mkArraySort(intSort, mkSetSort(boolSort))
                    )
                }
                for (sort in sorts) {
                    val nativeSort = internalizer.internalizeZ3Sort(sort)
                    assertEquals(sort, converter.convertNativeSort(nativeSort))
                }
                val nativeSet = internalizer.internalizeZ3Sort(ctx.mkSetSort(ctx.intSort))
                assertTrue(Native.isFiniteSetSort(internalizerCtx.nCtx, nativeSet))
                assertEquals(Z3_sort_kind.Z3_UNKNOWN_SORT.toInt(), Native.getSortKind(internalizerCtx.nCtx, nativeSet))
                assertEquals(ctx.intSort, converter.convertNativeSort(
                    Native.getFiniteSetSortBasis(internalizerCtx.nCtx, nativeSet)))
                val empty = ctx.mkSetEmpty(ctx.mkSetSort(ctx.intSort))
                val nativeEmpty = with(KZ3ExprInternalizer(ctx, internalizerCtx)) { empty.internalizeExpr() }
                assertEquals<KExpr<*>>(empty, with(converter) { nativeEmpty.convertExpr<KSort>() })
            } finally {
                converterCtx.releaseNativeMemory()
                internalizerCtx.releaseNativeMemory()
            }
        }
    }

    @Test
    fun testNativeCardinalityAndSingletonCheckAreAvailable() = KContext(
        simplificationMode = KContext.SimplificationMode.NO_SIMPLIFY
    ).use { ctx ->
        KZ3Solver(ctx).use { solver ->
            with(ctx) {
                solver.assert(empty(intSort).card() eq 0.expr)
                solver.assert(singleton(1.expr).card() eq 1.expr)
                solver.assert(singleton(1.expr).isSingleton())
                assertEquals(KSolverStatus.SAT, solver.check())
            }
        }
    }

    @Test
    @Ignore("Z3 native finite-set cardinality is unsound; enable after upgrading to a verified fixed version")
    fun testNativeUnionCardinalityRegression() = KContext(
        simplificationMode = KContext.SimplificationMode.NO_SIMPLIFY
    ).use { ctx ->
        KZ3Solver(ctx).use { solver ->
            with(ctx) {
                val s = mkConst("s", mkSetSort(intSort))
                val t = mkConst("t", s.sort)
                solver.assert(s eq mkSetOf(1.expr, 2.expr))
                solver.assert(t eq mkSetOf(2.expr, 3.expr))
                solver.assert((s union t).card() neq 3.expr)
                assertEquals(KSolverStatus.UNSAT, solver.check(10.seconds))
            }
        }
    }

    @Test
    fun testSimplifiedCardinalityNeedsNoNativeSupport() = KContext().use { ctx ->
        KZ3Solver(ctx).use { solver ->
            with(ctx) {
                val cardinality = mkSetOf(1.expr, 2.expr, 2.expr).card()
                assertEquals(2.expr, cardinality)
                assertEquals(trueExpr, singleton(1.expr).isSingleton())
                solver.assert(cardinality eq 2.expr)
                assertEquals(KSolverStatus.SAT, solver.check())
            }
        }
    }

    @Test
    fun testEmptySetConstraint() = KContext().use { ctx ->
        KZ3Solver(ctx).use { solver ->
            solver.configure { optimizeForTheories(setOf(KTheory.FS, KTheory.LIA), quantifiersAllowed = false) }
            val empty = ctx.mkSetEmpty(ctx.mkSetSort(ctx.intSort))
            val set = ctx.mkConst("s", empty.sort)
            solver.assert(ctx.mkEq(set, empty))
            assertEquals(KSolverStatus.SAT, solver.check())
            assertEquals(empty, solver.model().eval(set))
        }
    }
}
