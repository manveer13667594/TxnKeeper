# Makes app/src/main/assets/ppocr/dict.txt from the recognition model's inference.yml.
#
# Usage (run from the project folder):
#   pip install pyyaml
#   python tools/make_ppocr_dict.py <inference.yml> app/src/main/assets/ppocr/dict.txt
#
# Also copy the two models next to it:
#   the detection model's .onnx -> app/src/main/assets/ppocr/det.onnx
#   the recognition model's .onnx -> app/src/main/assets/ppocr/rec.onnx
import sys
import yaml

if len(sys.argv) != 3:
    sys.exit("Usage: python tools/make_ppocr_dict.py <inference.yml> <dict.txt>")

src, dst = sys.argv[1], sys.argv[2]
with open(src, encoding="utf-8") as f:
    config = yaml.safe_load(f)
chars = config["PostProcess"]["character_dict"]
with open(dst, "w", encoding="utf-8") as out:
    for ch in chars:
        # One character per line; the app adds the space entry itself.
        if ch == " " or ch == "":
            continue
        out.write(str(ch) + "\n")
print(f"wrote {len(chars)} characters to {dst}")