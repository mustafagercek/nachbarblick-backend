package de.nicetoapp.nachbarblickbackend.app

import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.runApplication
import kotlin.system.exitProcess

@SpringBootApplication
class NachbarblickBackendApplication

/** Without arguments: the API. `import [--only areas,population] [--fresh]`: runs the imports and ends. `refine [--area 08136065]`: only refines the places */
fun main(args: Array<String>) {
    val command = args.firstOrNull()
    if (command == "import" || command == "refine") {
        val options = if (command == "import") parseImportOptions(args.drop(1)) else ImportOptions()
        val areas = if (command == "refine") parseRefineAreas(args.drop(1)) else emptySet()
        val context = SpringApplicationBuilder(NachbarblickBackendApplication::class.java).web(WebApplicationType.NONE)
            .properties(IMPORT_LOGGING).run()
        val ok = context.use { if (command == "refine") refine(it, areas) else runImports(it, options) }
        exitProcess(if (ok) 0 else 1)
    }
    runApplication<NachbarblickBackendApplication>(*args)
}
