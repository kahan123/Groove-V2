// Copied from desktop/src/water by scripts/copy-water.mjs. Change it there.
import { DROP, HEAD, ICE, INK, MIX, POOL, SHAKE, SHEEN, TUBE } from './shaders';

/*
 * One canvas for every liquid on the screen. An element asks for a liquid; each frame its rectangle is
 * looked up and that liquid is drawn there, behind the words. Anything off screen or still costs nothing.
 */
export type Kind = 'drop' | 'tube' | 'ink' | 'mix' | 'shake' | 'ice' | 'pool';
export interface Pool {
  kind: Kind;
  a: [number, number, number, number];
  b: [number, number, number, number];
  tint?: [number, number, number];
  /** Draw above the words instead of behind them. */
  over?: boolean;
  /** Extra room around the element, for glow and overshoot. */
  bleed?: number;
}
export interface Sound {
  level: number;
  hit: number;
}

const VERT = '#version 300 es\nin vec2 p;out vec2 uv;void main(){uv=p*.5+.5;gl_Position=vec4(p,0.,1.);}';
const FRAG: Record<Kind | 'sheen', string> = { drop: DROP, tube: TUBE, ink: INK, mix: MIX, shake: SHAKE, ice: ICE, pool: POOL, sheen: SHEEN };
/* Every liquid fades with the page it's on: `veil` is where the page starts and stops showing. */
const fade = (src: string) => src.replace(/void main\(\)\s*\{/, 'uniform vec4 veil;void body(){') + '\nvoid main(){body();float y=(1.-uv.y)*size.y;o*=smoothstep(veil.x,veil.y,y)*smoothstep(veil.w,veil.z,y);}';
/** How much of its real size each costly liquid is drawn at. They're soft, so it doesn't show. */
const COARSE: Partial<Record<Kind, number>> = { ink: 0.36, ice: 0.6, mix: 0.7, shake: 0.72, pool: 0.5 };
const COPY = 'uniform sampler2D pic;void main(){o=texture(pic,uv);}';
const NAMES = ['size', 'veil', 't', 'level', 'hit', 'day', 'tint', 'a', 'b', 'drop[0]'];

interface Program {
  p: WebGLProgram;
  u: Record<string, WebGLUniformLocation | null>;
}
class Canvas {
  readonly gl: WebGL2RenderingContext | null;
  private readonly made = new Map<string, Program>();
  dpr = 1;
  private side: { f: WebGLFramebuffer; t: WebGLTexture; w: number; h: number } | null = null;
  /** A place beside the canvas to draw something small first. Never shrinks, so it's made once or twice. */
  aside(w: number, h: number) {
    const gl = this.gl!;
    const s = (this.side ||= { f: gl.createFramebuffer()!, t: gl.createTexture()!, w: 0, h: 0 });
    gl.bindTexture(gl.TEXTURE_2D, s.t);
    gl.bindFramebuffer(gl.FRAMEBUFFER, s.f);
    if (s.w !== w || s.h !== h) {
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
      for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, v);
      gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, s.t, 0);
      s.w = w;
      s.h = h;
    }
    gl.viewport(0, 0, w, h);
    gl.clear(gl.COLOR_BUFFER_BIT);
  }
  constructor(readonly el: HTMLCanvasElement) {
    this.gl = el.getContext('webgl2', { alpha: true, premultipliedAlpha: true, antialias: false, depth: false });
    const gl = this.gl;
    if (!gl) return;
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
  }
  use(kind: Kind | 'sheen' | 'copy'): Program {
    const gl = this.gl!;
    let m = this.made.get(kind);
    if (!m) {
      const p = gl.createProgram()!;
      for (const [type, src] of [[gl.VERTEX_SHADER, VERT], [gl.FRAGMENT_SHADER, HEAD + (kind === 'copy' ? COPY : fade(FRAG[kind]))]] as const) {
        const s = gl.createShader(type)!;
        gl.shaderSource(s, src);
        gl.compileShader(s);
        if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) console.error(`Liquid ${kind}:`, gl.getShaderInfoLog(s));
        gl.attachShader(p, s);
      }
      gl.bindAttribLocation(p, 0, 'p');
      gl.linkProgram(p);
      m = { p, u: Object.fromEntries(NAMES.map((n) => [n, gl.getUniformLocation(p, n)])) };
      this.made.set(kind, m);
    }
    gl.useProgram(m.p);
    gl.enableVertexAttribArray(0);
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
    return m;
  }
  fit(max = 2) {
    const d = Math.min(max, window.devicePixelRatio || 1);
    const w = Math.round(this.el.clientWidth * d);
    const h = Math.round(this.el.clientHeight * d);
    if (this.el.width !== w || this.el.height !== h) {
      this.el.width = w;
      this.el.height = h;
    }
    this.dpr = d;
  }
}

