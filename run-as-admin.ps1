$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$jar = Join-Path $root 'out\pc-care.jar'

if (-not (Test-Path $jar)) {
    Write-Host 'Сборка программы (первый запуск)…'
    & (Join-Path $root 'build.ps1')
    if (-not (Test-Path $jar)) { Write-Host 'Сборка не удалась — jar не найден.'; exit 1 }
}

$exe = $null
foreach ($name in @('javaw.exe', 'java.exe')) {
    $c = Get-Command $name -ErrorAction SilentlyContinue
    if ($c) { $exe = $c.Source; break }
}
if (-not $exe) {
    Write-Host 'Java не найдена. Установите JDK или JRE и повторите.'
    exit 1
}

$tmp = Join-Path $root 'data\temp'
New-Item -ItemType Directory -Force -Path $tmp | Out-Null

try {
    Start-Process -FilePath $exe -ArgumentList @('-Djava.io.tmpdir="' + $tmp + '"', '-jar', ('"' + $jar + '"')) -Verb RunAs | Out-Null
    Write-Host 'PC Care запускается от имени администратора…'
} catch {
    Write-Host ('Не удалось запустить с правами администратора: ' + $_.Exception.Message)
    Write-Host ('Можно запустить и без прав администратора: java -jar "' + $jar + '"')
    exit 1
}
