/*
 * The world Groove lives in: one surface of liquid, and a camera. Covers and lyrics stand over it, and
 * every reflection is traced, so ripples bend them the way real ones would. Screens don't replace each
 * other; the camera moves to another place over the same water.
 */
const VERT = '#version 300 es\nin vec2 p;void main(){gl_Position=vec4(p,0.,1.);}';
/** The light that water throws on the floor of a pool, as one repeating tile. */
const GLINT = `#version 300 es
precision highp float;out vec4 o;uniform float t;
void main(){vec2 p=gl_FragCoord.xy/256.*6.28318-250.,i=p;float c=1.,T=t*.55+23.;for(int n=0;n<5;n++){float s=T*(1.-3.5/float(n+1));i=p+vec2(cos(s-i.x)+sin(s+i.y),sin(s-i.y)+cos(s+i.x));c+=1./length(vec2(p.x/(sin(i.x+s)/.005),p.y/(cos(i.y+s)/.005)));}c=1.17-pow(c/5.,1.4);o=vec4(min(1.6,pow(abs(c),8.)*1.5)/1.6);}`;
export const MIRROR = `#version 300 es
precision highp float;precision highp sampler2DArray;
out vec4 o;uniform vec2 res,shift;uniform float grain;uniform sampler2D soft_;uniform vec3 eye,aim;uniform float zoom,t,level,hit,day,low;uniform vec4 sunk,sink;uniform vec3 tint;
uniform vec4 quad[9],info[9],drop[14];uniform sampler2DArray art;uniform sampler2D words,glint;uniform int rings,count;
float box(vec2 p,vec2 b,float r){vec2 q=abs(p)-b+r;return min(max(q.x,q.y),0.)+length(max(q,0.))-r;}
float h1(vec2 p){vec3 q=fract(vec3(p.xyx)*.1031);q+=dot(q,q.yzx+33.33);return fract((q.x+q.y)*q.z);}
vec3 air(vec3 rd){float up=clamp(rd.y,0.,1.);
 vec3 c=mix(tint*.09,vec3(.003,.004,.006),smoothstep(0.,.6,up));
 c+=tint*.46*exp(-pow((rd.y-.01)*8.5,2.))*(.22+.78*exp(-rd.x*rd.x*5.));
 c+=vec3(.95,.97,1.)*.5*(1.-low)*smoothstep(.10,.0,abs(rd.y-.70-.05*rd.x))*smoothstep(.75,.1,abs(rd.x+.12));
 vec3 sun=mix(vec3(.50,.84,.98),vec3(.06,.36,.82),smoothstep(0.,.7,up));sun+=vec3(1.,.93,.78)*.55*exp(-dot(rd.xz-vec2(-.2,-.5),rd.xz-vec2(-.2,-.5))*5.)*smoothstep(.1,.6,up);sun=mix(sun,tint*.5+.5,.06);
 return mix(c,sun*.66,day);}
vec4 things(vec3 ro,vec3 rd,float soft){vec3 col=vec3(0.);float left=1.;
 for(int i=0;i<count;i++){if(info[i].z<.004)continue;vec3 c=quad[i].xyz;float y=quad[i].w;vec3 u=vec3(cos(y),0.,-sin(y)),n=vec3(sin(y),0.,cos(y));
  float d=dot(rd,n);if(abs(d)<1e-4)continue;float k=dot(c-ro,n)/d;if(k<.01)continue;vec3 p=ro+rd*k-c;vec2 q=vec2(dot(p,u),p.y);float s=info[i].y;if(abs(q.x)>s*1.06||abs(q.y)>s*1.06)continue;
  float px=k*1.6/(res.y*zoom)*(1.+soft*3.);
  if(info[i].x<-.5){vec2 h=vec2(s,s*.5);if(abs(q.x)>h.x||abs(q.y)>h.y)continue;vec4 w=textureLod(words,q/h*.5*vec2(1.,-1.)+.5,soft*.8);float a=w.a*info[i].z;vec3 ink=mix(w.rgb/max(w.a,.001)*1.15,vec3(.01,.05,.08),day);col+=left*a*ink;left*=1.-a;continue;}
  float e=box(q,vec2(s),s*.09);float a=smoothstep(px,-px,e)*info[i].z;if(a<=0.)continue;if(soft>0.)a*=mix(1.,.10,smoothstep(.06,.86,p.y+c.y));
  vec3 tex=textureLod(art,vec3(q/s*.5*vec2(1.,-1.)+.5,info[i].x),soft).rgb;tex=pow(tex,vec3(2.2))*1.12;
  float rim=smoothstep(-.028*s,-.002,e);vec3 r=reflect(rd,n);
  tex+=vec3(.8,.85,.9)*.035*smoothstep(.38,.0,abs(r.y-.30-.6*q.x))+rim*(.05+.32*smoothstep(-.2,s,q.y));
  col+=left*a*tex*info[i].w;left*=1.-a;}
 return vec4(col,left);}
float sunny(vec2 u){return texture(glint,u*.41380).r*1.6;}
void main(){vec2 at=gl_FragCoord.xy*grain;vec2 uv=((at-shift)*2.-res)/res.y;vec3 f=normalize(aim-eye),r=normalize(cross(f,vec3(0,1,0))),u=cross(r,f);
 vec3 rd=normalize(f*zoom+r*uv.x+u*uv.y);vec3 bg;
#ifdef WATER
 if(rd.y<-.002){float k=-eye.y/rd.y;vec3 p=eye+rd*k;vec2 g=vec2(0.);float crest=0.;
  for(int i=0;i<rings;i++){float amp=drop[i].w;vec2 d=p.xz-drop[i].xy;float L=length(d)+1e-4,age=drop[i].z,w=L-age*.95;if(abs(w)>.62)continue;float e=exp(-w*w*15.)*exp(-age*1.05)*amp/(1.+L*.9);
   g+=e*(23.*cos(w*23.)-30.*w*sin(w*23.))*d/L;crest+=e*sin(w*23.);}
  float far=exp(-k*.10);
  g+=.016*(.5+level*2.4)*far*vec2(sin(p.x*7.+t*1.3+p.z*3.)+.6*sin(p.x*15.-t*1.9+p.z*9.),cos(p.z*8.-t*1.1+p.x*2.)+.6*cos(p.z*17.+t*1.7-p.x*7.));
  vec3 n=normalize(vec3(-g.x*far,1.,-g.y*far));vec3 q=reflect(rd,n);q.y=abs(q.y)+.001;
  float soft=clamp(.6+length(g)*3.5+k*.05,0.,5.);vec4 m=things(p+vec3(0,.001,0),q,soft);vec3 seen=m.rgb+air(q)*m.a;
  float cs=clamp(dot(-rd,n),0.,1.),F=mix(.10,.05,day)+.90*pow(1.-cs,mix(4.2,3.4,day));
  vec3 deep=tint*.030;for(int i=0;i<count;i++){if(info[i].x<-.5||info[i].z<.01)continue;float D=length(p.xz-quad[i].xz);deep+=pow(textureLod(art,vec3(.5,.5,info[i].x),8.).rgb,vec3(2.2))*info[i].z*info[i].w*.26*exp(-D*2.3)*(1.+hit*.9);}
  if(day>.01){vec3 dv=refract(rd,n,.752);vec3 b=p+dv*(.55/max(.2,-dv.y));vec2 tl=abs(fract(b.xz*1.6)-.5);vec3 fl=mix(vec3(.13,.56,.66),vec3(.03,.30,.50),clamp((k-1.5)*.10,0.,1.));fl*=1.-.10*smoothstep(.475,.495,max(tl.x,tl.y))*far;fl+=vec3(1.,.97,.86)*sunny(b.xz)*.34*far;
   for(int i=0;i<count;i++){if(info[i].z<.01)continue;vec2 sd=b.xz-quad[i].xz-vec2(.30,.18);fl*=1.-.42*info[i].z*smoothstep(info[i].y*1.25,.0,length(sd*vec2(1.,2.2)));}deep=mix(deep,fl,day);}
  if(low>.01){vec3 dv=refract(rd,n,.752);vec3 b=p+dv*(.42/max(.2,-dv.y));
   vec3 lit=tint*(.05+.20*sunny(b.xz+3.))*low;deep+=lit*(1.-day);
   if(sunk.y>.005){vec2 sq=b.xz-sink.xy;float s=sink.z,e=box(sq,vec2(s),s*.06);float a=smoothstep(.012,-.012,e)*sunk.y;vec3 tex=pow(textureLod(art,vec3(sq/s*.5+.5,sunk.x),sink.w).rgb,vec3(2.2));
    float sh=smoothstep(.34,-.05,box(sq-vec2(.06,.10),vec2(s),s*.1))*sunk.y;deep*=1.-.55*sh;tex*=(.80+.62*sunny(b.xz+3.))*mix(vec3(1.),vec3(.75,.95,1.),day*.5);deep=mix(deep,tex,a);}}
  bg=mix(deep,seen,F)+max(crest,0.)*mix(.10,.35,day)*seen;bg=mix(air(vec3(rd.x,.02,rd.z)),bg,clamp(exp(-(k-3.)*.10),0.,1.));
 }else bg=air(rd);
 o=vec4(sqrt(clamp(bg,0.,4.)*.25),1.);
#else
 vec4 th=things(eye,rd,0.);vec3 q8=texture(soft_,gl_FragCoord.xy/res).rgb;bg=q8*q8*4.;
 vec3 c=th.rgb+bg*th.a;c*=1.-mix(.14,.04,day)*dot(uv*vec2(1.3,.75),uv*vec2(1.3,.75));
 c=c*(2.51*c+.03)/(c*(2.43*c+.59)+.14);c=pow(clamp(c,0.,1.),vec3(1./2.2));
 o=vec4(c+(h1(gl_FragCoord.xy+t)-.5)/190.,1.);
#endif
}`;

