// Costruisce la stanza 3D e ne calcola la luce (rimbalzi compresi) una volta sola, sul PC: il telefono poi la mostra soltanto.
// Uso: vedi crea.ps1. Tutto il contenuto (forme, disegni, colori) nasce da questo codice: nessun modello o immagine di altri.
using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;

struct V {
    public float x, y, z;
    public V(float a, float b, float c) { x = a; y = b; z = c; }
    public static V operator +(V a, V b) { return new V(a.x + b.x, a.y + b.y, a.z + b.z); }
    public static V operator -(V a, V b) { return new V(a.x - b.x, a.y - b.y, a.z - b.z); }
    public static V operator *(V a, float k) { return new V(a.x * k, a.y * k, a.z * k); }
    public static V operator *(V a, V b) { return new V(a.x * b.x, a.y * b.y, a.z * b.z); }
    public float Dot(V b) { return x * b.x + y * b.y + z * b.z; }
    public V Cross(V b) { return new V(y * b.z - z * b.y, z * b.x - x * b.z, x * b.y - y * b.x); }
    public float Len() { return (float)Math.Sqrt(x * x + y * y + z * z); }
    public V Norm() { float l = Len(); return l > 1e-12f ? this * (1 / l) : new V(0, 1, 0); }
    public float Max() { return Math.Max(x, Math.Max(y, z)); }
}

class Rng {
    uint s;
    public Rng(uint seed) { s = seed * 2654435761u + 12345u; if (s == 0) s = 1; Next(); Next(); }
    public float Next() { s ^= s << 13; s ^= s >> 17; s ^= s << 5; return (s >> 8) * (1f / 16777216f); }
    public float Range(float a, float b) { return a + (b - a) * Next(); }
}

class Mat {
    public V color; public int kind; public float rough = 0.8f, f0 = 0.04f; public int layer = -1; public float tile = 1; public V emit; public float power = 1, beam = 0;
    public const int PLAIN = 0, LIGHT = 1, SKY = 2, FLAME = 3, ATLAS = 4, HOLO = 5;
}

class Patch {
    public int nu, nv, mat, group; public V[] p, n; public float[] us, vs, du, dv; public float dens = 1; public bool flip;
    public int lx, ly, lw, lh; public float w, h;
    public int I(int i, int j) { return j * (nu + 1) + i; }
}

struct P { public V p, n; public float du, dv; public P(V a, V b, float c, float d) { p = a; n = b; du = c; dv = d; } }

static class Program {
    static List<Mat> mats = new List<Mat>();
    static List<Patch> patches = new List<Patch>();
    static List<float[]> solids = new List<float[]>();
    static int group = 0;
    static V tPos = new V(0, 0, 0); static float tYaw = 0, tTilt = 0;
    const float EYE = 1.15f;
    const float LMAX = 6f;
    static string outDir;

    static V Rot(V a) {
        float c = (float)Math.Cos(tTilt), s = (float)Math.Sin(tTilt);
        a = new V(a.x, a.y * c - a.z * s, a.y * s + a.z * c);
        c = (float)Math.Cos(tYaw); s = (float)Math.Sin(tYaw);
        return new V(a.x * c + a.z * s, a.y, -a.x * s + a.z * c);
    }
    static void At(float x, float y, float z, float yaw = 0, float tilt = 0) { tPos = new V(x, y, z); tYaw = yaw; tTilt = tilt; }

    static int M(float r, float g, float b, float rough = 0.8f, float f0 = 0.04f, int layer = -1, float tile = 1, int kind = 0) {
        var m = new Mat(); m.color = new V(r, g, b); m.rough = rough; m.f0 = f0; m.layer = layer; m.tile = tile; m.kind = kind; mats.Add(m); return mats.Count - 1;
    }
    /// k = come si vede, power = quante volte di più illumina.
    static int Glow(float r, float g, float b, float k, float power = 1) { var m = new Mat(); m.kind = Mat.LIGHT; m.power = power; m.emit = new V(r, g, b) * k; mats.Add(m); return mats.Count - 1; }

    static Patch Add(float[] us, float[] vs, int mat, float dens, Func<float, float, P> f) {
        var q = new Patch(); q.nu = us.Length - 1; q.nv = vs.Length - 1; q.us = us; q.vs = vs; q.mat = mat; q.group = group; q.dens = dens;
        int c = us.Length * vs.Length; q.p = new V[c]; q.n = new V[c]; q.du = new float[c]; q.dv = new float[c];
        for (int j = 0; j <= q.nv; j++) for (int i = 0; i <= q.nu; i++) {
            P a = f(us[i], vs[j]); int k = q.I(i, j);
            q.p[k] = Rot(a.p) + tPos; q.n[k] = Rot(a.n).Norm(); q.du[k] = a.du; q.dv[k] = a.dv;
        }
        // misure e verso
        for (int i = 0; i < q.nu; i++) q.w += (q.p[q.I(i + 1, q.nv / 2)] - q.p[q.I(i, q.nv / 2)]).Len();
        for (int j = 0; j < q.nv; j++) q.h += (q.p[q.I(q.nu / 2, j + 1)] - q.p[q.I(q.nu / 2, j)]).Len();
        float side = 0;
        for (int j = 0; j < q.nv; j++) for (int i = 0; i < q.nu; i++) {
            V a = q.p[q.I(i, j)], b = q.p[q.I(i + 1, j)], d = q.p[q.I(i, j + 1)], e = q.p[q.I(i + 1, j + 1)];
            side += (e - a).Cross(d - b).Dot(q.n[q.I(i, j)]);
        }
        q.flip = side < 0; patches.Add(q); return q;
    }
    static float[] Lin(int n) { var a = new float[n + 1]; for (int i = 0; i <= n; i++) a[i] = i / (float)n; return a; }

    static V Ax(int a, float k) { return new V(a == 0 ? k : 0, a == 1 ? k : 0, a == 2 ? k : 0); }

    /// Scatola con spigoli tondi (r), eventualmente gonfia come un cuscino. faces: bit 0..5 = +x -x +y -y +z -z.
    static void Box(float cx, float cy, float cz, float w, float h, float d, float r, int mat, int k = 3, float puff = 0, int faces = 63, float dens = 1, bool solid = true, int grain = 0) {
        float[] half = { w / 2, h / 2, d / 2 };
        r = Math.Min(r, Math.Min(half[0], Math.Min(half[1], half[2])) * 0.999f);
        if (r <= 0.0005f) { r = 0; k = 0; }
        for (int a = 0; a < 3; a++) for (int s = 1; s >= -1; s -= 2) {
            if ((faces >> (a * 2 + (s < 0 ? 1 : 0)) & 1) == 0) continue;
            int ua = a == 0 ? 2 : 0, va = a == 1 ? 2 : 1;
            float[] us = Lines(half[ua], r, k, puff > 0 ? 8 : 1), vs = Lines(half[va], r, k, puff > 0 ? 8 : 1);
            int aa = a, ss = s;
            Add(us, vs, mat, dens, delegate(float u, float v) {
                float pu = (u * 2 - 1) * half[ua], pv = (v * 2 - 1) * half[va];
                float iu = Clamp(pu, -half[ua] + r, half[ua] - r), iv = Clamp(pv, -half[va] + r, half[va] - r);
                V inner = Ax(ua, iu) + Ax(va, iv) + Ax(aa, ss * (half[aa] - r));
                V n; V p;
                if (r > 0) { n = (Ax(ua, pu - iu) + Ax(va, pv - iv) + Ax(aa, ss * r)).Norm(); p = inner + n * r; }
                else { n = Ax(aa, ss); p = Ax(ua, pu) + Ax(va, pv) + Ax(aa, ss * half[aa]); }
                if (puff > 0) {
                    float x = pu / half[ua], y = pv / half[va], gx = 1 - x * x, gy = 1 - y * y;
                    float b = puff * Math.Min(1, half[ua] * half[va] * 8) ;
                    p = p + Ax(aa, ss * b * gx * gx * gy * gy);
                    n = (n + Ax(ua, b * 4 * x * gx * gy * gy / half[ua]) + Ax(va, b * 4 * y * gy * gx * gx / half[va])).Norm();
                }
                V q = p + new V(cx, cy, cz);
                // la venatura segue il lato lungo
                float tu = ua == 0 ? q.x : q.z, tv = va == 1 ? q.y : q.z;
                return half[ua] > half[va] ? new P(q, n, tv, tu) : new P(q, n, tu, tv);
            });
        }
        if (solid && group == 0) {
            V lo = new V(1e9f, 1e9f, 1e9f), hi = lo * -1;
            for (int i = 0; i < 8; i++) {
                V q = Rot(new V(cx + ((i & 1) * 2 - 1) * half[0], cy + ((i >> 1 & 1) * 2 - 1) * half[1], cz + ((i >> 2 & 1) * 2 - 1) * half[2])) + tPos;
                lo = new V(Math.Min(lo.x, q.x), Math.Min(lo.y, q.y), Math.Min(lo.z, q.z)); hi = new V(Math.Max(hi.x, q.x), Math.Max(hi.y, q.y), Math.Max(hi.z, q.z));
            }
            solids.Add(new float[] { lo.x, lo.y, lo.z, hi.x, hi.y, hi.z });
        }
    }
    static float[] Lines(float half, float r, int k, int mid) {
        var l = new List<float>();
        for (int i = k; i > 0; i--) l.Add(-(half - r) - r * (float)Math.Tan(Math.PI / 4 * i / k));
        for (int i = 0; i <= mid; i++) l.Add(-(half - r) + 2 * (half - r) * i / mid);
        for (int i = 1; i <= k; i++) l.Add(half - r + r * (float)Math.Tan(Math.PI / 4 * i / k));
        var a = l.ToArray(); for (int i = 0; i < a.Length; i++) a[i] = Clamp(a[i] / half * 0.5f + 0.5f, 0, 1);
        return a;
    }
    static float Clamp(float v, float a, float b) { return v < a ? a : v > b ? b : v; }

    /// Solido di rotazione: profilo (raggio, altezza) dal basso; uv = parte dell'atlante per gli oggetti.
    static Patch Lathe(float cx, float cy, float cz, float[] prof, int seg, int mat, float dens = 1, bool inside = false, float v0 = 0, float v1 = 1) {
        int m = prof.Length / 2; var vs = new float[m]; float tot = 0; var acc = new float[m];
        for (int i = 1; i < m; i++) { tot += (float)Math.Sqrt(Sq(prof[i * 2] - prof[i * 2 - 2]) + Sq(prof[i * 2 + 1] - prof[i * 2 - 1])); acc[i] = tot; }
        for (int i = 0; i < m; i++) vs[i] = acc[i] / tot;
        float rmax = 0; for (int i = 0; i < m; i++) rmax = Math.Max(rmax, prof[i * 2]);
        return Add(Lin(seg), vs, mat, dens, delegate(float u, float v) {
            int i = Array.IndexOf(vs, v); int a = Math.Max(0, i - 1), b = Math.Min(m - 1, i + 1);
            float tr = prof[b * 2] - prof[a * 2], ty = prof[b * 2 + 1] - prof[a * 2 + 1];
            double t = u * Math.PI * 2; float c = (float)Math.Cos(t), s = (float)Math.Sin(t);
            V n = new V(ty * c, -tr, ty * s); if (inside) n = n * -1;
            return new P(new V(cx + prof[i * 2] * c, cy + prof[i * 2 + 1], cz + prof[i * 2] * s), n.Len() < 1e-9 ? new V(0, 1, 0) : n, group == 0 ? u * rmax * 6.283f : u, group == 0 ? acc[i] : v0 + (v1 - v0) * v);
        });
    }
    static float[] Ball(float r, int n, float squash = 1) {
        var a = new float[(n + 1) * 2]; for (int i = 0; i <= n; i++) { double t = -Math.PI / 2 + Math.PI * i / n; a[i * 2] = Math.Max(0, r * (float)Math.Cos(t)); a[i * 2 + 1] = r * squash * (float)Math.Sin(t); } return a;
    }
    static Patch Torus(float cx, float cy, float cz, float R, float r, int nu, int nv, int mat, int axis = 1, float a0 = 0, float a1 = 1, float squash = 1, float dens = 1) {
        return Add(Lin(nu), Lin(nv), mat, dens, delegate(float u, float v) {
            double a = (a0 + (a1 - a0) * u) * Math.PI * 2, b = v * Math.PI * 2; float c = (float)Math.Cos(a), s = (float)Math.Sin(a), cb = (float)Math.Cos(b), sb = (float)Math.Sin(b);
            V p = new V((R + r * cb) * c, r * sb * squash, (R + r * cb) * s), n = new V(cb * c, sb / squash, cb * s);
            if (axis == 2) { p = new V(p.x, p.z, -p.y); n = new V(n.x, n.z, -n.y); }
            return new P(p + new V(cx, cy, cz), n, u, v);
        });
    }
    static Patch Quad(V o, V a, V b, V n, int nu, int nv, int mat, float dens = 1) {
        float la = a.Len(), lb = b.Len();
        return Add(Lin(nu), Lin(nv), mat, dens, delegate(float u, float v) { return new P(o + a * u + b * v, n, u * la, v * lb); });
    }
    static float Sq(float v) { return v * v; }

