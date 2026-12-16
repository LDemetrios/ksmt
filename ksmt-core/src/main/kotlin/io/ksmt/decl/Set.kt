package io.ksmt.decl

import io.ksmt.KContext
import io.ksmt.expr.KApp
import io.ksmt.expr.KExpr
import io.ksmt.sort.KArraySort
import io.ksmt.sort.KArray2Sort
import io.ksmt.sort.KArraySortBase
import io.ksmt.sort.KBoolSort
import io.ksmt.sort.KIntSort
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KSort

class KSetUniverseDecl<E : KSort> internal constructor(
    ctx: KContext,
    sort: KSetSort<E>
) : KFuncDecl<KSetSort<E>>(ctx, "set.universe", sort, emptyList()) {
    override fun apply(args: List<KExpr<*>>): KApp<KSetSort<E>, *> {
        checkArgSorts(args)
        return ctx.mkSetUniverse(sort)
    }
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetRangeDecl internal constructor(
    ctx: KContext
) : KFuncDecl2<KSetSort<KIntSort>, KIntSort, KIntSort>(
    ctx, "set.range", ctx.mkSetSort(ctx.intSort), ctx.intSort, ctx.intSort
) {
    override fun KContext.apply(arg0: KExpr<KIntSort>, arg1: KExpr<KIntSort>): KApp<KSetSort<KIntSort>, *> =
        mkSetRangeNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetComplementDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>
) : KFuncDecl1<KSetSort<E>, KSetSort<E>>(ctx, "set.complement", set, set) {
    override fun KContext.apply(arg: KExpr<KSetSort<E>>): KApp<KSetSort<E>, KSetSort<E>> =
        mkSetComplementNoSimplify(arg)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetComprehensionDecl<E : KSort> internal constructor(
    ctx: KContext,
    predicate: KArraySortBase<KBoolSort>,
    generator: KArraySortBase<E>
) : KFuncDecl2<KSetSort<E>, KArraySortBase<KBoolSort>, KArraySortBase<E>>(
    ctx, "set.comprehension", ctx.mkSetSort(generator.range), predicate, generator
) {
    override fun KContext.apply(
        arg0: KExpr<KArraySortBase<KBoolSort>>, arg1: KExpr<KArraySortBase<E>>
    ): KApp<KSetSort<E>, *> = mkSetComprehensionNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetFoldDecl<E : KSort, R : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>,
    initial: R,
    function: KArray2Sort<E, R, R>
) : KFuncDecl3<R, KSetSort<E>, R, KArray2Sort<E, R, R>>(
    ctx, "set.fold", initial, set, initial, function
) {
    override fun KContext.apply(
        arg0: KExpr<KSetSort<E>>, arg1: KExpr<R>, arg2: KExpr<KArray2Sort<E, R, R>>
    ): KApp<R, *> = mkSetFoldNoSimplify(arg0, arg1, arg2)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetInsertingDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>,
    value: E
) : KFuncDecl2<KSetSort<E>, KSetSort<E>, E>(ctx, "set.insert", set, set, value) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<E>): KApp<KSetSort<E>, *> =
        mkSetInsertingNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetIsEmptyDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>
) : KFuncDecl1<KBoolSort, KSetSort<E>>(ctx, "set.is_empty", ctx.boolSort, set) {
    override fun KContext.apply(arg: KExpr<KSetSort<E>>): KApp<KBoolSort, KSetSort<E>> =
        mkSetIsEmptyNoSimplify(arg)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetIsSingletonDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>
) : KFuncDecl1<KBoolSort, KSetSort<E>>(ctx, "set.is_singleton", ctx.boolSort, set) {
    override fun KContext.apply(arg: KExpr<KSetSort<E>>): KApp<KBoolSort, KSetSort<E>> =
        mkSetIsSingletonNoSimplify(arg)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}


