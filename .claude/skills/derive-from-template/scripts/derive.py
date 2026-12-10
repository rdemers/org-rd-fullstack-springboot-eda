#!/usr/bin/env python3
"""
Derive a new application from the org-rd-fullstack-springboot-eda template.

Deterministic part only: copy, rename (package, Maven coordinates, names) and clean.
Module removal (Flink, Hazelcast, Kafka, JasperReports...) is done afterwards by the
agent following references/module-inventory.md, because it requires code edits.

Usage (from the template root):

    python3 .agents/skills/derive-from-template/scripts/derive.py \
        --target ../facturation \
        --group-id com.lotoquebec \
        --artifact-id facturation \
        --package com.lotoquebec.facturation \
        [--display-name "Facturation"] [--dry-run]

Python 3.9+, standard library only. Exit code 0 on success, 1 on invalid input,
2 when residual template names remain (listed in the report).
"""

from __future__ import annotations

import argparse
import os
import re
import shutil
import sys
from pathlib import Path

# --------------------------------------------------------------------------------------
# Template identity (the values being replaced).
# --------------------------------------------------------------------------------------
TPL_PACKAGE      = "org.rd.fullstack.springbooteda"
TPL_GROUP_ID     = "org.rd.fullstack"
TPL_ARTIFACT_ID  = "springboot-eda"
TPL_DISPLAY      = "org.rd.fullstack.springboot-eda"   # UI title, ECS service name, comments
TPL_REPO_NAME    = "org-rd-fullstack-springboot-eda"   # repo / k8s part-of
TPL_IMAGE        = "org-rd-fullstack/springboot-eda"   # docker image repository
TPL_GROUP        = "org-rd-eda-group"                  # Kafka consumer group in application.yml
TPL_GITHUB_URL   = "https://github.com/rdemers/org-rd-fullstack-springboot-eda"

# Directories and files never copied into a derived project.
EXCLUDED_DIRS = {
    ".git", "target", "log", "node_modules", ".nuxt", ".output", ".vscode", ".idea",
}
EXCLUDED_REL_PATHS = {
    "src/frontend/dist",                    # stale symlink-like file from the author's machine
    "src/main/resources/static/app",        # generated Nuxt output
    "src/test/resources/static/app",        # generated Nuxt output
    ".agents/evals",                         # evaluation prompts are specific to the template
    ".agents/CHANGELOG.md",                  # template history is not project history
}

# A derived app is not a template: the derive skill is removed after copy, but its module
# inventory is kept (moved) because the agent needs it to remove modules in the new project.
DERIVE_SKILL_DIR   = ".agents/skills/derive-from-template"
INVENTORY_SRC_REL  = f"{DERIVE_SKILL_DIR}/references/module-inventory.md"
INVENTORY_DST_REL  = ".agents/references/module-inventory.md"

# Files whose content is rewritten. Others (binaries, PDFs, images) are copied as-is.
TEXT_SUFFIXES = {
    ".java", ".xml", ".yml", ".yaml", ".json", ".properties", ".sql", ".ts", ".vue",
    ".md", ".txt", ".scss", ".css", ".js", ".mjs", ".cmd", ".sh", ".jrxml", ".gitignore",
    ".npmrc", ".env", ".html",
}
TEXT_NAMES = {"Dockerfile", "Dockerfile.eda-middleware", "mvnw", ".gitignore", ".npmrc"}

# Content of doc/ describes the template itself: it is copied but not rewritten.
NO_REWRITE_PREFIXES = ("doc/", "LICENSE", "drivers/")

# Intentionally kept (reported, not flagged): JWT claim name embedded in the test token.
ALLOWED_RESIDUALS = (
    "rd.roles",
    f"`{TPL_REPO_NAME}` template",      # provenance lines written by this script
    f"template package `{TPL_PACKAGE}`",
)

