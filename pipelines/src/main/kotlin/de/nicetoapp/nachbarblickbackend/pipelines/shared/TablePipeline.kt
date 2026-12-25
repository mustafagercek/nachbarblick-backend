package de.nicetoapp.nachbarblickbackend.pipelines.shared

import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.AssemblyLine
import kotlin.time.measureTimedValue

/**
 * The way of one data set from its raw table to the finished tables:
 *
 * ```
 * from -> needs -> interpret -> and -> refine -> build -> check -> saveTo
 * ```
 *
 * [Draft.and] takes in one more raw table. It, [Draft.refine], [Draft.build] and [Draft.check] run in the order in which they are written, all but interpret are optional.
 * Places have an AssemblyLine instead: there several rules can answer the same question, so each answer is kept with its reason.
 */
class TablePipeline<T> private constructor(
    private val draft: Draft<T>, val to: List<String>, override val canStartFresh: Boolean, private val save: (T, Boolean) -> ImportResult,
) : Importer {
    private val start = draft.start
    override val name = start.name
    override val source = start.source

    /** The raw tables */
    val from = listOf(start.from) + draft.others.map { it.table }

    /** Of all raw tables. The first one is [source] */
    val sources = (listOf(start.source) + draft.others.map { it.source }).distinct()

    /** Finished tables that must be filled before */
    val needs = draft.needs

    override fun run(fresh: Boolean): ImportResult {
        start.log("${from.joinToString(" + ")} -> ${draft.steps.joinToString(" -> ")} -> ${to.joinToString()}")
        needs.find { !start.raw.hasRows(it) }?.let { throw SuspiciousImport("$name needs the table $it, and that is empty") }
        val report = PipelineReport()
        val result = save(draft.produce(report), fresh)
        return result.copy(notes = result.notes + report.notes, issues = result.issues + report.issues)
    }

    internal class Input(val table: String, val source: Source)

    /** [log]: is told about each step */
    class Start internal constructor(
        internal val name: String, internal val source: Source, internal val raw: RawStore, internal val from: String, internal val log: (String) -> Unit,
        private val needs: List<String> = emptyList(),
    ) {
        /** Finished tables that a step looks into */
        fun needs(vararg tables: String) = Start(name, source, raw, from, log, needs + tables)

        fun <T> interpret(interpreter: Interpreter<T>): Draft<T> =
            Draft(this, needs, listOf("interpret")) { timed("interpret") { interpreter.interpret(raw.read(from)) } }

        internal fun <R> timed(step: String, run: () -> R): R {
            val (result, time) = measureTimedValue(run)
            log("$step: ${time.inWholeMilliseconds} ms")
            return result
        }
    }

    /** Not finished until it says where to save. [produce]: runs everything up to here */
    class Draft<T> internal constructor(
        internal val start: Start, internal val needs: List<String>, internal val steps: List<String>, internal val others: List<Input> = emptyList(),
        internal val produce: (PipelineReport) -> T,
    ) {
        /** Another raw table. [combine]: puts its data together with what is there so far */
        fun <S, R> and(table: String, source: Source, interpreter: Interpreter<S>, combine: (T, S) -> R): Draft<R> =
            Draft(start, needs, steps + "and $table", others + Input(table, source)) { report ->
                val data = produce(report)
                combine(data, start.timed("interpret $table") { interpreter.interpret(start.raw.read(table)) })
            }

        fun refine(vararg next: PipelineStep<T>): Draft<T> = next.fold(this) { draft, step ->
            draft.then(step.name, { before, after, effect -> step.check(before, after, effect) }) { data, report -> step.refine(data, report) }
        }

        fun <R> build(builder: PipelineBuilder<T, R>): Draft<R> =
            then(builder.name, { before, after, effect -> builder.check(before, after, effect) }) { data, report -> builder.build(data, report) }

        fun check(check: PipelineCheck<T>): Draft<T> = Draft(start, needs, steps, others) { report -> produce(report).also(check::check) }

        /** [tables]: all that [save] writes to. [canStartFresh]: false if other data refers to them. [save]: is also told whether to start fresh */
        fun saveTo(vararg tables: String, canStartFresh: Boolean = true, save: (T, Boolean) -> ImportResult) = TablePipeline(this, tables.toList(), canStartFresh, save)

        private fun <R> then(name: String, check: (T, R, StepEffect) -> Unit, run: (T, PipelineReport) -> R) = Draft(start, needs, steps + name, others) { report ->
            val data = produce(report)
            val result = start.timed(name) { run(data, report) }
            val effect = StepEffect().also { check(data, result, it) }
            effect.numbers.forEach { start.log("  $it") }
            effect.warnings.forEach { start.log("  WARNING $name: $it") }
            result
        }
    }

    companion object {
        fun from(table: String, name: String, source: Source, raw: RawStore, log: (String) -> Unit = {}) = Start(name, source, raw, table, log)
    }
}
