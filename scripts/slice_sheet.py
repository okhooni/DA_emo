#!/usr/bin/env python3
"""
DA 이모티콘 3x4 시트 자동 분할 및 배경/모눈 제거 스크립트 (Phase 3 업그레이드용)
사용법:
  python scripts/slice_sheet.py --input chess.png --pack-id chess --title "체스 데이트" --out remote-packs
"""
import argparse
import json
import os
import numpy as np
from PIL import Image, ImageFilter
from scipy import ndimage


def build_grid_mask(arr):
    g = arr.mean(axis=2)
    s = arr.max(axis=2) - arr.min(axis=2)
    is_grey = (s <= 6) & (g >= 150) & (g <= 238)
    gy = np.zeros(arr.shape[0], dtype=bool)
    gx = np.zeros(arr.shape[1], dtype=bool)
    for y in np.where(is_grey.mean(axis=1) > 0.20)[0]:
        gy[max(0, y - 1):min(arr.shape[0], y + 2)] = True
    for x in np.where(is_grey.mean(axis=0) > 0.20)[0]:
        gx[max(0, x - 1):min(arr.shape[1], x + 2)] = True
    return gy[:, None] | gx[None, :]


def detect_art_start_y(arr, x0, x1, y_top, y_bot):
    sub = arr[y_top:y_bot, x0:x1]
    sat = sub.max(axis=2) - sub.min(axis=2)
    color_counts = (sat > 20).sum(axis=1)
    for dy in range(len(color_counts) - 2):
        if color_counts[dy] >= 6 and color_counts[dy + 1] >= 6:
            return max(y_top, y_top + dy - 2)
    return y_top + int((y_bot - y_top) * 0.35)


