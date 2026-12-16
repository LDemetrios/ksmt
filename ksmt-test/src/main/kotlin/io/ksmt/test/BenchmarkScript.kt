package io.ksmt.test

import io.ksmt.solver.KSolverStatus
import io.ksmt.solver.KSolverUnsupportedFeatureException
import java.io.PushbackReader
import java.io.Reader
import java.io.Writer
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.Properties
import kotlin.io.path.bufferedReader

enum class BenchmarkSource { Z3, CVC5 }

/** One solver query, including temporary check-sat-assuming literals. */
data class BenchmarkQuery(
    val script: String,
    val expected: KSolverStatus?,
)

data class BenchmarkScriptIndex(val queryCount: Int, val commandLineCount: Int)

data class PreparedBenchmarkQuery(val expected: KSolverStatus?, val commandLines: List<String>)

data class BenchmarkScript(
    val queries: List<BenchmarkQuery>,
    val commandLines: List<String>,
) {
    companion object {
        /** Write one assertion snapshot without materializing the formula in the test JVM. */
        fun prepareQuery(path: Path, queryIndex: Int, destination: Path): PreparedBenchmarkQuery {
            require(queryIndex >= 0)
            val expected = mutableListOf<KSolverStatus>()
            val commandLines = mutableListOf<String>()
            val statuses = mutableListOf<KSolverStatus?>()
            var status: KSolverStatus? = null
            var selected = false
            var exited = false
            FileChannel.open(destination, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { channel ->
                Channels.newWriter(channel, Charsets.UTF_8.newEncoder(), -1).buffered().use { writer ->
                    path.bufferedReader().use { reader ->
                        SmtLibCommands.forEachCommand(reader, onComment = { comment ->
                            readDirective(comment.drop(1).trim(), expected, commandLines)
                        }) { head, tail ->
                            if (!exited) {
                                when (head) {
                                    "exit" -> exited = true
                                    "reset" -> {
                                        status = null
                                        if (!selected) resetPrefix(writer, channel)
                                    }
                                    "check-sat", "check-sat-assuming" -> {
                                        if (statuses.size == queryIndex) {
                                            selected = true
                                            if (head == "check-sat-assuming") writeAssumptions(tail, writer)
                                        }
                                        statuses += status
                                    }
                                    "set-info" -> {
                                        val body = tail.readText()
                                        val parts = SmtLibCommands.split(body.dropLast(1))
                                        if (parts.firstOrNull() == ":status") {
                                            status = parseStatus(parts.getOrNull(1).orEmpty())
                                        }
                                        if (!selected) writer.append("(").append(head).append(body).append('\n')
                                    }
                                    "assert", "push", "pop", "reset-assertions", "set-logic", "set-option",
                                    "declare-sort", "define-sort", "declare-const", "declare-fun", "define-fun",
                                    "define-fun-rec", "define-funs-rec", "declare-datatype", "declare-datatypes" -> {
                                        if (!selected) {
                                            writer.append("(").append(head)
                                            tail.copyTo(writer)
                                            writer.append('\n')
                                        }
                                    }
                                    "get-model", "get-value", "get-info", "get-option", "get-assertions",
                                    "get-unsat-core", "get-unsat-assumptions", "get-proof", "echo" -> Unit
                                    else -> unsupported("Unsupported SMT-LIB command: $head")
                                }
                            }
                        }
                    }
                }
            }
            require(selected) { "No query $queryIndex in $path" }
            val annotated = resolveExpectedStatuses(expected, statuses)
            return PreparedBenchmarkQuery(annotated[queryIndex], commandLines.ifEmpty { listOf("") })
        }

        private fun resetPrefix(writer: Writer, channel: FileChannel) {
            writer.flush()
            channel.truncate(0)
            channel.position(0)
        }

        private fun writeAssumptions(tail: Reader, writer: Writer) {
            val arguments = SmtLibCommands.split(tail.readText().dropLast(1))
            val assumptions = arguments.firstOrNull() ?: error("Missing assumptions")
            SmtLibCommands.split(assumptions.substring(1, assumptions.lastIndex))
                .forEach { writer.append("(assert ").append(it).append(")\n") }
        }

        private fun resolveExpectedStatuses(
            expected: List<KSolverStatus>, statuses: List<KSolverStatus?>
        ): List<KSolverStatus?> {
            require(expected.isEmpty() || expected.size == statuses.size) {
                "${expected.size} EXPECT answers for ${statuses.size} queries"
            }
            return statuses.mapIndexed { index, annotatedStatus ->
                val answer = expected.getOrNull(index)
                val knownAnswer = answer?.takeUnless { it == KSolverStatus.UNKNOWN }
                val knownStatus = annotatedStatus?.takeUnless { it == KSolverStatus.UNKNOWN }
                require(knownAnswer == null || knownStatus == null || knownAnswer == knownStatus) {
                    "EXPECT and :status disagree at query ${index + 1}"
                }
                knownAnswer ?: knownStatus ?: answer ?: annotatedStatus
            }
        }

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
            val statuses = resolveExpectedStatuses(expected, queries.map { it.expected })
            val annotated = queries.mapIndexed { index, query ->
                query.copy(expected = statuses[index])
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
    /** Each tail reader ends at its command's closing parenthesis, including nested terms. */
    fun forEachCommand(reader: Reader, onComment: (String) -> Unit, onCommand: (String, Reader) -> Unit) {
        val input = PushbackReader(reader.buffered())
        val discardBuffer = CharArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val code = input.read()
            if (code < 0) break
            when {
                code.toChar().isWhitespace() -> Unit
                code == ';'.code -> onComment(input.readComment())
                else -> {
                    require(code == '('.code) { "Expected SMT-LIB command" }
                    val head = StringBuilder()
                    while (true) {
                        val next = input.read()
                        require(next >= 0) { "Incomplete SMT-LIB command" }
                        val ch = next.toChar()
                        when {
                            head.isEmpty() && ch.isWhitespace() -> Unit
                            head.isEmpty() && ch == ';' -> onComment(input.readComment())
                            ch.isWhitespace() || ch in "();" -> {
                                input.unread(next)
                                break
                            }
                            else -> head.append(ch)
                        }
                    }
                    val tail = CommandTailReader(input, onComment)
                    onCommand(head.toString(), tail)
                    while (tail.read(discardBuffer) >= 0) {
                        // Drain ignored commands and the remainder of metadata commands.
                    }
                }
            }
        }
    }

    private class CommandTailReader(
        private val input: PushbackReader,
        private val onComment: (String) -> Unit
    ) : Reader() {
        private var depth = 1
        private var quoted: Char? = null
        private var escapedQuote = false

        override fun read(): Int {
            if (depth == 0) return -1
            val code = input.read()
            require(code >= 0) { "Incomplete SMT-LIB expression" }
            val ch = code.toChar()
            when {
                escapedQuote -> escapedQuote = false
                quoted != null -> if (ch == quoted) {
                    if (ch == '"') {
                        val next = input.read()
                        escapedQuote = next == '"'.code
                        if (!escapedQuote) quoted = null
                        if (next >= 0) input.unread(next)
                    } else {
                        quoted = null
                    }
                }
                ch == ';' -> {
                    onComment(input.readComment())
                    return '\n'.code
                }
                ch == '"' || ch == '|' -> quoted = ch
                ch == '(' -> depth++
                ch == ')' -> depth--
            }
            return code
        }

        override fun read(buffer: CharArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            var count = 0
            while (count < length) {
                val code = read()
                if (code < 0) break
                buffer[offset + count++] = code.toChar()
            }
            return if (count == 0) -1 else count
        }

        override fun close() = Unit // The enclosing command iterator owns the input.
    }

    /** Stream command names, skipping terms while respecting strings, quoted symbols and comments. */
    fun forEachHead(reader: Reader, onComment: (String) -> Unit, onHead: (String) -> Unit) {
        val buffer = CharArray(DEFAULT_BUFFER_SIZE)
        forEachCommand(reader, onComment) { head, tail ->
            while (tail.read(buffer) >= 0) {
                // Inspect command names without retaining their terms.
            }
            onHead(head)
        }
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
