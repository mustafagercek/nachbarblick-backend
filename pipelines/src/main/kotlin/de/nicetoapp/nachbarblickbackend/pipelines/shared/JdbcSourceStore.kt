package de.nicetoapp.nachbarblickbackend.pipelines.shared

import de.nicetoapp.nachbarblickbackend.domain.model.Source
import org.springframework.jdbc.core.simple.JdbcClient

class JdbcSourceStore(private val jdbc: JdbcClient) : SourceStore {

    override fun save(source: Source) {
        jdbc.sql(
            """
            INSERT INTO sources (id, name, url, license, attribution) VALUES (:id, :name, :url, :license, :attribution)
            ON CONFLICT (id) DO UPDATE SET name = excluded.name, url = excluded.url,
                license = excluded.license, attribution = excluded.attribution
            """,
        )
            .param("id", source.id).param("name", source.name).param("url", source.url)
            .param("license", source.license).param("attribution", source.attribution)
            .update()
    }
}
