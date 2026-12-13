# Scores PaddleOCR PP-OCRv5 (mobile, ONNX) on public SROIE receipt text crops.
# It downloads the models and the dataset sample by itself.
#
# Run from any folder:
#   pip install onnxruntime numpy pillow pyyaml huggingface_hub
#   python benchmark_paddle.py
#
# Options:
#   --n 500            how many test crops to score (default 500)
#   --out results      folder for results.csv, worst.txt, summary.txt (default: results)
#   --install-assets <path to app/src/main/assets/ppocr>
#                      also copy det.onnx, rec.onnx and dict.txt there, ready for the app
import argparse
import csv
import math
import os
import shutil
import sys
import time

REC_REPO = "PaddlePaddle/PP-OCRv5_mobile_rec_onnx"
DET_REPO = "PaddlePaddle/PP-OCRv5_mobile_det_onnx"
DATASET = "priyank-m/SROIE_2019_text_recognition"
REC_HEIGHT = 48
MAX_WIDTH = 3200


def levenshtein(a, b):
    if a == b:
        return 0
    if not a:
        return len(b)
    if not b:
        return len(a)
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def ctc_decode(logits, chars):
    # logits: (time, classes). Class 0 is blank, 1..N are the dictionary, N+1 is a space.
    out = []
    last = -1
    for t in range(logits.shape[0]):
        idx = int(logits[t].argmax())
        if idx != 0 and idx != last:
            if 1 <= idx <= len(chars):
                out.append(chars[idx - 1])
            elif idx == len(chars) + 1:
                out.append(" ")
        last = idx
    return "".join(out)


def download_models(install_to):
    from huggingface_hub import hf_hub_download, list_repo_files
    import yaml

    def fetch(repo, suffix):
        files = [f for f in list_repo_files(repo) if f.endswith(suffix)]
        if not files:
            sys.exit(f"No {suffix} file found in {repo}. Open the repo in a browser and check its files.")
        files.sort(key=lambda f: (f != "inference" + suffix, len(f)))
        print(f"  {repo}: {files[0]}")
        return hf_hub_download(repo, files[0])

    print("Downloading models ...")
    rec = fetch(REC_REPO, ".onnx")
    yml = fetch(REC_REPO, ".yml")
    det = fetch(DET_REPO, ".onnx")
    with open(yml, encoding="utf-8") as f:
        chars = [str(c) for c in yaml.safe_load(f)["PostProcess"]["character_dict"]]
    chars = [c for c in chars if c not in (" ", "")]
    if install_to:
        os.makedirs(install_to, exist_ok=True)
        shutil.copy(det, os.path.join(install_to, "det.onnx"))
        shutil.copy(rec, os.path.join(install_to, "rec.onnx"))
        with open(os.path.join(install_to, "dict.txt"), "w", encoding="utf-8") as out:
            out.write("\n".join(chars) + "\n")
        print(f"  copied det.onnx, rec.onnx, dict.txt to {install_to}")
    return rec, chars


def preprocess(img):
    import numpy as np

    img = img.convert("RGB")
    w, h = img.size
    new_w = max(8, min(MAX_WIDTH, int(math.ceil(REC_HEIGHT * w / h))))
    img = img.resize((new_w, REC_HEIGHT))
    arr = np.asarray(img, dtype="float32")[:, :, ::-1]  # BGR, as PaddleOCR expects
    arr = (arr / 255.0 - 0.5) / 0.5
    return arr.transpose(2, 0, 1)[None].astype("float32")


