"""
播放页沉浸式背景（LyricsBackdrop 流光场 + CoverStage 封面光晕）在 1080p 电视上的成像模拟。

按代码里的实际参数复现现状：
- Coil 取图：BitmapFactory inSampleSize = highestOneBit(src / dst)。JPEG 由 libjpeg-turbo 按 1/2..1/8 缩放解码
  （等于块平均），超出 8 的倍数和 PNG 一样由 SkSampledCodec 隔行隔列抽点；剩下的比例用 inScaled 双线性缩到目标。
- 封面层：24px 小图画进 1/8 分辨率的节点（边长 = 长边 × 1.7），Android 12+ 用 RenderEffect 模糊
  （σ = 长边 3.5%），Android 9–11 不模糊；节点旋转后画进 1/4 分辨率的流光层，透明度 0.42。
- 四团色光：颜色取自封面（Score），取不满时用播放页配色补，明度夹到 tone 30..72，Screen 混合。
- 电视遮罩：横向 0.22 / 0.56 / 0.78，底部 40% 再压到 0.70。
- 封面光晕：封面边长 1.7 倍、饱和度 1.4、透明度 0.62。Android 12+ 用 96px 裁圆后模糊；Android 9–11 用 24px
  直接放大再径向渐隐。

改进方案（各 Android 版本一致）：128px 软件位图 → 面积平均到 64px → 软件高斯 → 高光软压，
底图和光晕都用这张取样；光团取不满时用底图对应区域的平均色。

用法：python docs/measurement-scripts/backdrop_sim.py <输出目录>
"""

import io
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import gaussian_filter

FIELD_DOWN = 4  # TV_FIELD_DOWNSCALE
COVER_DOWN = 8  # COVER_DOWNSCALE
COVER_SCALE = 1.7
SURFACE = np.array([0.075, 0.068, 0.090])  # 深色 surface（tone≈6）

# 改进方案参数
TEX_SIDE = 64
TEX_SIGMA = 0.05  # 封面边长的比例
KNEE = 0.30  # 线性亮度，约 tone 62
CEILING = 0.50  # 线性亮度，约 tone 76
REGION_TONE_MAX = 56

rng = np.random.default_rng(7)


# ───────────────────────── 测试封面 ─────────────────────────

def font(size, bold=True):
    return ImageFont.truetype("C:/Windows/Fonts/msyhbd.ttc" if bold else "C:/Windows/Fonts/msyh.ttc", size)


def jpeg(pil, q):
    buf = io.BytesIO()
    pil.save(buf, "JPEG", quality=q, subsampling=2)
    buf.seek(0)
    return Image.open(buf).convert("RGB")


def cover_night(n=500):
    """夜景：暗底、颗粒噪点、一盏亮灯、星点、霓虹、白色标题，低质量 JPEG。"""
    y, x = np.mgrid[0:n, 0:n] / n
    img = np.zeros((n, n, 3))
    img[..., 0] = 0.06 + 0.22 * x * (1 - y)
    img[..., 1] = 0.05 + 0.08 * (1 - y)
    img[..., 2] = 0.16 + 0.30 * (1 - y)
    d = np.hypot(x - 0.3, y - 0.38)
    img += np.exp(-(d / 0.028) ** 2)[..., None] * np.array([1.0, 0.92, 0.7])
    img += 0.35 * np.exp(-(d / 0.09) ** 2)[..., None] * np.array([1.0, 0.75, 0.4])
    band = np.exp(-((y - 0.62 - 0.05 * np.sin(x * 9)) / 0.012) ** 2) * (x > 0.45)
    img += band[..., None] * np.array([1.0, 0.15, 0.55])
    for _ in range(140):
        sx, sy = rng.integers(0, n, 2)
        if sy < n * 0.55:
            r = rng.integers(1, 3)
            img[max(0, sy - r):sy + r, max(0, sx - r):sx + r] += 0.9
    img += rng.normal(0, 0.07, img.shape)
    pil = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8))
    dr = ImageDraw.Draw(pil)
    dr.text((int(n * 0.08), int(n * 0.80)), "MIDNIGHT", font=font(int(n * 0.11)), fill=(245, 245, 245))
    dr.text((int(n * 0.08), int(n * 0.92)), "city lights · remastered", font=font(int(n * 0.04), False), fill=(220, 220, 230))
    return jpeg(pil, 22), "jpeg"


