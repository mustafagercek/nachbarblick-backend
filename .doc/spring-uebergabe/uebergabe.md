# Übergabe: Backend von Python nach Kotlin + Spring

**Stand:** 23.12.2026 · beschreibt das Python-Backend, wie es heute läuft (rund 2.700 Zeilen)

## Dateien in diesem Ordner
- `uebergabe.md`: dieses Dokument, hier anfangen
- `init.sql`: alle 16 Tabellen → wird die erste Flyway-Migration (`V1__init.sql`)
- `schema.puml`: Tabellen als Bild, nur das Fachliche
- `openapi.json`: die API ganz genau, Vorlage für Controller + DTOs
- `queries.md`: alle SQL-Abfragen
- `beispiele/`: echte Antworten der API, als Vergleich für Tests
- `init.sql` + `schema.puml` sind Kopien vom 23.12.2026 · gelten im neuen Projekt, dort weiterpflegen

## 1. Worum geht es?
- **Nachbarblick:** Adresse rein → geplante Vorhaben in der Nähe raus
- **Zielgruppe:** Hauskäufer, der eine Adresse prüft · Ranglisten sind ein Extra
- **Pilot:** Ostalbkreis (`08136`) · Gebiete + Einwohner sind für ganz Deutschland da

| Teil | Stand |
|---|---|
| Kreise, Gemeinden, Umrisse | ✅ ganz Deutschland |
| Einwohner je Jahr, 2009–2025 | ✅ ganz Deutschland |
| Suche nach Ort, Kreis, Adresse, PLZ | ✅ Adressen nur in Baden-Württemberg |
| Windräder | Code fertig, nur je Kreis · **Tabelle ist gerade leer** |
| Solar, Speicher, Internet, Orte, Haltestellen, Bebauungspläne | nur Tabellen, kein Import |
| Hochwasser, Lärm | nur Idee, keine Tabelle |

## 2. Was bleibt, was wird neu?
- **Bleibt:** PostgreSQL + PostGIS, Tabellen, API (Adressen + Feldnamen), Frontend
- **Neu:** alles in `backend/src`
- **Prüfstein:** Das Frontend läuft ohne Änderung am Code weiter

## 3. Architektur
Abhängigkeiten nur nach innen: `app → adapters → domain` · in `domain`: `usecases → ports → model`

```
domain/                 reines Kotlin, kein Spring, kein SQL
  model/                District, Municipality, Keys, Geo, Metric, Source, EnergyProject …
  ports/                Reading (für Anfragen) · Importing (Importer, Quellen, Speichern)
  usecases/             je Klasse 1 Aufgabe
    imports/            RunImports + je Datensatz 1 Importer
adapters/
  api/                  Controller, DTOs, Kachel-Cache
  database/             je Thema 1 Klasse mit SQL
  sources/              je Datenquelle 1 Klasse, übersetzt in unsere Modelle
  photon/               Adresssuche
app/                    Spring Boot, steckt alles zusammen
```
- **Vorschlag:** drei Gradle-Module `domain`, `adapters`, `app` → falsche Abhängigkeiten von `domain` nach außen kompilieren nicht
- **Vorschlag:** `JdbcClient` mit eigenem SQL statt JPA: fast alle Abfragen brauchen PostGIS
- Use Cases ohne `@Service`, in `app` als `@Bean` anlegen → `domain` bleibt frei von Spring

| Python | Kotlin |
|---|---|
| `@dataclass(frozen=True)` | `data class` |
| `Protocol` | `interface` |
| `X \| None` | `X?` |
| Union (`Hit`) | `sealed interface` |
| `MunicipalityKey` usw. | `@JvmInline value class` mit Prüfung im `init` |
| Pydantic-Schema | DTO in `adapters/api` |
| `lru_cache` | Caffeine |
| `httpx` | `RestClient` |
| `main.py`, `jobs/run_imports.py` | `app` |

## 4. Datenmodell in Kurzform
- `StateKey` 2 Stellen (`08`) · `DistrictKey` 5 (`08136`) · `MunicipalityKey` 8 (`08136088` = Aalen)
- Kreis = erste 5 Stellen des Gemeindeschlüssels · Schlüssel immer als **Text**, sonst fehlt die führende 0
- `District`: name, state, districtType (rural · urban), status (active · planned · none), areaKm2, labelPoint, bbox
- `Municipality`: name, areaKm2, dataDate, labelPoint, bbox
- `population` steht nur in der eigenen Tabelle: Gemeinde = neuester Stichtag · Kreis = Summe, fehlt eine Gemeinde → `null`
- `EnergyProject` + Details je Art (`WindTurbine`) · Gesamthöhe = Nabe + halber Rotor
- `Source`: id, name, url, license, attribution · **jede importierte Tabelle hat `source_id`**

