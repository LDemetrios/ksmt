package io.ksmt.test

import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.KSolverUnsupportedFeatureException
import java.io.PushbackReader
import java.io.Reader
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.bufferedReader
import kotlin.io.path.readText

enum class BenchmarkSource { Z3, CVC5 }

/** One solver query, including temporary check-sat-assuming literals. */
data class BenchmarkQuery(
    val script: String,
    val expected: KSolverStatus?,
)

data class BenchmarkScriptIndex(val queryCount: Int, val commandLineCount: Int)

data class BenchmarkScript(
    val queries: List<BenchmarkQuery>,
    val commandLines: List<String>,
) {
    companion object {
        fun read(path: Path): BenchmarkScript = parse(path.readText())

        /** Discover test cases without retaining the assertions or copying a script per query. */
        fun readIndex(path: Path): BenchmarkScriptIndex = path.bufferedReader().use { reader ->
            val expected = mutableListOf<KSolverStatus>()
            val commandLines = mutableListOf<String>()
            var queries = 0
            var exited = false
            SmtLibCommands.forEachHead(reader, onComment = { comment ->
                readDirective(comment.drop(1).trim(), expected, commandLines)
            }) { head ->
                if (!exited) {
                    when (head) {
                        "check-sat", "check-sat-assuming" -> queries++
                        "exit" -> exited = true
                    }
                }
            }
            if (queries == 0) unsupported("No check-sat commands")
            require(expected.isEmpty() || expected.size == queries) {
                "${expected.size} EXPECT answers for $queries queries"
            }
            BenchmarkScriptIndex(queries, commandLines.size.coerceAtLeast(1))
        }

        fun source(path: Path): BenchmarkSource {
            var directory = path.parent
            while (directory != null) {
                val manifest = directory.resolve("benchmark.properties").toFile()
                if (manifest.isFile) {
                    val properties = Properties().apply { manifest.reader().use { load(it) } }
                    return BenchmarkSource.valueOf(properties.getProperty("source").uppercase())
                }
                directory = directory.parent
            }
            return BenchmarkSource.Z3
        }

        fun parse(text: String): BenchmarkScript {
            val expected = mutableListOf<KSolverStatus>()
            val commandLines = mutableListOf<String>()
            val commands = SmtLibCommands.split(text) { comment ->
                readDirective(comment.drop(1).trim(), expected, commandLines)
            }

            val queries = mutableListOf<BenchmarkQuery>()
            val prefix = StringBuilder()
            var status: KSolverStatus? = null
            for (command in commands) {
                val parts = SmtLibCommands.split(command.substring(1, command.lastIndex))
                when (parts.firstOrNull()) {
                    "exit" -> break
                    "reset" -> {
                        prefix.setLength(0)
                        status = null
                    }
                    "set-info" -> {
                        if (parts.getOrNull(1) == ":status") {
                            status = parseStatus(parts.getOrNull(2).orEmpty())
                        }
                        prefix.appendLine(command)
                    }
                    "check-sat", "check-sat-assuming" -> {
                        val assertions = if (parts[0] == "check-sat-assuming") {
                            val assumptions = parts.getOrNull(1) ?: error("Missing assumptions")
                            SmtLibCommands.split(assumptions.substring(1, assumptions.lastIndex))
                                .joinToString("\n") { "(assert $it)" }
                        } else ""
                        queries += BenchmarkQuery(prefix.toString() + assertions, status)
                    }
                    "assert", "push", "pop", "reset-assertions", "set-logic", "set-option",
                    "declare-sort", "define-sort", "declare-const", "declare-fun", "define-fun",
                    "define-fun-rec", "define-funs-rec", "declare-datatype", "declare-datatypes" ->
                        prefix.appendLine(command)
                    "get-model", "get-value", "get-info", "get-option", "get-assertions",
                    "get-unsat-core", "get-unsat-assumptions", "get-proof", "echo" -> Unit
                    else -> unsupported("Unsupported SMT-LIB command: ${parts.firstOrNull()}")
                }
            }
            if (queries.isEmpty()) unsupported("No check-sat commands")
            require(expected.isEmpty() || expected.size == queries.size) {
                "${expected.size} EXPECT answers for ${queries.size} queries"
            }
            val annotated = queries.mapIndexed { index, query ->
                val answer = expected.getOrNull(index)
                val knownAnswer = answer?.takeUnless { it == KSolverStatus.UNKNOWN }
                val knownStatus = query.expected?.takeUnless { it == KSolverStatus.UNKNOWN }
                require(knownAnswer == null || knownStatus == null || knownAnswer == knownStatus) {
                    "EXPECT and :status disagree at query ${index + 1}"
                }
                query.copy(expected = knownAnswer ?: knownStatus ?: answer ?: query.expected)
            }
            return BenchmarkScript(annotated, commandLines.ifEmpty { listOf("") })
        }

        private fun parseStatus(value: String): KSolverStatus? = when (value) {
            "sat" -> KSolverStatus.SAT
            "unsat" -> KSolverStatus.UNSAT
            "unknown" -> KSolverStatus.UNKNOWN
            else -> null
        }

        private fun readDirective(
            comment: String,
            expected: MutableList<KSolverStatus>,
            commandLines: MutableList<String>,
        ) {
            when (comment.substringBefore(':')) {
                "EXPECT" -> {
                    val answer = comment.substringAfter(':').trim()
                    expected += parseStatus(answer) ?: unsupported("Non-status EXPECT: $answer")
                }
                "COMMAND-LINE" -> commandLines += comment.substringAfter(':').trim()
                "EXIT" -> if (comment.substringAfter(':').trim() != "0") {
                    unsupported("Expected nonzero process exit: $comment")
                }
                "REQUIRES", "SCRUBBER", "ERROR-SCRUBBER" ->
                    unsupported("Unsupported regression directive: $comment")
            }
        }

        private fun unsupported(message: String): Nothing = throw KSolverUnsupportedFeatureException(message)
    }
}

