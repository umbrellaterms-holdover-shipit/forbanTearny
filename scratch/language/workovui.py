from forbantearny.config import resource_path
import sys
import pygame
if __package__:
    from .workov import VocabularyTransitionModel  # Assumes previous script is saved as vocab_model.py
else:
    from workov import VocabularyTransitionModel  # Assumes previous script is saved as vocab_model.py

# --- Configuration ---
WINDOW_WIDTH = 1100
WINDOW_HEIGHT = 700
FPS = 60

# Layout Splits
TYPING_AREA_WIDTH = 700  # Left pane width
SIDEBAR_X = 720          # Right pane start position
SIDEBAR_WIDTH = 350

# Colors
BG_COLOR = (18, 18, 20)
TEXT_COLOR = (220, 225, 230)
DIM_TEXT_COLOR = (130, 135, 145)
CURSOR_COLOR = (100, 180, 255)
PANEL_BG = (28, 28, 34)
HIGHLIGHT_BG = (40, 42, 52)
ACCENT_COLOR = (100, 180, 255)
BAR_BG = (45, 48, 58)

class FixedCursorTypingApp:
    def __init__(self, model):
        pygame.init()
        pygame.font.init()

        self.screen = pygame.display.set_mode((WINDOW_WIDTH, WINDOW_HEIGHT))
        pygame.display.set_caption("Stationary Cursor Markov Flow")
        self.clock = pygame.time.Clock()

        # Fonts
        self.font_main = pygame.font.SysFont("Consolas", 24)
        self.font_ui = pygame.font.SysFont("Segoe UI", 18)
        self.font_small = pygame.font.SysFont("Segoe UI", 14)

        # Model & State
        self.model = model
        self.user_text = ""
        self.predictions = []
        
        # Cursor Fixed Anchor (Center of left pane)
        self.cursor_x = TYPING_AREA_WIDTH // 2
        self.cursor_y = WINDOW_HEIGHT // 2

        # Sidebar Scrolling State
        self.scroll_y = 0
        self.item_height = 36
        self.sidebar_rect = pygame.Rect(SIDEBAR_X, 20, SIDEBAR_WIDTH, WINDOW_HEIGHT - 40)

        # Enable PyGame Key Repeat (delay ms, interval ms)
        pygame.key.set_repeat(300, 35)
        self._update_predictions()

    def _update_predictions(self):
        """Re-query the transition model based on current text."""
        if self.user_text.strip():
            self.predictions = self.model.get_next_word_probabilities(self.user_text)
        else:
            self.predictions = []
        self.scroll_y = 0  # Reset scroll on text change

    def handle_event(self, event):
        if event.type == pygame.QUIT:
            return False

        elif event.type == pygame.KEYDOWN:
            if event.key == pygame.K_BACKSPACE:
                self.user_text = self.user_text[:-1]
                self._update_predictions()
            elif event.key == pygame.K_RETURN:
                self.user_text += "\n"
                self._update_predictions()
            elif event.key == pygame.K_TAB:
                # Tab auto-completes the top predicted word if available
                if self.predictions:
                    top_word, _ = self.predictions[0]
                    if self.user_text and not self.user_text.endswith(" "):
                        self.user_text += " "
                    self.user_text += top_word + " "
                    self._update_predictions()
            else:
                # Add typed character
                if event.unicode:
                    self.user_text += event.unicode
                    self._update_predictions()

        elif event.type == pygame.MOUSEBUTTONDOWN:
            # Mouse Wheel Scrolling for Sidebar
            if self.sidebar_rect.collidepoint(event.pos):
                if event.button == 4:  # Scroll Up
                    self.scroll_y = min(0, self.scroll_y + 30)
                elif event.button == 5:  # Scroll Down
                    max_scroll = -max(0, (len(self.predictions) * self.item_height) - self.sidebar_rect.height)
                    self.scroll_y = max(max_scroll, self.scroll_y - 30)

        return True

    def draw_typing_area(self):
        """Renders text flowing backwards and upward from a fixed central cursor point."""
        # Render Stationary Cursor
        cursor_rect = pygame.Rect(self.cursor_x, self.cursor_y, 3, self.font_main.get_height())
        pygame.draw.rect(self.screen, CURSOR_COLOR, cursor_rect)

        if not self.user_text:
            prompt_surface = self.font_main.render("Start typing...", True, DIM_TEXT_COLOR)
            self.screen.blit(prompt_surface, (self.cursor_x + 8, self.cursor_y))
            return

        # Split text into logical lines
        lines = self.user_text.split('\n')
        line_height = self.font_main.get_height() + 4

        # Layout lines backwards starting from the current (active) line
        current_y = self.cursor_y

        for i in range(len(lines) - 1, -1, -1):
            line_str = lines[i]
            
            if i == len(lines) - 1:
                # Active line: The rightmost end of this line is anchored AT the stationary cursor
                words = line_str.split(' ')
                # Break line into wrapped segments if it exceeds available left width
                wrapped_sublines = []
                current_subline = ""
                
                for word in words:
                    test_str = (current_subline + " " + word) if current_subline else word
                    if self.font_main.size(test_str)[0] > (self.cursor_x - 40) and current_subline:
                        wrapped_sublines.append(current_subline)
                        current_subline = word
                    else:
                        current_subline = test_str
                wrapped_sublines.append(current_subline)

                # Render wrapped sublines upward from the cursor
                for sub_idx in range(len(wrapped_sublines) - 1, -1, -1):
                    sub_text = wrapped_sublines[sub_idx]
                    text_width = self.font_main.size(sub_text)[0]
                    
                    # Align the right edge of the last subline exactly to the cursor
                    draw_x = self.cursor_x - text_width
                    
                    txt_surface = self.font_main.render(sub_text, True, TEXT_COLOR)
                    self.screen.blit(txt_surface, (draw_x, current_y))
                    current_y -= line_height
            else:
                # Historical lines: Render full width preceding lines above the active block
                txt_surface = self.font_main.render(line_str, True, DIM_TEXT_COLOR)
                text_width = txt_surface.get_width()
                draw_x = self.cursor_x - text_width
                
                self.screen.blit(txt_surface, (draw_x, current_y))
                current_y -= line_height

            # Don't draw off the top of the screen
            if current_y < -50:
                break

    def draw_sidebar(self):
        """Renders the scrollable next-word probability list on the right panel."""
        # Panel Background Clip Region
        pygame.draw.rect(self.screen, PANEL_BG, self.sidebar_rect, border_radius=8)

        # Header
        header_surface = self.font_ui.render("Next Word Probabilities", True, ACCENT_COLOR)
        self.screen.blit(header_surface, (SIDEBAR_X + 15, 30))

        # Divider line
        pygame.draw.line(self.screen, BAR_BG, (SIDEBAR_X + 15, 60), (SIDEBAR_X + SIDEBAR_WIDTH - 15, 60), 2)

        # List Clip Region
        list_clip_rect = pygame.Rect(SIDEBAR_X, 70, SIDEBAR_WIDTH, WINDOW_HEIGHT - 100)
        self.screen.set_clip(list_clip_rect)

        start_y = 70 + self.scroll_y

        if not self.predictions:
            no_data_txt = self.font_small.render("No predictions available.", True, DIM_TEXT_COLOR)
            self.screen.blit(no_data_txt, (SIDEBAR_X + 20, 85))
        else:
            for idx, (word, prob) in enumerate(self.predictions):
                item_y = start_y + (idx * self.item_height)

                # Skip rendering out-of-bounds items
                if item_y + self.item_height < 70 or item_y > WINDOW_HEIGHT - 30:
                    continue

                item_rect = pygame.Rect(SIDEBAR_X + 10, item_y, SIDEBAR_WIDTH - 20, self.item_height - 4)
                
                # Highlight top result
                if idx == 0:
                    pygame.draw.rect(self.screen, HIGHLIGHT_BG, item_rect, border_radius=4)

                # Word label
                word_surface = self.font_ui.render(word, True, TEXT_COLOR if idx == 0 else DIM_TEXT_COLOR)
                self.screen.blit(word_surface, (SIDEBAR_X + 20, item_y + 4))

                # Percentage Bar & Text
                pct_str = f"{prob * 100:.1f}%"
                pct_surface = self.font_small.render(pct_str, True, ACCENT_COLOR if idx == 0 else DIM_TEXT_COLOR)
                self.screen.blit(pct_surface, (SIDEBAR_X + SIDEBAR_WIDTH - 70, item_y + 6))

                # Mini progress bar
                bar_width = int(80 * prob)
                if bar_width > 0:
                    bar_rect = pygame.Rect(SIDEBAR_X + 160, item_y + 14, bar_width, 6)
                    pygame.draw.rect(self.screen, ACCENT_COLOR if idx == 0 else BAR_BG, bar_rect, border_radius=3)

        # Remove Clipping Mask
        self.screen.set_clip(None)

    def run(self):
        running = True
        while running:
            self.clock.tick(FPS)

            for event in pygame.event.get():
                running = self.handle_event(event)

            # Render
            self.screen.fill(BG_COLOR)
            self.draw_typing_area()
            self.draw_sidebar()

            pygame.display.flip()

        pygame.quit()
        sys.exit()


# --- Main Entry Point ---
if __name__ == "__main__":
    # Check for or build model cache
    model = VocabularyTransitionModel.get_or_build(
        html_filepath="uvar/ser_messages.html",
        base_cache_path=str(resource_path('runtime') / 'vocab_model')
    )

    # Launch PyGame GUI
    app = FixedCursorTypingApp(model)
    app.run()
