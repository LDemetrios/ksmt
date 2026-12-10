package io.ksmt.expr.rewrite.simplify

import io.ksmt.expr.KSetSingleton
import io.ksmt.expr.KSetInserting
import io.ksmt.expr.KSetIsEmpty
import io.ksmt.expr.KSetIsSingleton
import io.ksmt.expr.KSetUnion
import io.ksmt.expr.KSetIntersect
import io.ksmt.expr.KSetDifference
import io.ksmt.expr.KSetContains
import io.ksmt.expr.KSetSubset
import io.ksmt.expr.KSetCard
import io.ksmt.expr.KSetRange
import io.ksmt.expr.KSetUniverse
import io.ksmt.expr.KSetComplement
import io.ksmt.expr.KSetComprehension
import io.ksmt.expr.KSetFold
import io.ksmt.expr.KSetChoose
import io.ksmt.expr.KSetMap
import io.ksmt.expr.KSetFilter
import io.ksmt.expr.KSetAll
import io.ksmt.expr.KSetSome
import io.ksmt.expr.KExpr
import io.ksmt.sort.KSort
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KBoolSort
import io.ksmt.sort.KIntSort

interface KSetExprSimplifier : KExprSimplifierBase {

    override fun transform(expr: KSetRange): KExpr<KSetSort<KIntSort>> =
        simplifyExpr(expr, expr.low, expr.high) { low, high ->
            val result = ctx.simplifySetRange(low, high)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetUniverse<E>): KExpr<KSetSort<E>> = expr

    override fun <E : KSort> transform(expr: KSetComplement<E>): KExpr<KSetSort<E>> =
        simplifyExpr(expr, expr.set) { set ->
            val result = ctx.simplifySetComplement(set)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetComprehension<E>): KExpr<KSetSort<E>> =
        simplifyExpr(expr, expr.predicate, expr.generator) { predicate, generator ->
            val result = ctx.simplifySetComprehension(predicate, generator)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort, R : KSort> transform(expr: KSetFold<E, R>): KExpr<R> =
        simplifyExpr(expr, expr.set, expr.initial, expr.function) { set, initial, function ->
            val result = ctx.simplifySetFold(set, initial, function)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetInserting<E>): KExpr<KSetSort<E>> =
        simplifyExpr(expr, expr.set, expr.value) { set, value ->
            val result = ctx.simplifySetInserting(set, value)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetIsEmpty<E>): KExpr<KBoolSort> =
        simplifyExpr(expr, expr.set) { set ->
            val result = ctx.simplifySetIsEmpty(set)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetIsSingleton<E>): KExpr<KBoolSort> =
        simplifyExpr(expr, expr.set) { set ->
            val result = ctx.simplifySetIsSingleton(set)
            if (result === expr) result else rewrite(result)
        }
    override fun <E : KSort> transform(expr: KSetSingleton<E>): KExpr<KSetSort<E>> =
        simplifyExpr(expr, expr.value) { value ->
            val result = ctx.mkSetSingletonNoSimplify(value)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetUnion<E>): KExpr<KSetSort<E>> =
        simplifyExpr(expr, expr.lhs, expr.rhs) { lhs, rhs ->
            val result = ctx.simplifySetUnion(lhs, rhs)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetIntersect<E>): KExpr<KSetSort<E>> =
        simplifyExpr(expr, expr.lhs, expr.rhs) { lhs, rhs ->
            val result = ctx.simplifySetIntersect(lhs, rhs)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetDifference<E>): KExpr<KSetSort<E>> =
        simplifyExpr(expr, expr.lhs, expr.rhs) { lhs, rhs ->
            val result = ctx.simplifySetDifference(lhs, rhs)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetContains<E>): KExpr<KBoolSort> =
        simplifyExpr(expr, expr.set, expr.value) { set, value ->
            val result = ctx.simplifySetContains(set, value)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetSubset<E>): KExpr<KBoolSort> =
        simplifyExpr(expr, expr.lhs, expr.rhs) { lhs, rhs ->
            val result = ctx.simplifySetSubset(lhs, rhs)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetCard<E>): KExpr<KIntSort> =
        simplifyExpr(expr, expr.set) { set ->
            val result = ctx.simplifySetCard(set)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetChoose<E>): KExpr<E> =
        simplifyExpr(expr, expr.set) { set ->
            val result = ctx.simplifySetChoose(set)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort, R : KSort> transform(expr: KSetMap<E, R>): KExpr<KSetSort<R>> =
        simplifyExpr(expr, expr.set, expr.function) { set, function ->
            val result = ctx.simplifySetMap(set, function)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetFilter<E>): KExpr<KSetSort<E>> =
        simplifyExpr(expr, expr.set, expr.predicate) { set, predicate ->
            val result = ctx.simplifySetFilter(set, predicate)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetAll<E>): KExpr<KBoolSort> =
        simplifyExpr(expr, expr.set, expr.predicate) { set, predicate ->
            val result = ctx.simplifySetAll(set, predicate)
            if (result === expr) result else rewrite(result)
        }

    override fun <E : KSort> transform(expr: KSetSome<E>): KExpr<KBoolSort> =
        simplifyExpr(expr, expr.set, expr.predicate) { set, predicate ->
            val result = ctx.simplifySetSome(set, predicate)
            if (result === expr) result else rewrite(result)
        }

}
