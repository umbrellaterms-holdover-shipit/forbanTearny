import os
import random
import subprocess

import pygame
import math
import sys
import glob

# Initialize PyGame
pygame.init()

# Configure Display Window
WIDTH, HEIGHT = 1440, 810
screen_dimensions = (WIDTH, HEIGHT)
screen = pygame.display.set_mode(screen_dimensions)
pygame.display.set_caption("Bezier Demo")
# Configure Font
font = pygame.font.SysFont("Roboto", 24)

#Set background image
image_dir = "C:/Users/Admin/Pictures/blrb/mehdge/"
valid_extensions = ('jpg', 'jpeg', 'png')
image_files = [f for f in os.listdir(image_dir) if f.lower().endswith(valid_extensions)]

dark_overlay = pygame.Surface(screen_dimensions, pygame.SRCALPHA)
dark_overlay_color = (0,0,0,120) 
dark_overlay.fill(dark_overlay_color)

def get_image(image_files):
    chosen_image = random.choice(image_files)
    full_path = os.path.join(image_dir, chosen_image)
    full_path = "C:/Users/Admin/Pictures/blrb/mehdge/hold_pixie_for_me_by_ironhawk_r_dhlxjqj-375w-2x.jpg"
    raw_bg = pygame.image.load(full_path).convert()
    original_width, original_height = raw_bg.get_size()
    aspect_ratio = original_width/original_height
    scaled_height = HEIGHT
    scaled_width = int(scaled_height*aspect_ratio)
    bg_image = pygame.transform.smoothscale(raw_bg, (scaled_width, scaled_height))
    bg_x = (WIDTH-scaled_width)//2
    return bg_image, bg_x

global bg_image, bg_x
bg_image, bg_x = get_image(image_files)

# ffmpeg command configuration
ffmpeg_cmd = [
    'ffmpeg',
    '-y',                      # Overwrite output file if it exists
    '-f', 'rawvideo',          # Input format
    '-vcodec', 'rawvideo',
    '-s', f'{WIDTH}x{HEIGHT}', # Resolution
    '-pix_fmt', 'rgb24',       # Pixel format matching PyGame's output
    '-r', '8',                # Framerate
    '-i', '-',                 # Read input from stdin
    '-c:v', 'libx264',         # Video codec
    '-preset', 'fast',         # Encoding speed/compression ratio
    '-pix_fmt', 'yuv420p',     # Standard pixel format for maximum compatibility
    'output.mp4'               # Output filename
]

# Open the pipe
process = subprocess.Popen(ffmpeg_cmd, stdin=subprocess.PIPE)

# Color Definitions
GREY = (150, 150, 150)
RED = (220, 80, 80) 
GREEN = (80, 200, 80) 

def produce_random_coordinates(x_bound, y_bound, x_bound_lower=0, y_bound_lower=0):
    return random.randint(x_bound_lower, x_bound), random.randint(y_bound_lower, y_bound)

def produce_random_rgb_color():
    return tuple([random.randint(0,255) for _ in range(3)])

def populate_list_of_random_length(populate_function, function_args=(), function_kwargs={}, min_length=75, max_length=185):
    # print(populate_function, function_args)
    return [populate_function(*function_args, **function_kwargs) for x in range(random.randint(min_length, max_length))]

def populate_list_of_fixed_length(populate_function, length, function_args=(), function_kwargs={}):
    return [populate_function(*function_args, **function_kwargs) for x in range(length)]

def sample_color_from_region(image_surface, x_offset, y_offset, x_bound, y_bound):
    x_coordinate = random.randint(x_offset, x_bound)
    y_coordinate = random.randint(y_offset, y_bound)
    return image_surface.get_at((x_coordinate, y_coordinate))

CURVES = populate_list_of_random_length(populate_list_of_fixed_length, function_args=[produce_random_coordinates, 4], function_kwargs={"function_args":screen_dimensions})
# sample_region_size = 200
# sample_region_x_offset = scaled_width//2-sample_region_size
# sample_region_x_bound = scaled_width//2+sample_region_size
# sample_region_y_offset = scaled_height//2-sample_region_size
# sample_region_y_bound = scaled_height//2+sample_region_size
# sample_region = (sample_region_x_offset, sample_region_y_offset, sample_region_x_bound, sample_region_y_bound)
# CURVE_COLORS = [sample_color_from_region(bg_image, *sample_region) for _ in CURVES]
CURVE_COLORS = [produce_random_rgb_color() for _ in CURVES]