/** Syntax only: theory names and term interpretation remain the native parser's responsibility. */
internal object SmtLibCommands {
    /** Stream command names, skipping terms while respecting strings, quoted symbols and comments. */
    fun forEachHead(reader: Reader, onComment: (String) -> Unit, onHead: (String) -> Unit) {
        val input = PushbackReader(reader.buffered())
        var depth = 0
        var quoted: Char? = null
        val head = StringBuilder()
        var headFinished = false
        while (true) {
            val code = input.read()
            if (code < 0) break
            val ch = code.toChar()
            when {
                quoted != null -> if (ch == quoted) {
                    if (quoted == '"') {
                        val next = input.read()
                        if (next != '"'.code) {
                            quoted = null
                            if (next >= 0) input.unread(next)
                        }
                    } else {
                        quoted = null
                    }
                }
                ch == ';' -> {
                    onComment(input.readComment())
                    if (head.isNotEmpty()) headFinished = true
                }
                ch == '(' -> {
                    if (depth == 0) {
                        head.setLength(0)
                        headFinished = false
                    } else {
                        headFinished = true
                    }
                    depth++
                }
                ch == ')' -> {
                    require(depth > 0) { "Unbalanced SMT-LIB parentheses" }
                    depth--
                    if (depth == 0) onHead(head.toString())
                }
                ch == '"' || ch == '|' -> {
                    require(depth > 0) { "Expected SMT-LIB command" }
                    quoted = ch
                    headFinished = true
                }
                ch.isWhitespace() -> if (head.isNotEmpty()) headFinished = true
                else -> {
                    require(depth > 0) { "Expected SMT-LIB command" }
                    if (depth == 1 && !headFinished) head.append(ch)
                }
            }
        }
        require(depth == 0 && quoted == null) { "Incomplete SMT-LIB expression" }
    }

    private fun PushbackReader.readComment(): String {
        val comment = StringBuilder(";")
        var next = read()
        while (next >= 0 && next != '\n'.code) {
            comment.append(next.toChar())
            next = read()
        }
        return comment.toString()
    }

    fun split(text: String, onComment: (String) -> Unit = {}): List<String> {
        val result = mutableListOf<String>()
        var index = 0
        while (index < text.length) {
            when {
                text[index].isWhitespace() -> index++
                text[index] == ';' -> {
                    val start = index
                    while (index < text.length && text[index] != '\n') index++
                    onComment(text.substring(start, index))
                }
                else -> {
                    val start = index
                    var depth = 0
                    var quoted: Char? = null
                    do {
                        val ch = text[index++]
                        when {
                            quoted == '"' && ch == '"' && text.getOrNull(index) == '"' -> index++
                            quoted != null -> if (ch == quoted) quoted = null
                            ch == '"' || ch == '|' -> quoted = ch
                            ch == ';' -> {
                                val commentStart = index - 1
                                while (index < text.length && text[index] != '\n') index++
                                onComment(text.substring(commentStart, index))
                            }
                            ch == '(' -> depth++
                            ch == ')' -> depth--
                        }
                        require(depth >= 0) { "Unbalanced SMT-LIB parentheses at $index" }
                    } while (continues(text, start, index, depth, quoted))
                    require(depth == 0 && quoted == null) { "Incomplete SMT-LIB expression at $start" }
                    result += text.substring(start, index)
                }
            }
        }
        return result
    }

    private fun continues(text: String, start: Int, index: Int, depth: Int, quoted: Char?): Boolean {
        if (index >= text.length) return false
        if (depth > 0 || quoted != null) return true
        return text[start] != '(' && !text[index].isWhitespace() && text[index] != ';'
    }
}