PACKAGE_RE  = re.compile(r"^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){1,}$")
GROUP_RE    = PACKAGE_RE
ARTIFACT_RE = re.compile(r"^[a-z][a-z0-9]*(-[a-z0-9]+)*$")
JAVA_KEYWORDS = {
    "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
    "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
    "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
    "interface", "long", "native", "new", "package", "private", "protected", "public",
    "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
    "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false",
    "null", "record", "var", "yield", "sealed", "permits",
}


def fail(msg: str) -> None:
    print(f"ERROR: {msg}", file=sys.stderr)
    sys.exit(1)


def parse_args() -> argparse.Namespace:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--source", default=".", help="Template root (default: current directory).")
    p.add_argument("--target", required=True, help="New project directory (must not exist or be empty).")
    p.add_argument("--group-id", required=True, help="Maven groupId, e.g. com.lotoquebec")
    p.add_argument("--artifact-id", required=True, help="Maven artifactId, kebab-case, e.g. facturation")
    p.add_argument("--package", required=True, help="Root Java package, e.g. com.lotoquebec.facturation")
    p.add_argument("--display-name", help="Human title (default: <groupId>.<artifactId>).")
    p.add_argument("--dry-run", action="store_true", help="Print the plan without writing anything.")
    a = p.parse_args()

    if not GROUP_RE.match(a.group_id):
        fail(f"invalid --group-id '{a.group_id}' (lowercase dotted, at least two segments).")
    if not ARTIFACT_RE.match(a.artifact_id):
        fail(f"invalid --artifact-id '{a.artifact_id}' (lowercase kebab-case).")
    if not PACKAGE_RE.match(a.package):
        fail(f"invalid --package '{a.package}' (lowercase dotted, at least two segments).")
    bad = [s for s in a.package.split(".") if s in JAVA_KEYWORDS]
    if bad:
        fail(f"--package contains Java keywords: {bad}")
    if a.package == TPL_PACKAGE:
        fail("--package must differ from the template package.")
    return a


# --------------------------------------------------------------------------------------
# Copy.
# --------------------------------------------------------------------------------------
def is_excluded(rel: str, name: str, is_dir: bool) -> bool:
    if is_dir and name in EXCLUDED_DIRS:
        return True
    return rel in EXCLUDED_REL_PATHS or any(rel.startswith(p + "/") for p in EXCLUDED_REL_PATHS)


def link_or_copy(link: Path, out: Path) -> None:
    """Recreate a symbolic link; on Windows without symlink rights, copy its target instead."""
    try:
        os.symlink(os.readlink(link), out, target_is_directory=link.is_dir())
    except OSError:
        target = link.resolve()
        print(f"WARNING: cannot create symlink {out}; copying {target} instead (see CLAUDE.md).")
        if target.is_dir():
            shutil.copytree(target, out, ignore=shutil.ignore_patterns("derive-from-template"))
        else:
            shutil.copy2(target, out)


def copy_tree(src: Path, dst: Path) -> list[str]:
    copied: list[str] = []
    for root, dirs, files in os.walk(src, followlinks=False):
        rel_root = os.path.relpath(root, src)
        rel_root = "" if rel_root == "." else rel_root.replace(os.sep, "/")
        keep_dirs = []
        for d in dirs:
            rel = f"{rel_root}/{d}" if rel_root else d
            full = Path(root) / d
            if is_excluded(rel, d, True):
                continue
            if full.is_symlink():                       # e.g. .claude/skills -> ../.agents/skills
                (dst / rel).parent.mkdir(parents=True, exist_ok=True)
                link_or_copy(full, dst / rel)
                copied.append(rel)
                continue
            keep_dirs.append(d)
        dirs[:] = keep_dirs
        for f in files:
            rel = f"{rel_root}/{f}" if rel_root else f
            if is_excluded(rel, f, False):
                continue
            out = dst / rel
            out.parent.mkdir(parents=True, exist_ok=True)
            full = Path(root) / f
            if full.is_symlink():
                link_or_copy(full, out)
            else:
                shutil.copy2(full, out)
            copied.append(rel)
    return copied


