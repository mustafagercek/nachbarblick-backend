# Plan: Nachbarblick-Backend in Kotlin + Spring

Grundlage: `.doc/spring-uebergabe/` · Stand 23.12.2026

## Schritt 1: Datenbank + Importe ✅
- [x] Module `domain` (gemeinsam mit der API), `pipelines` (von der Quelle bis zur fertigen Tabelle), `app` · Flyway mit `V1__init.sql` (aus der Übergabe, `source_id` jetzt hinten) · Port 8000 · `.env`
- [x] `RunImports`, Import `areas` (JTS statt `ST_CoverageSimplify`), Import `population`
- [x] Import `solar_parks` (Freifläche ab 100 kW, Dach ab 1 MW) + `battery_storages` (ab 1 MW, ohne Pumpspeicher), ganz Deutschland
- [x] Import `amenities` aus OpenStreetMap: 27 Arten, erst Baden-Württemberg (`nachbarblick.osm.region`, später `germany`) · Arten als Enum `AmenityKind` in `domain`, je Quelle ein eigener Parser
- [x] Import `charging_stations`: Ladesäulenregister als zweite Quelle für `amenities` (ganz Deutschland) · Details (kW, Ladepunkte, Stecker) in eigener Tabelle `charging_stations`
- [x] Eine Quelle je Art: Ladesäulen aus dem Register, Krankenhäuser aus dem Bundes-Klinik-Atlas, alles andere aus OSM
- [x] Details in eigenen Tabellen: `schools` (Schulart, privat), `doctors` (Fachrichtung), `hospitals` (Betten, Notfallstufe, Abteilungen)
- [x] Verfeinerung (`RefineAmenities`, `scripts/public/refine.sh`): Rohdaten im Schema `raw`, Ergebnisse je Schritt in `amenity_refinements`, je Download genau eine Tabelle `raw.<quelle>_<inhalt>` mit den Originalwerten (`data` als JSON, gilt für jede neue Quelle), Station `intake` deutet sie (`AmenitySource.interpret`) und schreibt `intake.amenities` + Details, App liest nur das Schema `public` mit einer fertigen Tabelle je Art (`schools`, `bakeries`, `doctors` …, `R__places.sql`), Zwischenstände im Schema `intake`
- [x] Schritte: keine echten Schulen ausblenden · Schulart aus Namen und Webadresse · Kitas, Hochschulen, übrige Hallen und Schulhöfe ausblenden · Doppeltes in Umrissen zusammenfassen · gleicher Name bis 50 m zusammenfassen (nicht Ladesäulen, Kliniken) · Korrekturen aus `data/amenity-corrections.csv`
- [x] Aufbau als Fließband (`AssemblyLine` je Art): `intake` (welche Quellen) → `clean` → `enrich` je Spalte (stärkste Methode zuerst, `WhatTheSourceSays` = Wert der Quelle) → `resolve` → Korrekturen. Eigene Schnittstelle und eigener Ordner je Station, Spalte `stage` in `amenity_refinements`
- [ ] Genauigkeit: 100–200 zufällige Schulen von Hand prüfen (`data/school-truth.csv`), nicht zum Schreiben von Regeln verwenden
- [x] Auch Gebiete, Einwohner und Energie erst nach `raw` (`raw.bkg_areas`, `raw.bkg_population`, `raw.mastr_…`), `BuildTables` macht daraus die fertigen Tabellen (Teil von `scripts/public/refine.sh`)
- [x] Amtliche Schulliste (Kultusministerium BW, WFS, `raw.kultus_schools`): füllt fehlende Schularten, nach Name + Ort zugeordnet
- [ ] Aus derselben Liste: Adressen, und Schulen, die in OSM fehlen
- [x] Datenqualität (`scripts/public/quality.sh`): je Tabelle, wie viele Zeilen die wichtigen Felder haben · Verlauf in `data/quality-history.csv` · neue Tabellen in `QualityChecks.kt` eintragen, ein Test prüft das
- [x] Prüfung nach jedem Schritt (`StepCheck`, in `refine.sh` und `check-steps.sh`): neue und verlorene Werte, Anteile, Übereinstimmung mit der Quelle · warnt bei Verschlechterung, unter 95 % richtig oder ohne Wirkung
- [ ] Genauigkeit messen: von Hand geprüfte Schulen in `data/school-truth.csv` · Verlauf in Grafana zeigen
- [ ] Verfeinerung mit LLM / Websuche, erst wenn feste Regeln nicht mehr helfen: Ergebnisse müssen Reset und neuen Lauf überleben (Kosten), nur für neue oder geänderte Orte, mit Beleg + Sicherheit
- [ ] Idee: eigene Tabelle für Störendes in der Nähe (Autobahn, Bahnlinie, Industrie, Hochspannung)
- [ ] Vor Veröffentlichung: G-BA fragen, ob die Daten des Klinik-Atlas genutzt werden dürfen, und das Kultusministerium BW wegen der Schulliste (Lizenz unklar)
- [ ] Bessere Schuldaten: beim Kultusministerium BW nach Liste und Lizenz fragen (OSM kennt nur ~50 % der Schularten, ~10 % privat/öffentlich)
- [x] `municipality_key` mit Fremdschlüssel bei `energy_projects` + allen drei Anlagen-Tabellen
- [x] Alle Kontrollzahlen aus Abschnitt 11 zu Gebieten + Einwohnern stimmen, zweiter Import: 0 neu, 0 geändert
- [x] Import `wind_turbines`: ganz Deutschland (nur an Land) · Ostalbkreis: 29 geplant, 82 in Betrieb wie in der Übergabe

