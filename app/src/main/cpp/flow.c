// Lucas-Kanade a piramide (Bouguet 2001), scritto da zero: serve solo questo pezzo di ciò che OpenCV fa.
#include "flow.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>

#define R 8
#define SIDE (2 * R + 1)
#define AREA (SIDE * SIDE)

typedef struct {
    uint8_t *px[FLOW_LEVELS];
} Pyramid;

struct Flow {
    int w[FLOW_LEVELS], h[FLOW_LEVELS];
    Pyramid a, b; // penultima, ultima
    int fed;
};

static int make(Flow *f, Pyramid *p) {
    for (int l = 0; l < FLOW_LEVELS; l++) if (!(p->px[l] = malloc((size_t) f->w[l] * f->h[l]))) return 0;
    return 1;
}

Flow *flow_new(int w, int h) {
    if (w < 128 || h < 128 || w > 8192 || h > 8192) return NULL;
    Flow *f = calloc(1, sizeof *f);
    if (!f) return NULL;
    for (int l = 0; l < FLOW_LEVELS; l++) { f->w[l] = w >> l; f->h[l] = h >> l; }
    if (!make(f, &f->a) || !make(f, &f->b)) { flow_free(f); return NULL; }
    return f;
}

void flow_free(Flow *f) {
    if (!f) return;
    for (int l = 0; l < FLOW_LEVELS; l++) { free(f->a.px[l]); free(f->b.px[l]); }
    free(f);
}

// Metà grandezza: ogni punto è la media pesata (1 3 3 1) di quattro per lato, centrata fra i due punti da cui nasce.
static void half(const uint8_t *restrict in, int w, int h, uint8_t *restrict out, int ow, int oh) {
    for (int y = 0; y < oh; y++) {
        int y1 = 2 * y, y0 = y1 > 0 ? y1 - 1 : 0, y2 = y1 + 1 < h ? y1 + 1 : h - 1, y3 = y1 + 2 < h ? y1 + 2 : h - 1;
        const uint8_t *r0 = in + (size_t) y0 * w, *r1 = in + (size_t) y1 * w, *r2 = in + (size_t) y2 * w, *r3 = in + (size_t) y3 * w;
        uint8_t *o = out + (size_t) y * ow;
        for (int x = 0; x < ow; x++) {
            int c1 = 2 * x, c0 = c1 > 0 ? c1 - 1 : 0, c2 = c1 + 1 < w ? c1 + 1 : w - 1, c3 = c1 + 2 < w ? c1 + 2 : w - 1;
            int s = (r0[c0] + r3[c0]) + 3 * (r1[c0] + r2[c0]) + 3 * ((r0[c1] + r3[c1]) + 3 * (r1[c1] + r2[c1]))
                  + 3 * ((r0[c2] + r3[c2]) + 3 * (r1[c2] + r2[c2])) + (r0[c3] + r3[c3]) + 3 * (r1[c3] + r2[c3]);
            o[x] = (uint8_t) ((s + 32) >> 6);
        }
    }
}

void flow_feed(Flow *f, const uint8_t *y, int stride) {
    Pyramid t = f->a; f->a = f->b; f->b = t;
    for (int j = 0; j < f->h[0]; j++) memcpy(f->b.px[0] + (size_t) j * f->w[0], y + (size_t) j * stride, f->w[0]);
    for (int l = 1; l < FLOW_LEVELS; l++) half(f->b.px[l - 1], f->w[l - 1], f->h[l - 1], f->b.px[l], f->w[l], f->h[l]);
    if (f->fed < 2) f->fed++;
}

// Quadrato di lato n attorno a (cx, cy), con posizioni fra un punto e l'altro. Falso se esce dall'immagine.
static int patch(const uint8_t *im, int w, int h, float cx, float cy, int r, float *restrict out) {
    float fx = floorf(cx), fy = floorf(cy);
    if (!(fx - r >= 0 && fy - r >= 0 && fx + r + 1 < w && fy + r + 1 < h)) return 0;
    int x0 = (int) fx - r, y0 = (int) fy - r, n = 2 * r + 1;
    float ax = cx - fx, ay = cy - fy;
    float k00 = (1 - ax) * (1 - ay), k01 = ax * (1 - ay), k10 = (1 - ax) * ay, k11 = ax * ay;
    for (int j = 0; j < n; j++) {
        const uint8_t *p = im + (size_t) (y0 + j) * w + x0, *q = p + w;
        float *o = out + j * n;
        for (int i = 0; i < n; i++) o[i] = k00 * p[i] + k01 * p[i + 1] + k10 * q[i] + k11 * q[i + 1];
    }
    return 1;
}

