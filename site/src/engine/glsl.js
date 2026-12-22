// Shaders of the 3D city. Every surface asks `zoneAt` which world it is in, so a world spreads over the streets as a wave.
// World numbers follow worlds.json: 0 tactical, 1 street, 2 frontier, 3 neon, 4 blockworld, 5 retro, 6 fantasy, 7 ashlands,
// 8 inkblade, 9 deeporbit, 10 blacktide, 11 plain.
export const COMMON = /* glsl */`
precision highp float; precision highp int; precision highp sampler2D;
uniform sampler2D uPal; uniform int uBase; uniform vec4 uWave[4]; uniform float uTime; uniform vec3 uCam; uniform vec2 uPlayer; uniform float uHead; uniform vec2 uGateAt; uniform vec4 uClear[2];
#define LAND 0
#define WATER 1
#define PARK 2
#define BLD 3
#define MINOR 4
#define MAJOR 5
#define HWY 6
#define CASING 7
#define ROUTE 8
#define RCASE 9
#define PLAYER 10
#define LABEL 11
#define TOP 12
#define FOG 13
#define ACCENT 14
#define SPARK 15
#define SUN 16
#define P_A 17
#define P_B 18
vec4 pal4(int i,int w){return texelFetch(uPal,ivec2(i,w),0);}
vec3 pal(int i,int w){return pal4(i,w).rgb;}
float h11(float p){p=fract(p*.1031);p*=p+33.33;p*=p+p;return fract(p);}
float h21(vec2 p){vec3 q=fract(vec3(p.xyx)*.1031);q+=dot(q,q.yzx+33.33);return fract((q.x+q.y)*q.z);}
float vn(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h21(i),h21(i+vec2(1,0)),f.x),mix(h21(i+vec2(0,1)),h21(i+vec2(1,1)),f.x),f.y);}
float fbm(vec2 p){float a=.5,s=0.;for(int i=0;i<4;i++){s+=a*vn(p);p=p*2.03+17.1;a*=.5;}return s;}
struct Zone{int id;int prev;float ins;float pre;};
float front(vec4 w,vec2 p){
  int id=int(w.w+.5);vec2 q=p;float n=0.;
  if(id==4||id==5)q=(floor(p/20.)+.5)*20.;
  else if(id==2||id==6||id==7||id==8||id==10){n=(vn(p*.018)-.3)*46.+vn(p*.12)*8.;if(id==8)n*=1.7;}
  return w.z-distance(q,w.xy)-n;
}
Zone zoneAt(vec2 p){
  Zone z;z.id=uBase;z.prev=uBase;z.ins=1e5;z.pre=1e5;
  for(int i=0;i<4;i++){vec4 w=uWave[i];if(w.z<=0.)continue;float d=w.z>9e4?1e5:front(w,p);
    if(d>0.){z.prev=z.id;z.id=int(w.w+.5);z.ins=d;z.pre=1e5;}else z.pre=min(z.pre,-d);}
  return z;
}
// How far things have grown after the front went over them: squashed just before, overshooting just after.
float grown(Zone z){float x=clamp(z.ins/190.,0.,4.);float up=1.-.94*exp(-5.2*x)*cos(9.5*x);return up*mix(.12,1.,smoothstep(0.,70.,z.pre));}
// The city bows where words stand or the camera flies: x, z, radius, how much.
float bow(vec2 p){float k=1.;for(int i=0;i<2;i++){vec4 c=uClear[i];if(c.w>0.)k*=mix(1.,smoothstep(.55,1.,distance(p,c.xy)/c.z)*.97+.03,c.w);}return k;}
vec3 frontGlow(Zone z,vec3 c){float e=exp(-z.ins*.075)*step(z.ins,9e4);return c+pal(SPARK,z.id)*e*2.2;}
vec3 fogged(vec3 c,int id,vec3 p){float d=distance(p,uCam);float k=1.-exp(-pow(d*.00042*pal4(P_B,id).y,1.6));
  if(id==8)k=max(k,.55*exp(-max(p.y,0.)*.09)*smoothstep(40.,420.,d));
  if(id==7)k=max(k,.35*exp(-max(p.y,0.)*.05)*smoothstep(20.,300.,d));
  return mix(c,pal(FOG,id),clamp(k,0.,1.));}
`;

export const GROUND_V = /* glsl */`${COMMON}
in vec3 position;uniform mat4 projectionMatrix,viewMatrix;out vec2 vP;
void main(){vP=position.xz;gl_Position=projectionMatrix*viewMatrix*vec4(position,1.);}`;

