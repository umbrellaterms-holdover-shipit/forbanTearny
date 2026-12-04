import pygame
import numpy as np

class AudioEngine:
    """
    Manages the PyGame mixer lifecycle and real-time audio streaming.
    Queues raw NumPy arrays into PCM sound card buffers.
    """
    def __init__(self, sample_rate: int = 44100, chunk_size: int = 1024):
        self.sample_rate = sample_rate
        self.chunk_size = chunk_size
        self.channel = None
        self.is_running = False
        
        # Audio hardware initialization
        # -16 depth specifies signed 16-bit PCM integer samples
        pygame.mixer.pre_init(frequency=self.sample_rate, size=-16, channels=2, buffer=self.chunk_size)
        if not pygame.mixer.get_init():
            pygame.mixer.init()
            
        # Bind to a dedicated hardware execution channel
        self.channel = pygame.mixer.Channel(0)

    def start(self, model) -> None:
        """Prime the hardware queue with the first structural audio chunks."""
        self.is_running = True
        
        # Generate the first two chunks to fill both the active and standby positions
        initial_chunk_1 = model.generate_stereo_audio_chunk(self.chunk_size)
        initial_chunk_2 = model.generate_stereo_audio_chunk(self.chunk_size)
        
        sound_1 = pygame.sndarray.make_sound(initial_chunk_1)
        sound_2 = pygame.sndarray.make_sound(initial_chunk_2)
        
        # Play the first chunk, and immediately queue the second inline
        self.channel.play(sound_1)
        self.channel.queue(sound_2)

    def update(self, model) -> None:
        """
        Monitors the hardware queue state during the application event loop.
        Feeds a new audio chunk whenever the standby slot becomes vacant.
        """
        if not self.is_running:
            return

        # If get_queue() returns None, the standby slot has moved into active playback.
        # We must immediately synthesize and queue the next chunk to prevent an underrun.
        if self.channel.get_queue() is None:
            audio_data = model.generate_stereo_audio_chunk(self.chunk_size)
            next_sound = pygame.sndarray.make_sound(audio_data)
            self.channel.queue(next_sound)

    def stop(self) -> None:
        """Halts playback and releases channel locks safely."""
        self.is_running = False
        if self.channel:
            self.channel.stop()