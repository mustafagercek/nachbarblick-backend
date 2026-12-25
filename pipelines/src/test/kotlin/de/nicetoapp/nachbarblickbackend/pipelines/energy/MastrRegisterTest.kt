package de.nicetoapp.nachbarblickbackend.pipelines.energy

import com.sun.net.httpserver.HttpServer
import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisteredPlant.Phase
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.SolarDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.sources.MastrBatteryStorages
import de.nicetoapp.nachbarblickbackend.pipelines.energy.sources.MastrRegister
import de.nicetoapp.nachbarblickbackend.pipelines.energy.sources.MastrSolarParks
import de.nicetoapp.nachbarblickbackend.pipelines.energy.sources.MastrWindTurbines
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.fetchAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.net.InetSocketAddress
import java.time.Duration
import java.time.LocalDate

class MastrRegisterTest {
    private val queries = mutableListOf<String>()
    private var pages = listOf<String>()
    private var total = 0
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            queries += exchange.requestURI.query
            val body = """{"Data":[${pages.getOrElse(queries.size - 1) { "" }}],"Total":$total,"Errors":null}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}"
    private val source = MastrWindTurbines(Downloads(), url, Duration.ZERO)

    private fun <D> MastrRegister<D>.fetchAll() = interpret(fetch().records)

    @AfterEach
    fun stop() = server.stop(0)

    private fun row(id: Int, status: Int = 31, person: String = "\"517\"", approval: String = "null", key: String = "\"08136019\"") = """
        {"Id":$id,"MaStRNummer":"SEE$id","BetriebsStatusId":$status,"AnlagenbetreiberPersonenArt":$person,
        "AnlagenbetreiberName":"Erika Beispiel","WindparkName":" Windpark  Erika Beispiel ","GenehmigungsMastrNummer":$approval,
        "Gemeindeschluessel":$key,"Gemeinde":"Ellwangen (Jagst)","Breitengrad":48.95,"Laengengrad":10.27,
        "NabenhoeheWindenergieanlage":149.0,"RotordurchmesserWindenergieanlage":null,"Nettonennleistung":3600.0,
        "GeplantesInbetriebsnahmeDatum":"/Date(1815609600000)/"}"""

    @Test
    fun `reads all pages and translates the fields`() {
        pages = listOf(row(1) + "," + row(2, status = 37, approval = "\"SGE1\""), row(3, status = 99))
        total = 3
        val (planned, operating) = source.fetchAll().plants.also { assertEquals(2, it.size) }
        assertEquals(2, queries.size)
        assertTrue("page=1&pageSize=5000&filter=Energieträger~eq~'2497'" in queries[0], queries[0])
        assertEquals(Phase.PLANNED, planned.phase)
        assertFalse(planned.approved)
        assertEquals("Windpark Erika Beispiel", planned.group)
        assertEquals(LocalDate.of(2027, 7, 15), planned.expectedStart)
        assertEquals(3.6, planned.plant.powerMw)
        assertNull(planned.plant.details.rotorDiameterM)
        assertEquals(Phase.OPERATING, operating.phase)
        assertTrue(operating.approved)
    }

    @Test
    fun `names of private persons never leave the source`() {
        pages = listOf(row(1, person = "\"518\"") + "," + row(2, person = "null"))
        total = 2
        val raw = source.fetch()
        assertFalse(raw.records.any { "Erika" in it.values.toString() })
        source.interpret(raw.records).plants.forEach {
            assertNull(it.group)
            assertFalse("Erika" in it.toString())
        }
    }

    @Test
    fun `counts turbines without municipality, for example at sea`() {
        pages = listOf(row(1) + "," + row(2, key = "null") + "," + row(3, key = "\"05334\""))
        total = 3
        val register = source.fetchAll()
        assertEquals(listOf("SEE1"), register.plants.map { it.plant.externalId })
        assertEquals(2, register.withoutMunicipality)
    }

    @Test
    fun `fails when turbines are missing`() {
        pages = listOf(row(1))
        total = 2
        assertThrows<IOException> { source.fetch() }
    }

    private fun unit(id: Int, kw: Double, more: String) = """
        {"Id":$id,"MaStRNummer":"SEE$id","BetriebsStatusId":35,"Gemeindeschluessel":"08136019","Gemeinde":"Ellwangen (Jagst)",
        "EinheitName":"PV Erika Beispiel","AnlagenbetreiberName":"Erika Beispiel","LokationMastrNr":"SEL1","Nettonennleistung":$kw,$more}"""

    @Test
    fun `solar asks for open land and roofs separately`() {
        pages = listOf(
            unit(1, 8340.0, """"ArtDerSolaranlageId":852,"InAnspruchgenommeneFlaeche":15.3"""),
            unit(2, 1200.0, """"ArtDerSolaranlageId":853"""),
        )
        total = 1
        val plants = MastrSolarParks(Downloads(), url, Duration.ZERO).fetchAll().plants
        assertTrue("gt~'99'~and~Art der Solaranlage~eq~'852'" in queries[0], queries[0])
        assertTrue("gt~'999'~and~Art der Solaranlage~eq~'853'" in queries[1], queries[1])
        assertEquals(listOf(SolarDetails(SolarKind.OPEN_LAND, 15.3), SolarDetails(SolarKind.ROOF, null)), plants.map { it.plant.details })
        assertEquals("SEL1", plants[0].group)
        assertFalse("Erika" in plants.toString())
    }

    @Test
    fun `storage leaves out pumped hydro and impossible capacities`() {
        pages = listOf(listOf(
            unit(1, 2000.0, """"Stromspeichertechnologie":524,"NutzbareSpeicherkapazitaet":4000.0"""),
            unit(2, 2000.0, """"Stromspeichertechnologie":524,"NutzbareSpeicherkapazitaet":4.0"""),
            unit(3, 2000.0, """"Stromspeichertechnologie":1537,"NutzbareSpeicherkapazitaet":4000.0"""),
        ).joinToString(","))
        total = 3
        val plants = MastrBatteryStorages(Downloads(), url, Duration.ZERO).fetchAll().plants
        assertEquals(listOf(4.0, null), plants.map { it.plant.details.capacityMwh })
    }
}
