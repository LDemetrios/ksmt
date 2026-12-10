package io.ksmt.solver.runner

import com.jetbrains.rd.framework.createAbstractBuffer
import io.ksmt.KContext
import io.ksmt.runner.serializer.AstDeserializer
import io.ksmt.runner.serializer.AstSerializationCtx
import io.ksmt.runner.serializer.AstSerializer
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KSort
import io.ksmt.KAst
import io.ksmt.expr.KConst
import io.ksmt.expr.KExpr
import io.ksmt.expr.KApp
import io.ksmt.expr.KArrayLambda
import io.ksmt.expr.KArray2Lambda
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class AstSerializationTest {
    @Test
    fun testSetOperationsRoundTrip() = KContext(simplificationMode = KContext.SimplificationMode.NO_SIMPLIFY).use { source ->
        KContext(simplificationMode = KContext.SimplificationMode.NO_SIMPLIFY).use { target ->
            val expressions = with(source) {
                val s = mkConst("s", mkSetSort(intSort))
                val t = singleton(2.expr)
                val x = mkConst("x", intSort)
                listOf(
                    t, s union t, s intersect t, s difference t, s has 2.expr, s subset t,
                    s.card(), s.choose(), s.inserting(3.expr), s.isEmpty(), s.isSingleton(),
                    s.map { it + 1.expr }, s.filter { it gt 0.expr },
                    s.all { it gt 0.expr }, s.some { it gt 0.expr },
                    mkSetEmpty(s.sort), universe(intSort), s.complement(),
                    mkSetRange(1.expr, 5.expr),
                    mkSetComprehension(listOf(x.decl), x gt 0.expr, x + 1.expr),
                    s.fold(0.expr) { element, accumulator -> element + accumulator },
                    s.fold(falseExpr) { element, accumulator -> (element gt 0.expr) or accumulator },
                    s.map { it gt 0.expr }
                )
            }
            val writerCtx = AstSerializationCtx().apply { initCtx(source) }
            val readerCtx = AstSerializationCtx().apply { initCtx(target) }
            for (expr in expressions) {
                val buffer = createAbstractBuffer()
                AstSerializer(writerCtx, buffer).serializeAst(expr)
                buffer.rewind()
                val converted = AstDeserializer(readerCtx, buffer).deserializeAst() as KExpr<*>
                assertSameShape(expr, converted)
            }
        }
    }

    private fun assertSameShape(source: KExpr<*>, target: KExpr<*>) {
        assertEquals(source::class, target::class)
        assertEquals(source.sort, target.sort)
        when (source) {
            is KConst<*> -> Unit // The receiver assigns fresh declaration names.
            is KArrayLambda<*, *> -> assertSameShape(source.body, (target as KArrayLambda<*, *>).body)
            is KArray2Lambda<*, *, *> -> assertSameShape(source.body, (target as KArray2Lambda<*, *, *>).body)
            is KApp<*, *> -> {
                target as KApp<*, *>
                assertEquals(source.decl, target.decl)
                assertEquals(source.args.size, target.args.size)
                source.args.zip(target.args).forEach { (a, b) -> assertSameShape(a, b) }
            }
            else -> error("Unexpected expression: $source")
        }
    }

    @Test
    fun testChooseDeclarationRoundTrip() = KContext().use { source ->
        KContext().use { target ->
            val declaration = source.mkSetChooseDecl(source.mkSetSort(source.intSort))
            val writerCtx = AstSerializationCtx().apply { initCtx(source) }
            val readerCtx = AstSerializationCtx().apply { initCtx(target) }
            val buffer = createAbstractBuffer()
            AstSerializer(writerCtx, buffer).serializeAst(declaration)
            buffer.rewind()
            assertEquals(declaration, AstDeserializer(readerCtx, buffer).deserializeAst())
        }
    }

    @Test
    fun testNestedSetSortRoundTrip() = KContext().use { source ->
        KContext().use { target ->
            val sort = source.mkSetSort(source.mkSetSort(source.mkUninterpretedSort("Element")))
            val writerCtx = AstSerializationCtx().apply { initCtx(source) }
            val readerCtx = AstSerializationCtx().apply { initCtx(target) }
            val buffer = createAbstractBuffer()
            AstSerializer(writerCtx, buffer).serializeAst(sort)
            buffer.rewind()
            val converted = AstDeserializer(readerCtx, buffer).deserializeAst() as KSetSort<*>
            assertEquals(sort, converted)
            assertSame(target, converted.ctx)
            assertSame(target, converted.elementSort.ctx)
        }
    }

    @Test
    fun testArrayAndSetExpressionsRoundTrip() = KContext().use { source ->
        KContext().use { target ->
            val sorts = with(source) {
                listOf<KSort>(
                    mkArraySort(intSort, boolSort),
                    mkSetSort(intSort),
                    mkArraySort(intSort, mkSetSort(boolSort)),
                    mkSetSort(mkArraySort(intSort, boolSort))
                )
            }
            val asts: List<KAst> = sorts + sorts.map { source.mkConst("x", it) } +
                source.mkSetEmpty(source.mkSetSort(source.intSort))
            val writerCtx = AstSerializationCtx().apply { initCtx(source) }
            val readerCtx = AstSerializationCtx().apply { initCtx(target) }
            for (ast in asts) {
                val buffer = createAbstractBuffer()
                AstSerializer(writerCtx, buffer).serializeAst(ast)
                buffer.rewind()
                val converted = AstDeserializer(readerCtx, buffer).deserializeAst()
                if (ast is KExpr<*>) {
                    assertEquals(ast.sort, (converted as KExpr<*>).sort)
                    if (ast !is KConst<*>) {
                        assertEquals(ast.toString(), converted.toString())
                    }
                } else {
                    assertEquals(ast, converted)
                }
                assertSame(target, converted.ctx)
                val reverseBuffer = createAbstractBuffer()
                AstSerializer(readerCtx, reverseBuffer).serializeAst(converted)
                reverseBuffer.rewind()
                assertSame(ast, AstDeserializer(writerCtx, reverseBuffer).deserializeAst())
            }
        }
    }
}
