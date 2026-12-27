$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root
$classes = Join-Path $root 'out\classes'
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force -Path $classes | Out-Null

$sources = Get-ChildItem (Join-Path $root 'src\com\pccare\*.java') | ForEach-Object { $_.FullName }
& javac --release 17 -encoding UTF-8 -d $classes @sources
if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED: javac error'; exit 1 }

$jhome = $env:JAVA_HOME
if (-not $jhome) {
    $line = & cmd /c "java -XshowSettings:properties -version 2>&1" | Select-String 'java\.home'
    if ($line) { $jhome = ($line.Line -split '=', 2)[1].Trim() }
}
$jarTool = 'jar'
if ($jhome -and (Test-Path (Join-Path $jhome 'bin\jar.exe'))) { $jarTool = Join-Path $jhome 'bin\jar.exe' }

$outJar = Join-Path $root 'out\pc-care.jar'
& $jarTool --create --file $outJar --main-class com.pccare.Main -C $classes .
if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED: jar error'; exit 1 }
Write-Host ('BUILD OK: ' + $outJar)
