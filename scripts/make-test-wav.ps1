Add-Type -AssemblyName System.Speech
$s = New-Object System.Speech.Synthesis.SpeechSynthesizer
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
$s.SetOutputToWaveFile("$PSScriptRoot\..\test-speech.wav", $fmt)
$s.Speak("Lets go over the updates. I have finished the offline speech module, and the speaker labels work.")
$s.Dispose()
