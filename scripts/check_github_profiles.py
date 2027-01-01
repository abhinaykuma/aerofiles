"""Verify the GitHub release's own ART rules, not just dependency profiles."""
from pathlib import Path
import argparse
import re
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "app"
APK = APP / "build/outputs/apk/full/release/app-full-release.apk"
SOURCE = APP / "src/fullRelease/generated/baselineProfiles"
MERGED = APP / "build/intermediates"
PACKAGE = "Lcom/expressive/files/"


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def check_sources(source):
    rules = {}
    for kind in ("baseline", "startup"):
        name = kind + "-prof.txt"
        path = source / name
        require(path.is_file(), f"Missing {path}")
        lines = path.read_text(encoding="utf8").splitlines()
        require(lines and len(lines) == len(set(lines)), f"Empty or duplicate rules in {name}")
        for line in lines:
            require(re.match(r"^[HSP]*Lcom/expressive/files/[^;]+;(?:->.+)?$", line)
                    and not any(s in line for s in ("/perf/", "/macrobenchmark/", "*", "?")),
                    f"Unexpected profile rule {line}")
        rules[kind] = set(lines)
    launch, all_rules = rules["startup"], rules["baseline"]
    require(launch < all_rules, "Startup must be a proper subset of the Baseline Profile")
    require(all("->" not in line or "S" in line.partition("L")[0] for line in launch),
            "Only startup methods belong in the Startup Profile")
    for pattern in ("MainActivity;->onCreate(", "HomeScreenKt;->HomeScreen("):
        require(any(pattern in line for line in launch), f"Missing startup path {pattern}")
    for pattern in ("BrowseScreenKt;->BrowseScreen(", "ToolsScreenKt;->ToolsScreen(",
                    "SettingsScreenKt;->SettingsScreen(", "DualBrowserKt;->DualBrowser(",
                    "PdfViewerAndAnnotatorKt;->PdfViewerAndAnnotator("):
        require(any(pattern in line for line in all_rules - launch), f"Missing interaction {pattern}")
    print(f"GitHub rules: {len(launch)} startup, {len(all_rules)} baseline")
    return rules


def import_capture(folder):
    """Combine observed method flags and validate both files before replacing the old profiles."""
    # Match pre-R8 class files. A release APK now contains renamed and merged classes.
    classes = MERGED / "built_in_kotlinc/fullRelease/compileFullReleaseKotlin/classes"
    require(classes.is_dir(), "Compile the GitHub release before importing profiles")
    release = {path.relative_to(classes).as_posix()[:-6] for path in classes.rglob("*.class")}
    entries = {}
    startup = set()
    for prefix, kind in (("AeroLaunch", "startup"), ("AeroBrowse", "baseline"),
                         ("AeroDetails", "baseline")):
        capture = folder / f"{prefix}-{kind}-prof.txt"
        require(capture.is_file(), f"Missing capture {capture}")
        lines = capture.read_text(encoding="utf8").splitlines()
        require(lines, f"No rules from {capture}")
        for line in lines:
            flags, descriptor = line.partition("L")[::2]
            require(set(flags) <= set("HSP") and descriptor.startswith(PACKAGE[1:]),
                    f"Unexpected rule {line}")
            # D8 numbers synthetic lambdas differently across variants. Benchmark-only
            # tracing can also generate coroutine classes absent from the release.
            if "$$ExternalSynthetic" in descriptor or descriptor.partition(";")[0] not in release:
                continue
            entries.setdefault(descriptor, set()).update(flags)
            # The launch capture also contains P-only work, e.g. precomposing Tools.
            # Only methods observed during startup and their declaring classes go in the startup file.
            if kind == "startup" and "S" in flags:
                startup.add(descriptor)
    owners = {item.partition("->")[0] for item in startup}
    startup.update(owners.intersection(entries))
    import tempfile
    with tempfile.TemporaryDirectory() as tmp:
        pending = Path(tmp)
        for kind, items in (("baseline", entries), ("startup", startup)):
            rules = []
            for item in sorted(items):
                flags = "".join(flag for flag in "HSP" if flag in entries[item])
                rules.append(flags + "L" + item)
            (pending / (kind + "-prof.txt")).write_bytes(("\n".join(rules) + "\n").encode())
        check_sources(pending)
        SOURCE.mkdir(exist_ok=True, parents=True)
        for file in pending.iterdir():
            (SOURCE / file.name).write_bytes(file.read_bytes())


