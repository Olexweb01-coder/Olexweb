# Side-by-side check: the app against the website

1. Start the website locally with a test account (token in /tmp/tok).
2. `node meet-app/tools/check/boxes.mjs home` - every box on the website's Home, and its picture (/tmp/ref/home.png).
3. `gradle testDebugUnitTest --tests '*Shots*' -Ptok=/tmp/tok` (in meet-app) - the app's Home with the same account: picture and boxes in /tmp/nshots.
4. `python3 meet-app/tools/check/boxdiff.py /tmp/wboxes/home.boxes /tmp/nshots/home.boxes` - every box that is more than 1.5 px off.
5. `python3 meet-app/tools/check/pics.py web.boxes app.boxes web.png app.png` - the pixels inside every photo, logo and ring (catches a photo drawn off-centre or over its ring).
6. `python3 meet-app/tools/check/pair.py web.png app.png out.png` (pictures side by side), `heat.py` (where the pixels differ), `ink.py` (where letters sit in their boxes).

`fm.mjs` measures how Chrome places text in a line (used for the text rules in look/Dom.kt).
