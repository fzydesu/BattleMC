"""Install the pinned BattleMC client or dedicated server into a Forge instance."""

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import shutil
import subprocess
import tempfile
from urllib.request import Request, urlopen
from zipfile import BadZipFile, ZipFile


ROOT = Path(__file__).resolve().parents[1]
SERVER_TEMPLATE = ROOT / "server" / "Broville-Forge-1.20.1"
FORGE = "1.20.1-47.4.28"
PACKS = ("mcmap-lobby", "mcmap-b-loot", "mcmap-weapon-pool")
MOD = "mcmap-terrain-1.0.2-alpha2.jar"


def matches(path, sha256):
    if not path.is_file():
        return False
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest() == sha256


def dependency(entry, cache, offline):
    filename = entry.get("filename") or Path(entry["path"]).name
    cached = cache / filename
    if matches(cached, entry["sha256"]):
        return cached
    if offline:
        raise ValueError(f"Missing from cache or wrong SHA-256: {cached}")

    cache.mkdir(parents=True, exist_ok=True)
    print(f"Downloading {filename}", flush=True)
    with tempfile.TemporaryDirectory(dir=cache) as staging:
        download = Path(staging) / filename
        request = Request(entry["url"], headers={"User-Agent": "BattleMC-Installer/1.0"})
        with urlopen(request, timeout=60) as response, download.open("wb") as output:
            shutil.copyfileobj(response, output)
        if not matches(download, entry["sha256"]):
            raise ValueError(f"Upstream SHA-256 mismatch: {filename}")
        download.replace(cached)
    return cached


def copy_file(source, destination, preserve=False):
    if destination.exists():
        if preserve or matches(destination, hashlib.sha256(source.read_bytes()).hexdigest()):
            return
        raise ValueError(f"File differs from BattleMC release: {destination}")
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, destination)


def copy_world(source, destination):
    if destination.exists():
        raise ValueError(f"World destination already exists: {destination}")

    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as staging:
        world = Path(staging) / "world"
        world.mkdir()
        excluded = {"playerdata", "players", "stats", "advancements", "session.lock", "level.dat_old"}
        if source.is_dir():
            if not (source / "level.dat").is_file():
                raise ValueError(f"Missing level.dat in {source}")
            shutil.copytree(source, world, dirs_exist_ok=True, ignore=shutil.ignore_patterns(*excluded))
        else:
            with ZipFile(source) as archive:
                roots = sorted(
                    (PurePosixPath(entry.filename).parent for entry in archive.infolist()
                     if PurePosixPath(entry.filename).name == "level.dat" and not entry.is_dir()),
                    key=lambda path: len(path.parts),
                )
                if not roots or (len(roots) > 1 and len(roots[0].parts) == len(roots[1].parts)):
                    raise ValueError("Could not identify a single top-level world in the map ZIP")
                root = roots[0]
                for entry in archive.infolist():
                    path = PurePosixPath(entry.filename)
                    if entry.is_dir() or not path.is_relative_to(root):
                        continue
                    path = path.relative_to(root)
                    if path.parts[0] in excluded:
                        continue
                    if any(part in {"..", "/"} or ":" in part or "\\" in part for part in path.parts):
                        raise ValueError(f"Invalid map archive path: {entry.filename}")
                    target = world.joinpath(*path.parts)
                    target.parent.mkdir(parents=True, exist_ok=True)
                    with archive.open(entry) as content, target.open("xb") as output:
                        shutil.copyfileobj(content, output)
        world.rename(destination)