## Schritt 2: Schema (`schema.puml`)
Reihenfolge: erst Bild, dann Änderungen direkt in `V1__init.sql` + `scripts/public/recreate.sh` (Tabellen in `public`, ohne Download) oder `scripts/db/reset.sh` (Tabellen in `raw`, lädt die Rohdaten neu), danach `scripts/public/refine.sh`. Übersicht: `scripts/README.md`. Fertige Orts-Tabellen stehen in `R__places.sql`, Schema `intake` in `R__refined.sql`: nach Änderungen dort reicht `scripts/public/refine.sh`, ohne Reset und Download. Neue Migrationen (`V2__…`) erst, wenn es eine Datenbank gibt, die man nicht löschen kann.

- [ ] Gebiete durchgehen: `districts`, `municipalities`, `population`, `broadband_coverage`
- [ ] Energie durchgehen: `energy_projects`, `wind_turbines`, `solar_parks`, `battery_storages`
- [ ] Orte + Pläne durchgehen: `amenities`, `public_transport_*`, `development_plans`
- [ ] 4 Tabellen fehlen im Bild: `sources`, `source_coverage`, `import_runs`, `import_issues` → als Gruppe „Technik“ ergänzen
- [ ] Felder ergänzen, die die API braucht: `districts.status`, `label_point` (Kreis + Gemeinde) · neu: `municipality_type`, `center_point`
- [ ] Farbe „vorhanden“ neu festlegen: Importe gibt es für Gebiete, Einwohner, Windräder, Solar, Speicher + Orte
- [ ] Beschlossene Änderungen in `V1__init.sql` eintragen, Bild und Datenbank vergleichen

**Zu entscheiden (mit Vorschlag)**
- Durchschnittsalter: Spalte `population.average_age` ist entfernt, braucht eine andere Quelle → später eigene Tabelle
- Tabellen ohne Import (Internet, Haltestellen, Bebauungspläne) → sind mit `V1` leer angelegt · so lassen

**Fertig, wenn** Bild und Datenbank übereinstimmen

## Danach: weitere Importe
3. Haltestellen
4. Internet, Bebauungspläne: Quellen erst klären

## Später: API + Frontend (vorerst zurückgestellt)
- `GET /v1/districts`, Gemeinden, Kacheln, Suche
- Kennzahlen, Verlauf, Energie-Vorhaben
- Frontend umstellen, Python-Backend löschen

Jeder Schritt wird gegen `openapi.json`, `beispiele/` und die Zahlen in Abschnitt 11 der Übergabe geprüft.
