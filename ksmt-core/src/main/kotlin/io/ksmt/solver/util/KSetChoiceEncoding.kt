package io.ksmt.solver.util

import io.ksmt.KContext
import io.ksmt.decl.KDecl
import io.ksmt.expr.KApp
import io.ksmt.expr.KArrayLambdaBase
import io.ksmt.expr.KExpr
import io.ksmt.expr.KQuantifier
import io.ksmt.expr.KSetChoose
import io.ksmt.sort.KArraySort
import io.ksmt.sort.KBoolSort
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KSort
import io.ksmt.solver.model.KSetChoiceTracker
import io.ksmt.utils.uncheckedCast

/** One total choice array per element sort, with guarded axioms for the terms actually used. */
class KSetChoiceEncoding(private val ctx: KContext) {
    private val arrays = hashMapOf<KSetSort<*>, KExpr<*>>()
    val choiceTracker = KSetChoiceTracker()
    private val constraints = hashMapOf<KExpr<*>, Set<KExpr<KBoolSort>>>()
    private val frames = arrayListOf(mutableSetOf<KExpr<KBoolSort>>())

    fun <E : KSort> choiceArray(sort: KSetSort<E>): KExpr<KArraySort<KSetSort<E>, E>> =
        arrays.getOrPut(sort) {
            ctx.mkFreshConst("set.choose", ctx.mkArraySort(sort, sort.elementSort))
        }.uncheckedCast()

    fun push() {
        frames.add(mutableSetOf())
        choiceTracker.push()
    }

    fun pop() {
        frames.removeLast()
        choiceTracker.pop()
    }

    fun assertAxioms(expr: KExpr<*>, assert: (KExpr<KBoolSort>) -> Unit) {
        choiceTracker.register(expr)
        if (arrays.isEmpty()) return
        for (constraint in collectConstraints(expr)) {
            if (frames.any { constraint in it }) continue
            assert(constraint)
            frames.last().add(constraint)
        }
    }

    private fun collectConstraints(root: KExpr<*>): Set<KExpr<KBoolSort>> {
        val pending = arrayListOf(root)
        while (pending.isNotEmpty()) {
            val expr = pending.last()
            if (expr in constraints) {
                pending.removeLast()
                continue
            }
            val children = children(expr)
            val missing = children.filter { it !in constraints }
            if (missing.isEmpty()) {
                constraints[expr] = collectReadyConstraints(expr, children)
                pending.removeLast()
            } else {
                pending.addAll(missing)
            }
        }
        return constraints.getValue(root)
    }

    private fun collectReadyConstraints(expr: KExpr<*>, children: List<KExpr<*>>): Set<KExpr<KBoolSort>> {
        val nested = children.flatMapTo(linkedSetOf()) { constraints.getValue(it) }
        return when (expr) {
            is KSetChoose<*> -> nested.apply { add(choiceConstraint(expr)) }
            // Side constraints hold for every bound value, including existentially bound ones.
            is KQuantifier -> closeConstraints(nested, expr.bounds)
            is KArrayLambdaBase<*, *> -> closeConstraints(nested, expr.indexVarDeclarations)
            else -> nested
        }
    }

    fun clear() {
        arrays.clear()
        choiceTracker.clear()
        constraints.clear()
        frames.clear()
        frames.add(mutableSetOf())
    }

    fun isChoiceArrayDeclaration(decl: KDecl<*>): Boolean = arrays.values.any { (it as KApp<*, *>).decl == decl }

    private fun children(expr: KExpr<*>): List<KExpr<*>> = when (expr) {
        is KApp<*, *> -> expr.args
        is KQuantifier -> listOf(expr.body)
        is KArrayLambdaBase<*, *> -> listOf(expr.body)
        else -> emptyList()
    }

    private fun closeConstraints(
        axioms: Set<KExpr<KBoolSort>>, bounds: List<KDecl<*>>
    ): Set<KExpr<KBoolSort>> = axioms.mapTo(linkedSetOf()) { ctx.mkUniversalQuantifier(it, bounds) }

    private fun <E : KSort> choiceConstraint(expr: KSetChoose<E>): KExpr<KBoolSort> = with(ctx) {
        val set = expr.set
        val element = mkArraySelect(choiceArray(set.sort), set)
        mkImplies(mkNot(mkEq(set, mkSetEmpty(set.sort))), mkSetContains(set, element))
    }
}
