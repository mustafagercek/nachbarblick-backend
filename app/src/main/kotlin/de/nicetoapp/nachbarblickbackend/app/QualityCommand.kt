package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.QualityChange
import de.nicetoapp.nachbarblickbackend.domain.usecases.quality.MeasureQuality
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationContext

/** Without [save]: shows everything and changes nothing. With it: shows and saves only what changed. Returns false if it failed */
internal fun quality(context: ApplicationContext, save: Boolean): Boolean {
    val log = LoggerFactory.getLogger("import")
    return try {
        log.info(if (save) "Data quality, changes since the last time" else "Data quality, filled fields")
        val changes = context.getBean(MeasureQuality::class.java).run(save).filter { !save || it.isChange }
        changes.forEach { log.info("  {}", describe(it)) }
        if (changes.isEmpty()) log.info("  nothing")
        val worse = changes.filter { it.isWorse }
        if (worse.isNotEmpty()) log.warn("WARNING {} values are worse than the last time", worse.size)
        worse.forEach { log.warn("  {}", describe(it)) }
        true
    } catch (error: Exception) {
        log.error("  FAILED to measure the data quality", error)
        false
    }
}

/** "schools school_types: 57.6 % -> 63.1 % (2768 of 4387, before 2526 of 4387)" */
internal fun describe(change: QualityChange): String {
    val (now, before) = change
    val name = listOf(now.key.table, now.key.group, now.key.field).filter { it.isNotEmpty() }.joinToString(" ")
    if (before == null || !change.isChange) return "$name: ${percent(now.percent)} (${now.filled} of ${now.total})"
    return "$name: ${percent(before.percent)} -> ${percent(now.percent)} (${now.filled} of ${now.total}, before ${before.filled} of ${before.total})"
}
