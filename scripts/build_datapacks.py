"""Build installable ZIPs from the BattleMC datapacks."""

from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


ROOT = Path(__file__).resolve().parents[1] / "datapacks"

for pack in ("mcmap-lobby", "mcmap-b-loot", "mcmap-weapon-pool"):
    source = ROOT / pack
    files = [source / "pack.mcmeta", *sorted(path for path in (source / "data").rglob("*") if path.is_file())]
    with ZipFile(ROOT / f"{pack}.zip", "w") as archive:
        for path in files:
            info = ZipInfo(path.relative_to(source).as_posix())
            archive.writestr(info, path.read_bytes(), compress_type=ZIP_DEFLATED)
