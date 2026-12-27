$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path     # папка pc-care
$dest = Split-Path -Parent $root                            # папка, где лежат два EXE (рядом с pc-care)
Set-Location $root

$csc = $null
foreach ($c in @('C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe', 'C:\Windows\Microsoft.NET\Framework\v4.0.30319\csc.exe')) {
    if (Test-Path $c) { $csc = $c; break }
}
if (-not $csc) {
    $cmd = Get-Command csc.exe -ErrorAction SilentlyContinue
    if ($cmd) { $csc = $cmd.Source }
}
if (-not $csc) { Write-Host 'csc.exe (.NET Framework 4.x) не найден — launcher-EXE не собрать'; exit 1 }

$src = Join-Path $root 'tools\Launcher.cs'
$ico = Join-Path $root 'assets\pc-care.ico'
if (-not (Test-Path $ico)) {
    & java -cp (Join-Path $root 'out\classes') (Join-Path $root 'tools\IconGen.java') (Join-Path $root 'assets')
    if ($LASTEXITCODE -ne 0) { Write-Host 'ICON GEN FAILED'; exit 1 }
}

$outNormal = Join-Path $dest 'PC Care.exe'
$outAdmin  = Join-Path $dest 'PC Care (от администратора).exe'

& $csc /nologo /target:winexe /optimize+ /codepage:65001 /r:System.Windows.Forms.dll "/win32icon:$ico" "/out:$outNormal" $src
if ($LASTEXITCODE -ne 0) { Write-Host 'LAUNCHER (normal) FAILED'; exit 1 }
& $csc /nologo /target:winexe /optimize+ /codepage:65001 /r:System.Windows.Forms.dll /define:ADMIN "/win32icon:$ico" "/out:$outAdmin" $src
if ($LASTEXITCODE -ne 0) { Write-Host 'LAUNCHER (admin) FAILED'; exit 1 }

Write-Host ('LAUNCHERS OK: ' + $outNormal)
Write-Host ('LAUNCHERS OK: ' + $outAdmin)