/**
 * A cover's colour, as water would carry it. Raw covers give acid yellows and neon; this keeps the hue but
 * moves the sour ones to amber or sea green, and gives every colour the same weight to the eye.
 */
export function water(rgb: readonly number[]): [number, number, number] {
  const hi = Math.max(...rgb);
  const lo = Math.min(...rgb);
  const c = hi - lo;
  let h = !c ? 215 : hi === rgb[0] ? ((rgb[1] - rgb[2]) / c) * 60 : hi === rgb[1] ? 120 + ((rgb[2] - rgb[0]) / c) * 60 : 240 + ((rgb[0] - rgb[1]) / c) * 60;
  h = (h + 360) % 360;
  if (h > 40 && h <= 78) h = 36 - (h - 40) * 0.1;
  else if (h > 78 && h < 150) h = 150 + (h - 78) * 0.14;
  // Screens make deep blue look electric; ease it towards sea blue.
  const blue = h > 205 && h < 275 ? 1 - Math.abs(h - 240) / 35 : 0;
  h -= Math.max(0, blue) * 18;
  const s = (1 - Math.max(0, blue) * 0.24) * Math.min(0.86, (hi ? c / hi : 0) * 1.25 + (c < 0.05 ? 0.12 : 0.18));
  const f = (n: number) => {
    const k = (n + h / 60) % 6;
    return 1 - s * Math.max(0, Math.min(k, 4 - k, 1));
  };
  const out = [f(5), f(3), f(1)].map((v) => Math.pow(v, 1.9));
  const lum = out[0] * 0.3 + out[1] * 0.55 + out[2] * 0.15;
  const k = Math.min(0.56 / Math.max(...out), 0.165 / Math.max(0.05, lum));
  return out.map((v) => v * k) as [number, number, number];
}