def release_symbols(dex, owners):
    """Read class definitions and method descriptors from selected owners in the release DEX."""
    def uint(offset):
        return struct.unpack_from("<I", dex, offset)[0]

    def ushort(offset):
        return struct.unpack_from("<H", dex, offset)[0]

    strings, types, protos, methods, definitions = (uint(i) for i in (60, 68, 76, 92, 100))

    def string(index):
        offset = uint(strings + index * 4)
        while dex[offset] & 128:
            offset += 1
        return dex[offset + 1:dex.index(0, offset + 1)].decode("utf8", errors="replace")

    def typename(index):
        return string(uint(types + index * 4))

    def leb128(offset):
        value = 0
        shift = 0
        while True:
            byte = dex[offset]
            offset += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value, offset
            shift += 7

    for index in range(uint(96)):
        definition = definitions + index * 32
        owner = typename(uint(definition))
        if not owner.startswith(PACKAGE) and owner not in owners:
            continue
        yield owner
        offset = uint(definition + 24)
        if not offset:
            continue
        static, offset = leb128(offset)
        instance, offset = leb128(offset)
        direct, offset = leb128(offset)
        virtual, offset = leb128(offset)
        for _ in range(2 * (static + instance)):
            _, offset = leb128(offset)
        for count in (direct, virtual):
            method_id = 0
            for _ in range(count):
                delta, offset = leb128(offset)
                method_id += delta
                _, offset = leb128(offset)  # Access flags
                _, offset = leb128(offset)  # Code offset
                method = methods + method_id * 8
                proto = protos + ushort(method + 2) * 12
                params = uint(proto + 8)
                args = "".join(typename(ushort(params + 4 + 2 * i))
                               for i in range(uint(params))) if params else ""
                yield owner + "->" + string(uint(method + 4)) + "(" + args + ")" + typename(uint(proto + 4))


def release_dex(owners=frozenset()):
    require(APK.is_file(), "Build :app:assembleFullRelease first")
    with zipfile.ZipFile(APK) as bundle:
        return {name: set(release_symbols(bundle.read(name), owners)) for name in bundle.namelist()
                if re.fullmatch(r"classes\d*\.dex", name)}


def optimized_rules(rules):
    """Match original app owners to their final names, after inlining and class merging."""
    mapping = APP / "build/outputs/mapping/fullRelease/mapping.txt"
    profile = MERGED / "r8_art_profile/fullRelease/minifyFullReleaseWithR8/baseline-prof.txt"
    require(mapping.is_file() and profile.is_file(), "Build :app:assembleFullRelease with R8 first")
    # A merged file facade has no standalone mapping line. Its methods appear
    # qualified by their original class inside the receiving class's mapping.
    names = {}
    moved = {}
    current = None
    qualified = re.compile(r" (com\.expressive\.files\.[\w.$-]+)\.[\w$<>-]+\(")
    with mapping.open(encoding="utf8") as lines:
        for line in lines:
            if line[0] not in " #" and line.endswith(":\n"):
                original, final = line.strip()[:-1].split(" -> ")
                current = "L" + final.replace(".", "/") + ";" if original != "ComposeStackTrace" else None
                if original.startswith("com.expressive.files.") and current:
                    names["L" + original.replace(".", "/") + ";"] = {current}
            elif current and " com.expressive.files." in line:
                match = qualified.search(line)
                if match:
                    moved.setdefault("L" + match[1].replace(".", "/") + ";", set()).add(current)
    for original, destinations in moved.items():
        names.setdefault(original, destinations)

    def owner(line):
        return line.lstrip("HSP").partition("->")[0]

    def mapped(items):
        return {dest for rule in items for dest in names.get(owner(rule), ())}

    owners = mapped(rules["baseline"])
    startup = mapped(rules["startup"])
    with profile.open(encoding="utf8") as lines:
        final = {line.strip().lstrip("HSP") for line in lines if owner(line.strip()) in owners}
    retained = {owner(rule) for rule in final}
    for path in ("MainActivity", "ui/screens/HomeScreenKt", "ui/screens/ToolsScreenKt"):
        require(names.get(PACKAGE + path + ";", set()) & retained, f"Lost optimized profile path {path}")
    require(any("->" in rule for rule in final), "No optimized application methods")
    return final, startup & retained, names


