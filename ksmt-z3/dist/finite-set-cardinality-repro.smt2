; Expected: unsat, since {1, 2} union {2, 3} has exactly three elements.
; Official Z3 5.3.3, 5.4.1 and nightly 5.4.2 (41aedea5) return sat.
(set-logic ALL)
(set-option :timeout 10000)
(declare-const s (FiniteSet Int))
(declare-const t (FiniteSet Int))
(assert (= s (set.union (set.singleton 1) (set.singleton 2))))
(assert (= t (set.union (set.singleton 2) (set.singleton 3))))
(assert (not (= (set.size (set.union s t)) 3)))
(check-sat)
