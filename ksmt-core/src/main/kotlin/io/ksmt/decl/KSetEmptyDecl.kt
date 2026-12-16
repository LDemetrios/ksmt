package io.ksmt.decl

import io.ksmt.KContext
import io.ksmt.expr.KApp
import io.ksmt.expr.KExpr
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KSort

class KSetEmptyDecl<E : KSort> internal constructor(
    ctx: KContext,
    sort: KSetSort<E>
) : KConstDecl<KSetSort<E>>(ctx, "set.empty", sort) {
    override fun apply(args: List<KExpr<*>>): KApp<KSetSort<E>, *> {
        checkArgSorts(args)
        return ctx.mkSetEmpty(sort)
    }
}
