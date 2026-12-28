$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

# 1) сборка jar (build.ps1, компиляция с --release 17)
& (Join-Path $root 'build.ps1')
if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED (jar)'; exit 1 }

# 2) иконка приложения (assets\pc-care.ico + pc-care.png)
$assets = Join-Path $root 'assets'
New-Item -ItemType Directory -Force -Path $assets | Out-Null
& java -cp (Join-Path $root 'out\classes') (Join-Path $root 'tools\IconGen.java') $assets
if ($LASTEXITCODE -ne 0) { Write-Host 'ICON GEN FAILED'; exit 1 }

# 3) jpackage: портативная папка со своим exe и встроенной Java (работает на ПК без Java)
$jhome = $env:JAVA_HOME
if (-not $jhome) {
    $line = & cmd /c "java -XshowSettings:properties -version 2>&1" | Select-String 'java\.home'
    if ($line) { $jhome = ($line.Line -split '=', 2)[1].Trim() }
}
$jp = $null
if ($jhome -and (Test-Path (Join-Path $jhome 'bin\jpackage.exe'))) { $jp = Join-Path $jhome 'bin\jpackage.exe' }
if (-not $jp) {
    $c = Get-Command jpackage.exe -ErrorAction SilentlyContinue
    if ($c) { $jp = $c.Source }
}
if (-not $jp) { Write-Host 'jpackage не найден (нужен JDK 17+)'; exit 1 }

# во входную папку jpackage кладём только jar (без classes и прочего)
$stage = Join-Path $root 'out\jpackage-input'
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
New-Item -ItemType Directory -Force -Path $stage | Out-Null
Copy-Item (Join-Path $root 'out\pc-care.jar') (Join-Path $stage 'pc-care.jar')

$dist = Join-Path $root 'dist'
$oldData = Join-Path $dist 'PC Care\data'
$dataBackup = $null
if (Test-Path $oldData) {
    $dataBackup = Join-Path $root 'out\data-backup'
    if (Test-Path $dataBackup) { Remove-Item -Recurse -Force $dataBackup }
    Copy-Item $oldData $dataBackup -Recurse -Force
}
if (Test-Path $dist) { Remove-Item -Recurse -Force $dist }
New-Item -ItemType Directory -Force -Path $dist | Out-Null

# 3a) сжатый runtime: jlink --compress=zip-9 (46,9 МБ вместо 74,5 МБ), затем jpackage с --runtime-image
$jbin = Split-Path -Parent $jp
$jlink = Join-Path $jbin 'jlink.exe'
$rtStage = Join-Path $root 'out\runtime-jlink'
if (Test-Path $rtStage) { Remove-Item -Recurse -Force $rtStage }
& $jlink --add-modules 'java.base,java.desktop,java.management,java.logging,jdk.management,java.prefs,java.xml,jdk.unsupported,jdk.unsupported.desktop,jdk.charsets' --strip-debug --no-header-files --no-man-pages --compress=zip-9 --output $rtStage 2>&1 | ForEach-Object { Write-Host $_ }
if ($LASTEXITCODE -ne 0) { Write-Host 'JLINK FAILED'; exit 1 }
$rtSize = (Get-ChildItem $rtStage -Recurse -File | Measure-Object Length -Sum).Sum
Write-Host ('RUNTIME OK: ' + [math]::Round($rtSize / 1MB, 1) + ' MB (jlink zip-9)')

& $jp --type app-image --name 'PC Care' --input $stage --main-jar 'pc-care.jar' --main-class com.pccare.Main --icon (Join-Path $assets 'pc-care.ico') --app-version '1.1.0' --vendor 'PC Care' --java-options '-Dfile.encoding=UTF-8' --runtime-image $rtStage --dest $dist 2>&1 | ForEach-Object { Write-Host $_ }
if ($LASTEXITCODE -ne 0) { Write-Host 'JPACKAGE FAILED'; exit 1 }

$appDir = Join-Path $dist 'PC Care'
if ($dataBackup -and (Test-Path $dataBackup)) {
    $newData = Join-Path $appDir 'data'
    if (Test-Path $newData) { Remove-Item -Recurse -Force $newData }
    Copy-Item $dataBackup $newData -Recurse -Force
    Remove-Item -Recurse -Force $dataBackup
}

# 3b) встроенный комплект av (ClamAV с базами + портативный Sandboxie) — в сжатом контейнере av.pak (7z),
#     распаковывается PC Care при первом запуске/использовании в папку av рядом с программой.
$avSrc = Join-Path $root 'av'
$zexe = Join-Path $root 'tools\7zr.exe'
if ((Test-Path $avSrc) -and (Test-Path $zexe)) {
    $pack = Join-Path $appDir 'av.pak'
    Push-Location $avSrc
    & $zexe a -t7z -mx=7 $pack 'clamav' 'sandboxie' 2>&1 | Out-Null
    $zc = $LASTEXITCODE
    Pop-Location
    if ($zc -ne 0 -or -not (Test-Path $pack)) { Write-Host 'AV PACK FAILED'; exit 1 }
    New-Item -ItemType Directory -Force -Path (Join-Path $appDir 'app') | Out-Null
    Copy-Item $zexe (Join-Path $appDir 'app\7zr.exe') -Force
    $zl = Join-Path $root 'tools\7ZIP-LICENSE.txt'
    if (Test-Path $zl) { Copy-Item $zl (Join-Path $appDir 'app\7ZIP-LICENSE.txt') -Force }
    Write-Host ('AV PACK OK: ' + [math]::Round(((Get-Item $pack).Length / 1MB), 1) + ' MB (из ' + [math]::Round(((Get-ChildItem $avSrc -Recurse -File | Measure-Object Length -Sum).Sum / 1MB), 1) + ' МБ; распакуется при первом использовании)')
} elseif (Test-Path $avSrc) {
    Copy-Item $avSrc (Join-Path $appDir 'av') -Recurse -Force
    Write-Host 'AV KIT OK: папка av скопирована без контейнера (7zr.exe не найден)'
} else {
    Write-Host 'AV KIT MISSING: папка av не найдена — комплект ClamAV/Sandboxie не будет встроен'
}

# 4) запуск от администратора (UAC) для exe
$launcher = @'
@echo off
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "Start-Process -FilePath (Join-Path (Get-Location).Path 'PC Care.exe') -Verb RunAs"
'@
Set-Content -Path (Join-Path $appDir 'Run as administrator.bat') -Value $launcher -Encoding Ascii

Write-Host ('EXE OK: ' + (Join-Path $appDir 'PC Care.exe'))

# 5) два launcher-EXE в родительской папке (обычный запуск и от администратора)
& (Join-Path $root 'build-launchers.ps1')
if ($LASTEXITCODE -ne 0) { Write-Host 'LAUNCHERS FAILED'; exit 1 }