interface Ring {
  x: number;
  y: number;
  age: number;
  force: number;
}

/** Things that float: each bobs and tips as a ripple passes under it. */
export class Sea {
  private readonly pools = new Map<Element, Pool>();
  private readonly inside = new WeakMap<Element, HTMLElement | null>();
  private readonly rings: Ring[] = [];
  private readonly under: Canvas;
  private readonly over: Canvas;
  private readonly tipped = new Set<HTMLElement>();
  tint: [number, number, number] = [0.5, 0.35, 0.9];
  day = 0;
  private t = 0;
  private overBusy = true;
  private underBusy = true;

  constructor(under: HTMLCanvasElement, over: HTMLCanvasElement) {
    this.under = new Canvas(under);
    this.over = new Canvas(over);
  }

  pool(el: Element, p: Pool): () => void {
    this.pools.set(el, p);
    this.inside.set(el, el.closest<HTMLElement>('.scroll'));
    return () => void this.pools.delete(el);
  }

  /** A touch, a beat, a letter falling in. */
  ripple(x: number, y: number, force = 1) {
    this.rings.push({ x, y, age: 0, force });
    if (this.rings.length > 12) this.rings.shift();
  }

  /** Height and slope of the surface at a point on the screen. */
  at(x: number, y: number): [number, number, number] {
    let h = 0;
    let gx = 0;
    let gy = 0;
    for (const r of this.rings) {
      const dx = x - r.x;
      const dy = y - r.y;
      const L = Math.hypot(dx, dy) + 0.001;
      const w = (L - r.age * 520) / 34;
      if (Math.abs(w) > 4) continue;
      const e = (Math.exp(-w * w * 0.55) * Math.exp(-r.age * 1.7) * r.force) / (1 + L * 0.0032);
      h += e * Math.sin(w * 3.1);
      const k = e * Math.cos(w * 3.1);
      gx += (dx / L) * k;
      gy += (dy / L) * k;
    }
    return [h, gx, gy];
  }

  frame(dt: number, sound: Sound) {
    this.t += dt / 1000;
    for (let i = this.rings.length - 1; i >= 0; i--) if ((this.rings[i].age += dt / 1000) > 2.6) this.rings.splice(i, 1);
    this.float();
    this.draw(this.under, false, sound);
    this.draw(this.over, true, sound);
  }

  private dockAt = 0;
  private dockIs = 104;
  /** How much of the bottom the tabs take. Measured now and then: it changes with the song and the keyboard. */
  private dock(): number {
    if (this.t - this.dockAt > 0.4) {
      this.dockAt = this.t;
      const probe = document.getElementById('dock-probe') || document.body.appendChild(Object.assign(document.createElement('i'), { id: 'dock-probe' }));
      this.dockIs = probe.offsetHeight;
    }
    return this.dockIs;
  }

  private float() {
    if (!this.rings.length && !this.tipped.size) return;
    const now = new Set<HTMLElement>();
    if (this.rings.length)
      document.querySelectorAll<HTMLElement>('[data-float]').forEach((el) => {
        const r = el.getBoundingClientRect();
        if (!r.width || r.bottom < -20 || r.top > innerHeight + 20) return;
        const old = Number(el.dataset.dy) || 0;
        const [h, gx, gy] = this.at(r.left + r.width / 2, r.top + r.height / 2 - old);
        if (Math.abs(h) + Math.abs(gx) + Math.abs(gy) < 0.006) return;
        const k = Number(el.dataset.float) || 1;
        const dy = -h * 11 * k;
        el.dataset.dy = dy.toFixed(2);
        el.style.translate = `0 ${dy.toFixed(2)}px`;
        el.style.rotate = `${(gx * 2.6 * k * Math.min(1, 180 / r.width)).toFixed(3)}deg`;
        if (!el.style.willChange) el.style.willChange = 'translate, rotate';
        now.add(el);
      });
    for (const el of this.tipped)
      if (!now.has(el)) {
        el.style.translate = '';
        el.style.rotate = '';
        el.style.willChange = '';
        delete el.dataset.dy;
      }
    this.tipped.clear();
    now.forEach((el) => this.tipped.add(el));
  }

