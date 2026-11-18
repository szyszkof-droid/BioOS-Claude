# Ewaluacja odczytu etykiet na Twoich zdjeciach (zdjecia zostaja poza repozytorium).
#
# Uzycie:  .\tools\label-eval\run.ps1 -Photos "C:\sciezka\do\zdjec" [-Device 10AE5G3M8N000QE]
#
# Struktura folderu ze zdjeciami (jeden podfolder = jeden produkt):
#   <Photos>\kefir-mlekovita\1.jpg 2.jpg 3.jpg ...   (przod, tabela, kod — dowolna liczba, do 6 ma sens)
#   <Photos>\kefir-mlekovita\expected.json           {"kcal":41,"protein":3.4,"fat":1.5,"carbs":4.7,"fiber":0,"sodium":40}
# Klucze expected.json = nazwy pol: kcal, protein, fat, saturated, carbs, sugars, fiber, sodium, potassium, magnesium, zinc, selenium,
#   vitamin_d (IU), iron, calcium, phosphorus, vitamin_b12, vitamin_c, vitamin_e, folate  (wartosci NA 100 g).
#
# Skrypt wgrywa foldery na telefon (adb), czeka na raport i sciaga go do tools\label-eval\out\.
# Test uruchamiasz na telefonie: Ustawienia -> "Uruchom test odczytu etykiet" (sekcja O aplikacji).
param(
    [Parameter(Mandatory = $true)][string]$Photos,
    [string]$Device = "",
    [int]$TimeoutSec = 600
)
$ErrorActionPreference = "Stop"
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
$pkg = "com.bioos.platform"
$remote = "/sdcard/Android/data/$pkg/files/label-eval"
$devArgs = @(); if ($Device) { $devArgs = @("-s", $Device) }
$out = Join-Path $PSScriptRoot "out"
New-Item -ItemType Directory -Force $out | Out-Null

& $adb @devArgs shell "rm -rf $remote; mkdir -p $remote"
& $adb @devArgs push "$Photos/." $remote
& $adb @devArgs shell "rm -f $remote/label-eval-report.txt"
Write-Host "Zdjecia wgrane. Na telefonie: Ustawienia -> O aplikacji -> 'Uruchom test odczytu etykiet'. Czekam na raport..."

$deadline = (Get-Date).AddSeconds($TimeoutSec)
while ((Get-Date) -lt $deadline) {
    $exists = (& $adb @devArgs shell "ls $remote/label-eval-report.txt 2>/dev/null")
    if ($exists -match "label-eval-report.txt") { break }
    Start-Sleep -Seconds 3
}
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$dest = Join-Path $out "report-$stamp.txt"
& $adb @devArgs pull "$remote/label-eval-report.txt" $dest
Get-Content $dest
Write-Host "`nRaport zapisany: $dest (poza repozytorium)."
