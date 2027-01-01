"""Check the local GitHub release and its matching R8 outputs after assembly."""
from check_github_profiles import APP, MERGED, APK, PACKAGE, require, release_dex
import hashlib
import json
import re
import zipfile

mapping = APP / "build/outputs/mapping/fullRelease"
for file in ("mapping.txt", "usage.txt", "resources.txt"):
    path = mapping / file
    require(path.is_file() and path.stat().st_size, f"Missing GitHub R8 report {file}")
with (mapping / "mapping.txt").open(encoding="utf8") as report:
    require(report.readline().strip() == "# compiler: R8", "Expected R8 mapping")
    map_id = next((line.split(": ", 1)[1].strip() for line in report if line.startswith("# pg_map_id: ")), "")
    require(map_id, "R8 mapping has no identifier")
report = MERGED / "r8_metadata/fullRelease/minifyFullReleaseWithR8/r8-metadata.dat"
require(report.is_file(), "Missing fullRelease R8 metadata")
metadata = json.loads(report.read_text(encoding="utf8"))
for key in ("isOptimizationsEnabled", "isShrinkingEnabled", "isObfuscationEnabled"):
    require(metadata["options"][key], f"R8 option disabled: {key}")
require(metadata["resourceOptimization"]["isOptimizedShrinkingEnabled"], "Resource shrinking disabled")
with zipfile.ZipFile(APK) as apk:
    hashes = {hashlib.sha256(apk.read(name)).hexdigest() for name in apk.namelist()
              if re.fullmatch(r"classes\d*\.dex", name)}
    require(hashes == {d["checksum"] for d in metadata["dexFiles"]}, "Stale or unrelated R8 outputs")
    startup = {d["checksum"] for d in metadata["dexFiles"] if d["startup"]}
    require(hashlib.sha256(apk.read("classes.dex")).hexdigest() in startup, "Missing R8 startup DEX")
    require(f'"pg-map-id":"{map_id}"'.encode() in apk.read("classes.dex"), "Wrong R8 mapping for APK")
    for asset in ("baseline.prof", "baseline.profm"):
        require(apk.getinfo("assets/dexopt/" + asset).file_size > 16, f"Missing {asset}")
dex = release_dex()
symbols = set.union(*dex.values())
require(PACKAGE + "MainActivity;" in dex["classes.dex"], "MainActivity missing from primary DEX")
for component in ("AeroFilesApplication", "MainActivity", "service/PlaybackService",
                  "service/FileTransferService", "service/TransferQueueService",
                  "data/SafeShareContentProvider"):
    require(PACKAGE + component + ";" in symbols, f"Missing Android component {component}")
for worker in ("data/UpdateCheckWorker", "service/DownloadJanitorWorker"):
    constructor = PACKAGE + worker + ";-><init>(Landroid/content/Context;Landroidx/work/WorkerParameters;)V"
    require(constructor in symbols, f"Lost scheduled worker {worker}")
print("GitHub R8 outputs, primary activity, services, provider and both worker constructors verified")
