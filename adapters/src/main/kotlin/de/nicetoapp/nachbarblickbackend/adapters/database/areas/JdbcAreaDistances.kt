package de.nicetoapp.nachbarblickbackend.adapters.database.areas

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.ports.AreaDistances
import org.springframework.jdbc.core.simple.JdbcClient

class JdbcAreaDistances(private val jdbc: JdbcClient) : AreaDistances {

    override fun toMunicipalityKm(points: List<Pair<MunicipalityKey, GeoPoint>>): List<Double?> {
        importLog.info("  checking {} locations", points.size)
        return jdbc.sql(
            """
            SELECT CASE WHEN m.key IS NULL THEN -1
                WHEN ST_Covers(m.boundary, p.point) THEN 0 -- almost always, and much faster than the distance
                ELSE ST_Distance(m.boundary::geography, p.point::geography) / 1000 END
            FROM (SELECT key, nr, ST_SetSRID(ST_MakePoint(x, y), 4326) AS point
                FROM unnest(:keys::text[], :x::float8[], :y::float8[]) WITH ORDINALITY AS u(key, x, y, nr)) AS p
            LEFT JOIN municipalities m ON m.key = p.key ORDER BY p.nr
            """,
        )
            .param("keys", points.map { it.first.value }.toTypedArray())
            .param("x", points.map { it.second.lon }.toTypedArray()).param("y", points.map { it.second.lat }.toTypedArray())
            .query { row, _ -> row.getDouble(1) }.list().map { km -> km.takeIf { it >= 0 } }
    }

    override fun knownMunicipalities(keys: Set<MunicipalityKey>): Set<MunicipalityKey> =
        jdbc.sql("SELECT key FROM municipalities WHERE key = ANY(:keys::text[])")
            .param("keys", keys.map { it.value }.toTypedArray())
            .query { row, _ -> MunicipalityKey(row.getString(1)) }.list().toSet()
}
