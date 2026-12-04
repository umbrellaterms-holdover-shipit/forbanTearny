import random
import sys
import pygame
import colorsys

# Initialize PyGame
pygame.init()


#Screen Setup
WIDTH, HEIGHT = 1500, 1000
screen_size = (WIDTH, HEIGHT)
screen = pygame.display.set_mode(screen_size, pygame.FULLSCREEN | pygame.SCALED)
pygame.display.set_caption("EMDRemember")

# Colors (R, G, B)
BLUE = (30, 60, 150)
WHITE = (255, 255, 255)
PINK = (255, 105, 180)
GREEN = (134, 245, 136)

#Dot Setup
dot_x = 300
dot_y = HEIGHT // 2
dot_radius = 45
dot_speed = 1.3

#Text Setup
font = pygame.font.SysFont("Roboto", 48)
messages = ["Mindless drones", "Mindless","Sitting","Can't get bored","You don't say think", "You don't need to take the keys", "You don't need to think", "You don't need for you to think","You don't need to think", "You don't need to do anything", "Thinking is not for you"]
colors = [WHITE, BLUE, PINK, GREEN, BLUE, WHITE, BLUE, WHITE, BLUE, WHITE, PINK, WHITE, BLUE, WHITE, PINK, GREEN, GREEN, GREEN]
msg_index = 0
color_index = 0
seconds_per_message = 1

# Timer setup for text cycling (Change message every 2 seconds)
TEXT_CHANGE_EVENT = pygame.USEREVENT+101
COLOR_CHANGE_EVENT = pygame.USEREVENT+102
pygame.time.set_timer(TEXT_CHANGE_EVENT, int(1000*seconds_per_message))
pygame.time.set_timer(COLOR_CHANGE_EVENT, 145)

clock = pygame.time.Clock()

#Main Game Loop
running = True
while running:
    # Event Handling
    for event in pygame.event.get():
        if event.type == pygame.QUIT:
            running = False
        elif event.type == TEXT_CHANGE_EVENT:
            # Cycle to the next message index
            msg_index = (msg_index+1) % len(messages)
            #color_index = (color_index+1) % len(colors)
            random.shuffle(messages)
        elif event.type == COLOR_CHANGE_EVENT:
            color_index = (color_index+1) % len(colors)
        elif event.type == pygame.KEYDOWN:
            if event.key == pygame.K_ESCAPE:
                running = False
            

    # Game Logic
    
    # Update Dot Position
    dot_center = (dot_x, dot_y)
    dot_x += dot_speed
    gutter = 150

    #Bounce dot off left/right edges
    if dot_x - dot_radius <= gutter or dot_x + dot_radius >=WIDTH-gutter:
        dot_speed *= -1

    # Drawing 
    
    # Fill Background
    screen.fill(colors[color_index])

    # Render and draw pink text centered at top
    text_surface = font.render(messages[msg_index], True, PINK)
    text_target_rectangle = text_surface.get_rect(center=(WIDTH//2, HEIGHT // 2 - 80))
    screen.blit(text_surface, text_target_rectangle)

    # Draw the white dot
    pygame.draw.circle(surface=screen, color=GREEN, center=dot_center, radius=dot_radius)

    # Update the display
    pygame.display.flip()

pygame.quit()
sys.exit()