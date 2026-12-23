// Copied from desktop/src/water by scripts/copy-water.mjs. Change it there.
/*
 * Groove's liquids. Each is one small program drawn into the rectangle of the element that asked for it,
 * all on a single canvas behind the words. `uv` runs 0..1 from the bottom left, `px` is in CSS pixels
 * from the middle, `a` and `b` are eight numbers whose meaning each liquid explains.
 */
export const HEAD = `#version 300 es
precision highp float;
in vec2 uv;out vec4 o;
uniform vec2 size;uniform float t,level,hit,day;uniform vec3 tint;uniform vec4 a,b;
#define px ((uv-.5)*size)
float h1(vec2 p){vec3 q=fract(vec3(p.xyx)*.1031);q+=dot(q,q.yzx+33.33);return fract((q.x+q.y)*q.z);}
float ns(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);return mix(mix(h1(i),h1(i+vec2(1,0)),f.x),mix(h1(i+vec2(0,1)),h1(i+vec2(1,1)),f.x),f.y);}
float fb(vec2 p){float s=0.,w=.5;for(int i=0;i<5;i++){s+=w*ns(p);p=mat2(1.6,1.2,-1.2,1.6)*p+7.3;w*=.5;}return s;}
float bx(vec2 p,vec2 h,float r){vec2 q=abs(p)-h+r;return min(max(q.x,q.y),0.)+length(max(q,0.))-r;}
float un(float x,float y,float k){float h=clamp(.5+.5*(y-x)/k,0.,1.);return mix(y,x,h)-k*h*(1.-h);}
vec3 room(vec3 r){float up=r.y*.5+.5;vec3 c=mix(vec3(.012,.014,.02),tint*.22,smoothstep(.15,.75,up));
 c+=vec3(1.,.985,.96)*1.5*smoothstep(.16,.02,abs(r.y-.62-.08*r.x))*smoothstep(.95,.2,abs(r.x+.15));
 c+=tint*.9*smoothstep(.28,.0,abs(r.y+.05))*smoothstep(1.,.3,abs(r.x-.3));c+=vec3(.5,.6,.7)*.35*smoothstep(.10,.0,abs(r.x-.86));return c;}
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

/** A tube with liquid in it. a: how full 0..1, slosh, speed of the slosh, fizz. b: vertical?, corner radius, frozen. */
export const TUBE = `
void main(){vec2 p=px;float r=b.y;float d=bx(p,size*.5-1.,min(r,min(size.x,size.y)*.5-1.));float A=smoothstep(.7,-.7,d);if(A<.003){o=vec4(0.);return;}
 float V=b.x;float along=mix(uv.x,uv.y,V)*mix(size.x,size.y,V),across=mix(uv.y,uv.x,V)-.5,wide=mix(size.y,size.x,V);
 float edge=a.x*mix(size.x,size.y,V);float amp=min(wide*.28,9.)*a.y;
 float face=edge+amp*sin(across*5.2+a.z)+amp*.45*sin(across*11.-a.z*1.7)+(across*across*4.-.5)*min(wide*.16,3.);
 float in_=smoothstep(.8,-.8,along-face);float q=clamp(1.+d/(min(size.x,size.y)*.5),0.,1.);
 float back=clamp((edge-along)/max(edge,1.),0.,1.);
 vec3 liquid=mix(tint*1.05+.22,tint*.55+.03,pow(back,.8)*.8);liquid+=.42*exp(-abs(along-face)*.34);
 float fizz=0.;for(int i=0;i<3;i++){float s=11.+float(i)*7.;vec2 g=vec2(along*mix(1.,.0,0.)-t*(9.+float(i)*6.)*a.w,across*wide)/s;vec2 c=floor(g);float n=h1(c+float(i)*9.);if(n>.72){vec2 f=fract(g)-.5-(vec2(h1(c+3.),h1(c+5.))-.5)*.5;fizz+=smoothstep(.17,.10,abs(length(f)-.13*n))*.35;}}
 liquid+=fizz*a.w*in_;
 vec3 glass=mix(vec3(.30),vec3(1.),day);vec3 c=mix(glass,liquid,in_);float al=mix(.17,.94,in_);
 float shine=smoothstep(.30,.36,across)*smoothstep(.46,.40,across)*(1.-V)+smoothstep(.30,.36,-across)*smoothstep(.46,.40,-across)*V;c+=shine*.30;al+=shine*.3;c+=pow(q,6.)*.34;al+=pow(q,6.)*.34;
 o=vec4(c*al,al)*A;}`;

/** Ink in water. a: how much 0..1, how agitated 0..1, where x, where y (0..1). */
export const INK = `
float ink(vec2 p,out float fold){float s=t*(.05+.16*a.y);vec2 q=vec2(fb(p*1.5+vec2(0.,-s*1.6)),fb(p*1.5+vec2(5.2,1.3-s)));
 vec2 r=vec2(fb(p*1.7+3.4*q+vec2(1.7,9.2-s*2.2)),fb(p*1.7+3.4*q+vec2(8.3,2.8+s)));float f=fb(p*1.35+3.6*r);fold=length(q-r);return f;}
