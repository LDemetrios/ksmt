# Finite sets

The set API uses `KSetSort<E>`. Z3 and cvc5 provide native finite-set support;
Yices and Bitwuzla reject set expressions that remain after KSMT simplification.

## Integer ranges

`mkSetRange(low, high)` constructs an integer interval with both endpoints
included. Inverted intervals are empty. Z3 uses native `set.range`; cvc5 uses
an equivalent bounded comprehension.

## Universe and complement

`ctx.universe(elementSort)` / `ctx.mkSetUniverse(setSort)` follows cvc5's finite
universe semantics. Set variables of the same sort are subsets of this shared
universe. It does not restrict standalone values of the element sort: a finite
universe of integers does not make `Int` a finite sort.

`set.complement()` is complement relative to that universe. These operations
are supported by cvc5 only. Z3's array-based set complement has a different
meaning and is not used for `KSetSort`.

The universe interpretation is preserved in detached models, so complement
can be evaluated using the same universe after the solver closes.

## Comprehension

`mkSetComprehension(bounds, predicate, generator)` builds
`{ generator(bounds) | predicate(bounds) }`. For example, inside `with(ctx)`:

```kotlin
val x = mkFreshConst("x", intSort)
val set = mkSetComprehension(listOf(x.decl), mkAnd(x ge 1.expr, x le 3.expr), x + 10.expr)
```

This denotes `{11, 12, 13}`. Multiple bound variables are supported without
introducing tuple sorts into the public API. The lower-level overload accepts
predicate and generator arrays with identical domains, as with other
higher-order set operations. Bound variables are represented by array lambdas
and participate in the existing substitution and traversal machinery.

Comprehension is experimental in cvc5. Its result must be finite; predicates
with infinite images cannot define a finite set. Solver incompleteness may
produce `UNKNOWN`. Z3 does not support this operation through the finite-set
adapter.

## Fold

```kotlin
val sum = set.fold(0.expr) { element, accumulator -> element + accumulator }
```

The combining function takes an element followed by the accumulator. Sets have
no iteration order; the result is order-independent only when the combining
function makes it so. KSMT simplifies empty and singleton folds but does not
choose an order for larger explicit sets. General folds use cvc5's native
experimental `set.fold`; Z3 rejects them.

**Known cvc5 1.3.4 bug:** introducing a fold after `push` can return incorrect
`SAT`. [The reproduction](../ksmt-cvc5/dist/finite-set-fold-push-repro.smt2)
requires the sum of `{1, 2, 3}` starting at 10 to differ from 16. Native cvc5
returns `sat` with `push` and `unsat` without it. The adapter exposes the native
operation with this limitation; `testNativeFoldAfterPushRegression` is disabled
until a verified native fix is available.

Model evaluation can leave a nontrivial fold symbolic because it does not
choose a visitation order. To retrieve a result from a model, equate the fold
with a named constant and evaluate that constant.
