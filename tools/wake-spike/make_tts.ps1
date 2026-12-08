# Generuje syntetyczne nagrania (Windows SAPI, polskie glosy) do PROBY HARNESSU spike'u „Hej Bajo” — NIE jest to material do wnioskow o jakosci (jeden syntezator, brak pokoju i szumu).
# Wynik poza repozytorium: C:\Gry\BioOS-eval\wake-spike\wav\<typ>_<glos>_r<tempo>_<nr>.wav (16 kHz, mono, 16 bit). Uzycie: powershell -File tools\wake-spike\make_tts.ps1
param([string]$Out = "C:\Gry\BioOS-eval\wake-spike\wav", [string]$Phrases = "$PSScriptRoot\phrases.tsv")
Add-Type -AssemblyName System.Speech
New-Item -ItemType Directory -Force $Out | Out-Null
$voices = @("Microsoft Paulina Desktop", "Microsoft Adam", "Microsoft Paulina")
$short = @{ "Microsoft Paulina Desktop" = "PauD"; "Microsoft Adam" = "Adam"; "Microsoft Paulina" = "Paul" }
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$rows = Import-Csv -Delimiter "`t" $Phrases
$n = 0
foreach ($v in $voices) {
    $s = New-Object System.Speech.Synthesis.SpeechSynthesizer
    try { $s.SelectVoice($v) } catch { Write-Host "brak glosu $v"; continue }
    $idx = 0
    foreach ($r in $rows) {
        $idx++
        # pozytywy: 5 temp; negatywy: 2 tempa (0 i +2)
        $rates = if ($r.typ -eq "poz") { @(-4, -2, 0, 2, 4) } else { @(0, 2) }
        foreach ($rate in $rates) {
            $s.Rate = $rate
            $f = Join-Path $Out ("{0}_{1}_r{2}_{3:000}.wav" -f $r.typ, $short[$v], $rate, $idx)
            $s.SetOutputToWaveFile($f, $fmt)
            $s.Speak($r.tekst)
            $s.SetOutputToNull()
            $n++
        }
    }
    $s.Dispose()
}
Write-Host "wygenerowano $n plikow w $Out"
