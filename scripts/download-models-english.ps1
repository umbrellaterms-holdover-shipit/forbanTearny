$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Set-Location $ProjectRoot
$Python = 'python' # Or full path to your embedded python.exe
$ModelDir = Join-Path $ProjectRoot 'apex-ignore/models'
New-Item -ItemType Directory -Force $ModelDir | Out-Null
function Run-Python {
    & $Python @args
    if ($LASTEXITCODE -ne 0) { throw "Python failed: $args" }
}
function Get-Asset($Url, $Path) {
    if ((Test-Path $Path) -and (Test-Path "$Path.complete")) { return }
    Write-Host "Downloading $Url"
    & curl.exe --fail --location --retry 3 --output "$Path.part" $Url
    if ($LASTEXITCODE -ne 0) { throw "Download failed: $Url" }
    Move-Item -Force "$Path.part" $Path
    New-Item -ItemType File -Force "$Path.complete" | Out-Null
}
Run-Python -m pip install '.[speech]' spacy huggingface_hub
# Use the official downloader to handle model-specific vocabularies and metadata.
# English-only models, plus the two large models that support English.
$WhisperModels = @('tiny.en','base.en','small.en','medium.en','large-v3','large-v3-turbo')
# Remove the last two entries if strictly English-only weights are required.
foreach ($Model in $WhisperModels) {
    $Destination = Join-Path $ModelDir "whisper-$Model-ct2"
    Write-Host "[Whisper] $Model"
    Run-Python -c 'import sys; from faster_whisper.utils import download_model; download_model(sys.argv[1], output_dir=sys.argv[2])' $Model $Destination
}
$VoskModels = @('vosk-model-small-en-us-0.15','vosk-model-en-us-0.22-lgraph','vosk-model-en-us-0.22','vosk-model-en-us-0.42-gigaspeech')
foreach ($Model in $VoskModels) {
    $Destination = Join-Path $ModelDir $Model
    if (Test-Path "$Destination.complete") { continue }
    $Zip = Join-Path $ModelDir "$Model.zip"
    Get-Asset "https://alphacephei.com/vosk/models/$Model.zip" $Zip
    Expand-Archive -Force -Path $Zip -DestinationPath $ModelDir
    if (!(Test-Path (Join-Path $Destination 'am/final.mdl'))) { throw "Incomplete Vosk extraction: $Model" }
    New-Item -ItemType File -Force "$Destination.complete" | Out-Null
    Remove-Item $Zip, "$Zip.complete"
}
$KokoroBase = 'https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.1'
foreach ($File in @('kokoro-v1.0.onnx','kokoro-v1.0.fp16.onnx','kokoro-v1.0.int8.onnx','voices-v1.0.bin')) {
    Get-Asset "$KokoroBase/$File" (Join-Path $ModelDir $File)
}
foreach ($Quality in @('low','medium','high')) {
    $Name = "en_US-lessac-$Quality.onnx"
    $Base = "https://huggingface.co/rhasspy/piper-voices/resolve/v1.0.0/en/en_US/lessac/$Quality"
    foreach ($File in @($Name,"$Name.json")) {
        Get-Asset "$Base/$File" (Join-Path $ModelDir $File)
    }
}
foreach ($Model in @('en_core_web_sm','en_core_web_md','en_core_web_lg','en_core_web_trf')) {
    & $Python -c 'import sys, spacy; spacy.load(sys.argv[1])' $Model
    if ($LASTEXITCODE -ne 0) { Run-Python -m spacy download $Model }
    Run-Python -c 'import sys, spacy; spacy.load(sys.argv[1])' $Model
}
Write-Host 'Model setup complete.' -ForegroundColor Green
