# TTS (Windows SAPI, polski glos Paulina Desktop) do ROZWOJOWEGO pomiaru poprawek/usuniec z mowy (tools/edits-eval). Wynik poza repo: C:\Gry\BioOS-eval\edits-eval\wav\<id>.wav
param([string]$Out = "C:\Gry\BioOS-eval\edits-eval\wav", [string]$Phrases = "$PSScriptRoot\phrases.tsv")
Add-Type -AssemblyName System.Speech
New-Item -ItemType Directory -Force $Out | Out-Null
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$s = New-Object System.Speech.Synthesis.SpeechSynthesizer
$s.SelectVoice("Microsoft Paulina Desktop")
foreach ($r in (Import-Csv -Delimiter "`t" -Encoding UTF8 $Phrases)) {
    $s.SetOutputToWaveFile((Join-Path $Out ($r.id + ".wav")), $fmt); $s.Speak($r.say); $s.SetOutputToNull()
}
$s.Dispose(); Write-Host "gotowe"