// Un punto da «from» a «to». Vero = trovato, e somiglia ancora a prima.
static int follow(const Flow *f, const Pyramid *from, const Pyramid *to, float x, float y, float *ox, float *oy) {
    float big[(SIDE + 2) * (SIDE + 2)], t[AREA], gx[AREA], gy[AREA], c[AREA];
    float dx = *ox - x, dy = *oy - y; // spostamento, in punti dell'immagine intera
    int done = 0;
    for (int l = FLOW_LEVELS - 1; l >= 0; l--) {
        float s = 1.0f / (float) (1 << l), off = 0.5f * s - 0.5f;
        float px = x * s + off, py = y * s + off;
        if (!patch(from->px[l], f->w[l], f->h[l], px, py, R + 1, big)) continue;
        float mean = 0, gmx = 0, gmy = 0;
        for (int j = 0; j < SIDE; j++) for (int i = 0; i < SIDE; i++) {
            const float *b = big + (j + 1) * (SIDE + 2) + i + 1;
            int k = j * SIDE + i;
            t[k] = b[0];
            gx[k] = 0.5f * (b[1] - b[-1]);
            gy[k] = 0.5f * (b[SIDE + 2] - b[-(SIDE + 2)]);
            mean += t[k]; gmx += gx[k]; gmy += gy[k];
        }
        mean /= AREA; gmx /= AREA; gmy /= AREA;
        // tolta la media, un cambio di luce non sembra un movimento
        float xx = 0, xy = 0, yy = 0;
        for (int k = 0; k < AREA; k++) {
            gx[k] -= gmx; gy[k] -= gmy; t[k] -= mean;
            xx += gx[k] * gx[k]; xy += gx[k] * gy[k]; yy += gy[k] * gy[k];
        }
        float det = xx * yy - xy * xy;
        float low = 0.5f * (xx + yy - sqrtf((xx - yy) * (xx - yy) + 4 * xy * xy)) / AREA;
        if (low < 0.05f || det < 1e-6f) { if (l == 0) return 0; continue; }
        float ux = dx * s, uy = dy * s;
        int inside = 1;
        for (int it = 0; it < 12; it++) {
            if (!patch(to->px[l], f->w[l], f->h[l], px + ux, py + uy, R, c)) { inside = 0; break; }
            float m = 0;
            for (int k = 0; k < AREA; k++) m += c[k];
            m /= AREA;
            float bx = 0, by = 0;
            for (int k = 0; k < AREA; k++) { float d = t[k] - (c[k] - m); bx += d * gx[k]; by += d * gy[k]; }
            float sx = (yy * bx - xy * by) / det, sy = (xx * by - xy * bx) / det;
            float len = sx * sx + sy * sy;
            if (len > 16) { float q = 4 / sqrtf(len); sx *= q; sy *= q; }
            ux += sx; uy += sy;
            if (len < 0.0004f) break;
        }
        if (!inside) { if (l == 0) return 0; continue; }
        dx = ux / s; dy = uy / s;
        if (l == 0) {
            if (!patch(to->px[0], f->w[0], f->h[0], px + ux, py + uy, R, c)) return 0;
            float m = 0, e = 0, v = 0;
            for (int k = 0; k < AREA; k++) m += c[k];
            m /= AREA;
            for (int k = 0; k < AREA; k++) { float d = t[k] - (c[k] - m); e += d * d; v += t[k] * t[k]; }
            // più differenza che disegno: non è più lo stesso punto. 30 = la grana della camera al buio
            if (e > 0.6f * v + 30.0f * AREA) return 0;
            done = 1;
        }
    }
    *ox = x + dx; *oy = y + dy;
    return done;
}

