package io.ksmt.expr.rewrite.simplify

import io.ksmt.KContext
import io.ksmt.expr.KExpr
import io.ksmt.expr.KIteExpr
import io.ksmt.expr.KSetEmpty
import io.ksmt.expr.KSetSingleton
import io.ksmt.expr.KSetInserting
import io.ksmt.expr.KSetUnion
import io.ksmt.expr.KSetIntersect
import io.ksmt.expr.KSetDifference
import io.ksmt.expr.KSetUniverse
import io.ksmt.expr.KSetRange
import io.ksmt.expr.KIntNumExpr
import io.ksmt.utils.ArithUtils.bigIntegerValue
import io.ksmt.utils.asExpr
import io.ksmt.expr.KArrayLambdaBase
import io.ksmt.sort.KArray2Sort
import io.ksmt.sort.KArraySortBase
import io.ksmt.sort.KArraySort
import io.ksmt.sort.KBoolSort
import io.ksmt.sort.KIntSort
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KSort

fun KContext.simplifySetRange(low: KExpr<KIntSort>, high: KExpr<KIntSort>): KExpr<KSetSort<KIntSort>> {
    val expression = mkSetRangeNoSimplify(low, high)
    return when {
        low == high -> mkSetSingleton(low)
        low is KIntNumExpr && high is KIntNumExpr && low.bigIntegerValue > high.bigIntegerValue ->
            mkSetEmpty(expression.sort)
        else -> expression
    }
}

fun <E : KSort> KContext.simplifySetComplement(set: KExpr<KSetSort<E>>): KExpr<KSetSort<E>> {
    ensureContextMatch(set)
    return when (set) {
        is KSetEmpty<E> -> mkSetUniverse(set.sort)
        is KSetUniverse<E> -> mkSetEmpty(set.sort)
        else -> mkSetComplementNoSimplify(set)
    }
}

fun <E : KSort> KContext.simplifySetComprehension(
    predicate: KExpr<out KArraySortBase<KBoolSort>>, generator: KExpr<out KArraySortBase<E>>
): KExpr<KSetSort<E>> {
    // Validate even when the predicate is false.
    val expression = mkSetComprehensionNoSimplify(predicate, generator)
    return if (predicate is KArrayLambdaBase<*, *> && predicate.body == falseExpr) {
        mkSetEmpty(expression.sort)
    } else {
        expression
    }
}

fun <E : KSort, R : KSort> KContext.simplifySetFold(
    set: KExpr<KSetSort<E>>, initial: KExpr<R>, function: KExpr<KArray2Sort<E, R, R>>
): KExpr<R> {
    val expression = mkSetFoldNoSimplify(set, initial, function)
    val elements = setElements(set) ?: return expression
    // Selecting an arbitrary order for multiple elements would strengthen the native semantics.
    return when (elements.size) {
        0 -> initial
        1 -> mkArraySelect(function, elements.single(), initial)
        else -> expression
    }
}

/** Elements of an explicitly constructed finite set; null for an arbitrary set. */
internal fun <E : KSort> setElements(set: KExpr<KSetSort<E>>): List<KExpr<E>>? {
    val pending = arrayListOf(set)
    val elements = linkedSetOf<KExpr<E>>()
    while (pending.isNotEmpty()) {
        when (val current = pending.removeLast()) {
            is KSetEmpty<E> -> Unit
            is KSetSingleton<E> -> elements += current.value
            is KSetInserting<E> -> {
                elements += current.value
                pending += current.set
            }
            is KSetUnion<E> -> {
                pending += current.rhs
                pending += current.lhs
            }
            else -> return null
        }
    }
    return elements.toList()
}

private fun <E : KSort> KContext.checkSets(lhs: KExpr<KSetSort<E>>, rhs: KExpr<KSetSort<E>>) {
    ensureContextMatch(lhs, rhs)
    require(lhs.sort == rhs.sort) { "Set element sorts must match" }
}

fun <E : KSort> KContext.simplifySetUnion(lhs: KExpr<KSetSort<E>>, rhs: KExpr<KSetSort<E>>): KExpr<KSetSort<E>> {
    checkSets(lhs, rhs)
    return when {
        lhs == rhs || rhs is KSetEmpty<*> -> lhs
        lhs is KSetEmpty<*> -> rhs
        else -> mkSetUnionNoSimplify(lhs, rhs)
    }
}

