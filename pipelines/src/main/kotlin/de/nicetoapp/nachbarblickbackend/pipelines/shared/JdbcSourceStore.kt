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

    override fun addToTable(table: String, source: Source, all: Set<String>) {
        jdbc.sql("DELETE FROM table_sources WHERE table_name = :table AND source_id NOT IN (:all)").param("table", table).param("all", all + source.id).update()
        jdbc.sql("INSERT INTO table_sources (table_name, source_id) VALUES (:table, :source) ON CONFLICT DO NOTHING").param("table", table).param("source", source.id).update()
    }

    override fun tablesWithoutSource(): List<String> =
        jdbc.sql(
            """
            SELECT tablename FROM pg_tables
            WHERE schemaname = 'public' AND tablename NOT LIKE 'intake\_%' AND tablename NOT IN (:technical)
                AND tablename NOT IN (SELECT table_name FROM table_sources) ORDER BY tablename
            """,
        )
            .param("technical", TECHNICAL).query(String::class.java).list().filterNotNull()
            .filter { jdbc.sql("SELECT EXISTS (SELECT FROM public.$it)").query(Boolean::class.java).single() }

    private companion object {
        val TECHNICAL = listOf(
            "sources", "table_sources", "source_coverage", "import_runs", "import_issues", "amenity_refinements", "flyway_schema_history", "spatial_ref_sys",
        )
    }
}
