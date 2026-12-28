param([switch]$SkipGui)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$results = New-Object System.Collections.Generic.List[string]
$failed = $false

function Invoke-PcCareTest {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [string[]]$TestArgs = @()
    )
    $testHome = Join-Path $root ("out\tests-home\$Name")
    if (Test-Path -LiteralPath $testHome) { Remove-Item -LiteralPath $testHome -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $testHome | Out-Null
    $env:PCCARE_HOME = $testHome
    Write-Host "=== $Name ==="
    $javaArgs = @('-Dfile.encoding=UTF-8', '-cp', ("out\pc-care.jar;" + (Join-Path $root 'out\tests')), $Name) + $TestArgs
    & java @javaArgs 2>&1 | ForEach-Object { Write-Host $_ }
    $code = $LASTEXITCODE
    Remove-Item Env:\PCCARE_HOME -ErrorAction SilentlyContinue
    if ($code -ne 0) { $script:failed = $true }
    $results.Add("$Name=$code")
}

# 1) Сборка jar
& (Join-Path $root 'build.ps1')
if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED'; exit 1 }

# 2) Компиляция тестов
$testsOut = Join-Path $root 'out\tests'
if (Test-Path -LiteralPath $testsOut) { Remove-Item -LiteralPath $testsOut -Recurse -Force }
New-Item -ItemType Directory -Force -Path $testsOut | Out-Null
$testSources = Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'java') -Filter '*.java' | ForEach-Object { $_.FullName }
& javac -encoding UTF-8 -cp (Join-Path $root 'out\pc-care.jar') -d $testsOut @testSources 2>&1 | ForEach-Object { Write-Host $_ }
if ($LASTEXITCODE -ne 0) { Write-Host 'TEST COMPILE FAILED'; exit 1 }

# 3) Безопасные тесты (каждый в изолированном PCCARE_HOME)
$shot1 = Join-Path $testsOut 'progress-dialog-test.png'
$shot2 = Join-Path $testsOut 'progress-dialog-paint.png'
Invoke-PcCareTest 'AllowedProgramsTest'
Invoke-PcCareTest 'SafeWhitelistTest'
Invoke-PcCareTest 'GenericWatchTestRun'
Invoke-PcCareTest 'MultiToolExcludeTest'
Invoke-PcCareTest 'InstallerFolderWatchTest'
Invoke-PcCareTest 'InstallerCheckElevationTest'
Invoke-PcCareTest 'SandboxTracesTest'
Invoke-PcCareTest 'SnapshotTest'
Invoke-PcCareTest 'TraceGenericTest'
if ($SkipGui -or -not [Environment]::UserInteractive -or $env:GITHUB_ACTIONS -eq 'true') {
    Write-Host 'SKIP GUI tests: ProgressDialogTest, ProgressDialogPaintTest, TrayEyeTest'
    $results.Add('ProgressDialogTest=SKIP')
    $results.Add('ProgressDialogPaintTest=SKIP')
    $results.Add('TrayEyeTest=SKIP')
} else {
    Invoke-PcCareTest 'ProgressDialogTest' @($shot1)
    Invoke-PcCareTest 'ProgressDialogPaintTest' @($shot2)
    Invoke-PcCareTest 'TrayEyeTest'
}

# 4) Отложенный список pending-delete.txt
$pendingDir = Join-Path $testsOut 'pending-target'
New-Item -ItemType Directory -Force -Path $pendingDir | Out-Null
$pendingTarget = Join-Path $pendingDir 'pending-file.txt'
Set-Content -LiteralPath $pendingTarget -Value 'pending' -Encoding UTF8
Invoke-PcCareTest 'UnlockPendingTest' @($pendingTarget)
if (Test-Path -LiteralPath $pendingTarget) {
    Write-Host 'PENDING TARGET STILL EXISTS'
    $failed = $true
}

# 5) Живой тест: процесс держит файл, PC Care завершает его и удаляет файл
$unlockDir = Join-Path $testsOut 'unlock-live'
New-Item -ItemType Directory -Force -Path $unlockDir | Out-Null
$lockedFile = Join-Path $unlockDir 'locked-file.txt'
Set-Content -LiteralPath $lockedFile -Value 'locked' -Encoding UTF8
$helper = Join-Path $PSScriptRoot 'helpers\lock-helper.ps1'
$lockProc = $null
try {
    $lockProc = Start-Process -FilePath 'powershell.exe' -ArgumentList '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $helper, $lockedFile -PassThru -WindowStyle Hidden
    Start-Sleep -Milliseconds 900
    Invoke-PcCareTest 'UnlockDeleteTest' @($lockedFile, 'file')
    Start-Sleep -Milliseconds 400
    $alive = Get-Process -Id $lockProc.Id -ErrorAction SilentlyContinue
    if ($alive) {
        Write-Host 'LOCK HELPER STILL ALIVE'
        $failed = $true
    }
    if (Test-Path -LiteralPath $lockedFile) {
        Write-Host 'LOCKED FILE STILL EXISTS'
        $failed = $true
    }
} finally {
    if ($lockProc -and (Get-Process -Id $lockProc.Id -ErrorAction SilentlyContinue)) {
        Stop-Process -Id $lockProc.Id -Force -ErrorAction SilentlyContinue
    }
}

Write-Host '=== SUMMARY ==='
$results | ForEach-Object { Write-Host $_ }
if ($failed -or ($results -match '=[1-9]')) {
    Write-Host 'TESTS FAILED'
    exit 1
}
Write-Host 'ALL TESTS PASSED'
exit 0
