# Curated catalogue

`cars.csv` is the hand-curated catalogue (option A in [DATA_SOURCES.md](../../DATA_SOURCES.md)): one row per car
CarMatch carries, entered from real sources. It starts empty on purpose; no values are invented.

- Columns: see `CuratedCatalogueReader.COLUMNS`. Quote any value that contains a comma (`"msrp, hp: honda.com"`).
- `sources` and `as_of` are required: where the values came from and the date they were checked.
- `nhtsa_recalls_model` and `nhtsa_complaints_model` are NHTSA's own names, which differ between the two endpoints
  (2024 Civic sedan: recalls `CIVIC`, complaints `CIVIC SEDAN`). Check them against NHTSA before entering them.
- Reliability and aftermarket support are not in this file: they are published only from approved assessments
  ([CURATION.md](../../CURATION.md)).

Load it with `ImportMain` (see the README in the project root). This is real catalogue data, separate from the fixed
test data in `src/main/resources/db/cars.csv`.
