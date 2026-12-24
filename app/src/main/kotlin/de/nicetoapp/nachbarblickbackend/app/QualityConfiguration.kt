package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.adapters.database.JdbcQualityMeter
import de.nicetoapp.nachbarblickbackend.adapters.quality.QualityHistoryFile
import de.nicetoapp.nachbarblickbackend.domain.usecases.quality.MeasureQuality
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import java.nio.file.Path

@Configuration
class QualityConfiguration {
    @Bean
    fun measureQuality(
        @Value("\${nachbarblick.quality-history-file}") history: Path, @Value("\${nachbarblick.commit:unknown}") commit: String, jdbc: JdbcTemplate,
    ) = MeasureQuality(JdbcQualityMeter(jdbc), QualityHistoryFile(history, commit))
}
