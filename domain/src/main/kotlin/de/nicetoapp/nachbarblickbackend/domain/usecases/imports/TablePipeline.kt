package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer
import de.nicetoapp.nachbarblickbackend.domain.ports.Interpreter
import de.nicetoapp.nachbarblickbackend.domain.ports.PipelineCheck
import de.nicetoapp.nachbarblickbackend.domain.ports.PipelineStep
import de.nicetoapp.nachbarblickbackend.domain.ports.RawStore
import kotlin.time.measureTimedValue

/**
 * The way of one data set from its raw table to the finished tables:
 *
 * ```
 * from -> interpret -> refine -> check -> saveTo
 * ```
 *
 * Places have an AssemblyLine instead: there several rules can answer the same question, so each answer is kept with its reason.
 */
class TablePipeline<T> private constructor(private val draft: Draft<T>, val to: List<String>, private val save: (T) -> ImportResult) : Importer {
    override val name = draft.start.name
    override val source = draft.start.source

    /** The raw table */
    val from = draft.start.from

    /** Other data can refer to these tables, so they are updated and never emptied */
    override val canStartFresh = false

    override fun run(fresh: Boolean): ImportResult = with(draft) {
        val log = start.log
        log("${start.from} -> ${(listOf("interpret") + steps.map { it.name }).joinToString(" -> ")} -> ${to.joinToString()}")
        val interpreted = timed("interpret", log) { interpreter.interpret(start.raw.read(start.from)) }
        val refined = steps.fold(interpreted) { data, step -> timed(step.name, log) { step.refine(data) } }
        checks.forEach { it.check(refined) }
        save(refined)
    }

    private fun <R> timed(step: String, log: (String) -> Unit, run: () -> R): R {
        val (result, time) = measureTimedValue(run)
        log("$step: ${time.inWholeMilliseconds} ms")
        return result
    }

    /** [log]: is told about each step */
    class Start internal constructor(
        internal val name: String, internal val source: Source, internal val raw: RawStore, internal val from: String, internal val log: (String) -> Unit,
    ) {
        fun <T> interpret(interpreter: Interpreter<T>) = Draft(this, interpreter, emptyList(), emptyList())
    }

    /** Not finished until it says where to save */
    class Draft<T> internal constructor(
        internal val start: Start, internal val interpreter: Interpreter<T>, internal val steps: List<PipelineStep<T>>, internal val checks: List<PipelineCheck<T>>,
    ) {
        /** In this order */
        fun refine(vararg next: PipelineStep<T>) = Draft(start, interpreter, steps + next, checks)

        fun check(vararg next: PipelineCheck<T>) = Draft(start, interpreter, steps, checks + next)

        /** [tables]: all that [save] writes to */
        fun saveTo(vararg tables: String, save: (T) -> ImportResult) = TablePipeline(this, tables.toList(), save)
    }

    companion object {
        fun from(table: String, name: String, source: Source, raw: RawStore, log: (String) -> Unit = {}) = Start(name, source, raw, table, log)
    }
}
