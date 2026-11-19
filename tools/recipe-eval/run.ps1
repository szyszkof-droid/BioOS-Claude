# Ewaluacja importu przepisow na Twoich fiksturach (fikstury zostaja poza repozytorium).
#
# Uzycie:  .\tools\recipe-eval\run.ps1 -Fixtures "C:\Gry\BioOS-eval\recipe-eval" [-Device 10AE5G3M8N000QE]
# Struktura: patrz tools\recipe-eval\README.md (nazwa.txt + nazwa.expected.json).
# Test uruchamiasz na telefonie: Ustawienia -> O aplikacji -> "Uruchom test importu przepisow" (zaznacz modele).
param(
    [Parameter(Mandatory = $true)][string]$Fixtures,
    [string]$Device = "",
    [int]$TimeoutSec = 900
)
$ErrorActionPreference = "Stop"
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
$pkg = "com.bioos.platform"
$remote = "/sdcard/Android/data/$pkg/files/recipe-eval"
$devArgs = @(); if ($Device) { $devArgs = @("-s", $Device) }
$out = Join-Path $PSScriptRoot "out"
New-Item -ItemType Directory -Force $out | Out-Null

& $adb @devArgs shell "rm -rf $remote; mkdir -p $remote"
& $adb @devArgs push "$Fixtures/." $remote
& $adb @devArgs shell "rm -f $remote/recipe-eval-report.txt"
Write-Host "Fikstury wgrane. Na telefonie: Ustawienia -> O aplikacji -> 'Uruchom test importu przepisow'. Czekam na raport..."

$deadline = (Get-Date).AddSeconds($TimeoutSec)
while ((Get-Date) -lt $deadline) {
    $exists = (& $adb @devArgs shell "ls $remote/recipe-eval-report.txt 2>/dev/null")
    if ($exists -match "recipe-eval-report.txt") { break }
    Start-Sleep -Seconds 3
}
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$dest = Join-Path $out "report-$stamp.txt"
& $adb @devArgs pull "$remote/recipe-eval-report.txt" $dest
Get-Content $dest