## 5. API
Genau: `openapi.json`

| Endpunkt | Liefert |
|---|---|
| `GET /v1/districts` | alle Kreise, nach Name |
| `GET /v1/municipalities?district=08136` | Gemeinden eines Kreises · 404, wenn es ihn nicht gibt |
| `GET /v1/tiles/municipalities/{z}/{x}/{y}.mvt` | Umrisse als Vector Tile · Zoom 0–12, sonst 404 |
| `GET /v1/search?q=` | bis 8 Treffer, 3–200 Zeichen |
| `GET /v1/energy-projects` | `?municipality=` **oder** `?lat=&lon=&radius_km=` (Standard 5, höchstens 20) **oder** alle |
| `GET /v1/metrics` | Liste der Kennzahlen |
| `GET /v1/metrics/{id}?state=08` | Rangliste eines Landes |
| `GET /v1/metrics/{id}/history?municipality=` | Werte je Jahr |

**Darauf achten**
- JSON in `snake_case`, Enums klein (`rural`, `population_density`)
- Leere Felder als `null` **mitschicken**, nicht weglassen
- `null` = keine Daten, nie 0
- Fehler: `{"detail": "…"}` · ungültige Angaben: 422 (Spring nimmt von sich aus 400)
- Treffer der Suche unterscheiden sich durch `kind`: `municipality` · `district` · `address`
- gzip einschalten
- DTOs heißen wie in `openapi.json`, daraus entstehen die TypeScript-Typen
- Frontend erwartet das Backend auf Port 8000 (`frontend/vite.config.ts`)
- `npm run types` liest `/openapi.json` → Pfad in springdoc genauso einstellen

## 6. Regeln der Use Cases
**Suche** (`Search`)
- Leerzeichen zusammenfassen · unter 3 Zeichen: leer
- Reihenfolge: bis 3 Gemeinden, bis 2 Kreise, dann Adressen · zusammen höchstens 8
- Stadtkreise weglassen, die Gemeinde steht schon da
- Adressen außerhalb unserer Gemeinden weglassen, ebenso Treffer, die nur der Gemeindename sind
- Photon nicht erreichbar: eigene Treffer trotzdem zeigen · gibt es keine → 503
- Namen vergleichen: klein, `ä` = `ae`, Bindestrich = Leerzeichen, Anfang jedes Wortes zählt

**Rangliste** (`RankByMetric`)
- Größter Wert zuerst · gleicher Wert = gleicher Rang, danach wird übersprungen (1, 2, 2, 4)
- Rang im Land + Rang im Kreis · ohne Daten: ans Ende, ohne Rang · unbekanntes Land → 404
- Kennzahlen: `population` (bars), `area` (km², bars), `population_density` (color) · Mengen = Balken, Verhältnisse = Farbe

**Verlauf** (`GetMetricHistory`)
- `breaks`: 2012 „Zensus 2011“, 2024 „Zensus 2022“ → Sprung ist kein echtes Wachstum
- Nur nennen, wenn das Jahr dabei ist und davor Werte liegen

**Energie-Vorhaben** (`ListEnergyProjects`)
- Umkreis: nächste zuerst, Abstand zum nächsten Windrad · danach Vorhaben derselben Gemeinde ohne Standort
- Stillgelegte + verschwundene weglassen
- `coverage` = `null`: hier haben wir keine Daten, **nicht** „nichts geplant“

**Kacheln** (`GetBoundaryTile`)
- Ebene `municipalities` mit `key`, `district_key`, `name` · ohne Gemeinden: leer, kein Fehler
- Fertig gepackt 10 min merken (bis 1.000 Stück), dazu `Cache-Control: public, max-age=600`
- Inhaltstyp `application/vnd.mapbox-vector-tile`

## 7. Importe
```kotlin
interface Importer {
    val name: String
    val source: Source
    fun run(): ImportResult   // new, changed, missing, notes
}
```
- **`RunImports`:** der Reihe nach, `areas` immer zuerst · einer schlägt fehl → protokollieren, die anderen laufen weiter
- **Ein Importer je Datensatz, nicht je Quelle** · weiß nichts vom Zeitplan
- Start von Hand oder per cron, alle oder einzelne (`--only population`) · nicht zusammen mit der API starten
- **Alles oder nichts:** eine Transaktion, bei Fehler bleiben die alten Daten
- Nur schreiben, was sich geändert hat · Verschwundenes markieren oder zählen, nie löschen
- Zu wenig Daten → abbrechen (`SuspiciousImport`)