    // ---------------------------------------------------------------- la stanza (metri; y = 0 pavimento, chi guarda sta in x = z = 0)
    const float X = 3.2f, ZF = -3.9f, ZB = 2.2f, TOP = 2.8f, SCREEN = -3.2f;
    static int LAMP;

    static void Room() {
        int oak = M(0.46f, 0.30f, 0.185f, 0.25f, 0.05f, 0, 1.2f), plaster = M(0.66f, 0.585f, 0.51f, 0.9f, 0.02f, 3, 1.5f), clay = M(0.44f, 0.27f, 0.205f, 0.9f, 0.02f, 3, 1.5f);
        int night = M(0.115f, 0.15f, 0.185f, 0.75f, 0.03f, 3, 1.5f), ceil = M(0.74f, 0.70f, 0.65f, 0.95f, 0.02f, 3, 2f);
        int lacquer = M(0.235f, 0.13f, 0.078f, 0.13f, 0.06f, 4, 0.9f), walnut = M(0.245f, 0.135f, 0.08f, 0.26f, 0.05f, 4, 0.9f), slat = M(0.31f, 0.175f, 0.10f, 0.5f, 0.04f, 4, 0.9f), black = M(0.018f, 0.018f, 0.02f, 0.6f, 0.04f);
        int steel = M(0.05f, 0.052f, 0.058f, 0.3f, 0.08f), brass = M(0.62f, 0.42f, 0.19f, 0.25f, 0.55f);
        int sofa = M(0.40f, 0.345f, 0.285f, 0.95f, 0.02f, 1, 0.22f), terra = M(0.50f, 0.185f, 0.095f, 0.95f, 0.02f, 1, 0.16f), ochre = M(0.60f, 0.37f, 0.10f, 0.95f, 0.02f, 1, 0.16f), teal = M(0.055f, 0.20f, 0.22f, 0.95f, 0.02f, 1, 0.16f);
        int rug = M(0.60f, 0.53f, 0.44f, 1f, 0.01f, 2, 0.5f), rugLine = M(0.30f, 0.17f, 0.115f, 1f, 0.01f, 2, 0.5f), linen = M(0.62f, 0.55f, 0.47f, 0.95f, 0.02f, 1, 0.3f);
        int stone = M(0.205f, 0.19f, 0.18f, 0.45f, 0.04f, 5, 1.4f), leaf = M(0.085f, 0.20f, 0.065f, 0.45f, 0.04f), soil = M(0.05f, 0.03f, 0.02f), pot = M(0.60f, 0.50f, 0.42f, 0.6f, 0.04f, 3, 0.6f);
        int warm = Glow(1f, 0.70f, 0.44f, 1.7f, 26f), amber = Glow(1f, 0.60f, 0.30f, 1.5f, 9f), paper = Glow(1f, 0.72f, 0.46f, 1.0f, 7f), aqua = Glow(0.12f, 0.75f, 0.85f, 2.2f, 1f); LAMP = paper;
        int sky = M(0, 0, 0, 1, 0, -1, 1, Mat.SKY), flame = M(0, 0, 0, 1, 0, -1, 1, Mat.FLAME); mats[flame].emit = new V(1f, 0.42f, 0.13f) * 2.6f; mats[flame].power = 2.2f;
        int[] book = { M(0.42f, 0.12f, 0.08f), M(0.07f, 0.16f, 0.21f), M(0.60f, 0.50f, 0.36f), M(0.13f, 0.20f, 0.14f), M(0.55f, 0.33f, 0.10f) };
        var rnd = new Rng(7);
        At(0, 0, 0);

        // pavimento, soffitto, pareti
        Quad(new V(-X, 0, ZB), new V(2 * X, 0, 0), new V(0, 0, ZF - ZB), new V(0, 1, 0), 8, 8, oak, 1.1f);
        Quad(new V(-X, TOP, ZB), new V(2 * X, 0, 0), new V(0, 0, ZF - ZB), new V(0, -1, 0), 4, 4, ceil, 0.8f);
        Quad(new V(-X, 0, ZF), new V(2 * X, 0, 0), new V(0, TOP, 0), new V(0, 0, 1), 4, 4, night, 1.1f);
        Quad(new V(-X, 0, ZB), new V(2 * X, 0, 0), new V(0, TOP, 0), new V(0, 0, -1), 4, 4, clay, 0.7f);
        solids.Add(new float[] { -9, -1, -9, 9, 0, 9 }); solids.Add(new float[] { -9, TOP, -9, 9, 9, 9 }); solids.Add(new float[] { -9, -1, -9, 9, 9, ZF + 0.03f });
        solids.Add(new float[] { -9, -1, ZB, 9, 9, 9 }); solids.Add(new float[] { -9, -1, -9, -X, 9, 9 }); solids.Add(new float[] { X, -1, -9, 9, 9, 9 });

        // soffitto ribassato con la luce nascosta sopra al bordo
        Box(0, 2.60f, -1.0f, 4.7f, 0.07f, 4.2f, 0.03f, ceil, 2, 0, 63, 0.9f);
        float rx = 2.18f, z0 = -2.93f, z1 = 0.93f;
        Quad(new V(-rx, 2.642f, z0), new V(2 * rx, 0, 0), new V(0, 0, 0.05f), new V(0, 1, 0), 1, 1, warm);
        Quad(new V(-rx, 2.642f, z1), new V(2 * rx, 0, 0), new V(0, 0, -0.05f), new V(0, 1, 0), 1, 1, warm);
        Quad(new V(-rx, 2.642f, z0), new V(0.05f, 0, 0), new V(0, 0, z1 - z0), new V(0, 1, 0), 1, 1, warm);
        Quad(new V(rx, 2.642f, z0), new V(-0.05f, 0, 0), new V(0, 0, z1 - z0), new V(0, 1, 0), 1, 1, warm);
        // due fili di luce incassati sotto
        foreach (float s in new float[] { -1.55f, 1.55f }) Box(s, 2.563f, -1.0f, 0.018f, 0.008f, 3.3f, 0, amber, 0, 0, 63, 1, false);

        // faretti: tre sul tavolino, quattro che lavano la parete dei listelli, due verso la finestra e il camino
        int spot = Glow(1f, 0.80f, 0.60f, 2.2f, 60f); mats[spot].beam = 14; int wash = Glow(1f, 0.78f, 0.56f, 2.2f, 34f); mats[wash].beam = 5;
        float[] sx = { -0.48f, 0f, 0.48f, -1.5f, -0.5f, 0.5f, 1.5f, -2.0f, 2.0f }, sz = { -1.25f, -1.25f, -1.25f, -2.98f, -2.98f, -2.98f, -2.98f, -0.4f, -1.9f };
        for (int i = 0; i < 9; i++) { Lathe(sx[i], 2.558f, sz[i], new float[] { 0.036f, 0.004f, 0, 0.004f }, 16, i < 3 ? spot : wash, 1, true); Torus(sx[i], 2.564f, sz[i], 0.042f, 0.006f, 24, 8, steel); }

        // parete dello schermo: listelli di noce, fili di luce ai lati, mobile sospeso
        Box(0, 1.4f, ZF + 0.01f, 4.0f, 2.8f, 0.02f, 0, black, 0, 0, 16, 0.5f, false);
        for (int i = 0; i < 57; i++) Box(-1.96f + i * 0.07f, 1.4f, ZF + 0.035f, 0.04f, 2.8f, 0.035f, 0, slat, 0, 0, 1 | 2 | 16, 0.8f, false, 1);
        foreach (float s in new float[] { -2.03f, 2.03f }) { Box(s, 1.4f, ZF + 0.03f, 0.05f, 2.8f, 0.06f, 0, steel, 0, 0, 63, 0.6f, false); Box(s, 1.4f, ZF + 0.062f, 0.014f, 2.72f, 0.006f, 0, amber, 0, 0, 63, 1, false); }
        Box(0, 0.36f, ZF + 0.27f, 3.1f, 0.27f, 0.42f, 0.02f, lacquer, 3, 0, 63, 1.2f);
        for (int i = 1; i < 4; i++) Box(-1.55f + i * 0.775f, 0.36f, ZF + 0.4815f, 0.006f, 0.25f, 0.003f, 0, black, 0, 0, 16, 1, false);
        Box(0, 0.219f, ZF + 0.30f, 2.8f, 0.008f, 0.02f, 0, warm, 0, 0, 8, 1, false);
        Box(0, 0.545f, ZF + 0.30f, 0.95f, 0.065f, 0.10f, 0.03f, steel, 3, 0, 63, 1.4f); // cassa
        Box(0, 0.545f, ZF + 0.3505f, 0.10f, 0.006f, 0.003f, 0, aqua, 0, 0, 16, 1, false);
        // libri coricati, vaso
        Box(-1.22f, 0.515f, ZF + 0.27f, 0.26f, 0.035f, 0.19f, 0.006f, book[1], 1, 0, 63, 1.5f); At(-1.21f, 0.55f, ZF + 0.27f, 0.2f); Box(0, 0, 0, 0.23f, 0.032f, 0.17f, 0.006f, book[2], 1, 0, 63, 1.5f); At(0, 0, 0);
        Lathe(1.2f, 0.497f, ZF + 0.27f, new float[] { 0, 0, 0.05f, 0, 0.075f, 0.03f, 0.09f, 0.08f, 0.08f, 0.14f, 0.045f, 0.19f, 0.03f, 0.23f, 0.036f, 0.26f }, 32, pot, 1.6f);
        for (int i = 0; i < 9; i++) { float a = rnd.Range(0, 6.28f), l = rnd.Range(0.10f, 0.2f); Stem(1.2f, 0.74f, ZF + 0.27f, a, l, 0.30f + rnd.Range(0, 0.14f), brass, 0.0022f, ochre); }

        // parete sinistra: finestra panoramica
        Quad(new V(-X, 0, ZF), new V(0, 0, ZB - ZF), new V(0, 0.42f, 0), new V(1, 0, 0), 6, 1, plaster, 1);
        Quad(new V(-X, 2.42f, ZF), new V(0, 0, ZB - ZF), new V(0, TOP - 2.42f, 0), new V(1, 0, 0), 6, 1, plaster, 0.8f);
        Quad(new V(-X, 0.42f, ZF), new V(0, 0, 0.45f), new V(0, 2f, 0), new V(1, 0, 0), 1, 3, plaster, 1);
        Quad(new V(-X, 0.42f, 1.0f), new V(0, 0, ZB - 1.0f), new V(0, 2f, 0), new V(1, 0, 0), 2, 3, plaster, 0.7f);
        Quad(new V(-X - 0.18f, 0.42f, ZF + 0.45f), new V(0, 0, 1.0f - ZF - 0.45f), new V(0, 2f, 0), new V(1, 0, 0), 1, 1, sky, 0.05f);
        Box(-X - 0.09f, 0.43f, (ZF + 1.45f) / 2, 0.24f, 0.03f, 1.0f - ZF - 0.45f, 0.008f, walnut, 2, 0, 63, 1, false, 1);
        Box(-X - 0.09f, 2.41f, (ZF + 1.45f) / 2, 0.20f, 0.03f, 1.0f - ZF - 0.45f, 0, steel, 0, 0, 63, 0.6f, false);
        for (int i = 0; i < 5; i++) Box(-X - 0.09f, 1.42f, ZF + 0.45f + i * (1.0f - ZF - 0.45f) / 4, 0.20f, 2f, 0.045f, 0.006f, steel, 1, 0, 63, 0.7f, false);
        // tende
        Curtain(-X + 0.10f, ZF + 0.10f, ZF + 0.80f, linen); Curtain(-X + 0.10f, 0.75f, 1.45f, linen);
        Box(-X + 0.10f, 2.70f, (ZF + 1.55f) / 2, 0.02f, 0.02f, 5.5f, 0.009f, brass, 2, 0, 63, 0.5f, false);

        // parete destra: camino a filo e mensole
        float f0z = -2.95f, f1z = -1.15f, fy0 = 0.42f, fy1 = 0.86f;
        Quad(new V(X, 0, ZF), new V(0, 0, f0z - ZF), new V(0, TOP, 0), new V(-1, 0, 0), 1, 3, plaster, 1); Quad(new V(X, 0, f1z), new V(0, 0, ZB - f1z), new V(0, TOP, 0), new V(-1, 0, 0), 3, 3, plaster, 0.9f);
        Quad(new V(X, 0, f0z), new V(0, 0, f1z - f0z), new V(0, fy0, 0), new V(-1, 0, 0), 2, 1, stone, 1.2f); Quad(new V(X, fy1, f0z), new V(0, 0, f1z - f0z), new V(0, TOP - fy1, 0), new V(-1, 0, 0), 2, 3, stone, 1.1f);
        float dp = 0.30f;
        Quad(new V(X, fy0, f0z), new V(dp, 0, 0), new V(0, 0, f1z - f0z), new V(0, 1, 0), 1, 2, black, 1); Quad(new V(X, fy1, f0z), new V(dp, 0, 0), new V(0, 0, f1z - f0z), new V(0, -1, 0), 1, 2, black, 1);
        Quad(new V(X, fy0, f0z), new V(dp, 0, 0), new V(0, fy1 - fy0, 0), new V(0, 0, 1), 1, 1, black, 1); Quad(new V(X, fy0, f1z), new V(dp, 0, 0), new V(0, fy1 - fy0, 0), new V(0, 0, -1), 1, 1, black, 1);
        Add(Lin(8), Lin(4), flame, 0.2f, delegate(float u, float v) { return new P(new V(X + dp * 0.55f, fy0 + v * (fy1 - fy0), f0z + u * (f1z - f0z)), new V(-1, 0, 0), u * (f1z - f0z), v); });
        Quad(new V(X + dp, fy0, f0z), new V(0, 0, f1z - f0z), new V(0, fy1 - fy0, 0), new V(-1, 0, 0), 1, 1, black, 0.5f);
        for (int i = 0; i < 22; i++) { At(X + 0.10f + rnd.Range(-0.03f, 0.05f), fy0 + 0.018f, f0z + 0.08f + i * 0.078f, rnd.Range(0, 3)); Lathe(0, 0, 0, Ball(rnd.Range(0.02f, 0.034f), 6, 0.6f), 8, stone, 1.3f); } At(0, 0, 0);
        Box(X - 0.012f, fy0 - 0.02f, (f0z + f1z) / 2, 0.03f, 0.03f, f1z - f0z + 0.06f, 0.005f, brass, 1, 0, 63, 1, false);
        Box(X - 0.012f, fy1 + 0.02f, (f0z + f1z) / 2, 0.03f, 0.03f, f1z - f0z + 0.06f, 0.005f, brass, 1, 0, 63, 1, false);
        for (int k = 0; k < 2; k++) {
            float sy = 1.38f + k * 0.42f; Box(X - 0.13f, sy, (f0z + f1z) / 2, 0.26f, 0.035f, 1.7f, 0.008f, walnut, 2, 0, 63, 1.3f, true, 1);
            Box(X - 0.17f, sy - 0.020f, (f0z + f1z) / 2, 0.022f, 0.004f, 1.6f, 0, warm, 0, 0, 8, 1, false);
            float z = f0z + 0.14f + k * 0.55f; int nb = k == 0 ? 11 : 8;
            for (int i = 0; i < nb; i++) { float t = rnd.Range(0.022f, 0.046f), h = rnd.Range(0.19f, 0.27f), w = rnd.Range(0.14f, 0.18f); Box(X - 0.04f - w / 2, sy + 0.018f + h / 2, z + t / 2, w, h, t * 0.94f, 0.004f, book[(int)(rnd.Next() * 4.99f)], 1, 0, 63, 1.3f, false); z += t; }
        }
        Lathe(X - 0.14f, 1.398f, f1z - 0.42f, new float[] { 0, 0, 0.055f, 0, 0.06f, 0.01f, 0.06f, 0.09f, 0.055f, 0.10f }, 24, pot, 1.5f);
        for (int i = 0; i < 16; i++) Leaf(X - 0.14f, 1.49f, f1z - 0.42f, rnd.Range(0, 6.28f), rnd.Range(0.09f, 0.17f), 0.035f, rnd.Range(0.5f, 1.2f), leaf);
        Torus(X - 0.14f, 1.398f + 0.11f, f1z - 0.75f, 0.08f, 0.018f, 40, 12, brass, 2, 0, 1, 1, 1.5f);
        Lathe(X - 0.14f, 1.818f, f0z + 0.32f, Ball(0.075f, 14), 24, brass, 1.5f);

        // parete in fondo: quadro luminoso tondo
        Lathe(0, 0, 0, new float[] { 0, 0, 0.001f, 0 }, 3, black, 0.1f);
        At(0, 1.65f, ZB - 0.03f); Torus(0, 0, 0, 0.42f, 0.012f, 64, 8, amber, 2); Box(1.7f, -0.60f, -0.02f, 0.95f, 2.1f, 0.05f, 0.01f, walnut, 1, 0, 63, 0.6f, false, 1); At(0, 0, 0);

        // tappeto
        Box(0, 0.008f, -1.75f, 3.5f, 0.024f, 2.6f, 0.012f, rug, 2, 0, 63, 1.3f, false);
        foreach (float g in new float[] { 0.10f, 0.15f }) {
            float a = 1.75f - g, b = 1.30f - g;
            Box(0, 0.0205f, -1.75f - b, 2 * a, 0.002f, 0.014f, 0, rugLine, 0, 0, 4, 1, false); Box(0, 0.0205f, -1.75f + b, 2 * a, 0.002f, 0.014f, 0, rugLine, 0, 0, 4, 1, false);
            Box(-a, 0.0205f, -1.75f, 0.014f, 0.002f, 2 * b, 0, rugLine, 0, 0, 4, 1, false); Box(a, 0.0205f, -1.75f, 0.014f, 0.002f, 2 * b, 0, rugLine, 0, 0, 4, 1, false);
        }

        // tavolino
        Box(0, 0.405f, -1.30f, 1.35f, 0.045f, 0.66f, 0.022f, lacquer, 4, 0, 63, 2.2f);
        Box(0, 0.372f, -1.30f, 1.10f, 0.012f, 0.42f, 0, amber, 0, 0, 1 | 2 | 16 | 32, 1, false);
        Box(-0.42f, 0.20f, -1.30f, 0.05f, 0.34f, 0.46f, 0.02f, steel, 3, 0, 63, 1.4f); Box(0.42f, 0.20f, -1.30f, 0.05f, 0.34f, 0.46f, 0.02f, steel, 3, 0, 63, 1.4f);
        Lathe(0.42f, 0.4275f, -1.38f, new float[] { 0, 0.004f, 0.13f, 0.004f, 0.142f, 0.008f, 0.15f, 0.018f, 0.153f, 0.018f, 0.15f, 0.004f, 0.14f, 0 }, 48, brass, 2f, true); // vassoio

        // divano: seduta, schienale, braccioli, penisola a destra
        Box(0, 0.17f, 0.10f, 3.0f, 0.18f, 0.98f, 0.04f, sofa, 3, 0, 63, 1.1f);
        foreach (float s in new float[] { -0.92f, 0f, 0.92f }) Box(s, 0.345f, -0.02f, 0.90f, 0.20f, 0.82f, 0.065f, sofa, 5, 0.035f, 63, 1.7f);
        foreach (float s in new float[] { -0.92f, 0f, 0.92f }) { At(s, 0.66f, 0.47f, 0, 0.16f); Box(0, 0, 0, 0.90f, 0.52f, 0.20f, 0.08f, sofa, 5, 0.04f, 63, 1.2f); } At(0, 0, 0);
        Box(-1.50f, 0.34f, 0.10f, 0.22f, 0.52f, 1.0f, 0.075f, sofa, 5, 0, 63, 1.7f); Box(1.50f, 0.34f, 0.10f, 0.22f, 0.52f, 1.0f, 0.075f, sofa, 5, 0, 63, 1.7f);
        Box(0.95f, 0.17f, -0.72f, 0.90f, 0.18f, 0.80f, 0.04f, sofa, 3, 0, 63, 1.4f); Box(0.95f, 0.345f, -0.74f, 0.90f, 0.20f, 0.74f, 0.065f, sofa, 5, 0.03f, 63, 1.7f);
        Box(0, 0.045f, 0.10f, 2.8f, 0.07f, 0.8f, 0, black, 0, 0, 63, 0.5f, false);
        At(-1.12f, 0.60f, 0.20f, 0.35f, 0.35f); Box(0, 0, 0, 0.46f, 0.44f, 0.12f, 0.055f, terra, 5, 0.05f, 63, 1.7f, false);
        At(-0.78f, 0.56f, 0.12f, -0.15f, 0.5f); Box(0, 0, 0, 0.36f, 0.34f, 0.11f, 0.05f, ochre, 5, 0.045f, 63, 1.7f, false);
        At(1.13f, 0.60f, 0.20f, -0.35f, 0.35f); Box(0, 0, 0, 0.46f, 0.44f, 0.12f, 0.055f, teal, 5, 0.05f, 63, 1.7f, false); At(0, 0, 0);
        // coperta sulla penisola
        Add(Lin(28), Lin(40), terra, 1.8f, delegate(float u, float v) {
            float w = (float)(0.008 * Math.Sin(v * 40 + u * 3) + 0.006 * Math.Sin(u * 23)), x = 0.62f + u * 0.42f + 0.02f * (float)Math.Sin(v * 5);
            float len = v * 1.0f, top = 0.55f; V p, n;
            if (len < 0.72f) { p = new V(x, 0.463f + 0.03f * (1 - Sq((x - 0.95f) / 0.45f)) + w * 0.6f, -0.42f - len); n = new V((float)Math.Cos(u * 23) * -0.12f, 1, (float)Math.Cos(v * 40 + u * 3) * 0.22f); }
            else { float a = Math.Min(1, (len - 0.72f) / 0.07f) * 1.5708f, q = Math.Max(0, len - 0.79f); p = new V(x, 0.42f + 0.045f * (float)Math.Cos(a) - q, -1.14f + 0.02f - 0.045f * (float)Math.Sin(a) + w * 0.5f); n = new V(0, (float)Math.Cos(a) + 0.01f, -(float)Math.Sin(a) - 0.05f); top = 0; }
            return new P(p, n, u * 0.42f, len + top * 0);
        });

        // lampada di carta e pianta grande
        Lathe(2.35f, 0, -3.25f, new float[] { 0, 0.02f, 0.13f, 0.02f, 0.14f, 0.01f, 0.14f, 0 }, 32, steel, 1, true); Lathe(2.35f, 0.02f, -3.25f, new float[] { 0.008f, 0, 0.008f, 1.18f }, 10, brass, 1);
        Lathe(2.35f, 1.36f, -3.25f, Ball(0.20f, 24, 0.92f), 40, paper, 1);
        Lathe(-2.55f, 0, -3.30f, new float[] { 0, 0, 0.15f, 0, 0.17f, 0.02f, 0.205f, 0.30f, 0.20f, 0.33f, 0.185f, 0.33f, 0.18f, 0.29f }, 40, pot, 1.4f); Lathe(-2.55f, 0.29f, -3.30f, new float[] { 0.18f, 0, 0, 0.012f }, 24, soil, 1);
        solids.Add(new float[] { -2.75f, 0, -3.50f, -2.35f, 0.32f, -3.10f });
        for (int i = 0; i < 34; i++) { float a = i * 2.4f + rnd.Range(-0.3f, 0.3f), up = rnd.Range(0.45f, 1.15f); Stem2(-2.55f, 0.30f, -3.30f, a, up, leaf); }

        // cesto dei lanci, con il bordo acceso
        Lathe(1.42f, 0.02f, -2.62f, new float[] { 0, 0, 0.135f, 0, 0.145f, 0.01f, 0.175f, 0.34f }, 48, walnut, 1.6f); Lathe(1.42f, 0.02f, -2.62f, new float[] { 0, 0.012f, 0.125f, 0.012f, 0.165f, 0.34f }, 48, black, 1.2f, true);
        Torus(1.42f, 0.362f, -2.62f, 0.17f, 0.008f, 56, 10, amber);
    }