fun <E : KSort> KContext.simplifySetIntersect(lhs: KExpr<KSetSort<E>>, rhs: KExpr<KSetSort<E>>): KExpr<KSetSort<E>> {
    checkSets(lhs, rhs)
    if (lhs == rhs || lhs is KSetEmpty<*>) return lhs
    if (rhs is KSetEmpty<*>) return rhs
    val elements = setElements(lhs) ?: return mkSetIntersectNoSimplify(lhs, rhs)
    return elements.fold<KExpr<E>, KExpr<KSetSort<E>>>(mkSetEmpty(lhs.sort)) { result, value ->
        mkSetUnion(result, mkIte(mkSetContains(rhs, value), mkSetSingleton(value), mkSetEmpty(lhs.sort)))
    }
}

fun <E : KSort> KContext.simplifySetDifference(lhs: KExpr<KSetSort<E>>, rhs: KExpr<KSetSort<E>>): KExpr<KSetSort<E>> {
    checkSets(lhs, rhs)
    if (lhs == rhs) return mkSetEmpty(lhs.sort)
    if (lhs is KSetEmpty<*> || rhs is KSetEmpty<*>) return lhs
    val elements = setElements(lhs) ?: return mkSetDifferenceNoSimplify(lhs, rhs)
    return elements.fold<KExpr<E>, KExpr<KSetSort<E>>>(mkSetEmpty(lhs.sort)) { result, value ->
        mkSetUnion(result, mkIte(mkNot(mkSetContains(rhs, value)), mkSetSingleton(value), mkSetEmpty(lhs.sort)))
    }
}

fun <E : KSort> KContext.simplifySetContains(set: KExpr<KSetSort<E>>, value: KExpr<E>): KExpr<KBoolSort> {
    ensureContextMatch(set, value)
    require(set.sort.elementSort == value.sort) { "Set element sort mismatch" }
    return when (set) {
        is KSetEmpty<E> -> falseExpr
        is KSetSingleton<E> -> mkEq(set.value, value)
        is KSetRange -> {
            val integer = value.asExpr(intSort)
            mkAnd(mkArithGe(integer, set.low), mkArithLe(integer, set.high))
        }
        is KSetInserting<E> -> mkOr(mkSetContains(set.set, value), mkEq(set.value, value))
        is KSetUnion<E> -> mkOr(mkSetContains(set.lhs, value), mkSetContains(set.rhs, value))
        is KSetIntersect<E> -> mkAnd(mkSetContains(set.lhs, value), mkSetContains(set.rhs, value))
        is KSetDifference<E> -> mkAnd(mkSetContains(set.lhs, value), mkNot(mkSetContains(set.rhs, value)))
        is KIteExpr<KSetSort<E>> -> mkIte(
            set.condition, mkSetContains(set.trueBranch, value), mkSetContains(set.falseBranch, value)
        )
        else -> mkSetContainsNoSimplify(set, value)
    }
}

fun <E : KSort> KContext.simplifySetSubset(lhs: KExpr<KSetSort<E>>, rhs: KExpr<KSetSort<E>>): KExpr<KBoolSort> {
    checkSets(lhs, rhs)
    if (lhs == rhs) return trueExpr
    val elements = setElements(lhs) ?: return mkSetSubsetNoSimplify(lhs, rhs)
    return mkAnd(elements.map { mkSetContains(rhs, it) })
}

fun <E : KSort> KContext.simplifySetChoose(set: KExpr<KSetSort<E>>): KExpr<E> {
    ensureContextMatch(set)
    val elements = setElements(set)
    return elements?.singleOrNull() ?: mkSetChooseNoSimplify(set)
}

fun <E : KSort> KContext.simplifySetCard(set: KExpr<KSetSort<E>>): KExpr<KIntSort> {
    ensureContextMatch(set)
    if (set is KSetRange) {
        val size = mkArithAdd(listOf(mkArithSub(listOf(set.high, set.low)), mkIntNum(1)))
        return mkIte(mkArithLe(set.low, set.high), size, mkIntNum(0))
    }
    if (set is KIteExpr<KSetSort<E>>) {
        return mkIte(set.condition, mkSetCard(set.trueBranch), mkSetCard(set.falseBranch))
    }
    val elements = setElements(set) ?: return mkSetCardNoSimplify(set)
    if (elements.isEmpty()) return mkIntNum(0)
    return mkArithAdd(elements.mapIndexed { index, value ->
        val seen = mkOr(elements.take(index).map { mkEq(it, value) })
        mkIte(seen, mkIntNum(0), mkIntNum(1))
    })
}