def cover_bright(n=300):
    """亮色低分辨率：浅底大色块 + 黑字，300px 低质量 JPEG。"""
    pil = Image.new("RGB", (n, n), (236, 228, 214))
    dr = ImageDraw.Draw(pil)
    dr.ellipse((n * 0.18, n * 0.12, n * 0.78, n * 0.72), fill=(226, 64, 52))
    dr.rectangle((n * 0.55, n * 0.48, n * 0.95, n * 0.62), fill=(30, 90, 170))
    dr.text((n * 0.08, n * 0.78), "SUMMER", font=font(int(n * 0.12)), fill=(20, 20, 24))
    arr = np.asarray(pil) / 255.0 + rng.normal(0, 0.03, (n, n, 3))
    return jpeg(Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8)), 30), "jpeg"


def cover_confetti(n=1000):
    """细碎彩色图案的 PNG：大量小色点，检验抽样走样。"""
    img = np.full((n, n, 3), [0.10, 0.11, 0.16])
    palette = np.array([[1, .85, .2], [.2, .9, 1], [1, .3, .6], [.95, .95, .95], [.5, 1, .4]])
    for _ in range(2600):
        cx, cy = rng.integers(0, n, 2)
        r = rng.integers(3, 9)
        img[max(0, cy - r):cy + r, max(0, cx - r):cx + r] = palette[rng.integers(0, len(palette))]
    return Image.fromarray((img * 255).astype(np.uint8)), "png"


def cover_gray(n=240):
    """低彩度低画质：黑白老照片翻拍，240px、强压缩，取色取不到种子色。"""
    y, x = np.mgrid[0:n, 0:n] / n
    g = 0.22 + 0.20 * np.exp(-((x - 0.5) ** 2 + (y - 0.42) ** 2) / 0.05) - 0.10 * y
    g += 0.50 * np.exp(-((x - 0.5) ** 2 / 0.012 + (y - 0.40) ** 2 / 0.02))
    g += rng.normal(0, 0.05, g.shape)
    img = np.stack([g, g * 0.99, g * 0.97], -1)
    return jpeg(Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8)), 18), "jpeg"


COVERS = {
    "night": ("夜景 · 500px 低质量 JPEG", cover_night),
    "bright": ("亮色 · 300px JPEG", cover_bright),
    "confetti": ("细碎图案 · 1000px PNG", cover_confetti),
    "gray": ("黑白翻拍 · 240px 强压缩", cover_gray),
}


# ───────────────────────── Android / Coil 取图 ─────────────────────────

def highest_one_bit(v):
    return 1 << (max(v, 1).bit_length() - 1)


def box(arr, k):
    h, w = arr.shape[0] // k, arr.shape[1] // k
    return arr[:h * k, :w * k].reshape(h, k, w, k, -1).mean(axis=(1, 3))


def sample(arr, u, v):
    """双线性取样，越界按边缘夹住。u、v 是以像素中心为整数的坐标。"""
    ih, iw = arr.shape[:2]
    x0 = np.floor(u).astype(int)
    y0 = np.floor(v).astype(int)
    fx = (u - x0)[..., None]
    fy = (v - y0)[..., None]
    x0c, x1c = np.clip(x0, 0, iw - 1), np.clip(x0 + 1, 0, iw - 1)
    y0c, y1c = np.clip(y0, 0, ih - 1), np.clip(y0 + 1, 0, ih - 1)
    return (arr[y0c, x0c] * (1 - fx) * (1 - fy) + arr[y0c, x1c] * fx * (1 - fy)
            + arr[y1c, x0c] * (1 - fx) * fy + arr[y1c, x1c] * fx * fy)


