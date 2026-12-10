# Creates .claude/skills -> .agents/skills so Claude Code sees the canonical skills.
# Compatible with Windows PowerShell 5.1 and PowerShell 7+.
#
#   pwsh -File scripts/setup-claude-skills.ps1
#   powershell -ExecutionPolicy Bypass -File scripts/setup-claude-skills.ps1
#
# Safe to run again: an existing link or junction is replaced; a real directory is never deleted.

$ErrorActionPreference = "Stop"

$repoRoot        = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$claudeDirectory = Join-Path $repoRoot ".claude"
$linkPath        = Join-Path $claudeDirectory "skills"
$targetPath      = Join-Path $repoRoot ".agents\skills"

if (-not (Test-Path -LiteralPath $targetPath -PathType Container)) {
    throw "Canonical skills directory not found: $targetPath"
}

New-Item -ItemType Directory -Path $claudeDirectory -Force | Out-Null

# Test-Path returns $false for a broken link, so inspect the item directly.
$existing = Get-Item -LiteralPath $linkPath -Force -ErrorAction SilentlyContinue
if ($null -ne $existing) {
    $isReparsePoint = ($existing.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0
    if ($isReparsePoint -and $existing.PSIsContainer) {
        # Removes the link/junction only, never the target's content. Remove-Item is avoided:
        # on Windows PowerShell 5.1 it may prompt or, with -Recurse, delete the target's files.
        [System.IO.Directory]::Delete($linkPath)
    } elseif ($existing.PSIsContainer) {
        throw "Refusing to replace a real directory at $linkPath. Move it aside and retry."
    } else {
        # A plain file (e.g. a symlink checked out as text when core.symlinks=false).
        [System.IO.File]::Delete($linkPath)
    }
}

try {
    New-Item -ItemType SymbolicLink -Path $linkPath -Target $targetPath | Out-Null
    Write-Output "Created symbolic link: $linkPath -> $targetPath"
} catch {
    # Symbolic links need Developer Mode or admin rights; junctions do not.
    New-Item -ItemType Junction -Path $linkPath -Target $targetPath | Out-Null
    Write-Output "Created junction: $linkPath -> $targetPath"
}

if (-not (Test-Path -LiteralPath (Join-Path $linkPath "create-springboot-web\SKILL.md"))) {
    throw "Link created but skills are not visible through $linkPath."
}
Write-Output "Restart Claude Code in a new session to load the skills."
