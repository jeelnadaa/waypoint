# The 3D city

Run in one work folder that has a `city/` folder and `newdelhi.osm.pbf` (an OpenStreetMap extract of New Delhi):

1. `fetch.py`: buildings from the Overture Maps release (needs `duckdb`)
2. `route.py`: streets, places and the drive from Connaught Place to India Gate (needs `osmium`)
3. `bake.py`: everything into `delhi.bin` and `delhi.json` (needs `osmium`, `shapely`), then copy both to `static/data/`
