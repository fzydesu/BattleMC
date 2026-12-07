"""Package the built mod and BattleMC's install files for GitHub Releases."""

from zipfile import ZIP_DEFLATED, ZipFile

from install import MOD, PACKS, ROOT, SERVER_TEMPLATE


output = ROOT / "dist" / f"BattleMC-Install-{MOD.removeprefix('mcmap-terrain-').removesuffix('.jar')}.zip"
build = ROOT / "mods" / "mcmap-terrain" / "build" / "libs" / MOD
files = [
    ROOT / "LICENSE",
    ROOT / "README.md",
    ROOT / "开发者交接与分支指南.md",
    ROOT / "scripts" / "install.py",
    ROOT / "scripts" / "dependencies.json",
    *(ROOT / "datapacks" / f"{pack}.zip" for pack in PACKS),
    *(path for path in (ROOT / "config").rglob("*") if path.is_file()),
    *(SERVER_TEMPLATE / name for name in (
        "start.bat", "run.bat", "run.sh", "user_jvm_args.txt", "server.properties",
        "config/tacz-common.toml", "config/voicechat/voicechat-server.properties", "开服说明.md",
        "TaCZ-Loot-Editor.html",
    )),
]

for path in [build, *files]:
    if not path.is_file():
        raise SystemExit(f"Missing release input: {path}")
output.parent.mkdir(parents=True, exist_ok=True)
with ZipFile(output, "w", compression=ZIP_DEFLATED) as archive:
    for path in files:
        archive.write(path, path.relative_to(ROOT).as_posix())
    archive.write(build, f"binaries/{MOD}")
print(output)
