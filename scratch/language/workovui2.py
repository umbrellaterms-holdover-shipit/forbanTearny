from forbantearny.config import resource_path
import pygame
import yaml
import math
import sys
import random
if __package__:
    from .workov import VocabularyTransitionModel
else:
    from workov import VocabularyTransitionModel

STOP_WORDS = {
    "is", "are", "and", "the", "to", "of", "a", "in", "that", "it", 
    "with", "as", "for", "on", "was", "at", "by", "an", "be", "this", 
    "or", "but", "not", "what", "all", "were", "when", "we", "there", 
    "can", "if", "your", "from", "which", "so", "then", "have", "has"
}

class WordEngine:
    def __init__(self, config_path):
        with open(config_path, 'r') as f:
            self.config = yaml.safe_load(f)
            
        self.model = VocabularyTransitionModel.get_or_build(
            html_filepath=self.config.get('html_filepath', str(resource_path('runtime') / 'user_messages.html')),
            base_cache_path=self.config.get('cache_path', str(resource_path('runtime') / 'vocab_model'))
        )
        self.bucket = []
        seeds = self.config.get('seed_words', ['the'])
        self.replenish_bucket(seeds[0])

    def get_mixed_predictions(self, predictions, lower_pct=0.25, upper_pct=0.75):
        """Samples from the top 10 to ensure transition words, plus the middle percentile."""
        n = len(predictions)
        if n < 4:
            return [word for word, prob in predictions]
            
        # Heavily sample the top 10 for structural words
        top_tier = [word for word, prob in predictions[:10]]
        selected_top = random.sample(top_tier, min(3, len(top_tier)))
        
        # Grab the middle percentile for variety
        start_idx = int(n * lower_pct)
        end_idx = int(n * upper_pct)
        middle_tier = [word for word, prob in predictions[start_idx:end_idx]]
        
        return list(set(selected_top + middle_tier))

    def get_stop_word_predictions(self, seed_word, limit=20):
        """Retrieves only transition/stop words for the Phase 2 sidebar."""
        preds = self.model.get_next_word_probabilities(seed_word)
        results = []
        for w, p in preds:
            if w in STOP_WORDS:
                results.append(w)
                if len(results) >= limit: 
                    break
        return results

    def replenish_bucket(self, seed_word):
        current_seed = seed_word
        while len(self.bucket) < 120:
            predictions = self.model.get_next_word_probabilities(current_seed)
            if not predictions:
                break 
                
            sliced_words = self.get_mixed_predictions(predictions)
            if not sliced_words:
                break
                
            for word in sliced_words:
                if word not in self.bucket and len(self.bucket) < 120:
                    self.bucket.append(word)
            
            current_seed = sliced_words[len(sliced_words) // 2]
            
    def pop_word(self):
        if not self.bucket:
            return "NULL"
        return self.bucket.pop(0)


class GameState:
    def __init__(self):
        self.camera_x = 0.0
        self.camera_y = 0.0
        self.phase = 1
        
        self.placed_words = [] 
        self.connections = []  
        self.current_sentence = []
        
        self.selected_node_idx = None
        self.reachable_nodes = [] 
        self.sidebar_suggestions = []
        
        self.current_path_color = self.random_color(min_val=150)

    def random_color(self, min_val=100):
        return (random.randint(min_val, 255), random.randint(min_val, 255), random.randint(min_val, 255))

    def add_word(self, text, x, y, font):
        """Adds a word, sizing the circle dynamically based on the rendered text width."""
        text_surf = font.render(text, True, (0, 0, 0))
        radius = max(30, (text_surf.get_width() // 2) + 12)
        
        self.placed_words.append({
            'text': text,
            'x': x,
            'y': y,
            'radius': radius,
            'color': self.random_color()
        })
        return len(self.placed_words) - 1

    def spawn_sidebar_node(self, text, font):
        """Automatically places and connects a sidebar transition word."""
        if self.selected_node_idx is None: 
            return
            
        parent = self.placed_words[self.selected_node_idx]
        
        # Calculate a random orbit position to avoid snapping exactly on top of parent
        angle = random.uniform(0, math.pi * 2)
        dist = parent['radius'] + 60
        x = parent['x'] + math.cos(angle) * dist
        y = parent['y'] + math.sin(angle) * dist
        
        new_idx = self.add_word(text, x, y, font)
        
        # Connect to graph and advance state
        self.connections.append((self.selected_node_idx, new_idx, self.current_path_color))
        self.selected_node_idx = new_idx
        self.current_sentence.append(text)
        self.calculate_reachable_nodes()

    def reset_sentence(self):
        self.current_sentence = []
        self.selected_node_idx = None
        self.sidebar_suggestions = []
        self.current_path_color = self.random_color(min_val=150) # New color for the next sentence

    def get_closest_node_to_point(self, x, y):
        if not self.placed_words:
            return None
        distances = [(math.dist((x, y), (w['x'], w['y'])), i) for i, w in enumerate(self.placed_words)]
        distances.sort(key=lambda d: d[0])
        return distances[0][1]

    def check_line_circle_collision(self, p1, p2, c, r):
        dx = p2[0] - p1[0]
        dy = p2[1] - p1[1]
        length_sq = dx*dx + dy*dy
        
        if length_sq == 0:
            return math.dist(p1, c) < r
            
        t = max(0, min(1, ((c[0] - p1[0]) * dx + (c[1] - p1[1]) * dy) / length_sq))
        closest_x = p1[0] + t * dx
        closest_y = p1[1] + t * dy
        
        return math.dist((closest_x, closest_y), c) < r

    def calculate_reachable_nodes(self):
        if self.selected_node_idx is None:
            self.reachable_nodes = []
            return
            
        selected = self.placed_words[self.selected_node_idx]
        p1 = (selected['x'], selected['y'])
        candidates = []
        
        for i, target in enumerate(self.placed_words):
            if i == self.selected_node_idx: 
                continue
                
            p2 = (target['x'], target['y'])
            collision = False
            
            for j, obstacle in enumerate(self.placed_words):
                if j == self.selected_node_idx or j == i:
                    continue
                if self.check_line_circle_collision(p1, p2, (obstacle['x'], obstacle['y']), obstacle['radius']):
                    collision = True
                    break
                    
            if not collision:
                candidates.append((math.dist(p1, p2), i))
                
        candidates.sort(key=lambda x: x[0])
        self.reachable_nodes = [c[1] for c in candidates[:3]]


class CanvasView:
    def __init__(self, width=1280, height=720):
        pygame.init()
        self.screen = pygame.display.set_mode((width, height))
        pygame.display.set_caption("Text Constellation")
        self.font = pygame.font.SysFont('consolas', 16)
        self.ui_font = pygame.font.SysFont('consolas', 18, bold=True)
        self.width = width
        self.height = height

    def world_to_screen(self, x, y, state):
        return (int(x - state.camera_x), int(y - state.camera_y))

    def screen_to_world(self, x, y, state):
        return (x + state.camera_x, y + state.camera_y)

    def draw_dashed_line(self, surface, color, start_pos, end_pos, width=2, dash_length=10):
        x1, y1 = start_pos
        x2, y2 = end_pos
        dl = math.hypot(x2 - x1, y2 - y1)
        if dl == 0: return
        
        dashes = int(dl / dash_length)
        for i in range(dashes):
            if i % 2 == 0:
                p1 = (x1 + (x2 - x1) * i / dashes, y1 + (y2 - y1) * i / dashes)
                p2 = (x1 + (x2 - x1) * (i + 1) / dashes, y1 + (y2 - y1) * (i + 1) / dashes)
                pygame.draw.line(surface, color, p1, p2, width)

    def draw_text(self, text, pos, font, color=(255, 255, 255)):
        text_surf = font.render(text, True, color)
        self.screen.blit(text_surf, pos)

    def draw_button(self, text, rect, color=(80, 80, 80)):
        pygame.draw.rect(self.screen, color, rect)
        pygame.draw.rect(self.screen, (200, 200, 200), rect, 2)
        text_surf = self.ui_font.render(text, True, (255, 255, 255))
        self.screen.blit(text_surf, (rect.x + 10, rect.y + 10))

    def render(self, state, mouse_screen_pos):
        self.screen.fill((20, 20, 20))
        ui_rects = {} # Return dict of interactive UI rectangles mapped to actions
        
        # 1. Draw established connections
        for idx1, idx2, color in state.connections:
            w1, w2 = state.placed_words[idx1], state.placed_words[idx2]
            p1 = self.world_to_screen(w1['x'], w1['y'], state)
            p2 = self.world_to_screen(w2['x'], w2['y'], state)
            pygame.draw.line(self.screen, color, p1, p2, 4)

        # 2. Draw Phase 2 interactions
        if state.phase == 2 and state.selected_node_idx is not None:
            sel_node = state.placed_words[state.selected_node_idx]
            p1_screen = self.world_to_screen(sel_node['x'], sel_node['y'], state)
            
            # Hover logic - ignore if mouse is over the sidebar
            hover_idx = None
            if mouse_screen_pos[0] < self.width - 200: 
                mouse_world = self.screen_to_world(*mouse_screen_pos, state)
                for i, w in enumerate(state.placed_words):
                    if math.dist(mouse_world, (w['x'], w['y'])) < w['radius']:
                        hover_idx = i
                        break
            
            if hover_idx is not None and hover_idx != state.selected_node_idx:
                target = state.placed_words[hover_idx]
                p2_screen = self.world_to_screen(target['x'], target['y'], state)
                
                collision = False
                for j, obs in enumerate(state.placed_words):
                    if j in (state.selected_node_idx, hover_idx): continue
                    if state.check_line_circle_collision(
                        (sel_node['x'], sel_node['y']), 
                        (target['x'], target['y']), 
                        (obs['x'], obs['y']), 
                        obs['radius']
                    ):
                        collision = True
                        break
                        
                line_color = (255, 50, 50) if collision else state.current_path_color
                pygame.draw.line(self.screen, line_color, p1_screen, p2_screen, 2)

            for reach_idx in state.reachable_nodes:
                if reach_idx != hover_idx: 
                    target = state.placed_words[reach_idx]
                    p2_screen = self.world_to_screen(target['x'], target['y'], state)
                    self.draw_dashed_line(self.screen, (100, 100, 100), p1_screen, p2_screen)

        # 3. Draw Words
        for i, word_data in enumerate(state.placed_words):
            pos = self.world_to_screen(word_data['x'], word_data['y'], state)
            
            if state.phase == 2 and i == state.selected_node_idx:
                pygame.draw.circle(self.screen, (255, 255, 255), pos, word_data['radius'] + 4)
                
            pygame.draw.circle(self.screen, word_data['color'], pos, word_data['radius'])
            
            text_surf = self.font.render(word_data['text'], True, (0, 0, 0))
            text_rect = text_surf.get_rect(center=pos)
            self.screen.blit(text_surf, text_rect)

        # 4. Draw HUD / UI
        if state.phase == 1:
            btn_next = pygame.Rect(self.width - 200, self.height - 60, 180, 40)
            self.draw_button("Next Phase ->", btn_next)
            ui_rects['btn_next'] = btn_next
            
        elif state.phase == 2:
            # Main Buttons
            btn_prev = pygame.Rect(20, self.height - 60, 140, 40)
            btn_append = pygame.Rect(self.width // 2 - 100, self.height - 60, 200, 40)
            self.draw_button("<- Phase 1", btn_prev)
            self.draw_button("Append Sentence", btn_append)
            ui_rects['btn_prev'] = btn_prev
            ui_rects['btn_append'] = btn_append
            
            # Sentence Bar (Dark background to read over graph)
            if state.current_sentence:
                sentence_str = " ".join(state.current_sentence)
                sent_surf = self.ui_font.render(sentence_str, True, (255, 255, 255))
                sent_bg = pygame.Rect(20, self.height - 110, sent_surf.get_width() + 20, 34)
                pygame.draw.rect(self.screen, (30, 30, 30), sent_bg)
                pygame.draw.rect(self.screen, (100, 100, 100), sent_bg, 1)
                self.screen.blit(sent_surf, (30, self.height - 105))

            # Stop-Word Sidebar
            sidebar_rect = pygame.Rect(self.width - 200, 0, 200, self.height)
            pygame.draw.rect(self.screen, (40, 40, 40), sidebar_rect)
            pygame.draw.line(self.screen, (100, 100, 100), (self.width - 200, 0), (self.width - 200, self.height), 2)
            self.draw_text("Bindings", (self.width - 180, 20), self.ui_font)

            y_offset = 60
            for i, word in enumerate(state.sidebar_suggestions):
                word_rect = pygame.Rect(self.width - 190, y_offset, 180, 30)
                pygame.draw.rect(self.screen, (60, 60, 60), word_rect)
                self.draw_text(word, (self.width - 180, y_offset + 6), self.font)
                ui_rects[f'sidebar_{i}'] = (word_rect, word)
                y_offset += 35

        pygame.display.flip()
        return ui_rects


def main():
    engine = WordEngine(str(resource_path('runtime') / 'workov.yaml'))
    state = GameState()
    view = CanvasView()
    clock = pygame.time.Clock()

    running = True
    active_ui = {}
    
    while running:
        mouse_pos = pygame.mouse.get_pos()
        
        for event in pygame.event.get():
            if event.type == pygame.QUIT:
                running = False
                
            # Trackpad and Mouse Wheel Scrolling
            elif event.type == pygame.MOUSEWHEEL:
                # event.x is horizontal, event.y is vertical
                # Pygame maps these logically to wheel turns and 2-finger trackpad slides
                state.camera_x -= event.x * 15
                state.camera_y -= event.y * 15

            # Middle-Click Panning
            elif event.type == pygame.MOUSEMOTION:
                if event.buttons[1]: 
                    state.camera_x -= event.rel[0]
                    state.camera_y -= event.rel[1]
                    
            elif event.type == pygame.MOUSEBUTTONDOWN:
                if event.button == 1: 
                    
                    # 1. Check UI Interactions first
                    ui_clicked = False
                    
                    if state.phase == 1 and 'btn_next' in active_ui and active_ui['btn_next'].collidepoint(mouse_pos):
                        state.phase = 2
                        state.reset_sentence()
                        ui_clicked = True
                        
                    elif state.phase == 2:
                        if 'btn_prev' in active_ui and active_ui['btn_prev'].collidepoint(mouse_pos):
                            state.phase = 1
                            ui_clicked = True
                            
                        elif 'btn_append' in active_ui and active_ui['btn_append'].collidepoint(mouse_pos):
                            if state.current_sentence:
                                with open(str(resource_path('runtime') / 'output.txt'), 'a') as f:
                                    f.write(" ".join(state.current_sentence) + "\n")
                                state.reset_sentence()
                            ui_clicked = True
                            
                        # Check Sidebar clicks
                        for key, data in active_ui.items():
                            if key.startswith('sidebar_'):
                                rect, word = data
                                if rect.collidepoint(mouse_pos):
                                    state.spawn_sidebar_node(word, view.font)
                                    state.sidebar_suggestions = engine.get_stop_word_predictions(word)
                                    ui_clicked = True
                                    break

                    if ui_clicked:
                        continue 

                    # 2. Check World Interactions
                    world_x, world_y = view.screen_to_world(*mouse_pos, state)
                    
                    if state.phase == 1:
                        new_word = engine.pop_word()
                        state.add_word(new_word, world_x, world_y, view.font)
                        
                        if len(engine.bucket) < 20:
                            closest_idx = state.get_closest_node_to_point(world_x, world_y)
                            seed = state.placed_words[closest_idx]['text'] if closest_idx is not None else new_word
                            engine.replenish_bucket(seed)
                            
                    elif state.phase == 2:
                        # Ignore clicks if they fall over the sidebar area
                        if mouse_pos[0] >= view.width - 200:
                            continue
                            
                        clicked_idx = None
                        for i, w in enumerate(state.placed_words):
                            if math.dist((world_x, world_y), (w['x'], w['y'])) < w['radius']:
                                clicked_idx = i
                                break
                                
                        if clicked_idx is not None:
                            if state.selected_node_idx is None:
                                # First node in sentence
                                state.selected_node_idx = clicked_idx
                                clicked_word = state.placed_words[clicked_idx]['text']
                                state.current_sentence.append(clicked_word)
                                state.calculate_reachable_nodes()
                                state.sidebar_suggestions = engine.get_stop_word_predictions(clicked_word)
                            else:
                                if clicked_idx in state.reachable_nodes:
                                    # Connect to existing node
                                    state.connections.append((state.selected_node_idx, clicked_idx, state.current_path_color))
                                    clicked_word = state.placed_words[clicked_idx]['text']
                                    state.current_sentence.append(clicked_word)
                                    
                                    state.selected_node_idx = clicked_idx
                                    state.calculate_reachable_nodes()
                                    state.sidebar_suggestions = engine.get_stop_word_predictions(clicked_word)
                                else:
                                    # Clicked a node that isn't reachable; reset selection to it as a new start
                                    state.selected_node_idx = clicked_idx
                                    state.calculate_reachable_nodes()
                                    state.sidebar_suggestions = engine.get_stop_word_predictions(state.placed_words[clicked_idx]['text'])

        # Keyboard Panning
        keys = pygame.key.get_pressed()
        scroll_speed = 8
        if keys[pygame.K_LEFT] or keys[pygame.K_a]: state.camera_x -= scroll_speed
        if keys[pygame.K_RIGHT] or keys[pygame.K_d]: state.camera_x += scroll_speed
        if keys[pygame.K_UP] or keys[pygame.K_w]: state.camera_y -= scroll_speed
        if keys[pygame.K_DOWN] or keys[pygame.K_s]: state.camera_y += scroll_speed

        # Render and capture active UI hitboxes
        active_ui = view.render(state, mouse_pos)
        clock.tick(60)

    pygame.quit()
    sys.exit()

if __name__ == "__main__":
    main()