### `areas`: Kreise + Gemeinden
- Quelle: [VG250-EW](https://daten.gdz.bkg.bund.de/produkte/vg/vg250-ew_ebenen_1231/), Datei `aktuell/vg250-ew_12-31.utm32s.gpkg.ebenen.zip` (~70 MB)
- Prüfsumme in `….zip.md5` · Download kommt manchmal unvollständig an → bis zu 3 Versuche
- Datenstand steht in `…aktualitaet.txt` (`31.12.2025`)
- GeoPackage-Ebenen: `vg250_gem`, `vg250_krs`, `vg250_lan` · nur Zeilen mit `GF = 4` (Landfläche)
- Spalten: `AGS` = key, `GEN` = name, `BEZ` = Art, `KFL` = Fläche km², `SN_L` = Land · negative Zahl = unbekannt
- `BEZ`: Landkreis, Kreis → rural · Stadtkreis, Kreisfreie Stadt → urban
- Umrisse in EPSG:25832 lesen, auf 20 m vereinfachen, in EPSG:4326 speichern
- **Alle Gemeinden zusammen vereinfachen**, sonst entstehen Lücken zwischen Nachbarn · Kreis-Umriss = seine vereinfachten Gemeinden vereinigt
- `label_point`: Punkt, der sicher **innerhalb** liegt
- `status` nur beim ersten Mal setzen (Ostalbkreis `active`, sonst `none`), danach nie überschreiben
- Abbrechen bei weniger als 90 % der bisherigen Gemeinden

### `population`: Einwohner je Jahr
- Gleiche Quelle, je Jahr ein Ordner (`2009/` … `2025/`) mit einem ZIP `…utm32s.shape….zip`
- Nur `vg250_gem.dbf` wird gebraucht → mit HTTP-Range lesen, ~1 MB statt ~70 MB je Jahr
- Spalten `AGS`, `GF` (= 4), `EWZ` · negativ = unbekannt · Stichtag 31.12.
- Gemeinden, die es nicht mehr gibt, weglassen (heute 2.266)
- Abbrechen, wenn ein Jahr weniger als 98 % der heutigen Anzahl liefert
- Fast 200.000 Zeilen: per `COPY` in eine temporäre Tabelle, dann abgleichen
- ⚠️ Zusammenschlüsse: rund 200 Gemeinden mit einem Sprung, der kein Wachstum ist, 896 beginnen erst nach 2009

### `energy_projects`: Windräder
- Quelle: [Marktstammdatenregister](https://www.marktstammdatenregister.de/MaStR), `GET /Einheit/EinheitJson/GetErweiterteOeffentlicheEinheitStromerzeugung`
- Parameter: `page`, `pageSize=500`, `filter=Energieträger~eq~'2497'~and~Gemeindeschlüssel~sw~'08136'` · Antwort: `Data`, `Total`
- Langsam abfragen: 1,5 s Pause, 60 s Timeout
- Nur ab 100 kW · Status-ID: 31 geplant · 35 + 37 in Betrieb · 38 stillgelegt · andere weglassen
- Geplant + alle Windräder mit `GenehmigungsMastrNummer` → `approved`
- Ein Vorhaben = gleicher Kreis + Windpark + Phase · `external_id` = `08136:windpark name:planned` (auch nach der Genehmigung `planned`)
- **Privatpersonen:** Betreiber-Art ≠ 517 → Name „Windrad <Gemeinde>“, nie den echten Namen
- Datum kommt als `/Date(1815609600000)/` · Leistung in kW → MW
- Kreis + 5 km Rand, immer ganze Nachbarkreise laden · Nachbarn heute fest eingetragen (`09571`, `09779`), geht jetzt über die Datenbank
- Standort über 10 km neben der Gemeinde → verwerfen, in `import_issues` notieren (6 Windräder standen in der Nordsee)
- Abbrechen bei weniger als der Hälfte der bisherigen Vorhaben
- Nach dem Import `source_coverage` für alle Gemeinden des Kreises setzen

### Adresssuche: Photon
- `https://photon.komoot.io/api` · öffentlicher Server nur für gelegentliche Suchen → vor dem Launch selbst betreiben
- Parameter: `q`, `lang=de`, `limit=20`, `countrycode=DE`, `bbox`, `lat`/`lon` (Nähe Aalen), mehrere `layer`
- Ohne Zahl im Text: `street, locality, district, city` · mit Zahl zusätzlich `house` und `other` (dort stecken die PLZ)
- Cafés, Haltestellen, Firmen aussortieren · gleiche Texte nur einmal · 5 s Timeout
- 500 Suchen im Arbeitsspeicher merken, nie auf Platte

## 8. Technische Stolperstellen
- ⚠️ **`ST_CoverageSimplify` läuft im jetzigen Image nicht** (`postgis/postgis:16-3.4` hat GEOS 3.9, nötig ist 3.12, getestet)
  - Ersatz: JTS ab 1.20 hat `org.locationtech.jts.coverage.CoverageSimplifier` · Klasse geprüft, Ergebnis noch nicht verglichen
  - Umrechnen nach EPSG:4326 kann PostGIS (`ST_Transform`)
- **GeoPackage lesen** = SQLite-Datei · GeoTools oder `sqlite-jdbc` + JTS (vor dem WKB steht ein eigener Kopf)
- **Das ist das größte Risiko → als Erstes bauen**
- `state=08` als Text lesen, nicht als Zahl
- `init.sql` legt mit `CREATE EXTENSION postgis` an → der Benutzer braucht die Rechte dafür
- Auf der bestehenden Datenbank Flyway mit `baselineOnMigrate` starten, sonst mit leerer Datenbank beginnen
- Mit Flyway fällt das Einhängen von `init.sql` in `docker-compose.yml` weg

## 9. Regeln, die weiter gelten
- Zugangsdaten nur in `.env`, nie im Code oder in Git
- Code, Kommentare, Datenbank, API englisch · Oberfläche + Doku deutsch
- **Gesuchte Adressen und Koordinaten nicht loggen, nicht speichern** (auch nicht im Zugriffs-Log)
- Keine Namen von Privatpersonen · `name` bleibt bei `doctor` + `dentist` leer (prüft auch die Datenbank)
- Quellen nur frei abrufbar, ehrlicher Bot-Name, langsam, Bot-Schutz nie umgehen
- Google-Maps-Daten nie speichern, nur verlinken
- Quellenangabe je Quelle anzeigen (`sources.attribution`)

## 10. Reihenfolge
1. Projekt mit drei Modulen, Flyway mit `init.sql`
2. Import `areas` + `GET /v1/districts` → **hier zeigt sich, ob der Umzug klappt**
3. Gemeinden, Kacheln, Suche
4. Import `population`, Kennzahlen, Verlauf
5. Windräder, dabei gleich als `Importer` in `RunImports`
6. Frontend umstellen, Python-Backend löschen
7. Weiter mit Solar + Speicher, dann Haltestellen

## 11. Woran merke ich, dass es stimmt?
- 400 Kreise (106 davon urban) · 10.949 Gemeinden · Datenstand 31.12.2025
- 183.124 Einwohnerzahlen · Summe 2025: 83.467.117 · Summe 2009: 78.502.367 (nur heutige Gemeinden)
- Aalen: 67.675 Einwohner, 146,58 km² · Platz 15 im Land, Platz 1 im Ostalbkreis
- Schwäbisch Gmünd: 63.930, Platz 16 · Stuttgart: 609.365, Platz 1
- Zweiter Import ohne neue Daten: 0 neu, 0 geändert
- Antworten gleich wie in `beispiele/`
- Windräder im Ostalbkreis, Stand 22.12.2026: 29 geplant, 82 in Betrieb (ändert sich)

## 12. Offen
- Karte, Suche + Ranglisten auf ganz Deutschland erweitern (heute Baden-Württemberg)
- Kacheln weit herausgezoomt über 1 MB → dort nur Kreise zeigen
- Zusammenschlüsse beim Einwohner-Verlauf kennzeichnen
- `average_age` braucht eine andere Quelle → wohl eigene Tabelle
- Änderungen mitschreiben (`data_changes`: was war vorher, was ist neu) · Idee, noch nicht gebaut
- Hochwasser + Lärm: Download fehlt · Bodenrichtwerte: Nutzung ungeklärt
- Ideen + Quellen für alles Weitere: `.doc/datenideen/`, `.doc/datenquellen.md` im alten Projekt
