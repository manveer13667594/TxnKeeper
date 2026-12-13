# Downloads a PaddleOCR ONNX model pair and writes det.onnx, rec.onnx and dict.txt into a folder.
# It also checks whether the dictionary contains currency symbols.
#
# Examples (run from the project folder):
#   python tools/get_paddle_models.py --version v6_small --out tools/models_v6_small
#   python tools/get_paddle_models.py --version v5_mobile --out tools/models_v5_mobile
#
# Then test it on the receipts:
#   python tools/benchmark_receipts.py --data "<fullDataset folder>" --n 300 --det-max 1600 --models tools/models_v6_small --out tools/results_v6_small
import argparse
import os
import shutil
import sys

SYMBOLS = {"rupee ₹": "₹", "dollar $": "$", "euro €": "€", "yen ¥": "¥", "pound £": "£", "won ₩": "₩", "baht ฿": "฿", "peso ₱": "₱"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", required=True, help="for example v6_small, v6_tiny, v5_mobile")
    ap.add_argument("--out", required=True)
    ap.add_argument("--det-repo", default=None)
    ap.add_argument("--rec-repo", default=None)
    args = ap.parse_args()

    from huggingface_hub import hf_hub_download, list_repo_files
    import yaml

    ver, _, size = args.version.partition("_")
    name = "PP-OCR" + ver
    det_repo = args.det_repo or f"PaddlePaddle/{name}_{size}_det_onnx"
    rec_repo = args.rec_repo or f"PaddlePaddle/{name}_{size}_rec_onnx"

    def fetch(repo, suffix):
        try:
            files = [f for f in list_repo_files(repo) if f.endswith(suffix)]
        except Exception as e:
            sys.exit(f"Could not open {repo} ({type(e).__name__}). Check the name on huggingface.co and pass --det-repo / --rec-repo.")
        if not files:
            sys.exit(f"No {suffix} file in {repo}.")
        files.sort(key=lambda f: (f != "inference" + suffix, len(f)))
        print(f"  {repo}: {files[0]}")
        return hf_hub_download(repo, files[0])

    print("Downloading ...")
    det = fetch(det_repo, ".onnx")
    rec = fetch(rec_repo, ".onnx")
    yml = fetch(rec_repo, ".yml")
    with open(yml, encoding="utf-8") as f:
        chars = [str(c) for c in yaml.safe_load(f)["PostProcess"]["character_dict"]]
    chars = [c for c in chars if c not in (" ", "")]
    os.makedirs(args.out, exist_ok=True)
    shutil.copy(det, os.path.join(args.out, "det.onnx"))
    shutil.copy(rec, os.path.join(args.out, "rec.onnx"))
    with open(os.path.join(args.out, "dict.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(chars) + "\n")
    print(f"\nSaved det.onnx, rec.onnx and dict.txt ({len(chars)} characters) to {os.path.abspath(args.out)}")
    print("\nCurrency symbols in the dictionary:")
    for label, ch in SYMBOLS.items():
        print(f"  {label}: {'YES' if ch in chars else 'no'}")


if __name__ == "__main__":
    main()