def load_samples(n):
    """Downloads the SROIE test crops once (resumable, keeps retrying) and reads n of them."""
    import io
    import json
    import zipfile
    from huggingface_hub import hf_hub_download
    from PIL import Image

    print("Downloading the test crops (one file, resumes if the connection drops) ...")
    path = None
    for attempt in range(1, 21):
        try:
            path = hf_hub_download(DATASET, "test.zip", repo_type="dataset")
            break
        except Exception as e:  # network is flaky: wait and resume
            print(f"  attempt {attempt} failed ({type(e).__name__}); retrying in 10 s ...")
            time.sleep(10)
    if path is None:
        sys.exit("Could not download test.zip. Check your internet and run again; it resumes where it stopped.")

    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        meta = [m for m in names if m.endswith(".jsonl")]
        if not meta:
            sys.exit("No metadata.jsonl inside test.zip. First files: " + ", ".join(names[:10]))
        by_base = {os.path.basename(m): m for m in names if not m.endswith("/") and not m.endswith(".jsonl")}
        out = []
        with z.open(meta[0]) as f:
            for line in io.TextIOWrapper(f, encoding="utf-8"):
                line = line.strip()
                if not line:
                    continue
                rec = json.loads(line)
                member = by_base.get(os.path.basename(str(rec.get("file_name", ""))))
                if member is None:
                    continue
                with z.open(member) as imf:
                    img = Image.open(io.BytesIO(imf.read())).convert("RGB")
                out.append((img, str(rec.get("text", "")).strip()))
                if len(out) >= n:
                    break
    if not out:
        sys.exit("Read no samples from test.zip (file_name entries did not match).")
    print(f"Loaded {len(out)} crops.")
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--n", type=int, default=500)
    ap.add_argument("--out", default="results")
    ap.add_argument("--install-assets", default=None)
    args = ap.parse_args()

    import numpy as np
    import onnxruntime as ort
    os.environ.setdefault("HF_HUB_DOWNLOAD_TIMEOUT", "120")
    os.environ.setdefault("HF_HUB_ETAG_TIMEOUT", "60")

    rec_path, chars = download_models(args.install_assets)
    ort.set_default_logger_severity(3)
    so = ort.SessionOptions()
    so.log_severity_level = 3
    sess = ort.InferenceSession(rec_path, sess_options=so, providers=["CPUExecutionProvider"])
    in_name = sess.get_inputs()[0].name
    classes = sess.get_outputs()[0].shape[-1]
    note = ""
    if isinstance(classes, int) and classes not in (len(chars) + 1, len(chars) + 2):
        note = f"WARNING: model has {classes} classes but the dictionary has {len(chars)} characters. Results will be garbage."
        print(note)

    samples = load_samples(args.n)

    rows = []
    t_total = 0.0
    for i, (img, truth) in enumerate(samples):
        t0 = time.perf_counter()
        logits = sess.run(None, {in_name: preprocess(img)})[0][0]
        pred = ctc_decode(logits, chars).strip()
        ms = (time.perf_counter() - t0) * 1000
        t_total += ms
        d = levenshtein(pred, truth)
        dl = levenshtein(pred.lower(), truth.lower())
        rows.append((i, truth, pred, d, dl, ms))
        if (i + 1) % 100 == 0:
            print(f"  {i + 1} done")

    if not rows:
        sys.exit("No samples were read.")
    os.makedirs(args.out, exist_ok=True)
    with open(os.path.join(args.out, "results.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["index", "truth", "paddle", "edits", "edits_ignore_case", "ms"])
        w.writerows(rows)

    n = len(rows)
    chars_total = sum(max(1, len(r[1])) for r in rows)
    exact = sum(1 for r in rows if r[3] == 0)
    exact_ci = sum(1 for r in rows if r[4] == 0)
    cer = sum(r[3] for r in rows) / chars_total
    cer_ci = sum(r[4] for r in rows) / chars_total
    digits = [r for r in rows if any(c.isdigit() for c in r[1])]
    d_exact = sum(1 for r in digits if r[3] == 0)
    # Crops containing money-like or currency text
    money = [r for r in rows if any(s in r[1] for s in ("$", "RM", "Rs", "₹", "TOTAL", "Total", "AMOUNT", "Amount"))]
    m_exact = sum(1 for r in money if r[3] == 0)

    summary = [
        f"Crops scored: {n}",
        f"Exact match: {exact}/{n} ({100 * exact / n:.1f}%), ignoring case: {100 * exact_ci / n:.1f}%",
        f"Character error rate: {100 * cer:.2f}%, ignoring case: {100 * cer_ci:.2f}%",
        f"Crops with digits: exact {d_exact}/{len(digits)}" + (f" ({100 * d_exact / len(digits):.1f}%)" if digits else ""),
        f"Total/amount/currency crops: exact {m_exact}/{len(money)}" + (f" ({100 * m_exact / len(money):.1f}%)" if money else ""),
        f"Average time per crop: {t_total / n:.1f} ms (laptop CPU, not a phone)",
        ]
    if note:
        summary.append(note)
    with open(os.path.join(args.out, "summary.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(summary) + "\n")
    worst = sorted(rows, key=lambda r: -r[3])[:40]
    with open(os.path.join(args.out, "worst.txt"), "w", encoding="utf-8") as f:
        for r in worst:
            f.write(f"#{r[0]}  edits={r[3]}\n  truth : {r[1]}\n  paddle: {r[2]}\n\n")
    print("\n" + "\n".join(summary))
    print(f"\nFiles written to: {os.path.abspath(args.out)}  (summary.txt, worst.txt, results.csv)")


if __name__ == "__main__":
    main()