$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

& (Join-Path $root 'build.ps1')
if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED'; exit 1 }

$testsOut = Join-Path $root 'out\tests'
if (-not (Test-Path -LiteralPath $testsOut)) { New-Item -ItemType Directory -Force -Path $testsOut | Out-Null }
$testSources = Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'java') -Filter '*.java' | ForEach-Object { $_.FullName }
& javac -encoding UTF-8 -cp (Join-Path $root 'out\pc-care.jar') -d $testsOut @testSources
if ($LASTEXITCODE -ne 0) { Write-Host 'TEST COMPILE FAILED'; exit 1 }

$testHome = Join-Path $root 'out\tests-home\SandboxStressTest'
if (Test-Path -LiteralPath $testHome) { Remove-Item -LiteralPath $testHome -Recurse -Force }
New-Item -ItemType Directory -Force -Path $testHome | Out-Null
$env:PCCARE_HOME = $testHome
Write-Host '=== SandboxStressTest ==='
$javaArgs = @('-Dfile.encoding=UTF-8', '-cp', ("out\pc-care.jar;" + $testsOut), 'SandboxStressTest')
& java @javaArgs 2>&1 | ForEach-Object { Write-Host $_ }
$code = $LASTEXITCODE
Remove-Item Env:\PCCARE_HOME -ErrorAction SilentlyContinue
exit $code