// uKind 0 ground, 1 park, 2 water
export const GROUND_F = /* glsl */`${COMMON}
uniform int uKind;in vec2 vP;out vec4 o;
float grid(vec2 p,float s,float w){vec2 g=abs(fract(p/s-.5)-.5)*s;vec2 f=fwidth(p)*1.2;vec2 l=1.-smoothstep(vec2(w),vec2(w)+f,g);return max(l.x,l.y)*clamp(1.-max(f.x,f.y)/s*3.,0.,1.);}
void main(){
  vec2 p=vP;Zone z=zoneAt(p);int id=z.id;vec3 c=pal(uKind==0?LAND:uKind==1?PARK:WATER,id);vec3 ink=pal(LABEL,id);
  float far=clamp(1.-distance(p,uCam.xz)/900.,0.,1.);
  if(uKind==2){float w=vn(p*.08+vec2(uTime*.25,uTime*.1))+vn(p*.21-vec2(uTime*.2,0.));c*=.86+.22*w;c+=pal(HWY,id)*smoothstep(1.52,1.7,w)*.25*far;}
  if(id==0){c+=pal(HWY,0)*(grid(p,100.,.45)*.30+grid(p,20.,.12)*.10*far);
    vec2 d=p-uPlayer;float r=length(d),a=atan(d.y,d.x);float s=fract((a+uTime*1.1)/6.2831);c+=pal(HWY,0)*pow(s,9.)*.30*smoothstep(900.,60.,r);
    float ring=abs(fract(r/150.)-.5)*150.;c+=pal(HWY,0)*(smoothstep(1.4,.4,abs(ring-75.)))*.16*far;}
  else if(id==1){c*=.92+.16*vn(p*.05);c+=vec3(1.,.45,.2)*.018*fbm(p*.01);}
  else if(id==2||id==6||id==10){float f=fbm(p*.03);c*=.90+.2*f;c=mix(c,ink,.05*step(.62,vn(p*vec2(.9,.12))));
    if(id==10&&uKind==0){vec2 k=p-vec2(-900.,900.);float a=atan(k.y,k.x)/6.2831*32.;float l=abs(fract(a)-.5);c=mix(c,pal(HWY,10),.30*smoothstep(.5-fwidth(a)*1.5,.5,l)*step(fwidth(a),.2));}
    if(uKind==1){float t=step(.72,vn(p*.35));c=mix(c,ink,.13*t);}}
  else if(id==3){c+=pal(MAJOR,3)*grid(p,40.,.18)*.35*far;c+=pal(SPARK,3)*.05*fbm(p*.012);}
  else if(id==4){vec2 q=floor(p/1.5);float n=h21(q),m=h21(floor(p/12.));c*=.84+.26*n+.10*m;if(uKind==0)c=mix(c,c*vec3(.86,.93,.8),step(.86,h21(floor(p/6.))));}
  else if(id==5){vec2 q=floor(p/6.);c+=pal(MAJOR,5)*.20*step(.93,h21(q));if(uKind==1)c*=.85+.4*step(.5,fract((q.x+q.y)*.5));}
  else if(id==7){float f=fbm(p*.02),g=fbm(p*.11+4.);c*=.70+.75*f;c+=pal(HWY,7)*.09*smoothstep(.5,.8,g);float k=abs(vn(p*.06)-.5);c*=.72+.28*smoothstep(.0,.03,k);}
  else if(id==8){float f=fbm(p*.006+3.);c*=1.03-.16*smoothstep(.45,.8,f);c*=.975+.05*vn(p*vec2(1.4,.2));if(uKind==1)c=mix(c,vec3(.16,.17,.16),.18*smoothstep(.35,.75,fbm(p*.03)));if(uKind==2)c=mix(c,vec3(.12),.25*smoothstep(.5,.52,fract(p.y*.05+vn(p*.03))));}
  else if(id==9){c+=pal(HWY,9)*(grid(p,60.,.10)*.16);vec2 q=floor(p/30.);vec2 s=(vec2(h21(q),h21(q+7.))-.5)*20.;float d=length(p-(q+.5)*30.-s);c+=pal(LABEL,9)*exp(-d*1.8)*step(.72,h21(q+3.))*1.6*far;}
  else if(id==11){c*=.98+.03*vn(p*.05);}
  c=frontGlow(z,c);o=vec4(fogged(c,id,vec3(p.x,0.,p.y)),1.);
}`;

export const ROAD_V = /* glsl */`${COMMON}
in vec4 aP;in vec4 aN;uniform mat4 projectionMatrix,viewMatrix;uniform float uGrow;out vec2 vP;out vec3 vS;out float vK;
// aP: x,z,side,along  aN: nx,nz,half width,class
void main(){float w=aN.z+uGrow*(aN.w>1.5?1.:.4);vec2 p=aP.xy+aN.xy*w;vP=p;vS=vec3(aP.z,aP.w,w);vK=aN.w;gl_Position=projectionMatrix*viewMatrix*vec4(p.x,0.,p.y,1.);}`;
export const ROAD_F = /* glsl */`${COMMON}
in vec2 vP;in vec3 vS;in float vK;uniform float uGrow;out vec4 o;
void main(){Zone z=zoneAt(vP);int id=z.id;int k=int(vK+.5);float m=abs(vS.x)*vS.z;
  vec3 c=pal(k>=5?HWY:k>=3?MAJOR:MINOR,id);float a=1.;
  if(uGrow>0.){c=k>=3?pal(CASING,id):mix(pal(CASING,id),pal(LAND,id),.45);if(id==3){c=pal(HWY,3)*(k>=3?.9:.22);}if(id==9)c=pal(HWY,9)*.7;if(id==8)c=pal(LAND,8);}
  else{
    if(id==3)c=mix(vec3(.004,.007,.02),pal(MAJOR,3),k>=3?.10:.16);
    if(id==9)c=pal(LAND,9)*1.5;
    float mid=1.-smoothstep(.12,.12+fwidth(m)*1.2,m);float dash=step(.5,fract(vS.y/9.));
    if(id==0)c*=.55;
    if(id==1)c*=.42+.1*vn(vP*.4);
    if(k>=3&&(id==1||id==5||id==4||id==0||id==9))c=mix(c,id==1?vec3(.95,.72,.25):id==0?pal(LAND,0):pal(LABEL,id),mid*dash*(id==4?.5:.8));
    if(id==4)c*=.86+.28*h21(floor(vP/1.5));
    if(id==7){float h=vn(vP*.35)*.6+vn(vP*.09)*.6;c*=.45+.75*h;if(k>=3&&mid*dash>.5)c=mix(c,pal(ROUTE,7),.35);}
    if(id==8){float e=vn(vec2(vS.y*.05,vS.x*5.))*.6+vn(vP*.5)*.4;c=mix(vec3(.02),c,.42);a=smoothstep(.16,.5,e+.25*(1.-abs(vS.x)));if(k<3)a*=.45;}
    if(id==2||id==6||id==10)c*=.92+.14*vn(vP*.3);
  }
  c=frontGlow(z,c);o=vec4(fogged(c,id,vec3(vP.x,0.,vP.y)),a);
}`;

