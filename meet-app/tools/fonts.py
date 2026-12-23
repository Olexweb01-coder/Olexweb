# Meet's own font files (app/fonts/*.woff2, the ones the website serves) unpacked for Android, which can't read woff2.
# Run from the repo root: python3 meet-app/tools/fonts.py
from fontTools.ttLib import TTFont
for name in ('mona', 'hubot'):
    f = TTFont(f'app/fonts/{name}-sans.woff2')
    f.flavor = None
    f.save(f'meet-app/app/src/main/assets/fonts/{name}.ttf')
    print(name, [(a.axisTag, a.minValue, a.defaultValue, a.maxValue) for a in f['fvar'].axes])
