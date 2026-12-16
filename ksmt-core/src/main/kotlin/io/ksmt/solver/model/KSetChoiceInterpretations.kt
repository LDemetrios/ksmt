package io.ksmt.solver.model

import io.ksmt.decl.KDecl
import io.ksmt.expr.KExpr
import io.ksmt.expr.KSetChoose
import io.ksmt.expr.KApp
import io.ksmt.expr.KArrayLambdaBase
import io.ksmt.expr.KQuantifier
import io.ksmt.expr.rewrite.KExprUninterpretedDeclCollector
import io.ksmt.expr.rewrite.simplify.KExprSimplifier
import io.ksmt.sort.KSetSort
import io.ksmt.sort.KSort
import io.ksmt.utils.uncheckedCast

/** Preserve observed choices in detached models without inventing choices for unobserved sets. */
fun buildSetChoiceInterpretations(
    choices: Collection<KSetChoose<*>>,
    declarations: Set<KDecl<*>>,
    evaluate: (KExpr<KSort>) -> KExpr<KSort>
): Map<KDecl<*>, KFuncInterp<*>> = choices.toList().groupBy { it.decl }.mapValues { (decl, terms) ->
    val entries = terms.mapNotNull { term ->
        val freeDecls = KExprUninterpretedDeclCollector.collectUninterpretedDeclarations(term.set)
        if (!declarations.containsAll(freeDecls)) return@mapNotNull null
        val ctx = term.ctx
        val simplifier = KExprSimplifier(ctx)
        val set: KExpr<KSetSort<KSort>> = simplifier.apply(evaluate(term.set.uncheckedCast())).uncheckedCast()
        val element = simplifier.apply(evaluate(term.uncheckedCast()))
        val validChoice = ctx.mkOr(ctx.mkEq(set, ctx.mkSetEmpty(set.sort)), ctx.mkSetContains(set, element))
        if (KExprSimplifier(ctx).apply(validChoice) != ctx.trueExpr) return@mapNotNull null
        KFuncInterpEntryVarsFree.create(listOf(set), element)
    }
    KFuncInterpVarsFree<KSort>(decl.uncheckedCast(), entries, default = null)
}

/** Collect through binders as well as ordinary applications. */
fun collectSetChoices(root: KExpr<*>): Set<KSetChoose<*>> {
    val result = linkedSetOf<KSetChoose<*>>()
    val visited = hashSetOf<KExpr<*>>()
    val pending = arrayListOf(root)
    while (pending.isNotEmpty()) {
        val expr = pending.removeLast()
        if (!visited.add(expr)) continue
        if (expr is KSetChoose<*>) result.add(expr)
        when (expr) {
            is KApp<*, *> -> pending.addAll(expr.args)
            is KQuantifier -> pending.add(expr.body)
            is KArrayLambdaBase<*, *> -> pending.add(expr.body)
        }
    }
    return result
}

/** The native expression cache survives pop; the set of choices observable in a model must not. */
class KSetChoiceTracker {
    private var enabled = false
    private val frames = arrayListOf(linkedSetOf<KSetChoose<*>>())
    private val cache = hashMapOf<KExpr<*>, Set<KSetChoose<*>>>()
    val choices: Set<KSetChoose<*>> get() = frames.flatMapTo(linkedSetOf()) { it }

    fun enable() {
        enabled = true
    }

    fun register(expr: KExpr<*>) {
        if (enabled) frames.last().addAll(cache.getOrPut(expr) { collectSetChoices(expr) })
    }

    fun push() {
        frames.add(linkedSetOf())
    }

    fun pop() {
        frames.removeLast()
    }

    fun clear() {
        enabled = false
        cache.clear()
        frames.clear()
        frames.add(linkedSetOf())
    }
}
