# Full-receipt test of PaddleOCR PP-OCRv5 (detect + read) on a folder with images/, gdt/ and info_data/.
# It uses the models that are already in your app: app/src/main/assets/ppocr (det.onnx, rec.onnx, dict.txt).
#
# Run (from the project folder):
#   pip install onnxruntime numpy pillow scipy
#   python tools/benchmark_receipts.py --data <folder that contains images, gdt, info_data> --n 60 --det-max 1600 --out tools/results_full
#
# --det-max is the longest side the detector sees. The app currently uses 960, so try 960 and 1600 and compare.
import argparse
import csv
import difflib
import json
import math
import os
import re
import sys
import time

REC_HEIGHT = 48
MAX_REC_WIDTH = 3200


# ---------- plain helpers (no models needed) ----------

def squash(s):
    return re.sub(r"[^0-9A-Za-z]", "", s or "").upper()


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


def boxes_from_map(prob, thresh=0.3, box_thresh=0.6, unclip=1.5, min_side=3):
    """Axis-aligned text boxes from the detector's probability map (same idea as the app)."""
    import numpy as np
    from scipy import ndimage

    labels, count = ndimage.label(prob > thresh, structure=np.ones((3, 3)))
    boxes = []
    for i, sl in enumerate(ndimage.find_objects(labels), 1):
        if sl is None:
            continue
        ys, xs = sl
        h, w = ys.stop - ys.start, xs.stop - xs.start
        if min(h, w) < min_side:
            continue
        mask = labels[sl] == i
        score = float(prob[sl][mask].mean())
        if score < box_thresh:
            continue
        d = w * h * unclip / (2.0 * (w + h))
        x0 = max(0.0, xs.start - d)
        y0 = max(0.0, ys.start - d)
        x1 = min(prob.shape[1], xs.stop + d)
        y1 = min(prob.shape[0], ys.stop + d)
        boxes.append((x0, y0, x1, y1))
    return boxes


def group_rows(items):
    """items: list of (x0, y0, x1, y1, text). Returns text lines, top to bottom, left to right."""
    items = sorted(items, key=lambda b: (b[1] + b[3]) / 2)
    rows = []
    for it in items:
        cy = (it[1] + it[3]) / 2
        h = it[3] - it[1]
        for row in rows:
            if abs(cy - row["cy"]) < 0.5 * max(h, row["h"]):
                row["items"].append(it)
                n = len(row["items"])
                row["cy"] += (cy - row["cy"]) / n
                row["h"] = max(row["h"], h)
                break
        else:
            rows.append({"cy": cy, "h": h, "items": [it]})
    rows.sort(key=lambda r: r["cy"])
    return [" ".join(t[4] for t in sorted(r["items"], key=lambda b: b[0]) if t[4]) for r in rows]


def best_window_ratio(target, lines, max_span):
    t = squash(target)
    if not t:
        return 0.0
    best = 0.0
    sq = [squash(l) for l in lines]
    for i in range(len(sq)):
        for span in range(1, max_span + 1):
            cand = "".join(sq[i:i + span])
            if not cand:
                continue
            if t in cand:
                return 1.0
            best = max(best, difflib.SequenceMatcher(None, t, cand).ratio())
    return best


def money_tokens(text):
    out = set()
    for m in re.finditer(r"\d[\d,]*\.\d{1,2}", text):
        out.add(m.group(0).replace(",", ""))
    return out


def norm_amount(s):
    s = re.sub(r"[^0-9.]", "", s or "")
    return s


def is_truth(d):
    """The key-information file has plain text values (company, date, address, total)."""
    if not isinstance(d, dict) or "company" not in d and "total" not in d:
        return False
    return not any(isinstance(v, dict) or (isinstance(v, list) and v and isinstance(v[0], dict)) for v in (d.get("total"), d.get("date")))


def load_json(path):
    if path and os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    return None


def as_list(v):
    if v is None:
        return []
    if isinstance(v, (list, tuple)):
        return [str(x) for x in v if str(x).strip()]
    return [str(v)] if str(v).strip() else []


def score_fields(truth, lines):
    """truth: dict with company/date/address/total (each may be a text or a list of texts)."""
    text = "\n".join(lines)
    sq_text = squash(text)
    toks = {norm_amount(t) for t in money_tokens(text)}
    res = {"total_hit": False, "total_dot_lost": False, "date_hit": False, "company": 0.0, "address": 0.0}
    for t in as_list(truth.get("total")):
        total = norm_amount(t)
        if total and total in toks:
            res["total_hit"] = True
    if not res["total_hit"]:
        for t in as_list(truth.get("total")):
            nodot = norm_amount(t).replace(".", "")
            if nodot and re.search(r"(?<![\d.])" + re.escape(nodot) + r"(?![\d.])", text):
                res["total_dot_lost"] = True
    for d in as_list(truth.get("date")):
        if squash(d) and squash(d) in sq_text:
            res["date_hit"] = True
    for c in as_list(truth.get("company")):
        res["company"] = max(res["company"], best_window_ratio(c, lines, 3))
    for a in as_list(truth.get("address")):
        res["address"] = max(res["address"], best_window_ratio(a, lines, 4))
    return res


