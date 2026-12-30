// WebXR nel browser dell'app: Android WebView non ce l'ha. La testa, le mani e il joypad arrivano da RealDexXr (vr/WebXr.kt), la pagina disegna le due
// immagini affiancate nel suo canvas a tutto schermo e gli occhiali le dividono. Scritto dalla specifica W3C, senza codice di altri.
(function () {
  'use strict';
  const N = window.RealDexXr;
  if (!N || window.__realDexXr) return;
  const raf = window.requestAnimationFrame.bind(window);

  // ------------------------------------------------------------------ matrici 4x4 a colonne

  function mul(a, b) {
    const o = new Float32Array(16);
    for (let c = 0; c < 4; c++) for (let r = 0; r < 4; r++) {
      let s = 0;
      for (let k = 0; k < 4; k++) s += a[k * 4 + r] * b[c * 4 + k];
      o[c * 4 + r] = s;
    }
    return o;
  }
  /** Inversa di rotazione + spostamento. */
  function inv(m) {
    const o = new Float32Array(16);
    for (let c = 0; c < 3; c++) for (let r = 0; r < 3; r++) o[c * 4 + r] = m[r * 4 + c];
    for (let r = 0; r < 3; r++) o[12 + r] = -(o[r] * m[12] + o[4 + r] * m[13] + o[8 + r] * m[14]);
    o[15] = 1;
    return o;
  }
  function compose(x, y, z, w, px, py, pz) {
    return new Float32Array([
      1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y), 0,
      2 * (x * y - w * z), 1 - 2 * (x * x + z * z), 2 * (y * z + w * x), 0,
      2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y), 0,
      px, py, pz, 1]);
  }
  const shift = (x, y, z) => compose(0, 0, 0, 1, x, y, z);
  function quat(m) {
    const t = m[0] + m[5] + m[10];
    let x, y, z, w, s;
    if (t > 0) { s = Math.sqrt(t + 1) * 2; w = s / 4; x = (m[6] - m[9]) / s; y = (m[8] - m[2]) / s; z = (m[1] - m[4]) / s; }
    else if (m[0] > m[5] && m[0] > m[10]) { s = Math.sqrt(1 + m[0] - m[5] - m[10]) * 2; w = (m[6] - m[9]) / s; x = s / 4; y = (m[1] + m[4]) / s; z = (m[8] + m[2]) / s; }
    else if (m[5] > m[10]) { s = Math.sqrt(1 + m[5] - m[0] - m[10]) * 2; w = (m[8] - m[2]) / s; x = (m[1] + m[4]) / s; y = s / 4; z = (m[6] + m[9]) / s; }
    else { s = Math.sqrt(1 + m[10] - m[0] - m[5]) * 2; w = (m[1] - m[4]) / s; x = (m[8] + m[2]) / s; y = (m[6] + m[9]) / s; z = s / 4; }
    return [x, y, z, w];
  }
  /** Rotazione che porta -z verso (x, y, z). */
  function towards(x, y, z, px, py, pz) {
    const l = Math.hypot(x, y, z) || 1;
    const a = Math.atan2(-x, -z) / 2, b = Math.asin(Math.max(-1, Math.min(1, y / l))) / 2;
    const sa = Math.sin(a), ca = Math.cos(a), sb = Math.sin(b), cb = Math.cos(b);
    return compose(ca * sb, sa * cb, -sa * sb, ca * cb, px, py, pz);
  }
  /**
   * L'impugnatura rispetto al raggio. Un controller vero punta più in basso di come lo si tiene, e A-Frame lo dà per scontato: disegna il raggio da qui
   * con questi due numeri (destra; a sinistra specchiati). Con l'impugnatura girata di altrettanto, il suo raggio cade sul mirino.
   */
  function gripFor(side) {
    const g = inv(towards(-0.12395 * side, -0.5944, -0.79456, 0, 0, 0)), o = [-0.0065 * side, -0.0186, -0.05];
    for (let r = 0; r < 3; r++) g[12 + r] = -(g[r] * o[0] + g[4 + r] * o[1] + g[8 + r] * o[2]);
    return g;
  }
  // ------------------------------------------------------------------ giochi dentro un riquadro della pagina

  /**
   * Sopra a tutto, a tutta finestra: un «popover» esce da ogni contenitore, anche se girato, tagliato o trasparente, e non serve un tocco. [on] falso = com'era.
   */
  const FULL = 'position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;border:0!important;background:#000!important;z-index:2147483647!important;overflow:hidden!important;opacity:1!important;transform:none!important;clip-path:none!important;visibility:visible!important;display:block!important;pointer-events:auto!important';
  function cover(e, on) {
    if (on) {
      if (!e._was) e._was = [e.getAttribute('style'), e.getAttribute('popover')];
      e.style.cssText = FULL;
      try { e.setAttribute('popover', 'manual'); if (!e.matches(':popover-open')) e.showPopover(); } catch (x) {}
    } else if (e._was) {
      try { e.hidePopover(); } catch (x) {}
      ['style', 'popover'].forEach((n, i) => e._was[i] === null ? e.removeAttribute(n) : e.setAttribute(n, e._was[i]));
      e._was = null;
    }
  }
  /** Chi sta in un riquadro chiede alla pagina di fuori di allargarlo, e così via fino alla finestra. */
  const grow = on => { if (window.parent !== window) window.parent.postMessage({ realDexXr: on ? 'grow' : 'shrink' }, '*'); };
  function hear(e) {
    const what = e.data && e.data.realDexXr;
    if (what !== 'grow' && what !== 'shrink') return;
    e.stopImmediatePropagation();
    for (const f of document.querySelectorAll('iframe')) if (f.contentWindow === e.source) { cover(f, what === 'grow'); grow(what === 'grow'); return; }
  }
  const fail = (name, text) => new DOMException(text, name);

  // ------------------------------------------------------------------ classi della specifica

  class XRRigidTransform {
    constructor(position, orientation) {
      const p = position || {}, q = orientation || {};
      const f = (v, d) => v === undefined ? d : +v;
      if (p.w !== undefined && p.w !== 1) throw new TypeError('position.w');
      const x = f(q.x, 0), y = f(q.y, 0), z = f(q.z, 0), w = f(q.w, 1), l = Math.hypot(x, y, z, w);
      if (!(l > 0) || !isFinite(l)) throw fail('InvalidStateError', 'orientation');
      this._set(compose(x / l, y / l, z / l, w / l, f(p.x, 0), f(p.y, 0), f(p.z, 0)));
    }
    _set(m) { this.matrix = m; this._p = this._q = this._i = null; return this; }
    static _of(m) { return Object.create(XRRigidTransform.prototype)._set(m); }
    get position() { return this._p || (this._p = new DOMPointReadOnly(this.matrix[12], this.matrix[13], this.matrix[14], 1)); }
    get orientation() { if (!this._q) { const q = quat(this.matrix); this._q = new DOMPointReadOnly(q[0], q[1], q[2], q[3]); } return this._q; }
    get inverse() { if (!this._i) { this._i = XRRigidTransform._of(inv(this.matrix)); this._i._i = this; } return this._i; }
  }

  class XRSpace extends EventTarget { constructor(at) { super(); this._at = at; } }
  class XRReferenceSpace extends XRSpace {
    constructor(at) { super(at); this.onreset = null; }
    getOffsetReferenceSpace(offset) { const at = this._at, m = offset.matrix; return new XRReferenceSpace(() => mul(at(), m)); }
  }

  class XRView {
    constructor(eye, projection, transform, index) { this.eye = eye; this.projectionMatrix = projection; this.transform = transform; this._index = index; this.recommendedViewportScale = null; }
    requestViewportScale() {}
  }
  class XRViewport { constructor(x, y, w, h) { this.x = x; this.y = y; this.width = w; this.height = h; } }
  class XRPose { constructor(m) { this.transform = XRRigidTransform._of(m); this.emulatedPosition = true; } get linearVelocity() { return null; } get angularVelocity() { return null; } }
  class XRViewerPose extends XRPose { constructor(m, views) { super(m); this.views = views; } }

  class XRFrame {
    constructor(session, time) { this.session = session; this.predictedDisplayTime = time; }
    getViewerPose(space) {
      const s = this.session, back = inv(space._at()), views = [];
      for (let i = 0; i < s._eyes; i++) {
        const m = s._eyes === 1 ? s._head : mul(s._head, shift((i ? 0.5 : -0.5) * s._ipd, 0, 0));
        views.push(new XRView(s._eyes === 1 ? 'none' : i ? 'right' : 'left', s._projection(), XRRigidTransform._of(mul(back, m)), i));
      }
      return new XRViewerPose(mul(back, s._head), views);
    }
    getPose(space, base) { const m = space._at(); return m ? new XRPose(mul(inv(base._at()), m)) : undefined; }
    fillPoses(spaces, base, out) {
      let i = 0;
      for (const s of spaces) { const p = this.getPose(s, base); if (!p) return false; out.set(p.transform.matrix, 16 * i++); }
      return true;
    }
  }

  // sul prototipo, come nei browser veri: la libreria dei livelli di Meta, usata da molti giochi, li cerca e li sostituisce lì
  class XRRenderState {
    constructor(o) { this._v = Object.assign({ depthNear: 0.1, depthFar: 1000, inlineVerticalFieldOfView: null, baseLayer: null }, o); }
    get depthNear() { return this._v.depthNear; }
    get depthFar() { return this._v.depthFar; }
    get inlineVerticalFieldOfView() { return this._v.inlineVerticalFieldOfView; }
    get baseLayer() { return this._v.baseLayer; }
  }

  class XRWebGLLayer extends EventTarget {
    constructor(session, gl, o) {
      super();
      if (session._ended) throw fail('InvalidStateError', 'session ended');
      o = o || {};
      const k = Math.max(0.3, Math.min(1.5, o.framebufferScaleFactor || 1));
      this._gl = gl;
      this._session = session;
      this.framebufferWidth = Math.round(session._width * k / 2) * 2;
      this.framebufferHeight = Math.round(session._height * k);
      // null = il canvas della pagina: è lui che si vede
      this.framebuffer = null;
      this.antialias = !!(gl.getContextAttributes() || {}).antialias;
      this.ignoreDepthValues = true;
      this.fixedFoveation = null;
    }
    getViewport(view) { const w = this.framebufferWidth / this._session._eyes; return new XRViewport(view._index * w, 0, w, this.framebufferHeight); }
    static getNativeFramebufferScaleFactor() { return 1; }
  }

  class XRInputSource {
    constructor(hand) {
      this.handedness = hand;
      this.targetRayMode = 'tracked-pointer';
      // stessi tasti dei controller più diffusi: A-Frame non riconosce quelli solo «generic» se arrivano a sessione aperta
      this.profiles = ['oculus-touch-v3', 'oculus-touch', 'generic-trigger-squeeze-thumbstick', 'generic-trigger-squeeze'];
      this.targetRaySpace = new XRSpace(() => this._m);
      const grip = gripFor(hand === 'left' ? -1 : 1);
      // una mano ha un'impugnatura sua, che segue il polso; senza va col raggio
      this.gripSpace = new XRSpace(() => this._m && mul(this._g || this._m, grip));
      this.skipRendering = false;
      this.gamepad = { id: '', index: -1, connected: true, mapping: 'xr-standard', timestamp: 0, axes: [0, 0, 0, 0], hapticActuators: [], vibrationActuator: null,
        buttons: Array.from({ length: 6 }, () => ({ pressed: false, touched: false, value: 0 })) };
      this._m = shift(0, 0, 0);
      this._down = [false, false];
    }
  }

  class XRSessionEvent extends Event { constructor(t, o) { super(t, o); this.session = o.session; } }
  class XRInputSourceEvent extends Event { constructor(t, o) { super(t, o); this.frame = o.frame; this.inputSource = o.inputSource; } }
  class XRInputSourcesChangeEvent extends Event { constructor(t, o) { super(t, o); this.session = o.session; this.added = o.added; this.removed = o.removed; } }
  class XRReferenceSpaceEvent extends Event { constructor(t, o) { super(t, o); this.referenceSpace = o.referenceSpace; this.transform = o.transform || null; } }

  /** Vale anche session.onselect = ... */
  function tell(who, e) {
    const f = who['on' + e.type];
    if (typeof f === 'function') try { f.call(who, e); } catch (x) { setTimeout(() => { throw x; }); }
    who.dispatchEvent(e);
  }

  const FLOOR = 1.6; // in piedi: i siti mettono il pavimento lì sotto
  const KNOWN = ['viewer', 'local', 'local-floor'];

  class XRSession extends EventTarget {
    constructor(mode, setup, features) {
      super();
      this._handAt = -1e9;
      // setup: occhi, larghezza, altezza, tangenti di mezzo campo visivo, distanza fra gli occhi
      [this._eyes, this._width, this._height, this._tx, this._ty, this._ipd] = setup;
      this._mode = mode;
      this._st = new XRRenderState();
      this._pending = null;
      this.enabledFeatures = features;
      this.environmentBlendMode = mode === 'immersive-ar' ? 'additive' : 'opaque';
      this.interactionMode = 'world-space';
      this.visibilityState = 'visible';
      this.frameRate = undefined;
      this.supportedFrameRates = undefined;
      this.isSystemKeyboardSupported = false;
      this.inputSources = [];
      this._sources = [new XRInputSource('right'), new XRInputSource('left')];
      this._head = shift(0, 0, 0);
      this._calls = new Map();
      this._running = null;
      this._next = 0;
      this._id = 0;
      this._ended = false;
      raf(t => this._tick(t));
    }

    get renderState() { return this._st; }
    updateRenderState(o) {
      if (this._ended) throw fail('InvalidStateError', 'session ended');
      if (o && o.layers && !o.baseLayer) throw fail('NotSupportedError', 'layers');
      this._pending = Object.assign(this._pending || {}, o);
    }
    async requestReferenceSpace(type) {
      if (this._ended) throw fail('InvalidStateError', 'session ended');
      if (!KNOWN.includes(type)) throw fail('NotSupportedError', type);
      const here = shift(0, 0, 0), floor = shift(0, -FLOOR, 0);
      return new XRReferenceSpace(type === 'viewer' ? () => this._head : type === 'local' ? () => here : () => floor);
    }
    requestAnimationFrame(f) { if (this._ended) return 0; this._calls.set(++this._next, f); return this._next; }
    cancelAnimationFrame(id) { this._calls.delete(id); if (this._running) this._running.delete(id); }
    async updateTargetFrameRate() {}
    async end() { if (this._ended) throw fail('InvalidStateError', 'session ended'); N.end(); this._finish(); }

    _finish() {
      if (this._ended) return;
      this._ended = true;
      this._calls.clear();
      this.visibilityState = 'hidden';
      this._release();
      if (xr._session === this) xr._session = null;
      tell(this, new XRSessionEvent('end', { session: this }));
    }

    _projection() {
      const s = this._st, n = s.depthNear, f = s.depthFar, m = new Float32Array(16);
      m[0] = 1 / this._tx;
      m[5] = 1 / this._ty;
      m[10] = isFinite(f) ? -(f + n) / (f - n) : -1;
      m[11] = -1;
      m[14] = isFinite(f) ? -2 * f * n / (f - n) : -2 * n;
      return m;
    }

    // il canvas della pagina prende tutto lo schermo, e alla fine torna com'era
    _show(layer) {
      const c = layer._gl.canvas;
      if (this._held && this._held.c === c) return;
      this._release();
      if (!(c instanceof HTMLCanvasElement)) return;
      const box = document.createElement('div');
      this._held = { c, box, parent: c.parentNode, next: c.nextSibling, css: c.style.cssText, w: c.width, h: c.height };
      box.appendChild(c);
      (document.body || document.documentElement).appendChild(box);
      cover(box, true);
      grow(true);
    }
    _release() {
      const h = this._held;
      if (!h) return;
      this._held = null;
      h.c.style.cssText = h.css;
      h.c.width = h.w;
      h.c.height = h.h;
      if (h.parent) h.parent.insertBefore(h.c, h.next && h.next.parentNode === h.parent ? h.next : null);
      h.box.remove();
      grow(false);
    }
    _fit(layer) {
      const h = this._held;
      if (!h) return;
      if (h.c.width !== layer.framebufferWidth) h.c.width = layer.framebufferWidth;
      if (h.c.height !== layer.framebufferHeight) h.c.height = layer.framebufferHeight;
      const css = 'position:absolute!important;left:0!important;top:0!important;width:100%!important;height:100%!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;border:0!important;transform:none!important;display:block!important;visibility:visible!important;opacity:1!important';
      if (h.mine !== h.c.style.cssText) { h.c.style.cssText = css; h.mine = h.c.style.cssText; }
    }

    /**
     * Un quadratino in un angolo, fuori da ciò che si vede, col numero del fotogramma in sei bit: chi lo mostra sa con quale posizione della testa è stato
     * disegnato, e lo raddrizza su quella di adesso.
     */
    _stamp(gl, id) {
      const fb = gl.getParameter(gl.FRAMEBUFFER_BINDING), on = gl.isEnabled(gl.SCISSOR_TEST), box = gl.getParameter(gl.SCISSOR_BOX);
      const color = gl.getParameter(gl.COLOR_CLEAR_VALUE), mask = gl.getParameter(gl.COLOR_WRITEMASK);
      gl.bindFramebuffer(gl.FRAMEBUFFER, null);
      gl.enable(gl.SCISSOR_TEST);
      gl.scissor(0, 0, 16, 16);
      gl.colorMask(true, true, true, true);
      gl.clearColor((id & 3) / 3, (id >> 2 & 3) / 3, (id >> 4 & 3) / 3, 1);
      gl.clear(gl.COLOR_BUFFER_BIT);
      gl.clearColor(color[0], color[1], color[2], color[3]);
      gl.colorMask(mask[0], mask[1], mask[2], mask[3]);
      gl.scissor(box[0], box[1], box[2], box[3]);
      if (!on) gl.disable(gl.SCISSOR_TEST);
      gl.bindFramebuffer(gl.FRAMEBUFFER, fb);
    }

    _input(v, frame) {
      // 8 mirino (3), 11 grilletto e presa destri, 13 sinistri, 15 A B X Y, 19 levette (4), 23 joypad, poi per ogni mano, destra e sinistra:
      // si vede, posizione (3), verso del raggio (4) e dell'impugnatura (4)
      const h = this._head, pad = v[23] > 0, now = performance.now();
      if (v[24] || v[36]) { this._hands = true; this._handAt = now; }
      if (pad) this._hands = false;
      const both = pad || this._hands, idle = !(now - this._handAt < 2500);
      const eye = [h[12], h[13], h[14]], flat = Math.hypot(h[8], h[10]) || 1, bx = h[8] / flat, bz = h[10] / flat; // «indietro» in orizzontale
      this._sources.forEach((s, i) => {
        const k = 24 + i * 12;
        s._g = null;
        if (v[k]) {
          s._m = compose(v[k + 4], v[k + 5], v[k + 6], v[k + 7], v[k + 1], v[k + 2], v[k + 3]);
          s._g = compose(v[k + 8], v[k + 9], v[k + 10], v[k + 11], v[k + 1], v[k + 2], v[k + 3]);
        } else if (pad || (!i && (idle || v[11]))) {
          // senza mani: accanto a chi guarda, verso il mirino
          const side = i ? -0.17 : 0.17;
          const px = eye[0] + bz * side - bx * 0.28, py = eye[1] - 0.24, pz = eye[2] - bx * side - bz * 0.28;
          s._m = towards(eye[0] + v[8] * 4 - px, eye[1] + v[9] * 4 - py, eye[2] + v[10] * 4 - pz, px, py, pz);
        } else s._m = null; // mano uscita dalla vista: come un controller che il visore ha perso
        const b = s.gamepad.buttons, d = i * 2;
        const set = (n, x) => { b[n].value = x; b[n].pressed = b[n].touched = x > 0.5; };
        set(0, v[11 + d]); set(1, v[12 + d]); set(4, v[15 + d]); set(5, v[16 + d]);
        const a = i ? 19 : 21;
        s.gamepad.axes = [0, 0, v[a], v[a + 1]];
        s.gamepad.timestamp = performance.now();
      });
      const want = both ? this._sources : [this._sources[0]];
      const added = want.filter(s => !this.inputSources.includes(s)), removed = this.inputSources.filter(s => !want.includes(s));
      if (added.length || removed.length) {
        this.inputSources = want.slice();
        tell(this, new XRInputSourcesChangeEvent('inputsourceschange', { session: this, added, removed }));
      }
      for (const s of want) ['select', 'squeeze'].forEach((name, k) => {
        const down = s.gamepad.buttons[k].pressed;
        if (down === s._down[k]) return;
        s._down[k] = down;
        const e = t => tell(this, new XRInputSourceEvent(t, { frame, inputSource: s }));
        if (down) e(name + 'start'); else { e(name); e(name + 'end'); }
      });
    }

    _tick(time) {
      if (this._ended) return;
      const id = this._id = (this._id + 1) & 0x3fffffff;
      const said = N.frame(id);
      if (!said) return this._finish();
      raf(t => this._tick(t));
      const v = said.split(',').map(Number);
      this._head = compose(v[1], v[2], v[3], v[4], v[5], v[6], v[7]);
      if (this._pending) {
        const p = this._pending;
        this._pending = null;
        this._st = new XRRenderState(Object.assign({}, this._st._v, p));
        if (p.baseLayer !== undefined && !p.baseLayer) this._release();
      }
      const layer = this._st.baseLayer;
      if (layer) { this._show(layer); this._fit(layer); }
      const frame = new XRFrame(this, time);
      this._input(v, frame);
      const calls = this._running = this._calls;
      this._calls = new Map();
      for (const [k, f] of calls) if (calls.has(k)) try { f(time, frame); } catch (x) { setTimeout(() => { throw x; }); }
      this._running = null;
      if (layer && calls.size && !this._ended) try { this._stamp(layer._gl, id & 63); } catch (x) {}
    }
  }
  for (const n of ['end', 'select', 'selectstart', 'selectend', 'squeeze', 'squeezestart', 'squeezeend', 'inputsourceschange', 'visibilitychange', 'frameratechange'])
    XRSession.prototype['on' + n] = null;

  class XRSystem extends EventTarget {
    constructor() { super(); this.ondevicechange = null; this._session = null; }
    async isSessionSupported(mode) { return mode === 'immersive-vr' || mode === 'immersive-ar'; }
    async requestSession(mode, o) {
      if (mode !== 'immersive-vr' && mode !== 'immersive-ar') throw fail('NotSupportedError', mode);
      if (this._session) throw fail('InvalidStateError', 'already in a session');
      o = o || {};
      const missing = (o.requiredFeatures || []).filter(f => !KNOWN.includes(f));
      if (missing.length) throw fail('NotSupportedError', missing.join());
      // i portali di giochi premono loro il pulsante dentro al riquadro: va bene, ma non subito dopo che si è usciti
      const said = N.begin(!!(navigator.userActivation && navigator.userActivation.isActive));
      if (!said) throw fail('NotSupportedError', 'glasses desktop not running');
      const features = ['viewer', 'local'].concat([].concat(o.requiredFeatures || [], o.optionalFeatures || []).filter(f => f === 'local-floor'));
      return this._session = new XRSession(mode, said.split(',').map(Number), [...new Set(features)]);
    }
  }

  const xr = new XRSystem();
  // la pagina di prima era in VR e ha portato qui: come nei visori si resta dentro, e il sito nuovo entra da solo quando sente «sessiongranted»
  if (window.parent === window && N.granted && N.granted()) {
    const till = performance.now() + 30000, hear = xr.addEventListener, told = new Set();
    xr.addEventListener = function (name, f) {
      hear.apply(xr, arguments);
      if (name !== 'sessiongranted' || !f || told.has(f)) return;
      told.add(f);
      queueMicrotask(() => {
        if (performance.now() > till || xr._session) return;
        const e = new Event('sessiongranted');
        e.session = { mode: 'immersive-vr' };
        if (typeof f === 'function') f.call(xr, e); else f.handleEvent(e);
      });
    };
  }
  const put = (o, n, v) => { try { Object.defineProperty(o, n, { value: v, configurable: true, writable: true, enumerable: o === navigator }); } catch (x) {} };
  put(navigator, 'xr', xr);
  const all = { XRSystem, XRSession, XRRenderState, XRFrame, XRView, XRViewport, XRRigidTransform, XRPose, XRViewerPose, XRSpace, XRReferenceSpace, XRInputSource, XRWebGLLayer,
    XRSessionEvent, XRInputSourceEvent, XRInputSourcesChangeEvent, XRReferenceSpaceEvent,
    // quelle vere, se ci fossero, rifiuterebbero la nostra sessione
    XRWebGLBinding: undefined, XRMediaBinding: undefined };
  for (const n in all) put(window, n, all[n]);
  for (const c of ['WebGLRenderingContext', 'WebGL2RenderingContext']) if (window[c]) put(window[c].prototype, 'makeXRCompatible', function () { return Promise.resolve(); });
  put(window, '__realDexXr', { end() { if (xr._session) { N.end(); xr._session._finish(); } } });
  const gone = () => { if (xr._session) { N.end(); xr._session._finish(); } };
  const listen = () => { window.addEventListener('pagehide', gone); window.addEventListener('message', hear, true); };
  listen();
  // chi riscrive la pagina con document.open toglie anche chi ascolta
  const open = Document.prototype.open;
  Document.prototype.open = function () { const r = open.apply(this, arguments); if (this === document) listen(); return r; };
})();