/** The same colour for everything that isn't drawn by the mirror: "r g b", bright enough to be seen as water. */
export function inkOf(rgb: readonly number[]): string {
  const w = water(rgb);
  const hi = Math.max(...w);
  return w.map((v) => Math.round(255 * Math.min(1, 0.06 + Math.pow(v / hi, 0.72) * 0.86))).join(' ');
}

export class Spring {
  v = 0;
  to: number;
  constructor(public x: number, public k = 90, public c = 17) {
    this.to = x;
  }
  step(dt: number): number {
    let left = Math.min(dt, 50) / 1000;
    while (left > 0) {
      const h = Math.min(left, 1 / 240);
      this.v += ((this.to - this.x) * this.k - this.v * this.c) * h;
      this.x += this.v * h;
      left -= h;
    }
    return this.x;
  }
}

/** Where the camera is. shelf: before the covers. near: at one of them. words: the lyric. down: over open water, for lists. over: straight down at a cover lying on the floor of the pool. */
export type Pose = 'shelf' | 'near' | 'words' | 'down' | 'over';
export interface Standing {
  id: string;
  url: string | null;
}
/** Phones with little memory keep fewer and smaller covers ready. */
const small = ((navigator as { deviceMemory?: number }).deviceMemory || 8) <= 3;
const LAYERS = small ? 12 : 16;
const SIDE = small ? 384 : 512;
const clamp = (x: number, a = 0, b = 1) => Math.max(a, Math.min(b, x));
const mix = (a: number, b: number, k: number) => a + (b - a) * k;

