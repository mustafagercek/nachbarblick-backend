package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Stage
import de.nicetoapp.nachbarblickbackend.domain.model.columns
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.LineOverview
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.Agreement
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.PlaceCount
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.uselessSteps
import java.util.Locale
import kotlin.math.abs

/** How the lines are configured. Kinds with the same line are together */
internal fun configuration(lines: List<LineOverview>): List<String> = buildList {
    add("Assembly lines: raw rows -> ${lines.flatMap { it.stations }.map { it.stage }.distinct().sorted().joinToString("") { "${it.text} -> " }}finished rows")
    for ((stations, same) in lines.groupBy({ it.stations }, { it.kind })) {
        same.chunked(KINDS_PER_LINE).forEach { kinds -> add("  " + kinds.joinToString { it.text } + if (kinds.last() != same.last()) "," else "") }
        if (stations.isEmpty()) add("    nothing to do")
        var last: Stage? = null
        for (station in stations) {
            val title = if (station.stage == last) "" else title(station.stage)
            // "school_types: source > from_name > from_web_address"
            val steps = station.column?.let { "${it.text}: ${station.steps.joinToString(" > ")}" } ?: station.steps.joinToString()
            add("    ${title.padEnd(NAME - 2)}$steps")
            last = station.stage
        }
    }
    if (lines.any { line -> line.stations.any { it.column != null } }) add("  a > b: b is only asked if a has no answer")
}

/** Which source delivered how many rows */
internal fun intakeReport(rows: Map<String, Int>) =
    "    ${title(Stage.INTAKE).padEnd(NAME - 2)}${"${rows.values.sum()}".padStart(8)} ${"rows".padEnd(11)}  ${rows.entries.joinToString { "${it.key} ${it.value}" }}".trimEnd()

/** What a station did: how many rows went in and came out, and which values were added */
internal fun stationReport(stage: Stage, steps: List<StepCheck>): List<String> = buildList {
    var title = title(stage)
    fun line(text: String) { add("    ${title.padEnd(NAME - 2)}$text".trimEnd()); title = "" }
    val (before, after) = steps.first().before to steps.last().after
    if (stage == Stage.ENRICHMENT) for ((column, methods) in steps.groupBy { it.column!! }) {
        line("${share(methods.first().before, methods.last().after, column)}  ${column.text}: ${methods.joinToString { filledBy(it, column) }}")
    } else line("${arrow("${before.total}", "${after.total}")}  ${findings(stage, steps)}")
}

/** The whole line. The shares can also rise because rows without a value are gone, so the stations show what each method filled */
internal fun resultReport(table: TableResult): List<String> = buildList {
    add("    ${"= result".padEnd(NAME - 2)}${arrow("${table.before.total}", "${table.after.total}")}  rows")
    for (column in table.steps.mapNotNull { it.column }.distinct()) add("    ${"".padEnd(NAME - 2)}${share(table.before, table.after, column)}  ${column.text}")
}

/** A line with a single station fits into one line of text */
internal fun shortReport(table: TableResult): String {
    val found = table.steps.groupBy { it.stage }.filterValues { steps -> steps.any { it.findings.isNotEmpty() } }
    return "${arrow("${table.before.total}", "${table.after.total}")}  " + found.entries.joinToString("; ") { (stage, steps) -> "${stage.text}: ${findings(stage, steps)}" }.ifEmpty { "nothing to change" }
}

private fun title(stage: Stage) = "${stage.ordinal + 1} ${stage.text}"

private fun findings(stage: Stage, steps: List<StepCheck>) = when {
    steps.all { it.findings.isEmpty() } -> "nothing to change"
    stage == Stage.CORRECTION -> steps.flatMap { it.findings.entries }.joinToString { "${it.value} ${it.key.text}" }
    else -> rows(steps)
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
private const val KINDS_PER_LINE = 6
private const val EXAMPLES = 8
