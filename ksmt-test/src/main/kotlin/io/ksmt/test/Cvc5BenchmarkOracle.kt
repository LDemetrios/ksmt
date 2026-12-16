package io.ksmt.test

import io.github.cvc5.InputParser
import io.github.cvc5.CVC5ApiOptionException
import io.github.cvc5.Kind
import io.github.cvc5.Solver
import io.github.cvc5.Term
import io.github.cvc5.modes.InputLanguage
import io.ksmt.KContext
import io.ksmt.expr.KExpr
import io.ksmt.expr.rewrite.KExprUninterpretedDeclCollector
import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.KSolverUnsupportedFeatureException
import io.ksmt.solver.cvc5.KCvc5Context
import io.ksmt.solver.cvc5.KCvc5ExprConverter
import io.ksmt.solver.cvc5.KCvc5ExprInternalizer
import io.ksmt.solver.cvc5.KCvc5Solver
import io.ksmt.solver.cvc5.KCvc5TermManager
import io.ksmt.sort.KBoolSort
import io.ksmt.sort.KArraySortBase
import io.ksmt.sort.KSort
import io.ksmt.sort.KSetSort

/** Native cvc5 parsing, reference checks and equivalence checks, without a KSMT solver adapter. */
internal class Cvc5BenchmarkOracle(private val ctx: KContext) : AutoCloseable {
    private val tm: KCvc5TermManager
    private val conversionContext: KCvc5Context
    private val expressions = mutableMapOf<Long, Term>()
    private val solvers = mutableListOf<ReferenceSolver>()
    private var setup = ""
    private var options = emptyList<Pair<String, String>>()

    init {
        KCvc5Solver(ctx).close() // Load the JNI library before constructing native objects.
        tm = KCvc5TermManager()
        conversionContext = KCvc5Context(tm, ctx)
    }

    fun parse(script: String, commandLine: String): List<Long> {
        options = commandLine.trim().split(Regex("\\s+")).filter {
            it.isNotEmpty() && it != "-q" && it != "--quiet"
        }.map { option ->
            if (option == "-i") return@map "incremental" to "true"
            if (!option.startsWith("--")) {
                throw KSolverUnsupportedFeatureException("Unsupported cvc5 command-line argument: $option")
            }
            val name = option.removePrefix("--")
            when {
                '=' in name -> name.substringBefore('=') to name.substringAfter('=')
                name.startsWith("no-") -> name.removePrefix("no-") to "false"
                else -> name to "true"
            }
        }
        setup = SmtLibCommands.split(script).filter {
            val name = SmtLibCommands.split(it.substring(1, it.lastIndex)).firstOrNull()
            name == "set-logic" || name == "set-option"
        }.joinToString("\n")
        val solver = newSolver()
        invokeScript(solver, script)
        return solver.assertions.map { remember(it) }
    }

    fun convert(assertions: List<Long>): List<KExpr<KBoolSort>> {
        val solver = newSolver()
        val converter = KCvc5ExprConverter(ctx, conversionContext, solver)
        return with(converter) { assertions.map { term(it).convertExpr() } }
    }

    fun createSolver(timeout: Int, forEquality: Boolean = false): Int {
        val solver = newSolver()
        val solverSetup = if (forEquality) {
            // Proof obligations may introduce lambdas, constant arrays and quantified universe axioms,
            // even when the original benchmark uses a quantifier-free first-order logic.
            val commands = SmtLibCommands.split(setup).filterNot { it.trimStart().startsWith("(set-logic") }
            // Override source options only for the proof obligation. Keep this in
            // the saved setup so isolated equality checks receive the same option.
            "(set-logic HO_ALL)\n" + commands.joinToString("\n") + "\n(set-option :arrays-exp true)"
        } else setup
        invokeScript(solver, solverSetup)
        solver.setOption("tlimit-per", timeout.toString())
        solvers += ReferenceSolver(solver, KCvc5Context(tm, ctx), solverSetup)
        return solvers.lastIndex
    }

    fun assert(solver: Int, expression: Long) = solvers[solver].solver.assertFormula(term(expression))

    fun check(solver: Int): KSolverStatus {
        solvers[solver].context.assertPendingAxioms(solvers[solver].solver)
        val result = tm.registerPointer(solvers[solver].solver.checkSat())
        return when {
            result.isSat -> KSolverStatus.SAT
            result.isUnsat -> KSolverStatus.UNSAT
            else -> KSolverStatus.UNKNOWN
        }
    }

    fun reasonUnknown(solver: Int): String = solvers[solver].solver.getInfo("reason-unknown")

    fun expressionToString(expression: Long): String = term(expression).toString()

    fun mkTrue(): Long = remember(tm.builder { mkTrue() })

    fun addEqualityCheck(solver: Int, actual: KExpr<*>, expected: Long) {
        val actualTerm = internalize(solver, actual)
        val reference = solvers[solver]
        reference.context.setChoiceEncoding.assertAxioms(actual) {
            reference.solver.assertFormula(internalize(solver, it))
        }
        reference.equalities += actualTerm to alignChoices(solver, term(expected))
    }

    fun addAssumption(solver: Int, assumption: KExpr<*>) {
        solvers[solver].solver.assertFormula(internalize(solver, assumption))
        solvers[solver].context.setChoiceEncoding.assertAxioms(assumption) {
            solvers[solver].solver.assertFormula(internalize(solver, it))
        }
    }

