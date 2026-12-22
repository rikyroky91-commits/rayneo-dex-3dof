"""Suoni degli oggetti, calcolati da zero: app/src/main/assets/stanza/*.wav. Uso: python suoni.py <cartella>"""
import math, random, struct, sys, wave
R = 44100
def save(name, seconds, f):
    random.seed(4)
    v = [f(i / R) for i in range(int(R * seconds))]
    k = 0.85 / max(map(abs, v))
    with wave.open(f'{sys.argv[1]}/{name}.wav', 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(R)
        w.writeframes(b''.join(struct.pack('<h', int(x * k * 32767)) for x in v))
def ring(t, parts): return sum(a * math.exp(-t * d) * math.sin(2 * math.pi * f * t) for f, a, d in parts)
low = [0.0]
def noise(t, soft):  # rumore smorzato, più cupo se soft si avvicina a 1
    low[0] = soft * low[0] + (1 - soft) * random.uniform(-1, 1); return low[0]
save('suono0', .28, lambda t: ring(t, [(1870, .5, 38), (3120, .35, 48), (4710, .22, 60), (640, .5, 55)]) + 1.4 * noise(t, .3) * math.exp(-t * 180))
save('suono1', .35, lambda t: ring(t, [(1240, .7, 30), (2890, .4, 42), (5230, .16, 60), (410, .4, 70)]) + noise(t, .2) * math.exp(-t * 320))
save('suono2', .16, lambda t: 6 * noise(t, .93) * math.exp(-t * 45) + .5 * math.sin(2 * math.pi * 120 * t) * math.exp(-t * 50))
save('suono3', .30, lambda t: math.sin(2 * math.pi * (92 * t + 1.6 * (1 - math.exp(-t * 40)))) * math.exp(-t * 17) + .25 * ring(t, [(480, 1, 45), (760, .6, 60)]) + 3 * noise(t, .85) * math.exp(-t * 130))
save('suono4', .45, lambda t: ring(t, [(2210, .5, 14), (3360, .35, 18), (6020, .15, 26)]) + .5 * noise(t, .1) * math.exp(-t * 400))
note = lambda t, f, a: 0 if t < a else math.exp(-(t - a) * 6) * (math.sin(2 * math.pi * f * (t - a)) + .3 * math.sin(4 * math.pi * f * (t - a)))
save('suono5', 1.1, lambda t: note(t, 659.3, 0) + note(t, 880, .09) + note(t, 1318.5, .18))
