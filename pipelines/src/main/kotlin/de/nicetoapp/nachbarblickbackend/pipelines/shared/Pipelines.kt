package de.nicetoapp.nachbarblickbackend.pipelines.shared

/** Says what the rows of a raw table mean: gives fields our names and values. Changes nothing else, that is what a [PipelineStep] is for */
fun interface Interpreter<out T> {
    fun interpret(records: List<RawRecord>): T
}

/** One change to the data of a pipeline */
interface PipelineStep<T> {
    /** For the log, e.g. simplify_boundaries */
    val name: String

    fun refine(data: T, report: PipelineReport): T
}

/** Makes something else of the data, e.g. projects of single plants */
interface PipelineBuilder<in T, out R> {
    val name: String

    fun build(data: T, report: PipelineReport): R
}

/** Looks at the data as it is at this point of the pipeline */
fun interface PipelineCheck<in T> {
    /** Throws a SuspiciousImport if something must be wrong. Then nothing is saved and the old data stays */
    fun check(data: T)
}

/** What the steps want to tell about their work */
class PipelineReport {
    internal val notes = mutableListOf<String>()
    internal val issues = mutableListOf<ImportIssue>()

    /** For the log */
    fun note(text: String) {
        notes += text
    }

    /** One entry that a person should look at, goes into the table import_issues */
    fun issue(externalId: String, reason: String) {
        issues += ImportIssue(externalId, reason)
    }
}