def box_list(v):
    """Ground-truth boxes from a dict, a list of dicts, or anything else (ignored)."""
    out = []
    if isinstance(v, dict):
        v = [v]
    if isinstance(v, (list, tuple)):
        for d in v:
            if isinstance(d, dict) and all(k in d for k in ("xmin", "ymin", "xmax", "ymax")):
                out.append((d["xmin"], d["ymin"], d["xmax"], d["ymax"]))
    return out


def covered(gt, det):
    """Share of the ground-truth box that a detected box covers (best one)."""
    gx0, gy0, gx1, gy1 = gt
    area = max(1.0, (gx1 - gx0) * (gy1 - gy0))
    best = 0.0
    for x0, y0, x1, y1 in det:
        iw = min(gx1, x1) - max(gx0, x0)
        ih = min(gy1, y1) - max(gy0, y0)
        if iw > 0 and ih > 0:
            best = max(best, iw * ih / area)
    return best


# ---------- model parts ----------

def det_input(img, det_max):
    import numpy as np

    w, h = img.size
    scale = min(1.0, det_max / max(w, h))
    nw = max(32, int(round(w * scale / 32.0)) * 32)
    nh = max(32, int(round(h * scale / 32.0)) * 32)
    arr = np.asarray(img.convert("RGB").resize((nw, nh)), dtype="float32")[:, :, ::-1] / 255.0
    arr = (arr - np.array([0.485, 0.456, 0.406], dtype="float32")) / np.array([0.229, 0.224, 0.225], dtype="float32")
    return arr.transpose(2, 0, 1)[None].astype("float32"), nw / w, nh / h


def rec_input(img):
    import numpy as np

    w, h = img.size
    new_w = max(8, min(MAX_REC_WIDTH, int(math.ceil(REC_HEIGHT * w / max(1, h)))))
    arr = np.asarray(img.convert("RGB").resize((new_w, REC_HEIGHT)), dtype="float32")[:, :, ::-1]
    arr = (arr / 255.0 - 0.5) / 0.5
    return arr.transpose(2, 0, 1)[None].astype("float32")


def read_receipt(img, det, rec, chars, det_max):
    x, sx, sy = det_input(img, det_max)
    t0 = time.perf_counter()
    prob = det["sess"].run(None, {det["name"]: x})[0][0, 0]
    boxes = boxes_from_map(prob)
    det_ms = (time.perf_counter() - t0) * 1000
    W, H = img.size
    scaled = [(x0 / sx, y0 / sy, x1 / sx, y1 / sy) for x0, y0, x1, y1 in boxes]
    items = []
    t1 = time.perf_counter()
    for x0, y0, x1, y1 in scaled:
        box = (max(0, int(x0)), max(0, int(y0)), min(W, int(math.ceil(x1))), min(H, int(math.ceil(y1))))
        if box[2] - box[0] < 4 or box[3] - box[1] < 4:
            continue
        logits = rec["sess"].run(None, {rec["name"]: rec_input(img.crop(box))})[0][0]
        items.append((x0, y0, x1, y1, ctc_decode(logits, chars).strip()))
    rec_ms = (time.perf_counter() - t1) * 1000
    return group_rows(items), scaled, det_ms, rec_ms