def extract_sticker(full_arr, grid_mask, x0, y0, x1, y1):
    crop = full_arr[y0:y1, x0:x1].copy()
    gmask = grid_mask[y0:y1, x0:x1].copy()
    h, w, _ = crop.shape
    gray = crop.mean(axis=2)
    sat = crop.max(axis=2) - crop.min(axis=2)

    bg_cand = (
        ((gray >= 228) & (sat <= 12)) |
        (gmask & (sat <= 12) & (gray >= 135)) |
        ((gray >= 205) & (sat <= 8))
    )
    is_colored = (sat > 18) & (gray < 238)
    thick_dark = ndimage.binary_opening(gray < 110, structure=np.ones((5, 5)))
    dist_to_thick = ndimage.distance_transform_edt(~(is_colored | thick_dark))

    ys_grid, _ = np.ogrid[:h, :w]
    arc_wings = (ys_grid > int(h * 0.28)) & (dist_to_thick > 4.0) & (~is_colored)
    arc_bottom = (ys_grid >= h - 18) & (dist_to_thick > 2.8) & (~is_colored)
    bg_cand2 = bg_cand | arc_wings | arc_bottom

    struct4 = np.array([[0, 1, 0], [1, 1, 1], [0, 1, 0]], dtype=bool)
    seeds = np.zeros((h, w), dtype=bool)
    seeds[0, :] = bg_cand2[0, :]
    seeds[-1, :] = bg_cand2[-1, :]
    seeds[:, 0] = bg_cand2[:, 0]
    seeds[:, -1] = bg_cand2[:, -1]
    ext_bg = ndimage.binary_propagation(seeds, structure=struct4, mask=bg_cand2)

    interior_cand = bg_cand & (~ext_bg)
    lbl_ib, num_ib = ndimage.label(interior_cand)
    trapped_bg = np.zeros((h, w), dtype=bool)
    for idx in range(1, num_ib + 1):
        comp = (lbl_ib == idx)
        area = int(comp.sum())
        if area < 20:
            continue
        ys_c, xs_c = np.where(comp)
        has_grid = int((comp & gmask & (sat <= 8) & (gray >= 150) & (gray <= 236)).sum())
        if (w * 0.25 <= xs_c.mean() <= w * 0.75) and (ys_c.mean() >= h * 0.32) and (has_grid >= 3 or area >= 120):
            trapped_bg |= comp

    trapped_halo = ndimage.binary_dilation(trapped_bg, iterations=1) & (sat <= 12) & (gray >= 165)
    fg = ~(ext_bg | trapped_bg | trapped_halo)

    lbl_fg, num_fg = ndimage.label(fg)
    keep_fg = np.zeros((h, w), dtype=bool)
    for idx in range(1, num_fg + 1):
        comp = (lbl_fg == idx)
        area = int(comp.sum())
        ys_c, _ = np.where(comp)
        colored_px = int((sat[comp] > 18).sum())
        if area >= 220 or (colored_px >= 6 and area >= 18):
            if not (ys_c.mean() > 0.52 * h and colored_px < 10 and area < 160):
                keep_fg |= comp

    ys, xs = np.where(keep_fg)
    sub_rgb = crop[ys.min():ys.max() + 1, xs.min():xs.max() + 1]
    sub_mask = keep_fg[ys.min():ys.max() + 1, xs.min():xs.max() + 1]

    pad = 8
    padded_rgb = np.full((sub_rgb.shape[0] + 2 * pad, sub_rgb.shape[1] + 2 * pad, 3), 255, dtype=np.uint8)
    padded_rgb[pad:-pad, pad:-pad] = sub_rgb
    padded_fg = np.zeros((sub_mask.shape[0] + 2 * pad, sub_mask.shape[1] + 2 * pad), dtype=bool)
    padded_fg[pad:-pad, pad:-pad] = sub_mask

    yy, xx = np.ogrid[-4:5, -4:5]
    border_mask = ndimage.binary_dilation(padded_fg, structure=(xx * xx + yy * yy) <= 16)
    out_rgb = np.full_like(padded_rgb, 255)
    out_rgb[padded_fg] = padded_rgb[padded_fg]
    alpha_img = Image.fromarray((border_mask.astype(np.uint8) * 255), mode="L").filter(ImageFilter.GaussianBlur(0.55))
    out_alpha = np.array(alpha_img)
    out_alpha[padded_fg] = 255

    sticker = Image.fromarray(np.dstack([out_rgb, out_alpha]), mode="RGBA")
    scale = min(468 / sticker.width, 468 / sticker.height)
    sticker = sticker.resize((max(1, int(round(sticker.width * scale))), max(1, int(round(sticker.height * scale)))), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    canvas.paste(sticker, ((512 - sticker.width) // 2, (512 - sticker.height) // 2), sticker)
    return canvas


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True, help="3x4 이모티콘 시트 이미지 경로")
    parser.add_argument("--pack-id", required=True, help="영문 팩 ID (예: chess, vacance)")
    parser.add_argument("--title", required=True, help="앱 탭 표시명 (예: 체스 데이트)")
    parser.add_argument("--out", default="remote-packs", help="출력 폴더 (기본: remote-packs)")
    args = parser.parse_args()

    arr = np.array(Image.open(args.input).convert("RGB"))
    h, w, _ = arr.shape
    gmask = build_grid_mask(arr)

    pack_dir = os.path.join(args.out, args.pack_id)
    os.makedirs(pack_dir, exist_ok=True)

    row_bands = [
        (int(h * 0.03), int(h * 0.245)),
        (int(h * 0.265), int(h * 0.49)),
        (int(h * 0.515), int(h * 0.758)),
        (int(h * 0.78), h),
    ]
    col_bands = [(4, w // 3 - 1), (w // 3 + 1, 2 * w // 3 - 1), (2 * w // 3 + 1, w - 4)]

    stickers = []
    idx = 1
    for y_top, y_bot in row_bands:
        for x0, x1 in col_bands:
            art_y0 = detect_art_start_y(arr, x0, x1, y_top, y_bot)
            im = extract_sticker(arr, gmask, x0, art_y0, x1, y_bot)
            sid = f"{args.pack_id}_{idx:02d}"
            rel = f"{args.pack_id}/{sid}.png"
            im.save(os.path.join(args.out, rel), optimize=True)
            stickers.append({"id": sid, "label": f"{args.title} {idx}", "file": rel, "mime": "image/png"})
            idx += 1

    manifest_path = os.path.join(args.out, "manifest.json")
    if os.path.exists(manifest_path):
        with open(manifest_path, "r", encoding="utf-8") as f:
            manifest = json.load(f)
    else:
        manifest = {"version": 1, "packs": []}

    manifest["version"] = manifest.get("version", 1) + 1
    manifest["packs"] = [p for p in manifest.get("packs", []) if p["id"] != args.pack_id]
    manifest["packs"].append({"id": args.pack_id, "title": args.title, "stickers": stickers})
    with open(manifest_path, "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
    print(f"완료: {len(stickers)}장 추출 -> {manifest_path}")


if __name__ == "__main__":
    main()