# --------------------------------------------------------------------------------------
# Rewrite.
# --------------------------------------------------------------------------------------
def build_replacements(a: argparse.Namespace) -> list[tuple[str, str]]:
    group_dashed = a.group_id.replace(".", "-")
    display = a.display_name or f"{a.group_id}.{a.artifact_id}"
    # Order matters: longest / most specific first.
    return [
        (TPL_GITHUB_URL, f"https://example.invalid/{group_dashed}-{a.artifact_id}"),
        (TPL_PACKAGE, a.package),
        (TPL_PACKAGE.replace(".", "/"), a.package.replace(".", "/")),
        (TPL_DISPLAY, display),
        (TPL_REPO_NAME, f"{group_dashed}-{a.artifact_id}"),
        (TPL_IMAGE, f"{group_dashed}/{a.artifact_id}"),
        ("org-rd-fullstack/", f"{group_dashed}/"),                       # other images (eda-middleware)
        (TPL_PACKAGE.upper().replace(".", "_") + "_",                     # relaxed-binding env vars
         a.package.upper().replace(".", "_").replace("-", "") + "_"),
        (TPL_GROUP, f"{a.artifact_id}-group"),
        (f"<groupId>{TPL_GROUP_ID}</groupId>", f"<groupId>{a.group_id}</groupId>"),
        (TPL_ARTIFACT_ID, a.artifact_id),
    ]


def rewrite_yaml_prefix(text: str, new_package: str) -> str:
    """Rewrite the nested `org: rd: fullstack: springbooteda:` block of application.yml."""
    tpl = TPL_PACKAGE.split(".")
    lines = text.split("\n")
    for i in range(len(lines) - len(tpl)):
        if all(lines[i + k] == ("  " * k) + f"{seg}:" for k, seg in enumerate(tpl)):
            start, body_start = i, i + len(tpl)
            end = body_start
            while end < len(lines) and (lines[end].startswith("  " * len(tpl)) or lines[end].strip() == ""):
                end += 1
            body = lines[body_start:end]
            new = new_package.split(".")
            delta = (len(new) - len(tpl)) * 2
            header = [("  " * k) + f"{seg}:" for k, seg in enumerate(new)]
            if delta >= 0:
                body = [(" " * delta + l) if l.strip() else l for l in body]
            else:
                body = [l[-delta:] if l.strip() else l for l in body]
            return "\n".join(lines[:start] + header + body + lines[end:])
    return text


def is_text(path: Path) -> bool:
    return path.suffix in TEXT_SUFFIXES or path.name in TEXT_NAMES


def rewrite_files(dst: Path, files: list[str], repl: list[tuple[str, str]], package: str) -> int:
    changed = 0
    for rel in files:
        p = dst / rel
        if p.is_symlink() or not p.is_file() or not is_text(p) or rel.startswith(NO_REWRITE_PREFIXES):
            continue
        try:
            text = p.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        new = text
        if p.name == "application.yml":
            new = rewrite_yaml_prefix(new, package)
        for old, val in repl:
            new = new.replace(old, val)
        if new != text:
            p.write_text(new, encoding="utf-8")
            changed += 1
    return changed


def rename_files(dst: Path, artifact_id: str) -> list[str]:
    """Rename files whose name contains the template artifactId (e.g. deploy/eks/springboot-eda.yaml)."""
    renamed = []
    for p in sorted(dst.rglob(f"*{TPL_ARTIFACT_ID}*")):
        if p.is_file() and not p.is_symlink() and not p.relative_to(dst).as_posix().startswith(NO_REWRITE_PREFIXES):
            new = p.with_name(p.name.replace(TPL_ARTIFACT_ID, artifact_id))
            p.rename(new)
            renamed.append(f"{p.relative_to(dst).as_posix()} -> {new.relative_to(dst).as_posix()}")
    return renamed


