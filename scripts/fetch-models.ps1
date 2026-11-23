# Downloads every binary the build needs that is gitignored:
#   app/libs/sherpa-onnx-2.0.1.aar
#   app/src/main/assets/models/**  (Shruti Odia pack + Silero VAD + TitaNet)
#
# Usage:  powershell -ExecutionPolicy Bypass -File scripts/fetch-models.ps1
$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$release = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

$specs = @(
    @{ url = "$release/v2.0.1/sherpa-onnx-2.0.1.aar";                          dest = "app/libs/sherpa-onnx-2.0.1.aar" },
    @{ urls = @(
        "$release/asr-models/sherpa-onnx-shruti-odia.tar.bz2",
        "$release/asr-models/shruti-odia.tar.bz2",
        "$release/asr-models/sherpa-onnx-shruti.tar.bz2"
    ); dest = "downloads/shruti-odia.tar.bz2" },
    @{ url = "$release/asr-models/silero_vad.onnx";                              dest = "app/src/main/assets/models/silero_vad.onnx" },
    @{ url = "$release/speaker-recongition-models/nemo_en_titanet_small.onnx";    dest = "app/src/main/assets/models/nemo_en_titanet_small.onnx" }
)

New-Item -ItemType Directory -Force -Path "$root/app/libs", "$root/app/src/main/assets/models/shruti-odia", "$root/downloads" | Out-Null

function Fetch($spec) {
    $dest = $spec.dest
    $path = Join-Path $root $dest
    if (Test-Path $path) { Write-Host "skip (exists): $dest"; return }
    $urls = @($spec.url) + @($spec.urls) | Where-Object { $_ }
    foreach ($url in $urls) {
        try {
            Write-Host "fetch: $url"
            Invoke-WebRequest -Uri $url -OutFile $path
            return
        } catch {
            Write-Host "  failed: $($_.Exception.Message)"
        }
    }
    throw "Could not download $dest. Check https://github.com/k2-fsa/sherpa-onnx/releases for the current asset name and place the files manually under app/src/main/assets/models/."
}

$specs | ForEach-Object { Fetch $_ }

# Shruti Odia pack ships as a tar.bz2; extract the five files into assets.
$shrutiTar = "$root/downloads/shruti-odia.tar.bz2"
if (-not (Test-Path "$root/app/src/main/assets/models/shruti-odia/encode.onnx")) {
    Write-Host "extracting Shruti Odia pack..."
    tar -xjf $shrutiTar -C "$root/downloads"
    $extracted = Get-ChildItem "$root/downloads" -Recurse -Filter "encode.onnx" | Select-Object -First 1
    if ($extracted) {
        Copy-Item (Join-Path $extracted.DirectoryName "*") "$root/app/src/main/assets/models/shruti-odia/" -Recurse -Force
    } else {
        throw "encode.onnx not found inside $shrutiTar"
    }
}

Write-Host "Done. Models are in place; run ./gradlew assembleDebug."