class KSetSingletonDecl<E : KSort> internal constructor(
    ctx: KContext,
    value: E
) : KFuncDecl1<KSetSort<E>, E>(ctx, "set.singleton", ctx.mkSetSort(value), value) {
    override fun KContext.apply(arg: KExpr<E>): KApp<KSetSort<E>, E> =
        mkSetSingletonNoSimplify(arg)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetUnionDecl<E : KSort> internal constructor(
    ctx: KContext,
    lhs: KSetSort<E>,
    rhs: KSetSort<E>
) : KFuncDecl2<KSetSort<E>, KSetSort<E>, KSetSort<E>>(ctx, "set.union", lhs, lhs, rhs) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<KSetSort<E>>): KApp<KSetSort<E>, *> =
        mkSetUnionNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetIntersectDecl<E : KSort> internal constructor(
    ctx: KContext,
    lhs: KSetSort<E>,
    rhs: KSetSort<E>
) : KFuncDecl2<KSetSort<E>, KSetSort<E>, KSetSort<E>>(ctx, "set.inter", lhs, lhs, rhs) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<KSetSort<E>>): KApp<KSetSort<E>, *> =
        mkSetIntersectNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetDifferenceDecl<E : KSort> internal constructor(
    ctx: KContext,
    lhs: KSetSort<E>,
    rhs: KSetSort<E>
) : KFuncDecl2<KSetSort<E>, KSetSort<E>, KSetSort<E>>(ctx, "set.minus", lhs, lhs, rhs) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<KSetSort<E>>): KApp<KSetSort<E>, *> =
        mkSetDifferenceNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetContainsDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>,
    value: E
) : KFuncDecl2<KBoolSort, KSetSort<E>, E>(ctx, "set.member", ctx.boolSort, set, value) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<E>): KApp<KBoolSort, *> =
        mkSetContainsNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetSubsetDecl<E : KSort> internal constructor(
    ctx: KContext,
    lhs: KSetSort<E>,
    rhs: KSetSort<E>
) : KFuncDecl2<KBoolSort, KSetSort<E>, KSetSort<E>>(ctx, "set.subset", ctx.boolSort, lhs, rhs) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<KSetSort<E>>): KApp<KBoolSort, *> =
        mkSetSubsetNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetChooseDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>
) : KFuncDecl1<E, KSetSort<E>>(ctx, "set.choose", set.elementSort, set) {
    override fun KContext.apply(arg: KExpr<KSetSort<E>>): KApp<E, KSetSort<E>> = mkSetChooseNoSimplify(arg)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetCardDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>
) : KFuncDecl1<KIntSort, KSetSort<E>>(ctx, "set.card", ctx.intSort, set) {
    override fun KContext.apply(arg: KExpr<KSetSort<E>>): KApp<KIntSort, KSetSort<E>> =
        mkSetCardNoSimplify(arg)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetMapDecl<E : KSort, R : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>,
    function: KArraySort<E, R>
) : KFuncDecl2<KSetSort<R>, KSetSort<E>, KArraySort<E, R>>(
    ctx, "set.map", ctx.mkSetSort(function.range), set, function
) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<KArraySort<E, R>>): KApp<KSetSort<R>, *> =
        mkSetMapNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetFilterDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>,
    predicate: KArraySort<E, KBoolSort>
) : KFuncDecl2<KSetSort<E>, KSetSort<E>, KArraySort<E, KBoolSort>>(ctx, "set.filter", set, set, predicate) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<KArraySort<E, KBoolSort>>): KApp<KSetSort<E>, *> =
        mkSetFilterNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetAllDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>,
    predicate: KArraySort<E, KBoolSort>
) : KFuncDecl2<KBoolSort, KSetSort<E>, KArraySort<E, KBoolSort>>(ctx, "set.all", ctx.boolSort, set, predicate) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<KArraySort<E, KBoolSort>>): KApp<KBoolSort, *> =
        mkSetAllNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}

class KSetSomeDecl<E : KSort> internal constructor(
    ctx: KContext,
    set: KSetSort<E>,
    predicate: KArraySort<E, KBoolSort>
) : KFuncDecl2<KBoolSort, KSetSort<E>, KArraySort<E, KBoolSort>>(ctx, "set.some", ctx.boolSort, set, predicate) {
    override fun KContext.apply(arg0: KExpr<KSetSort<E>>, arg1: KExpr<KArraySort<E, KBoolSort>>): KApp<KBoolSort, *> =
        mkSetSomeNoSimplify(arg0, arg1)
    override fun <T> accept(visitor: KDeclVisitor<T>): T = visitor.visit(this)
}