    static void Curtain(float x, float za, float zb, int mat) {
        for (int side = 1; side >= -1; side -= 2) { int s = side; Add(Lin(90), Lin(6), mat, 0.9f, delegate(float u, float v) {
            double t = u * 9 * Math.PI * 2; float amp = 0.035f * (0.75f + 0.25f * (1 - v)); float d = (float)(amp * 9 * Math.PI * 2 / (zb - za) * Math.Cos(t));
            return new P(new V(x + amp * (float)Math.Sin(t) + s * 0.001f, 0.03f + v * 2.66f, za + u * (zb - za)), new V(s, 0, -d * s), u * 1.4f, v * 2.66f); }); }
    }
    static void Leaf(float x, float y, float z, float a, float len, float wid, float up, int mat) {
        float ca = (float)Math.Cos(a), sa = (float)Math.Sin(a);
        for (int side = 1; side >= -1; side -= 2) { int s = side; Add(Lin(4), Lin(8), mat, 1.2f, delegate(float u, float v) {
            float w = wid * (float)Math.Pow(Math.Sin(Math.PI * Math.Min(1, 0.04 + v * 0.96)), 0.8) * (u - 0.5f) * 2, r = len * v, h = up * len * v * (1 - 0.75f * v), slope = up * (1 - 1.5f * v), fold = 0.35f * Math.Abs(w);
            V p = new V(x + ca * r - sa * w, y + h + fold + s * 0.0006f, z + sa * r + ca * w); float k = u < 0.5f ? 0.35f : u > 0.5f ? -0.35f : 0;
            V n = new V(-slope * ca - sa * k, 1, -slope * sa + ca * k) * s; return new P(p, n, u, v); }); }
    }
    static void Stem2(float x, float y, float z, float a, float up, int mat) {
        float ca = (float)Math.Cos(a), sa = (float)Math.Sin(a), lean = 0.10f + 0.16f * (1.2f - up);
        Add(Lin(5), Lin(8), mat, 0.8f, delegate(float u, float v) { double t = u * Math.PI * 2; float r = 0.006f * (1 - 0.5f * v), c = (float)Math.Cos(t), s = (float)Math.Sin(t), o = lean * v * v; return new P(new V(x + ca * o + r * c, y + up * v, z + sa * o + r * s), new V(c, 0, s), u, v); });
        Leaf(x + ca * lean, y + up, z + sa * lean, a, 0.30f + 0.08f * up, 0.085f, 0.55f, mat);
    }
    static void Stem(float x, float y, float z, float a, float lean, float up, int mat, float r0, int tip) {
        float ca = (float)Math.Cos(a), sa = (float)Math.Sin(a);
        Add(Lin(5), Lin(8), mat, 1, delegate(float u, float v) { double t = u * Math.PI * 2; float c = (float)Math.Cos(t), s = (float)Math.Sin(t), o = lean * v * v; return new P(new V(x + ca * o + r0 * c, y - 0.1f + (up + 0.1f) * v, z + sa * o + r0 * s), new V(c, 0, s), u, v); });
        Lathe(x + ca * lean, y + up, z + sa * lean, Ball(0.013f, 8, 1.7f), 10, tip, 1);
    }

