package io.ksmt.expr

import io.ksmt.KContext
import io.ksmt.decl.KDecl
import io.ksmt.expr.transformer.KTransformerBase
import io.ksmt.expr.printer.ExpressionPrinter
import io.ksmt.sort.KArraySort
import io.ksmt.sort.KArray2Sort
import io.ksmt.sort.KArraySortBase
import io.ksmt.sort.KBoolSort
import io.ksmt.sort.KIntSort
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KSort
import io.ksmt.utils.uncheckedCast

/** The integers in an inclusive interval; an inverted interval denotes the empty set. */
class KSetRange internal constructor(
    ctx: KContext,
    val low: KExpr<KIntSort>,
    val high: KExpr<KIntSort>
) : KApp<KSetSort<KIntSort>, KIntSort>(ctx) {
    override val sort: KSetSort<KIntSort> = ctx.mkSetSort(ctx.intSort)
    override val args: List<KExpr<KIntSort>> get() = listOf(low, high)
    override val decl: KDecl<KSetSort<KIntSort>> get() = ctx.mkSetRangeDecl()
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<KIntSort>> = transformer.transform(this)
}

/** A finite universe shared by all sets of this sort; this is not the whole element domain. */
class KSetUniverse<E : KSort> internal constructor(
    ctx: KContext,
    override val sort: KSetSort<E>
) : KApp<KSetSort<E>, KSort>(ctx) {
    override val args: List<KExpr<KSort>> get() = emptyList()
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetUniverseDecl(sort)
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
    override fun print(printer: ExpressionPrinter) = printer.append("(as set.universe $sort)")
}

/** Complement relative to the finite universe of this set sort. */
class KSetComplement<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>
) : KApp<KSetSort<E>, KSetSort<E>>(ctx) {
    override val sort: KSetSort<E> = set.sort
    override val args: List<KExpr<KSetSort<E>>> get() = listOf(set)
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetComplementDecl(set.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
}

/** Experimental comprehension: the finite image of generator where predicate holds. */
class KSetComprehension<E : KSort> internal constructor(
    ctx: KContext,
    val predicate: KExpr<KArraySortBase<KBoolSort>>,
    val generator: KExpr<KArraySortBase<E>>
) : KApp<KSetSort<E>, KSort>(ctx) {
    override val sort: KSetSort<E> = ctx.mkSetSort(generator.sort.range)
    override val args: List<KExpr<KSort>> get() = listOf(predicate, generator).uncheckedCast()
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetComprehensionDecl(predicate.sort, generator.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
}

/** Experimental fold. The order of visiting set elements is unspecified. */
class KSetFold<E : KSort, R : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>,
    val initial: KExpr<R>,
    val function: KExpr<KArray2Sort<E, R, R>>
) : KApp<R, KSort>(ctx) {
    override val sort: R = initial.sort
    override val args: List<KExpr<KSort>> get() = listOf(set, initial, function).uncheckedCast()
    override val decl: KDecl<R> get() = ctx.mkSetFoldDecl(set.sort, initial.sort, function.sort)
    override fun accept(transformer: KTransformerBase): KExpr<R> = transformer.transform(this)
    override fun print(printer: ExpressionPrinter) {
        with(printer) {
            append("(set.fold ")
            append(function)
            append(" ")
            append(initial)
            append(" ")
            append(set)
            append(")")
        }
    }
}

/** A stable choice of an element; empty sets have an unspecified result of the element sort. */
class KSetChoose<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>
) : KApp<E, KSetSort<E>>(ctx) {
    override val sort: E = set.sort.elementSort
    override val args: List<KExpr<KSetSort<E>>> get() = listOf(set)
    override val decl: KDecl<E> get() = ctx.mkSetChooseDecl(set.sort)
    override fun accept(transformer: KTransformerBase): KExpr<E> = transformer.transform(this)
}