def move_package_dirs(dst: Path, package: str) -> None:
    for base in ("src/main/java", "src/test/java"):
        old = dst / base / Path(*TPL_PACKAGE.split("."))
        new = dst / base / Path(*package.split("."))
        if not old.exists():
            continue
        new.parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(old), str(new))
        # Remove now-empty parents of the old package (org/rd/fullstack ...).
        parent = old.parent
        while parent != dst / base and parent.exists() and not any(parent.iterdir()):
            parent.rmdir()
            parent = parent.parent


# --------------------------------------------------------------------------------------
# Project-level files.
# --------------------------------------------------------------------------------------
def write_readme(dst: Path, a: argparse.Namespace) -> None:
    old = dst / "README.md"
    if old.exists():
        (dst / "doc").mkdir(exist_ok=True)
        shutil.move(str(old), str(dst / "doc" / "template-README.md"))
    display = a.display_name or f"{a.group_id}.{a.artifact_id}"
    (dst / "README.md").write_text(
        f"# {display}\n\n"
        f"Derived from the `{TPL_REPO_NAME}` template (see `doc/template-README.md`).\n\n"
        "## Build and run\n\n"
        "```text\n"
        "./mvnw test                  # Java tests (frontend not built)\n"
        "./mvnw install -DskipTests   # Java + Nuxt build, packaged JAR\n"
        f"java -jar target/{a.artifact_id}-unspecified.jar\n"
        "```\n\n"
        "Prerequisites: JDK 25, Node.js 24, network access to Maven Central and npm.\n\n"
        "## Before production\n\n"
        "- Override `JWT_SECRET` (demo default in `application.yml`).\n"
        "- Replace embedded Kafka/Hazelcast/HSQLDB with managed services if they are kept.\n"
        "- Review `deploy/` manifests and Dockerfiles.\n",
        encoding="utf-8",
    )


def write_banner(dst: Path, a: argparse.Namespace) -> None:
    for base in ("src/main/resources", "src/test/resources"):
        b = dst / base / "banner.txt"
        if b.exists():
            display = a.display_name or f"{a.group_id}.{a.artifact_id}"
            line = "=" * max(40, len(display) + 4)
            b.write_text(f"{line}\n  {display}\n{line}\n", encoding="utf-8")


def relocate_inventory(dst: Path) -> None:
    inv = dst / INVENTORY_SRC_REL
    if inv.exists():
        (dst / INVENTORY_DST_REL).parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(inv), str(dst / INVENTORY_DST_REL))
    shutil.rmtree(dst / DERIVE_SKILL_DIR, ignore_errors=True)
    agent_docs = [dst / "AGENTS.md", dst / ".agents/project-context.md", *(dst / ".agents/skills").glob("*/SKILL.md")]
    for p in agent_docs:
        if p.exists():
            t = p.read_text(encoding="utf-8").replace(INVENTORY_SRC_REL, INVENTORY_DST_REL)
            # The template README moves to doc/template-README.md (see write_readme).
            t = re.sub(r"(?<![-/\w])`README\.md`", "`doc/template-README.md`", t)
            p.write_text(t, encoding="utf-8")


def update_agents_md(dst: Path, a: argparse.Namespace) -> None:
    p = dst / "AGENTS.md"
    if not p.exists():
        return
    display = a.display_name or f"{a.group_id}.{a.artifact_id}"
    scope = (
        "<!-- template:scope:start -->\n"
        "## Project scope\n\n"
        f"This repository is **{display}**, an application derived from the `{TPL_REPO_NAME}` template.\n"
        f"Root package: `{a.package}`. Maven coordinates: `{a.group_id}:{a.artifact_id}`.\n\n"
        "Sections below still describe the template conventions; remove those that refer to modules "
        "this application no longer contains. The template documentation is kept in `doc/` for reference "
        f"(its code paths use the template package `{TPL_PACKAGE}`).\n"
        "<!-- template:scope:end -->"
    )
    text = p.read_text(encoding="utf-8")
    text = re.sub(r"<!-- template:scope:start -->.*?<!-- template:scope:end -->", scope, text, flags=re.S)
    text = text.replace("[README.md](README.md)", "[doc/template-README.md](doc/template-README.md)")
    text = text.replace("| `derive-from-template` | New application copied from this template (rename + module selection) |\n", "")
    p.write_text(text, encoding="utf-8")