export const BLD_V = /* glsl */`${COMMON}
in vec4 aP;in vec4 aC;uniform mat4 projectionMatrix,viewMatrix;
out vec3 vW;out vec4 vU;flat out int vI;flat out vec4 vB;flat out float vIns;
// aP: x,ring,z,along  aC: cx,cz,height,seed. Rings: 0 foot, 1 top of the wall, 2 ridge.
void main(){
  Zone z=zoneAt(aC.xy);vec4 A=pal4(P_A,z.id);
  float g=grown(z)*bow(aC.xy);float H=aC.z*A.x*(.86+.3*aC.w);
  if(z.id==4)H=max(3.,floor(H/3.+.5)*3.);if(z.id==5)H=max(4.,floor(H/4.+.5)*4.);
  if(z.id==3&&aC.z>16.)H*=1.+aC.w*.8;
  bool pitched=A.z<.99;float y=0.;vec2 d=aP.xz-aC.xy;float L=length(d)+1e-3;
  if(aP.y>.5){d-=d/L*clamp(L*(1.-A.y),-2.6,3.);y=pitched?H*A.w:H;
    if(aP.y>1.5&&pitched){L=length(d)+1e-3;float in2=min(L*(1.-A.z),11.);d-=d/L*in2;y=H*A.w+min(H*(1.-A.w),2.+in2*1.5);}
    if(z.id==7){float n=h21(floor(aP.xz*2.)+aC.w*9.);y=aP.y>1.5?H*.42:H*mix(.45,1.05,n*n);}
    if(z.id==8&&aP.y<1.5)y-=.5;
  }
  vec3 w=vec3(aC.x+d.x,y*g,aC.y+d.y);
  vW=w;vU=vec4(aP.w,y,aP.y,H);vI=z.id;vB=aC;vIns=z.ins;
  gl_Position=projectionMatrix*viewMatrix*vec4(w,1.);
}`;
export const BLD_F = /* glsl */`${COMMON}
in vec3 vW;in vec4 vU;flat in int vI;flat in vec4 vB;flat in float vIns;out vec4 o;
void main(){
  int id=vI;vec3 n=normalize(cross(dFdx(vW),dFdy(vW)));if(dot(n,uCam-vW)<0.)n=-n;
  bool flatR=n.y>.9;bool roof=vU.z>1.02&&n.y>.12;float y=vU.y,u=vU.x,s=vB.w;
  vec3 L=normalize(id==1||id==7?vec3(-.86,.30,.42):vec3(-.55,.72,.42));
  float d=max(dot(n,L),0.),amb=pal4(P_B,id).x;
  vec3 b=pal(BLD,id);vec3 lab=pal(LABEL,id);vec3 c;
  float hz=clamp(vW.y/max(vU.w,1.),0.,1.);
  float px=fwidth(u)+fwidth(y);float near=clamp(1.-px*.55,0.,1.);
  c=b*mix(vec3(amb),pal(SUN,id)*1.18,d)*(flatR?1.12:1.);
  vec2 cell=vec2(u/3.2,y/3.4);vec2 ci=floor(cell),cf=fract(cell);
  float win=step(.22,cf.x)*step(cf.x,.78)*step(.28,cf.y)*step(cf.y,.80)*step(3.,y)*step(y,vU.w-1.)*(roof||flatR?0.:1.);
  float lit=h21(ci+s*91.);
  if(id==0){c=b*.75+pal(HWY,0)*(.05+.10*hz);if(!flatR){float q=min(fract(y/4.),1.-fract(y/4.))*2.;c+=pal(HWY,0)*(1.-smoothstep(.05,.05+fwidth(y)*.5,q))*.20*near;}
    c+=pal(SPARK,0)*.35*smoothstep(3.,0.,abs(vW.y-mod(uTime*34.+s*60.,150.)));}
  else if(id==1){c=mix(c,b*vec3(.55,.5,.95),.35*(1.-d));c+=vec3(1.,.42,.16)*d*.34*(.3+.7*hz);
    vec3 w=mix(vec3(1.,.62,.25),vec3(.75,.85,1.),step(.86,h11(s*77.+ci.y)));c=mix(c,c*.55,win*near);c+=w*win*step(.56,lit)*(.35+.9*h21(ci+2.))*mix(.35,1.,near);}
  else if(id==2){c=mix(b*1.12,b*.62,roof&&!flatR?.45:0.)*mix(.80,1.12,d);float h=step(.55,fract((vW.x+vW.y*1.6+vW.z)*.45));c=mix(c,lab,.34*h*step(.55,1.-d)*near*(flatR?0.:1.));c=mix(c,lab*.9,.5*win*step(.35,lit)*near);}
  else if(id==3){c=vec3(.006,.008,.024)+b*.20*hz;vec3 w=mix(vec3(.0,.75,1.),vec3(1.,.10,.75),step(.62,h11(s*31.)));w=mix(w,vec3(1.,.75,.35),step(.9,h21(ci*3.1+s)));
    c+=w*win*step(.50,lit)*(.18+pow(h21(ci+9.),3.))*mix(.5,1.,near);float ad=step(.80,s)*smoothstep(.40,.42,hz)*smoothstep(.72,.70,hz)*step(.5,fract(u/11.));c+=w*ad*.5*(.7+.3*sin(uTime*5.+s*40.+vW.y*.7))*(flatR?0.:1.);
    if(flatR)c+=b*.35;}
  else if(id==4){vec2 q=flatR?floor(vW.xz/.75):floor(vec2(u,y)/.75);float r=h21(q+s*17.);vec3 k=s<.34?vec3(.36,.22,.11):s<.62?vec3(.30,.30,.31):s<.82?vec3(.52,.16,.10):vec3(.62,.58,.46);
    vec2 bb=(flatR?vW.xz:vec2(u,y))/3.;float gr=step(.06,fract(bb.x))*step(.06,fract(bb.y));c=k*(.72+.42*r)*mix(.72,1.,gr)*mix(.62,1.15,d);if(flatR)c=mix(c,pal(LAND,4)*(.8+.3*r)*1.05,step(.5,h11(s*5.)));
    c=mix(c,vec3(1.,.75,.3)*.95,win*step(.6,lit)*step(.3,near));c=mix(c,vec3(.12,.2,.28),win*step(lit,.6));}
  else if(id==5){float t=d>.55?1.55:d>.12?1.0:.62;c=b*t;if(flatR)c=b*1.9;vec3 w=lit>.66?pal(HWY,5):lit>.5?pal(ROUTE,5):b*.5;c=mix(c,w,win*step(.42,lit)*.95);}
  else if(id==6){vec3 rf=mix(pal(ROUTE,6),vec3(.42,.16,.12),step(.72,s));c=b*mix(.78,1.14,d);if(roof&&!flatR)c=rf*mix(.55,1.35,d);c=mix(c,vec3(.95,.66,.22),.75*win*step(.55,lit)*near);}
  else if(id==7){float st=fbm(vec2(u*.35+s*40.,y*.16)),dr=vn(vec2(u*1.7,y*.08+s*9.));c*=.55+.8*st;c=mix(c,pal(HWY,7)*.42*mix(.5,1.2,d),smoothstep(.45,.8,dr)*.6);c*=.45+.55*smoothstep(0.,14.,y);c=mix(c,vec3(.012,.01,.008),win*step(.2,lit)*mix(.45,.9,near));}
  else if(id==8){float w=vn(vec2(u*.5+s*50.,y*.35)),v=fbm(vec2(u*.1+s*9.,y*.05));vec3 k=pal(LAND,8);float dk=(1.-d)*.42*smoothstep(-.1,.9,hz)*(.6+.8*v);c=mix(k,vec3(.05,.05,.055),clamp(dk,0.,1.));
    if(roof&&!flatR)c=mix(vec3(.045,.045,.05),vec3(.20,.20,.205),d*.9+.35*w);c=mix(c,k,.85*smoothstep(7.,0.,vW.y));c=mix(c,vec3(.72,.10,.06),step(.93,s)*(roof&&!flatR?.75:0.));}
  else if(id==9){c=b*(.25+.75*d)+pal(HWY,9)*.03;vec2 q=abs(fract(vec2(u,y)/7.)-.5);float l=smoothstep(.47,.495,max(q.x,q.y));c+=pal(HWY,9)*l*.16*near*(flatR?0.:1.);c+=(lit>.8?pal(ROUTE,9):pal(LABEL,9))*win*step(.72,lit)*1.1*mix(.3,1.,near);}
  else if(id==10){c=b*mix(.80,1.12,d);if(roof&&!flatR)c=mix(vec3(.36,.15,.09),vec3(.10,.25,.27),step(.6,s))*mix(.7,1.35,d);c=mix(c,lab,.42*win*step(.4,lit)*near);}
  else{c=b*mix(.80,1.04,d);if(flatR)c=b*1.02;}
  c*=mix(.62,1.,smoothstep(0.,9.,vW.y)*.5+.5);
  Zone z;z.id=id;z.ins=vIns;c=frontGlow(z,c);
  o=vec4(fogged(c,id,vW),1.);
}`;