def bilinear_resize(arr, ow, oh):
    """Skia kLinear、不带 mipmap：只在输出像素中心做双线性取样（缩小时同样会漏像素）。"""
    ih, iw = arr.shape[:2]
    u = (np.arange(ow) + 0.5) * iw / ow - 0.5
    v = (np.arange(oh) + 0.5) * ih / oh - 0.5
    return sample(arr, *np.meshgrid(u, v))


def coil_decode(pil, fmt, target):
    arr = np.asarray(pil, dtype=np.float64) / 255.0
    s = highest_one_bit(arr.shape[1] // target)
    native = min(s, 8) if fmt == "jpeg" else 1
    if native > 1:
        arr = box(arr, native)
    rest = s // native
    if rest > 1:
        start = rest // 2
        arr = arr[start::rest, start::rest][: arr.shape[0] // rest, : arr.shape[1] // rest]
    if arr.shape[1] != target:
        arr = bilinear_resize(arr, target, target)
    return arr


# ───────────────────────── 颜色工具 ─────────────────────────

M_XYZ = np.array([[0.4124, 0.3576, 0.1805], [0.2126, 0.7152, 0.0722], [0.0193, 0.1192, 0.9505]])
WHITE = np.array([0.95047, 1.0, 1.08883])
LUMA = np.array([0.2126, 0.7152, 0.0722])


def srgb_to_linear(c):
    return np.where(c <= 0.04045, c / 12.92, ((np.maximum(c, 0) + 0.055) / 1.055) ** 2.4)


def linear_to_srgb(c):
    c = np.clip(c, 0, 1)
    return np.where(c <= 0.0031308, c * 12.92, 1.055 * c ** (1 / 2.4) - 0.055)


def to_lab(rgb):
    xyz = srgb_to_linear(np.asarray(rgb, dtype=np.float64)) @ M_XYZ.T / WHITE
    f = np.where(xyz > 216 / 24389, np.cbrt(xyz), (24389 / 27 * xyz + 16) / 116)
    return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)


def from_lab(lab):
    fy = (lab[..., 0] + 16) / 116
    f = np.stack([fy + lab[..., 1] / 500, fy, fy - lab[..., 2] / 200], -1)
    xyz = np.where(f ** 3 > 216 / 24389, f ** 3, (116 * f - 16) / (24389 / 27)) * WHITE
    return linear_to_srgb(xyz @ np.linalg.inv(M_XYZ).T)


def lch(l, c, h):
    return from_lab(np.array([l, c * math.cos(math.radians(h)), c * math.sin(math.radians(h))]))


def clamp_tone(rgb, lo=30.0, hi=72.0):
    lab = to_lab(rgb)
    lab[..., 0] = np.clip(lab[..., 0], lo, hi)
    return from_lab(lab)


def saturate(rgb, s):
    lum = rgb @ np.array([0.213, 0.715, 0.072])
    return np.clip(lum[..., None] + (rgb - lum[..., None]) * s, 0, 1)


def soft_highlights(tex):
    """线性亮度超过 KNEE 的部分软压到 CEILING 以下，按比例缩 RGB，色度不动。"""
    lin = srgb_to_linear(tex)
    y = lin @ LUMA
    span = CEILING - KNEE
    y2 = np.where(y > KNEE, KNEE + span * (1 - np.exp(-(y - KNEE) / span)), y)
    return linear_to_srgb(lin * (y2 / np.maximum(y, 1e-6))[..., None])


# ───────────────────────── 改进：软件取样 ─────────────────────────

def backdrop_texture(pil, fmt):
    """128px 软件位图（与取色共用）→ 面积平均到 TEX_SIDE → 高斯（封面边长的 TEX_SIGMA）→ 高光软压。"""
    tex = box(coil_decode(pil, fmt, 128), 128 // TEX_SIDE)
    sigma = TEX_SIDE * TEX_SIGMA
    tex = np.stack([gaussian_filter(tex[..., c], sigma, mode="nearest") for c in range(3)], -1)
    return soft_highlights(tex)


def halo_texture(pil, fmt, small):
    """光晕：同一张 128px 取样面积平均，裁圆、饱和度 1.4，再按原型的 σ（封面边长 30/280）在软件里模糊。"""
    s128 = coil_decode(pil, fmt, 128)
    circle = round(small * 0.92 * 1.12 / 1.7)
    himg = saturate(soft_highlights(bilinear_resize(box(s128, 2), circle, circle)), 1.4)
    yy, xx = np.mgrid[0:circle, 0:circle] + 0.5
    mask = np.clip(circle / 2 - np.hypot(xx - circle / 2, yy - circle / 2) + 0.5, 0, 1)[..., None]
    node = np.zeros((small, small, 4))
    o = (small - circle) // 2
    node[o:o + circle, o:o + circle, :3] = himg * mask
    node[o:o + circle, o:o + circle, 3:] = mask
    return blur_premul(node, small / 1.7 * (30 / 280))


def region_colors(tex):
    """底图上四团光各自所在区域的平均色（左上、右中、左下、右上）。"""
    n = tex.shape[0]
    h = n // 2
    regions = [tex[:h, :h], tex[h // 2:h // 2 + h, h:], tex[h:, :h], tex[:h, h:]]
    return [r.reshape(-1, 3).mean(0) for r in regions]


# ───────────────────────── 光团取色 ─────────────────────────

def score_colors(pil, fmt):
    """粗略模拟 Score：128px 取样，滤掉彩度 < 5 和占比 < 1% 的颜色，按色相分桶挑占比高的，色相至少隔 30°。"""
    arr = coil_decode(pil, fmt, 128).reshape(-1, 3)
    lab = to_lab(arr)
    chroma = np.hypot(lab[:, 1], lab[:, 2])
    hue = np.degrees(np.arctan2(lab[:, 2], lab[:, 1])) % 360
    keep = chroma >= 5
    if keep.mean() <= 0.01:
        return []
    bins = (hue[keep] // 15).astype(int)
    counts = np.bincount(bins, minlength=24) / len(arr)
    picks = []
    for b in np.argsort(-counts):
        if counts[b] < 0.01 or len(picks) >= 4:
            break
        h = b * 15 + 7.5
        if all(min(abs(h - p), 360 - abs(h - p)) >= 30 for p, _ in picks):
            picks.append((h, arr[keep.nonzero()[0][bins == b]].mean(0)))
    return [c for _, c in picks]


# 灰封面取不到种子色时，播放页配色沿用上一首的种子（这里设上一首是红色封面）：
# Vibrant 深色 primary / tertiary / secondary 在 tone 80，primaryContainer 在 tone 30
FALLBACK_SCHEME = [lch(80, 48, 30), lch(80, 40, 95), lch(80, 20, 30), lch(30, 40, 30)]


def blob_colors(pil, fmt, mode):
    picked = score_colors(pil, fmt)
    region = region_colors(backdrop_texture(pil, fmt)) if mode == "new" else None
    out = []
    for i in range(4):
        if i < len(picked):
            out.append(clamp_tone(picked[i]))
        elif region is not None:
            out.append(clamp_tone(region[i], hi=REGION_TONE_MAX))
        else:
            out.append(clamp_tone(FALLBACK_SCHEME[i]))
    return out


# ───────────────────────── 绘制 ─────────────────────────

def blur_premul(rgba, sigma):
    """RenderEffect 模糊（TileMode.Decal）：预乘 RGBA 一起模糊，图层外当透明。"""
    pad = int(sigma * 3) + 2
    p = np.pad(rgba, ((pad, pad), (pad, pad), (0, 0)))
    p = np.stack([gaussian_filter(p[..., c], sigma, mode="constant") for c in range(4)], -1)
    return p[pad:-pad, pad:-pad]


def layer_sample(node_rgba, fw, fh, center, scale, angle_deg):
    """把节点按图层属性（绕节点中心缩放、旋转）画进 fw×fh 的画布，双线性取样，节点外透明。"""
    side_h, side_w = node_rgba.shape[:2]
    xs, ys = np.meshgrid(np.arange(fw) + 0.5, np.arange(fh) + 0.5)
    a = math.radians(angle_deg)
    dx = (xs - center[0]) / scale
    dy = (ys - center[1]) / scale
    nx = math.cos(a) * dx + math.sin(a) * dy + side_w / 2 - 0.5
    ny = -math.sin(a) * dx + math.cos(a) * dy + side_h / 2 - 0.5
    return sample(np.pad(node_rgba, ((1, 1), (1, 1), (0, 0))), nx + 1, ny + 1)


BLOBS = [  # FlowBlobs 在相位 0 时的位置、半径（长边比例）、透明度
    (0.26, 0.24 + 0.13 * math.sin(1.1), 0.66, 0.36),
    (0.76 + 0.18 * math.sin(2), 0.6 + 0.18 * math.sin(0.3), 0.60, 0.28),
    (0.34 + 0.25 * math.sin(4), 0.84 + 0.1 * math.sin(2.2), 0.56, 0.25),
    (0.72 + 0.15 * math.sin(1), 0.16 + 0.14 * math.sin(3), 0.36, 0.16),
]


def draw_blobs(field, colors):
    fh, fw = field.shape[:2]
    m = max(fw, fh)
    xs, ys = np.meshgrid(np.arange(fw) + 0.5, np.arange(fh) + 0.5)
    for (bx, by, br, ba), c in zip(BLOBS, colors):
        t = np.hypot(xs - bx * fw, ys - by * fh) / (br * m)
        prof = np.interp(t, [0, 0.45, 1], [1, 0.55, 0]) * (t <= 1)
        s = np.asarray(c)[None, None, :] * (prof * ba)[..., None]
        field = field + s * (1 - field)  # Screen
    return field


DEVICES = {
    # 宽、高（像素）、密度、流光层缩小倍数、wide、遮罩、封面（dp：左、上、边长；None 表示水平居中）、歌词区
    "tv": dict(w=1920, h=1080, density=2.0, down=4, wide=True, scrim="tv", cover=(72, 50, 280), lyrics=(0.53, 0.20, 120, 68)),
    "phone": dict(w=1080, h=2400, density=2.75, down=2, wide=False, scrim="phone", cover=(None, 96, 312), lyrics=(0.08, 0.62, 150, 66)),
    "tablet": dict(w=2560, h=1600, density=2.0, down=2, wide=True, scrim="wide", cover=(96, 120, 420), lyrics=(0.52, 0.24, 140, 72)),
}


def apply_scrim(img, kind):
    h, w = img.shape[:2]
    xs = (np.arange(w) + 0.5) / w
    ys = (np.arange(h) + 0.5) / h
    if kind == "tv":
        layers = [np.interp(xs, [0, 0.5, 1], [0.22, 0.56, 0.78])[None, :, None],
                  np.interp(ys, [0.6, 1], [0, 0.70])[:, None, None]]
    elif kind == "wide":
        layers = [np.interp(xs, [0, 0.46, 1], [0.18, 0.40, 0.74])[None, :, None]]
    else:
        layers = [np.interp(ys, [0, 0.46, 1], [0.12, 0.28, 0.84])[:, None, None]]
    for a in layers:
        img = img * (1 - a) + SURFACE * a
    return img


def render(pil, fmt, mode, device="tv", angle=24.0):
    """mode: 'now30'（Android 9–11 现状）、'now31'（Android 12+ 现状）、'new'（改进后，各版本一致）。"""
    d = DEVICES[device]
    w, h, down = d["w"], d["h"], d["down"]
    fw, fh = w // down, h // down
    field = np.ones((fh, fw, 3)) * SURFACE
    # 封面层：节点相对屏幕是 1/8，相对流光层放大 8/down 倍；宽屏居中，竖屏中心在 38% 高度
    side = round(max(fw, fh) * COVER_SCALE / (COVER_DOWN / down))
    tex = backdrop_texture(pil, fmt) if mode == "new" else coil_decode(pil, fmt, 24)
    node = np.concatenate([bilinear_resize(tex, side, side), np.ones((side, side, 1))], -1)
    if mode == "now31":
        node = blur_premul(node, side * 0.035 / COVER_SCALE)
    center = (fw / 2, fh * (0.5 if d["wide"] else 0.38))
    sheet = layer_sample(node, fw, fh, center, COVER_DOWN / down, angle)
    field = sheet[..., :3] * 0.42 + field * (1 - 0.42 * sheet[..., 3:4])
    field = draw_blobs(field, blob_colors(pil, fmt, mode))
    u = (np.arange(w) + 0.5) / down - 0.5
    v = (np.arange(h) + 0.5) / down - 0.5
    img = apply_scrim(sample(field, *np.meshgrid(u, v)), d["scrim"])
    # 封面光晕
    left, top, side_dp = d["cover"]
    cover_px = round(side_dp * d["density"])
    x0 = (w - cover_px) / 2 if left is None else left * d["density"]
    cx, cy = x0 + cover_px / 2, top * d["density"] + cover_px / 2
    small = math.ceil(cover_px * 1.7 / 4)
    if mode == "now31":
        circle = round(small * 0.92 * 1.12 / 1.7)
        himg = bilinear_resize(saturate(coil_decode(pil, fmt, 96), 1.4), circle, circle)
        yy, xx = np.mgrid[0:circle, 0:circle] + 0.5
        mask = np.clip(circle / 2 - np.hypot(xx - circle / 2, yy - circle / 2) + 0.5, 0, 1)[..., None]
        node = np.zeros((small, small, 4))
        o = (small - circle) // 2
        node[o:o + circle, o:o + circle, :3] = himg * mask
        node[o:o + circle, o:o + circle, 3:] = mask
        node = blur_premul(node, small / 1.7 * (30 / 280))
    elif mode == "now30":
        himg = saturate(bilinear_resize(coil_decode(pil, fmt, 24), small, small), 1.4)
        yy, xx = np.mgrid[0:small, 0:small] + 0.5
        t = np.hypot(xx - small / 2, yy - small / 2) / (small / 2)
        fall = np.interp(t, [0, 0.5, 0.72, 1], [1, 0.8, 0.3, 0])[..., None]
        node = np.concatenate([himg * fall, fall], -1)
    else:
        node = halo_texture(pil, fmt, small)
    halo = layer_sample(node, w, h, (cx, cy), 4.0, 0)
    img = halo[..., :3] * 0.62 + img * (1 - halo[..., 3:] * 0.62)
    # 封面本体与几行歌词，只为看清楚背景在界面里的样子
    out = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8)).convert("RGBA")
    cov = pil.resize((cover_px, cover_px), Image.LANCZOS)
    m = Image.new("L", (cover_px, cover_px), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, cover_px - 1, cover_px - 1), radius=int(28 * d["density"]), fill=255)
    out.paste(cov, (int(cx - cover_px / 2), int(cy - cover_px / 2)), m)
    text = Image.new("RGBA", out.size, (0, 0, 0, 0))
    dr = ImageDraw.Draw(text)
    lx, ly, gap, size = d["lyrics"]
    lines = ["风吹过街角的那盏灯", "我们在雨里慢慢走", "把今天唱成一首歌", "等夜色把城市点亮", "你说别回头"]
    for i, line in enumerate(lines):
        dr.text((int(w * lx), int(h * ly + i * gap)), line, font=font(size if i == 2 else int(size * 0.8)),
                fill=(255, 255, 255, 250 if i == 2 else 110))
    return Image.alpha_composite(out, text).convert("RGB")


def representative_colors(pil, count=6):
    """Folia extractRepresentativeColorsFromPixels：缩到 50×50，按 4 位量化成桶（桶内取真实 RGB 的平均），
    再做按权重的中位切分（每次切“最宽通道跨度 × √权重”最大的桶），按权重从大到小输出。Latent 背景用前 6 个。"""
    px = np.asarray(pil.convert("RGB").resize((50, 50), Image.BOX), dtype=np.int64).reshape(-1, 3)
    hist = {}
    for r, g, b in px:
        key = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4)
        e = hist.setdefault(key, [0, 0, 0, 0])
        e[0] += r; e[1] += g; e[2] += b; e[3] += 1
    colors = [(round(e[0] / e[3]), round(e[1] / e[3]), round(e[2] / e[3]), e[3]) for e in hist.values()]
    buckets = [colors]

    def rng(cs, c):
        return max(x[c] for x in cs) - min(x[c] for x in cs)

    while len(buckets) < min(count, len(colors)):
        best, idx = -1, -1
        for i, bk in enumerate(buckets):
            if len(bk) < 2:
                continue
            score = max(rng(bk, 0), rng(bk, 1), rng(bk, 2)) * math.sqrt(sum(x[3] for x in bk))
            if score > best:
                best, idx = score, i
        if idx < 0:
            break
        bk = buckets[idx]
        ranges = [rng(bk, c) for c in range(3)]
        ch = max(range(3), key=lambda c: (ranges[c], -c))
        srt = sorted(bk, key=lambda x: x[ch])
        half = sum(x[3] for x in bk) / 2
        acc, split = 0, 1
        for i in range(len(srt) - 1):
            acc += srt[i][3]
            split = i + 1
            if acc >= half:
                break
        buckets[idx:idx + 1] = [srt[:split], srt[split:]]
    out = []
    for bk in buckets:
        w = sum(x[3] for x in bk)
        out.append((w, "#%02x%02x%02x" % tuple(round(sum(x[c] * x[3] for x in bk) / w) for c in range(3))))
    return [c for _, c in sorted(out, key=lambda t: -t[0])]


def enlarge(arr, size=240):
    return Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8)).resize((size, size), Image.NEAREST)


