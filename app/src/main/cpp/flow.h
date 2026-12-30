// Flusso ottico: dove sono finiti certi punti da un'immagine alla successiva. Solo conti in C, senza librerie: si compila e si prova anche sul PC.
#pragma once
#include <stdint.h>

#define FLOW_LEVELS 4

typedef struct Flow Flow;

Flow *flow_new(int w, int h);
void flow_free(Flow *f);
// Immagine nuova, solo luminosità. Quella di prima resta per il confronto.
void flow_feed(Flow *f, const uint8_t *y, int stride);
// Segue n punti (x, y uno dopo l'altro) dalla penultima all'ultima immagine e li aggiorna sul posto. (gx, gy) = spostamento previsto.
// ok[i] = 1 se il punto si è ritrovato, andata e ritorno. Restituisce quanti.
int flow_track(const Flow *f, float *pts, int n, float gx, float gy, uint8_t *ok);
// Sceglie nell'ultima immagine punti ben riconoscibili dentro al poligono (k vertici), lontani almeno gap da quelli che ci sono già.
int flow_pick(const Flow *f, const float *poly, int k, const float *have, int n, float gap, float *out, int max);
