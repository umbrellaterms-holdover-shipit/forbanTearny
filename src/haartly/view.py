import pygame
import numpy as np

class WorkbenchView:
    """
    Handles graphic transformations and line drawing routines.
    Maps wave amplitude values to screen coordinate spaces.
    """
    def __init__(self):
        # Color definitions (RGB)
        self.bg_color = (15, 15, 20)
        self.grid_color = (30, 30, 40)
        self.composite_color = (255, 215, 0)      # Bright Gold
        self.playhead_color = (255, 60, 60)       # Warning Red
        
        # Muted colors for individual constituent wave layers
        self.layer_colors = [
            (80, 160, 240),   # Cyan-Blue
            (100, 200, 120),  # Sage Green
            (220, 120, 100),  # Coral
            (180, 120, 240)   # Lavender
        ]

    def _draw_grid(self, surface: pygame.Surface, rect: pygame.Rect) -> None:
        """Draws a static geometric background reference grid."""
        # Draw background panel
        pygame.draw.rect(surface, self.bg_color, rect)
        pygame.draw.rect(surface, self.grid_color, rect, width=1)
        
        # Horizontal center baseline (Zero amplitude state)
        center_y = rect.y + rect.height // 2
        pygame.draw.line(surface, (50, 50, 65), (rect.x, center_y), (rect.x + rect.width, center_y), 1)

        # Vertical grid subdivisions
        spacing_x = 80
        for x in range(rect.x + spacing_x, rect.x + rect.width, spacing_x):
            pygame.draw.line(surface, self.grid_color, (x, rect.y), (x, rect.y + rect.height), 1)
            
        # Horizontal grid subdivisions
        spacing_y = 40
        for y in range(rect.y + spacing_y, rect.y + rect.height, spacing_y):
            if y != center_y: # Skip baseline
                pygame.draw.line(surface, self.grid_color, (rect.x, y), (rect.x + rect.width, y), 1)

    def _convert_to_screen_points(self, x_array: np.ndarray, y_values: np.ndarray, rect: pygame.Rect) -> np.ndarray:
        """
        Transforms raw numeric models to pixel-space coordinates.
        Inverts the Y-axis since screen space coordinates increase downwards.
        """
        center_y = rect.y + rect.height // 2
        
        # Map values and clamp coordinates strictly within view panel ceiling/floor bounds
        screen_y = center_y - y_values
        screen_y = np.clip(screen_y, rect.y, rect.y + rect.height - 1)
        
        # Stack horizontal indices and calculated vertical indices into an (N, 2) array
        return np.column_stack((x_array + rect.x, screen_y)).astype(np.int32)

    def render(self, surface: pygame.Surface, canvas_rect: pygame.Rect, 
               individual_layers: list[np.ndarray], composite_layer: np.ndarray, 
               playhead_x: float) -> None:
        """
        Renders the entire viewport: grid, component waves, composite total, and playhead.
        """
        # 1. Background Grid Clear
        self._draw_grid(surface, canvas_rect)
        
        if canvas_rect.width <= 0 or canvas_rect.height <= 0:
            return

        x_array = np.arange(canvas_rect.width)

        # 2. Render Individual Muted Wave Elements
        for idx, y_values in enumerate(individual_layers):
            if len(y_values) == 0:
                continue
            
            points = self._convert_to_screen_points(x_array, y_values, canvas_rect)
            color = self.layer_colors[idx % len(self.layer_colors)]
            
            # Anti-aliased line plotting requiring sequences of contiguous coordinates
            pygame.draw.aalines(surface, color, False, points)

        # 3. Render Combined Master Output Wave
        if len(composite_layer) > 0:
            composite_points = self._convert_to_screen_points(x_array, composite_layer, canvas_rect)
            pygame.draw.aalines(surface, self.composite_color, False, composite_points)
            
            # Draw a second time with 1 pixel offset to simulate a bolder line weights 
            # since aalines lacks a native stroke width configuration.
            pygame.draw.aalines(surface, self.composite_color, False, composite_points + [0, 1])

        # 4. Draw Playhead Probe Line
        probe_x = int(canvas_rect.x + (playhead_x * canvas_rect.width))
        # Ensure line boundaries remain inside the box
        probe_x = max(canvas_rect.x, min(probe_x, canvas_rect.x + canvas_rect.width - 1))
        
        pygame.draw.line(
            surface, 
            self.playhead_color, 
            (probe_x, canvas_rect.y), 
            (probe_x, canvas_rect.y + canvas_rect.height), 
            2
        )