import math
from PIL import Image, ImageDraw, ImageFont, ImageFilter

size = 1024
img = Image.new("RGBA", (size, size), (0, 0, 0, 0))

# Dark gradient background
bg = Image.new("RGBA", (size, size), (5, 11, 20, 255))
bg_draw = ImageDraw.Draw(bg)

# Draw dark contour rings
for r in range(100, 800, 40):
    alpha = int(25 * (1 - r / 800))
    bg_draw.ellipse([512 - r, 350 - r, 512 + r, 350 + r], outline=(15, 35, 65, alpha), width=2)

# Corner radius mask
mask = Image.new("L", (size, size), 0)
mask_draw = ImageDraw.Draw(mask)
mask_draw.rounded_rectangle([0, 0, size, size], radius=220, fill=255)
bg.putalpha(mask)

img.paste(bg, (0, 0), bg)

# Draw 3D map grid perspective
grid_img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
gdraw = ImageDraw.Draw(grid_img)

polygon_pts = [(160, 720), (864, 720), (980, 520), (44, 520)]
gdraw.polygon(polygon_pts, fill=(12, 24, 40, 230), outline=(0, 140, 255, 180), width=4)

for i in range(1, 8):
    x1 = 44 + (980 - 44) * (i / 8)
    x2 = 160 + (864 - 160) * (i / 8)
    gdraw.line([(x1, 520), (x2, 720)], fill=(0, 120, 240, 100), width=2)

for i in range(1, 5):
    y = 520 + (720 - 520) * (i / 5)
    w_ratio = i / 5
    x_left = 44 + (160 - 44) * w_ratio
    x_right = 980 + (864 - 980) * w_ratio
    gdraw.line([(x_left, y), (x_right, y)], fill=(0, 120, 240, 100), width=2)

gdraw.line([(300, 680), (450, 640), (512, 600), (700, 560)], fill=(0, 180, 255, 240), width=8)
gdraw.ellipse([472, 580, 552, 620], fill=(0, 140, 255, 150), outline=(255, 255, 255, 255), width=3)
gdraw.ellipse([492, 590, 532, 610], fill=(255, 255, 255, 255))

img.paste(grid_img, (0, 0), grid_img)

# Draw Satellite icon in top right
sat_img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
sdraw = ImageDraw.Draw(sat_img)
sdraw.rectangle([710, 100, 770, 150], fill=(20, 60, 110, 255), outline=(220, 240, 255, 255), width=2)
sdraw.line([(740, 100), (740, 150)], fill=(220, 240, 255, 255), width=2)
sdraw.rectangle([830, 130, 890, 180], fill=(20, 60, 110, 255), outline=(220, 240, 255, 255), width=2)
sdraw.line([(860, 130), (860, 180)], fill=(220, 240, 255, 255), width=2)
sdraw.line([(770, 125), (830, 155)], fill=(180, 200, 220, 255), width=6)
sdraw.ellipse([785, 125, 815, 155], fill=(240, 245, 250, 255), outline=(100, 120, 150, 255), width=2)
sdraw.arc([710, 170, 770, 230], start=210, end=300, fill=(0, 180, 255, 255), width=4)
sdraw.arc([690, 150, 790, 250], start=210, end=300, fill=(0, 180, 255, 180), width=4)

img.paste(sat_img, (0, 0), sat_img)

# Draw Main Camera Lens Pin
pin_img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
pdraw = ImageDraw.Draw(pin_img)

pdraw.ellipse([342, 550, 682, 610], fill=(0, 0, 0, 120))

cx, cy, r = 512, 280, 210
pdraw.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(245, 248, 252, 255))
pdraw.polygon([(cx - r + 30, cy + 80), (cx + r - 30, cy + 80), (cx, 590)], fill=(245, 248, 252, 255))

lr = 175
pdraw.ellipse([cx - lr, cy - lr, cx + lr, cy + lr], fill=(15, 25, 40, 255), outline=(200, 220, 240, 255), width=4)

rings = [
    (155, (10, 20, 35, 255)),
    (140, (0, 70, 140, 255)),
    (125, (0, 110, 200, 255)),
    (100, (5, 15, 30, 255)),
    (75, (0, 180, 255, 255)),
    (45, (0, 40, 90, 255)),
    (20, (200, 245, 255, 255))
]
for rad, col in rings:
    pdraw.ellipse([cx - rad, cy - rad, cx + rad, cy + rad], fill=col)

pdraw.arc([cx - 130, cy - 130, cx + 130, cy + 130], start=200, end=320, fill=(255, 255, 255, 200), width=14)
pdraw.arc([cx - 90, cy - 90, cx + 90, cy + 90], start=210, end=300, fill=(255, 255, 255, 150), width=8)

img.paste(pin_img, (0, 0), pin_img)

# Draw Typography at bottom
txt_img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
tdraw = ImageDraw.Draw(txt_img)

try:
    font_gps = ImageFont.truetype("arialbd.ttf", 140)
    font_map = ImageFont.truetype("arialbd.ttf", 64)
    font_sub = ImageFont.truetype("arial.ttf", 32)
except Exception:
    font_gps = ImageFont.load_default()
    font_map = ImageFont.load_default()
    font_sub = ImageFont.load_default()

tdraw.text((514, 714), "GPS", font=font_gps, fill=(0, 20, 50, 200), anchor="mm")
tdraw.text((512, 710), "GPS", font=font_gps, fill=(0, 175, 255, 255), anchor="mm")
tdraw.text((512, 820), "MAP CAMERA", font=font_map, fill=(255, 255, 255, 255), anchor="mm")
tdraw.text((512, 890), "— CAPTURE. TAG. NAVIGATE. —", font=font_sub, fill=(100, 220, 255, 255), anchor="mm")

img.paste(txt_img, (0, 0), txt_img)

img.save("assets/icon-only.png")
img.save("assets/icon-foreground.png")

bg_color = Image.new("RGBA", (size, size), (5, 11, 20, 255))
bg_color.save("assets/icon-background.png")

print("Generated icon-only.png, icon-foreground.png, icon-background.png successfully")
