package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.pipelines.places.PLACES
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefineAmenities
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefineScope
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.table
import de.nicetoapp.nachbarblickbackend.pipelines.shared.BuildTables
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportListener
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportOutcome
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Pipeline
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RunImports
import de.nicetoapp.nachbarblickbackend.pipelines.shared.SuspiciousImport
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationContext
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

private const val USAGE = "Usage: import [--only areas,population,wind_turbines,solar_parks,battery_storages,amenities,charging_stations,hospitals,official_schools] [--fresh] [--raw-only]"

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

/** The finished tables that are made without an assembly line */
internal val BUILT_TABLES = setOf("areas", "population", "wind_turbines", "solar_parks", "battery_storages")

/** [field]: only the methods for this column, then there is exactly one kind. [tables]: of [BUILT_TABLES]. [dryRun]: show what would change, keep nothing */
internal data class RefineTarget(
    val scope: RefineScope = RefineScope(), val field: RefinedField? = null, val tables: Set<String> = emptySet(), val dryRun: Boolean = false,
) {
    val isAll get() = scope.isAll && tables.isEmpty()

    /** False if only [tables] were asked for */
    val hasPlaces get() = isAll || !scope.isAll
}

/** In any order: areas like 08136065, kinds like `schools` or `bakery`, one column like `schools.school_types`, or tables like `population`. Nothing = everything. `--dry-run`: keep nothing */
internal fun parseRefineTarget(args: List<String>): RefineTarget {
    val (areas, words) = (args - DRY_RUN).partition { arg -> arg.all { it.isDigit() } }
    val (tables, names) = words.partition { it in BUILT_TABLES }
    require(tables.isEmpty() || areas.isEmpty()) { "${tables.joinToString()}: only for all of Germany" }
    val columns = names.filter { '.' in it }
    require(columns.isEmpty() || names.size == 1) { "Only one column at a time" }
    val kinds = names.map { name ->
        val kind = name.substringBefore('.')
        requireNotNull(AmenityKind.entries.find { kind == it.table || it.name.lowercase() in setOf(kind, kind.removeSuffix("s")) }) {
            "Unknown: $kind. There are: ${(BUILT_TABLES + AmenityKind.entries.map { it.name.lowercase() }).joinToString()}"
        }
    }
    val field = columns.singleOrNull()?.substringAfter('.')?.let { column ->
        requireNotNull(RefinedField.entries.find { it.name.lowercase() == column }) { "Unknown column: $column" }
    }
    return RefineTarget(RefineScope(areas.map(::AreaKey).toSet(), kinds.toSet()), field, tables.toSet(), dryRun = DRY_RUN in args)
}

private const val DRY_RUN = "--dry-run"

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
        if (failed.isEmpty()) log.info("All raw data is in after {}. Next: scripts/public/refine.sh", since(start)) else log.error("Done in {}, but failed: {}", since(start), failed.joinToString())
        return failed.isEmpty()
    }
    val downloaded = outcomes.filterIsInstance<ImportOutcome.Ok>().map { it.importer }.toSet()
    // One table can have several downloads, e.g. population
    val pipelines = context.getBeansOfType(Pipeline::class.java).values
    val raw = pipelines.flatMap { it.downloads }.filter { it.name in downloaded }.map { it.table }.toSet()
    val tables = pipelines.flatMap { it.tables }.filter { table -> table.from.any(raw::contains) }.map { it.name }.toSet()
    if (tables.isNotEmpty() && !build(context, tables, options.fresh)) failed += "build"
    if ((downloaded intersect PLACES).isNotEmpty() && !refine(context)) failed += "refine"
    if (!quality(context, save = failed.isEmpty())) failed += "quality"
    if (failed.isEmpty()) log.info("All done in {}", since(start)) else log.error("Done in {}, but failed: {}", since(start), failed.joinToString())
    return failed.isEmpty()
}

/** Makes the finished tables for areas, population and energy from the raw data. [tables]: empty = all. Returns false if at least one failed */
internal fun build(context: ApplicationContext, tables: Set<String> = emptySet(), fresh: Boolean = false, dryRun: Boolean = false): Boolean {
    val log = LoggerFactory.getLogger("import")
    log.info("Building {} from the raw data", tables.joinToString().ifEmpty { "areas, population and energy" })
    return try {
        context.getBean(BuildTables::class.java).run(tables, fresh, ImportLogger(log, examples = dryRun)).none { it is ImportOutcome.Failed }
    } catch (error: IllegalArgumentException) {
        log.error("  {}", error.message)
        false
    }
}

/** [examples]: also show some findings of each step. Returns false if it failed */
internal fun refine(context: ApplicationContext, scope: RefineScope = RefineScope(), examples: Boolean = false): Boolean {
    val log = LoggerFactory.getLogger("import")
    val start = Instant.now()
    val what = scope.kinds.joinToString { it.name.lowercase() }.ifEmpty { "the places" }
    log.info("Refining {}{}", what, if (scope.areas.isEmpty()) "" else scope.areas.joinToString(prefix = " in ") { it.value })
    try {
        val tables = context.getBean(RefineAmenities::class.java).run(scope, RefiningLogger(examples) { log.info("  {}", it) })
        advice(tables, all = scope.isAll).forEach { log.info("  {}", it) }
        log.info("  done in {}", since(start))
        return true
    } catch (error: Exception) {
        log.failed("the old findings stay", start, error)
        return false
    }
}

/** [examples]: show some issues, because a dry run does not keep them in import_issues */
private class ImportLogger(private val log: Logger, private val examples: Boolean = false) : ImportListener {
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
                if (issues.isNotEmpty()) log.info(if (examples) "  {} issues, for example:" else "  {} issues, see table import_issues", issues.size)
                if (examples) issues.shuffled(Random(1)).take(5).forEach { log.info("    {}: {}", it.externalId, it.reason) }
            }
            is ImportOutcome.Failed -> log.failed("the old data stays", start, outcome.error)
        }
    }
}

/** Where in the code it happened only matters if we did not expect it */
private fun Logger.failed(consequence: String, start: Instant, error: Exception) =
    if (error is SuspiciousImport) error("  FAILED after {}, {}: {}", since(start), consequence, error.message)
    else error("  FAILED after {}, {}", since(start), consequence, error)

internal fun since(start: Instant): String {
    val seconds = Duration.between(start, Instant.now()).seconds
    return if (seconds < 60) "$seconds s" else "${seconds / 60} min ${seconds % 60} s"
}