    // ---------------------------------------------------------------- oggetti da prendere (origine al centro; uv = atlante 4x2)
    static List<string> objNames = new List<string>(); static List<float[]> objShape = new List<float[]>();
    static void Obj(string name, float r, float halfH) { group = objNames.Count + 1; objNames.Add(name); objShape.Add(new float[] { r, halfH }); At(0, 0, 0); }
    static void Cell(int from, int cx, int cy) { for (int i = from; i < patches.Count; i++) { var q = patches[i]; for (int k = 0; k < q.p.Length; k++) { q.du[k] = (cx + 0.01f + 0.98f * Clamp(q.du[k], 0, 1)) / 4; q.dv[k] = (cy + 0.01f + 0.98f * Clamp(q.dv[k], 0, 1)) / 2; } } }
    static void Objects() {
        int alu = M(0.72f, 0.73f, 0.75f, 0.28f, 0.6f), label = M(1, 1, 1, 0.3f, 0.12f, -1, 1, Mat.ATLAS), glaze = M(1, 1, 1, 0.35f, 0.05f, -1, 1, Mat.ATLAS), rubber = M(1, 1, 1, 0.75f, 0.03f, -1, 1, Mat.ATLAS);
        int coffee = M(0.055f, 0.022f, 0.01f, 0.12f, 0.05f), clayIn = M(0.75f, 0.70f, 0.62f, 0.35f, 0.05f), dough = M(0.60f, 0.33f, 0.12f, 0.7f, 0.03f), holo = M(0.15f, 0.8f, 0.95f, 0.2f, 0.1f, -1, 1, Mat.HOLO), dark = M(0.02f, 0.022f, 0.026f, 0.25f, 0.1f);
        int at;
        Obj("lattina", 0.033f, 0.061f);
        Lathe(0, 0, 0, new float[] { 0, -0.055f, 0.018f, -0.055f, 0.023f, -0.061f, 0.026f, -0.060f, 0.033f, -0.050f }, 40, alu);
        at = patches.Count; Lathe(0, 0, 0, new float[] { 0.033f, -0.050f, 0.033f, 0.044f }, 48, label); Cell(at, 0, 0);
        Lathe(0, 0, 0, new float[] { 0.033f, 0.044f, 0.0285f, 0.055f, 0.027f, 0.058f, 0.0272f, 0.0605f, 0.0262f, 0.061f, 0.0252f, 0.0595f, 0.0245f, 0.056f, 0, 0.0565f }, 48, alu);
        Torus(0.006f, 0.0580f, 0, 0.0085f, 0.0016f, 24, 8, alu, 1, 0, 1, 0.6f); Lathe(-0.004f, 0.0575f, 0, new float[] { 0.003f, 0, 0.003f, 0.0015f, 0, 0.002f }, 12, alu);
        Obj("tazza", 0.045f, 0.048f);
        at = patches.Count; Lathe(0, 0, 0, new float[] { 0, -0.048f, 0.030f, -0.048f, 0.036f, -0.044f, 0.041f, -0.030f, 0.043f, 0, 0.043f, 0.044f, 0.0425f, 0.047f }, 48, glaze); Cell(at, 1, 0);
        Lathe(0, 0, 0, new float[] { 0.0425f, 0.047f, 0.041f, 0.048f, 0.0395f, 0.046f, 0.0390f, 0.030f }, 48, clayIn); Lathe(0, 0, 0, new float[] { 0.0391f, 0.032f, 0, 0.0322f }, 32, coffee);
        at = patches.Count; Torus(0.045f, 0.002f, 0, 0.021f, 0.0055f, 28, 12, glaze, 2, -0.27f, 0.27f, 1.2f); foreach (int i in new int[] { at }) for (int k = 0; k < patches[i].p.Length; k++) { patches[i].du[k] = 0.05f; patches[i].dv[k] = 0.9f; } Cell(at, 1, 0);
        Obj("ciambella", 0.050f, 0.019f);
        at = patches.Count; Torus(0, 0, 0, 0.031f, 0.0185f, 48, 24, glaze); Cell(at, 2, 0);
        Obj("palla", 0.060f, 0.060f);
        at = patches.Count; Lathe(0, 0, 0, Ball(0.060f, 32), 48, rubber); Cell(at, 0, 1);
        Obj("cubo", 0.045f, 0.036f);
        Box(0, 0, 0, 0.056f, 0.056f, 0.056f, 0.008f, holo, 3);
        for (int i = 0; i < 8; i++) Lathe(((i & 1) * 2 - 1) * 0.031f, ((i >> 1 & 1) * 2 - 1) * 0.031f, ((i >> 2 & 1) * 2 - 1) * 0.031f, Ball(0.0065f, 8), 12, dark);
        for (int a = 0; a < 3; a++) for (int i = 0; i < 4; i++) { float p = ((i & 1) * 2 - 1) * 0.031f, q = ((i >> 1) * 2 - 1) * 0.031f; if (a == 0) Box(0, p, q, 0.062f, 0.006f, 0.006f, 0.002f, dark, 2); else if (a == 1) Box(p, 0, q, 0.006f, 0.062f, 0.006f, 0.002f, dark, 2); else Box(p, q, 0, 0.006f, 0.006f, 0.062f, 0.002f, dark, 2); }
        group = 0;
    }

