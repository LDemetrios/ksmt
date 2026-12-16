package io.ksmt.test

import com.jetbrains.rd.util.reactive.RdFault
import kotlinx.coroutines.withTimeout
import io.ksmt.KContext
import io.ksmt.expr.KExpr
import io.ksmt.runner.core.KsmtWorkerSession
import io.ksmt.runner.generated.models.EqualityCheckAssumptionsParams
import io.ksmt.runner.generated.models.EqualityCheckParams
import io.ksmt.runner.generated.models.TestAssertParams
import io.ksmt.runner.generated.models.TestInternalizeAndConvertParams
import io.ksmt.runner.generated.models.TestProtocolModel
import io.ksmt.runner.generated.models.TestParseBenchmarkParams
import io.ksmt.runner.generated.models.TestCreateSolverParams
import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.KSolverUnsupportedFeatureException
import io.ksmt.sort.KBoolSort
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.time.Duration
import kotlin.time.DurationUnit

data class ParsedBenchmarkQuery(val assertions: List<Long>, val expected: KSolverStatus?)

class TestRunner(
    val ctx: KContext,
    private val hardTimeout: Duration,
    private val worker: KsmtWorkerSession<TestProtocolModel>,
) {
    suspend fun init() = withTimeoutAndExceptionHandling {
        worker.protocolModel.create.startSuspending(worker.lifetime, Unit)
    }

    suspend fun delete() = withTimeoutAndExceptionHandling {
        if (!worker.isAlive) return@withTimeoutAndExceptionHandling
        worker.protocolModel.delete.startSuspending(worker.lifetime, Unit)
    }

    suspend fun parseFile(path: Path): List<Long> = withTimeoutAndExceptionHandling {
        worker.protocolModel.parseFile.startSuspending(worker.lifetime, path.toFile().absolutePath)
    }

    suspend fun parseBenchmark(query: BenchmarkQuery, source: BenchmarkSource, commandLine: String): List<Long> {
        // RD encodes strings as UTF-16 and copies the whole message into its
        // buffers. Large formulas can exhaust the test JVM's heap or exceed
        // RD's 300 MB message limit. Workers share the local filesystem.
        return withBenchmarkFile { path ->
            path.writeText(query.script)
            parsePreparedBenchmark(path, source, commandLine)
        }
    }

    suspend fun parseBenchmark(path: Path, run: Int, query: Int): ParsedBenchmarkQuery =
        withBenchmarkFile { preparedPath ->
            val metadata = BenchmarkScript.prepareQuery(path, query, preparedPath)
            val assertions = parsePreparedBenchmark(
                preparedPath, BenchmarkScript.source(path), metadata.commandLines[run]
            )
            ParsedBenchmarkQuery(assertions, metadata.expected)
        }

    private suspend fun parsePreparedBenchmark(path: Path, source: BenchmarkSource, commandLine: String): List<Long> =
        withTimeoutAndExceptionHandling {
            val params = TestParseBenchmarkParams(path.toAbsolutePath().toString(), source.name, commandLine)
            worker.protocolModel.parseBenchmark.startSuspending(worker.lifetime, params)
        }

    private suspend fun <T> withBenchmarkFile(body: suspend (Path) -> T): T {
        val path = Files.createTempFile("ksmt-benchmark-query-", ".smt2")
        try {
            return body(path)
        } finally {
            // After a timeout, process termination may still be in progress.
            // Windows can keep the file locked until that process exits.
            if (!path.toFile().delete()) {
                path.toFile().deleteOnExit()
            }
        }
    }

    suspend fun convertAssertions(nativeAssertions: List<Long>): List<KExpr<KBoolSort>> =
        withTimeoutAndExceptionHandling {
            val result = worker.protocolModel.convertAssertions.startSuspending(worker.lifetime, nativeAssertions)
            result.expressions.map {
                @Suppress("UNCHECKED_CAST")
                it as KExpr<KBoolSort>
            }
        }

    suspend fun internalizeAndConvertZ3(assertions: List<KExpr<KBoolSort>>): List<KExpr<KBoolSort>> =
        withTimeoutAndExceptionHandling {
            val params = TestInternalizeAndConvertParams(assertions)
            val result = worker.protocolModel.internalizeAndConvertZ3.startSuspending(worker.lifetime, params)
            result.expressions.map {
                @Suppress("UNCHECKED_CAST")
                it as KExpr<KBoolSort>
            }
        }

    suspend fun internalizeAndConvertBitwuzla(assertions: List<KExpr<KBoolSort>>): List<KExpr<KBoolSort>> =
        withTimeoutAndExceptionHandling {
            val params = TestInternalizeAndConvertParams(assertions)
            val result = worker.protocolModel.internalizeAndConvertBitwuzla.startSuspending(worker.lifetime, params)
            result.expressions.map {
                @Suppress("UNCHECKED_CAST")
                it as KExpr<KBoolSort>
            }
        }

    suspend fun internalizeAndConvertYices(assertions: List<KExpr<KBoolSort>>): List<KExpr<KBoolSort>> =
        withTimeoutAndExceptionHandling {
            val params = TestInternalizeAndConvertParams(assertions)
            val result = worker.protocolModel.internalizeAndConvertYices.startSuspending(worker.lifetime, params)
            result.expressions.map {
                @Suppress("UNCHECKED_CAST")
                it as KExpr<KBoolSort>
            }
        }

    suspend fun internalizeAndConvertCvc5(assertions: List<KExpr<KBoolSort>>): List<KExpr<KBoolSort>> =
        withTimeoutAndExceptionHandling {
            val params = TestInternalizeAndConvertParams(assertions)
            val result = worker.protocolModel.internalizeAndConvertCvc5.startSuspending(worker.lifetime, params)
            result.expressions.map {
                @Suppress("UNCHECKED_CAST")
                it as KExpr<KBoolSort>
            }
        }

    suspend fun createSolver(timeout: Duration, forEquality: Boolean = false): Int = withTimeoutAndExceptionHandling {
        val timeoutValue = timeout.toInt(DurationUnit.MILLISECONDS)
        worker.protocolModel.createSolver.startSuspending(
            worker.lifetime, TestCreateSolverParams(timeoutValue, forEquality)
        )
    }

    suspend fun assert(solver: Int, expr: Long) = withTimeoutAndExceptionHandling {
        worker.protocolModel.assert.startSuspending(worker.lifetime, TestAssertParams(solver, expr))
    }

    suspend fun check(solver: Int): KSolverStatus = withTimeoutAndExceptionHandling {
        worker.protocolModel.check.startSuspending(worker.lifetime, solver).status
    }

    suspend fun addEqualityCheck(solver: Int, actual: KExpr<*>, expected: Long) = withTimeoutAndExceptionHandling {
        val params = EqualityCheckParams(solver, actual, expected)
        worker.protocolModel.addEqualityCheck.startSuspending(worker.lifetime, params)
    }

    suspend fun addEqualityCheckAssumption(solver: Int, assumption: KExpr<KBoolSort>) =
        withTimeoutAndExceptionHandling {
            val params = EqualityCheckAssumptionsParams(solver, assumption)
            worker.protocolModel.addEqualityCheckAssumption.startSuspending(worker.lifetime, params)
        }

    suspend fun checkEqualities(solver: Int): KSolverStatus = withTimeoutAndExceptionHandling {
        worker.protocolModel.checkEqualities.startSuspending(worker.lifetime, solver).status
    }

    suspend fun findFirstFailedEquality(solver: Int): Int? = withTimeoutAndExceptionHandling {
        worker.protocolModel.findFirstFailedEquality.startSuspending(worker.lifetime, solver)
    }

    suspend fun exprToString(expr: Long): String = withTimeoutAndExceptionHandling {
        worker.protocolModel.exprToString.startSuspending(worker.lifetime, expr)
    }

    suspend fun getReasonUnknown(solver: Int): String = withTimeoutAndExceptionHandling {
        worker.protocolModel.getReasonUnknown.startSuspending(worker.lifetime, solver)
    }

    suspend fun mkTrueExpr(): Long = withTimeoutAndExceptionHandling {
        worker.protocolModel.mkTrueExpr.startSuspending(worker.lifetime, Unit)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException", "ThrowsCount")
    private suspend inline fun <T> withTimeoutAndExceptionHandling(crossinline body: suspend () -> T): T {
        try {
            return withTimeout(hardTimeout) {
                body()
            }
        } catch (ex: RdFault) {
            throw rdExceptionCause(ex) ?: ex
        } catch (ex: Exception) {
            worker.terminate()
            throw ex
        }
    }

    fun rdExceptionCause(ex: RdFault): Throwable? = when (ex.reasonTypeFqn) {
        NotImplementedError::class.simpleName ->
            NotImplementedError(ex.reasonMessage)
        KSolverUnsupportedFeatureException::class.simpleName ->
            KSolverUnsupportedFeatureException(ex.reasonMessage)
        SmtLibParseError::class.simpleName ->
            SmtLibParseError(ex)
        else -> null
    }
}
