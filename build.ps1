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
# WebP ImageIO plugin (Apache 2.0, org.sejda.imageio:webp-imageio): классы и нативные библиотеки
# распаковываются внутрь pc-care.jar, чтобы портативная сборка оставалась одним jar.
$webpJar = Join-Path $root 'lib\webp-imageio-0.1.6.jar'
$deps = Join-Path $root 'out\webp-deps'
if (Test-Path $deps) { Remove-Item -Recurse -Force $deps }
New-Item -ItemType Directory -Force -Path $deps | Out-Null
$jarArgs = @('--create', '--file', $outJar, '--main-class', 'com.pccare.Main', '-C', $classes, '.')
if (Test-Path $webpJar) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [System.IO.Compression.ZipFile]::ExtractToDirectory($webpJar, $deps)
    $jarArgs += @('-C', $deps, '.')
}
& $jarTool @jarArgs
if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED: jar error'; exit 1 }
Write-Host ('BUILD OK: ' + $outJar)
