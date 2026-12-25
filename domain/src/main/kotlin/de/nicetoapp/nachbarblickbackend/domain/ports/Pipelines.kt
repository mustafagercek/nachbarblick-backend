package de.nicetoapp.nachbarblickbackend.domain.ports

import de.nicetoapp.nachbarblickbackend.domain.model.RawRecord

/** Says what the rows of a raw table mean: gives fields our names and values. Changes nothing else, that is what a [PipelineStep] is for */
fun interface Interpreter<out T> {
    fun interpret(records: List<RawRecord>): T
}

/** One change to the data of a pipeline. Knows only the data, not where it comes from or goes to */
interface PipelineStep<T> {
    /** For the log, e.g. simplify_boundaries */
    val name: String

    fun refine(data: T): T
}

/** Looks at the finished data before it is saved */
fun interface PipelineCheck<in T> {
    /** Throws a SuspiciousImport if something must be wrong. Then nothing is saved and the old data stays */
    fun check(data: T)
}
