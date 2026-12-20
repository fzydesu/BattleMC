"""Package the built mod and BattleMC's install files for GitHub Releases."""

from zipfile import ZIP_DEFLATED, ZipFile

from install import MOD, PACKS, ROOT, SERVER_TEMPLATE


output = ROOT / "dist" / f"BattleMC-Install-{MOD.removeprefix('mcmap-terrain-').removesuffix('.jar')}.zip"
build = ROOT / "mods" / "mcmap-terrain" / "build" / "libs" / MOD
files = [
    ROOT / "LICENSE",
    ROOT / "README.md",
    ROOT / "scripts/room_tunnel.py",
    ROOT / "scripts/local_server.py",
    *(p for m in ("tide_court", "sand_post", "neon_dock", "skyfrost", "winter_fair") for p in
        [ROOT / "examples" / m / "map.json", *sorted((ROOT / "examples" / m / "structures").glob("*.nbt"))]),
    ROOT / "scripts" / "install.py",
    ROOT / "scripts" / "dependencies.json",
    *(ROOT / "datapacks" / f"{pack}.zip" for pack in PACKS),
    *(ROOT / "config" / entry for entry in ("mcmap-core.json", "mcmap-messages.json", "mcmap-items.json",
        "advancedcompass-client.toml", "gd656killicon/presets/91001.json")),
    *(SERVER_TEMPLATE / name for name in (
        "开服说明.md", "start.bat", "run.bat", "run.sh", "user_jvm_args.txt", "server.properties",
        "config/tacz-common.toml", "config/voicechat/voicechat-server.properties",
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
         "District", "ColumnTile", "LobbyPanel", "ArenaNetwork$Roster", "LobbyScreen", "PlayerRooms", "mixin/RoomAccessMixin")
    }
    if sum(n.startswith("assets/mcmap_terrain/textures/maps/") and n.endswith(".png") for n in entries) != 139:
        raise SystemExit("Incomplete map previews")
    missing = required - entries
    stale = {name for name in entries if name.startswith(
        ("mcmap/terrain/RatingBook", "mcmap/terrain/mixin/LootDetailMixin", "mcmap/terrain/ArenaMatch", "mcmap/terrain/CoreGameTests", "mcmap/terrain/MapGameTests",
         "mcmap/terrain/BetaGameTests", "mcmap/terrain/FrameProbe", "mcmap/terrain/PanelProbe", "mcmap/terrain/XmasGameTests", "mcmap/terrain/ModeGameTests"))}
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
