# Christmas World placement plan

Status: a code-based automatic generator is now implemented on the branch; no world save has been modified. See [CHRISTMAS-WORLD-GENERATOR.md](CHRISTMAS-WORLD-GENERATOR.md) for commands and validation gates.

## Placement rules
- Target dimension: fern:forge_christmas_test; verify the live registry key before placement.
- Spawn: `(140, 22, 103)`. The complete generated district is translated 200 blocks east (+X), so its central plaza/tree is centered at `(340, 21, 103)`. All generated structures and paths share this translation; spawn remains clear.
- Preserve terrain and existing builds. Survey every footprint and full height; move a build rather than clear an occupied area.
- Keep at least 7 blocks between standalone buildings and a 5-block clear path around activity stations.
- Do not change the Main World border. Christmas World target: 100,000-block diameter (±50,000 X/Z from its verified center).
- Test imports on a disposable world copy and back up the save before any live change. Do not pregenerate the whole border.

## Spawn-relative district layout

The layout below documents the original district geometry before its uniform +200 X translation. The current generator applies that offset to every generated block.
North is negative Z. Coordinates are proposed footprint centers.

| Feature | Relative center (X, Z) | Reserved footprint |
|---|---:|---:|
| Grand tree / Star plaza | (0, 0) | 45 × 45 |
| Santa workshop | (0, -62) | 35 × 27 |
| Reindeer stable / sleigh pad | (48, -58) | 27 × 21 |
| Gingerbread bakery | (62, 8) | 23 × 21 |
| Candy-cane market | (62, 43) | 31 × 15 |
| Frozen pond / warming hut | (0, 70) | 43 × 35 |
| Snowy cottage lane | (-62, 8) | 55 × 25 |
| Forest trail / lookout | (-75, -65) | 35 × 35 |
| Train station / short rail loop | (0, 125) | 45 × 25 |
| Ice palace / aurora terrace | (90, -100) | 39 × 35 |

These were planning reservations. The first generator implementation uses compact original vanilla-block builds rather than importing candidate schematics; verify actual footprints on a disposable save before live placement.

## Small free structure candidates
These are candidate references only; no file has been downloaded or validated for the server.

1. Christmas market stall — 11 × 8 × 10, 264 blocks, Litematic. MC Planner states that use is allowed on private servers but excludes commercial servers and requires creator credit; it also forbids re-uploading or selling the file. Use only if the server's use complies with that licence. https://www.mc-planner.com/schematics/christmas-market-stall
2. Mrs Claus's cottage — 22 × 10 × 21, 905 blocks, Litematic. Same MC Planner restrictions. Potential fit for the west cottage lane only if permitted. https://www.mc-planner.com/schematics/mrs-claus-cottage
3. Gingerbread house — 11 × 10 × 14, 386 blocks, Litematic. Same MC Planner restrictions. Potential fit for the bakery district only if permitted. https://www.mc-planner.com/schematics/gingerbread-house

MC Planner's terms exclude commercial servers (including servers earning money through paid ranks, shops, or ads). Do not use these assets if Forge is monetized or the licence does not clearly cover the intended use. Do not commit or redistribute downloaded schematic files.

A 30 KB Northstar Christmas Lodge is also listed at Abfielder (42 × 28 × 42), but its stated CC BY-NC-SA 4.0 licence is non-commercial and requires attribution/share-alike. Do not use it for a commercial server. https://www.abfielder.com/Products/ProductDetails.php?id=16368

## Import and validation checklist
1. Obtain the current Christmas World save and create a verified backup.
2. Record the exact dimension key, spawn XYZ, border center, terrain height, and existing build footprints.
3. Download candidate files directly from their creators; record file hash, dimensions, author, licence, and source URL.
4. Inspect metadata and palette; reject unknown block IDs, command blocks, unexpected entities, or unsupported block-entity payloads.
5. Convert/import on a disposable copy using a tool compatible with the actual server version. Do not assume Java schematic formats are Bedrock mcstructure files or that a 1.21 build is valid on 26.3.
6. Test one small structure, restart the test server, and verify blocks, orientation, collision, lighting, and Java/Bedrock visibility.
7. Validate each footprint against existing terrain/builds; place in small batches with rollback points.
8. Prepare a backup-first deployment package only after successful tests. Production placement requires explicit owner approval.

## Blockers
- The actual Christmas World save is not available in this repository context; the recovered spawn anchor is `(140, 22, 103)`.
- No schematic has been downloaded, inspected, or tested against the exact 26.3 runtime.
- Licence compatibility with Forge's monetization status is unconfirmed.
- No live-world structure placement or border change has been performed. The generator still needs a successful exact-version build and disposable-save test.