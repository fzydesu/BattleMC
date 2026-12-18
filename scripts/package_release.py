"""Package the built mod and BattleMC's install files for GitHub Releases."""

from zipfile import ZIP_DEFLATED, ZipFile

from install import MOD, PACKS, ROOT, SERVER_TEMPLATE


output = ROOT / "dist" / f"BattleMC-Install-{MOD.removeprefix('mcmap-terrain-').removesuffix('.jar')}.zip"
build = ROOT / "mods" / "mcmap-terrain" / "build" / "libs" / MOD
files = [
    ROOT / "LICENSE",
    ROOT / "README.md",
    ROOT / "1.1-Alpha-1.md",
    ROOT / "1.1-Alpha-2.md",
    ROOT / "1.1-Alpha-3.md",
    ROOT / "1.1-Beta-1.md",
    ROOT / "scripts/room_tunnel.py",
    ROOT / "scripts/local_server.py",
    *(p for m in ("tide_court", "sand_post", "neon_dock") for p in
        [ROOT / "examples" / m / "map.json", *sorted((ROOT / "examples" / m / "structures").glob("*.nbt"))]),
    ROOT / "开发者交接与分支指南.md",
    ROOT / "scripts" / "install.py",
    ROOT / "scripts" / "dependencies.json",
    *(ROOT / "datapacks" / f"{pack}.zip" for pack in PACKS),
    *(ROOT / "config" / entry for entry in ("mcmap-core.json", "mcmap-messages.json", "mcmap-items.json",
        "advancedcompass-client.toml", "gd656killicon/presets/91001.json")),
    *(SERVER_TEMPLATE / name for name in (
        "start.bat", "run.bat", "run.sh", "user_jvm_args.txt", "server.properties",
        "config/tacz-common.toml", "config/voicechat/voicechat-server.properties", "开服说明.md",
        "TaCZ-Loot-Editor.html",
    )),
]

for path in [build, *files]:
    if not path.is_file():
        raise SystemExit(f"Missing release input: {path}")

with ZipFile(build) as jar:
    entries = set(jar.namelist())
    required = {"mcmap_terrain.refmap.json", "mcmap-core.json"} | {
        f"mcmap/terrain/{name}.class" for name in
        ("MatchManager", "GameSession", "ModeRegistry", "BattleRoyaleMode", "ArenaBroadcast",
         "MapDefinition", "MapRegistry", "MapCommands", "ArenaMaps",
         "TeamRound", "DeathmatchMode", "DemolitionMode", "LootProfile",
         "mixin/LootDetailMixin", "ArenaNetwork$Roster", "RatingBook", "PlayerRooms", "mixin/RoomAccessMixin")
    }
    missing = required - entries
    stale = {name for name in entries if name.startswith(
        ("mcmap/terrain/ArenaMatch", "mcmap/terrain/CoreGameTests", "mcmap/terrain/MapGameTests",
         "mcmap/terrain/BetaGameTests", "mcmap/terrain/FrameProbe", "mcmap/terrain/ModeGameTests"))}
    if missing or stale:
        raise SystemExit(f"Invalid BattleMC JAR. Missing {sorted(missing)}, stale {sorted(stale)}. Rebuild from clean classes.")
    if jar.read("mcmap-core.json") != (ROOT / "config/mcmap-core.json").read_bytes():
        raise SystemExit("Rebuild the mod after changing mcmap-core.json.")

with ZipFile(ROOT / "datapacks/mcmap-lobby.zip") as lobby:
    for path in (ROOT / "datapacks/mcmap-lobby/data").rglob("*.mcfunction"):
        if lobby.read(path.relative_to(ROOT / "datapacks/mcmap-lobby").as_posix()).splitlines() != path.read_bytes().splitlines():
            raise SystemExit("Run scripts/build_datapacks.py before packaging the lobby.")

output.parent.mkdir(parents=True, exist_ok=True)
with ZipFile(output, "w", compression=ZIP_DEFLATED) as archive:
    for path in files:
        archive.write(path, path.relative_to(ROOT).as_posix())
    archive.write(build, f"binaries/{MOD}")
print(output)
