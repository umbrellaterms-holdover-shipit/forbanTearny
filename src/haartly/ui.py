import pygame

class Slider:
    """
    A custom UI slider built from geometric primitives.
    Maps screen pixel coordinates directly to mathematical parameter domains.
    """
    def __init__(self, x: int, y: int, width: int, height: int, 
                 min_val: float, max_val: float, initial_val: float, 
                 label: str = ""):
        self.rect = pygame.Rect(x, y, width, height)
        self.min_val = min_val
        self.max_val = max_val
        self.value = initial_val
        self.label = label
        
        # Style configurations (RGB colors)
        self.track_color = (70, 70, 80)
        self.handle_color = (200, 200, 220)
        self.handle_active_color = (0, 150, 255)
        self.text_color = (220, 220, 220)
        
        # Dimensions of the draggable slider handle
        self.handle_width = 12
        self.handle_rect = pygame.Rect(0, y, self.handle_width, height)
        
        self.is_dragging = False
        self.font = pygame.font.SysFont(None, 20) if pygame.font.get_init() else None
        
        # Initialize handle position based on initial value
        self._update_handle_from_value()

    def _update_handle_from_value(self) -> None:
        """Positions the handle on screen based on the current math value."""
        val_range = self.max_val - self.min_val
        if val_range == 0:
            pct = 0.0
        else:
            pct = (self.value - self.min_val) / val_range
            
        # Center the handle horizontally over the calculated pixel position
        track_usable_width = self.rect.width - self.handle_width
        self.handle_rect.x = self.rect.x + int(pct * track_usable_width)

    def _update_value_from_handle(self) -> None:
        """Calculates the mathematical value based on the current handle position."""
        track_usable_width = self.rect.width - self.handle_width
        if track_usable_width == 0:
            pct = 0.0
        else:
            pct = (self.handle_rect.x - self.rect.x) / track_usable_width
            
        self.value = self.min_val + pct * (self.max_val - self.min_val)

    def handle_event(self, event: pygame.event.Event) -> bool:
        """
        Processes mouse interaction. 
        Returns True if the slider value changed during this frame.
        """
        changed = False
        
        if event.type == pygame.MOUSEBUTTONDOWN:
            if event.button == 1:  # Left click
                # Check if user clicked directly on the handle or the track
                if self.handle_rect.collidepoint(event.pos) or self.rect.collidepoint(event.pos):
                    self.is_dragging = True
                    # Snap handle to current mouse click coordinate immediately
                    track_usable_width = self.rect.width - self.handle_width
                    new_x = event.pos[0] - self.handle_width // 2
                    self.handle_rect.x = max(self.rect.x, min(new_x, self.rect.x + track_usable_width))
                    self._update_value_from_handle()
                    changed = True
                    
        elif event.type == pygame.MOUSEBUTTONUP:
            if event.button == 1:
                self.is_dragging = False
                
        elif event.type == pygame.MOUSEMOTION:
            if self.is_dragging:
                track_usable_width = self.rect.width - self.handle_width
                new_x = event.pos[0] - self.handle_width // 2
                # Clamp the handle strictly within the track boundaries
                self.handle_rect.x = max(self.rect.x, min(new_x, self.rect.x + track_usable_width))
                self._update_value_from_handle()
                changed = True
                
        return changed

    def draw(self, surface: pygame.Surface) -> None:
        """Renders the slider background track, foreground handle, and text data label."""
        # Draw the main track
        pygame.draw.rect(surface, self.track_color, self.rect, border_radius=3)
        
        # Draw the handle (change color if actively dragging)
        color = self.handle_active_color if self.is_dragging else self.handle_color
        pygame.draw.rect(surface, color, self.handle_rect, border_radius=3)
        
        # Render the text readout label if the font system is alive
        if self.font:
            display_text = f"{self.label}: {self.value:.2f}"
            text_surface = self.font.render(display_text, True, self.text_color)
            # Position text slightly above the slider track
            surface.blit(text_surface, (self.rect.x, self.rect.y - 18))