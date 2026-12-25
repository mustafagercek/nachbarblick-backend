package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import com.sun.net.httpserver.HttpServer
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind.CHARGING_STATION
import de.nicetoapp.nachbarblickbackend.domain.model.ChargingDetails
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.PlugType.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.fetchAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.net.InetSocketAddress
import java.time.LocalDate

class ChargingStationSourceTest {
    private val files = mutableMapOf<String, String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val body = files[exchange.requestURI.path]?.toByteArray()
            exchange.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
            body?.let { exchange.responseBody.write(it) }
            exchange.close()
        }
        start()
    }

    @AfterEach
    fun stop() = server.stop(0)

    private fun fetch() = ChargingStationSource(Downloads(), "http://127.0.0.1:${server.address.port}/page").fetchAll()

    @Test
    fun `one place per location, newest file`() {
        files["/page"] = """<a href="/x/Ladesaeulenregister_BNetzA_2026-11-01.csv">alt</a> <a href="/x/Ladesaeulenregister_BNetzA_2026-12-08.csv">neu</a>"""
        files["/x/Ladesaeulenregister_BNetzA_2026-12-08.csv"] = "\uFEFFRegister;;\r\nHinweis: \"offen;;\r\n" + listOf(
            "Ladeeinrichtungs-ID;Betreiber;Straße;Hausnummer;Adresszusatz;Breitengrad;Längengrad;Anzahl Ladepunkte;Nennleistung Ladeeinrichtung [kW];Inbetriebnahmedatum;Steckertypen1;Nennleistung Stecker1;Steckertypen2;Nennleistung Stecker2",
            "12;Stadtwerke Aalen GmbH;Weg;1a;\"zwei\r\nZeilen; hier\";48,5;10,1;2;300;01.02.2024;\"DC Fahrzeugkupplung Typ Combo 2 (CCS); DC CHAdeMO\";\"50; 150\";AC Typ 2 Steckdose;22",
            "11;Stadtwerke Aalen GmbH;Weg;1;;48,5;10,1;2;44;23.11.2022;AC Typ 2 Steckdose;22;AC Typ 2 Steckdose;22",
            "11;Stadtwerke Aalen GmbH;Weg;1;;48,5;10,1;2;44;23.11.2022;AC Typ 2 Steckdose;22;AC Typ 2 Steckdose;22",
            "13;Erika Beispiel;Platz;0;;48,6;10,2;1;3,7;05.06.2020;AC Schuko;3,7;;",
            "14;Beispiel AG;Platz;2;;;;1;11;05.06.2020;AC Typ 2 Steckdose;11;;",
        ).joinToString("\r\n")
        val extract = fetch()
        assertEquals(LocalDate.of(2026, 12, 8), extract.dataDate)
        assertEquals(1, extract.withoutPosition)
        assertEquals(
            listOf(
                Amenity("11", CHARGING_STATION, "Stadtwerke Aalen GmbH", "Weg 1", GeoPoint(48.5, 10.1), null,
                    ChargingDetails(150.0, 4, setOf(TYPE_2, CCS, CHADEMO), LocalDate.of(2022, 11, 23))),
                Amenity("13", CHARGING_STATION, null, "Platz", GeoPoint(48.6, 10.2), null,
                    ChargingDetails(3.7, 1, setOf(SCHUKO), LocalDate.of(2020, 6, 5))),
            ),
            extract.amenities,
        )
        assertEquals(listOf("12", "11", "13", "14"), extract.records.map { it.externalId })
        assertEquals(false, extract.records.any { "Beispiel" in it.values["Betreiber"].orEmpty() && "AG" !in it.values["Betreiber"].orEmpty() })
    }

    @Test
    fun `says when the page or the file has changed`() {
        files["/page"] = "nothing here"
        assertThrows<IOException> { fetch() }
        files["/page"] = """<a href="/Ladesaeulenregister_BNetzA_2026-12-08.csv">neu</a>"""
        files["/Ladesaeulenregister_BNetzA_2026-12-08.csv"] = "Ladeeinrichtungs-ID;Breitengrad;Längengrad\r\n1;48,5;10,1"
        assertThrows<IOException> { fetch() }
    }
}