# Make sure there are white lines
for i in range(30):
    CURVE_COLORS[i] = (255,255,255)


# CURVES = [populate_list_of_random_length(produce_random_coordinates, function_args=screen_dimensions) for _ in range(random.randint(1, 10))]

print("Curves")
print(CURVES)

def get_bezier_path(points, resolution=100):
    """
    Calculates teh final coordinates of a Bezier curve using the algorithim
    with some dumb french guy's name.
    Returns a list of X,Y coordinates forming the path
    """

    curve_points = []
    for step in range(resolution+1): 
        t = step/resolution
        current = points

        # Reduce the points down to a single coordinate for this time step 't'
        while len(current) > 1:
            next_layer = []
            for i in range(len(current) - 1):
                p1 = current[i]
                p2 = current[1+i]
                nx = p1[0] + (p2[0] - p1[0]) * t
                ny = p1[1] + (p2[1] - p1[1]) * t
                next_layer.append((nx, ny))
            current = next_layer
        curve_points.append(current[0])
    return curve_points

def euclidean_distance_2D(point_a, point_b):
    diff_x = point_a[0] - point_b[0]
    diff_y = point_a[1] - point_b[1]

    return diff_x, diff_y

def add_coordinates(point_a, point_b):
    return point_a[0]+point_b[0], point_a[1]+point_b[1]

def wrap_coordinates(x, y, x_bound, y_bound):
    x_coordinate = x % x_bound
    y_coordinate = y % y_bound
    jittered_x = x_coordinate + (random.choice([1,-1])* random.randint(0, x_bound//2))
    jittered_y = y_coordinate + (random.choice([1,-1])* random.randint(0, y_bound//2))
    return jittered_x, jittered_y

# Main Loop
clock = pygame.time.Clock()
running = True

timer_event = pygame.USEREVENT+1
pygame.time.set_timer(timer_event, 9400)

while running:
    for event in pygame.event.get():
        if event.type == pygame.QUIT:
            running = False
        
        if event.type == timer_event:
            bg_image, bg_x = get_image(image_files)
            dark_overlay.fill(dark_overlay_color)

    screen.fill((5,5,5))

    screen.blit(bg_image, (bg_x, 0))

    screen.blit(dark_overlay, (0,0))
    

    for i in range(2000):
        pygame.draw.circle(dark_overlay, (0,0,0), produce_random_coordinates(*screen_dimensions), 1)

    # Draw Curves for this time step
    curve_paths = [get_bezier_path(pts) for pts in CURVES]
    for i in range(len(CURVES)):
        # Draw the actual smooth curve
        pygame.draw.aalines(screen, CURVE_COLORS[i], False, curve_paths[i], 3)

        # Draw the control points for reference
        # for pt in CURVES[i]:
        #     pygame.draw.circle(screen, (80, 160, 255), (int(pt[0]), int(pt[1])), 4)

    # Update Curves for next time step
    # print([len(x) for x in curve_paths])
    for i, control_points in enumerate(CURVES):
        next_curve_index = (i)%len(curve_paths) # Loop around
        next_curve = curve_paths[next_curve_index]

        for j, point in enumerate(control_points):
            scaled_matching_index = math.floor((len(next_curve)//3)*j)%len(next_curve)
            next_curve_matching_point = next_curve[scaled_matching_index]
            next_curve_next_point_index = (j+1)%len(next_curve)
            next_curve_next_point = next_curve[next_curve_next_point_index]

            #print("Points", next_curve_matching_point, next_curve_next_point)
            if not isinstance(next_curve_matching_point, tuple):
                continue
            next_two_points_transform = euclidean_distance_2D(next_curve_matching_point, next_curve_next_point)
            control_point_index = j%len(CURVES[0])
            CURVES[i][control_point_index] = wrap_coordinates(*add_coordinates(point, next_two_points_transform), *screen_dimensions)
        

    pygame.display.flip()
    # Extract raw RGB bytes from the screen surface
    raw_frame = pygame.image.tobytes(screen, "RGB")
    
    # Write the raw frame to the ffmpeg subprocess
    process.stdin.write(raw_frame)
    clock.tick(24)
    
# End of script
process.stdin.close()
process.wait()

pygame.quit()
sys.exit()