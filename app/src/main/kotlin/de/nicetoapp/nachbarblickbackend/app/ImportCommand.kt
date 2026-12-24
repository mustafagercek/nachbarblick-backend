package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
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

private const val USAGE = "Usage: import [--only areas,population,wind_turbines,solar_parks,battery_storages,amenities,charging_stations,hospitals] [--fresh]"

internal data class ImportOptions(val only: Set<String> = emptySet(), val fresh: Boolean = false)

/** `--only areas,population` or `--only=areas`, without it all importers. `--fresh`: delete their data first */
internal fun parseImportOptions(args: List<String>): ImportOptions {
    var options = ImportOptions()
    val rest = args.flatMap { if (it.startsWith("--only=")) listOf("--only", it.removePrefix("--only=")) else listOf(it) }.iterator()
    while (rest.hasNext()) {
        options = when (rest.next()) {
            "--fresh" -> options.copy(fresh = true)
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

/** `--area 08136065` or several with commas. Without it everywhere */
internal fun parseRefineAreas(args: List<String>): Set<AreaKey> {
    if (args.isEmpty()) return emptySet()
    val keys = if (args.size == 1 && args[0].startsWith("--area=")) args[0].removePrefix("--area=")
    else args.takeIf { it.size == 2 && it[0] == "--area" }?.get(1)
    val areas = keys.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
    require(areas.isNotEmpty()) { "Usage: refine [--area 08136065,08136088]" }
    return areas.map(::AreaKey).toSet()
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
    val amenityImporters = context.getBeansOfType(ImportAmenities::class.java).values.map { it.name }
    if (outcomes.any { it is ImportOutcome.Ok && it.importer in amenityImporters } && !refine(context)) failed += "refine"
    if (!quality(context, save = failed.isEmpty())) failed += "quality"
    if (failed.isEmpty()) log.info("All done in {}", since(start)) else log.error("Done in {}, but failed: {}", since(start), failed.joinToString())
    return failed.isEmpty()
}

/** Returns false if it failed */
internal fun refine(context: ApplicationContext, areas: Set<AreaKey> = emptySet()): Boolean {
    val log = LoggerFactory.getLogger("import")
    val start = Instant.now()
    log.info("Refining the places{}", if (areas.isEmpty()) "" else areas.joinToString(prefix = " in ") { it.value })
    try {
        val checks = context.getBean(RefineAmenities::class.java).run(areas) { step -> describe(step, examples = false).forEach { log.info("  {}", it) } }
        summary(checks, all = areas.isEmpty()).forEach { log.info("  {}", it) }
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

private fun since(start: Instant): String {
    val seconds = Duration.between(start, Instant.now()).seconds
    return if (seconds < 60) "$seconds s" else "${seconds / 60} min ${seconds % 60} s"
}
