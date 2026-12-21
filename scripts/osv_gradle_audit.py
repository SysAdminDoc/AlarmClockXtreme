#!/usr/bin/env python3
"""Query OSV for resolved Gradle Maven dependencies.

The generic OSV source scanner did not reliably inspect this Gradle Kotlin DSL
Android project during the 2026-05-17 audit. This script resolves a real Gradle
classpath, extracts Maven coordinates from Gradle's dependency report, and
queries OSV's batch API against the resolved versions.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable


COORDINATE_RE = re.compile(
    r"(?P<group>[A-Za-z0-9_.-]+):"
    r"(?P<artifact>[A-Za-z0-9_.-]+):"
    r"(?P<declared>[A-Za-z0-9_.+v-]+)"
    r"(?:\s*->\s*(?P<resolved>[A-Za-z0-9_.+v-]+))?"
)


@dataclass(frozen=True, order=True)
class Dependency:
    group: str
    artifact: str
    version: str

    @property
    def name(self) -> str:
        return f"{self.group}:{self.artifact}"


@dataclass(frozen=True, order=True)
class GradleTarget:
    project: str
    configuration: str

    @property
    def dependency_task(self) -> str:
        return f"{self.project}:dependencies"

    @property
    def label(self) -> str:
        return f"{self.project}:{self.configuration}"


DEFAULT_TARGETS: tuple[GradleTarget, ...] = (
    GradleTarget(":app", "playReleaseRuntimeClasspath"),
    GradleTarget(":app", "fdroidReleaseRuntimeClasspath"),
    GradleTarget(":wear", "releaseRuntimeClasspath"),
)


@dataclass(frozen=True)
class ResolvedAdvisory:
    dependency: Dependency
    vulnerability_id: str
    reason: str


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--configuration",
        help=(
            "Gradle configuration to resolve before querying OSV. Defaults to "
            "playReleaseRuntimeClasspath when --project is supplied without a "
            "configuration. When omitted with no --project, all release runtime "
            "graphs are audited."
        ),
    )
    parser.add_argument(
        "--project",
        help=(
            "Gradle project path that owns --configuration. Defaults to :app "
            "when --configuration is supplied without a project."
        ),
    )
    parser.add_argument(
        "--target",
        action="append",
        help=(
            "Gradle target in PROJECT:CONFIGURATION form, for example "
            ":wear:releaseRuntimeClasspath. Repeat to audit multiple targets. "
            "When no target/project/configuration is supplied, the release gate "
            "audits Play, F-Droid, and Wear release runtime classpaths."
        ),
    )
    parser.add_argument(
        "--no-fail",
        action="store_true",
        help="Print vulnerabilities but exit 0.",
    )
    parser.add_argument(
        "--github-advisories",
        action="store_true",
        help=(
            "Also query GitHub repository security advisories for high-risk "
            "constrained Maven libraries that may lag OSV indexing."
        ),
    )
    parser.add_argument(
        "--from-lockfiles",
        action="store_true",
        help=(
            "Read resolved coordinates directly from app/gradle.lockfile and "
            "wear/gradle.lockfile instead of invoking Gradle."
        ),
    )
    return parser.parse_args()


def parse_target_spec(spec: str) -> GradleTarget:
    project, separator, configuration = spec.rpartition(":")
    if not separator or not project or not configuration:
        raise ValueError(
            f"Invalid target '{spec}'. Use PROJECT:CONFIGURATION, e.g. "
            ":app:playReleaseRuntimeClasspath."
        )
    if not project.startswith(":"):
        project = f":{project}"
    return GradleTarget(project, configuration)


def targets_from_args(args: argparse.Namespace) -> tuple[GradleTarget, ...]:
    if args.target:
        if args.project or args.configuration:
            raise ValueError("Use either --target or --project/--configuration, not both.")
        return tuple(parse_target_spec(target) for target in args.target)

    if args.project or args.configuration:
        return (
            GradleTarget(
                project=args.project or ":app",
                configuration=args.configuration or "playReleaseRuntimeClasspath",
            ),
        )

    return DEFAULT_TARGETS


def gradle_command() -> list[str]:
    if os.name == "nt":
        return ["gradlew.bat"]
    return ["./gradlew"]


def resolved_dependencies(project: str, configuration: str) -> set[Dependency]:
    command = gradle_command() + [
        GradleTarget(project, configuration).dependency_task,
        "--configuration",
        configuration,
        "--console=plain",
    ]
    result = subprocess.run(
        command,
        check=True,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )

    dependencies: set[Dependency] = set()
    for match in COORDINATE_RE.finditer(result.stdout):
        group = match.group("group")
        artifact = match.group("artifact")
        version = match.group("resolved") or match.group("declared")
        version = version.rstrip(".,)")
        if version and not version.startswith("project"):
            dependencies.add(Dependency(group, artifact, version))
    return dependencies


def lockfile_dependencies(repo_root: Path, project: str, configuration: str) -> set[Dependency]:
    lockfile = repo_root / project.lstrip(":") / "gradle.lockfile"
    if not lockfile.is_file():
        raise FileNotFoundError(f"Missing lockfile: {lockfile}")
    dependencies: set[Dependency] = set()
    for raw_line in lockfile.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or line.startswith("empty="):
            continue
        coord, sep, configs = line.partition("=")
        if not sep:
            continue
        config_set = {c.strip() for c in configs.split(",") if c.strip()}
        if configuration not in config_set:
            continue
        parts = coord.split(":")
        if len(parts) == 3:
            dependencies.add(Dependency(parts[0], parts[1], parts[2]))
    return dependencies


def chunks(items: list[Dependency], size: int) -> Iterable[list[Dependency]]:
    for index in range(0, len(items), size):
        yield items[index : index + size]


def numeric_version_parts(version: str) -> tuple[int, ...]:
    parts = [part for part in re.split(r"[^0-9]+", version) if part]
    return tuple(int(part) for part in parts)


def version_at_least(version: str, minimum: str) -> bool:
    current = numeric_version_parts(version)
    floor = numeric_version_parts(minimum)
    width = max(len(current), len(floor))
    current += (0,) * (width - len(current))
    floor += (0,) * (width - len(floor))
    return current >= floor


def is_jackson_54515_patched(version: str) -> bool:
    parts = numeric_version_parts(version)
    if len(parts) < 2 or parts[0] != 2:
        return False

    minor = parts[1]
    if minor <= 18:
        return version_at_least(version, "2.18.9")
    if 19 <= minor <= 21:
        return version_at_least(version, "2.21.5")
    if minor == 22:
        return version_at_least(version, "2.22.1")
    return False


def resolved_advisory_override(
    dependency: Dependency,
    vulnerability: dict,
) -> ResolvedAdvisory | None:
    vulnerability_id = str(vulnerability.get("id") or "")
    if (
        dependency.name == "com.fasterxml.jackson.core:jackson-databind"
        and vulnerability_id == "GHSA-5jmj-h7xm-6q6v"
        and is_jackson_54515_patched(dependency.version)
    ):
        return ResolvedAdvisory(
            dependency=dependency,
            vulnerability_id=vulnerability_id,
            reason=(
                "upstream advisory marks this Jackson release line fixed; "
                "OSV range metadata has not emitted fixed events"
            ),
        )
    return None


def query_osv(
    dependencies: list[Dependency],
) -> tuple[dict[Dependency, list[dict]], list[ResolvedAdvisory]]:
    findings: dict[Dependency, list[dict]] = {}
    resolved_overrides: list[ResolvedAdvisory] = []
    for batch in chunks(dependencies, 100):
        payload = {
            "queries": [
                {
                    "version": dependency.version,
                    "package": {
                        "ecosystem": "Maven",
                        "name": dependency.name,
                    },
                }
                for dependency in batch
            ]
        }
        request = urllib.request.Request(
            "https://api.osv.dev/v1/querybatch",
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                data = json.loads(response.read().decode("utf-8"))
        except urllib.error.URLError as exc:
            raise RuntimeError(f"OSV query failed: {exc}") from exc

        for dependency, result in zip(batch, data.get("results", [])):
            vulnerabilities = result.get("vulns") or []
            unresolved: list[dict] = []
            for vulnerability in vulnerabilities:
                override = resolved_advisory_override(dependency, vulnerability)
                if override is not None:
                    resolved_overrides.append(override)
                else:
                    unresolved.append(vulnerability)
            if unresolved:
                findings[dependency] = unresolved
    return findings, resolved_overrides


def affected_target_labels(
    dependency: Dependency,
    target_dependencies: dict[GradleTarget, set[Dependency]],
) -> list[str]:
    return [
        target.label
        for target, dependencies in sorted(target_dependencies.items())
        if dependency in dependencies
    ]


def vulnerability_ids(vulnerabilities: list[dict]) -> str:
    return ", ".join(
        str(vulnerability.get("id") or "<unknown>") for vulnerability in vulnerabilities
    )


GITHUB_TRACKED_REPOS: dict[str, str] = {
    "org.mozilla:rhino": "mozilla/rhino",
    "com.fasterxml.jackson.core:jackson-databind": "FasterXML/jackson-databind",
    "com.google.guava:guava": "google/guava",
    "org.jsoup:jsoup": "jhy/jsoup",
    "org.apache.commons:commons-compress": "apache/commons-compress",
}


def version_in_ghsa_range(version: str, range_expr: str) -> bool:
    """Evaluate simple GitHub advisory version ranges like '>= 2.10.0, <= 2.18.11'."""
    clauses = [c.strip() for c in range_expr.split(",") if c.strip()]
    if not clauses:
        return False
    cur = numeric_version_parts(version)
    for clause in clauses:
        match = re.match(r"^(<=|>=|<|>|=)\s*([0-9][A-Za-z0-9._-]*)$", clause)
        if not match:
            return False
        op, bound = match.groups()
        b = numeric_version_parts(bound)
        width = max(len(cur), len(b))
        c_pad = cur + (0,) * (width - len(cur))
        b_pad = b + (0,) * (width - len(b))
        if op == "<=" and not (c_pad <= b_pad):
            return False
        if op == ">=" and not (c_pad >= b_pad):
            return False
        if op == "<" and not (c_pad < b_pad):
            return False
        if op == ">" and not (c_pad > b_pad):
            return False
        if op == "=" and not (c_pad == b_pad):
            return False
    return True


def query_github_repo_advisories(
    dependencies: list[Dependency],
) -> dict[Dependency, list[dict]]:
    findings: dict[Dependency, list[dict]] = {}
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "AlarmClockXtreme-Audit",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"

    for dependency in dependencies:
        repo = GITHUB_TRACKED_REPOS.get(dependency.name)
        if not repo:
            continue
        req = urllib.request.Request(
            f"https://api.github.com/repos/{repo}/security-advisories?per_page=20",
            headers=headers,
        )
        try:
            with urllib.request.urlopen(req, timeout=20) as response:
                advisories = json.loads(response.read().decode("utf-8"))
        except urllib.error.URLError as exc:
            raise RuntimeError(f"GitHub advisory query failed for {repo}: {exc}") from exc

        matched: list[dict] = []
        for advisory in advisories:
            for vuln in advisory.get("vulnerabilities") or []:
                pkg_name = (vuln.get("package") or {}).get("name") or ""
                if pkg_name not in (dependency.name, dependency.name.replace(":", ".")):
                    continue
                vrange = vuln.get("vulnerable_version_range") or ""
                if version_in_ghsa_range(dependency.version, vrange):
                    matched.append({"id": advisory.get("ghsa_id") or "<unknown>"})
                    break
        if matched:
            findings[dependency] = matched
    return findings


def main() -> int:
    args = parse_args()
    repo_root = Path.cwd()
    if not (repo_root / "settings.gradle.kts").exists():
        print("Run from the repository root.", file=sys.stderr)
        return 2

    try:
        targets = targets_from_args(args)
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return 2

    target_dependencies: dict[GradleTarget, set[Dependency]] = {}
    all_dependencies: set[Dependency] = set()
    for target in targets:
        try:
            if args.from_lockfiles:
                dependencies = lockfile_dependencies(repo_root, target.project, target.configuration)
            else:
                dependencies = resolved_dependencies(target.project, target.configuration)
        except (subprocess.CalledProcessError, FileNotFoundError) as exc:
            print(f"Gradle dependency resolution failed for {target.label}.", file=sys.stderr)
            if isinstance(exc, subprocess.CalledProcessError):
                print(exc.stdout, file=sys.stderr)
            else:
                print(str(exc), file=sys.stderr)
            return 2
        target_dependencies[target] = dependencies
        all_dependencies.update(dependencies)
        print(f"Resolved {len(dependencies)} Maven dependencies from {target.label}.")

    dependencies = sorted(all_dependencies)
    print(
        f"Querying OSV for {len(dependencies)} unique Maven dependencies across "
        f"{len(targets)} runtime graph(s)."
    )

    try:
        findings, resolved_overrides = query_osv(dependencies)
        if args.github_advisories:
            gh_findings = query_github_repo_advisories(dependencies)
            for dep, vulns in gh_findings.items():
                existing = {v.get("id") for v in findings.get(dep, [])}
                merged = list(findings.get(dep, []))
                for v in vulns:
                    if v.get("id") not in existing:
                        merged.append(v)
                if merged:
                    findings[dep] = merged
    except RuntimeError as exc:
        print(str(exc), file=sys.stderr)
        return 2

    for override in resolved_overrides:
        print(
            "OSV resolved advisory override: "
            f"{override.dependency.name}:{override.dependency.version} "
            f"{override.vulnerability_id} ({override.reason})."
        )

    if not findings:
        print("OSV: no vulnerabilities reported for resolved dependencies.")
        return 0

    print("OSV vulnerabilities found:")
    for dependency, vulnerabilities in sorted(findings.items()):
        ids = vulnerability_ids(vulnerabilities)
        affected = ", ".join(affected_target_labels(dependency, target_dependencies))
        print(f"- {dependency.name}:{dependency.version} -> {ids} [{affected}]")

    return 0 if args.no_fail else 1


if __name__ == "__main__":
    raise SystemExit(main())
