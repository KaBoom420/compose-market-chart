#!/usr/bin/env python3
"""Check a local Gradle staging repository. Uses the Python 3 standard library only."""
import hashlib
import io
import json
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
GROUP = "io.github.kaboom420"
ROOT_NAME = "compose-market-chart"
COMPONENTS = {'': 'MarketChart', '-binance': 'BinanceChart'}
REPO = ROOT / "build" / "staging" / Path(*GROUP.split("."))
FORMATS = {
    "": "jar", "-android": "aar", "-jvm": "jar", "-wasm-js": "klib",
    "-iosarm64": "klib", "-iossimulatorarm64": "klib",
}


def require(condition, label):
    if not condition:
        raise ValueError(label)


def inspect(data, label):
    """Descend into KLIBs, JARs and the classes.jar inside an Android AAR."""
    if data.startswith(b"PK\x03\x04"):
        with ZipFile(io.BytesIO(data)) as archive:
            require(archive.namelist(), f"Empty archive in {label}")
            for name in archive.namelist():
                require(".." not in Path(name).parts and not name.startswith("/"), f"Invalid entry in {label}")
                inspect(archive.read(name), f"{label}!{name}")
    else:
        for marker in (str(ROOT).encode(), str(Path.home()).encode(), b"-----BEGIN OPENSSH PRIVATE" + b" KEY-----"):
            require(marker not in data, f"Local path or test fixture in {label}")


def verify(component, suffix, extension, version, source):
    module = component + suffix
    folder = REPO / module / version
    prefix = f"{module}-{version}"
    required = [f".{extension}", ".module", ".pom", "-sources.jar", "-javadoc.jar"]
    for end in required:
        require((folder / (prefix + end)).is_file(), f"Missing {prefix}{end}")
    pom = ElementTree.parse(folder / (prefix + ".pom"))
    for name, value in (("groupId", GROUP), ("artifactId", module), ("version", version)):
        require(pom.findtext("{*}" + name) == value, f"Incorrect {name} in {module}")
    for path in ("name", "description", "url", "licenses/license/name", "developers/developer/id", "scm/url"):
        require(pom.findtext("{*}" + path.replace("/", "/{*}")), f"Missing {path} in {module}")
    meta = json.loads((folder / (prefix + ".module")).read_bytes())
    require(meta["component"]["version"] == version, f"Incorrect metadata version in {module}")
    targets = set()
    for variant in meta["variants"]:
        if "available-at" in variant:
            target = variant["available-at"]
            require((folder / target["url"]).is_file(), f"Broken variant link from {module}")
            targets.add(target["module"])
        for entry in variant.get("files", []):
            data = (folder / entry["url"]).read_bytes()
            require(len(data) == entry["size"], entry["url"])
            require(hashlib.sha256(data).hexdigest() == entry["sha256"], entry["url"])
    if not suffix:
        require(targets == {component + s for s in FORMATS if s}, "Incomplete root target metadata")
    with ZipFile(folder / (prefix + "-sources.jar")) as sources:
        for name in (source,):
            require(any(f.endswith(f"/{name}.kt") for f in sources.namelist()), f"Missing {name} for {module}")
    with ZipFile(folder / (prefix + "-javadoc.jar")) as docs:
        require("index.html" in docs.namelist(), f"Missing documentation for {module}")
        for notice in ("LICENSE", "NOTICE", "TRADEMARKS.md", "THIRD-PARTY-NOTICES.txt"):
            require(docs.read(notice) == (ROOT / notice).read_bytes(), f"Missing or stale {notice} in {module}")
    count = 0
    for path in folder.iterdir():
        if path.suffix not in {".jar", ".aar", ".klib", ".pom", ".module"}:
            continue
        data = path.read_bytes()
        for algorithm in ("sha256", "sha512"):
            expected = path.with_name(path.name + "." + algorithm).read_text().strip()
            require(hashlib.new(algorithm, data).hexdigest() == expected, f"Bad {algorithm} for {path.name}")
        inspect(data, path.name)
        count += 1
    return count


def main():
    for variant, source in COMPONENTS.items():
        name = ROOT_NAME + variant
        metadata = REPO / name / "maven-metadata.xml"
        require(metadata.exists(), "Build the complete staging repository first (see docs/testing.md)")
        version = ElementTree.parse(metadata).findtext("versioning/release")
        require(version, "Missing release version")
        count = sum(verify(name, suffix, ext, version, source) for suffix, ext in FORMATS.items())
        print(f"Verified {GROUP}:{name}:{version} across {len(FORMATS)} publications and {count} files.")


if __name__ == "__main__":
    main()
