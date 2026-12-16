# Benchmark corpora

The benchmark tests share solver, converter and model checks across two sources:

* SMT-LIB archives, parsed and checked by native Z3;
* cvc5 1.3.4 regressions from `test/regress/cli/regress{0,1}/sets`, parsed and
  checked by native cvc5 through its Java `InputParser` API.

The native reference path does not use the KSMT solver adapter being tested.
Both paths convert the parsed assertions to KSMT and use the same test execution
code. Unsupported KSMT theories are reported as ignored tests with a reason.
Downloading a corpus does not add support for its theories to KSMT.

The regular CI workflow runs the cvc5 adapter and serialization checks for this
corpus on Linux, Windows and macOS in a separate job. The large chunked workflow
continues to select only the SMT-LIB corpus.
Z3 currently has four confirmed native UNSAT-to-SAT mismatches on this corpus;
see [the native reproductions](../ksmt-z3/dist/README.md#regressions-from-the-cvc5-corpus).

## Running

Use JDK 17 for Gradle. Ordinary tests do not download corpora. To download and run
only the cvc5 corpus against the cvc5 adapter:

```sh
./gradlew :ksmt-test:test -PrunBenchmarksBasedTests=true -PbenchmarkSources=cvc5 \
  --tests 'io.ksmt.test.benchmarks.Cvc5BenchmarksBasedTest'
```

Select `Z3BenchmarksBasedTest`, `YicesBenchmarksBasedTest` or
`BitwuzlaBenchmarksBasedTest` to test another adapter with the same source corpus.
Omit `--tests` to run all benchmark test classes.

`-PbenchmarkSources=smtlib` selects the original corpus; `smtlib,cvc5` is the
default. The SMT-LIB source retains the existing prepared-data workflow and
`usePreparedBenchmarks` option. Selecting only cvc5 does not require prepared
SMT-LIB data. `benchmarkChunkSize` and `benchmarkChunk` split the expanded query
list, including command-line variants, deterministically.

`skipBigBenchmarks` defaults to `true`: the nine large SMT-LIB sections are
excluded from both downloads and test selection, including already downloaded
or prepared files. Use `-PskipBigBenchmarks=false` to include them. This option
does not exclude cvc5 files. Filtering happens before query expansion and chunking.

The downloaded files are kept under
`build/resources/test/testData/cvc5-1.3.4/`, preserving upstream relative paths.
The adjacent `benchmark.properties` records the native source and upstream
version. Files without a manifest default to Z3, preserving existing prepared
corpora. The nearest ancestor manifest determines a file's source.

## Script execution and expectations

Every `check-sat` or `check-sat-assuming` becomes a separate JUnit argument,
identified by the original path and `#run=…/check=…` (zero-based indices).
Each query replays its script prefix through the native parser, preserving
declarations, definitions, assertion scopes and `reset-assertions`.
`reset` starts a new prefix; `exit` ends the script. Assumption literals are
added only to their query. The target adapter receives a fresh solver containing
the resulting assertion snapshot; this checks the semantics of each state,
rather than replaying the target solver's incremental operation history.

The prepared query is passed to the native parser worker through a temporary
SMT-LIB file. For corpus files, preparation streams the selected query snapshot
to disk instead of loading the whole input and keeping a string copy of every
query prefix. This allows gigabyte-sized formulas to be prepared with bounded
buffer space in the parent JVM. Only the path is sent over RD: sending the formula as a UTF-16
string could exceed RD's 300 MB message limit and exhaust the parent test JVM's
heap, aborting JUnit before the remaining tests ran. The file is deleted after
the worker call, including on failure or timeout. If a terminating worker still
holds the file open on Windows, deletion is deferred until the test JVM exits.

Expected SAT/UNSAT answers come from `; EXPECT:` directives, or from the current
`(set-info :status …)` annotation. Contradictory known answers and mismatched answer
counts fail. A known native answer that contradicts the annotation also fails,
instead of becoming the new reference answer. Native or target UNKNOWN results
and worker timeouts are reported as ignored tests, separately from unsupported
features. UNKNOWN annotations do not prescribe a mathematical SAT/UNSAT answer.

Each `; COMMAND-LINE:` line creates a separate cvc5 option variant. Long options
use `--name`, `--no-name` or `--name=value`; `-q`/`--quiet` affect only output and
are ignored; `-i` enables incremental solving. The reference check has the common
per-query timeout. Target adapters use their normal KSMT configuration, not
cvc5-specific algorithm options.

Native SAT/UNSAT reference checks retain the input logic. Equivalence and model
proof obligations use `HO_ALL` and enable `arrays-exp`, because translation may
introduce constant arrays, lambdas and quantified universe constraints. Choice expressions are compared
using one common arbitrary choice function and its guarded membership axioms.
The converter round trip preserves the meaning of its auxiliary choice arrays,
including occurrences under binders, without reusing cached compound expressions.

These are formula tests, not CLI output tests: `get-model`, `get-value`, other
supported `get-*` queries and `echo` do not become output assertions. Non-status
`EXPECT`, nonzero expected process exits, output scrubbers, external `REQUIRES`
directives and unsupported commands are explicitly reported as unsupported.
They are not silently treated as passing SAT/UNSAT tests.

`BenchmarkScriptTest` and `BenchmarkExecutionTest` exercise script handling,
annotation validation, both native source paths, converter equivalence and
model checks without downloading a corpus.
