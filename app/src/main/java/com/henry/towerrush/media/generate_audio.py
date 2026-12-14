import math
import wave
import struct

def generate_chime(filename, notes, duration_per_note=0.15):
    sample_rate = 44100
    total_samples = int(sample_rate * (duration_per_note * len(notes) + 0.3))
    audio_data = [0.0] * total_samples

    # C major scale frequencies (C5, E5, G5, C6, etc.)
    note_freqs = {
        'C5': 523.25, 'D5': 587.33, 'E5': 659.25, 'F5': 698.46,
        'G5': 783.99, 'A5': 880.00, 'B5': 987.77, 'C6': 1046.50
    }

    for i, note_name in enumerate(notes):
        freq = note_freqs.get(note_name, 523.25)
        start_sample = int(i * duration_per_note * sample_rate)
        n_samples = int(sample_rate * 0.4) # tail

        for n in range(n_samples):
            t = n / sample_rate
            # Smooth piano/bell envelope, calm and soft (no harsh highs)
            envelope = math.exp(-5.0 * t) * min(1.0, t * 80)
            val = (math.sin(2 * math.pi * freq * t) * 0.7 +
                   math.sin(2 * math.pi * (freq * 2) * t) * 0.2 +
                   math.sin(2 * math.pi * (freq * 1.5) * t) * 0.1)
            idx = start_sample + n
            if idx < total_samples:
                audio_data[idx] += val * envelope

    max_val = max(abs(x) for x in audio_data) if audio_data else 1.0
    if max_val == 0: max_val = 1.0

    scaled_data = [int((x / max_val) * 32767) for x in audio_data]

    path = f"app/src/main/res/raw/{filename}"
    with wave.open(path, 'w') as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sample_rate)
        for sample in scaled_data:
            wf.writeframes(struct.pack('<h', max(-32768, min(32767, sample))))
    print(f"Generated {filename}")

# Variation 1: C5 -> E5 -> G5 -> C6 (Classic magical arp)
generate_chime("magic_event.wav", ['C5', 'E5', 'G5', 'C6'], 0.12)
# Variation 2 (stored as alternative if needed): G5 -> C6 -> E5 -> C5
# Variation 3: C5 -> G5 -> E5 -> C6
