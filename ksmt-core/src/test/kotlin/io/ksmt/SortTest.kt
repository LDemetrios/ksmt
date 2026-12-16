package io.ksmt

import io.ksmt.sort.KSort
import io.ksmt.solver.KTheory
import io.ksmt.utils.KExprTheoryRequirement
import io.ksmt.utils.sampleValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

class SortTest {
    @Test
    fun testSetSort() = KContext().use { ctx ->
        with(ctx) {
            val sort = mkSetSort(intSort)
            assertSame(sort, mkSetSort(intSort))
            assertSame(intSort, sort.elementSort)
            assertNotEquals<KSort>(sort, mkSetSort(boolSort))
            assertEquals("(Set (Set Int))", mkSetSort(sort).toString())
            assertEquals(sort, mkConst("s", sort).sort)
        }
    }

    @Test
    fun testArraySort() = KContext().use { ctx ->
        with(ctx) {
            val sort = mkArraySort(intSort, boolSort)
            assertSame(sort, mkArraySort(intSort, boolSort))
            assertSame(intSort, sort.domain)
            assertSame(boolSort, sort.range)
            assertNotEquals<KSort>(sort, mkArraySort(boolSort, intSort))
            assertEquals("(Array Int Bool)", sort.toString())
        }
    }

    @Test
    fun testNestedSetDefaultValueAndRequirements() = KContext().use { ctx ->
        with(ctx) {
            val sort = mkSetSort(mkSetSort(intSort))
            val empty = mkSetEmpty(sort)
            assertSame(empty, sort.sampleValue())
            assertSame(empty, empty.decl.apply(emptyList()))
            val requirements = KExprTheoryRequirement(this)
            requirements.apply(mkConst("s", sort))
            assertEquals(setOf(KTheory.FS, KTheory.LIA), requirements.usedTheories)
            val array = mkArraySort(boolSort, sort).sampleValue()
            assertEquals(mkArrayConst(mkArraySort(boolSort, sort), empty), array)
        }
    }

    @Test
    fun testContextChecks() {
        KContext().use { ctx ->
            KContext().use { other ->
                assertFailsWith<IllegalArgumentException> { ctx.mkSetSort(other.intSort) }
            }
            ctx.close()
            assertFailsWith<IllegalStateException> { ctx.mkSetSort(ctx.intSort) }
        }
    }
}
