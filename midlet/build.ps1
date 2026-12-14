#!/usr/bin/env pwsh
# build.ps1 — Windows wrapper: the real pipeline lives in build.py
# (cross-platform, shared with build.sh).
#
# Usage:  .\build.ps1 [[-Port] 8080] [[-NfsHost] 192.168.1.20] [[-NfsExport] /volume1/photo]
#
# Requirements: a JDK 11+ (JAVA_HOME or PATH — see build.py's lookup
# order) and Python 3. ProGuard and ECJ are fetched automatically into
# tools\ on first build.

param(
    [Parameter(Position = 0)] [string] $Port = "8080",
    [Parameter(Position = 1)] [string] $NfsHost = "",
    [Parameter(Position = 2)] [string] $NfsExport = ""
)

$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path

# Prefer an explicit python, fall back to the py launcher
$py = Get-Command python -ErrorAction SilentlyContinue
if (-not $py) { $py = Get-Command py -ErrorAction SilentlyContinue }

& $py.Source (Join-Path $here "build.py") $Port $NfsHost $NfsExport
exit $LASTEXITCODE
