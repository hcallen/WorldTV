#!/usr/bin/env python3
"""Draws the app's icon and its TV banner (app/src/main/res), and the README's logo (docs/logo.svg), from the lines of LogoDrawable.java, with headless Chrome.

Usage: tools/make_icons.py [path to a Roboto font file, for the banner, if the computer has none installed]
"""
import os
import re
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app/src/main/res')
JAVA = open(os.path.join(ROOT, 'app/src/main/java/app/worldtv/LogoDrawable.java'), encoding='utf-8').read()
GLOBE = re.search(r'GLOBE = "([^"]+)"', JAVA).group(1)
SIGNAL = re.search(r'SIGNAL = "([^"]+)"', JAVA).group(1)
# On the app's blue, as the website's tab icon: the dark tile before was lost on a dark home screen (owner, 2026-12-29).
WHITE, ICE, FROM, TO = '#FFFFFF', '#BFE0FF', '#2E7CC9', '#1C5491'

GRADIENT = (f'<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="{FROM}"/>'
            f'<stop offset="1" stop-color="{TO}"/></linearGradient></defs>')
# A little thinner than in the menu, where the mark is small.
MARK = (f'<g fill="none" stroke-linecap="round" stroke-width="7"><path d="{GLOBE}" stroke="{WHITE}"/>'
        f'<path d="{SIGNAL}" stroke="{ICE}"/></g>')
ICON = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 192 192">{GRADIENT}<rect width="192" height="192" fill="url(#g)"/>{MARK}</svg>'
# The README's, round. GitHub levels a picture with a title's small letters: the empty room under the circle lifts it to the capitals.
README_LOGO = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 192 220.8">{GRADIENT}<circle cx="96" cy="96" r="96" fill="url(#g)"/>{MARK}</svg>\n'
BANNER = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 180">{GRADIENT}<rect width="320" height="180" fill="url(#g)"/>'
          f'<g transform="translate(14 28) scale(.65)">{MARK}</g><text x="146" y="92" font-family="Roboto,sans-serif" font-size="37" '
          f'font-weight="700" fill="{WHITE}">WorldTV</text><text x="148" y="118" font-family="Roboto,sans-serif" font-size="16.5" '
          f'font-weight="500" fill="#D3E7FB">Live TV + Radio</text></svg>')
# What Android shows until WorldTV's first picture is there: the menu's logo, in the middle of the app's own background.
PALETTE = open(os.path.join(ROOT, 'app/src/main/java/app/worldtv/Palette.java'), encoding='utf-8').read()


def colour(name):
    return '#' + re.search(rf'\b{name} = 0xFF([0-9A-F]{{6}})', PALETTE).group(1)


START = f'''<!-- Made by tools/make_icons.py from LogoDrawable's lines and Palette's colours. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="96dp" android:height="96dp" android:viewportWidth="192" android:viewportHeight="192">
    <!-- Android 12 shows only what is in a circle two thirds as wide as this. -->
    <group android:scaleX="0.9" android:scaleY="0.9" android:pivotX="96" android:pivotY="96">
        <path android:pathData="{GLOBE}" android:strokeColor="{colour('TEXT')}" android:strokeWidth="8" android:strokeLineCap="round" />
        <path android:pathData="{SIGNAL}" android:strokeColor="{colour('ACCENT')}" android:strokeWidth="8" android:strokeLineCap="round" />
    </group>
</vector>
'''
COLOURS = f'''<!-- Made by tools/make_icons.py from Palette's colours. -->
<resources>
    <color name="start">{colour('BG')}</color>
    <color name="accent">{colour('ACCENT')}</color>
</resources>
'''
SIZES = [(f'mipmap-{d}/ic_launcher.png', ICON, n, n) for d, n in
         (('mdpi', 48), ('hdpi', 72), ('xhdpi', 96), ('xxhdpi', 144), ('xxxhdpi', 192))]
SIZES += [('drawable-xhdpi/banner.png', BANNER, 320, 180), ('drawable-xxhdpi/banner.png', BANNER, 480, 270)]


def write_texts():
    for path, text in ((f'{RES}/drawable/start_logo.xml', START), (f'{RES}/values/colors.xml', COLOURS), (f'{ROOT}/docs/logo.svg', README_LOGO)):
        with open(path, 'w', encoding='utf-8') as f:
            f.write(text)


def main():
    write_texts()
    font = f'@font-face{{font-family:Roboto;font-weight:100 900;src:url("file://{os.path.abspath(sys.argv[1])}")}}' if len(sys.argv) > 1 else ''
    from PIL import Image
    with tempfile.TemporaryDirectory() as tmp:
        for name, svg, width, height in SIZES:
            page = os.path.join(tmp, 'page.html')
            with open(page, 'w', encoding='utf-8') as f:
                f.write(f'<!doctype html><style>{font}*{{margin:0}}svg{{display:block;width:{width}px;height:{height}px}}</style>{svg}')
            # Chrome's window has a least size, larger than the small icons: only the corner drawn on is kept.
            shot = os.path.join(tmp, 'shot.png')
            subprocess.run(['google-chrome', '--allow-file-access-from-files', '--headless=new', '--disable-gpu', '--hide-scrollbars', f'--user-data-dir={tmp}/profile',
                            '--window-size=600,400', f'--screenshot={shot}', f'file://{page}'], check=True, capture_output=True)
            Image.open(shot).convert('RGB').crop((0, 0, width, height)).save(os.path.join(RES, name), optimize=True)
            print(name, f'{width}x{height}')


if __name__ == '__main__':
    main()