export const TREE_V = /* glsl */`${COMMON}
in vec3 position;in vec3 aT;uniform mat4 projectionMatrix,viewMatrix;out vec3 vN;out vec3 vW;flat out int vI;flat out vec2 vC;
void main(){Zone z=zoneAt(aT.xy);int id=z.id;float g=grown(z)*bow(aT.xy);vec3 p=position;float s=h21(aT.xy);vec3 n=normalize(p);float k=aT.z;
  float a=s*6.28;mat2 R=mat2(cos(a),sin(a),-sin(a),cos(a));
  if(id==4){p=clamp(p*1.7,-1.,1.);p.xz*=.95;}else if(id==5){p.xz*=1.-.45*(p.y+1.);p*=1.15;}
  else if(id==6){p.xz*=(1.-.46*(p.y+1.));p.y*=1.7;p.xz=R*p.xz;}
  else if(id==7){p.xz*=.16+.5*step(.3,p.y)*h21(position.xz*9.+s);p.y*=1.1;p.xz=R*p.xz;}
  else if(id==3){p.xz*=(1.-.49*(p.y+1.));p.y*=1.5;}
  else if(id==9){p*=.34;p.y+=.8+.5*sin(uTime+s*20.);}
  else if(id==8){p.y*=.62;p.x*=1.35;p.xz=R*p.xz;p+=.25*(vn(position.xz*3.+s*20.)-.5);}
  else p.xz=R*p.xz;
  vec3 w=vec3(aT.x,0.,aT.y)+vec3(p.x*3.6,p.y*3.5+4.2,p.z*3.6)*k*vec3(1.,g,1.)*smoothstep(0.,.3,g);
  vN=n;vW=w;vI=id;vC=vec2(z.ins,s);gl_Position=projectionMatrix*viewMatrix*vec4(w,1.);}`;
export const TREE_F = /* glsl */`${COMMON}
in vec3 vN;in vec3 vW;flat in int vI;flat in vec2 vC;out vec4 o;
void main(){int id=vI;vec3 n=normalize(cross(dFdx(vW),dFdy(vW)));if(dot(n,uCam-vW)<0.)n=-n;n=normalize(mix(n,vN,(id==4||id==5||id==3)?0.:.55));
  vec3 L=normalize(id==1||id==7?vec3(-.86,.34,.42):vec3(-.55,.72,.42));float d=clamp(dot(n,L)*.6+.4,0.,1.);vec3 p=pal(PARK,id),c;float s=vC.y;
  c=p*mix(pal4(P_B,id).x*.7,1.35,d)*(.85+.3*s);
  if(id==0)c=p*(.5+1.1*d)+pal(HWY,0)*.05;
  if(id==1)c=p*(.45+.8*d)+vec3(1.,.4,.12)*.16*pow(d,3.);
  if(id==2)c=mix(pal(LABEL,2),p,.45+.6*d);
  if(id==3)c=p*.3+vec3(0.,.55,.42)*(.05+.35*pow(d,2.));
  if(id==4){vec3 q=floor(vW/.75);c=vec3(.13,.34,.08)*(.7+.6*h21(q.xz+q.y*7.))*mix(.7,1.2,d);}
  if(id==5)c=(d>.6?vec3(.10,.45,.42):vec3(.05,.24,.30));
  if(id==6)c=mix(vec3(.16,.22,.12),vec3(.55,.60,.30),d);
  if(id==7)c=vec3(.10,.075,.05)*(.5+d);
  if(id==8)c=mix(vec3(.05),vec3(.42),d*d);
  if(id==9)c=mix(pal(HWY,9),pal(LABEL,9),s)*.9;
  if(id==10)c=mix(vec3(.12,.20,.15),vec3(.40,.52,.34),d);
  Zone z;z.id=id;z.ins=vC.x;c=frontGlow(z,c);o=vec4(fogged(c,id,vW),1.);}`;

export const ROUTE_V = /* glsl */`${COMMON}
in vec4 aP;in vec2 aN;uniform mat4 projectionMatrix,viewMatrix;uniform float uWide;out vec2 vP;out vec2 vS;
void main(){vec2 p=aP.xy+aN*uWide;vP=p;vS=vec2(aP.z,aP.w);gl_Position=projectionMatrix*viewMatrix*vec4(p.x,.35,p.y,1.);}`;
export const ROUTE_F = /* glsl */`${COMMON}
in vec2 vP;in vec2 vS;uniform float uDraw,uWide;out vec4 o;
void main(){Zone z=zoneAt(vP);int id=z.id;float m=abs(vS.x),s=vS.y;vec3 c=pal(ROUTE,id);float w=fwidth(vS.x)*1.2;float body=.62;
  if(s>uDraw)discard;float a=1.-smoothstep(1.-w,1.,m);vec3 k=pal(RCASE,id);
  bool done=s<uHead;float f=fract((s-uTime*26.)/26.);float chev=smoothstep(.10,.0,abs(f-.5+.22*(m/body))-.06);
  if(id==2||id==10){float q=s/(id==2?9.:16.);if(id==2){vec2 e=vec2((fract(q)-.5)*9.,vS.x*uWide);a=1.-smoothstep(2.6,3.0,length(e));}else a=step(fract(q),.62)*(1.-smoothstep(.5,.5+w,m));k=c;}
  else if(id==8){float e=vn(vec2(s*.09,vS.x*4.))*.7+vn(vP*.6)*.4;a=smoothstep(.18,.42,e+.55*(1.-m*1.15));k=c;}
  else if(id==4||id==5){float q=floor(s/4.);a*=step(m,.8);k=mix(c,vec3(0.),.55);c*=.85+.3*step(.5,fract(q*.5));}
  c=mix(c,k,smoothstep(body,body+w,m));
  if(id!=2&&id!=10&&id!=8&&m<body)c=mix(c,vec3(1.),chev*.42);
  float hdr=(id==0||id==1||id==5)?1.45:1.02;if(id==3||id==9)hdr=2.0;c*=hdr;
  if(done){a*=.28;c=mix(c,pal(LAND,id),.4);}
  c+=pal(SPARK,id)*exp(-abs(s-uDraw)*.05)*1.5*step(uDraw,9e4);
  c=frontGlow(z,c);o=vec4(fogged(c,id,vec3(vP.x,0.,vP.y)),a);}`;