    private fun alignChoices(solver: Int, expression: Term): Term {
        if (nativeChoices(expression).isEmpty()) return expression
        val reference = solvers[solver]
        // For example, choose(singleton(x)) is x. Resolve these interpreted cases
        // before replacing the remaining arbitrary choices by their common function.
        val simplified = tm.registerPointer(reference.solver.simplify(expression))
        val choices = nativeChoices(simplified)
        if (choices.isEmpty()) return simplified
        val converter = KCvc5ExprConverter(ctx, conversionContext, reference.solver)
        val replacements = choices.map { choice ->
            val nativeSet = tm.termChild(choice, 0)
            val sort = with(converter) { tm.termSort(nativeSet).convertSort<KSetSort<KSort>>() }
            // Both expressions must use the same arbitrary choice function. Comparing two
            // independent valid choices would incorrectly require them to select the same member.
            val array = reference.context.setChoiceEncoding.choiceArray(sort)
            tm.mkTerm(Kind.SELECT, internalize(solver, array), nativeSet)
        }
        var result = simplified
        // Simultaneous substitution does not rewrite its own replacements. Repeat to handle
        // nested choose applications without leaving native choices inside the encoding.
        repeat(choices.size) {
            result = tm.registerPointer(result.substitute(choices.toTypedArray(), replacements.toTypedArray()))
        }
        return result
    }

    private fun nativeChoices(expression: Term): List<Term> {
        val choices = mutableListOf<Term>()
        val visited = hashSetOf<Long>()
        val pending = arrayListOf(expression)
        while (pending.isNotEmpty()) {
            val term = pending.removeLast()
            if (!visited.add(term.id)) continue
            if (term.kind == Kind.SET_CHOOSE) choices.add(term)
            repeat(term.numChildren) { pending.add(tm.termChild(term, it)) }
        }
        return choices
    }

    fun checkEqualities(solver: Int): KSolverStatus {
        val differences = solvers[solver].equalities.map { (actual, expected) ->
            tm.mkTerm(Kind.NOT, tm.mkTerm(Kind.EQUAL, actual, expected))
        }
        val disjunction = when (differences.size) {
            0 -> tm.builder { mkFalse() }
            1 -> differences.single()
            else -> tm.mkTerm(Kind.OR, differences.toTypedArray())
        }
        solvers[solver].context.assertPendingAxioms(solvers[solver].solver)
        solvers[solver].solver.assertFormula(disjunction)
        return check(solver)
    }

    fun findFirstFailedEquality(solver: Int): Int? {
        val reference = solvers[solver]
        for ((index, equality) in reference.equalities.withIndex()) {
            val isolated = newSolver()
            invokeScript(isolated, reference.setup)
            isolated.setOption("tlimit-per", reference.solver.getOption("tlimit-per"))
            reference.solver.assertions.forEach { isolated.assertFormula(tm.registerPointer(it)) }
            isolated.assertFormula(tm.mkTerm(Kind.NOT, tm.mkTerm(Kind.EQUAL, equality.first, equality.second)))
            if (tm.registerPointer(isolated.checkSat()).isSat) return index
        }
        return null
    }

    private fun newSolver(): Solver = tm.builder { Solver(this) }.apply {
        // Match CLI defaults; the API enables incremental solving by default.
        setOption("incremental", "false")
        options.forEach { (name, value) ->
            try {
                setOption(name, value)
            } catch (ex: CVC5ApiOptionException) {
                throw KSolverUnsupportedFeatureException("Unsupported cvc5 option --$name=$value: $ex")
                    .apply { initCause(ex) }
            }
        }
    }

    private fun invokeScript(solver: Solver, script: String) {
        val parser = tm.registerPointer(InputParser(solver))
        tm.registerPointer(parser.symbolManager)
        parser.setStringInput(InputLanguage.SMT_LIB_2_6, script, "benchmark")
        while (!parser.done()) {
            val command = tm.registerPointer(parser.nextCommand())
            if (command.isNull) break
            val response = command.invoke(solver, parser.symbolManager)
            require(!response.trimStart().startsWith("(error")) { response }
        }
    }

    private fun remember(term: Term): Long {
        tm.registerPointer(term)
        expressions[term.pointer] = term
        return term.pointer
    }

    private fun term(expression: Long): Term = expressions.getValue(expression)

    private fun internalize(solver: Int, expression: KExpr<*>): Term {
        val reference = solvers[solver]
        // cvc5 constants with the same printed name are still distinct terms. Preserve
        // source declarations and sorts, without reusing cached compound expressions.
        for (decl in KExprUninterpretedDeclCollector.collectUninterpretedDeclarations(expression)) {
            (decl.argSorts + decl.sort).forEach { bindSort(reference.context, it) }
            conversionContext.findInternalizedDecl(decl)?.let { reference.context.saveInternalizedDecl(decl, it) }
        }
        return with(KCvc5ExprInternalizer(reference.context, reference.solver)) { expression.internalizeExpr() }
    }

    private fun bindSort(context: KCvc5Context, sort: KSort) {
        conversionContext.findInternalizedSort(sort)?.let { context.saveInternalizedSort(sort, it) }
        if (sort is KArraySortBase<*>) {
            sort.domainSorts.forEach { bindSort(context, it) }
            bindSort(context, sort.range)
        }
        if (sort is KSetSort<*>) bindSort(context, sort.elementSort)
    }

    override fun close() {
        solvers.forEach { it.context.close() }
        conversionContext.close()
        tm.close()
    }

    private class ReferenceSolver(val solver: Solver, val context: KCvc5Context, val setup: String) {
        val equalities = mutableListOf<Pair<Term, Term>>()
    }
}