# --------------------------------------------------------------------------------------
# Residual scan.
# --------------------------------------------------------------------------------------
RESIDUAL_RE = re.compile(r"springbooteda|springboot-eda|org\.rd\.fullstack|org/rd/fullstack|org-rd-|rdemers", re.I)


def residual_scan(dst: Path) -> list[str]:
    hits: list[str] = []
    for root, dirs, files in os.walk(dst):
        dirs[:] = [d for d in dirs if d not in EXCLUDED_DIRS]
        for f in files:
            p = Path(root) / f
            rel = p.relative_to(dst).as_posix()
            if rel.startswith(NO_REWRITE_PREFIXES) or p.is_symlink() or not is_text(p):
                continue
            try:
                for n, line in enumerate(p.read_text(encoding="utf-8").splitlines(), 1):
                    if RESIDUAL_RE.search(line) and not any(x in line for x in ALLOWED_RESIDUALS):
                        hits.append(f"{rel}:{n}: {line.strip()[:160]}")
            except UnicodeDecodeError:
                pass
        for name in [*dirs, *files]:
            rel = (Path(root) / name).relative_to(dst).as_posix()
            if RESIDUAL_RE.search(name) and not rel.startswith(NO_REWRITE_PREFIXES):
                hits.append(f"{rel} (file or directory name)")
    return hits


def main() -> None:
    a = parse_args()
    src = Path(a.source).resolve()
    dst = Path(a.target).resolve()

    if not (src / "pom.xml").exists() or not (src / "src/main/java" / Path(*TPL_PACKAGE.split("."))).exists():
        fail(f"{src} does not look like the template root (pom.xml and package {TPL_PACKAGE} expected).")
    if dst == src or src in dst.parents:
        fail("--target must be outside the template directory.")
    if dst.exists() and any(dst.iterdir()):
        fail(f"--target {dst} exists and is not empty.")

    repl = build_replacements(a)
    print(f"Template : {src}\nTarget   : {dst}\nPackage  : {TPL_PACKAGE} -> {a.package}")
    print(f"Maven    : {TPL_GROUP_ID}:{TPL_ARTIFACT_ID} -> {a.group_id}:{a.artifact_id}")
    print("Replacements (in order):")
    for old, new in repl:
        print(f"  {old!r} -> {new!r}")
    print(f"Excluded : dirs {sorted(EXCLUDED_DIRS)}; paths {sorted(EXCLUDED_REL_PATHS)}")
    print(f"Not rewritten (copied as-is): {NO_REWRITE_PREFIXES}")
    print("Kept on purpose: 'rd.roles' (JWT claim embedded in the AbstractMVC test token) and provenance lines.")
    if a.dry_run:
        print("Dry run: nothing written.")
        return

    dst.mkdir(parents=True, exist_ok=True)
    files = copy_tree(src, dst)
    move_package_dirs(dst, a.package)
    files = [f.replace(TPL_PACKAGE.replace(".", "/"), a.package.replace(".", "/")) for f in files]
    changed = rewrite_files(dst, files, repl, a.package)
    renamed = rename_files(dst, a.artifact_id)
    relocate_inventory(dst)
    write_readme(dst, a)
    write_banner(dst, a)
    update_agents_md(dst, a)

    print(f"\nCopied {len(files)} entries, rewrote {changed} files.")
    for r in renamed:
        print(f"Renamed  : {r}")
    hits = residual_scan(dst)
    if hits:
        print(f"\nResidual template names ({len(hits)}) — review each one:")
        for h in hits:
            print(f"  {h}")
        sys.exit(2)
    print("No residual template names outside doc/, LICENSE and drivers/.")
    print(f"\nNext: remove unwanted modules ({INVENTORY_DST_REL} in the target), then run ./mvnw test.")


if __name__ == "__main__":
    main()