export const LABEL_V = /* glsl */`${COMMON}
in vec4 aP;in vec2 aQ;in vec2 aUv;uniform mat4 projectionMatrix,viewMatrix;uniform vec2 uRight;out vec2 vP;out vec2 vUv;
// aP: x,z,offset along,offset across  aQ: street direction. The name turns so it is never upside down.
void main(){vec2 d=aQ;if(dot(d,uRight)<0.)d=-d;vec2 p=aP.xy+d*aP.z+vec2(-d.y,d.x)*aP.w;vP=p;vUv=aUv;gl_Position=projectionMatrix*viewMatrix*vec4(p.x,.4,p.y,1.);}`;
export const LABEL_F = /* glsl */`${COMMON}
uniform sampler2D uTex;in vec2 vP;in vec2 vUv;out vec4 o;
void main(){Zone z=zoneAt(vP);vec2 t=texture(uTex,vUv).rg;vec3 c=mix(pal(LAND,z.id)*.8,pal(LABEL,z.id),t.r);float a=max(t.r,t.g*.75)*smoothstep(900.,350.,distance(vP,uCam.xz))*smoothstep(18.,60.,distance(vP,uCam.xz))*smoothstep(8.,60.,z.ins);o=vec4(c,a);}`;

export const BADGE_V = /* glsl */`${COMMON}
in vec3 position;in vec4 aB;uniform mat4 projectionMatrix,viewMatrix;uniform float uBadge;out vec2 vQ;flat out ivec2 vI;
// aB: x,z,icon,seed
void main(){Zone z=zoneAt(aB.xy);float g=grown(z)*step(.5,bow(aB.xy));vec4 c=viewMatrix*vec4(aB.x,(9.+aB.w*7.)*g+1.2*sin(uTime*1.6+aB.w*30.),aB.y,1.);float dist=-c.z;float s=min(5.2,max(2.7,dist*.020))*g*uBadge*smoothstep(620.,420.,dist);c.xy+=position.xy*s;vQ=position.xy;vI=ivec2(z.id,int(aB.z+.5));gl_Position=projectionMatrix*c;}`;
export const BADGE_F = /* glsl */`${COMMON}
uniform sampler2D uIcons;in vec2 vQ;flat in ivec2 vI;out vec4 o;
float shape(vec2 p,int s){if(s==0)return length(p)-.86;if(s==1){p=abs(p);return max(p.x*.866+p.y*.5,p.y)-.80;}if(s==2)return (abs(p.x)+abs(p.y))*.80-.80;if(s==3){vec2 q=abs(p)-.62;return length(max(q,0.))+min(max(q.x,q.y),0.)-.14;}p=(floor(p*7.)+.5)/7.;vec2 q=abs(p);return max(max(q.x,q.y)-.82,(q.x+q.y)-1.35);}
void main(){int id=vI.x;int sh=int(pal4(P_B,id).z+.5);float d=shape(vQ,sh);float w=fwidth(vQ.x)*1.5;if(d>w)discard;
  vec2 t=vQ*.78+.5;float ic=texture(uIcons,(vec2(float(vI.y%4),float(vI.y/4))+vec2(t.x,1.-t.y))/4.).a*step(max(abs(vQ.x),abs(vQ.y)),.62);
  int g=vI.y%4;vec3 bg=g==0?pal(ACCENT,id):g==1?mix(pal(HWY,id),pal(LABEL,id),.35):g==2?pal(ROUTE,id):mix(pal(ACCENT,id),pal(LABEL,id),.45);
  vec3 dk=pal(LAND,id);const vec3 Y=vec3(.21,.71,.07);float lum=dot(bg,Y);vec3 fg=abs(lum-dot(dk,Y))>.12?dk:(lum>.3?vec3(.01):vec3(1.));if(id==11){bg=pal(LABEL,11);fg=vec3(1.);}
  vec3 c=mix(bg,fg,ic);c=mix(c,dk,smoothstep(-.12-w,-.12,d));o=vec4(c,1.);}`;

export const SOLID_V = /* glsl */`${COMMON}
in vec3 position;uniform mat4 projectionMatrix,viewMatrix,modelMatrix;out vec3 vW;out vec3 vL;void main(){vL=position;vec4 w=modelMatrix*vec4(position,1.);vW=w.xyz;gl_Position=projectionMatrix*viewMatrix*w;}`;
export const ARROW_F = /* glsl */`${COMMON}
in vec3 vW;in vec3 vL;uniform vec3 uCol,uRim;uniform float uLit;out vec4 o;
void main(){vec3 n=normalize(cross(dFdx(vW),dFdy(vW)));vec3 v=normalize(uCam-vW);if(dot(n,v)<0.)n=-n;float top=smoothstep(.6,.95,n.y);
  float d=max(dot(n,normalize(vec3(-.4,.8,.45))),0.);float f=pow(1.-max(dot(n,v),0.),3.);vec3 c=mix(uRim*.75,uCol*(.62+.75*d),top);c+=uCol*f*.6;o=vec4(c*uLit,1.);}`;
export const CONE_F = /* glsl */`${COMMON}
in vec3 vW;in vec3 vL;uniform vec3 uCol;uniform float uAmt;out vec4 o;
void main(){float r=length(vL.xz);float a=atan(vL.x,-vL.z);float k=smoothstep(.52,.0,abs(a))*smoothstep(1.,.12,r);o=vec4(uCol*1.3,k*.55*uAmt);}`;
export const GATE_F = /* glsl */`${COMMON}
in vec3 vW;in vec3 vL;out vec4 o;
void main(){Zone z=zoneAt(uGateAt);int id=z.id;vec3 n=normalize(cross(dFdx(vW),dFdy(vW)));if(dot(n,uCam-vW)<0.)n=-n;
  vec3 L=normalize(vec3(-.75,.55,.30));float d=max(dot(n,L),0.),amb=pal4(P_B,id).x;vec3 b=mix(pal(BLD,id),vec3(.80,.62,.42),(id==11||id==0||id==3||id==9)?0.:.55);
  if(id==5)b=pal(HWY,5);if(id==8)b=vec3(.55,.53,.5);if(id==1)b=vec3(.72,.45,.30);if(id==4)b=vec3(.80,.68,.42);if(id==6)b=vec3(.92,.80,.55);
  vec3 c=b*mix(vec3(amb)*.75,pal(SUN,id)*1.25,d);vec2 q=abs(n.x)>abs(n.z)?vL.zy:vL.xy;
  float j=step(.05,fract(q.y/1.6))*step(.04,fract(q.x/3.2+.5*floor(q.y/1.6)));if(id==4)j=step(.06,fract(q.y/1.5))*step(.06,fract(q.x/1.5));c*=mix(.86,1.,j);
  if(id==0||id==3||id==9)c=pal(BLD,id)*(.5+d)+pal(id==3?ROUTE:HWY,id)*(.10+(1.-j)*.55);
  if(id==5)c=b*(d>.5?1.:d>.1?.55:.3)*mix(.8,1.,j);
  if(id==8)c=mix(vec3(.06),vec3(.93,.91,.86),clamp(.25+d*.75+.25*(fbm(q*.4)-.5),0.,1.));
  c*=.72+.28*smoothstep(0.,16.,vW.y);c=frontGlow(z,c);o=vec4(fogged(c,id,vW),1.);}`;

