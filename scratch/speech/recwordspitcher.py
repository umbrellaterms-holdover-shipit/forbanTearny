from forbantearny.config import resource_path
import os
import shutil
if __package__:
    from .filepitcher import modify_pitch_and_timbre_wave
else:
    from filepitcher import modify_pitch_and_timbre_wave


def process_recwords(
    recwords_dir=str(resource_path('runtime') / 'recwords'),
    processed_subdir="_processed",
    pitch_shift_semitones=2.12,
    formant_shift_factor=0.91,
    hp_cutoff=259.0,
):
    processed_dir = os.path.join(recwords_dir, processed_subdir)
    os.makedirs(processed_dir, exist_ok=True)

    # Get all WAV files currently in the directory (excluding subdirectories)
    wav_files = [
        f
        for f in os.listdir(recwords_dir)
        if f.lower().endswith(".wav")
        and os.path.isfile(os.path.join(recwords_dir, f))
    ]

    if not wav_files:
        print(f"No WAV files found in '{recwords_dir}'.")
        return

    print(
        f"Found {len(wav_files)} file(s) in '{recwords_dir}'. Starting batch pitching...\n"
    )

    for filename in wav_files:
        original_path = os.path.join(recwords_dir, filename)
        moved_path = os.path.join(processed_dir, filename)

        # 1. Move original file into the _processed directory
        shutil.move(original_path, moved_path)

        # 2. Process moved original and output back to the original filename location
        try:
            modify_pitch_and_timbre_wave(
                audio_path=moved_path,
                output_path=original_path,
                pitch_shift_semitones=pitch_shift_semitones,
                formant_shift_factor=formant_shift_factor,
                hp_cutoff=hp_cutoff,
            )
            print(f"Processed: '{filename}' -> Moved original to '{processed_subdir}/'")
        except Exception as e:
            print(f"Error processing '{filename}': {e}")
            # Restore original file back to root directory if pitching failed
            if os.path.exists(moved_path) and not os.path.exists(original_path):
                shutil.move(moved_path, original_path)


if __name__ == "__main__":
    process_recwords()