def dex_layout(rules):
    expected, targets, names = optimized_rules(rules)
    dex = release_dex({s.partition("->")[0] for s in expected})
    missing = expected - set.union(*dex.values())
    require(not missing, f"{len(missing)} rules absent from release DEX: {sorted(missing)[:2]}")
    # A class merged or inlined into several callers can have both startup and
    # non-startup destinations. Check launch entry points and report the distribution.
    primary = dex["classes.dex"]
    for path in ("MainActivity", "ui/screens/HomeScreenKt"):
        destinations = names[PACKAGE + path + ";"] & targets & primary
        require(destinations, f"Launch path outside the primary DEX: {path}")
        require(any(s.partition("->")[0] in destinations and "->" in s for s in expected),
                f"Missing profiled launch methods for {path}")
    print(f"R8: {len(expected)} verified app descriptors, {len(targets & primary)}/{len(targets)} "
          "mapped startup destinations in classes.dex including MainActivity and Overview")
    return expected


def check_build(rules):
    for kind, directory in (("baseline", "merged_art_profile"), ("startup", "merged_startup_profile")):
        files = list((MERGED / directory / "fullRelease").rglob(kind + "-prof.txt"))
        require(len(files) == 1, f"Expected one merged {kind} profile, got {files}")
        merged = set(files[0].read_text(encoding="utf8").splitlines())
        require(rules[kind] <= merged, f"Missing merged {kind} rules")
        for variant in ("fullBenchmark", "fossRelease", "playRelease"):
            for file in (MERGED / directory / variant).rglob(kind + "-prof.txt"):
                require(PACKAGE not in file.read_text(encoding="utf8"),
                        f"GitHub rules leaked into {variant}")
    with zipfile.ZipFile(APK) as bundle:
        for filename, magic in (("baseline.prof", b"pro\0"), ("baseline.profm", b"prm\0")):
            data = bundle.read("assets/dexopt/" + filename)
            require(data.startswith(magic) and len(data) > 16, f"Bad {filename}")
            require(len(data) < 1_500_000, f"Oversized {filename}")
            print(filename, len(data), "bytes")
    return dex_layout(rules)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--built", action="store_true")
    parser.add_argument("--import-from", type=Path)
    parser.add_argument("--installed", type=Path, help="Text dump from pm dump-profiles")
    args = parser.parse_args()
    if args.import_from:
        import_capture(args.import_from)
    result = check_sources(SOURCE)
    expected = check_build(result) if args.built else None
    if args.installed:
        # ART may promote methods to hot on a device. Compare descriptors, not flags.
        if expected is None:
            expected, _, _ = optimized_rules(result)
        with args.installed.open(encoding="utf8", errors="replace") as stream:
            observed = {s.strip().lstrip("HSP") for s in stream}
        missing = expected - observed
        require(not missing, f"Installed profile lacks {len(missing)} release descriptors")
        print(f"Installed profile includes all {len(expected)} release descriptors")
