$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root
$classes = Join-Path $root 'out\classes'
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force -Path $classes | Out-Null

$sources = Get-ChildItem (Join-Path $root 'src\com\pccare\*.java') | ForEach-Object { $_.FullName }
& javac --release 17 -encoding UTF-8 -cp (Join-Path $root 'lib\*') -d $classes @sources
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
# JavaFX 21 (base/graphics/media/swing) из lib — классы и нативные DLL упаковываются в pc-care.jar
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($fxJar in Get-ChildItem (Join-Path $root 'lib') -Filter 'javafx-*-win.jar' -ErrorAction SilentlyContinue) {
    $zip = [System.IO.Compression.ZipFile]::OpenRead($fxJar.FullName)
    try {
        foreach ($entry in $zip.Entries) {
            $nm = $entry.FullName
            if ([string]::IsNullOrEmpty($nm) -or $nm.EndsWith('/')) { continue }
            if ($nm -eq 'module-info.class' -or $nm -like 'META-INF/MANIFEST.MF' -or $nm -like 'META-INF/*.SF' -or $nm -like 'META-INF/*.RSA' -or $nm -like 'META-INF/*.DSA') { continue }
            $dest = Join-Path $deps $nm
            $dir = Split-Path -Parent $dest
            if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
            if (-not (Test-Path $dest)) { [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $dest, $false) }
        }
    } finally { $zip.Dispose() }
}
& $jarTool @jarArgs
if ($LASTEXITCODE -ne 0) { Write-Host 'BUILD FAILED: jar error'; exit 1 }
Write-Host ('BUILD OK: ' + $outJar)
