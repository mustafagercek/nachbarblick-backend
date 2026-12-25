package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcRefinementStore
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.CheckSteps
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefinementPlan
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.StepCheck
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationContext
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.util.Locale
import kotlin.math.abs

/** Shows for each refining step what it adds and how often it is right. Changes nothing. Returns false if it failed */
internal fun checkSteps(context: ApplicationContext, target: RefineTarget = RefineTarget()): Boolean {
    val log = LoggerFactory.getLogger("import")
    return try {
        log.info("Trying out the refining steps, nothing is saved")
        val plan = context.getBean(RefinementPlan::class.java)
        val steps = target.field?.let { plan.only(target.scope.kinds.single(), it) } ?: plan.steps
        val store = JdbcRefinementStore(context.getBean(JdbcTemplate::class.java), context.getBean(TransactionTemplate::class.java))
        val checks = CheckSteps(steps, store).run(
            target.scope,
            started = { log.info("  trying {} ...", it) },
            done = { check -> describe(check, examples = true).forEach { log.info("{}", it) } },
        )
        summary(checks, all = target.scope.isAll).forEach { log.info("{}", it) }
        log.info("Done, the data is as before")
        true
    } catch (error: Exception) {
        log.error("  FAILED to check the steps", error)
        false
    }
}

/** [examples]: also single schools */
internal fun describe(check: StepCheck, examples: Boolean): List<String> = buildList {
    val found = check.findings.entries.joinToString { "${it.value} ${it.key.text}" }.ifEmpty { "nothing" }
    add("${check.step}: $found")
    val before = check.kinds.values.sumOf { it.before.total }
    val after = check.kinds.values.sumOf { it.after.total }
    if (before != after) add("    places: $before -> $after")
    for ((kind, change) in check.kinds) for (field in change.after.filled.keys) {
        val new = change.new[field] ?: 0
        // Merging shifts most shares a tiny bit, that is not worth a line
        if (new == 0 && abs(change.points(field)) < 0.5) continue
        add(
            "    ${kind.text} ${field.text}: ${change.before.filled[field]} (${percent(change.before.percent(field))}) -> " +
                "${change.after.filled[field]} (${percent(change.after.percent(field))})" + if (new > 0) ", $new new" else "",
        )
    }
    for ((field, result) in check.agreement) {
        add("    ${field.text} compared with the source: ${percent(result.percent)} the same (${result.agree} of ${result.total}), ${result.partly.size} partly, ${result.contradict.size} contradict")
        if (examples) result.contradict.take(EXAMPLES).forEach { add("        contradicts: $it") }
        if (examples) result.partly.take(EXAMPLES).forEach { add("        partly: $it") }
    }
    if (examples && check.suspicious.isNotEmpty()) add("    hidden although the source knows the type: ${check.suspicious.size}")
    if (examples) check.suspicious.take(EXAMPLES).forEach { add("        $it") }
    check.warnings.forEach { add("    WARNING $it") }
}

/** The schools after each step, and all warnings again. [all]: false after a run for only some places */
internal fun summary(checks: List<StepCheck>, all: Boolean): List<String> = buildList {
    if (checks.isEmpty()) return@buildList
    if (checks.any { it.schools.total > 0 }) addAll(schools(checks))
    val advice = checks.flatMap { check -> check.warnings.map { "${check.step}: $it" } } +
        checks.filter { all && it.isUseless }.map { "${it.step}: found nothing, can it be removed?" }
    add(if (advice.isEmpty()) "No warnings" else "${advice.size} warnings")
    advice.forEach { add("  $it") }
}

private fun schools(checks: List<StepCheck>): List<String> = buildList {
    val width = maxOf(checks.maxOf { it.step.length }, "before".length) + 2
    fun row(step: String, vararg cells: String) = "  " + step.padEnd(width) + cells.joinToString("") { it.padStart(12) }
    add("Schools after each step")
    add(row("", "schools", "type", "private", "address", "type right"))
    val shown = listOf(SCHOOL_TYPES, IS_PRIVATE, ADDRESS)
    checks.firstNotNullOfOrNull { it.kinds[AmenityKind.SCHOOL]?.before }?.let { start ->
        add(row("before", "${start.total}", *shown.map { percent(start.percent(it)) }.toTypedArray(), "-"))
    }
    for (check in checks) {
        // With only a few cases the percentage would say nothing
        val right = check.agreement[SCHOOL_TYPES]?.takeIf { it.total >= StepCheck.ENOUGH }?.let { percent(it.percent) } ?: "-"
        add(row(check.step, "${check.schools.total}", *shown.map { percent(check.schools.percent(it)) }.toTypedArray(), right))
    }
}

private val Enum<*>.text get() = name.lowercase()

internal fun percent(value: Double?) = value?.let { String.format(Locale.ROOT, "%.1f %%", it) } ?: "no data"

private const val EXAMPLES = 8
