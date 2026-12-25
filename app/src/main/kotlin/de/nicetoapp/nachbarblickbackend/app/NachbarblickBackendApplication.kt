package de.nicetoapp.nachbarblickbackend.app

import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.runApplication
import kotlin.system.exitProcess

// The pipelines are in a package next to this one
@SpringBootApplication(scanBasePackages = ["de.nicetoapp.nachbarblickbackend"])
class NachbarblickBackendApplication

/** Without arguments: the API. `import [--only areas,population] [--fresh] [--raw-only]`: runs the imports and ends. `refine [schools] [08136065] [--dry-run]`: makes the finished tables from the raw data, downloads nothing. `quality`: shows how complete the data is. `check-steps [schools.school_types]`: shows what each refining step adds and how often it is right. `migrate`: only creates the tables */
fun main(args: Array<String>) {
    val command = args.firstOrNull()
    if (command == "import" || command == "refine" || command == "quality" || command == "check-steps" || command == "migrate") {
        val options = if (command == "import") parseImportOptions(args.drop(1)) else ImportOptions()
        val target = if (command == "refine" || command == "check-steps") parseRefineTarget(args.drop(1)) else RefineTarget()
        // Merging needs all columns, so saving only one would not fit the rest
        require(command != "refine" || target.field == null) { "refine works on whole kinds, e.g. schools. For one column there is check-steps" }
        require(command != "check-steps" || target.tables.isEmpty()) { "check-steps is only for places" }
        require(command != "check-steps" || !target.dryRun) { "check-steps never keeps anything, leave out --dry-run" }
        val context = SpringApplicationBuilder(NachbarblickBackendApplication::class.java).web(WebApplicationType.NONE)
            .properties(if (target.dryRun) IMPORT_LOGGING + DRY_RUN_SETTINGS else IMPORT_LOGGING).run()
        val ok = context.use {
            when (command) {
                "migrate" -> true // Flyway has already run at the start
                "quality" -> quality(it, save = false)
                "check-steps" -> checkSteps(it, target)
                // The history is about all places, so not after only some
                "refine" -> {
                    fun run(): Boolean {
                        val built = (!target.isAll && target.tables.isEmpty()) || build(it, target.tables, dryRun = target.dryRun)
                        // All kinds with examples would be too long to read
                        return (!target.hasPlaces || refine(it, target.scope, examples = target.dryRun && target.scope.kinds.isNotEmpty())) && built
                    }
                    if (target.dryRun) tablesAreCurrent(it) && dryRun(it, ::run) else run() && (!target.isAll || quality(it, save = true))
                }
                else -> runImports(it, options)
            }
        }
        exitProcess(if (ok) 0 else 1)
    }
    runApplication<NachbarblickBackendApplication>(*args)
}
