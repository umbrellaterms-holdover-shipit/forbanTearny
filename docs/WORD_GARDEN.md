# Word garden

Run from the project root after installing the package, or set `$env:PYTHONPATH = "src"` in PowerShell.

```powershell
python scratch/language/word_garden.py
```

- Enter: accept the displayed spelling as pronounceable.
- `s`: skip/reject. This weakens its character transitions, without banning any transition entirely.
- `r`: record for `RECORD_SECONDS` and accept. Speak when prompted. A recording failure does not add a decision.
- `q`: quit. Restart to resume from the saved decisions.

Settings at the top of the script control seed text, character context length (ORDER), acceptance boost, candidate length, random seed, recording duration and output folder. The default runtime folder is `apex-ignore/runtime/word-garden/`. `feedback.jsonl` contains the word, boolean acceptance and optional WAV filename. Recordings are never uploaded or included in the distributed source archive. For a clean run, choose a different OUTPUT folder; this also preserves old feedback. Only one process should write to a given output folder. A failed append after WAV creation may leave an orphan recording. A damaged JSONL entry fails explicitly rather than discarding earlier feedback.

The generator uses the same lowercase lexical extraction as the shared corpus tokenizer, restricting seeds to ASCII letters. It counts character transitions with start and end markers (inspired by the existing word-level Markov experiment, `scratch/language/workov.py`, not a replacement for it). Accepted spellings reinforce transitions by BOOST, and rejected spellings divide corresponding positive weights by 1 + rejection count. Previously judged words and seed words are excluded. A finite attempt limit prevents an infinite loop when the model cannot produce a novel candidate. Novel means unseen in this seed/feedback set, not necessarily absent from English dictionaries.

The first iteration deliberately learns from your explicit judgment, not from the waveform. The recordings are a paired dataset for later acoustic analysis. Even pressing `r` with silence counts as acceptance; there is no speech detector or pronunciation correctness classifier. Compare an untrained and trained run with the same RANDOM_SEED and separate output directories. Observe which prefixes, clusters and endings become more common; no guarantee of improving linguistic accuracy is implied.

Text-only mode uses only the standard library, no microphone or model downloads. Recording needs the shared audio dependencies and a working input device. Recording was tested with injected samples and real WAV I/O, not physical hardware.