void main(){float as=size.x/size.y;vec2 p=(uv-vec2(a.z,a.w))*vec2(as,1.);float fold;float f=ink(p*1.25,fold);
 float L=length(p*vec2(1.,.86));float reach=a.x*1.05;float body=smoothstep(reach+.10,reach-.50,L+(.5-f)*.95);
 float v=body*smoothstep(.30,.74,f+body*.24);
 vec3 lit=mix(tint*.28,tint*.9+.12,smoothstep(.38,.72,f));lit*=mix(.40,.85,day);lit=mix(lit,tint*.7+.42,pow(clamp(fold*1.2-.16,0.,1.),3.6)*.75);
 lit+=tint*.22*pow(clamp(f*1.5-.55,0.,1.),4.)*(1.+hit);float al=clamp(v*1.25,0.,1.);o=vec4(lit*al,al*.94);}`;

/** Two liquids meeting. a: share of the first 0..1, how mixed 0..1, stir, -. b.rgb: the second colour. */
export const MIX = `
void main(){float as=size.x/size.y;vec2 p=(uv-.5)*vec2(as,1.);float rad=min(as,1.)*.42;float R=length(p);float A=smoothstep(rad+.004,rad-.004,R);
 float an=(1.-smoothstep(0.,rad,R))*3.2*a.y*(1.+a.z)+t*.12*(.3+a.y);vec2 w=mat2(cos(an),-sin(an),sin(an),cos(an))*p;
 vec2 q=vec2(fb(w*3.+t*.07),fb(w*3.+4.7-t*.06));float n=fb(w*2.6+q*2.8*a.y+t*.03);
 float side=w.x/rad*.5+.5+(n-.5)*(.24+1.75*a.y);float k=smoothstep(-.035-.10*a.y,.035+.10*a.y,side-a.x);
 vec3 c=mix(tint,b.rgb,k);float seam=exp(-abs(side-a.x)*(26.-12.*a.y));c+=seam*.42;c*=.60+.62*n;
 float z=sqrt(max(0.,1.-R*R/(rad*rad)));vec3 N=normalize(vec3(p/rad,z+.12));float F=pow(1.-z,2.6);
 c=c*(.52+.55*z)+room(reflect(vec3(0,0,-1),N))*(.10+F*.8);c+=smoothstep(.955,.99,dot(N,normalize(vec3(-.42,.62,.66))))*.95;
 float sh=exp(-max(R-rad,0.)*30.)*(1.-A)*.30*smoothstep(.5,.40,max(abs(uv.x-.5),abs(uv.y-.5)));o=vec4(c*A+mix(tint,b.rgb,smoothstep(-.3,.3,p.x))*sh,A+sh*.5);}`;

/** Liquid on a drum, thrown into figures by the sound. a: figure n, figure m, strength, thickness 0 water..1 honey. b: next n, next m, crossing 0..1, bubbles. */
export const SHAKE = `
float fig(vec2 p,vec2 m){float r=length(p),th=atan(p.y,p.x);float s=cos(m.x*3.14159*r)*.55+cos(th*m.y)*cos(m.x*4.4*r-.6)*smoothstep(0.,.35,r);float q=cos(m.x*2.6*p.x)*cos(m.y*2.1*p.y)-cos(m.y*2.1*p.x)*cos(m.x*2.6*p.y);return mix(s,q*.8,.42);}
float hgt(vec2 p){float r=length(p);float f=mix(fig(p,a.xy),fig(p,b.xy),b.z)*cos(t*mix(9.,2.4,a.w))*.35+mix(fig(p,a.xy),fig(p,b.xy),b.z)*.65;
 return f*a.z*smoothstep(1.,.80,r)*mix(1.,.62,a.w)+.05*sin(r*16.-t*3.)*level*smoothstep(1.,.7,r);}
