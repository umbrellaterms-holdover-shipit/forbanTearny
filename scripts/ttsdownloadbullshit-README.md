# ttsdownloadbullshit.ps1

Downloads and installs the speech recognition (STT), speech synthesis (TTS), and English spaCy models used by forbanTearny, so applications can use local model assets without downloading them at runtime.

## Requirements

- Windows PowerShell or PowerShell with `curl.exe` available.
- A Python environment with pip and compatible project dependencies (Python 3.12 recommended for this project).
- A `pyproject.toml` defining the `stt` and `tts` extras.
- Internet access during setup.
- Approximately 30 GB of free disk space recommended for models and temporary files, plus space for Python dependencies.

## Usage

Activate the intended Python environment, then run from the project root:

```powershell
.\.venv\Scripts\Activate.ps1
.\scripts\ttsdownloadbullshit.ps1
```

The script searches upward from its own location until it finds `pyproject.toml`, then changes to that directory. Models are stored in the project-root `apex-ignore/models/` directory, regardless of where the script is located.

By default, it uses `python` from PATH. To target an embedded runtime or another interpreter, edit the variable near the top of the script:

```powershell
$Python = 'C:\path\to\python.exe'
```

The script installs the project non-editably, including its speech extras, along with spaCy and Hugging Face Hub:

```powershell
python -m pip install '.[speech]' spacy huggingface_hub
```

## Models

| Engine | Models downloaded | Approximate download size |
|---|---|---:|
| Faster-Whisper | tiny.en, base.en, small.en, medium.en, large-v3, large-v3-turbo | 6.9 GB |
| Vosk | small-en-us-0.15, en-us-0.22-lgraph, en-us-0.22, en-us-0.42-gigaspeech | 4.3 GB |
| Kokoro ONNX | FP32, FP16, INT8, shared voices-v1.0.bin | 0.6 GB |
| Piper | en_US-lessac low, medium, high, with JSON configuration files | 0.24 GB |
| spaCy | en_core_web_sm, en_core_web_md, en_core_web_lg, en_core_web_trf | 0.9 GB |
| **Total** | **20 model variants** | **~13 GB** |

Sizes are planning estimates, not measured downloads. Python dependencies, caches and extracted files can increase disk usage.

All selected models support English. Whisper large-v3 and large-v3-turbo are multilingual; remove those two entries from `$WhisperModels` if strictly English-only weights are required.

## Storage layout

```text
forbanTearny/
├── pyproject.toml
├── scripts/
│   └── ttsdownloadbullshit.ps1
└── apex-ignore/models/
    ├── whisper-tiny.en-ct2/
    ├── whisper-base.en-ct2/
    ├── whisper-small.en-ct2/
    ├── whisper-medium.en-ct2/
    ├── whisper-large-v3-ct2/
    ├── whisper-large-v3-turbo-ct2/
    ├── vosk-model-small-en-us-0.15/
    ├── vosk-model-en-us-0.22-lgraph/
    ├── vosk-model-en-us-0.22/
    ├── vosk-model-en-us-0.42-gigaspeech/
    ├── kokoro-v1.0.onnx
    ├── kokoro-v1.0.fp16.onnx
    ├── kokoro-v1.0.int8.onnx
    ├── voices-v1.0.bin
    ├── en_US-lessac-low.onnx
    ├── en_US-lessac-low.onnx.json
    ├── en_US-lessac-medium.onnx
    ├── en_US-lessac-medium.onnx.json
    ├── en_US-lessac-high.onnx
    └── en_US-lessac-high.onnx.json
```

Completion markers and Hugging Face download metadata are omitted from this tree. spaCy models are installed into the selected Python environment, **not** `apex-ignore/models/`.

## Offline usage

Configure your applications to load speech models from their local paths. For example, from the project root:

```python
from faster_whisper import WhisperModel
from vosk import Model
from kokoro_onnx import Kokoro
import spacy

whisper = WhisperModel("apex-ignore/models/whisper-small.en-ct2", device="cpu", compute_type="int8", local_files_only=True)
vosk = Model("apex-ignore/models/vosk-model-small-en-us-0.15")
kokoro = Kokoro("apex-ignore/models/kokoro-v1.0.int8.onnx", "apex-ignore/models/voices-v1.0.bin")
nlp = spacy.load("en_core_web_sm")
```

For distribution, include the Python runtime, installed dependencies (including spaCy model packages), and local speech assets. Check upstream model licenses before redistribution. The script prepares assets; it does not build a distributable or guarantee that every application is configured for offline operation.

## Rerunning and troubleshooting

The script can be rerun after a failed download:

- Direct downloads use `.part` temporary files and curl retries. Completed files receive `.complete` markers and are skipped on subsequent runs when both exist. Partial direct downloads are restarted, not resumed.
- Whisper uses Faster-Whisper's downloader and its local download metadata.
- Vosk archives are extracted, checked for `am/final.mdl`, and deleted after successful extraction. A directory completion marker prevents subsequent downloads.
- spaCy models are tested with `spacy.load()` and downloaded if loading fails; each model is then loaded again for verification.

If a completed asset is corrupt, delete its completion marker and rerun. For Vosk, remove the directory's adjacent `.complete` marker if the directory is missing or damaged. Markers are not cryptographic integrity checks.

If pip fails, verify that the selected interpreter is correct and that the project defines both speech extras. If a download returns HTTP 404, check the upstream model or release URL. The script stops on failures rather than continuing with incomplete assets.

## Upstream sources

- Faster-Whisper: https://github.com/SYSTRAN/faster-whisper
- Vosk: https://alphacephei.com/vosk/models
- Kokoro ONNX: https://github.com/thewh1teagle/kokoro-onnx
- Piper voices: https://huggingface.co/rhasspy/piper-voices
- spaCy English pipelines: https://spacy.io/models/en
