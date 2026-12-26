import { DROP, HEAD } from './shaders';

/*
 * The liquid shapes. An element asks for one; its rectangle is looked up and the shape is drawn there,
 * behind the words. When nothing has changed since the last picture, nothing is drawn.
 */
export interface Pool {
  a: [number, number, number, number];
  b: [number, number, number, number];
  /** Extra room around the element, for glow and overshoot. */
  bleed?: number;
}
export interface Sound {
  level: number;
  hit: number;
}

const VERT = '#version 300 es\nin vec2 p;out vec2 uv;void main(){uv=p*.5+.5;gl_Position=vec4(p,0.,1.);}';
/* A shape fades with the page it's on: `veil` is where the page stops showing, just above the tabs. */
const FRAG = HEAD + DROP.replace(/void main\(\)\s*\{/, 'uniform vec4 veil;void body(){') + '\nvoid main(){body();float y=(1.-uv.y)*size.y;o*=smoothstep(veil.x,veil.y,y)*smoothstep(veil.w,veil.z,y);}';
const NAMES = ['size', 'veil', 't', 'level', 'hit', 'day', 'tint', 'a', 'b'];

export class Sea {
  private readonly pools = new Map<Element, Pool>();
  private readonly inside = new WeakMap<Element, HTMLElement | null>();
  private readonly gl: WebGL2RenderingContext | null;
  private readonly u: Record<string, WebGLUniformLocation | null> = {};
  tint: [number, number, number] = [0.5, 0.35, 0.9];
  day = 0;
  private t = 0;
  /** A sum of everything that decides the picture; the same sum means the same picture. */
  private was = NaN;
  private dpr = 1;
  private empty = true;
  /** This device can draw it. */
  readonly ok: boolean = false;

  /** With `on` false it never touches the graphics: that alone can bring some phones down. */
  constructor(readonly el: HTMLCanvasElement, on = true) {
    const gl = (this.gl = !on ? null : el.getContext('webgl2', { alpha: true, premultipliedAlpha: true, antialias: false, depth: false }));
    if (!gl) return;
    const p = gl.createProgram()!;
    for (const [type, src] of [[gl.VERTEX_SHADER, VERT], [gl.FRAGMENT_SHADER, FRAG]] as const) {
      const s = gl.createShader(type)!;
      gl.shaderSource(s, src);
      gl.compileShader(s);
      if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) console.error('Liquid:', gl.getShaderInfoLog(s));
      gl.attachShader(p, s);
    }
    gl.bindAttribLocation(p, 0, 'p');
    gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) return;
    this.ok = true;
    gl.useProgram(p);
    for (const n of NAMES) this.u[n] = gl.getUniformLocation(p, n);
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0);
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.clearColor(0, 0, 0, 0);
  }

  pool(el: Element, p: Pool): () => void {
    this.pools.set(el, p);
    this.inside.set(el, el.closest<HTMLElement>('.page'));
    return () => void this.pools.delete(el);
  }

  private dockAt = -1;
  private dockIs = 104;
  /** How much of the bottom the tabs take. Measured now and then: it changes with the song and the keyboard. */
  private dock(): number {
    if (this.dockAt < 0 || this.t - this.dockAt > 0.4) {
      this.dockAt = this.t;
      const probe = document.getElementById('dock-probe') || document.body.appendChild(Object.assign(document.createElement('i'), { id: 'dock-probe' }));
      this.dockIs = probe.offsetHeight;
    }
    return this.dockIs;
  }

  /** The next picture is drawn whether or not something changed. */
  again() {
    this.was = NaN;
    this.dockAt = -1;
  }

  /** Draws if something has changed. `flow` is how freely the shapes ripple: 0 leaves them still. */
  frame(dt: number, sound: Sound, flow = 1): void {
    const gl = this.gl;
    if (!gl || !this.ok) return;
    this.t += (dt / 1000) * flow;
    if (!this.pools.size) {
      if (!this.empty) gl.clear(gl.COLOR_BUFFER_BIT);
      this.empty = true;
      this.was = NaN;
      return;
    }
    const W = this.el.clientWidth;
    const H = this.el.clientHeight;
    if (!W || !H) return;
    const o = this.el.getBoundingClientRect();
    const list: { r: DOMRect; p: Pool; box: HTMLElement | null }[] = [];
    let sum = W * 3 + H * 7 + this.t * 911 + this.day * 53 + (this.tint[0] + this.tint[1] * 2 + this.tint[2] * 3) * 97 + (sound.level + sound.hit) * 31;
    for (const [el, p] of this.pools) {
      const r = el.getBoundingClientRect();
      const g = p.bleed || 0;
      if (r.width < 1 || r.bottom + g < o.top || r.top - g > o.bottom || r.right + g < o.left || r.left - g > o.right || !el.checkVisibility({ visibilityProperty: true, checkVisibilityCSS: true } as CheckVisibilityOptions)) continue;
      list.push({ r, p, box: this.inside.get(el) || null });
      sum += r.left * 1.1 + r.top * 1.7 + r.width * 2.3 + r.height * 2.9;
      for (let i = 0; i < 4; i++) sum += p.a[i] * (3.1 + i) + p.b[i] * (41.7 + i * 5);
    }
    if (Math.abs(sum - this.was) < 0.004) return;
    this.was = sum;
    this.empty = false;
    const d = Math.min(2, window.devicePixelRatio || 1);
    const w = Math.round(W * d);
    const h = Math.round(H * d);
    if (this.el.width !== w || this.el.height !== h) {
      this.el.width = w;
      this.el.height = h;
    }
    this.dpr = d;
    gl.clear(gl.COLOR_BUFFER_BIT);
    const u = this.u;
    gl.uniform1f(u.t, this.t);
    gl.uniform1f(u.level, sound.level);
    gl.uniform1f(u.hit, sound.hit);
    gl.uniform1f(u.day, this.day);
    gl.uniform3f(u.tint, this.tint[0], this.tint[1], this.tint[2]);
    for (const { r, p, box } of list) {
      const g = p.bleed || 0;
      const x = r.left - o.left - g;
      const y = r.top - o.top - g;
      const pw = r.width + g * 2;
      const ph = r.height + g * 2;
      let veil = [-2, -1, 1e5, 1e5 + 1];
      if (box) {
        const b = box.getBoundingClientRect();
        const top = b.top - o.top - y;
        const end = b.bottom - o.top - y;
        const dock = this.dock();
        if (end - dock + 34 < 0) continue;
        veil = [top - 2, top - 1, end - dock - 14, end - dock + 34];
      }
      gl.viewport(Math.round(x * d), Math.round((H - y - ph) * d), Math.round(pw * d), Math.round(ph * d));
      gl.uniform2f(u.size, pw, ph);
      gl.uniform4fv(u.veil, veil);
      gl.uniform4fv(u.a, p.a);
      gl.uniform4fv(u.b, p.b);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    }
  }
}
