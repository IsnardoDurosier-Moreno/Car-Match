# Curated catalogue

`cars.csv` is the hand-curated catalogue (option A in [DATA_SOURCES.md](../../DATA_SOURCES.md)): one row per car
CarMatch carries, entered from real sources. It starts empty on purpose; no values are invented.

- Columns: see `CuratedCatalogueReader.COLUMNS`. Quote any value that contains a comma (`"msrp, hp: honda.com"`).
- `sources` and `as_of` are required: where the values came from and the date they were checked.
- One row is one **configuration**: one powertrain of one trim. A trim offered with several powertrains gets one row
  per powertrain (each with its own `id`), and those rows must agree on the trim's `body_style`. Two rows with the same
  trim and the same powertrain are duplicates.
- `engine_builder` and `engine_code` identify the engine: who built it and their code for it (e.g. `Honda`, `L15B7`).
  Give both or leave both empty; empty means not known, and nothing is guessed. `transmission_code` is the maker's
  code for the transmission, optional. Enter codes only from a source, and name it in `sources`.
- `nhtsa_recalls_model` and `nhtsa_complaints_model` are NHTSA's own names, which differ between the two endpoints
  (2024 Civic sedan: recalls `CIVIC`, complaints `CIVIC SEDAN`). Check them against NHTSA before entering them.
- Reliability and aftermarket support are not in this file: they are published only from approved assessments
  ([CURATION.md](../../CURATION.md)).

Load it with `ImportMain` (see the README in the project root), into the real catalogue `car_dealership`; loading
it into the demo database is refused. This is real catalogue data, separate from the fixed
test data in `src/main/resources/db/cars.csv`.