def find_dir(root, name):
    for dp, dn, _ in os.walk(root):
        if name in dn:
            return os.path.join(dp, name)
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True, help="folder that contains images, gdt and info_data (any depth)")
    ap.add_argument("--n", type=int, default=60)
    ap.add_argument("--det-max", type=int, default=1600)
    ap.add_argument("--out", default="results_full")
    ap.add_argument("--models", default=None, help="folder with det.onnx, rec.onnx, dict.txt (default: the app's assets/ppocr)")
    args = ap.parse_args()

    import onnxruntime as ort
    from PIL import Image

    here = os.path.dirname(os.path.abspath(__file__))
    models = args.models or os.path.join(here, "..", "app", "src", "main", "assets", "ppocr")
    for f in ("det.onnx", "rec.onnx", "dict.txt"):
        if not os.path.exists(os.path.join(models, f)):
            sys.exit(f"Missing {f} in {models}. Run Run_Paddle_Test.bat first, or pass --models.")
    with open(os.path.join(models, "dict.txt"), encoding="utf-8") as f:
        chars = [l.rstrip("\n") for l in f if l.rstrip("\n") != ""]
    ort.set_default_logger_severity(3)
    so = ort.SessionOptions()
    so.log_severity_level = 3
    det_s = ort.InferenceSession(os.path.join(models, "det.onnx"), sess_options=so, providers=["CPUExecutionProvider"])
    rec_s = ort.InferenceSession(os.path.join(models, "rec.onnx"), sess_options=so, providers=["CPUExecutionProvider"])
    det = {"sess": det_s, "name": det_s.get_inputs()[0].name}
    rec = {"sess": rec_s, "name": rec_s.get_inputs()[0].name}

    img_dir, dir_a, dir_b = (find_dir(args.data, n) for n in ("images", "info_data", "gdt"))
    if not img_dir or not (dir_a or dir_b):
        sys.exit(f"Could not find the 'images' folder and 'info_data' / 'gdt' folders under {args.data}")
    json_dirs = [d for d in (dir_a, dir_b) if d]
    ids = sorted(os.path.splitext(f)[0] for f in os.listdir(img_dir) if f.lower().endswith((".jpg", ".jpeg", ".png")))
    ids = [i for i in ids if any(os.path.exists(os.path.join(d, i + ".json")) for d in json_dirs)][: args.n]
    if not ids:
        sys.exit("No image has a matching json in info_data or gdt.")
    print(f"Testing {len(ids)} receipts, detector longest side {args.det_max} ...")

    os.makedirs(os.path.join(args.out, "ocr_text"), exist_ok=True)
    rows = []
    det_hits = {"date": [0, 0], "total": [0, 0]}
    for k, rid in enumerate(ids, 1):
        path = next(os.path.join(img_dir, rid + e) for e in (".jpg", ".jpeg", ".png") if os.path.exists(os.path.join(img_dir, rid + e)))
        img = Image.open(path).convert("RGB")
        files = [load_json(os.path.join(d, rid + ".json")) for d in json_dirs]
        truth = next((x for x in files if is_truth(x)), None)
        g = next((x for x in files if x is not None and x is not truth), {}) or {}
        if truth is None:
            print(f"  {rid}: no key-information json (company/date/address/total), skipped")
            continue
        lines, boxes, det_ms, rec_ms = read_receipt(img, det, rec, chars, args.det_max)
        with open(os.path.join(args.out, "ocr_text", rid + ".txt"), "w", encoding="utf-8") as f:
            f.write("\n".join(lines))
        r = score_fields(truth, lines)
        if True:
            for key in ("date", "total"):
                for bx in box_list(g.get(key)):
                    det_hits[key][1] += 1
                    det_hits[key][0] += covered(bx, boxes) >= 0.7
        rows.append([rid, " | ".join(as_list(truth.get("company"))), " | ".join(as_list(truth.get("date"))), " | ".join(as_list(truth.get("total"))),
                     int(r["total_hit"]), int(r["total_dot_lost"]), int(r["date_hit"]),
                     round(r["company"], 2), round(r["address"], 2), len(lines), round(det_ms), round(rec_ms)])
        if k % 10 == 0:
            print(f"  {k}/{len(ids)}")

    with open(os.path.join(args.out, "per_receipt.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["id", "company", "date", "total", "total_found", "total_dot_lost", "date_found",
                    "company_match", "address_match", "lines", "detect_ms", "read_ms"])
        w.writerows(rows)

    if not rows:
        sys.exit("No receipt had a key-information json, nothing to score.")
    n = len(rows)
    tot = sum(r[4] for r in rows)
    lost = sum(r[5] for r in rows)
    dat = sum(r[6] for r in rows)
    comp = sum(1 for r in rows if r[7] >= 0.85)
    addr = sum(1 for r in rows if r[8] >= 0.8)
    summary = [
        f"Receipts: {n}   detector longest side: {args.det_max}",
        f"Total found exactly: {tot}/{n} ({100 * tot / n:.1f}%)   (total seen only with the decimal point lost: {lost})",
        f"Date found exactly: {dat}/{n} ({100 * dat / n:.1f}%)",
        f"Company found (85% similar or better): {comp}/{n} ({100 * comp / n:.1f}%)",
        f"Address found (80% similar or better): {addr}/{n} ({100 * addr / n:.1f}%)",
    ]
    for key in ("date", "total"):
        h, t = det_hits[key]
        if t:
            summary.append(f"Detector covered the {key} boxes: {h}/{t} ({100 * h / t:.1f}%)")
    summary.append(f"Average time per receipt: detect {sum(r[10] for r in rows) / n:.0f} ms, read {sum(r[11] for r in rows) / n:.0f} ms (laptop CPU)")
    with open(os.path.join(args.out, "summary.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(summary) + "\n")
    misses = [r for r in rows if not r[4] or not r[6]]
    with open(os.path.join(args.out, "misses.txt"), "w", encoding="utf-8") as f:
        for r in misses[:60]:
            f.write(f"{r[0]}: total {r[3]} {'OK' if r[4] else ('DOT LOST' if r[5] else 'MISSING')}, date {r[2]} {'OK' if r[6] else 'MISSING'}  (see ocr_text/{r[0]}.txt)\n")
    print("\n" + "\n".join(summary))
    print(f"\nFiles written to: {os.path.abspath(args.out)}")


if __name__ == "__main__":
    main()