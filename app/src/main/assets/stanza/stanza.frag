#version 300 es
// La luce di lampade, camino e finestra è già calcolata (uLuce, uAttorno); quella dello schermo si colora in diretta.
precision highp float;
precision highp sampler2DArray;
uniform vec4 uMat[96];         // per materiale: colore e tipo; ruvidità, riflesso, trama, ripetizione
uniform sampler2D uLuce;       // luce delle lampade
uniform sampler2D uSchermo;    // luce dello schermo bianco: un canale per ogni terzo
uniform sampler2D uAttorno;    // la stanza tutto attorno, per i riflessi
uniform sampler2D uFuori;      // oltre la finestra
uniform sampler2D uOggetti;
uniform sampler2DArray uTrame;
uniform sampler2D uImage;      // lo schermo in piccolo, con le sue mipmap; gamma, v verso l'alto
uniform sampler2D uZones;      // 3 punti: colore medio dei tre terzi, radice quadrata
uniform float uImageW;
uniform vec3 uEye;
uniform vec4 uRect;            // schermo: centro y, z, mezza larghezza, mezza altezza
uniform vec4 uBlock[6];        // tre scatole che coprono i riflessi: min, max
uniform vec4 uThing[6];        // oggetti: centro e raggio, per le ombre; raggio 0 = non c'è
uniform vec4 uNear;            // sfera che contiene tutte le loro ombre: fuori di lì non si calcolano
uniform float uLamp;
uniform float uBright;         // quanta luce fa lo schermo
uniform float uObject;
uniform float uTime;
uniform float uWide;
uniform mat3 uGamut;           // dai colori del telefono a quelli del pannello degli occhiali
uniform vec2 uTone;            // ritocco a occhio: saturazione, tinta calda
uniform float uGlow;           // oggetto indicato o preso
in vec3 vPos;
in vec3 vNormal;
in vec3 vLocal;
centroid in vec2 vLight; // centroid: sul bordo di una faccia non deve prendere la luce della pezza accanto nel foglio
in vec2 vDetail;
flat in int vMat;
out vec4 fragColor;

const vec3 LO = vec3(-3.2, -1.15, -3.9);
const vec3 HI = vec3(3.2, 1.65, 2.2);
const vec3 PROBE = vec3(0.0, -0.2, -1.3);
const float PI = 3.14159265;

