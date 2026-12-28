$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

& (Join-Path $root 'build.ps1')
if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED'; exit 1 }

$testsOut = Join-Path $root 'out\tests'
if (Test-Path -LiteralPath $testsOut) { Remove-Item -LiteralPath $testsOut -Recurse -Force }
New-Item -ItemType Directory -Force -Path $testsOut | Out-Null
$testSources = Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'java') -Filter '*.java' | ForEach-Object { $_.FullName }
& javac -encoding UTF-8 -cp (Join-Path $root 'out\pc-care.jar') -d $testsOut @testSources
if ($LASTEXITCODE -ne 0) { Write-Host 'TEST COMPILE FAILED'; exit 1 }

# безобидный "установщик" для песочницы: спит 120 секунд, без окна
$helperSrc = Join-Path $PSScriptRoot 'helpers\stress-sleep.cs'
$helperExe = Join-Path $testsOut 'stress-sleep.exe'
& "C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /out:$helperExe $helperSrc
if ($LASTEXITCODE -ne 0) { Write-Host 'HELPER COMPILE FAILED'; exit 1 }

$testHome = Join-Path $root 'out\tests-home\SandboxBoxStressTest'
if (Test-Path -LiteralPath $testHome) { Remove-Item -LiteralPath $testHome -Recurse -Force }
New-Item -ItemType Directory -Force -Path $testHome | Out-Null

$avSrc = Join-Path $root 'av\sandboxie'
if (-not (Test-Path -LiteralPath (Join-Path $avSrc 'Start.exe'))) { Write-Host 'AV SANDBOXIE NOT FOUND'; exit 1 }
$avDst = Join-Path $testHome 'av\sandboxie'
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $avDst) | Out-Null
Copy-Item -LiteralPath $avSrc -Destination $avDst -Recurse -Force

$env:PCCARE_HOME = $testHome
Write-Host '=== SandboxBoxStressTest ==='
$javaArgs = @('-Dfile.encoding=UTF-8', '-cp', ("out\pc-care.jar;" + $testsOut), 'SandboxBoxStressTest', $helperExe)
& java @javaArgs 2>&1 | ForEach-Object { Write-Host $_ }
$code = $LASTEXITCODE
Remove-Item Env:\PCCARE_HOME -ErrorAction SilentlyContinue
exit $code
