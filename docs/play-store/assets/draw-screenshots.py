"""
Builds the Play Store's captioned screenshots from the plain ones in
screenshots/: each real screen, untouched, in a phone frame on the title
screen's night stadium, under a headline that names the feature.

    python3 draw-screenshots.py       # from docs/play-store/assets

Writes screenshots/promo-*.png at 1080x1920 (9:16, 24-bit, no alpha), in
upload order. The screens themselves are never edited: retake the plain
files (listing.md, *When to retake*) and run this again.
"""
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "../../../app/src/main/res")
DISPLAY = os.path.join(RES, "font/big_shoulders_display.ttf")
TEXT = os.path.join(RES, "font/ibm_plex_sans.ttf")
SHOTS = os.path.join(HERE, "screenshots")

NAVY = (10, 18, 36)      # turf, #0A1224
CHALK = (238, 243, 250)
CYAN = (34, 211, 238)
ORANGE = (255, 107, 26)
BEZEL = (4, 8, 18)

W, H = 1080, 1920
MARGIN = 84
SHEAR = 0.18             # the app's display italic is a slant, not a cut

# Upload order: the first three are what most people judge the game by,
# so they are the three things it is about - the draft, trades, the plays.
# (file, kicker, headline - the second line in pylon orange, supporting line)
FRAMES = [
    ("3-draft-report", "THE DRAFT", ("DRAFT YOUR", "FUTURE STARS"),
     "Your scouts give you ranges, not answers."),
    ("5-trade-call", "TRADES", ("WORK THE", "PHONES"),
     "Rival GMs call with offers. Take it, counter, or hang up."),
    ("2-call-the-play", "GAME DAY", ("CALL EVERY", "PLAY"),
     "Pick the formation and the play, or trust your coordinator."),
    ("1-touchdown", "PLAY BY PLAY", ("WIN IT ON", "THE FIELD"),
     "Every snap told the way it happened."),
    ("6-hub", "THE FRONT OFFICE", ("RUN THE", "WHOLE CLUB"),
     "Roster, depth chart, staff, free agents and the cap."),
    ("7-player-card", "SCOUTING", ("KNOW YOUR", "PLAYERS"),
     "Ratings as your people see them, and how he fits your scheme."),
    ("4-training-camp", "THE OFFSEASON", ("BUILD IT", "IN CAMP"),
     "Young players grow, veterans fade, and the cuts are yours."),
    ("8-game-recap", "THE DYNASTY", ("WRITE YOUR", "LEGACY"),
     "No ads. No accounts. Plays offline."),
]


def font(path, px, weight):
    f = ImageFont.truetype(path, px)
    f.set_variation_by_axes([weight] if path == DISPLAY else [weight, 100])
    return f


def background():
    """The title screen's night stadium, cropped to fill, darkened to read on."""
    bg = Image.open(os.path.join(HERE, "source/title-background.png")).convert("RGB")
    s = max(W / bg.width, H / bg.height)
    bg = bg.resize((round(bg.width * s), round(bg.height * s)), Image.LANCZOS)
    x, y = (bg.width - W) // 2, 0
    bg = bg.crop((x, y, x + W, y + H)).convert("RGBA")
    # Darker at the top behind the type, navy all the way down behind the phone.
    shade = Image.new("RGBA", (W, H))
    d = ImageDraw.Draw(shade)
    for row in range(H):
        t = row / H
        alpha = round(150 + 105 * max(0.0, (t - 0.25) / 0.75)) if t > 0.25 else 150
        d.line((0, row, W, row), fill=NAVY + (min(255, alpha),))
    bg.alpha_composite(shade)
    return bg


def slanted_text(text, fnt, fill):
    """One line of display type, slanted like the app's italic."""
    l, t, r, b = fnt.getbbox(text)
    pad = round((b) * SHEAR) + 8
    layer = Image.new("RGBA", (r + pad * 2, b + 16))
    ImageDraw.Draw(layer).text((pad, 0), text, font=fnt, fill=fill)
    sheared = layer.transform(
        layer.size, Image.AFFINE, (1, SHEAR, -SHEAR * layer.height, 0, 1, 0),
        resample=Image.BICUBIC)
    return sheared.crop(sheared.getbbox())


def balanced(line, fnt, d):
    if d.textlength(line, font=fnt) <= W - MARGIN * 2:
        return [line]
    words = line.split()
    splits = [(" ".join(words[:i]), " ".join(words[i:])) for i in range(1, len(words))]
    return list(min(splits, key=lambda s: max(d.textlength(r, font=fnt) for r in s)))


def phone(shot, width):
    """The screen in a thin dark bezel with rounded corners and a shadow."""
    scr = shot.resize((width, round(shot.height * width / shot.width)), Image.LANCZOS)
    b, radius = 14, 54
    fw, fh = scr.width + b * 2, scr.height + b * 2
    frame = Image.new("RGBA", (fw, fh))
    d = ImageDraw.Draw(frame)
    d.rounded_rectangle((0, 0, fw - 1, fh - 1), radius, fill=BEZEL + (255,),
                        outline=(52, 66, 96, 255), width=3)
    mask = Image.new("L", scr.size)
    ImageDraw.Draw(mask).rounded_rectangle(
        (0, 0, scr.width - 1, scr.height - 1), radius - b, fill=255)
    frame.paste(scr, (b, b), mask)
    return frame


def compose(name, kicker, headline, line):
    canvas = background()
    d = ImageDraw.Draw(canvas)

    # Kicker: a cyan bar and the feature's name, spaced like the app's labels.
    y = 120
    d.rectangle((MARGIN, y + 6, MARGIN + 10, y + 40), fill=CYAN)
    d.text((MARGIN + 30, y), kicker, font=font(TEXT, 34, 700), fill=CYAN,
           spacing=0)

    # Headline: chalk over pylon orange, the title screen's two colours.
    y += 72
    big = font(DISPLAY, 150, 900)
    for text, colour in zip(headline, (CHALK, ORANGE)):
        layer = slanted_text(text, big, colour)
        canvas.alpha_composite(layer, (MARGIN - 6, y))
        y += layer.height + 18

    # The supporting line: one row if it fits, else two of even length, so
    # no word is left alone on the second.
    y += 14
    body = font(TEXT, 42, 500)
    for row in balanced(line, body, d):
        d.text((MARGIN, y), row, font=body, fill=CHALK)
        y += 58

    # The phone, centred, running off the foot of the frame.
    shot = Image.open(os.path.join(SHOTS, name + ".png")).convert("RGB")
    ph = phone(shot, 820)
    top = max(y + 56, 640)
    px = (W - ph.width) // 2
    shadow = Image.new("RGBA", (W, H))
    ImageDraw.Draw(shadow).rounded_rectangle(
        (px + 10, top + 24, px + ph.width + 10, top + ph.height + 24), 60,
        fill=(0, 0, 0, 170))
    canvas.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(28)))
    canvas.alpha_composite(ph, (px, top))
    return canvas.convert("RGB")


def main():
    for i, (name, kicker, headline, line) in enumerate(FRAMES, 1):
        slug = name.split("-", 1)[1]
        out = os.path.join(SHOTS, f"promo-{i}-{slug}.png")
        compose(name, kicker, headline, line).save(out, optimize=True)
        print(out)


if __name__ == "__main__":
    main()
