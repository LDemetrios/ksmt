package io.ksmt

import io.ksmt.expr.rewrite.KExprSubstitutor
import io.ksmt.expr.rewrite.simplify.KExprSimplifier
import io.ksmt.expr.KSetChoose
import io.ksmt.expr.KSetComprehension
import io.ksmt.sort.KIntSort
import io.ksmt.sort.KBoolSort
import io.ksmt.utils.uncheckedCast
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class SetOperationsTest {
    @Test
    fun testUniverseComplementAndFoldSimplification() = KContext().use { ctx ->
        with(ctx) {
            val simplify = KExprSimplifier(this)
            val universe = universe(intSort)
            assertSame(universe, universe(intSort))
            assertEquals(universe, empty(intSort).complement())
            assertEquals(empty(intSort), universe.complement())
            assertEquals(empty(intSort), simplify.apply(mkSetComplementNoSimplify(universe)))
            assertEquals(empty(intSort), mkSetRange(3.expr, 1.expr))
            assertEquals(singleton(2.expr), mkSetRange(2.expr, 2.expr))
            assertSame(mkSetRangeNoSimplify(1.expr, 3.expr), mkSetRangeNoSimplify(1.expr, 3.expr))
            assertEquals(trueExpr, simplify.apply(mkSetRange(1.expr, 3.expr) has 3.expr))
            assertEquals(falseExpr, simplify.apply(mkSetRange(1.expr, 3.expr) has 4.expr))
            assertEquals(3.expr, simplify.apply(mkSetRange(1.expr, 3.expr).card()))
            assertEquals(7.expr, empty(intSort).fold(7.expr) { element, acc -> element + acc })
            assertEquals(9.expr, simplify.apply(singleton(2.expr).fold(7.expr) { element, acc -> element + acc }))
            val orderDependent = mkSetOf(1.expr, 2.expr).fold(0.expr) { element, acc -> element - acc }
            kotlin.test.assertTrue(orderDependent is io.ksmt.expr.KSetFold<*, *>)
        }
    }

    @Test
    fun testComprehensionSubstitutionAndValidation(): Unit = KContext().use { ctx ->
        with(ctx) {
            val x = mkFreshConst("x", intSort)
            val free = mkConst("free", intSort)
            assertEquals(empty(intSort), mkSetComprehension(listOf(x.decl), falseExpr, x))
            val comprehension = mkSetComprehension(listOf(x.decl), x eq free, x + free)
            val substitution = KExprSubstitutor(this).apply {
                substitute(x, 100.expr)
                substitute(free, 2.expr)
            }
            // The bound x is protected in both lambdas; only free is replaced.
            val restored = substitution.apply(comprehension) as KSetComprehension<KIntSort>
            val simplify = KExprSimplifier(this)
            assertEquals(trueExpr, simplify.apply(
                mkArraySelect<KIntSort, KBoolSort>(restored.predicate.uncheckedCast(), 2.expr)
            ))
            assertEquals(4.expr, simplify.apply(
                mkArraySelect<KIntSort, KIntSort>(restored.generator.uncheckedCast(), 2.expr)
            ))
            assertFailsWith<IllegalArgumentException> {
                mkSetComprehension(mkArrayLambda(x.decl, falseExpr), mkArrayLambda(mkFreshConstDecl("b", boolSort), x))
            }
            assertFailsWith<IllegalArgumentException> { mkSetComprehension(emptyList(), trueExpr, x) }
            KContext().use { other ->
                assertFailsWith<IllegalArgumentException> { mkSetUniverse(other.mkSetSort(other.intSort)) }
                assertFailsWith<IllegalArgumentException> {
                    mkSetComplement(other.mkSetEmpty(other.mkSetSort(other.intSort)))
                }
            }
        }
    }

    @Test
    fun testChooseModelEqualityWithSimplificationDisabled() = KContext(
        simplificationMode = KContext.SimplificationMode.NO_SIMPLIFY
    ).use { ctx ->
        with(ctx) {
            val set = mkSetOf(1.expr, 2.expr)
            val equality = mkEq(set, empty(intSort))
            assertEquals(falseExpr, KExprSimplifier(this).apply(equality))
            assertEquals(trueExpr, KExprSimplifier(this).apply(mkEq(set, mkSetOf(2.expr, 1.expr))))
        }
    }

    @Test
    fun testChooseSimplificationAndSort() = KContext().use { ctx ->
        with(ctx) {
            assertEquals(1.expr, singleton(1.expr).choose())
            assertEquals(1.expr, mkSetOf(1.expr, 1.expr).choose())
            val set = mkSetOf(1.expr, 2.expr)
            assertEquals(intSort, set.choose().sort)
            assertSame(mkSetChooseNoSimplify(set), mkSetChooseNoSimplify(set))
            kotlin.test.assertTrue(set.choose() is KSetChoose<*>)
            kotlin.test.assertTrue(empty(intSort).choose() is KSetChoose<*>)
            KContext().use { other ->
                assertFailsWith<IllegalArgumentException> {
                    mkSetChoose(other.mkSetEmpty(other.mkSetSort(other.intSort)))
                }
            }
        }
    }

    @Test
    fun testDslAndConcreteSets() = KContext().use { ctx ->
        with(ctx) {
            val set = mkSetOf(1.expr, 2.expr, 2.expr)
            val simplify = KExprSimplifier(this)
            assertEquals(0.expr, empty(intSort).card())
            assertEquals(0.expr, simplify.apply(mkSetCardNoSimplify(empty(intSort))))
            assertEquals(2.expr, simplify.apply(set.card()))
            assertEquals(trueExpr, set has 1.expr)
            assertEquals(trueExpr, 1.expr isIn set)
            assertEquals(trueExpr, empty(intSort).isEmpty())
            assertEquals(trueExpr, singleton(1.expr).isSingleton())
            assertEquals(trueExpr, simplify.apply(((set + 3.expr) - 1.expr) subset mkSetOf(2.expr, 3.expr)))
            assertEquals(trueExpr, simplify.apply((set intersect singleton(2.expr)).isSingleton()))
            assertEquals(trueExpr, simplify.apply((set difference set).isEmpty()))
            assertEquals(trueExpr, simplify.apply(set.all { it gt 0.expr }))
            assertEquals(falseExpr, simplify.apply(set.some { it gt 2.expr }))
            assertEquals(1.expr, simplify.apply(set.filter { it gt 1.expr }.card()))
            assertEquals(1.expr, simplify.apply(set.map { 0.expr }.card()))
        }
    }

    @Test
    fun testSymbolicDuplicatesAndSubstitution() = KContext().use { ctx ->
        with(ctx) {
            val x = mkConst("x", intSort)
            val y = mkConst("y", intSort)
            val card = mkSetOf(x, y).card()
            val substitution = KExprSubstitutor(this).apply { substitute(y, x) }
            assertEquals(1.expr, KExprSimplifier(this).apply(substitution.apply(card)))
            val raw = mkSetContainsNoSimplify(mkSetSingletonNoSimplify(x), y)
            assertEquals(trueExpr, KExprSimplifier(this).apply(substitution.apply(raw)))
        }
    }

    @Test
    fun testInterningAndSortChecks() = KContext().use { ctx ->
        with(ctx) {
            val set = mkConst("s", mkSetSort(mkBvSort(8u)))
            assertSame(mkSetUnionNoSimplify(set, set), mkSetUnionNoSimplify(set, set))
            assertSame(mkSetSingletonNoSimplify(mkBv(1)), mkSetSingletonNoSimplify(mkBv(1)))
            assertFailsWith<IllegalArgumentException> { mkSetContains(set, mkBv(0, mkBvSort(32u))) }
            KContext().use { other ->
                assertFailsWith<IllegalArgumentException> {
                    mkSetUnion(set, other.mkConst("s", other.mkSetSort(other.mkBvSort(8u))))
                }
            }
            assertFailsWith<IllegalArgumentException> { mkSetOf<io.ksmt.sort.KIntSort>() }
        }
    }
}