vec3 dec(vec3 c) { return c * c * 6.0; }
float fifth(float x) { float q = x * x; return q * q * x; }
float hash(vec2 p) { vec3 q = fract(vec3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
float noise(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y); }
float fbm(vec2 p) { return 0.5 * noise(p) + 0.25 * noise(p * 2.03 + 7.1) + 0.125 * noise(p * 4.1 + 3.7) + 0.0625 * noise(p * 8.2); }

vec3 around(vec3 d, float lod) {
    vec2 uv = vec2(atan(d.x, -d.z) / (2.0 * PI) + 0.5, acos(clamp(d.y, -1.0, 1.0)) / PI);
    return dec(textureLod(uAttorno, uv, lod).rgb);
}

// da p verso d: dove si esce dalla stanza, visto dal punto in cui l'immagine attorno è stata presa
vec3 leave(vec3 p, vec3 d) {
    vec3 t = max((LO - p) / d, (HI - p) / d);
    return p + d * max(min(t.x, min(t.y, t.z)), 0.0) - PROBE;
}

float covered(vec3 p, vec3 d, float far) {
    float open = 1.0;
    vec3 k = 1.0 / d;
    for (int i = 0; i < 3; i++) {
        vec3 a = (uBlock[i * 2].xyz - p) * k, b = (uBlock[i * 2 + 1].xyz - p) * k;
        vec3 lo = min(a, b), hi = max(a, b);
        float s = max(lo.x, max(lo.y, lo.z)), e = min(hi.x, min(hi.y, hi.z));
        if (e > max(s, 0.0) && s < far && s > 0.004) open = 0.0;
    }
    return open;
}

// lo schermo nel riflesso: più la superficie è ruvida e lontana, più l'immagine si allarga e si sfuma
vec4 mirrored(vec3 p, vec3 d, float rough) {
    if (d.z > -1e-3) return vec4(0.0);
    float t = (uRect.y - p.z) / d.z;
    if (t < 0.0) return vec4(0.0);
    vec2 q = vec2(p.x + d.x * t, p.y + d.y * t - uRect.x);
    float blur = 0.004 + rough * rough * t * 1.1;
    vec2 e = abs(q) - uRect.zw;
    vec2 k = smoothstep(vec2(blur), vec2(-blur), e);
    float m = k.x * k.y * min(1.0, uRect.z / blur) * min(1.0, uRect.w / blur);
    if (m < 0.002) return vec4(0.0);
    vec2 uv = clamp(q / uRect.zw, -1.0, 1.0) * 0.5 + 0.5;
    float lod = log2(max(blur * uImageW / uRect.z, 1.0));
    vec3 c = textureLod(uImage, uv, lod).rgb;
    return vec4(pow(c, vec3(2.2)) * uBright, m * covered(p, d, t));
}

// lingue di fuoco a tre profondità, più strette e trasparenti in punta
vec3 flame(vec2 uv) {
    vec3 c = vec3(0.0);
    float side = smoothstep(0.0, 0.10, uv.x) * smoothstep(1.8, 1.70, uv.x);
    for (int i = 0; i < 3; i++) {
        float k = float(i), x = uv.x * (7.5 + k * 2.3) + k * 13.7, y = uv.y;
        float sway = (fbm(vec2(x * 0.7, y * 1.5 - uTime * (0.9 + 0.2 * k))) - 0.47) * 1.9 * y;
        float cell = x + sway, id = floor(cell), f = fract(cell) - 0.5;
        float tall = (0.30 + 0.50 * noise(vec2(id * 3.1 + k, uTime * (1.1 + 0.3 * k)))) * (0.75 + 0.4 * noise(vec2(id * 7.7, uTime * 3.1)));
        float h = y / tall;
        float body = smoothstep(0.52 * sqrt(max(1.0 - h, 0.0)), 0.0, abs(f)) * smoothstep(1.0, 0.45, h);
        float tear = 0.55 + 0.9 * fbm(vec2(x * 2.4, y * 6.0 - uTime * 3.2));
        body = clamp(body * tear, 0.0, 1.0);
        vec3 hot = mix(vec3(1.0, 0.55, 0.16), vec3(1.0, 0.17, 0.02), smoothstep(0.1, 0.95, h));
        c += hot * body * (0.75 + 0.9 * body * (1.0 - h)) * 0.62;
        c += vec3(0.05, 0.13, 0.75) * smoothstep(0.10, 0.0, y) * smoothstep(0.5, 0.1, abs(f)) * 0.22;
    }
    return c * side + vec3(0.10, 0.028, 0.006) * exp(-uv.y * 2.5);
}

// curva da pellicola: le luci forti si addolciscono invece di diventare macchie bianche
vec3 film(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }


vec3 zone(int i) { vec3 c = texelFetch(uZones, ivec2(i, 0), 0).rgb; return c * c; }

void main() {
    vec4 a = uMat[vMat * 2], b = uMat[vMat * 2 + 1];
    int kind = int(a.w + 0.5);
    vec3 V = normalize(uEye - vPos);
    vec3 N = normalize(vNormal), face = N;
    vec3 col;
    if (kind == 1 && distance(vPos.xz, vec2(2.35, -3.25)) < 0.34 && vPos.y < 0.7) {
        // la lampada di carta: più chiara dove la lampadina è vicina, stecche sottili, fibre
        float c = max(dot(N, V), 0.0), rib = abs(fract(vPos.y * 26.0) - 0.5) * 2.0;
        float w = fwidth(vPos.y * 26.0) * 2.0;
        vec3 paper = mix(vec3(0.62, 0.27, 0.09), vec3(1.25, 0.86, 0.52), smoothstep(0.05, 0.95, c * (1.0 - 0.25 * N.y)));
        col = paper * (1.0 - 0.32 * smoothstep(0.90 - w, 0.97, rib)) * (0.92 + 0.16 * fbm(vec2(atan(N.x, N.z) * 22.0, vPos.y * 60.0))) * mix(0.18, 1.0, uLamp);
    } else if (kind == 1) col = a.rgb * mix(0.25, 1.0, uLamp) * (0.55 + 0.45 * max(dot(N, V), 0.0));
    else if (kind == 3) col = flame(vDetail);
    else {
        vec3 base = a.rgb;
        float rough = b.x, f0 = b.y, bumpK = 0.0;
        vec3 light, coat = N;
        if (kind == 4) base = pow(texture(uOggetti, vec2(vDetail.x, vDetail.y)).rgb, vec3(2.2));
        if (b.z > -0.5) {
            vec3 d = texture(uTrame, vec3(vDetail * b.w, b.z)).rgb;
            // le venature scure sono anche più calde
            base *= pow(vec3(d.r * 2.0), vec3(0.85, 1.0, 1.18));
            rough = clamp(rough * (b.x < 0.3 ? 1.15 - 0.3 * d.g : 1.45 - 0.9 * d.g), 0.05, 1.0);
            // rilievo: dalla variazione dell'altezza sullo schermo, solo da vicino
            float h = d.b * (b.z < 0.5 ? 0.0010 : b.z < 2.5 ? 0.0016 : 0.0008);
            vec3 px = dFdx(vPos), py = dFdy(vPos);
            vec3 r1 = cross(py, N), r2 = cross(N, px);
            float det = dot(px, r1);
            vec3 g = (r1 * dFdx(h) + r2 * dFdy(h)) * sign(det);
            vec3 M = normalize(max(abs(det), 1e-9) * N - g);
            // sotto a una vernice lucida il legno ha rilievo, la vernice no: il riflesso resta pulito
            coat = b.x < 0.3 ? N : M;
            N = M;
        }
        // sugli spigoli arrotondati il riflesso cambia dentro a un solo punto: lo si allarga, altrimenti sfarfalla
        vec3 n1 = dFdx(vNormal), n2 = dFdy(vNormal);
        rough = sqrt(rough * rough + min(0.8 * (dot(n1, n1) + dot(n2, n2)), 0.25));
        float curve = sqrt((dot(n1, n1) + dot(n2, n2)) / max(dot(dFdx(vPos), dFdx(vPos)) + dot(dFdy(vPos), dFdy(vPos)), 1e-12));
        float shade = 1.0;
        if (uObject < 0.5) {
            vec3 l = dec(texture(uLuce, vLight).rgb) * uLamp;
            vec3 s = dec(texture(uSchermo, vLight).rgb) / 8.0;
            vec3 near = vPos - uNear.xyz;
            if (dot(near, near) < uNear.w) for (int i = 0; i < 6; i++) {
                vec3 d = uThing[i].xyz - vPos;
                float q = dot(d, d), r = uThing[i].w;
                if (q < r * r * 30.0) shade *= 1.0 - clamp(max(dot(face, d) / sqrt(q), 0.0) * r * r / q, 0.0, 0.85);
            }
            light = (l + (zone(0) * s.r + zone(1) * s.g + zone(2) * s.b) * uBright) * shade;
        } else {
            // oggetti: luce presa da tutto attorno, più lo schermo come pannello luminoso
            vec3 w = normalize(leave(vPos, normalize(N + vec3(0.0, 1e-3, 1e-3))));
            light = around(w, 6.5) * 1.15 * uLamp;
            for (int i = 0; i < 3; i++) {
                vec3 c = vec3((float(i) - 1.0) * uRect.z * 0.667, uRect.x, uRect.y) - vPos;
                float q = dot(c, c); vec3 cn = c / sqrt(q);
                light += zone(i) * uBright * max(dot(N, cn) * 0.8 + 0.2, 0.0) * max(-cn.z, 0.0) * (uRect.z * uRect.w * 1.333) / (q * PI);
            }
        }
        float nv = max(dot(N, V), 1e-3);
        vec3 tint = f0 > 0.3 ? a.rgb / max(max(a.r, a.g), a.b) : vec3(1.0);
        nv = max(dot(coat, V), 1e-3);
        vec3 F = f0 * tint + (max(vec3(1.0 - rough), vec3(f0)) - f0) * fifth(1.0 - nv);
        vec3 R = reflect(-V, coat);
        vec3 far = leave(vPos, R);
        vec3 spec = around(normalize(far), rough * 7.0) * uLamp;
        // su uno spigolo stretto un faretto riflesso diventa un filo chiaro che sembra un graffio
        if (uObject < 0.5 && f0 < 0.3) spec = mix(min(spec, vec3(0.35)), spec, 1.0 / (1.0 + curve * curve * 0.01));
        // un riflesso non può venire da dove non arriva luce
        float lum = dot(light, vec3(0.3, 0.59, 0.11));
        float occ = uObject > 0.5 ? 1.0 : clamp(lum * 3.0 + (f0 > 0.3 ? 0.45 : 0.10), 0.0, 1.0) * shade;
        vec4 m = mirrored(vPos, R, b.x < 0.3 ? rough * 0.62 : rough); // sulla lacca si riconosce l'immagine
        spec = mix(spec * occ, m.rgb, m.a);
        if (kind == 2) {
            // vetro: fuori, e appena il riflesso della stanza
            float az = degrees(atan(-V.z * -1.0, V.x)), el = degrees(asin(clamp(-V.y, -1.0, 1.0)));
            vec2 uv = vec2((az + 30.0) / 95.0, (30.0 - el) / 50.0);
            col = dec(texture(uFuori, uv).rgb) * 0.85;
            float f = 0.04 + 0.96 * fifth(1.0 - nv);
            col = mix(col, spec, clamp(f, 0.0, 0.9));
        } else if (kind == 5) {
            vec3 p = abs(vLocal) / 0.028;
            float grid = smoothstep(0.86, 0.98, max(max(min(p.x, p.y), min(p.y, p.z)), min(p.x, p.z)));
            // vetro scuro con una nebulosa che si muove piano
            vec3 q = vLocal * 62.0;
            float drift = uTime * 0.12;
            float cloud = fbm(q.xy + q.z * vec2(0.8, -0.6) + drift) * 1.5 - 0.35;
            float veins = pow(1.0 - abs(2.0 * fbm(q.yz + q.x * vec2(-0.7, 0.9) - drift * 1.7) - 0.95), 6.0);
            vec3 hue = mix(vec3(0.02, 0.10, 0.34), vec3(0.42, 0.10, 0.55), smoothstep(0.1, 0.7, cloud));
            col = hue * (0.05 + 0.55 * max(cloud, 0.0)) + vec3(0.10, 0.55, 0.80) * veins * 0.35 + vec3(0.25, 0.75, 1.0) * grid * 0.7 + spec * F;
        } else col = base * light * (1.0 - f0) + spec * F;
        col += uGlow * (vec3(0.25, 0.65, 1.0) * pow(1.0 - nv, 2.0) * 0.9 + base * 0.10);
    }
    col = film(col * 1.15);
    if (uWide > 0.0) col = uGamut * clamp(col, 0.0, 1.0);
    col = pow(col, vec3(1.0 / 2.2));
    if (uTone != vec2(0.0)) {
        vec3 w = vec3(1.0 + uTone.y, 1.0, 1.0 - uTone.y);
        col = clamp(mix(vec3(dot(col, vec3(0.2126, 0.7152, 0.0722))), col, 1.0 + uTone.x), 0.0, 1.0) * w / max(w.r, w.b);
    }
    // un filo di grana: senza, nelle sfumature si vedono le bande
    fragColor = vec4(col + (hash(gl_FragCoord.xy) - 0.5) / 255.0, 1.0);
}
