#!/usr/bin/env sh
# Creates .claude/skills -> ../.agents/skills so Claude Code sees the canonical skills.
# Safe to run again: an existing link is replaced; a real directory is never deleted.
#
#   sh scripts/setup-claude-skills.sh

set -eu

repo_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
link_path="$repo_root/.claude/skills"

if [ ! -d "$repo_root/.agents/skills" ]; then
    echo "Canonical skills directory not found: $repo_root/.agents/skills" >&2
    exit 1
fi

mkdir -p "$repo_root/.claude"

if [ -L "$link_path" ] || [ -f "$link_path" ]; then
    rm -f "$link_path"
elif [ -d "$link_path" ]; then
    echo "Refusing to replace a real directory at $link_path. Move it aside and retry." >&2
    exit 1
fi

ln -s ../.agents/skills "$link_path"
[ -f "$link_path/create-springboot-web/SKILL.md" ] || { echo "Link created but skills are not visible." >&2; exit 1; }
echo "Created symbolic link: $link_path -> ../.agents/skills"
echo "Restart Claude Code in a new session to load the skills."