int flow_track(const Flow *f, float *pts, int n, float gx, float gy, uint8_t *ok) {
    int good = 0;
    for (int i = 0; i < n; i++) {
        float x = pts[2 * i], y = pts[2 * i + 1], nx = x + gx, ny = y + gy;
        ok[i] = 0;
        if (f->fed < 2 || !follow(f, &f->a, &f->b, x, y, &nx, &ny)) continue;
        float bx = x, by = y;
        if (!follow(f, &f->b, &f->a, nx, ny, &bx, &by)) continue;
        if ((bx - x) * (bx - x) + (by - y) * (by - y) > 0.5f) continue;
        pts[2 * i] = nx; pts[2 * i + 1] = ny;
        ok[i] = 1;
        good++;
    }
    return good;
}

static int within(const float *p, int k, float x, float y) {
    int in = 0;
    for (int i = 0, j = k - 1; i < k; j = i++) {
        float xi = p[2 * i], yi = p[2 * i + 1], xj = p[2 * j], yj = p[2 * j + 1];
        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) in = !in;
    }
    return in;
}

typedef struct { float x, y, v; } Spot;

static int better(const void *a, const void *b) {
    float d = ((const Spot *) b)->v - ((const Spot *) a)->v;
    return d > 0 ? 1 : d < 0 ? -1 : 0;
}

int flow_pick(const Flow *f, const float *poly, int k, const float *have, int n, float gap, float *out, int max) {
    enum { MOST = 1024 };
    if (!f->fed || k < 3 || max <= 0) return 0;
    const int w = f->w[0], h = f->h[0], edge = R + 3;
    const uint8_t *im = f->b.px[0];
    float l = 1e9f, t = 1e9f, r = -1e9f, b = -1e9f;
    for (int i = 0; i < k; i++) {
        l = fminf(l, poly[2 * i]); r = fmaxf(r, poly[2 * i]);
        t = fminf(t, poly[2 * i + 1]); b = fmaxf(b, poly[2 * i + 1]);
    }
    l = fmaxf(l, edge); t = fmaxf(t, edge); r = fminf(r, w - 1 - edge); b = fminf(b, h - 1 - edge);
    if (!(r > l && b > t)) return 0;
    int step = (int) (sqrtf((r - l) * (b - t) / MOST) + 1);
    if (step < 3) step = 3;
    Spot all[MOST];
    int m = 0;
    for (int y = (int) t; y <= (int) b; y += step) for (int x = (int) l; x <= (int) r; x += step) {
        if (m == MOST || !within(poly, k, (float) x, (float) y)) continue;
        float xx = 0, xy = 0, yy = 0;
        for (int j = -5; j <= 5; j++) {
            const uint8_t *p = im + (size_t) (y + j) * w + x;
            for (int i = -5; i <= 5; i++) {
                float gx = 0.5f * (p[i + 1] - p[i - 1]), gy = 0.5f * (p[i + w] - p[i - w]);
                xx += gx * gx; xy += gx * gy; yy += gy * gy;
            }
        }
        float v = 0.5f * (xx + yy - sqrtf((xx - yy) * (xx - yy) + 4 * xy * xy)) / 121;
        if (v > 0.15f) all[m++] = (Spot) {(float) x, (float) y, v};
    }
    qsort(all, m, sizeof *all, better);
    int got = 0;
    float g2 = gap * gap;
    for (int i = 0; i < m && got < max; i++) {
        int free = 1;
        for (int j = 0; j < n && free; j++) free = (have[2 * j] - all[i].x) * (have[2 * j] - all[i].x) + (have[2 * j + 1] - all[i].y) * (have[2 * j + 1] - all[i].y) >= g2;
        for (int j = 0; j < got && free; j++) free = (out[2 * j] - all[i].x) * (out[2 * j] - all[i].x) + (out[2 * j + 1] - all[i].y) * (out[2 * j + 1] - all[i].y) >= g2;
        if (!free) continue;
        out[2 * got] = all[i].x; out[2 * got + 1] = all[i].y;
        got++;
    }
    return got;
}