  private draw(c: Canvas, over: boolean, sound: Sound) {
    const gl = c.gl;
    if (!gl) return;
    const list = [...this.pools].filter(([, p]) => !!p.over === over);
    const sheen = over && this.rings.length > 0;
    const busy = list.length > 0 || sheen;
    if (!busy && !(over ? this.overBusy : this.underBusy)) return;
    if (over) this.overBusy = busy;
    else this.underBusy = busy;
    c.fit(over ? (list.length ? 1.25 : 0.5) : 2);
    gl.disable(gl.SCISSOR_TEST);
    gl.clearColor(0, 0, 0, 0);
    gl.clear(gl.COLOR_BUFFER_BIT);
    const H = c.el.clientHeight;
    const o = c.el.getBoundingClientRect();
    const dock = this.dock();
    const common = (m: Program, w: number, h: number, tint: readonly number[]) => {
      gl.uniform2f(m.u.size, w, h);
      gl.uniform1f(m.u.t, this.t);
      gl.uniform1f(m.u.level, sound.level);
      gl.uniform1f(m.u.hit, sound.hit);
      gl.uniform1f(m.u.day, this.day);
      gl.uniform3f(m.u.tint, tint[0], tint[1], tint[2]);
    };
    for (const [el, p] of list) {
      const r = el.getBoundingClientRect();
      const g = p.bleed || 0;
      const x = r.left - o.left - g;
      const y = r.top - o.top - g;
      const w = r.width + g * 2;
      const h = r.height + g * 2;
      if (w < 1 || h < 1 || x > c.el.clientWidth || y > H || x + w < 0 || y + h < 0) continue;
      if (!el.checkVisibility({ visibilityProperty: true })) continue;
      const box = this.inside.get(el);
      let veil: number[] = [-2, -1, 1e5, 1e5 + 1];
      if (box) {
        const b = box.getBoundingClientRect();
        const [t0, t1, b0, b1] = box.classList.contains('page') ? (box.classList.contains('at-home') ? [-2, -1, dock + 14, dock - 34] : [20, 84, dock + 14, dock - 34]) : [-1, 7, 7, -1];
        const top = b.top - o.top - y;
        const end = b.bottom - o.top - y;
        if (end - b1 < 0 || top + t0 > h) continue;
        veil = [top + t0, top + t1, end - b0, end - b1];
      }
      const spot = [Math.round(x * c.dpr), Math.round((H - y - h) * c.dpr), Math.round(w * c.dpr), Math.round(h * c.dpr)] as const;
      const less = COARSE[p.kind];
      if (less) c.aside(Math.max(2, Math.round(spot[2] * less)), Math.max(2, Math.round(spot[3] * less)));
      else gl.viewport(...spot);
      const m = c.use(p.kind);
      common(m, w, h, p.tint || this.tint);
      gl.uniform4fv(m.u.veil, veil);
      gl.uniform4fv(m.u.a, p.a);
      gl.uniform4fv(m.u.b, p.b);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
      if (less) {
        gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        gl.viewport(...spot);
        c.use('copy');
        gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
      }
    }
    if (sheen) {
      gl.viewport(0, 0, c.el.width, c.el.height);
      const m = c.use('sheen');
      common(m, c.el.clientWidth, H, this.tint);
      gl.uniform4f(m.u.veil, -2, -1, 1e5, 1e5 + 1);
      const d = new Float32Array(48);
      this.rings.forEach((r, i) => d.set([r.x - o.left, r.y - o.top, r.age, r.force], i * 4));
      gl.uniform4fv(m.u['drop[0]'], d);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
  }
}