def install(args):
    instance = args.instance.resolve()
    cache = args.cache.resolve()
    manifest = json.loads((ROOT / "scripts" / "dependencies.json").read_text(encoding="utf-8"))
    world = instance / ("Broville" if args.side == "server" else "saves/Broville")
    if args.bundled_world:
        if args.world_source:
            raise ValueError("Choose either --bundled-world or --world-source")
        asset = "BattleMC-Broville-1.0.2-alpha2.zip"
        args.world_source = next((folder / asset for folder in (ROOT, ROOT.parent, ROOT / "dist", Path.cwd())
                                  if (folder / asset).is_file()), None)
        if not args.world_source:
            raise ValueError(f"Download {asset} from the same release and place it beside the install folder.")
    if args.world_source and world.exists():
        raise ValueError(f"World destination already exists: {world}")
    if args.side == "server" and not args.world_source and not (world / "level.dat").is_file():
        raise ValueError("Supply --world-source with the Broville v11.3 ZIP or existing world directory.")
    if (args.example_map or args.all_maps) and not args.world_source and not (world / "level.dat").is_file():
        raise ValueError("--example-map requires a local Broville world.")

    built_mod = ROOT / "binaries" / MOD
    if not built_mod.is_file():
        built_mod = ROOT / "mods" / "mcmap-terrain" / "build" / "libs" / MOD
    if not built_mod.is_file():
        raise ValueError("Use the GitHub release ZIP or build the BattleMC mod first.")
    existing = [path for path in (instance / "mods").glob("mcmap-terrain-*.jar") if path.name != MOD]
    if existing:
        raise ValueError(f"Move the previous BattleMC mod out of mods/ first: {existing[0]}")

    instance.mkdir(parents=True, exist_ok=True)
    if args.side == "server":
        platform_args = "win_args.txt" if os.name == "nt" else "unix_args.txt"
        forge_args = instance / f"libraries/net/minecraftforge/forge/{FORGE}" / platform_args
        if not forge_args.is_file():
            if args.offline:
                raise ValueError("Offline server setup requires Forge already installed in the instance.")
            installer = dependency(manifest["forge"], cache, False)
            java_home = os.environ.get("JAVA_HOME")
            java = str(Path(java_home) / "bin" / ("java.exe" if os.name == "nt" else "java")) if java_home else "java"
            subprocess.run([java, "-jar", str(installer), "--installServer"], cwd=instance, check=True)
            if not forge_args.is_file():
                raise ValueError(f"Forge installer did not create {forge_args}")

    for entry in manifest["files"]:
        if entry.get("side", args.side) == args.side:
            destination = instance / entry["path"]
            if destination.exists() and not matches(destination, entry["sha256"]):
                raise ValueError(f"File differs from the pinned upstream dependency: {destination}")
            if not destination.exists():
                copy_file(dependency(entry, cache, args.offline), destination)
    copy_file(built_mod, instance / "mods" / MOD)

    for name in ("mcmap-items.json", "mcmap-messages.json", "mcmap-core.json"):
        copy_file(ROOT / "config" / name, instance / "config" / name, preserve=True)
    copy_file(ROOT / "config/gd656killicon/presets/91001.json",
              instance / "config/gd656killicon/presets/91001.json", preserve=True)
    if args.side == "client":
        copy_file(ROOT / "config/advancedcompass-client.toml",
                  instance / "config/advancedcompass-client.toml", preserve=True)
    else:
        for name in ("start.bat", "run.bat", "run.sh", "user_jvm_args.txt", "server.properties",
                     "config/tacz-common.toml", "config/voicechat/voicechat-server.properties"):
            copy_file(SERVER_TEMPLATE / name, instance / name, preserve=True)

    if args.world_source:
        copy_world(args.world_source.resolve(), world)
    if (world / "level.dat").is_file():
        for pack in PACKS:
            copy_file(ROOT / "datapacks" / f"{pack}.zip", world / "datapacks" / f"{pack}.zip")
        maps = ["tide_court"] if args.example_map or args.all_maps or args.world_source else []
        if args.all_maps or (args.world_source and not args.example_map):
            maps.extend(["sand_post", "neon_dock", "skyfrost", "winter_fair"])
        for name in maps:
            example = ROOT / "examples" / name
            for path in example.rglob("*"):
                if path.is_file() and path.suffix in (".json", ".nbt"):
                    copy_file(path, world / "battlemc/maps" / name / path.relative_to(example))
    if args.world_source and not (world / "data/mcmap_terrain.dat").exists():
        marker = world / "battlemc/setup-broville"
        marker.parent.mkdir(parents=True, exist_ok=True)
        marker.write_text("BattleMC-1.0.2-alpha2", encoding="ascii")
    if args.side == "client":
        copy_file(ROOT / "scripts/room_tunnel.py", instance / "room_tunnel.py", preserve=True)
    print(f"BattleMC {args.side} files installed in {instance}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--side", choices=("client", "server"), required=True)
    parser.add_argument("--instance", type=Path, required=True)
    parser.add_argument("--world-source", type=Path, help="Broville v11.3 ZIP or directory. Builds a lobby on the copy at 1214 68 804 through 1219 72 812.")
    parser.add_argument("--cache", type=Path, default=ROOT / ".download-cache")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--bundled-world", action="store_true",
                        help="Use the matching BattleMC-Broville release ZIP beside the extracted kit.")
    parser.add_argument("--example-map", action="store_true",
                        help="Install Tide Court. Loading this map replaces blocks at 1408 64 800 through 1567 79 959.")
    parser.add_argument("--all-maps", "--beta-maps", action="store_true",
                        help="Include all five maps. Check their coordinates in README.md before loading.")
    args = parser.parse_args()
    try:
        install(args)
    except (OSError, ValueError, BadZipFile, subprocess.CalledProcessError) as error:
        parser.exit(1, f"BattleMC setup: {error}\n")


if __name__ == "__main__":
    main()