void main(){vec2 p=(uv-.5)*size/min(size.x,size.y)*2.12;float r=length(p);float A=smoothstep(1.006,.994,r);
 if(r>1.12){o=vec4(0.);return;}float e=.006;float h=hgt(p);vec2 g=vec2(hgt(p+vec2(e,0))-hgt(p-vec2(e,0)),hgt(p+vec2(0,e))-hgt(p-vec2(0,e)))/(2.*e);
 g+=p/r*smoothstep(.93,1.,r)*3.;vec3 n=normalize(vec3(-g*mix(.30,.20,a.w),1.));vec3 R=reflect(vec3(0,0,-1),n);
 vec3 honey=mix(vec3(.96,.52,.05),vec3(.40,.13,.01),clamp(.5-h*.9,0.,1.));vec3 base=mix(tint*.13+vec3(.004,.006,.010),honey*.72,a.w);
 vec3 c=base+room(normalize(vec3(R.xy*1.25,R.z)))*mix(.92,.55,a.w)+tint*max(h,0.)*.30*(1.-a.w)+smoothstep(.93,.99,dot(n,normalize(vec3(-.34,.5,.8))))*mix(.8,1.1,a.w);
 if(b.w>.01){float bb=0.;for(int i=0;i<4;i++){float s=5.+float(i)*4.;vec2 q=p*s+vec2(sin(t+float(i)),-t*(1.2+float(i)*.5));vec2 id=floor(q);float k=h1(id+float(i)*13.);if(k>.62){vec2 f=fract(q)-.5-(vec2(h1(id+2.),h1(id+4.))-.5)*.4;float L=length(f),z=.10+.22*k*fract(k*7.);bb+=smoothstep(.05,.0,abs(L-z))*.55+smoothstep(.07,.02,length(f+z*.42))*.8;}}c+=bb*b.w*(.6+tint);}
 float rim=smoothstep(.02,.0,abs(r-1.01));o=vec4(c*A+rim*vec3(.35),max(A,rim*.5));}`;

const CELLS = `
vec4 cell(vec2 p){vec2 n=floor(p),f=fract(p);float d1=9.,d2=9.;vec2 id=vec2(0.);for(int j=-1;j<=1;j++)for(int i=-1;i<=1;i++){vec2 g=vec2(i,j);vec2 q=g+vec2(h1(n+g),h1(n+g+17.))-f;float d=dot(q,q);if(d<d1){d2=d1;d1=d;id=n+g;}else if(d<d2)d2=d;}return vec4(sqrt(d1),sqrt(d2),id);}
`;

/** Ice. a: how frozen 0..1. Ferns of frost grow in from the edges, and melt back the same way. */
export const ICE = CELLS + `
float fern(vec2 p,float s,out float spine){vec4 v=cell(p*s);vec2 c=v.zw+vec2(h1(v.zw),h1(v.zw+17.));vec2 q=p*s-c;float an=h1(v.zw+5.)*6.283;vec2 d=vec2(cos(an),sin(an));float along=dot(q,d),side=abs(dot(q,vec2(-d.y,d.x)));
 spine=smoothstep(.035,.0,side-.012)*smoothstep(.72,.1,abs(along));float barb=pow(.5+.5*sin((side*1.15+along)*46.+ns(q*9.)*2.),5.)*smoothstep(.62,.02,side);float fine=pow(.5+.5*sin((side*1.5-along)*118.),4.)*smoothstep(.4,.0,side)*.5;
 return max(spine,max(barb,fine))*smoothstep(.0,.10,v.y-v.x);}
