# Costruisce la stanza in app/src/main/assets/stanza. Bozza veloce: .\crea.ps1 -Raggi 24 -Foglio 512
param([int]$Raggi = 200, [int]$Foglio = 1024, [string]$Lavoro = "$env:TEMP\stanza")
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force $Lavoro | Out-Null
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /o+ /platform:x64 /nowarn:0414,0162,0219 /r:System.Drawing.dll "/out:$Lavoro\Stanza.exe" "$PSScriptRoot\Stanza.cs"
if ($LASTEXITCODE) { throw 'non compila' }
$p = Start-Process "$Lavoro\Stanza.exe" -ArgumentList "`"$Lavoro\png`"", $Raggi, $Foglio -NoNewWindow -PassThru
$null = $p.Handle
$p.PriorityClass = 'BelowNormal' # il PC resta usabile
$p.WaitForExit()
if ($p.ExitCode) { throw 'errore nel calcolo' }
python -I "$PSScriptRoot\comprimi.py" "$Lavoro\png" "$PSScriptRoot\..\..\app\src\main\assets\stanza"