export const FULL_V = /* glsl */`precision highp float;in vec3 position;out vec2 vUv;void main(){vUv=position.xy*.5+.5;gl_Position=vec4(position.xy,0.,1.);}`;
export const DOWN_F = /* glsl */`precision highp float;uniform sampler2D uTex;uniform vec2 uPx;uniform float uKnee;in vec2 vUv;out vec4 o;
void main(){vec3 c=texture(uTex,vUv).rgb*4.;c+=texture(uTex,vUv+uPx*vec2(-1,-1)).rgb+texture(uTex,vUv+uPx*vec2(1,-1)).rgb+texture(uTex,vUv+uPx*vec2(-1,1)).rgb+texture(uTex,vUv+uPx*vec2(1,1)).rgb;c/=8.;
  if(uKnee>0.){float l=max(c.r,max(c.g,c.b));c*=smoothstep(uKnee,uKnee+.8,l);c=min(c,vec3(6.));}o=vec4(c,1.);}`;
export const UP_F = /* glsl */`precision highp float;uniform sampler2D uTex;uniform vec2 uPx;uniform float uAmt;in vec2 vUv;out vec4 o;
void main(){vec3 c=vec3(0.);for(int x=-1;x<=1;x++)for(int y=-1;y<=1;y++){float w=float((2-abs(x))*(2-abs(y)));c+=texture(uTex,vUv+vec2(x,y)*uPx).rgb*w;}o=vec4(c/16.*uAmt,1.);}`;

