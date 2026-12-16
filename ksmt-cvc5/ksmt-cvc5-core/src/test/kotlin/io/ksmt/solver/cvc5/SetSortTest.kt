package io.ksmt.solver.cvc5

import io.github.cvc5.Solver
import io.github.cvc5.Kind
import io.ksmt.KContext
import io.ksmt.expr.KExpr
import io.ksmt.sort.KSort
import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.KTheory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SetSortTest {
    companion object {
        init {
            KContext().use { KCvc5Solver(it).close() }
        }
    }

    @Test
    fun testSetSortConversion() = KContext().use { ctx ->
        KCvc5TermManager().use { tm ->
            KCvc5Context(tm, ctx).use { internalizerCtx ->
                KCvc5Context(tm, ctx).use { converterCtx ->
                    val internalizer = KCvc5SortInternalizer(internalizerCtx)
                    val solver = tm.builder { Solver(this) }
                    val converter = KCvc5ExprConverter(ctx, converterCtx, solver)
                    val sorts = with(ctx) {
                        listOf(mkSetSort(intSort), mkSetSort(mkSetSort(bv8Sort)),
                            mkSetSort(mkUninterpretedSort("Element")), mkArraySort(intSort, mkSetSort(boolSort)))
                    }
                    for (sort in sorts) {
                        val nativeSort = with(internalizer) { sort.internalizeCvc5Sort() }
                        assertEquals(sort, converter.convertNativeSort(nativeSort))
                    }
                    val nativeSet = with(internalizer) { ctx.mkSetSort(ctx.intSort).internalizeCvc5Sort() }
                    assertTrue(nativeSet.isSet)
                    val empty = ctx.mkSetEmpty(ctx.mkSetSort(ctx.intSort))
                    val nativeEmpty = with(KCvc5ExprInternalizer(internalizerCtx, solver)) {
                        empty.internalizeExpr()
                    }
                    assertEquals<KExpr<*>>(empty, with(converter) { nativeEmpty.convertExpr<KSort>() })
                    val nativeChoose = tm.mkTerm(Kind.SET_CHOOSE, nativeEmpty)
                    val choose = with(converter) { nativeChoose.convertExpr<KSort>() }
                    assertTrue(choose is io.ksmt.expr.KSetChoose<*>)
                }
            }
        }
    }

    @Test
    fun testEmptySetConstraint() = KContext().use { ctx ->
        KCvc5Solver(ctx).use { solver ->
            solver.configure { optimizeForTheories(setOf(KTheory.FS, KTheory.LIA), quantifiersAllowed = false) }
            val empty = ctx.mkSetEmpty(ctx.mkSetSort(ctx.intSort))
            val set = ctx.mkConst("s", empty.sort)
            solver.assert(ctx.mkEq(set, empty))
            assertEquals(KSolverStatus.SAT, solver.check())
            assertEquals(empty, solver.model().eval(set))
        }
    }
}
