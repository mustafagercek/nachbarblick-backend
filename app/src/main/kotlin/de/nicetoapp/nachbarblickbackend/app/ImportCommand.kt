package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportAmenities
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportListener
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.ImportOutcome
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.RunImports
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefineAmenities
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationContext
import java.time.Duration
import java.time.Instant

private const val USAGE = "Usage: import [--only areas,population,wind_turbines,solar_parks,battery_storages,amenities,charging_stations,hospitals] [--fresh] [--raw-only]"

internal data class ImportOptions(val only: Set<String> = emptySet(), val fresh: Boolean = false, val rawOnly: Boolean = false)

/** `--only areas,population` or `--only=areas`, without it all importers. `--fresh`: delete their data first. `--raw-only`: refine nothing */
internal fun parseImportOptions(args: List<String>): ImportOptions {
    var options = ImportOptions()
    val rest = args.flatMap { if (it.startsWith("--only=")) listOf("--only", it.removePrefix("--only=")) else listOf(it) }.iterator()
    while (rest.hasNext()) {
        options = when (rest.next()) {
            "--fresh" -> options.copy(fresh = true)
            "--raw-only" -> options.copy(rawOnly = true)
            "--only" -> {
                val names = if (rest.hasNext()) rest.next().split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet() else emptySet()
                require(names.isNotEmpty()) { USAGE }
                options.copy(only = names)
            }
            else -> throw IllegalArgumentException(USAGE)
        }
    }
    return options
}

/** [field]: only the methods for this column, then there is exactly one kind */
internal data class RefineTarget(val scope: RefineScope = RefineScope(), val field: RefinedField? = null)

/** In any order: areas like 08136065, kinds like `schools` or `bakery`, or one column like `schools.school_types`. Nothing = everything */
internal fun parseRefineTarget(args: List<String>): RefineTarget {
    val (areas, names) = args.partition { arg -> arg.all { it.isDigit() } }
    val columns = names.filter { '.' in it }
    require(columns.isEmpty() || names.size == 1) { "Only one column at a time" }
    val kinds = names.map { name ->
        val kind = name.substringBefore('.')
        requireNotNull(AmenityKind.entries.find { it.name.lowercase() in setOf(kind, kind.removeSuffix("s")) }) {
            "Unknown: $kind. There are: ${AmenityKind.entries.joinToString { it.name.lowercase() }}"
        }
    }
    val field = columns.singleOrNull()?.substringAfter('.')?.let { column ->
        requireNotNull(RefinedField.entries.find { it.name.lowercase() == column }) { "Unknown column: $column" }
    }
    return RefineTarget(RefineScope(areas.map(::AreaKey).toSet(), kinds.toSet()), field)
}

/** Only what matters to the person who waits. Errors of the libraries still show */
internal val IMPORT_LOGGING = mapOf(
    "spring.main.banner-mode" to "off",
    "spring.main.log-startup-info" to "false",
    "logging.pattern.console" to "%d{HH:mm:ss} %msg%n",
    "logging.level.root" to "warn",
    "logging.level.import" to "info",
    "logging.level.org.flywaydb" to "error", // warns that PostGIS already exists
)

/** Returns false if at least one import failed */
internal fun runImports(context: ApplicationContext, options: ImportOptions): Boolean {
    val log = LoggerFactory.getLogger("import")
    val start = Instant.now()
    val outcomes = context.getBean(RunImports::class.java).run(options.only, options.fresh, ImportLogger(log))
    val failed = outcomes.filterIsInstance<ImportOutcome.Failed>().map { it.importer }.toMutableList()
    if (options.rawOnly) {
        if (failed.isEmpty()) log.info("All raw data is in after {}. Next: scripts/refine.sh", since(start)) else log.error("Done in {}, but failed: {}", since(start), failed.joinToString())
        return failed.isEmpty()
    }
    val amenityImporters = context.getBeansOfType(ImportAmenities::class.java).values.map { it.name }
    if (outcomes.any { it is ImportOutcome.Ok && it.importer in amenityImporters } && !refine(context)) failed += "refine"
    if (!quality(context, save = failed.isEmpty())) failed += "quality"
    if (failed.isEmpty()) log.info("All done in {}", since(start)) else log.error("Done in {}, but failed: {}", since(start), failed.joinToString())
    return failed.isEmpty()
}

/** Returns false if it failed */
internal fun refine(context: ApplicationContext, scope: RefineScope = RefineScope()): Boolean {
    val log = LoggerFactory.getLogger("import")
    val start = Instant.now()
    val what = scope.kinds.joinToString { it.name.lowercase() }.ifEmpty { "the places" }
    log.info("Refining {}{}", what, if (scope.areas.isEmpty()) "" else scope.areas.joinToString(prefix = " in ") { it.value })
    try {
        val tables = context.getBean(RefineAmenities::class.java).run(scope, RefiningLogger(examples = false) { log.info("  {}", it) })
        advice(tables, all = scope.isAll).forEach { log.info("  {}", it) }
        log.info("  done in {}", since(start))
        return true
    } catch (error: Exception) {
        log.error("  FAILED after {}, the old findings stay", since(start), error)
        return false
    }
}

private class ImportLogger(private val log: Logger) : ImportListener {
    private var start = Instant.now()

    override fun started(importer: String, number: Int, total: Int) {
        start = Instant.now()
        log.info("[{}/{}] {}", number, total, importer)
    }

    override fun finished(outcome: ImportOutcome, number: Int, total: Int) {
        when (outcome) {
            is ImportOutcome.Ok -> with(outcome.result) {
                log.info("  done in {}: {} new, {} changed, {} missing", since(start), new, changed, missing)
                notes.forEach { log.info("  {}", it) }
                if (issues.isNotEmpty()) log.info("  {} issues, see table import_issues", issues.size)
            }
            is ImportOutcome.Failed -> log.error("  FAILED after {}, the old data stays", since(start), outcome.error)
        }
    }
}

internal fun since(start: Instant): String {
    val seconds = Duration.between(start, Instant.now()).seconds
    return if (seconds < 60) "$seconds s" else "${seconds / 60} min ${seconds % 60} s"
}
