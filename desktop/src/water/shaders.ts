/*
 * The liquid shapes on Home, in the open player and in the tab bar: buttons that are drops and a marker that
 * runs like mercury. Drawn on a small canvas behind the words. `uv` runs 0..1 from the bottom left, `px` is in
 * CSS pixels from the middle, `a` and `b` are eight numbers explained below.
 */
export const HEAD = `#version 300 es
precision highp float;
in vec2 uv;out vec4 o;
uniform vec2 size;uniform float t,level,hit,day;uniform vec3 tint;uniform vec4 a,b;
#define px ((uv-.5)*size)
float h1(vec2 p){vec3 q=fract(vec3(p.xyx)*.1031);q+=dot(q,q.yzx+33.33);return fract((q.x+q.y)*q.z);}
float ns(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);return mix(mix(h1(i),h1(i+vec2(1,0)),f.x),mix(h1(i+vec2(0,1)),h1(i+vec2(1,1)),f.x),f.y);}
float bx(vec2 p,vec2 h,float r){vec2 q=abs(p)-h+r;return min(max(q.x,q.y),0.)+length(max(q,0.))-r;}
float un(float x,float y,float k){float h=clamp(.5+.5*(y-x)/k,0.,1.);return mix(y,x,h)-k*h*(1.-h);}
`;

/** Mercury and drops. a: head x, tail x, half width, half height. b: 0 clear, 1 mercury, 2 filled; tail size, joining, squash. */
export const DROP = `
float shape(vec2 p){float w=a.z*(1.+b.w*.16),h=a.w*(1.-b.w*.14);float head=bx(p-vec2(a.x,0.),vec2(w,h),min(w,h));
 float s=b.y;float tail=length((p-vec2(a.y,0.))*vec2(1.,1.12))-min(w,h)*s;float d=s>.02?un(head,tail,max(1.,b.z)):head;
 return d+(ns(p*.035+t*.6)-.5)*1.4*(1.+level*2.);}
vec3 chrome(vec3 r){float y=r.y+.10*sin(r.x*2.4);vec3 c=mix(vec3(.05,.055,.075),vec3(.60,.63,.70),smoothstep(-1.,-.12,y));c=mix(c,vec3(.02,.022,.032),smoothstep(-.12,.02,y));c=mix(c,vec3(.34,.36,.42)+tint*.30,smoothstep(.02,.40,y));c=mix(c,vec3(1.),smoothstep(.40,.66,y));c=mix(c,vec3(.52,.55,.63),smoothstep(.80,1.,y));return c;}
void main(){vec2 p=px;float d=shape(p);float A=smoothstep(.8,-.8,d);
 vec2 rim=size*.5-abs(p);float edge=(1.-A)*smoothstep(0.,10.,min(rim.x,rim.y));float under=shape(p+vec2(0.,4.));float glow=exp(-max(under,0.)*.24)*smoothstep(2.,-10.,p.y)*edge*mix(.16,.30,clamp(b.x-1.,0.,1.));float sh=exp(-max(under,0.)*.16)*edge*mix(.34,.10,day);
 if(A<.003){o=vec4((tint*.6+.4)*glow,max(sh,glow*.5));return;}
 vec2 e=vec2(.75,0.);vec2 g=vec2(shape(p+e.xy)-shape(p-e.xy),shape(p+e.yx)-shape(p-e.yx))/(2.*e.x);
 float R=min(a.z,a.w);float k=clamp(1.+d/R,0.,1.);float slope=mix(k*k*k*1.7,k*1.5,b.x);vec3 n=normalize(vec3(g*slope,1.));
 vec3 r=reflect(vec3(0,0,-1),n);float F=.05+.95*pow(1.-n.z,3.2);
 vec3 N=normalize(vec3(g*k,sqrt(max(.004,1.-k*k))));vec3 metal=chrome(reflect(vec3(0,0,-1),N));metal+=pow(1.-N.z,3.)*.35;metal*=.84+.24*ns(p*.05+t*.25);
 float spec=smoothstep(.90,1.,dot(n,normalize(vec3(-.30,.74,.60))))*.55;
 float pool=smoothstep(.25,.95,k)*smoothstep(.1,-1.,n.y*1.3+.1);
 float lit=.30+.70*smoothstep(.9,-.9,n.y);vec3 water=mix(vec3(1.),tint+.45,.30)*(.10+F*.62*lit+pool*.50)+spec;float wa=mix(.12,.24,day)+F*.50*lit+pool*.30+spec;
 water=mix(water,vec3(1.)*(.55+F*.5+spec)-vec3(.16,.03,.0)*(1.-F),day*.9);wa=mix(wa,.20+F*.45*lit+pool*.35+spec,day);
 vec3 milk=mix(vec3(.90,.93,.97)+.10*n.y+.05*(ns(p*.03+t*.2)-.5)-pow(k,6.)*.16*smoothstep(.2,-1.,n.y),mix(vec3(.02,.20,.30),vec3(.03,.34,.46),uv.y)+pow(k,5.)*.20,day);milk=mix(milk,milk*(tint*.5+.72),.22)+spec*.35;
 float m=clamp(b.x,0.,1.),f=clamp(b.x-1.,0.,1.);vec3 c=mix(mix(water,metal+spec*.8,m),milk,f);float al=mix(clamp(wa,0.,1.),1.,m)*A;o=vec4(c*al+(tint*.6+.4)*glow*(1.-A),al+max(sh,glow*.5)*(1.-A));}`;