fun <E : KSort> KContext.simplifySetInserting(
    set: KExpr<KSetSort<E>>, value: KExpr<E>
): KExpr<KSetSort<E>> {
    ensureContextMatch(set, value)
    require(set.sort.elementSort == value.sort) { "Set element sort mismatch" }
    return if (setElements(set) != null) {
        mkSetUnion(set, mkSetSingleton(value))
    } else {
        mkSetInsertingNoSimplify(set, value)
    }
}

fun <E : KSort> KContext.simplifySetIsEmpty(set: KExpr<KSetSort<E>>): KExpr<KBoolSort> {
    ensureContextMatch(set)
    val elements = setElements(set) ?: return mkSetIsEmptyNoSimplify(set)
    return mkBool(elements.isEmpty())
}

fun <E : KSort> KContext.simplifySetIsSingleton(set: KExpr<KSetSort<E>>): KExpr<KBoolSort> {
    ensureContextMatch(set)
    if (setElements(set) == null) return mkSetIsSingletonNoSimplify(set)
    return mkEq(mkSetCard(set), mkIntNum(1))
}

private fun <E : KSort, R : KSort> KContext.checkSetFunction(
    set: KExpr<KSetSort<E>>, function: KExpr<KArraySort<E, R>>
) {
    ensureContextMatch(set, function)
    require(set.sort.elementSort == function.sort.domain) { "Set function domain mismatch" }
}

fun <E : KSort, R : KSort> KContext.simplifySetMap(
    set: KExpr<KSetSort<E>>, function: KExpr<KArraySort<E, R>>
): KExpr<KSetSort<R>> {
    checkSetFunction(set, function)
    val elements = setElements(set) ?: return mkSetMapNoSimplify(set, function)
    return elements.fold<KExpr<E>, KExpr<KSetSort<R>>>(empty(function.sort.range)) { result, value ->
        mkSetUnion(result, mkSetSingleton(mkArraySelect(function, value)))
    }
}

fun <E : KSort> KContext.simplifySetFilter(
    set: KExpr<KSetSort<E>>, predicate: KExpr<KArraySort<E, KBoolSort>>
): KExpr<KSetSort<E>> {
    checkSetFunction(set, predicate)
    val elements = setElements(set) ?: return mkSetFilterNoSimplify(set, predicate)
    return elements.fold<KExpr<E>, KExpr<KSetSort<E>>>(mkSetEmpty(set.sort)) { result, value ->
        mkSetUnion(result, mkIte(mkArraySelect(predicate, value), mkSetSingleton(value), mkSetEmpty(set.sort)))
    }
}

fun <E : KSort> KContext.simplifySetAll(
    set: KExpr<KSetSort<E>>, predicate: KExpr<KArraySort<E, KBoolSort>>
): KExpr<KBoolSort> {
    checkSetFunction(set, predicate)
    val elements = setElements(set) ?: return mkSetAllNoSimplify(set, predicate)
    return mkAnd(elements.map { mkArraySelect(predicate, it) })
}

fun <E : KSort> KContext.simplifySetSome(
    set: KExpr<KSetSort<E>>, predicate: KExpr<KArraySort<E, KBoolSort>>
): KExpr<KBoolSort> {
    checkSetFunction(set, predicate)
    val elements = setElements(set) ?: return mkSetSomeNoSimplify(set, predicate)
    return mkOr(elements.map { mkArraySelect(predicate, it) })
}

fun <E : KSort> KContext.simplifyEqSet(
    lhs: KExpr<KSetSort<E>>, rhs: KExpr<KSetSort<E>>
): KExpr<KBoolSort> {
    if (setElements(lhs) == null || setElements(rhs) == null) return mkEqNoSimplify(lhs, rhs)
    return mkAnd(simplifySetSubset(lhs, rhs), simplifySetSubset(rhs, lhs))
}