class KSetInserting<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>,
    val value: KExpr<E>
) : KApp<KSetSort<E>, KSort>(ctx) {
    override val sort: KSetSort<E> = set.sort
    override val args: List<KExpr<KSort>> get() = listOf(set, value).uncheckedCast()
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetInsertingDecl(set.sort, value.sort)
    override fun print(printer: ExpressionPrinter) {
        with(printer) {
            append("(set.insert ")
            append(value)
            append(" ")
            append(set)
            append(")")
        }
    }
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
}

class KSetIsEmpty<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>
) : KApp<KBoolSort, KSetSort<E>>(ctx) {
    override val sort: KBoolSort = ctx.boolSort
    override val args: List<KExpr<KSetSort<E>>> get() = listOf(set)
    override val decl: KDecl<KBoolSort> get() = ctx.mkSetIsEmptyDecl(set.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KBoolSort> = transformer.transform(this)
}

class KSetIsSingleton<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>
) : KApp<KBoolSort, KSetSort<E>>(ctx) {
    override val sort: KBoolSort = ctx.boolSort
    override val args: List<KExpr<KSetSort<E>>> get() = listOf(set)
    override val decl: KDecl<KBoolSort> get() = ctx.mkSetIsSingletonDecl(set.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KBoolSort> = transformer.transform(this)
}


/** Singleton operation on finite sets. */
class KSetSingleton<E : KSort> internal constructor(
    ctx: KContext,
    val value: KExpr<E>
) : KApp<KSetSort<E>, E>(ctx) {
    override val sort: KSetSort<E> = ctx.mkSetSort(value.sort)
    override val args: List<KExpr<E>> get() = listOf(value)
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetSingletonDecl(value.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
}

/** Union operation on finite sets. */
class KSetUnion<E : KSort> internal constructor(
    ctx: KContext,
    val lhs: KExpr<KSetSort<E>>,
    val rhs: KExpr<KSetSort<E>>
) : KApp<KSetSort<E>, KSort>(ctx) {
    override val sort: KSetSort<E> = lhs.sort
    override val args: List<KExpr<KSort>> get() = listOf(lhs, rhs).uncheckedCast()
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetUnionDecl(lhs.sort, rhs.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
}

/** Intersect operation on finite sets. */
class KSetIntersect<E : KSort> internal constructor(
    ctx: KContext,
    val lhs: KExpr<KSetSort<E>>,
    val rhs: KExpr<KSetSort<E>>
) : KApp<KSetSort<E>, KSort>(ctx) {
    override val sort: KSetSort<E> = lhs.sort
    override val args: List<KExpr<KSort>> get() = listOf(lhs, rhs).uncheckedCast()
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetIntersectDecl(lhs.sort, rhs.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
}

/** Difference operation on finite sets. */
class KSetDifference<E : KSort> internal constructor(
    ctx: KContext,
    val lhs: KExpr<KSetSort<E>>,
    val rhs: KExpr<KSetSort<E>>
) : KApp<KSetSort<E>, KSort>(ctx) {
    override val sort: KSetSort<E> = lhs.sort
    override val args: List<KExpr<KSort>> get() = listOf(lhs, rhs).uncheckedCast()
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetDifferenceDecl(lhs.sort, rhs.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
}

/** Contains operation on finite sets. */
class KSetContains<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>,
    val value: KExpr<E>
) : KApp<KBoolSort, KSort>(ctx) {
    override val sort: KBoolSort = ctx.boolSort
    override val args: List<KExpr<KSort>> get() = listOf(set, value).uncheckedCast()
    override val decl: KDecl<KBoolSort> get() = ctx.mkSetContainsDecl(set.sort, value.sort)
    override fun print(printer: ExpressionPrinter) {
        with(printer) {
            append("(set.member ")
            append(value)
            append(" ")
            append(set)
            append(")")
        }
    }
    override fun accept(transformer: KTransformerBase): KExpr<KBoolSort> = transformer.transform(this)
}

/** Subset operation on finite sets. */
class KSetSubset<E : KSort> internal constructor(
    ctx: KContext,
    val lhs: KExpr<KSetSort<E>>,
    val rhs: KExpr<KSetSort<E>>
) : KApp<KBoolSort, KSort>(ctx) {
    override val sort: KBoolSort = ctx.boolSort
    override val args: List<KExpr<KSort>> get() = listOf(lhs, rhs).uncheckedCast()
    override val decl: KDecl<KBoolSort> get() = ctx.mkSetSubsetDecl(lhs.sort, rhs.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KBoolSort> = transformer.transform(this)
}

/** Card operation on finite sets. */
class KSetCard<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>
) : KApp<KIntSort, KSetSort<E>>(ctx) {
    override val sort: KIntSort = ctx.intSort
    override val args: List<KExpr<KSetSort<E>>> get() = listOf(set)
    override val decl: KDecl<KIntSort> get() = ctx.mkSetCardDecl(set.sort)
    override fun accept(transformer: KTransformerBase): KExpr<KIntSort> = transformer.transform(this)
}

/** Map operation on finite sets. Higher-order set support is experimental in the native solvers. */
class KSetMap<E : KSort, R : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>,
    val function: KExpr<KArraySort<E, R>>
) : KApp<KSetSort<R>, KSort>(ctx) {
    override val sort: KSetSort<R> = ctx.mkSetSort(function.sort.range)
    override val args: List<KExpr<KSort>> get() = listOf(set, function).uncheckedCast()
    override val decl: KDecl<KSetSort<R>> get() = ctx.mkSetMapDecl(set.sort, function.sort)
    override fun print(printer: ExpressionPrinter) {
        with(printer) {
            append("(set.map ")
            append(function)
            append(" ")
            append(set)
            append(")")
        }
    }
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<R>> = transformer.transform(this)
}

/** Filter operation on finite sets. Higher-order set support is experimental in the native solvers. */
class KSetFilter<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>,
    val predicate: KExpr<KArraySort<E, KBoolSort>>
) : KApp<KSetSort<E>, KSort>(ctx) {
    override val sort: KSetSort<E> = set.sort
    override val args: List<KExpr<KSort>> get() = listOf(set, predicate).uncheckedCast()
    override val decl: KDecl<KSetSort<E>> get() = ctx.mkSetFilterDecl(set.sort, predicate.sort)
    override fun print(printer: ExpressionPrinter) {
        with(printer) {
            append("(set.filter ")
            append(predicate)
            append(" ")
            append(set)
            append(")")
        }
    }
    override fun accept(transformer: KTransformerBase): KExpr<KSetSort<E>> = transformer.transform(this)
}

/** All operation on finite sets. Higher-order set support is experimental in the native solvers. */
class KSetAll<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>,
    val predicate: KExpr<KArraySort<E, KBoolSort>>
) : KApp<KBoolSort, KSort>(ctx) {
    override val sort: KBoolSort = ctx.boolSort
    override val args: List<KExpr<KSort>> get() = listOf(set, predicate).uncheckedCast()
    override val decl: KDecl<KBoolSort> get() = ctx.mkSetAllDecl(set.sort, predicate.sort)
    override fun print(printer: ExpressionPrinter) {
        with(printer) {
            append("(set.all ")
            append(predicate)
            append(" ")
            append(set)
            append(")")
        }
    }
    override fun accept(transformer: KTransformerBase): KExpr<KBoolSort> = transformer.transform(this)
}

/** Some operation on finite sets. Higher-order set support is experimental in the native solvers. */
class KSetSome<E : KSort> internal constructor(
    ctx: KContext,
    val set: KExpr<KSetSort<E>>,
    val predicate: KExpr<KArraySort<E, KBoolSort>>
) : KApp<KBoolSort, KSort>(ctx) {
    override val sort: KBoolSort = ctx.boolSort
    override val args: List<KExpr<KSort>> get() = listOf(set, predicate).uncheckedCast()
    override val decl: KDecl<KBoolSort> get() = ctx.mkSetSomeDecl(set.sort, predicate.sort)
    override fun print(printer: ExpressionPrinter) {
        with(printer) {
            append("(set.some ")
            append(predicate)
            append(" ")
            append(set)
            append(")")
        }
    }
    override fun accept(transformer: KTransformerBase): KExpr<KBoolSort> = transformer.transform(this)
}
