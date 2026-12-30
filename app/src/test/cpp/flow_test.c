// Prova sul PC del flusso ottico: un disegno mosso di quantità note.
//   cc -O2 -Wall -Wextra -fsanitize=address,undefined -I app/src/main/cpp app/src/test/cpp/flow_test.c app/src/main/cpp/flow.c -lm -o flow_test && ./flow_test
#include "flow.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

enum { W = 320, H = 240 };
static uint8_t im[W * H];
static int bad;

static float skin(float x, float y) {
    return 120 + 14 * sinf(x * 0.31f + 2 * sinf(y * 0.07f)) + 12 * cosf(y * 0.27f + 1.5f * sinf(x * 0.09f)) + 20 * sinf(x * 0.05f) * cosf(y * 0.06f);
}

// disegno spostato di (dx, dy), con grana e luce
static void draw(float dx, float dy, float grain, float light) {
    for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
        float v = skin((float) x - dx, (float) y - dy) * light + grain * ((float) rand() / (float) RAND_MAX - 0.5f) * 3.4f;
        im[y * W + x] = (uint8_t) (v < 0 ? 0 : v > 255 ? 255 : v);
    }
}

static void check(const char *what, int ok) { printf("%s  %s\n", ok ? "ok " : "NO ", what); if (!ok) bad++; }

static const float square[] = {90, 60, 230, 60, 230, 180, 90, 180};

static void moved(const char *what, float dx, float dy, float gx, float gy, float grain, float light, float most) {
    Flow *f = flow_new(W, H);
    float p[64], q[64];
    uint8_t ok[32];
    draw(0, 0, grain, 1); flow_feed(f, im, W);
    int n = flow_pick(f, square, 4, NULL, 0, 12, p, 32);
    memcpy(q, p, sizeof p);
    draw(dx, dy, grain, light); flow_feed(f, im, W);
    int got = flow_track(f, q, n, gx, gy, ok);
    float sum = 0;
    for (int i = 0; i < n; i++) if (ok[i]) sum += hypotf(q[2 * i] - p[2 * i] - dx, q[2 * i + 1] - p[2 * i + 1] - dy);
    char line[160];
    snprintf(line, sizeof line, "%s: %d punti su %d, errore medio %.3f", what, got, n, got ? sum / got : -1);
    check(line, n >= 15 && got * 10 >= n * 7 && sum / got < most);
    flow_free(f);
}

int main(void) {
    moved("fermo", 0, 0, 0, 0, 0, 1, 0.02f);
    moved("mezzo punto", 0.5f, -0.3f, 0, 0, 0, 1, 0.05f);
    moved("con la grana", 1.7f, 2.2f, 0, 0, 5, 1, 0.3f);
    moved("luce che cambia", 3, -2, 0, 0, 1, 0.85f, 0.3f);
    moved("lontano, previsto", 26, 17, 22, 14, 2, 1, 0.3f);

    Flow *f = flow_new(W, H);
    float p[64];
    uint8_t ok[32];
    check("niente immagini, niente punti", flow_pick(f, square, 4, NULL, 0, 12, p, 32) == 0);
    memset(im, 128, sizeof im); flow_feed(f, im, W);
    check("tinta unita: niente da riconoscere", flow_pick(f, square, 4, NULL, 0, 12, p, 32) == 0);
    draw(0, 0, 0, 1); flow_feed(f, im, W);
    const float out[] = {-500, -500, 900, -500, 900, 900, -500, 900};
    int n = flow_pick(f, out, 4, NULL, 0, 6, p, 32), in = n > 0;
    for (int i = 0; i < n; i++) in &= p[2 * i] > 8 && p[2 * i] < W - 9 && p[2 * i + 1] > 8 && p[2 * i + 1] < H - 9;
    check("poligono più grande dell'immagine: punti dentro", in);
    float far[] = {-50, 20, 5000, 5000, NAN, 3, 2, 2};
    check("punti fuori o senza senso: persi, non un errore", flow_track(f, far, 4, 0, 0, ok) == 0);
    // una faccia della scena sparita: i punti non si inventano
    draw(0, 0, 0, 1); flow_feed(f, im, W);
    n = flow_pick(f, square, 4, NULL, 0, 12, p, 32);
    for (int i = 0; i < W * H; i++) im[i] = (uint8_t) (rand() % 256);
    flow_feed(f, im, W);
    check("immagine tutta diversa: quasi nessuno ritrovato", flow_track(f, p, n, 0, 0, ok) <= n / 5);
    flow_free(f);
    check("misure assurde rifiutate", flow_new(10, 10) == NULL);
    return bad ? 1 : 0;
}
