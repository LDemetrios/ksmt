# Running tests and checks

Run commands from the repository root using JDK 17 as the Gradle JVM.

## Regular build

```shell
./gradlew :buildSrc:test build --continue
```

This builds the project, runs the regular tests and configured checks, and
tests the build helpers. The large benchmark-based test classes are excluded
by default. JMH performance measurements are separate from these correctness
tests.

## Complete configured benchmark corpus

```shell
./gradlew :buildSrc:test build --continue \
  -PrunBenchmarksBasedTests=true \
  -PbenchmarkSources=smtlib,cvc5 \
  -PusePreparedBenchmarks=false \
  -PskipBigBenchmarks=false
```

* `runBenchmarksBasedTests=true` enables the benchmark-based test classes.
* `benchmarkSources=smtlib,cvc5` selects both sources. These are also the default
  sources when benchmark tests are enabled.
* `usePreparedBenchmarks=false` downloads the configured SMT-LIB logics.
* `skipBigBenchmarks=false` includes the large logics in that download list.
* Without chunk properties, the complete available selection is used.

This is all logics configured in `ksmt-test/build.gradle.kts`, not every logic
in the global SMT-LIB library. A complete raw download and extraction requires
substantial disk space. The full corpus can expose native solver correctness
bugs even when the regular tests pass.

SMT-LIB downloads use the official non-incremental
[2025.08.04 release on Zenodo](https://zenodo.org/records/16740866), linked from
the [SMT-LIB benchmark page](https://smt-lib.org/benchmarks.shtml). The old
`smt-lib.loria.fr` download service is no longer used. Archives are `.tar.zst`,
and are unpacked directly in Java without external `tar` or `zstd` commands.

Archives are cached under `ksmt-test/build/smtLibBenchmark/2025.08.04`. Extracted
files retain their upstream paths under
`ksmt-test/build/resources/test/testData/smtlib-2025.08.04/<logic>`.
The cvc5 corpus remains pinned to the version specified in the Gradle script.

## Verify a single raw download

```shell
./gradlew :ksmt-test:smtLibBenchmark-UFLRA
```

This prepares only that logic. It does not start the full benchmark test suite.

## Prepared datasets and offline mode

`usePreparedBenchmarks=true` is the default. It copies an existing dataset from
`ksmt-test/testData/data`; that directory must already exist. It does not
download or expand the raw SMT-LIB selection, and `skipBigBenchmarks` does not
change the contents of that prepared dataset.

That flag alone does not make the build offline. The cvc5 archive, native solver
libraries, plugins, and Maven dependencies may still need downloading.
`--offline` now also applies to the project's custom download helpers: cached
archives remain usable, and missing archives produce an error with their local
path and source URL. Failed downloads are not published as complete cache files.

## Native cvc5 parser tests

On Linux x86-64, tests using the native cvc5 parser run their oracle in a separate
JVM with the official cvc5 1.3.4 JNI library. Gradle prepares this library under
`ksmt-test/build/cvc5-oracle`, with a pinned SHA-256. These oracle tests require
glibc >= 2.33 and libstdc++ with `GLIBCXX_3.4.29` (Ubuntu 22.04 is sufficient).
The main test JVM, solver workers and published KSMT libraries retain the existing
native distribution. Offline runs need this additional download in the cache.
Run these tests through Gradle so the oracle library is prepared and its path
is passed automatically. A standalone IDE test launcher on Linux must set
`KSMT_CVC5_ORACLE_LIBRARY` to the prepared `libcvc5jni.so` path.

## Memory limits

The Gradle daemon has a 2 GiB heap and up to two Gradle workers by default.
Regular test JVMs have a 1 GiB heap. With benchmark tests enabled, the
`ksmt-test` JVM has a 4 GiB heap. JUnit targets a parallelism of two, and each
of the two benchmark worker pools allows two processes with a 1 GiB Java heap
per process. Native solver allocations are additional to these Java heaps;
these limits do not bound the total memory used by a build.

Benchmark discovery streams command names instead of constructing complete
query scripts for every file. Scripts are parsed fully when their tests run.
Very large individual benchmarks can still require higher limits.

For example, to increase the benchmark test heap while running one test at a time:

```shell
./gradlew build --continue \
  -PrunBenchmarksBasedTests=true \
  -PbenchmarkTestMaxHeapSize=8g \
  -PtestParallelism=1 \
  -PbenchmarkWorkerPoolSize=1
```

`-PtestMaxHeapSize=2g` changes regular test heaps;
`-PbenchmarkWorkerMaxHeapSize=2g` changes the Java heaps of benchmark child
processes. Gradle's heap can be overridden with
`-Dorg.gradle.jvmargs='-Xmx4g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8'`.
Use `--max-workers=1` to avoid running test tasks from different modules at
the same time. Existing chunk properties (`benchmarkChunkSize` and the
zero-based `benchmarkChunk`) can divide the corpus across separate runs.
