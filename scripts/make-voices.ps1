Add-Type -AssemblyName System.Speech
$s = New-Object System.Speech.Synthesis.SpeechSynthesizer
$names = @($s.GetInstalledVoices() | Where-Object { $_.Enabled } | ForEach-Object { $_.VoiceInfo.Name })
Write-Output ("installed voices: " + ($names -join "; "))
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
if ($names.Count -ge 1) {
  $s.SelectVoice($names[0]); $s.SetOutputToWaveFile("$PSScriptRoot\..\voiceA.wav", $fmt)
  $s.Speak("The quarterly numbers look good and the team is on schedule.")
}
if ($names.Count -ge 2) {
  $s.SelectVoice($names[1]); $s.SetOutputToWaveFile("$PSScriptRoot\..\voiceB.wav", $fmt)
  $s.Speak("We should review the deployment plan before Friday afternoon.")
}
$s.Dispose()
