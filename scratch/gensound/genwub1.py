from chirpgen import ChirpTimeline
import math

if __name__ == "__main__":
    timeline = ChirpTimeline()

    # Voice 1: Continuous 3-part chirp sequence starting at t = 0.0s
    target_duration_minutes = 33.5
    target_duration_seconds = 60*target_duration_minutes
    individual_duration = 0.4
    num_repetitions = int(math.ceil(target_duration_seconds/individual_duration))
    hi = 90
    lo = 60
    second_wave_offset = 0.09
    voice_1 = [
        {
            "f_start": hi,
            "f_end": lo,
            "duration": individual_duration,
            "amp_start": 0.5,
            "amp_end": 0.5,
        }
        for _ in range(num_repetitions)
    ]
    
    timeline.add_chained_sequence(voice_1, start_time_sec=0)
    
    voice_1 = [
        {
            "f_start": lo,
            "f_end": hi,
            "duration": individual_duration,
            "amp_start": 0.5,
            "amp_end": 0.5,
        }
        for _ in range(num_repetitions)
    ]
    timeline.add_chained_sequence(voice_1, start_time_sec=second_wave_offset)

    # Export to WAV and play through default audio driver
    filename = f"wub{hi}wub{lo}_{round(second_wave_offset*1000)}.wav"
    timeline.export(filename)
    print("Wrote to:", filename)
    #timeline.play()
