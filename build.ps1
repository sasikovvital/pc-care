$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root
$classes = Join-Path $root 'out\classes'
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force -Path $classes | Out-Null

# Зависимости компиляции (JavaFX 21 и WebP ImageIO). В Git не хранятся (*.jar в .gitignore),
# поэтому при отсутствии подкачиваются из Maven Central (например, в GitHub Actions).
$libDir = Join-Path $root 'lib'
New-Item -ItemType Directory -Force -Path $libDir | Out-Null
$libFiles = @(
    @{ Name = 'javafx-base-21.0.13-win.jar';     Url = 'https://repo1.maven.org/maven2/org/openjfx/javafx-base/21.0.13/javafx-base-21.0.13-win.jar' },
    @{ Name = 'javafx-graphics-21.0.13-win.jar'; Url = 'https://repo1.maven.org/maven2/org/openjfx/javafx-graphics/21.0.13/javafx-graphics-21.0.13-win.jar' },
    @{ Name = 'javafx-media-21.0.13-win.jar';    Url = 'https://repo1.maven.org/maven2/org/openjfx/javafx-media/21.0.13/javafx-media-21.0.13-win.jar' },
    @{ Name = 'javafx-swing-21.0.13-win.jar';    Url = 'https://repo1.maven.org/maven2/org/openjfx/javafx-swing/21.0.13/javafx-swing-21.0.13-win.jar' },
    @{ Name = 'webp-imageio-0.1.6.jar';          Url = 'https://repo1.maven.org/maven2/org/sejda/imageio/webp-imageio/0.1.6/webp-imageio-0.1.6.jar' }
)
try { [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12 } catch {}
foreach ($lf in $libFiles) {
    $target = Join-Path $libDir $lf.Name
    if (-not (Test-Path -LiteralPath $target)) {
        Write-Host ('Скачиваю ' + $lf.Name + '...')
        Invoke-WebRequest -Uri $lf.Url -OutFile $target -UseBasicParsing
    }
}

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