    // ---------------------------------------------------------------- disegni
    static float Hash(int x, int y, int s) { uint h = (uint)(x * 374761393 + y * 668265263 + s * 1274126177); h = (h ^ (h >> 13)) * 1274126177u; h ^= h >> 16; return (h & 0xFFFFFF) / 16777216f; }
    static int Mod(int a, int m) { int r = a % m; return r < 0 ? r + m : r; }
    /// Rumore morbido che si ripete ogni px, py celle.
    static float Noise(float x, float y, int px, int py, int s) {
        int x0 = (int)Math.Floor(x), y0 = (int)Math.Floor(y); float fx = x - x0, fy = y - y0; fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy);
        float a = Hash(Mod(x0, px), Mod(y0, py), s), b = Hash(Mod(x0 + 1, px), Mod(y0, py), s), c = Hash(Mod(x0, px), Mod(y0 + 1, py), s), d = Hash(Mod(x0 + 1, px), Mod(y0 + 1, py), s);
        return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy;
    }
    static float Fbm(float u, float v, int px, int py, int s, int oct) { float t = 0, k = 0.5f, n = 0; for (int i = 0; i < oct; i++) { t += k * Noise(u * px, v * py, px, py, s + i); n += k; k *= 0.5f; px *= 2; py *= 2; } return t / n; }
    static float Smooth(float a, float b, float x) { x = Clamp((x - a) / (b - a), 0, 1); return x * x * (3 - 2 * x); }

    const int DS = 512, LAYERS = 6;
    /// R = chiaro/scuro, G = quanto è liscio, B = rilievo.
    static void Details() {
        var px = new byte[DS * DS * LAYERS * 3];
        Parallel.For(0, DS * LAYERS, delegate(int row) {
            int l = row / DS; float v = (row % DS + 0.5f) / DS;
            for (int i = 0; i < DS; i++) {
                float u = (i + 0.5f) / DS, r = 0.5f, g = 0.5f, b = 0.5f;
                if (l == 0) { // assi di rovere: 8 file, giunti sfalsati
                    int k = (int)(u * 8); float f = u * 8 - k, off = Hash(k, 3, 11), w = v + off; w -= (float)Math.Floor(w); int half = w > 0.5f ? 1 : 0; float e = half == 1 ? (w - 0.5f) * 2 : w * 2;
                    float tone = Hash(k, half, 5), wob = Fbm(u, v, 8, 4, 40, 3) * 0.03f, gr = Fbm(u + wob + tone, v, 96, 5, 20 + k, 3), pores = Fbm(u, v, 256, 24, 31, 2);
                    r = 0.36f + 0.24f * tone + 0.26f * (gr - 0.5f) - 0.10f * Smooth(0.62f, 0.8f, pores); float gap = Math.Min(Math.Min(f, 1 - f) * 0.15f, Math.Min(e, 1 - e) * 0.6f), j = Smooth(0.0007f, 0.0022f, gap); r *= 0.25f + 0.75f * j; g = 0.35f + 0.3f * gr; g *= j; b = 0.5f * j + 0.12f * gr;
                } else if (l == 1) { // stoffa a trama
                    int n = 56; float a = u * n, c = v * n; int ia = (int)a, ic = (int)c; bool over = ((ia + ic) & 1) == 0; float fa = a - ia - 0.5f, fc = c - ic - 0.5f;
                    float h = over ? (1 - 3.2f * fa * fa) * (0.75f + fc * fc * -0.6f + 0.25f) : (1 - 3.2f * fc * fc) * (0.75f + fa * fa * -0.6f + 0.25f); h = Clamp(h, 0, 1); float t = Hash(over ? ia : ic, over ? 1 : 2, 8);
                    r = 0.22f + 0.28f * h + 0.10f * (t - 0.5f) + 0.12f * (Fbm(u, v, 5, 5, 60, 4) - 0.5f) + 0.06f * (Hash(i, row, 9) - 0.5f); g = 0.5f; b = h;
                } else if (l == 2) { // tappeto a pelo corto
                    float a = Fbm(u, v, 90, 90, 70, 2), c = Fbm(u, v, 6, 6, 75, 3); r = 0.16f + 0.56f * a + 0.10f * (c - 0.5f); g = 0.5f; b = a;
                } else if (l == 3) { // intonaco spatolato
                    float a = Fbm(u, v, 4, 5, 80, 6), c = Fbm(u + a * 0.12f, v, 12, 5, 86, 4); r = 0.46f + 0.07f * (a - 0.5f) + 0.05f * (c - 0.5f); g = 0.4f + 0.4f * c; b = 0.5f * a + 0.5f * c;
                } else if (l == 4) { // noce: venature lungo v
                    float wob = 0.05f * Noise(u * 2, v * 2, 2, 2, 90) + 0.012f * Noise(u * 6, v * 5, 6, 5, 91), x = u + wob, broad = Noise(x * 9, v, 9, 1, 92), line = Noise(x * 46, v * 2, 46, 2, 93), fine = Noise(x * 150, v * 4, 150, 4, 94), hair = Noise(x * 256, v * 14, 256, 14, 95);
                    float ring = 0.5f + 0.5f * (float)Math.Sin((x * 7 + 1.4f * broad) * 6.2832f * 2); r = 0.44f + 0.12f * (broad - 0.5f) + 0.13f * (line - 0.5f) + 0.12f * (fine - 0.5f) + 0.07f * (ring - 0.5f) - 0.12f * Smooth(0.72f, 0.95f, hair); g = 0.4f + 0.25f * fine; b = 0.6f * fine + 0.4f * hair;
                } else { // pietra scura venata
                    float a = Fbm(u, v, 4, 4, 100, 6), c = Fbm(u + 0.15f * a, v + 0.1f * a, 3, 3, 107, 5), vein = 1 - Smooth(0, 0.025f, Math.Abs(c - 0.5f)); r = 0.36f + 0.24f * (a - 0.5f) + 0.30f * vein * a; g = 0.45f + 0.3f * a; b = a;
                }
                int o = (row * DS + i) * 3; px[o] = B(r); px[o + 1] = B(g); px[o + 2] = B(b);
            }
        });
        Save("superfici.png", px, DS, DS * LAYERS);
    }
    static byte B(float v) { return (byte)Clamp(v * 255 + 0.5f, 0, 255); }
    static byte Enc(float v) { return B((float)Math.Sqrt(Clamp(v / LMAX, 0, 1))); }

    const int SW = 4096, SH = 2048; const float AZ0 = -30, AZ1 = 65, EL0 = -20, EL1 = 30; static float[] skyPx = new float[SW * SH * 3];
    /// Quello che si vede dalla finestra: tramonto su un lago, montagne, una città lontana.
    static void Sky() {
        Parallel.For(0, SH, delegate(int y) {
            float el = EL1 + (EL0 - EL1) * (y + 0.5f) / SH;
            for (int x = 0; x < SW; x++) { V c = SkyAt(AZ0 + (AZ1 - AZ0) * (x + 0.5f) / SW, el, x, y); int o = (y * SW + x) * 3; skyPx[o] = c.x; skyPx[o + 1] = c.y; skyPx[o + 2] = c.z; }
        });
        // luci della città e il loro riflesso
        var r = new Rng(99);
        for (int i = 0; i < 2600; i++) {
            float az = (float)(8 + 26 * (r.Next() + r.Next() + r.Next() - 1.5f)), h = 0.1f + 3.2f * (float)Math.Pow(r.Next(), 3) * (float)Math.Exp(-Sq((az - 8) / 13)); V c = r.Next() < 0.75f ? new V(1f, 0.62f, 0.28f) : r.Next() < 0.6f ? new V(0.9f, 0.9f, 1f) : new V(0.3f, 0.85f, 0.95f); float k = r.Range(0.4f, 1.6f);
            Dot(az, h, c * k, 0.9f + r.Next(), 1); Dot(az, -h * 0.9f - 0.35f, c * (k * 0.12f), 1.6f, 9 + 9 * r.Next());
        }
        var px = new byte[SW * SH * 3]; for (int i = 0; i < px.Length; i++) px[i] = Enc(skyPx[i]);
        Save("fuori.png", px, SW, SH);
    }
    static void Dot(float az, float el, V c, float rx, float ry) {
        float X = (az - AZ0) / (AZ1 - AZ0) * SW, Y = (el - EL1) / (EL0 - EL1) * SH; int mx = (int)(rx * 3) + 1, my = (int)(ry * 3) + 1;
        for (int j = -my; j <= my; j++) for (int i = -mx; i <= mx; i++) { int x = (int)X + i, y = (int)Y + j; if (x < 0 || y < 0 || x >= SW || y >= SH) continue; float w = (float)Math.Exp(-Sq((x - X) / rx) - Sq((y - Y) / ry)); if (ry > 4) w *= 0.45f + 0.9f * Hash(1, y / 3, x / 40); int o = (y * SW + x) * 3; skyPx[o] += c.x * w; skyPx[o + 1] += c.y * w; skyPx[o + 2] += c.z * w; }
    }
    static V Mix(V a, V b, float t) { return a + (b - a) * t; }
    static V Air(float az, float el) {
        float h = Clamp(el / 48, 0, 1); V c = Mix(new V(1.05f, 0.42f, 0.16f), new V(0.42f, 0.20f, 0.28f), Smooth(0, 0.20f, h)); c = Mix(c, new V(0.085f, 0.11f, 0.24f), Smooth(0.12f, 0.50f, h)); c = Mix(c, new V(0.018f, 0.03f, 0.085f), Smooth(0.4f, 1, h));
        float sun = (float)Math.Exp(-(Sq((az + 22) / 26) + Sq(el / 11))); return c * 0.62f + new V(1.15f, 0.48f, 0.15f) * (sun * 0.75f);
    }
    static float Ridge(float az, int s, float f, float amp) { return amp * (0.35f + Fbm(az / 360 + 0.5f, 0.3f, (int)(f * 8), 4, s, 6)); }
    static V SkyAt(float az, float el, int x, int y) {
        bool lake = el < -0.35f; float e = lake ? -el * 0.9f - 0.3f : el; V c = Air(az, Math.Max(0, e));
        if (!lake || true) {
            float cl = Fbm(az / 200 + 0.5f, e / 40, 10, 14, 200, 5), band = Smooth(2, 8, e) * Smooth(30, 14, e); c = Mix(c, new V(0.95f, 0.36f, 0.22f) * (0.35f + 0.5f * (float)Math.Exp(-Sq((az + 22) / 40))), 0.55f * band * Smooth(0.52f, 0.72f, cl));
            if (!lake && Hash(x, y, 300) > 0.9996f) c = c + new V(0.7f, 0.8f, 1f) * (0.7f * Smooth(16, 40, el) * Hash(x, y, 301));
            float m1 = Ridge(az, 210, 3, 9f), m2 = Ridge(az + 40, 220, 5, 5.2f), m3 = Ridge(az + 90, 230, 9, 2.4f);
            if (e < m1) c = Mix(new V(0.20f, 0.115f, 0.15f), c, 0.25f + 0.25f * Smooth(m1, 0, e)); if (e < m2) c = Mix(new V(0.085f, 0.06f, 0.095f), new V(0.30f, 0.15f, 0.13f), 0.55f * Smooth(m2, 0, e)); if (e < m3) c = new V(0.018f, 0.016f, 0.03f) + new V(0.05f, 0.025f, 0.02f) * Smooth(m3, 0, e);
        }
        if (lake) { float rip = Fbm(az / 200 + 0.5f, el / 12, 40, 160, 240, 4); c = c * (0.55f + 0.35f * rip) + new V(0.004f, 0.007f, 0.014f); }
        return c;
    }
    static V SkySample(V d) { float az = (float)(Math.Atan2(-d.z, -d.x) * 180 / Math.PI), el = (float)(Math.Asin(Clamp(d.y, -1, 1)) * 180 / Math.PI); int x = (int)Clamp((az - AZ0) / (AZ1 - AZ0) * SW, 0, SW - 1), y = (int)Clamp((el - EL1) / (EL0 - EL1) * SH, 0, SH - 1); int o = (y * SW + x) * 3; return new V(skyPx[o], skyPx[o + 1], skyPx[o + 2]); }

    /// Etichetta della lattina, smalto della tazza, glassa, palla. 4x2 caselle da 512; v cresce verso l'alto nella casella.
    static void Atlas() {
        int C = 512, W = C * 4, H = C * 2; var px = new byte[W * H * 3];
        var spr = new Rng(5); var sp = new List<float[]>(); for (int i = 0; i < 90; i++) sp.Add(new float[] { spr.Next(), spr.Range(0.05f, 0.45f), spr.Range(0, 3.14f), spr.Next() });
        Parallel.For(0, H, delegate(int y) {
            int cy = y / C; float v = (y % C + 0.5f) / C;
            for (int x = 0; x < W; x++) {
                int cx = x / C; float u = (x % C + 0.5f) / C; V c = new V(0.5f, 0.5f, 0.5f);
                if (cx == 0 && cy == 0) { // lattina: tramonto a fasce con un pianeta ad anello, due volte
                    float a = u * 2 - (float)Math.Floor(u * 2), dx = (a - 0.5f) * 1.1f, dy = (v - 0.55f), d = (float)Math.Sqrt(dx * dx + dy * dy);
                    c = Mix(new V(0.75f, 0.10f, 0.05f), new V(0.95f, 0.42f, 0.07f), v); float wave = v - 0.22f - 0.05f * (float)Math.Sin(u * 12.566f); if (wave < 0) c = new V(0.03f, 0.06f, 0.10f); else if (wave < 0.025f) c = new V(0.95f, 0.80f, 0.55f); else if (wave < 0.05f) c = new V(0.05f, 0.30f, 0.34f);
                    if (d < 0.17f) c = Mix(new V(0.98f, 0.86f, 0.62f), new V(0.92f, 0.60f, 0.28f), Smooth(-0.08f, 0.12f, dx * 0.7f - dy * 0.7f + 0.02f * (float)Math.Sin(dy * 90)));
                    float rx = dx * 0.94f + dy * 0.34f, ry = -dx * 0.34f + dy * 0.94f, e = (float)Math.Sqrt(Sq(rx / 0.29f) + Sq(ry / 0.075f)); if (e > 0.82f && e < 1.05f && !(d < 0.17f && ry > 0)) c = new V(0.04f, 0.09f, 0.13f);
                    if (v > 0.93f || v < 0.03f) c = new V(0.70f, 0.71f, 0.73f);
                } else if (cx == 1 && cy == 0) { // tazza smaltata: sotto terracotta grezza, sopra crema con schizzi
                    float edge = 0.42f + 0.03f * (float)Math.Sin(u * 25.13f) + 0.05f * (Fbm(u, v, 8, 4, 400, 3) - 0.5f); c = v < edge ? new V(0.42f, 0.20f, 0.12f) * (0.8f + 0.4f * Fbm(u, v, 40, 40, 410, 3)) : Mix(new V(0.06f, 0.24f, 0.27f), new V(0.10f, 0.36f, 0.38f), Fbm(u, v, 10, 10, 420, 4)); if (Math.Abs(v - edge) < 0.012f) c = new V(0.72f, 0.60f, 0.42f);
                } else if (cx == 2 && cy == 0) { // ciambella: v = giro della sezione, 0.25 in alto
                    float t = Math.Abs(v - 0.25f), lim = 0.19f + 0.025f * (float)Math.Sin(u * 44) + 0.02f * (float)Math.Sin(u * 81 + 1); c = Mix(new V(0.55f, 0.28f, 0.09f), new V(0.78f, 0.52f, 0.24f), Smooth(0.2f, 0.5f, Fbm(u, v, 12, 12, 430, 4))); if (v > 0.44f && v < 0.56f || v > 0.95f) c = Mix(c, new V(0.88f, 0.70f, 0.42f), 0.7f);
                    if (t < lim) { c = new V(0.86f, 0.28f, 0.36f); foreach (var s in sp) { float dx = u - s[0], dy = (v - s[1]) * 0.55f; dx -= (float)Math.Round(dx); float ca = (float)Math.Cos(s[2]), sa = (float)Math.Sin(s[2]), p = dx * ca + dy * sa, q = -dx * sa + dy * ca; if (Math.Abs(p) < 0.017f && Math.Abs(q) < 0.0045f) c = s[3] < 0.25f ? new V(0.98f, 0.95f, 0.85f) : s[3] < 0.5f ? new V(0.98f, 0.72f, 0.12f) : s[3] < 0.75f ? new V(0.12f, 0.66f, 0.72f) : new V(0.40f, 0.20f, 0.62f); } }
                } else if (cx == 0 && cy == 1) { // palla da basket: u = giro, v = da polo a polo
                    double lat = (v - 0.5) * Math.PI, lon = u * Math.PI * 2; float X = (float)(Math.Cos(lat) * Math.Cos(lon)), Y = (float)Math.Sin(lat), Z = (float)(Math.Cos(lat) * Math.Sin(lon)); float l = Math.Min(Math.Abs(X), Math.Min(Math.Abs(Y), Math.Abs((float)Math.Sqrt(X * X * 1.0f + Sq(Math.Abs(Z) - 1.15f)) - 0.62f)));
                    c = new V(0.72f, 0.24f, 0.06f) * (0.82f + 0.36f * Fbm(u, v, 128, 64, 440, 1)); if (l < 0.028f) c = new V(0.03f, 0.025f, 0.02f);
                }
                int o = (y * W + x) * 3; px[o] = B((float)Math.Pow(Clamp(c.x, 0, 1), 1 / 2.2)); px[o + 1] = B((float)Math.Pow(Clamp(c.y, 0, 1), 1 / 2.2)); px[o + 2] = B((float)Math.Pow(Clamp(c.z, 0, 1), 1 / 2.2));
            }
        });
        Save("oggetti.png", px, W, H);
    }

    static void Save(string name, byte[] rgb, int w, int h) {
        using (var bmp = new Bitmap(w, h, PixelFormat.Format24bppRgb)) {
            var d = bmp.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.WriteOnly, PixelFormat.Format24bppRgb); var row = new byte[d.Stride];
            for (int y = 0; y < h; y++) { for (int x = 0; x < w; x++) { int o = (y * w + x) * 3; row[x * 3] = rgb[o + 2]; row[x * 3 + 1] = rgb[o + 1]; row[x * 3 + 2] = rgb[o]; } Marshal.Copy(row, 0, new IntPtr(d.Scan0.ToInt64() + (long)y * d.Stride), d.Stride); }
            bmp.UnlockBits(d); bmp.Save(Path.Combine(outDir, name), ImageFormat.Png);
        }
    }

    // ---------------------------------------------------------------- raggi
    static V[] ta, te1, te2; static int[] tpatch; static float[] tuv; static int triN; static float[] bmin, bmax; static int[] bl, bn; static int nodes; static int[] order;
    static void Build() {
        var a = new List<V>(); var e1 = new List<V>(); var e2 = new List<V>(); var tp = new List<int>(); var uv = new List<float>();
        for (int k = 0; k < patches.Count; k++) { var q = patches[k]; if (q.group != 0) continue; for (int j = 0; j < q.nv; j++) for (int i = 0; i < q.nu; i++) {
            V p0 = q.p[q.I(i, j)], p1 = q.p[q.I(i + 1, j)], p2 = q.p[q.I(i + 1, j + 1)], p3 = q.p[q.I(i, j + 1)]; if (q.flip) { V t = p1; p1 = p3; p3 = t; } // normale geometrica verso fuori
            float u0 = q.lx + q.us[i] * (q.lw - 1), u1 = q.lx + q.us[i + 1] * (q.lw - 1), v0 = q.ly + q.vs[j] * (q.lh - 1), v1 = q.ly + q.vs[j + 1] * (q.lh - 1); float[] c1 = q.flip ? new float[] { u0, v1 } : new float[] { u1, v0 }, c3 = q.flip ? new float[] { u1, v0 } : new float[] { u0, v1 };
            uv.AddRange(new float[] { u0, v0, c1[0], c1[1], u1, v1, u0, v0, u1, v1, c3[0], c3[1] });
            a.Add(p0); e1.Add(p1 - p0); e2.Add(p2 - p0); tp.Add(k); a.Add(p0); e1.Add(p2 - p0); e2.Add(p3 - p0); tp.Add(k); } }
        triN = a.Count; var A = a.ToArray(); var E1 = e1.ToArray(); var E2 = e2.ToArray(); var T = tp.ToArray(); var cen = new V[triN]; order = new int[triN];
        for (int i = 0; i < triN; i++) { order[i] = i; cen[i] = A[i] + (E1[i] + E2[i]) * (1 / 3f); }
        bmin = new float[triN * 6 + 6]; bmax = new float[triN * 6 + 6]; bl = new int[triN * 2 + 2]; bn = new int[triN * 2 + 2]; nodes = 1; Split(0, 0, triN, A, E1, E2, cen);
        ta = new V[triN]; te1 = new V[triN]; te2 = new V[triN]; tpatch = new int[triN]; tuv = new float[triN * 6]; for (int i = 0; i < triN; i++) { int o = order[i]; ta[i] = A[o]; te1[i] = E1[o]; te2[i] = E2[o]; tpatch[i] = T[o]; for (int k = 0; k < 6; k++) tuv[i * 6 + k] = uv[o * 6 + k]; }
    }
    static float Get(V v, int a) { return a == 0 ? v.x : a == 1 ? v.y : v.z; }
    static void Split(int node, int from, int count, V[] A, V[] E1, V[] E2, V[] cen) {
        for (int k = 0; k < 3; k++) { float lo = 1e9f, hi = -1e9f; for (int i = from; i < from + count; i++) { int o = order[i]; float p = Get(A[o], k), q = p + Get(E1[o], k), r = p + Get(E2[o], k); lo = Math.Min(lo, Math.Min(p, Math.Min(q, r))); hi = Math.Max(hi, Math.Max(p, Math.Max(q, r))); } bmin[node * 3 + k] = lo - 1e-5f; bmax[node * 3 + k] = hi + 1e-5f; }
        if (count <= 4) { bl[node] = from; bn[node] = count; return; }
        float best = 1e30f; int ax = -1, cut = 0; const int BINS = 16;
        float[] cl = new float[3], ch = new float[3];
        for (int k = 0; k < 3; k++) {
            float lo = 1e9f, hi = -1e9f; for (int i = from; i < from + count; i++) { float c = Get(cen[order[i]], k); if (c < lo) lo = c; if (c > hi) hi = c; } cl[k] = lo; ch[k] = hi; if (hi - lo < 1e-6f) continue;
            var cnt = new int[BINS]; var mn = new V[BINS]; var mx = new V[BINS]; for (int b = 0; b < BINS; b++) { mn[b] = new V(1e9f, 1e9f, 1e9f); mx[b] = new V(-1e9f, -1e9f, -1e9f); }
            for (int i = from; i < from + count; i++) { int o = order[i]; int b = Math.Min(BINS - 1, (int)((Get(cen[o], k) - lo) / (hi - lo) * BINS)); cnt[b]++; Grow(ref mn[b], ref mx[b], A[o]); Grow(ref mn[b], ref mx[b], A[o] + E1[o]); Grow(ref mn[b], ref mx[b], A[o] + E2[o]); }
            var right = new float[BINS]; V m0 = new V(1e9f, 1e9f, 1e9f), m1 = m0 * -1; int n = 0; for (int b = BINS - 1; b > 0; b--) { if (cnt[b] > 0) { Grow(ref m0, ref m1, mn[b]); Grow(ref m0, ref m1, mx[b]); } n += cnt[b]; right[b] = n == 0 ? 0 : n * Area(m0, m1); }
            m0 = new V(1e9f, 1e9f, 1e9f); m1 = m0 * -1; n = 0; for (int b = 0; b < BINS - 1; b++) { if (cnt[b] > 0) { Grow(ref m0, ref m1, mn[b]); Grow(ref m0, ref m1, mx[b]); } n += cnt[b]; if (n == 0 || n == count) continue; float cost = n * Area(m0, m1) + right[b + 1]; if (cost < best) { best = cost; ax = k; cut = b; } }
        }
        int mid = from;
        if (ax >= 0) { for (int i = from; i < from + count; i++) { int b = Math.Min(BINS - 1, (int)((Get(cen[order[i]], ax) - cl[ax]) / (ch[ax] - cl[ax]) * BINS)); if (b <= cut) { int t = order[i]; order[i] = order[mid]; order[mid] = t; mid++; } } }
        if (mid == from || mid == from + count) mid = from + count / 2;
        int l = nodes; nodes += 2; bl[node] = l; bn[node] = 0; Split(l, from, mid - from, A, E1, E2, cen); Split(l + 1, mid, from + count - mid, A, E1, E2, cen);
    }
    static void Grow(ref V a, ref V b, V p) { if (p.x < a.x) a.x = p.x; if (p.y < a.y) a.y = p.y; if (p.z < a.z) a.z = p.z; if (p.x > b.x) b.x = p.x; if (p.y > b.y) b.y = p.y; if (p.z > b.z) b.z = p.z; }
    static float Area(V a, V b) { V d = b - a; return d.x * d.y + d.y * d.z + d.z * d.x; }

    static float BoxHit(int n, V o, V inv, float far) {
        int i = n * 3; float a = (bmin[i] - o.x) * inv.x, b = (bmax[i] - o.x) * inv.x, lo = a < b ? a : b, hi = a < b ? b : a;
        a = (bmin[i + 1] - o.y) * inv.y; b = (bmax[i + 1] - o.y) * inv.y; float l = a < b ? a : b, h = a < b ? b : a; if (l > lo) lo = l; if (h < hi) hi = h;
        a = (bmin[i + 2] - o.z) * inv.z; b = (bmax[i + 2] - o.z) * inv.z; l = a < b ? a : b; h = a < b ? b : a; if (l > lo) lo = l; if (h < hi) hi = h;
        return hi >= lo && hi > 0 && lo < far ? lo : 1e30f;
    }
    /// Triangolo colpito, -1 = nessuno. any = basta sapere se c'è qualcosa.
    static int Trace(V o, V d, ref float far, int[] stack, bool any) {
        V inv = new V(1 / (Math.Abs(d.x) < 1e-9f ? 1e-9f : d.x), 1 / (Math.Abs(d.y) < 1e-9f ? 1e-9f : d.y), 1 / (Math.Abs(d.z) < 1e-9f ? 1e-9f : d.z)); int sp = 0, hit = -1, n = 0;
        while (true) {
            if (bn[n] > 0) {
                for (int i = bl[n], e = i + bn[n]; i < e; i++) {
                    V e1 = te1[i], e2 = te2[i], p = d.Cross(e2); float det = e1.Dot(p); if (det > -1e-12f && det < 1e-12f) continue; float id = 1 / det; V s = o - ta[i]; float u = s.Dot(p) * id; if (u < 0 || u > 1) continue; V q = s.Cross(e1); float v = d.Dot(q) * id; if (v < 0 || u + v > 1) continue; float t = e2.Dot(q) * id;
                    if (t > 1e-4f && t < far) { far = t; hit = i; if (any) return hit; }
                }
            } else {
                int l = bl[n]; float a = BoxHit(l, o, inv, far), b = BoxHit(l + 1, o, inv, far);
                if (a < 1e29f || b < 1e29f) { if (a <= b) { if (b < 1e29f) stack[sp++] = l + 1; n = l; } else { if (a < 1e29f) stack[sp++] = l; n = l + 1; } continue; }
            }
            if (sp == 0) return hit; n = stack[--sp];
        }
    }

    class Light { public V o, e1, e2, n, emit; public float area, pick, beam; }
    static List<Light> lights = new List<Light>(); static float[] cum; static bool screenOnly;
    static void Lights() {
        lights.Clear();
        if (screenOnly) { // un canale per terzo di schermo (sinistra, centro, destra); parte della luce esce anche dietro, sulla parete
            float w = 1.6f, h = 0.9f; for (int k = 0; k < 6; k++) { int s = k / 3; var l = new Light(); l.o = new V(-w / 2 + w / 3 * (k % 3), EYE - h / 2, SCREEN + (s == 0 ? 0.01f : -0.03f)); l.e1 = new V(w / 3, 0, 0); l.e2 = new V(0, h, 0); l.n = new V(0, 0, s == 0 ? 1 : -1); l.area = w * h / 3; l.emit = Ax(k % 3, 1) * (s == 0 ? 1f : 0.55f); lights.Add(l); }
        } else foreach (var q in patches) if (q.group == 0 && (mats[q.mat].kind == Mat.LIGHT || mats[q.mat].kind == Mat.FLAME)) for (int j = 0; j < q.nv; j++) for (int i = 0; i < q.nu; i++) {
            var l = new Light(); l.o = q.p[q.I(i, j)]; l.e1 = q.p[q.I(i + 1, j)] - l.o; l.e2 = q.p[q.I(i, j + 1)] - l.o; V c = l.e1.Cross(l.e2); l.area = c.Len(); if (l.area < 1e-9f) continue; l.n = q.n[q.I(i, j)]; l.emit = mats[q.mat].emit * mats[q.mat].power; l.beam = mats[q.mat].beam; if (mats[q.mat].kind == Mat.FLAME) l.emit = l.emit * (1.5f * (float)Math.Exp(-2.2 * (j + 0.5) / q.nv)); lights.Add(l); }
        cum = new float[lights.Count]; float t = 0; for (int i = 0; i < cum.Length; i++) { t += lights[i].area * lights[i].emit.Max(); cum[i] = t; } for (int i = 0; i < cum.Length; i++) { lights[i].pick = lights[i].area * lights[i].emit.Max() / t; cum[i] /= t; }
    }
    /// Fra 16 punti luce presi a caso si tiene uno solo, più spesso quello che illumina di più: un raggio, poca grana.
    static V Direct(V p, V n, Rng r, int[] st) {
        const int C = 24; float tot = 0, keep = 0, best = 0; V col = new V(0, 0, 0), dir = col; float x0 = r.Next();
        for (int c = 0; c < C; c++) {
            float x = (c + x0) / C; int i = Array.BinarySearch(cum, x); if (i < 0) i = ~i; if (i >= cum.Length) i = cum.Length - 1; var l = lights[i]; V d = l.o + l.e1 * r.Next() + l.e2 * r.Next() - p; float d2 = d.Dot(d), len = (float)Math.Sqrt(d2); d = d * (1 / len);
            float a = n.Dot(d), b = -l.n.Dot(d); if (a <= 0 || b <= 0) continue; if (l.beam > 0) b = (float)Math.Pow(b, l.beam); V e = l.emit * (a * b * l.area / (Math.Max(d2, 2e-4f) * l.pick * 3.14159f)); float w = e.x + e.y + e.z; if (w <= 0) continue; tot += w; if (r.Next() * tot < w) { keep = w; col = e; dir = d; best = len; }
        }
        if (keep <= 0) return new V(0, 0, 0); float far = best - 0.004f; if (far > 0.001f && Trace(p, dir, ref far, st, true) >= 0) return new V(0, 0, 0);
        return col * Math.Min(tot / (keep * C), 1e6f); // già diviso per pi: resta da moltiplicare per il colore
    }
    static V Cos(V n, Rng r) { float a = r.Next() * 6.2831853f, u = r.Next(), s = (float)Math.Sqrt(u); V t = Math.Abs(n.y) < 0.9f ? new V(0, 1, 0).Cross(n).Norm() : new V(1, 0, 0).Cross(n).Norm(), b = n.Cross(t); return (t * (s * (float)Math.Cos(a)) + b * (s * (float)Math.Sin(a)) + n * (float)Math.Sqrt(1 - u)).Norm(); }
    static V Tone(Mat m) { V c = m.color * (m.layer == 0 ? 0.85f : 0.9f); if (!screenOnly) return c; float g = c.x * 0.3f + c.y * 0.59f + c.z * 0.11f; return new V(g, g, g); }

    /// Luce già calcolata nel punto o + d*far del triangolo h.
    static V Read(int h, V p, V[] lm) {
        V w = p - ta[h], a = te1[h], b = te2[h]; float aa = a.Dot(a), ab = a.Dot(b), bb = b.Dot(b), wa = w.Dot(a), wb = w.Dot(b), det = aa * bb - ab * ab; if (det < 1e-20f) return new V(0, 0, 0); float u = (bb * wa - ab * wb) / det, v = (aa * wb - ab * wa) / det, k = 1 - u - v; int i = h * 6;
        return lm[(int)(tuv[i + 1] * k + tuv[i + 3] * u + tuv[i + 5] * v + 0.5f) * LM + (int)(tuv[i] * k + tuv[i + 2] * u + tuv[i + 4] * v + 0.5f)];
    }
    /// Un raggio di rimbalzo: colore di quello che si incontra per la luce che ci arriva.
    static V Bounce(V p, V n, Rng r, int[] st, V[] lm, ref int back) {
        V d = Cos(n, r); float far = 1e9f; int h = Trace(p, d, ref far, st, false); if (h < 0) return new V(0, 0, 0); var m = mats[patches[tpatch[h]].mat];
        if (te1[h].Cross(te2[h]).Dot(d) > 0) { back++; return new V(0, 0, 0); } if (m.kind == Mat.SKY) return screenOnly ? new V(0, 0, 0) : SkySample(d); if (m.kind != Mat.PLAIN) return new V(0, 0, 0);
        return Tone(m) * Read(h, p + d * far, lm);
    }

    // ---------------------------------------------------------------- foglio della luce
    static int LM = 1024;
    static void Pack() {
        var l = new List<Patch>(); foreach (var q in patches) if (q.group == 0) l.Add(q); float d = 120;
        while (true) {
            foreach (var q in l) { bool e = mats[q.mat].kind != Mat.PLAIN; q.lw = e ? 2 : (int)Clamp(q.w * d * q.dens + 1.5f, 2, LM / 2); q.lh = e ? 2 : (int)Clamp(q.h * d * q.dens + 1.5f, 2, LM / 2); }
            l.Sort(delegate(Patch a, Patch b) { int c = b.lh.CompareTo(a.lh); return c != 0 ? c : b.lw.CompareTo(a.lw); }); int x = 0, y = 0, row = 0; bool ok = true;
            foreach (var q in l) { if (x + q.lw + 2 > LM) { x = 0; y += row; row = 0; } if (y + q.lh + 2 > LM) { ok = false; break; } q.lx = x + 1; q.ly = y + 1; x += q.lw + 2; row = Math.Max(row, q.lh + 2); }
            if (ok) break; d *= 0.97f;
        }
        Console.WriteLine("foglio {0}, {1:0} punti al metro, {2} pezze", LM, d, l.Count);
    }
    static int Seg(float[] a, float x, out float f) { int i = 0; while (i < a.Length - 2 && x > a[i + 1]) i++; f = a[i + 1] - a[i] < 1e-9f ? 0 : (x - a[i]) / (a[i + 1] - a[i]); return i; }
    static void Point(Patch q, float u, float v, out V p, out V n) {
        float fu, fv; int i = Seg(q.us, u, out fu), j = Seg(q.vs, v, out fv); int a = q.I(i, j), b = q.I(i + 1, j), c = q.I(i, j + 1), d = q.I(i + 1, j + 1); float w0 = (1 - fu) * (1 - fv), w1 = fu * (1 - fv), w2 = (1 - fu) * fv, w3 = fu * fv;
        p = q.p[a] * w0 + q.p[b] * w1 + q.p[c] * w2 + q.p[d] * w3; n = (q.n[a] * w0 + q.n[b] * w1 + q.n[c] * w2 + q.n[d] * w3).Norm();
    }
    static V[] Bake(int spp) {
        V[] first = Pass(spp, null, 1), lm = first; int[] rays = { Math.Max(8, spp / 6), Math.Max(8, spp / 6), Math.Max(8, spp / 6), spp };
        foreach (int k in rays) { V[] g = Pass(k, lm, k == spp ? 2 : 3); lm = new V[LM * LM]; for (int i = 0; i < lm.Length; i++) lm[i] = first[i] + g[i]; }
        return lm;
    }
    /// lm = null: luce diretta delle lampade; altrimenti un giro di rimbalzi.
    static V[] Pass(int spp, V[] lm, int soft) {
        var img = new V[LM * LM]; var ok = new bool[LM * LM]; var jobs = new List<int[]>(); for (int k = 0; k < patches.Count; k++) if (patches[k].group == 0 && mats[patches[k].mat].kind == Mat.PLAIN) for (int y = 0; y < patches[k].lh; y++) jobs.Add(new int[] { k, y });
        Parallel.For(0, jobs.Count, delegate(int jj) {
            var q = patches[jobs[jj][0]]; int y = jobs[jj][1]; var r = new Rng((uint)(jj + 1)); var st = new int[128];
            for (int x = 0; x < q.lw; x++) {
                V sum = new V(0, 0, 0); int back = 0;
                for (int s = 0; s < spp; s++) { V p, n; Point(q, Clamp((x + r.Next() - 0.5f) / (q.lw - 1), 0.002f, 0.998f), Clamp((y + r.Next() - 0.5f) / (q.lh - 1), 0.002f, 0.998f), out p, out n); p = p + n * 0.0015f; sum = sum + (lm == null ? Direct(p, n, r, st) : Bounce(p, n, r, st, lm, ref back)); }
                int o = (q.ly + y) * LM + q.lx + x, tried = spp; if (lm == null) { tried = 12; for (int s = 0; s < tried; s++) { V p, n; Point(q, Clamp((x + r.Next() - 0.5f) / (q.lw - 1), 0.002f, 0.998f), Clamp((y + r.Next() - 0.5f) / (q.lh - 1), 0.002f, 0.998f), out p, out n); float far = 1e9f; V d = Cos(n, r); int h = Trace(p + n * 0.0015f, d, ref far, st, false); if (h >= 0 && te1[h].Cross(te2[h]).Dot(d) > 0) back++; } }
                img[o] = sum * (1f / spp); ok[o] = back < tried * 0.35f;
            }
        });
        // meno grana, senza uscire dalla pezza; i punti chiusi dentro a un mobile prendono dai vicini
        {
            var src = (V[])img.Clone(); Parallel.ForEach(patches, delegate(Patch q) {
                if (q.group != 0 || mats[q.mat].kind != Mat.PLAIN) return; var near = new float[25];
                for (int y = 0; y < q.lh; y++) for (int x = 0; x < q.lw; x++) { int c = 0; for (int j = -2; j <= 2; j++) for (int i = -2; i <= 2; i++) { int a = x + i, b = y + j; if (a < 0 || b < 0 || a >= q.lw || b >= q.lh) continue; int k = (q.ly + b) * LM + q.lx + a; if (ok[k]) { V e = src[k]; near[c++] = e.x + e.y + e.z; } }
                    if (c < 5) continue; Array.Sort(near, 0, c); int o = (q.ly + y) * LM + q.lx + x; V m = src[o]; float l = m.x + m.y + m.z, top = near[c * 3 / 4] * 1.12f + 0.002f; if (l > top) img[o] = m * (top / l); }
            });
        }
        for (int pass = 0; pass < soft; pass++) {
            var src = (V[])img.Clone(); var was = (bool[])ok.Clone();
            Parallel.ForEach(patches, delegate(Patch q) {
                if (q.group != 0 || mats[q.mat].kind != Mat.PLAIN) return;
                for (int y = 0; y < q.lh; y++) for (int x = 0; x < q.lw; x++) {
                    int o = (q.ly + y) * LM + q.lx + x; V c = src[o], s = new V(0, 0, 0); float w = 0, lc = c.x + c.y + c.z;
                    for (int j = -2; j <= 2; j++) for (int i = -2; i <= 2; i++) { int a = x + i, b = y + j; if (a < 0 || b < 0 || a >= q.lw || b >= q.lh) continue; int k = (q.ly + b) * LM + q.lx + a; if (!was[k]) continue; V e = src[k]; float le = e.x + e.y + e.z, df = was[o] ? (le - lc) / (0.12f * (le + lc) + 0.01f) : 0, g = (float)Math.Exp(-(i * i + j * j) * 0.35f - df * df); s = s + e * g; w += g; }
                    if (w > 0) { img[o] = s * (1 / w); ok[o] = true; }
                }
            });
        }
        foreach (var q in patches) if (q.group == 0) for (int y = -1; y <= q.lh; y++) for (int x = -1; x <= q.lw; x++) if (x < 0 || y < 0 || x >= q.lw || y >= q.lh) img[(q.ly + y) * LM + q.lx + x] = img[(q.ly + Math.Max(0, Math.Min(q.lh - 1, y))) * LM + q.lx + Math.Max(0, Math.Min(q.lw - 1, x))];
        return img;
    }
    static byte[] Coded(V[] a, float k) { var o = new byte[a.Length * 3]; for (int i = 0; i < a.Length; i++) { o[i * 3] = Enc(a[i].x * k); o[i * 3 + 1] = Enc(a[i].y * k); o[i * 3 + 2] = Enc(a[i].z * k); } return o; }

    /// La stanza vista dal tavolino, tutto attorno: serve ai riflessi e a illuminare gli oggetti.
    static void Around(V[] lm) {
        int W = 512, H = 256; var img = new V[W * H]; V eye = new V(0, 0.95f, -1.3f);
        Parallel.For(0, H, delegate(int y) {
            var st = new int[128]; var r = new Rng((uint)(y + 1)); for (int x = 0; x < W; x++) { V s = new V(0, 0, 0); int N = 16; for (int k = 0; k < N; k++) {
                double az = (x + r.Next()) / W * Math.PI * 2 - Math.PI, el = Math.PI / 2 - (y + r.Next()) / H * Math.PI; V d = new V((float)(Math.Cos(el) * Math.Sin(az)), (float)Math.Sin(el), (float)(-Math.Cos(el) * Math.Cos(az))); float far = 1e9f; int h = Trace(eye, d, ref far, st, false); if (h < 0) continue; var q = patches[tpatch[h]]; var m = mats[q.mat];
                if (m.kind == Mat.SKY) s = s + SkySample(d); else if (m.kind != Mat.PLAIN) { V e = m.emit; s = s + e * Math.Min(1, 3f / e.Max()); } else s = s + Tone(m) * Read(h, eye + d * far, lm);
            } img[y * W + x] = s * (1f / N); }
        });
        Save("attorno.png", Coded(img, 1), W, H);
    }

    // ---------------------------------------------------------------- file per il telefono
    /// Posizioni: il piccolo scarto evita che lo stesso spigolo, calcolato da due facce, finisca su due valori vicini (si vedevano fessure).
    static short At(float v, float k) { return S(v + 0.137f / k, k); }
    static short S(float v, float k) { return (short)Math.Round(Clamp(v * k, -32767, 32767)); }
    static void Write() {
        using (var f = new BinaryWriter(File.Create(Path.Combine(outDir, "stanza.bin")))) {
            int groups = objNames.Count + 1; var vert = new MemoryStream(); var vw = new BinaryWriter(vert); var idx = new List<int>(); var first = new int[groups]; var count = new int[groups]; int n = 0;
            for (int g = 0; g < groups; g++) {
                first[g] = idx.Count; float ps = g == 0 ? 4000 : 200000; V off = g == 0 ? new V(0, EYE, 0) : new V(0, 0, 0);
                foreach (var q in patches) { if (q.group != g) continue;
                    for (int j = 0; j <= q.nv; j++) for (int i = 0; i <= q.nu; i++) {
                        int k = q.I(i, j); V p = q.p[k] - off, m = q.n[k]; vw.Write(At(p.x, ps)); vw.Write(At(p.y, ps)); vw.Write(At(p.z, ps)); vw.Write((short)q.mat);
                        vw.Write((sbyte)Math.Round(m.x * 127)); vw.Write((sbyte)Math.Round(m.y * 127)); vw.Write((sbyte)Math.Round(m.z * 127)); vw.Write((sbyte)0);
                        float lu = g == 0 ? (q.lx + 0.5f + q.us[i] * (q.lw - 1)) / LM : 0, lv = g == 0 ? (q.ly + 0.5f + q.vs[j] * (q.lh - 1)) / LM : 0; vw.Write((ushort)(lu * 65535)); vw.Write((ushort)(lv * 65535)); vw.Write(S(q.du[k], g == 0 ? 2048 : 32000)); vw.Write(S(q.dv[k], g == 0 ? 2048 : 32000));
                    }
                    for (int j = 0; j < q.nv; j++) for (int i = 0; i < q.nu; i++) { int a = n + q.I(i, j), b = n + q.I(i + 1, j), c = n + q.I(i + 1, j + 1), d = n + q.I(i, j + 1); if (q.flip) { int t = b; b = d; d = t; } idx.Add(a); idx.Add(b); idx.Add(c); idx.Add(a); idx.Add(c); idx.Add(d); }
                    n += q.p.Length; }
                count[g] = idx.Count - first[g];
            }
            f.Write(0x315A5453); f.Write(mats.Count); f.Write(groups); f.Write(n); f.Write(idx.Count); f.Write(solids.Count);
            foreach (var m in mats) { V c = m.kind == Mat.LIGHT || m.kind == Mat.FLAME ? m.emit : m.color; f.Write(c.x); f.Write(c.y); f.Write(c.z); f.Write((float)m.kind); f.Write(m.rough); f.Write(m.f0); f.Write((float)m.layer); f.Write(1 / m.tile); }
            for (int g = 0; g < groups; g++) { f.Write(first[g]); f.Write(count[g]); f.Write(g == 0 ? 0f : objShape[g - 1][0]); f.Write(g == 0 ? 0f : objShape[g - 1][1]); }
            foreach (var s in solids) for (int i = 0; i < 6; i++) f.Write(s[i] - (i % 3 == 1 ? EYE : 0));
            vw.Flush(); f.Write(vert.ToArray()); foreach (int i in idx) f.Write(i);
            Console.WriteLine("{0} vertici, {1} triangoli, {2} materiali, {3} solidi", n, idx.Count / 3, mats.Count, solids.Count);
        }
    }

    static void Main(string[] a) {
        outDir = a[0]; int spp = a.Length > 1 ? int.Parse(a[1]) : 64; if (a.Length > 2) LM = int.Parse(a[2]); Directory.CreateDirectory(outDir); var w = System.Diagnostics.Stopwatch.StartNew();
        Room(); Objects(); Sky(); Details(); Atlas(); Pack(); Write(); Build(); Console.WriteLine("{0} triangoli, disegni pronti in {1:0.0} s", triN, w.Elapsed.TotalSeconds);
        Lights(); V[] room = Bake(spp); Console.WriteLine("luce della stanza: {0:0.0} s", w.Elapsed.TotalSeconds); Save("luce.png", Coded(room, 1), LM, LM); Around(room);
        screenOnly = true; Lights(); Save("schermo.png", Coded(Bake(Math.Max(8, spp / 2)), 8), LM, LM); Console.WriteLine("luce dello schermo: {0:0.0} s", w.Elapsed.TotalSeconds);
    }
}
