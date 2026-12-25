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

    /** Did it work, and did it make nothing worse? Runs after each [refine], also in a dry run. It never stops anything, that is what a [PipelineCheck] is for */
    fun check(before: T, after: T, effect: StepEffect) {}
}

/** What a step says about its own work, shown right below it in the log */
class StepEffect {
    internal val numbers = mutableListOf<String>()
    internal val warnings = mutableListOf<String>()

    /** What it did, e.g. "100 -> 20 points" */
    fun show(text: String) {
        numbers += text
    }

    /** A person should look at this, e.g. because the step has no effect */
    fun warn(text: String) {
        warnings += text
    }
}

/** Makes something else of the data, e.g. projects of single plants */
interface PipelineBuilder<in T, out R> {
    val name: String

    fun build(data: T, report: PipelineReport): R

    /** The same as [PipelineStep.check] */
    fun check(before: T, after: @UnsafeVariance R, effect: StepEffect) {}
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
