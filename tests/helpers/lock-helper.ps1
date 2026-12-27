param([string]$path)
$fs = [System.IO.File]::Open($path, 'Open', 'ReadWrite', 'None')
Start-Sleep -Seconds 120
