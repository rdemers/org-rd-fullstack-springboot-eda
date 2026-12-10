# Claude Code entry point

The agent instructions for this repository are shared by all coding agents and live in `AGENTS.md`:

@AGENTS.md

Skills are stored once in `.agents/skills/` and exposed to Claude Code through a local directory link at `.claude/skills`.

The canonical skills directory is `.agents/skills`; `.claude/skills` is local setup and is ignored by Git. From the repository root, run the bootstrap script after cloning:

```text
pwsh -File scripts/setup-claude-skills.ps1                                 (PowerShell 7)
powershell -ExecutionPolicy Bypass -File scripts/setup-claude-skills.ps1   (Windows PowerShell 5.1)
sh scripts/setup-claude-skills.sh                                          (Unix-like systems)
```

The Windows script creates a symbolic link when permitted and falls back to a junction. Both scripts can be run again safely; they never delete a real directory. Run the script again in every application derived from this template: `.claude/` is not copied.
