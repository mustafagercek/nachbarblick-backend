package de.nicetoapp.nachbarblickbackend.app

import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.runApplication
import kotlin.system.exitProcess

@SpringBootApplication
class NachbarblickBackendApplication

/** Without arguments: the API. `import [--only areas,population] [--fresh]`: runs the imports and ends */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "import") {
        val options = parseImportOptions(args.drop(1))
        val context = SpringApplicationBuilder(NachbarblickBackendApplication::class.java).web(WebApplicationType.NONE)
            .properties(IMPORT_LOGGING).run()
        val ok = context.use { runImports(it, options) }
        exitProcess(if (ok) 0 else 1)
    }
    runApplication<NachbarblickBackendApplication>(*args)
}
