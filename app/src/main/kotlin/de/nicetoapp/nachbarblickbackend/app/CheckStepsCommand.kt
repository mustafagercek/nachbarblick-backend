package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.CheckSteps
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationContext

/** Shows for each refining step what it adds and how often it is right. Changes nothing. Returns false if it failed */
internal fun checkSteps(context: ApplicationContext, target: RefineTarget = RefineTarget()): Boolean {
    val log = LoggerFactory.getLogger("import")
    return try {
        log.info("Trying out the refining steps, nothing is saved")
        val tables = context.getBean(CheckSteps::class.java).run(
            target.scope, target.field,
            started = { kind, step -> log.info("  trying {} for {} ...", step, kind.text) },
            done = { check -> if (check.findings.isNotEmpty()) details(check).forEach { log.info("{}", it) } },
        )
        log.info("Summary")
        tables.flatMap(::summary).forEach { log.info("{}", it) }
        advice(tables, all = target.scope.isAll).forEach { log.info("{}", it) }
        log.info("Done, the data is as before")
        true
    } catch (error: Exception) {
        log.error("  FAILED to check the steps", error)
        false
    }
}
