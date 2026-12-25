package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.pipelines.quality.MeasureQuality
import org.flywaydb.core.Flyway
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationContext
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import javax.sql.DataSource

/** Without this the start would already create changed tables again, and that cannot be taken back */
internal val DRY_RUN_SETTINGS = mapOf("spring.flyway.enabled" to "false")

/** False if the SQL files have changed since the tables were created. Then the result would not fit the real run */
internal fun tablesAreCurrent(context: ApplicationContext): Boolean {
    val current = Flyway.configure().dataSource(context.getBean(DataSource::class.java)).load().validateWithResult().validationSuccessful
    if (!current) {
        LoggerFactory.getLogger("import").error(
            "The SQL files have changed since the tables were created, so a dry run is not possible. " +
                "First run scripts/public/recreate.sh, or scripts/public/refine.sh if only R__places.sql or R__refined.sql has changed",
        )
    }
    return current
}

/**
 * Runs [work] like a real run, also with saving, shows what it did to the data quality and takes everything back.
 * So it cannot differ from the real run. Only the counters for new ids move on, which does not matter.
 */
internal fun dryRun(context: ApplicationContext, work: () -> Boolean): Boolean {
    val log = LoggerFactory.getLogger("import")
    val quality = context.getBean(MeasureQuality::class.java)
    // All stores use this one. Nested: if one of them fails, only its own changes are taken back at once and the others can go on
    val stores = context.getBean(TransactionTemplate::class.java)
    val usual = stores.propagationBehavior
    stores.propagationBehavior = TransactionDefinition.PROPAGATION_NESTED
    log.info("DRY RUN: everything is calculated, nothing is kept")
    return try {
        TransactionTemplate(context.getBean(PlatformTransactionManager::class.java)).execute { all ->
            try {
                val before = quality.measure()
                val ok = work()
                log.info("Data quality, what this run would change")
                val changes = quality.changesSince(before)
                changes.forEach { log.info("  {}", describe(it)) }
                if (changes.isEmpty()) log.info("  nothing")
                val worse = changes.filter { it.isWorse }
                if (worse.isNotEmpty()) log.warn("WARNING {} values would be worse than now", worse.size)
                worse.forEach { log.warn("  {}", describe(it)) }
                ok
            } finally {
                all.setRollbackOnly()
            }
        }
    } catch (error: Exception) {
        log.error("  FAILED", error)
        false
    } finally {
        stores.propagationBehavior = usual
        log.info("DRY RUN is over, the data is as before")
    }
}
