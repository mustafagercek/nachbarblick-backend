package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.columns
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.Agreement
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.StepCheck
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.TableResult
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.uselessSteps
import java.util.Locale
import kotlin.math.abs

/**
 * What refining did to one kind: the rows, then each column a method works on. Nothing if it changed nothing.
 * The numbers of the columns can also rise because rows without a value are gone, so what each method filled is behind them.
 */
internal fun summary(table: TableResult): List<String> = buildList {
    if (!table.isChanged) return@buildList
    val rows = table.steps.filter { it.before.total != it.after.total }.joinToString { "${it.step} ${signed(it.after.total - it.before.total)}" }
    add("  ${table.kind.text.padEnd(NAME)}${arrow("${table.before.total}", "${table.after.total}")}  $rows".trimEnd())
    // Those with methods of their own, and what corrections or merging have added elsewhere
    val withMethods = table.steps.mapNotNull { it.column }.toSet()
    for (field in table.kind.columns) {
        val filled = table.steps.filter { step -> (step.new[field] ?: 0) > 0 }
            .joinToString { "${it.step.removePrefix("${field.text}_")} ${signed(it.new.getValue(field))}${right(it.agreement[field].takeIf { _ -> it.column == field })}" }
        if (field !in withMethods && filled.isEmpty()) continue
        add("    ${field.text.padEnd(NAME - 2)}${arrow(percent(table.before.percent(field)), percent(table.after.percent(field)))}  $filled".trimEnd())
    }
}

/** All warnings, and with [all] places also the steps nobody needs */
internal fun advice(tables: List<TableResult>, all: Boolean): List<String> {
    val advice = tables.flatMap { it.steps }.flatMap { step -> step.warnings.map { "${step.step}: $it" } } +
        (if (all) uselessSteps(tables) else emptyList()).map { "$it: found nothing, can it be removed?" }
    val title = when (advice.size) { 0 -> "No warnings"; 1 -> "1 warning"; else -> "${advice.size} warnings" }
    return listOf(title) + advice.map { "  $it" }
}

/** One step with examples */
internal fun details(check: StepCheck): List<String> = buildList {
    add("${check.step}: " + check.findings.entries.joinToString { "${it.value} ${it.key.text}" })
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
private const val EXAMPLES = 8
