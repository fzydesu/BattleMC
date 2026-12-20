"""Package a clean BattleMC world for release from the maintained Broville copy (requires nbtlib)."""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZIP_DEFLATED
import nbtlib as nbt

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "server/Broville-Forge-1.20.1/Broville"
VERSION = "1.0.2-alpha2"


def main():
    output = ROOT / f"dist/BattleMC-Broville-{VERSION}.zip"
    output.parent.mkdir(exist_ok=True)
    if len(list((SOURCE / "region").glob("*.mca"))) != 119:
        raise ValueError("Incomplete Broville world")
    with TemporaryDirectory() as temp, ZipFile(output, "w", ZIP_DEFLATED, compresslevel=3) as archive:
        world = nbt.load(SOURCE / "level.dat")
        data = world["Data"]
        for key in ("Player", "LastPlayed", "WanderingTraderId"):
            data.pop(key, None)
        data["LevelName"] = nbt.String("BattleMC " + VERSION)
        data["GameType"] = nbt.Int(2)
        data["CustomBossEvents"] = nbt.Compound()
        data["ScheduledEvents"] = nbt.List[nbt.Compound]()
        data["DataPacks"]["Enabled"] = nbt.List[nbt.String](["vanilla", "file/mcmap-lobby.zip",
            "file/mcmap-b-loot.zip", "file/mcmap-weapon-pool.zip"])
        data["SpawnX"], data["SpawnY"], data["SpawnZ"] = map(nbt.Int, (1215, 69, 808))
        data["GameRules"]["spawnRadius"] = nbt.String("0")
        level = Path(temp) / "level.dat"
        world.save(level)
        archive.write(level, "Broville/level.dat")
        for root in (SOURCE, SOURCE / "DIM1", SOURCE / "DIM-1"):
            for folder in ("region", "entities", "poi"):
                for part in sorted((root / folder).glob("*")):
                    if part.suffix in (".mca", ".mcc") and part.is_file():
                        archive.write(part, "Broville/" + part.relative_to(SOURCE).as_posix())
            for part in sorted((root / "data").glob("*.dat")):
                if part.name.startswith(("map_", "villages", "raids", "Stronghold", "idcounts", "random_sequences")):
                    archive.write(part, "Broville/" + part.relative_to(SOURCE).as_posix())
        for name in ("icon.png", "Changelog v11.3.txt"):
            archive.write(SOURCE / name, "Broville/" + name)
        for pack in ("mcmap-lobby", "mcmap-b-loot", "mcmap-weapon-pool"):
            archive.write(ROOT / f"datapacks/{pack}.zip", f"Broville/datapacks/{pack}.zip")
        for name in ("neon_dock", "sand_post", "tide_court", "skyfrost", "winter_fair"):
            folder = ROOT / "examples" / name
            for part in [folder / "map.json", *sorted((folder / "structures").glob("*.nbt"))]:
                archive.write(part, "Broville/battlemc/maps/" + part.relative_to(ROOT / "examples").as_posix())
        archive.writestr("Broville/battlemc/setup-broville", "BattleMC-" + VERSION)
    print(output, output.stat().st_size)


if __name__ == "__main__":
    main()