export class Mirror {
  private readonly gl: WebGL2RenderingContext | null;
  /** This device can draw it. */
  readonly ok: boolean = false;
  private light: { p: WebGLProgram; f: WebGLFramebuffer; t: WebGLUniformLocation | null } | null = null;
  private passes: { p: WebGLProgram; u: Record<string, WebGLUniformLocation | null> }[] = [];
  private pond: { f: WebGLFramebuffer; t: WebGLTexture; w: number; h: number } | null = null;
  /** Set by the owner when the picture behind the words should give way to smoothness. */
  least = 0.55;
  private readonly layer = new Map<string, { at: number; used: number; ready: boolean; alpha: Spring }>();
  private readonly drops: number[][] = [];
  private readonly sheet = document.createElement('canvas');
  private wordsTex: WebGLTexture | null = null;
  private said = '';
  private readonly near = new Spring(0, 42, 12.5);
  private readonly sing = new Spring(0, 40, 12);
  private readonly low = new Spring(0, 34, 11);
  private readonly high = new Spring(0, 34, 11);
  private readonly deep = new Spring(0, 30, 11);
  private lying: { at: number; ready: boolean } | null = null;
  /** A cover on the floor of the pool: where it is on screen (0..1 of the window), how big, how clear. */
  sunk: { item: Standing; x: number; y: number; size: number; show: number; blur?: number } | null = null;
  private readonly tints = [0, 1, 2].map(() => new Spring(0.3, 14, 7.5));
  private readonly dawn = new Spring(0, 20, 9);
  readonly pos = new Spring(0, 90, 17);
  items: Standing[] = [];
  pose: Pose = 'shelf';
  /** 0..1: how far the page has scrolled away from the covers. */
  away = 0;
  /** Moves the picture inside the window, in CSS pixels (a wide window keeps the covers beside the lists). */
  shift = { x: 0, y: 0 };
  day = false;
  private t = 0;
  private lastHit = 0;
  /** Dots per CSS pixel. The owner asks for `want`; `trim` takes some away if this device can't keep up. */
  want = Math.min(2, window.devicePixelRatio || 1);
  private trim = 1;
  private slow = 0;
  /** 1 while there's a reason for the water to move, easing to 0, where it lies still and isn't drawn. */
  flow = 1;
  /** A cover you can see is still coming up out of the water. */
  private arriving = false;
  /** Pictures drawn so far, for checking that a still screen really is still. */
  drawn = 0;
  /** Hides the line standing on the water while you read ahead. */
  readonly hush = new Spring(0, 60, 15);
  private eye = [0, 1, 3];
  private aim = [0, 0.5, 0];
  private zoom = 1.6;