void main(){if(a.x<.002){o=vec4(0.);return;}float as=size.x/size.y;vec2 p=uv*vec2(as,1.);vec2 e=min(uv,1.-uv)*vec2(as,1.)*2./min(as,1.);float ed=min(e.x,e.y);
 float n=fb(p*4.),s1,s2;vec2 w=p+.03*vec2(fb(p*7.)-.5,fb(p*7.+4.)-.5);float f1=fern(w,5.,s1),f2=fern(w+3.3,11.,s2);
 float grow=a.x*1.5-ed*1.15-(n-.5)*.75-.12;float k=smoothstep(0.,.42,grow),tip=smoothstep(-.10,.06,grow);
 float f=max(f1*tip,f2*k*.75);float fog=k*(.20+.34*n);float al=clamp(fog+f*(.30+.55*k),0.,.94);
 vec3 c=mix(vec3(.66,.82,.95),vec3(1.),clamp(f*.9+k*.25,0.,1.));vec2 g=p*150.;vec2 id=floor(g);float r=h1(id);if(r>.985){float L=length(fract(g)-.5);al=max(al,k*smoothstep(.34,.0,L)*(.5+.5*sin(t*2.4+r*900.)));}
 o=vec4(c*al,al);}`;

/** The bottom of a sunlit pool. a: depth 0..1, how much it moves. For the light theme. */
export const POOL = CELLS + `
float light(vec2 p,float s){vec2 w=p+.10*vec2(fb(p*2.+t*.11),fb(p*2.+5.-t*.09));vec4 v=cell(w*s+vec2(t*.10,-t*.07)),u=cell(w*s*1.7-vec2(t*.13,t*.05));return pow(1.-clamp(v.y-v.x,0.,1.),9.)*.8+pow(1.-clamp(u.y-u.x,0.,1.),10.)*.5;}
void main(){float as=size.x/size.y;vec2 p=uv*vec2(as,1.);float c=light(p,4.2);vec2 tile=abs(fract((p+.012*vec2(fb(p*6.+t*.2),fb(p*6.+3.+t*.2)))*7.)-.5);float grout=smoothstep(.485,.497,max(tile.x,tile.y));
 vec3 b=mix(vec3(.60,.90,.95),vec3(.27,.70,.84),clamp(a.x+(1.-uv.y)*.25,0.,1.));b=mix(b,b*.86,grout*(1.-a.x));b+=vec3(1.,.98,.90)*c*.46*(1.-a.x*.45);b=mix(b,tint*.4+.6,.12);o=vec4(b,1.);}`;

/** Light on a wet surface, laid over the words. drops: x, y (px from top left), age, strength. */
export const SHEEN = `
uniform vec4 drop[12];
void main(){vec2 p=vec2(uv.x,1.-uv.y)*size;vec2 g=vec2(0.);float c=0.;for(int i=0;i<12;i++){float s=drop[i].w;if(s<.002)continue;vec2 d=p-drop[i].xy;float L=length(d)+.001,w=(L-drop[i].z*520.)/34.;if(abs(w)>4.)continue;float e=exp(-w*w*.55)*exp(-drop[i].z*1.7)*s/(1.+L*.0032);float k=e*cos(w*3.1);g+=d/L*k;c+=e*max(0.,cos(w*3.1+.9));}
 float L=length(g);vec3 n=normalize(vec3(g*1.7,1.));float sp=smoothstep(.72,1.,dot(n,normalize(vec3(-.45,-.62,.64))));float sh=smoothstep(.1,.9,dot(n.xy,vec2(.5,.7)));
 float al=clamp(sp*.85*min(1.,L*5.)+c*.10,0.,.8);o=vec4(mix(vec3(1.),tint+.45,.25)*al,al+sh*.18*min(1.,L*3.));}`;
