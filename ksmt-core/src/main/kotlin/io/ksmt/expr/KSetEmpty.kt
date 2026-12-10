package io.ksmt.expr

import io.ksmt.KContext
import io.ksmt.cache.hash
import io.ksmt.cache.structurallyEqual
import io.ksmt.decl.KDecl
import io.ksmt.expr.printer.ExpressionPrinter
import io.ksmt.expr.transformer.KTransformerBase
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KSort

/** The empty finite set. */
class KSetEmpty<E : KSort> internal constructor(
    ctx: KContext,
    override val sort: KSetSort<E>
) : KInterpretedValue<KSetSort<E>>(ctx) {
    override val decl: KDecl<KSetSort<E>>
        get() = ctx.mkSetEmptyDecl(sort)

    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)

    override fun print(printer: ExpressionPrinter) {
        printer.append("(as set.empty $sort)")
    }

    override fun internHashCode(): Int = hash(sort)

    override fun internEquals(other: Any): Boolean = structurallyEqual(other, { sort })
}
