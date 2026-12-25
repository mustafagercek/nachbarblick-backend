package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Stage
import de.nicetoapp.nachbarblickbackend.domain.model.columns
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.Agreement
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.PlaceCount
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.uselessSteps
import java.util.Locale
import kotlin.math.abs

/**
 * One assembly line, station by station: how many rows went in and came out, and which values were added. Nothing if it changed nothing.
 * The shares can also rise because rows without a value are gone, so what each method filled is behind them.
 */
internal fun summary(table: TableResult): List<String> = buildList {
    val stations = table.steps.groupBy { it.stage }.filterValues { steps -> steps.any { it.findings.isNotEmpty() } }
    if (stations.isEmpty()) return@buildList
    val total = "  ${table.kind.text.padEnd(NAME)}${arrow("${table.before.total}", "${table.after.total}")}"
    // One station needs no list
    stations.entries.singleOrNull()?.takeIf { (stage) -> stage == Stage.CLEANING || stage == Stage.RESOLUTION }?.let { (stage, steps) ->
        add("$total  ${stage.text}: ${rows(steps)}")
        return@buildList
    }
    add(total.trimEnd())
    for ((stage, steps) in stations) {
        var title = "${stage.ordinal + 1} ${stage.text}"
        fun line(text: String) { add("    ${title.padEnd(NAME - 2)}$text".trimEnd()); title = "" }
        if (steps.first().before.total != steps.last().after.total) line("${arrow("${steps.first().before.total}", "${steps.last().after.total}")}  ${rows(steps)}")
        if (stage == Stage.ENRICHMENT) for ((column, methods) in steps.groupBy { it.column!! }) {
            line("${share(methods.first().before, methods.last().after, column)}  ${column.text}: ${methods.joinToString { filledBy(it, column) }}")
        }
        if (stage == Stage.CORRECTION) line(" ".repeat(ARROW) + "  " + steps.flatMap { it.findings.entries }.joinToString { "${it.value} ${it.key.text}" })
    }
    val columns = table.steps.mapNotNull { it.column }.distinct()
    columns.forEachIndexed { i, column -> add("    ${(if (i == 0) "= result" else "").padEnd(NAME - 2)}${share(table.before, table.after, column)}  ${column.text}") }
}

/** "merge_nested -280, merge_nearby -52" */
private fun rows(steps: List<StepCheck>) = steps.filter { it.before.total != it.after.total }.joinToString { "${it.step} ${signed(it.after.total - it.before.total)}" }.ifEmpty { "only values" }

private fun share(before: PlaceCount, after: PlaceCount, column: RefinedField) = arrow(percent(before.percent(column)), percent(after.percent(column)))

/** "from_name +2230 (97.7 % right)" */
private fun filledBy(check: StepCheck, column: RefinedField) =
    "${check.step.removePrefix("${column.text}_")} ${signed(check.new[column] ?: 0)}${right(check.agreement[column])}"

/** All warnings, and with [all] places also the steps nobody needs */
internal fun advice(tables: List<TableResult>, all: Boolean): List<String> {
    val advice = tables.flatMap { it.steps }.flatMap { step -> step.warnings.map { "${step.step}: $it" } } +
        (if (all) uselessSteps(tables) else emptyList()).map { "$it: found nothing, can it be removed?" }
    val title = when (advice.size) { 0 -> "No warnings"; 1 -> "1 warning"; else -> "${advice.size} warnings" }
    return listOf(title) + advice.map { "  $it" }
}

/** One step with examples */
internal fun details(check: StepCheck): List<String> = buildList {
    add("${check.stage.text} ${check.step}: " + check.findings.entries.joinToString { "${it.value} ${it.key.text}" })
    if (check.before.total != check.after.total) add("    places: ${check.before.total} -> ${check.after.total}")
    for (field in check.kind.columns) {
        val new = check.new[field] ?: 0
        // Merging shifts most shares a tiny bit, that is not worth a line
        if (new == 0 && abs(check.points(field)) < 0.5) continue
        add(
            "    ${field.text}: ${check.before.filled[field]} (${percent(check.before.percent(field))}) -> " +
                "${check.after.filled[field]} (${percent(check.after.percent(field))})" + if (new > 0) ", $new new" else "",
        )
    }
    for ((field, result) in check.agreement) {
        add("    ${field.text} compared with the source: ${percent(result.percent)} the same (${result.agree} of ${result.total}), ${result.partly.size} partly, ${result.contradict.size} contradict")
        result.contradict.take(EXAMPLES).forEach { add("        contradicts: $it") }
        result.partly.take(EXAMPLES).forEach { add("        partly: $it") }
    }
    if (check.suspicious.isNotEmpty()) add("    hidden although the source knows it well: ${check.suspicious.size}")
    check.suspicious.take(EXAMPLES).forEach { add("        $it") }
    check.warnings.forEach { add("    WARNING $it") }
}

internal val Enum<*>.text get() = name.lowercase()

internal fun percent(value: Double?) = value?.let { String.format(Locale.ROOT, "%.1f %%", it) } ?: "no data"

private fun arrow(before: String, after: String) = "${before.padStart(8)} -> ${after.padEnd(8)}"

private fun signed(number: Int) = if (number > 0) "+$number" else "$number"

/** With only a few cases a percentage would say nothing */
private fun right(result: Agreement?) = when {
    result == null -> ""
    result.total < StepCheck.ENOUGH -> " (${result.agree} of ${result.total} right)"
    else -> " (${percent(result.percent)} right)"
}

private const val NAME = 26
private const val ARROW = 20
private const val EXAMPLES = 8
