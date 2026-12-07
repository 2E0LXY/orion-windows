"""Prepare OrionX supplied artwork without redrawing the toolbar icons.
Usage: python ci/prepare_reference_assets.py ICON_SHEET BACKGROUND REFERENCE
Requires Pillow. Run from repository root. Inputs: 1536x512 icon sheet,
separate mountain-lake art, 1536x864 browser reference.
"""
from pathlib import Path
from PIL import Image
import sys
if len(sys.argv) != 4:
    raise SystemExit(__doc__)
sheet, landscape, reference = (Image.open(p).convert("RGB") for p in sys.argv[1:])
if sheet.size != (1536, 512) or reference.size != (1536, 864):
    raise SystemExit("Expected original reference dimensions; refusing uncertain crops.")
out = Path("Orion/Assets/Reference")
out.mkdir(parents=True, exist_ok=True)
rows = [
    (["home","back","forward","refresh","print","bookmark","favourites","download","history","extensions"],
     [96,255,405,558,714,872,1025,1179,1320,1462], 134),
    (["newtab","tabs","addhome","share","search","settings","privacy","profile","help","fullscreen"],
     [95,252,401,554,709,865,1019,1167,1310,1455], 341)
]
for names, centres, cy in rows:
    for name, cx in zip(names, centres):
        sheet.crop((cx-70,cy-70,cx+70,cy+70)).save(out / (name+".png"))
for name, cx, cy in [("youtube",444,491),("gmail",565,491),("maps",687,491),("bbc",808,491),("amazon",929,491)]:
    reference.crop((cx-28,cy-26,cx+28,cy+26)).save(out / (name+".png"))
landscape.save(out / "mountain-nebula.jpg", quality=92, optimize=True)
print("Prepared", len(list(out.iterdir())), "assets")