def main(out_dir, only=None):
    """电视三种模式（含 1:1 局部）；手机、平板挑两张封面，只出 Android 12+ 现状与改进后。"""
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    for name, (_, make) in COVERS.items():
        if only and name not in only:
            continue
        pil, fmt = make()
        pil.resize((240, 240), Image.LANCZOS).save(out / f"{name}-cover.webp", quality=90)
        enlarge(coil_decode(pil, fmt, 24)).save(out / f"{name}-24px.webp", quality=92)
        enlarge(backdrop_texture(pil, fmt)).save(out / f"{name}-64px.webp", quality=92)
        print(name, "latent colors", representative_colors(pil), flush=True)
        for mode in ("now30", "now31", "new"):
            full = render(pil, fmt, mode, "tv")
            full.resize((1280, 720), Image.LANCZOS).save(out / f"tv-{name}-{mode}.webp", quality=80)
            # 1:1 局部：封面左下，光晕和底图都在这一块
            full.crop((0, 420, 960, 960)).save(out / f"tv-{name}-{mode}-crop.webp", quality=84)
        for device, size in (("phone", (432, 960)), ("tablet", (1120, 700))):
            if name not in ("bright", "confetti"):
                continue
            for mode in ("now31", "new"):
                render(pil, fmt, mode, device).resize(size, Image.LANCZOS).save(out / f"{device}-{name}-{mode}.webp", quality=80)
        print(name, "done", flush=True)


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "out", sys.argv[2:] or None)