export const POST_F = /* glsl */`${COMMON}
uniform sampler2D uTex,uDepth,uBloom;uniform mat4 uInvVP;uniform vec2 uRes;uniform vec2 uNF;uniform float uScale,uShock,uFade;in vec2 vUv;out vec4 o;
float lin(float d){float z=d*2.-1.;return 2.*uNF.x*uNF.y/(uNF.y+uNF.x-z*(uNF.y-uNF.x));}
vec3 wpos(vec2 uv,float d){vec4 p=uInvVP*vec4(uv*2.-1.,d*2.-1.,1.);return p.xyz/p.w;}
vec3 sky(vec3 r,int id){
  float e=max(r.y,0.);vec3 a=pal(FOG,id),b=pal(TOP,id);vec3 c=mix(a,b,1.-exp(-e*(id==1?5.5:4.)));float az=atan(r.x,-r.z);
  if(id==1){c=mix(c,vec3(.55,.16,.30),.55*smoothstep(.0,.16,e)*smoothstep(.5,.16,e));vec3 s=normalize(vec3(-.8,.10,-.6));float d=dot(r,s);c+=vec3(1.,.55,.25)*(pow(max(d,0.),60.)*.7+smoothstep(.9975,.998,d)*1.6);c*=.93+.14*fbm(vec2(az*3.,e*22.));}
  if(id==0){float l=min(fract(e*22.),1.-fract(e*22.));c+=pal(HWY,0)*.09*smoothstep(.06,.0,l)*smoothstep(.7,.0,e);float m=abs(fract(az*36./6.2831)-.5);c+=pal(HWY,0)*.12*smoothstep(.49,.5,m)*smoothstep(.12,.02,e);}
  if(id==3||id==9){vec2 q=vec2(az*140.,e*140.);vec2 i=floor(q);float h=h21(i);float s=smoothstep(.35,.0,length(fract(q)-.5-.3*(vec2(h21(i+3.),h21(i+5.))-.5)));c+=vec3(.8,.9,1.)*s*step(id==9?.90:.965,h)*(.7+.3*sin(uTime*2.+h*90.));}
  if(id==9){vec3 pc=normalize(vec3(.55,.30,-.80));float d=acos(clamp(dot(r,pc),-1.,1.));float R=.30;float k=smoothstep(R,R-.004,d);vec3 nn=normalize(r-pc*dot(r,pc)+1e-5);float lt=smoothstep(-.2,1.,dot(nn,normalize(vec3(-.6,.7,.1)))*(d/R));float bnd=fbm(vec2(r.y*26.+vn(r.xz*9.),1.));c=mix(c,mix(vec3(.05,.04,.12),mix(vec3(.55,.32,.42),vec3(.9,.6,.45),bnd),lt),k);c+=vec3(1.,.55,.4)*.5*exp(-abs(d-R)*60.)*lt;
    c+=vec3(.20,.10,.34)*pow(fbm(vec2(az*1.6,e*3.)+3.),2.)*1.1*(1.-k);}
  if(id==4){vec2 q=floor(r.xz/(e+.06)*7.+vec2(uTime*.12,0.));c=mix(c,vec3(.95),step(.63,vn(q*.42))*smoothstep(.05,.14,e)*.85);vec2 s=vec2(az+.7,e-.42);if(max(abs(s.x),abs(s.y))<.07)c=vec3(1.,.95,.6)*1.3;}
  if(id==5){float b1=floor(e*14.)/14.;c=mix(a,b,clamp(b1*2.6,0.,1.));vec2 q=floor(vec2(az*40.,e*40.));c+=vec3(1.,.9,.6)*step(.975,h21(q))*step(.12,e)*(step(.5,fract(uTime*.7+h21(q+1.))));}
  if(id==2||id==6||id==10||id==8){float f=fbm(vec2(az*2.4+uTime*.004,e*7.));c=mix(c,c*(id==8?.80:.90),smoothstep(.45,.75,f)*(id==8?.8:.6));}
  if(id==6){float d=dot(r,normalize(vec3(.35,.34,-.86)));c=mix(c,vec3(1.,.90,.62),smoothstep(.985,.987,d)*.8);}
  if(id==8){float d=dot(r,normalize(vec3(.42,.24,-.87)));float n=vn(vec2(az*40.,e*40.))*.004;c=mix(c,vec3(.72,.07,.04),smoothstep(.982+n,.9835+n,d)*.95);
    float m=.05+.10*fbm(vec2(az*2.2,1.))+.03*vn(vec2(az*14.,2.));c=mix(c,mix(vec3(.45),a,smoothstep(-.02,m,e)),.55*smoothstep(m,m-.006,e));}
  if(id==2){float m=.035+.09*floor(fbm(vec2(az*1.7+2.,4.))*7.)/7.+.008*vn(vec2(az*40.,1.));c=mix(c,vec3(.72,.40,.22),.60*smoothstep(m,m-.004,e));}
  if(id==7){float s=dot(r,normalize(vec3(-.8,.16,-.6)));c+=vec3(1.,.62,.25)*pow(max(s,0.),14.)*.35;c*=.80+.45*fbm(vec2(az*3.-uTime*.05,e*9.));}
  if(id==10){float m=.02+.05*fbm(vec2(az*3.+9.,2.));c=mix(c,vec3(.20,.42,.42),.6*smoothstep(m,m-.004,e));}
  return c;}
void main(){
  vec2 uv=vUv;vec2 px=1./uRes;
  float d0=texture(uDepth,uv).r;vec3 ray=normalize(wpos(uv,1.)-uCam);
  bool air=d0>=.99999;vec3 wp=air?uCam+vec3(ray.x,0.,ray.z)/max(length(ray.xz),.02)*(2100.+max(ray.y,0.)*2600.):wpos(uv,d0);
  Zone z=zoneAt(wp.xz);int id=z.id;
  if(id==5){float k=max(1.,floor(5.*uScale));uv=(floor(uv*uRes/k)+.5)*k/uRes;d0=texture(uDepth,uv).r;air=d0>=.99999;ray=normalize(wpos(uv,1.)-uCam);}
  vec2 cdir=uv-.5;vec3 c;
  if(uShock>0.){float s=uShock*.012;c=vec3(texture(uTex,uv-cdir*s).r,texture(uTex,uv).g,texture(uTex,uv+cdir*s).b);}else c=texture(uTex,uv).rgb;
  if(air){c=sky(ray,id);c=frontGlow(z,c);}
  float es=pal4(TOP,id).a;
  if(es>.02){
    float t=max(1.,1.35*uScale);float c0=1./lin(d0);vec2 q=px*t;
    float xx=1./lin(texture(uDepth,uv+vec2(q.x,0)).r)+1./lin(texture(uDepth,uv-vec2(q.x,0)).r)-2.*c0;
    float yy=1./lin(texture(uDepth,uv+vec2(0,q.y)).r)+1./lin(texture(uDepth,uv-vec2(0,q.y)).r)-2.*c0;
    float ds=lin(d0);float l=max(abs(xx),abs(yy))/c0;float e=smoothstep(.004,.03,l/(1.+ds*.0025))*es*(air?0.:smoothstep(1900.,250.,ds));
    float gl=pal4(FOG,id).a;vec3 ink=id==8?vec3(.02):id==2?vec3(.13,.06,.02):pal(LABEL,id);
    if(gl>.5)c+=(id==3?mix(pal(HWY,3),pal(ROUTE,3),step(.5,vn(wp.xz*.006))):pal(HWY,id))*e*(id==3?1.0:.85);else c=mix(c,ink,e*(id==8?.85:.72));
  }
  bool paper=id==2||id==6||id==8||id==10;
  c+=texture(uBloom,uv).rgb*(paper||id==11?.10:id==4?.12:.62);
  vec2 v=vUv-.5;
  if(paper){vec2 g=vUv*uRes/uScale;float f=vn(g*.55)*.5+vn(g*vec2(.09,1.3))*.3+vn(g*vec2(1.2,.07))*.2;c*=.955+.09*f;c*=1.-(id==8?.10:.34)*smoothstep(.25,.95,dot(v,v)*2.4);}
  else c*=1.-(id==11?.06:.42)*smoothstep(.12,.95,dot(v,v)*1.9);
  if(id==5)c*=.90+.14*step(.5,fract(vUv.y*uRes.y/uScale/5.));
  if(id==0)c*=.955+.045*sin(vUv.y*uRes.y/uScale*1.4);
  o=vec4(max(c,0.)*uFade,1.);
}`;
export const OUT_F = /* glsl */`precision highp float;uniform sampler2D uTex;uniform float uGrain,uTime,uGain;in vec2 vUv;out vec4 o;
float h(vec2 p){vec3 q=fract(vec3(p.xyx)*.1031);q+=dot(q,q.yzx+33.33);return fract((q.x+q.y)*q.z);}
void main(){vec3 c=texture(uTex,vUv).rgb*uGain;vec3 k=vec3(.82);c=mix(c,k+(1.-k)*(1.-exp(-(c-k)/(1.-k))),step(k,c));c=mix(c*12.92,1.055*pow(max(c,1e-5),vec3(1./2.4))-.055,step(.0031308,c));c+=(h(gl_FragCoord.xy+fract(uTime)*917.)-.5)*uGrain;o=vec4(c,1.);}`;
export const COPY_F = /* glsl */`precision highp float;uniform sampler2D uTex;uniform float uAmt;in vec2 vUv;out vec4 o;void main(){o=vec4(texture(uTex,vUv).rgb*uAmt,1.);}`;