  /** With `on` false it never touches the graphics: that alone can bring some phones down. */
  constructor(readonly el: HTMLCanvasElement, private readonly load: (url: string) => Promise<string>, on = true) {
    const gl = (this.gl = !on ? null : el.getContext('webgl2', { antialias: false, alpha: false, powerPreference: 'high-performance' }));
    if (!gl) return;
    const make = (frag: string) => {
      const p = gl.createProgram()!;
      for (const [type, src] of [[gl.VERTEX_SHADER, VERT], [gl.FRAGMENT_SHADER, frag]] as const) {
        const s = gl.createShader(type)!;
        gl.shaderSource(s, src);
        gl.compileShader(s);
        if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) console.error('Mirror:', gl.getShaderInfoLog(s));
        gl.attachShader(p, s);
      }
      gl.bindAttribLocation(p, 0, 'p');
      gl.linkProgram(p);
      return p;
    };
    const names = ['res', 'shift', 'grain', 'soft_', 'eye', 'aim', 'zoom', 't', 'level', 'hit', 'day', 'low', 'sunk', 'sink', 'tint', 'quad', 'info', 'drop', 'art', 'words', 'glint', 'rings', 'count'];
    this.passes = [MIRROR.replace('precision highp float;', '#define WATER\nprecision highp float;'), MIRROR].map((src) => {
      const p = make(src);
      return { p, u: Object.fromEntries(names.map((n) => [n, gl.getUniformLocation(p, n)])) };
    });
    const l = make(GLINT);
    if (![...this.passes.map((x) => x.p), l].every((p) => gl.getProgramParameter(p, gl.LINK_STATUS))) return;
    this.ok = true;
    gl.activeTexture(gl.TEXTURE2);
    const tile = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, tile);
    gl.texStorage2D(gl.TEXTURE_2D, 1, gl.R8, 256, 256);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    const f = gl.createFramebuffer()!;
    gl.bindFramebuffer(gl.FRAMEBUFFER, f);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tile, 0);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    this.light = { p: l, f, t: gl.getUniformLocation(l, 't') };
    gl.activeTexture(gl.TEXTURE3);
    const pt = gl.createTexture()!;
    gl.bindTexture(gl.TEXTURE_2D, pt);
    for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, v);
    this.pond = { f: gl.createFramebuffer()!, t: pt, w: 0, h: 0 };
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0);
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D_ARRAY, gl.createTexture());
    // As many sizes as it halves into; one more and the whole texture stays black.
    gl.texStorage3D(gl.TEXTURE_2D_ARRAY, Math.floor(Math.log2(SIDE)) + 1, gl.RGBA8, SIDE, SIDE, LAYERS);
    gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
    gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    const sharp = gl.getExtension('EXT_texture_filter_anisotropic');
    if (sharp) gl.texParameterf(gl.TEXTURE_2D_ARRAY, sharp.TEXTURE_MAX_ANISOTROPY_EXT, 8);
    this.wordsTex = gl.createTexture();
    this.sheet.width = 1024;
    this.sheet.height = 512;
    for (const { p, u } of this.passes) {
      gl.useProgram(p);
      gl.uniform1i(u.art, 0);
      gl.uniform1i(u.words, 1);
      gl.uniform1i(u.glint, 2);
      gl.uniform1i(u.soft_, 3);
    }
    this.write(' ');
    this.splash(0, 0, 0.05);
  }

  splash(x: number, z: number, force: number) {
    this.drops.push([x, z, 0, force]);
    if (this.drops.length > 7) this.drops.shift();
  }

  /** The place on the water under a point of the window, or null above the horizon. */
  under(cx: number, cy: number): [number, number] | null {
    const r = this.el.getBoundingClientRect();
    const u = ((cx - r.left - this.shift.x) * 2 - r.width) / r.height;
    const v = (r.height - (cy - r.top - this.shift.y) * 2) / r.height;
    const f = this.aim.map((a, i) => a - this.eye[i]);
    const l = Math.hypot(f[0], f[1], f[2]);
    const [fx, fy, fz] = f.map((x) => x / l);
    const rl = Math.hypot(fz, fx) || 1;
    const rx = -fz / rl;
    const rz = fx / rl;
    const d = [fx * this.zoom + rx * u + -rz * fy * v, fy * this.zoom + (rz * fx - rx * fz) * v, fz * this.zoom + rz * u + rx * fy * v];
    if (d[1] >= -0.02) return null;
    const k = -this.eye[1] / d[1];
    return [this.eye[0] + d[0] * k, this.eye[2] + d[2] * k];
  }

  private lay = [0, 0, 1, 2];
  /** Like `under`, but where that line of sight lands on the pool's floor (0.42 below, bent by the water). */
  private floor(cx: number, cy: number): [number, number] | null {
    const p = this.under(cx, cy);
    if (!p) return null;
    const d = [p[0] - this.eye[0], -this.eye[1], p[1] - this.eye[2]];
    const l = Math.hypot(d[0], d[1], d[2]);
    const sin = 0.752 * (Math.hypot(d[0], d[2]) / l);
    const run = (0.42 * sin) / Math.sqrt(1 - sin * sin);
    const flat = Math.hypot(d[0], d[2]) || 1;
    return [p[0] + (d[0] / flat) * run, p[1] + (d[2] / flat) * run];
  }

  /** Fixes how many pixels it draws, for pictures. */
  fine(scale: number) {
    this.want = scale;
    this.trim = 1;
    this.slow = -1e9;
  }
  /** Is the camera, a cover or a colour still on its way? */
  busy(): boolean {
    for (const s of [this.pos, this.near, this.sing, this.low, this.high, this.deep, this.dawn, this.hush]) if (Math.abs(s.to - s.x) > 0.0015 || Math.abs(s.v) > 0.004) return true;
    for (const s of this.tints) if (Math.abs(s.to - s.x) > 0.004) return true;
    return this.arriving;
  }
  /** The covers still move along when they're ordinary pictures (see PlainWater). */
  glide(dt: number): boolean {
    this.pos.step(dt);
    return Math.abs(this.pos.to - this.pos.x) > 0.0015 || Math.abs(this.pos.v) > 0.004;
  }
  /** Lets time pass without drawing. */
  step(dt: number) {
    this.t += dt / 1000;
    for (const d of this.drops) d[2] += dt / 1000;
  }
  colour(rgb: readonly number[]) {
    water(rgb).forEach((v, i) => (this.tints[i].to = v));
  }
  get tint(): [number, number, number] {
    return [this.tints[0].x, this.tints[1].x, this.tints[2].x];
  }

  private write(text: string) {
    const gl = this.gl!;
    const g = this.sheet.getContext('2d')!;
    g.clearRect(0, 0, 1024, 512);
    g.fillStyle = '#fff';
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    let z = 176;
    let rows: string[] = [];
    do {
      z -= 6;
      g.font = `700 ${z}px "Anek Latin","Anek Devanagari",sans-serif`;
      rows = [];
      for (const para of text.split('\n')) {
      let row = '';
      for (const w of para.split(' ')) {
        const next = row ? `${row} ${w}` : w;
        if (row && g.measureText(next).width > 960) {
          rows.push(row);
          row = w;
        } else row = next;
      }
      rows.push(row);
      }
    } while (z > 40 && (rows.length * z > 480 || rows.some((r) => g.measureText(r).width > 990)));
    rows.forEach((r, i) => g.fillText(r, 512, 256 + (i - (rows.length - 1) / 2) * z * 0.98));
    gl.activeTexture(gl.TEXTURE1);
    gl.bindTexture(gl.TEXTURE_2D, this.wordsTex);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, this.sheet);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    gl.generateMipmap(gl.TEXTURE_2D);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
    gl.activeTexture(gl.TEXTURE0);
  }

  /** The cover's place in the texture, fetching it the first time. The least recently seen one makes room. */
  private at(s: Standing): { at: number; ready: boolean; alpha: Spring } {
    const key = s.url || s.id;
    const hit = this.layer.get(key);
    if (hit) {
      hit.used = this.t;
      return hit;
    }
    let at = this.layer.size;
    if (at >= LAYERS) {
      const [old, o] = [...this.layer].sort((a, b) => a[1].used - b[1].used)[0];
      this.layer.delete(old);
      at = o.at;
    }
    const made = { at, used: this.t, ready: false, alpha: new Spring(0, 40, 12) };
    this.layer.set(key, made);
    void (async () => {
      const c = document.createElement('canvas');
      c.width = c.height = SIDE;
      const g = c.getContext('2d')!;
      try {
        if (!s.url) throw new Error('no cover');
        const img = new Image();
        img.src = await this.load(s.url);
        await img.decode();
        // Fill the square from the middle; YouTube pictures are wider than they are tall.
        const m = Math.min(img.naturalWidth, img.naturalHeight);
        g.imageSmoothingQuality = 'high';
        g.drawImage(img, (img.naturalWidth - m) / 2, (img.naturalHeight - m) / 2, m, m, 0, 0, SIDE, SIDE);
      } catch {
        let h = 0;
        for (const ch of s.id) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
        const l = g.createLinearGradient(0, 0, SIDE, SIDE);
        l.addColorStop(0, `hsl(${h % 360} 62% 58%)`);
        l.addColorStop(1, `hsl(${(h + 70) % 360} 70% 22%)`);
        g.fillStyle = l;
        g.fillRect(0, 0, SIDE, SIDE);
      }
      const gl = this.gl;
      if (!gl || this.layer.get(key) !== made) return;
      gl.activeTexture(gl.TEXTURE0);
      gl.texSubImage3D(gl.TEXTURE_2D_ARRAY, 0, 0, 0, made.at, SIDE, SIDE, 1, gl.RGBA, gl.UNSIGNED_BYTE, c);
      gl.generateMipmap(gl.TEXTURE_2D_ARRAY);
      made.ready = true;
      made.alpha.to = 1;
    })();
    return made;
  }

  frame(dt: number, sound: { level: number; hit: number; bass: number; life: number }, lyric: { text: string; k: number } | null, late = false) {
    const gl = this.gl;
    if (!gl || !this.ok) return;
    this.t += (dt / 1000) * this.flow;
    this.hush.step(dt);
    const near = this.pose === 'near' || this.pose === 'words';
    this.near.to = near ? 1 : 0;
    this.sing.to = this.pose === 'words' ? 1 : 0;
    this.low.to = this.pose === 'down' || this.pose === 'over' ? 1 : 0;
    this.high.to = this.pose === 'over' ? 1 : 0;
    this.dawn.to = this.day ? 1 : 0;
    for (const s of [this.pos, this.near, this.sing, this.low, this.high, this.deep, this.dawn, ...this.tints]) s.step(dt);
    const t = this.t;
    const k = clamp(this.near.x, -0.1, 1.1);
    const s = clamp(this.sing.x, -0.1, 1.1);
    const down = clamp(Math.max(this.low.x, this.away), 0, 1.05);
    if (sound.hit > 0.55 && this.lastHit <= 0.55) this.splash((Math.random() - 0.5) * 0.1, 0.02, 0.022 + 0.03 * sound.hit * (0.4 + k));
    this.lastHit = sound.hit;
    for (let i = this.drops.length - 1; i >= 0; i--) if ((this.drops[i][2] += (dt / 1000) * Math.max(0.25, this.flow)) > 3.4) this.drops.splice(i, 1);

    const W = this.el.clientWidth;
    const H = this.el.clientHeight;
    if (!W || !H) return;
    const scale = this.want * this.trim;
    const w = Math.round(W * scale);
    const h = Math.round(H * scale);
    if (this.el.width !== w || this.el.height !== h) {
      this.el.width = w;
      this.el.height = h;
    }
    if (this.light && (down > 0.01 || this.dawn.x > 0.01)) {
      gl.useProgram(this.light.p);
      gl.bindFramebuffer(gl.FRAMEBUFFER, this.light.f);
      gl.viewport(0, 0, 256, 256);
      gl.uniform1f(this.light.t, t);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
    }
    // Water is soft; it's drawn at half the detail and nobody can tell. A cover seen through it needs all of it.
    const pond = this.pond!;
    // Nine covers and their reflections at once is the most work there is, and the softest to look at.
    const grain = this.high.x > 0.3 ? 1 : this.items.length > 1 && this.near.x < 0.5 ? 2.6 : w > 1100 ? 2.5 : 2;
    const pw = Math.ceil(w / grain);
    const ph = Math.ceil(h / grain);
    gl.activeTexture(gl.TEXTURE3);
    gl.bindFramebuffer(gl.FRAMEBUFFER, pond.f);
    if (pond.w !== pw || pond.h !== ph) {
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB10_A2, pw, ph, 0, gl.RGBA, gl.UNSIGNED_INT_2_10_10_10_REV, null);
      gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, pond.t, 0);
      pond.w = pw;
      pond.h = ph;
    }
    gl.activeTexture(gl.TEXTURE0);
    // Tall windows step back so a cover still fits across.
    const back = clamp((0.56 * H) / W, 0.92, 1.5);
    const over = clamp(this.high.x, -0.05, 1.05);
    this.zoom = mix(mix(1.62, 1.6, k), 1.75, over);
    this.eye = [Math.sin(t * 0.23) * mix(0.05, 0.012, over), mix(mix(mix(mix(0.92, 0.6, k), 0.78, s), 1.75, down), 1.75, over) + Math.sin(t * 0.31) * 0.012, mix(mix(mix(mix(3.0, 2.12, k), 2.75, s) * back, 2.6, down), 0.22, over)];
    this.aim = [this.eye[0] * over * 0.8, mix(mix(0.3, 0.36, s), -0.75, down), mix(mix(0, -0.4, down), 0, over)];
    // The cover on the floor: turn its place on the screen into a place on the pool's floor.
    let lay = [0, 0, 1, 2];
    if (this.sunk) {
      const a = this.at(this.sunk.item);
      this.lying = a;
      this.deep.to = a.ready ? this.sunk.show : 0;
      const px = this.floor(this.sunk.x * W, this.sunk.y * H);
      const side = this.floor(this.sunk.x * W + (this.sunk.size * H) / 2, this.sunk.y * H);
      if (px && side) lay = [px[0], px[1], Math.hypot(side[0] - px[0], side[1] - px[1]), this.sunk.blur ?? 0];
      this.lay = lay;
    } else {
      this.deep.to = 0;
      lay = this.lay;
    }

    const n = this.items.length;
    const list: { p: number[]; i: number[] }[] = [];
    const mid = Math.round(this.pos.x);
    const reach = n > 1 ? 4 : 0;
    this.arriving = false;
    this.drawn++;
    for (let j = -reach; j <= reach; j++) {
      const i = mid + j;
      if (!n || (n < 9 && (i < 0 || i >= n))) continue;
      const item = this.items[((i % n) + n) % n];
      const a = this.at(item);
      a.alpha.step(dt);
      if (a.ready && Math.abs(a.alpha.to - a.alpha.x) > 0.004) this.arriving = true;
      const d = i - this.pos.x;
      const far = Math.abs(d);
      const front = Math.max(0, 1 - far);
      const spread = mix(1, 1.75, k * Math.min(1, far));
      const size = mix(0.46, 0.52, front * k) * (1 + front * sound.hit * 0.012);
      let y = size + 0.13 + Math.sin(t * 0.9 + i * 1.7) * 0.022 + front * sound.bass * 0.05 - (1 - a.alpha.x) * 0.9;
      let z = -Math.pow(far, 1.25) * 0.62 + front * k * 0.12;
      if (front > 0) {
        y += s * front * 1.05;
        z -= s * front * 1.5;
      }
      const show = clamp(a.alpha.x) * clamp(4.4 - far) * (1 - k * Math.min(1, far) * 0.55) * (1 - s * Math.min(1, far)) * (1 - clamp(down * 1.25));
      list.push({ p: [Math.sign(d) * Math.pow(far, 0.92) * 1.06 * spread, y, z, clamp(-d * 0.5, -0.95, 0.95)], i: [a.at, size, show, mix(1, mix(0.75, 0.34, k), Math.min(1, far)) * (1 + front * sound.hit * 0.1) * (1 - s * front * 0.45)] });
    }
    if (s > 0.02 && lyric) {
      if (lyric.text !== this.said) {
        this.said = lyric.text;
        this.write(lyric.text || ' ');
        this.splash(0, 0.3, 0.04);
      }
      list.push({ p: [0, 0.6 + Math.sin(t * 0.8) * 0.012, 0.35, 0], i: [-1, 0.8, s * clamp(1 - this.hush.x) * clamp(lyric.k * 9) * clamp((1 - lyric.k) * 9), 1] });
    }
    list.sort((x, y) => y.p[2] - x.p[2]);
    const q = new Float32Array(36);
    const inf = new Float32Array(36);
    const dr = new Float32Array(56);
    list.slice(0, 9).forEach((x, i) => {
      q.set(x.p, i * 4);
      inf.set(x.i, i * 4);
    });
    this.drops.forEach((x, i) => dr.set(x, i * 4));
    this.passes.forEach(({ p, u }, pass) => {
    gl.useProgram(p);
    gl.bindFramebuffer(gl.FRAMEBUFFER, pass ? null : pond.f);
    gl.viewport(0, 0, pass ? w : pw, pass ? h : ph);
    gl.uniform1f(u.grain, pass ? 1 : grain);
    gl.uniform2f(u.res, w, h);
    gl.uniform2f(u.shift, this.shift.x * scale, -this.shift.y * scale);
    gl.uniform3fv(u.eye, this.eye);
    gl.uniform3fv(u.aim, this.aim);
    gl.uniform1f(u.zoom, this.zoom);
    gl.uniform1f(u.t, t);
    gl.uniform1f(u.level, sound.level * sound.life);
    gl.uniform1f(u.hit, sound.hit * sound.life);
    gl.uniform1f(u.day, clamp(this.dawn.x));
    gl.uniform1f(u.low, clamp(down));
    gl.uniform4f(u.sunk, this.lying?.at ?? 0, this.lying ? clamp(this.deep.x) : 0, 0, 0);
    gl.uniform4fv(u.sink, lay);
    gl.uniform3fv(u.tint, this.tint);
    gl.uniform4fv(u.quad, q);
    gl.uniform4fv(u.info, inf);
    gl.uniform4fv(u.drop, dr);
    gl.uniform1i(u.rings, this.drops.length);
    gl.uniform1i(u.count, Math.min(9, list.length));
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    });
    // Give up a little sharpness before giving up smoothness.
    this.slow += ((late ? 1 : 0) - this.slow) * 0.04;
    if (this.slow > 0.5 && this.trim > this.least) {
      this.trim = Math.max(this.least, this.trim * 0.86);
      this.slow = 0;
    }
  }
}