// Letters standing in the city (sign.js). uWorld < 0: exists everywhere.
export const SIGN_V = /* glsl */`${COMMON}
in vec3 position;in vec2 uv;in float aL;uniform mat4 projectionMatrix,viewMatrix,modelMatrix;uniform float uDeep,uShow,uTall;out vec2 vT;out float vL;out vec3 vW;out vec3 vN;
void main(){vT=uv;vL=aL;vec3 q=position;q.y=q.y-(1.-uShow)*uTall*1.05;q.z-=aL*uDeep;vec4 w=modelMatrix*vec4(q,1.);vW=w.xyz;vN=normalize((modelMatrix*vec4(0.,0.,1.,0.)).xyz);gl_Position=projectionMatrix*viewMatrix*w;}`;
export const SIGN_F = /* glsl */`${COMMON}
uniform sampler2D uTex;uniform int uWorld;uniform float uFog;uniform vec2 uTexel;uniform vec4 uTint;in vec2 vT;in float vL;in vec3 vW;in vec3 vN;out vec4 o;
void main(){Zone z=zoneAt(vW.xz);int id=z.id;if(uWorld>=0&&uWorld!=id)discard;if(vW.y<.02)discard;
  float a=texture(uTex,vT).r;float f=max(fwidth(a),.02);a=clamp((a-.5)/f+.5,0.,1.);if(a<.02)discard;
  vec2 g=vec2(texture(uTex,vT+vec2(uTexel.x*3.,0.)).r-texture(uTex,vT-vec2(uTexel.x*3.,0.)).r,texture(uTex,vT+vec2(0.,uTexel.y*3.)).r-texture(uTex,vT-vec2(0.,uTexel.y*3.)).r);
  vec3 face=uTint.a>0.?uTint.rgb:pal(ROUTE,id);bool dark=id==0||id==1||id==3||id==5||id==7||id==9;vec3 c;
  if(id==11&&uTint.a<=0.)face=vec3(.30,.32,.34);
  if(vL<.01)c=face*(dark?1.25:1.)*(id==11?1.:.92+.16*clamp(vW.y/30.,0.,1.));
  else{float s=.5+.5*clamp(-g.y*.9-g.x*.45,-1.,1.);c=face*mix(.20,.62,s)*(1.-.35*vL);if(id==8||id==2||id==6||id==10)c=mix(face*.35,face*.75,s);}
  if(id==4){vec2 q=floor(vW.xy/1.2);c*=.88+.2*h21(q);}
  c=frontGlow(z,c);o=vec4(mix(c,fogged(c,id,vW),uFog),a);}`;

// The devices (device.js): body, screen and their soft shadow.
export const DEV_V = /* glsl */`precision highp float;in vec3 position;in vec3 normal;in vec2 uv;uniform mat4 projectionMatrix,modelViewMatrix;uniform mat3 normalMatrix;out vec3 vN;out vec3 vV;out vec2 vT;out vec3 vP;
void main(){vP=position;vT=uv;vN=normalMatrix*normal;vec4 p=modelViewMatrix*vec4(position,1.);vV=p.xyz;gl_Position=projectionMatrix*p;}`;
export const BODY_F = /* glsl */`precision highp float;uniform vec3 uGlow,uBase;uniform float uShine;in vec3 vN;in vec3 vV;in vec3 vP;out vec4 o;
void main(){vec3 n=normalize(vN),v=normalize(-vV);if(dot(n,v)<0.)n=-n;vec3 r=reflect(-v,n);
  float key=smoothstep(.35,.95,dot(r,normalize(vec3(-.5,.75,.5)))),fill=smoothstep(.55,.98,dot(r,normalize(vec3(.85,.1,.4)))),top=smoothstep(-.1,1.,r.y),f=pow(1.-max(dot(n,v),0.),4.);
  vec3 c=uBase*(.35+.65*max(dot(n,normalize(vec3(-.3,.6,.8))),0.))+vec3(.85,.9,1.)*(key*.55+top*.10+f*.35)*uShine+uGlow*(fill*.75+f*.55);o=vec4(c,1.);}`;
export const SCREEN_F = /* glsl */`precision highp float;uniform sampler2D uMapA,uLayA,uMapB,uLayB,uNoise;uniform float uMix,uAsp,uRad,uOn,uGlare;uniform vec2 uFrom;uniform vec3 uFront;in vec2 vT;in vec3 vN;in vec3 vV;out vec4 o;
vec3 lin(vec3 c){return mix(c/12.92,pow((c+.055)/1.055,vec3(2.4)),step(.04045,c));}
vec3 both(sampler2D m,sampler2D l,vec2 t){vec4 b=texture(l,t);return lin(mix(texture(m,t).rgb,b.rgb,b.a));}
float hh(vec2 p){vec3 q=fract(vec3(p.xyx)*.1031);q+=dot(q,q.yzx+33.33);return fract((q.x+q.y)*q.z);}
float vv(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(hh(i),hh(i+vec2(1,0)),f.x),mix(hh(i+vec2(0,1)),hh(i+vec2(1,1)),f.x),f.y);}
void main(){vec2 q=(vT-.5)*vec2(uAsp,1.);vec2 b=vec2(uAsp,1.)*.5-uRad;float d=length(max(abs(q)-b,0.))-uRad;float a=1.-smoothstep(-.0012,.0012,d);if(a<.01)discard;
  vec3 c=both(uMapA,uLayA,vT);
  if(uMix>0.){float r=distance(vT*vec2(uAsp,1.),uFrom*vec2(uAsp,1.))+.05*vv(vT*vec2(uAsp,1.)*14.);float e=uMix*1.15-r;if(e>0.){c=both(uMapB,uLayB,vT);}c+=uFront*(exp(-abs(e)*46.)*1.8)*step(.0001,uMix)*step(uMix,.9999);}
  c*=uOn;vec3 v=normalize(-vV),r=reflect(-v,normalize(vN));float g=smoothstep(.86,.99,dot(r,normalize(vec3(-.55,.62,.55))));c+=vec3(.8,.9,1.)*g*uGlare;c+=vec3(.5,.6,.7)*pow(1.-max(dot(normalize(vN),v),0.),5.)*.35;
  o=vec4(c*a,a);}`;
export const SHADE_F = /* glsl */`precision highp float;uniform float uAmt,uAsp;uniform vec3 uCol;in vec2 vT;out vec4 o;
void main(){vec2 q=(vT-.5)*2.;q=abs(q);vec2 b=vec2(.60,.70);float d=length(max(q-b,0.)*vec2(1.,1.25));float a=uAmt*pow(1.-smoothstep(0.,.42,d),2.);o=vec4(uCol*a,a);}`;
export const WORD_F = /* glsl */`precision highp float;uniform sampler2D uTex;uniform vec3 uCol;uniform float uAmt,uWipe;in vec2 vT;out vec4 o;
void main(){float a=texture(uTex,vT).r;float f=max(fwidth(a),.02);a=clamp((a-.5)/f+.5,0.,1.)*uAmt*step(vT.x,uWipe);o=vec4(uCol*a,a);}`;
export const LAYER_F = /* glsl */`precision highp float;uniform sampler2D uTex;in vec2 vUv;out vec4 o;void main(){o=texture(uTex,vUv);}`;
// Soft focus behind the devices: a wide blur, pulled a little towards the ground colour of the world.
export const SOFT_F = /* glsl */`precision highp float;uniform sampler2D uTex;uniform vec2 uPx;uniform float uAmt,uDim;uniform vec3 uTint;in vec2 vUv;out vec4 o;
void main(){vec3 c=vec3(0.);float w=0.;for(int x=-2;x<=2;x++)for(int y=-2;y<=2;y++){float k=(3.-abs(float(x)))*(3.-abs(float(y)));c+=texture(uTex,vUv+vec2(x,y)*uPx*.8).rgb*k;w+=k;}o=vec4(mix(c/w,uTint,uDim),uAmt);}`;
