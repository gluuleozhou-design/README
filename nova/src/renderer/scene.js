'use strict';
// The living backdrop: black hole, planet, starfield and the light spilling off
// the window frame, all drawn by one fragment shader on a transparent canvas.
//
// It only animates while NOVA is the focused window. In the background (i.e.
// while you are in a game) it holds its last frame and costs nothing.
(function () {
  const MARGIN = 40; // room around the frame for the glow
  const FRAME = [ // outline in frame-local px, clockwise
    [60, 0], [978, 0], [1005, 28], [1005, 594], [978, 620], [30, 620],
    [6, 596], [6, 125], [0, 116], [0, 45], [38, 21], [60, 0],
  ];
  const N = FRAME.length - 1;

  const VERT = 'attribute vec2 a;void main(){gl_Position=vec4(a,0.,1.);}';
  const FRAG = `
precision highp float;
uniform vec2 uRes; uniform float uScale, uTime, uSpin, uRun, uBoot, uPulse;
uniform vec2 uPoly[${N}]; uniform vec2 uLook;

float hash(vec2 p){ p=fract(p*vec2(123.34,456.21)); p+=dot(p,p+45.32); return fract(p.x*p.y); }
float hash3(vec3 p){ p=fract(p*.1031); p+=dot(p,p.zyx+31.32); return fract((p.x+p.y)*p.z); }
float noise(vec3 p){
  vec3 i=floor(p), f=fract(p); f=f*f*(3.-2.*f);
  return mix(mix(mix(hash3(i),hash3(i+vec3(1,0,0)),f.x),mix(hash3(i+vec3(0,1,0)),hash3(i+vec3(1,1,0)),f.x),f.y),
             mix(mix(hash3(i+vec3(0,0,1)),hash3(i+vec3(1,0,1)),f.x),mix(hash3(i+vec3(0,1,1)),hash3(i+vec3(1,1,1)),f.x),f.y),f.z);
}
float fbm(vec3 p){ float a=.5,s=0.; for(int i=0;i<5;i++){ s+=a*noise(p); p=p*2.03+7.1; a*=.5; } return s; }

float polyDist(vec2 p){
  float d=1e9, s=1.;
  for(int i=0;i<${N};i++){
    vec2 a=uPoly[i]; vec2 b=(i==${N - 1})?uPoly[0]:uPoly[i+1];
    vec2 e=b-a, w=p-a; vec2 r=w-e*clamp(dot(w,e)/dot(e,e),0.,1.);
    d=min(d,dot(r,r));
    bvec3 c=bvec3(p.y>=a.y,p.y<b.y,e.x*w.y>e.y*w.x);
    if(all(c)||all(not(c))) s=-s;
  }
  return s*sqrt(d);
}

// Light that has collected on the frame at fixed spots.
float spot(vec2 p, vec2 c, vec2 r, float k){ vec2 q=(p-c)/r; return k*exp(-dot(q,q)); }
float edgeHeat(vec2 p){
  float h=0.;
  h+=spot(p,vec2(222,0),vec2(90,40),1.35);
  h+=spot(p,vec2(992,14),vec2(46,40),.85);
  h+=spot(p,vec2(4,190),vec2(40,56),1.05);
  h+=spot(p,vec2(10,36),vec2(34,30),.8);
  h+=spot(p,vec2(1005,345),vec2(40,66),.95);
  h+=spot(p,vec2(648,620),vec2(96,40),1.15);
  h+=spot(p,vec2(34,618),vec2(44,34),1.0);
  h+=spot(p,vec2(992,606),vec2(40,34),.7);
  // two glints that keep travelling around the frame
  float a=atan(p.y-310.,(p.x-502.)*.62)/6.28318;
  float g1=fract(a-uSpin*.022)-.5, g2=fract(a-uSpin*.022+.5)-.5;
  h+=(.45+uRun*.9)*(exp(-g1*g1*900.)+.7*exp(-g2*g2*900.));
  return h;
}

float flare(vec2 q, float s){
  vec2 a=abs(q)/s; float r=length(q)/s;
  return exp(-r*2.2)*1.6 + .55*exp(-a.y*4.5)*exp(-a.x*.42) + .75*exp(-a.x*4.5)*exp(-a.y*.36);
}

vec3 stars(vec2 p){
  vec3 c=vec3(0);
  for(int k=0;k<2;k++){
    float s=k==0?26.:47.; vec2 g=p/s, id=floor(g); float h=hash(id+float(k)*17.3);
    if(h>.42){
      vec2 o=vec2(hash(id+3.1),hash(id+9.7))*.8+.1; float d=length((g-o)*s);
      float tw=.65+.35*sin(uTime*(.6+h*2.)+h*80.);
      c+=vec3(.86,.86,1.)*exp(-d*d*(k==0?3.2:1.7))*tw*(k==0?1.8:3.4)*(h-.3)*(h-.3)*2.2;
    }
  }
  return c;
}

const vec2 BH=vec2(122.,68.); const float R=27.;

// Silky filaments of the accretion disk. The disk plane is squashed far from
// the hole but bends back to a circle near it, which reads as lensed light.
float line(float n, float w){ float x=(n-.5)/w; return exp(-x*x); }
float strands(vec2 q, float spin){
  float d=length(q);
  float flat_=mix(1.,.33,smoothstep(R*1.02,R*2.5,d));
  vec2 e=vec2(q.x,q.y/flat_); float re=length(e); float th=atan(e.y,e.x);
  float k=re/R, dens=0.;
  for(int L=0;L<2;L++){
    float ph=fract(spin*.045+float(L)*.5);
    float w=1.-abs(ph*2.-1.);
    float t=th-(ph-.5)*6.*pow(1./max(k,.8),1.5)-.9*log(max(k,.5));
    vec2 u=vec2(cos(t),sin(t)); float o=float(L)*13.7;
    float wob=(noise(vec3(u*.75,re*.018+o))-.5)*46.*smoothstep(.95,2.8,k);
    float r2=re+wob;
    float a=line(noise(vec3(u*.8,r2*.17+o)),.075);
    float b=line(noise(vec3(u*1.0+4.,r2*.30+o)),.085);
    float c=line(noise(vec3(u*1.2+8.,r2*.52+o)),.11);
    float big=noise(vec3(u*.9+9.,r2*.07+o));
    dens+=w*(a*1.05+b*.62+c*.34+.13)*(.18+1.9*big*big);
  }
  float body=exp(-max(re-R,0.)/(R*1.25))*1.25+.42*smoothstep(R*3.9,R*1.4,re);
  return dens*body*smoothstep(R*3.9,R*2.6,re)*smoothstep(R*.95,R*1.08,d);
}

// Individual light paths looping around the hole: nested, slightly mis-tilted
// ellipses that all squeeze past its poles, each with light running along it.
float loops(vec2 q, float spin){
  float s=0.;
  for(int i=0;i<30;i++){
    float f=float(i)/29., h=hash(vec2(float(i),3.7)), g=hash(vec2(float(i),8.1));
    float a=R*(1.12+2.05*f+.12*h), b=R*(1.04+.30*f*(.6+.8*g)+.05*h);
    float tl=(h-.5)*.42*(1.-.55*f); float c=cos(tl), n=sin(tl);
    vec2 v=vec2(c*q.x-n*q.y,n*q.x+c*q.y)-vec2((g-.5)*R*.22*f,0.);
    vec2 m=v/vec2(a,b); float l=length(m);
    float dist=abs(l-1.)*l/max(length(m/vec2(a,b)),1e-4);
    if(dist>9.) continue;
    float th=atan(m.y,m.x), om=1.5*pow(R/a,1.2);
    float run=.5+.5*cos(th-spin*om+h*40.); float run2=.5+.5*cos(th*2.-spin*om*1.3+g*30.);
    float lum=.16+.95*run*run+.35*run2*run2*run2;
    lum*=(1.05-.62*f)*(.55+.9*g);
    s+=lum*(exp(-dist*dist*2.6)+.26*exp(-dist/2.1));
  }
  return s;
}

vec3 blackHole(vec2 p, inout float dark){
  vec2 q=p-BH-uLook*2.; float d=length(q);
  vec3 c=vec3(0); if(p.y>150.||p.x>520.) return c;
  // polar light shafts
  vec2 dj=vec2(.848,-.53); float al=dot(q,dj), pr=dot(q,vec2(dj.y,-dj.x));
  float w=5.+abs(al)*.24; float rays=.55+.75*noise(vec3(pr/w*5.,al*.006,uTime*.10));
  float jet=exp(-pr*pr/(w*w))*exp(-abs(al)/(al>0.?150.:105.))*rays*smoothstep(R*.9,R*1.6,d)*smoothstep(150.,96.,p.y);
  c+=vec3(.50,.46,.86)*jet*(.85+uRun*.55);
  if(d<R*4.4){
    float ca=cos(.17), sa=sin(.17); vec2 r=vec2(ca*q.x-sa*q.y,sa*q.x+ca*q.y);
    float s=strands(r,uSpin)*.30+loops(r,uSpin)*.50;
    float beam=1.+.35*sin(atan(q.y,q.x)+.6);
    c+=mix(vec3(.62,.60,.92),vec3(1.,.99,1.),clamp(s*.75,0.,1.))*s*beam*(1.+uRun*.45);
  }
  float o=max(d-R,0.); float lit=1.+.30*sin(atan(q.y,q.x)-.7);
  c+=vec3(.97,.96,1.)*exp(-o/2.2)*1.25*lit+vec3(.74,.72,1.)*exp(-o/11.)*.42*lit+vec3(.42,.38,.80)*exp(-o/46.)*.16;
  dark=smoothstep(R-1.2,R+.4,d);
  return c*dark;
}

const vec2 PC=vec2(-147.6,970.6); const float PR=575.;
vec3 planet(vec2 p, inout float dark){
  vec2 q=(p-PC); float r=length(q); vec3 c=vec3(0);
  float fade=smoothstep(300.,400.,p.y); if(fade<=0.) return c;
  vec2 n2=q/r; float lit=pow(clamp(dot(n2,normalize(vec2(.54,-.84))),0.,1.),34.);
  float o=r-PR;
  if(o>0.){
    c+=vec3(.66,.65,.92)*(exp(-o/2.2)*.75+exp(-o/12.)*.26+exp(-o/52.)*.12*fade)*(.18+lit);
    return c;
  }
  dark=0.;
  vec2 u=q/PR; float z=sqrt(max(0.,1.-dot(u,u))); vec3 s=vec3(u,z);
  float t=uTime*.0035; float ct=cos(t), st=sin(t); s.xz=mat2(ct,-st,st,ct)*s.xz;
  // clouds stretched along the direction of rotation
  vec3 w=vec3(dot(s,vec3(.84,.54,0.))*13.,dot(s,vec3(-.54,.84,0.))*46.,s.z*30.);
  float warp=fbm(w*.6+3.); float f=fbm(w+warp*2.4); float fine=fbm(w*3.1+f*3.);
  float soft=smoothstep(-2.,-26.,o); fine=mix(.6,fine,soft); f=mix(.58,f,.35+.65*soft);
  float cl=smoothstep(.36,.82,f)*.62+smoothstep(.42,.78,fine)*.5;
  float rim=exp(o/8.)*.95+exp(o/30.)*.40+exp(o/95.)*.085;
  c+=vec3(.80,.80,.95)*rim*(.12+lit*1.05)*(.34+cl*.80);
  c+=vec3(.95,.95,1.)*exp(o/1.6)*(.12+lit*.95);
  c+=vec3(.10,.10,.14)*cl*exp(o/90.)*.22;
  return c;
}

void main(){
  vec2 p=vec2(gl_FragCoord.x,uRes.y-gl_FragCoord.y)/uScale-${MARGIN}.;
  float d=polyDist(p);
  float boot=smoothstep(0.,1.,uBoot);
  float heat=edgeHeat(p)*boot;
  float ad=abs(d);
  vec3 cool=vec3(.80,.79,.98), vio=vec3(.55,.52,.92);
  vec3 glow=mix(cool,vec3(1),clamp(heat*.6,0.,1.))*smoothstep(1.35,.35,ad)*(.40+heat*1.1);
  glow+=vio*exp(-ad/3.)*(.08+heat*.55)+vio*exp(-ad/12.)*(.026+heat*.26)*(d<0.?.62:1.);
  glow+=vio*exp(-ad/38.)*heat*.11*smoothstep(40.,16.,max(d,0.));
  glow*=.35+.65*boot;

  vec3 col=vec3(0); float inside=smoothstep(.7,-.7,d);
  if(d<1.){
    float dark=1.;
    vec3 bh=blackHole(p,dark);
    float pd=1.; vec3 pl=planet(p,pd);
    float neb=fbm(vec3(p*.006,uTime*.012));
    vec3 bg=vec3(.010,.010,.015)+vec3(.050,.046,.085)*smoothstep(.45,.95,neb)*smoothstep(230.,20.,p.y);
    vec3 st=stars(p+uLook*3.);
    st+=vec3(.95,.95,1.)*(flare(p-vec2(477,33)-uLook*4.,2.5)+flare(p-vec2(694,90)-uLook*4.,2.1)*.9
      +flare(p-vec2(851,24)-uLook*4.,2.6)*.95+flare(p-vec2(223,375)-uLook*5.,2.6)+flare(p-vec2(159,401)-uLook*5.,1.9)*.85
      +flare(p-vec2(433,66)-uLook*3.,1.3)*.7)*(.8+.2*sin(uTime*1.3+p.x*.02));
    // the far arc and the glass pane in the header
    if(p.y<126.){
      vec2 aq=p-vec2(869.6,529.5); float ao=length(aq)-520.85;
      float pane=(p.x-879.)*124.+p.y*119.; float left=smoothstep(60.,-60.,pane);
      float hot=exp(-pow((p.x-632.)/88.,2.));
      float vis=smoothstep(540.,600.,p.x)*smoothstep(870.,700.,p.x);
      col+=vec3(.90,.90,1.)*exp(-ao*ao*1.1)*(vis*.34+hot*.95)*left;
      col+=vec3(.55,.53,.85)*exp(-abs(ao)/9.)*(hot*.30+vis*.05)*left;
      col+=vec3(.105,.105,.140)*left*smoothstep(8.,-90.,ao)*smoothstep(560.,860.,p.x)*(.65+.5*neb);
      col+=vec3(.55,.55,.68)*exp(-pow(pane/(172.*.75),2.))*.55;
    }
    col+=bg*dark+st*dark*pd+bh+pl;
    // shockwave when clicking starts or stops
    float wr=uPulse*820.; float wd=length(p-BH)-wr;
    col+=vec3(.58,.54,1.)*(exp(-abs(wd)/16.)*.5+exp(-abs(wd)/70.)*.18)*exp(-uPulse*2.3)*step(uPulse,3.)*dark;
    col*=boot;
  }
  col=1.-exp(-(col+glow*inside)*1.35);

  col+=(hash(gl_FragCoord.xy+fract(uTime))-.5)/200.;
  vec3 out_=1.-exp(-glow*1.35);
  float oa=clamp(max(out_.r,max(out_.g,out_.b)),0.,1.);
  gl_FragColor=mix(vec4(out_,oa),vec4(max(col,0.),1.),inside);
}`;

  const canvas = document.getElementById('scene');
  const api = { setRunning() {}, pulse() {}, step() {}, ok: false };
  window.NovaScene = api;

  const gl = canvas.getContext('webgl', { alpha: true, premultipliedAlpha: true, antialias: false, powerPreference: 'low-power' });
  if (!gl) return; // the pre-rendered backdrop underneath stays visible

  function shader(type, src) {
    const s = gl.createShader(type);
    gl.shaderSource(s, src);
    gl.compileShader(s);
    if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s));
    return s;
  }

  let U;
  function build() {
    const prog = gl.createProgram();
    gl.attachShader(prog, shader(gl.VERTEX_SHADER, VERT));
    gl.attachShader(prog, shader(gl.FRAGMENT_SHADER, FRAG));
    gl.linkProgram(prog);
    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(prog));
    gl.useProgram(prog);
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0);
    gl.bindAttribLocation(prog, 0, 'a');
    gl.vertexAttribPointer(gl.getAttribLocation(prog, 'a'), 2, gl.FLOAT, false, 0, 0);
    U = {};
    for (const n of ['uRes', 'uScale', 'uTime', 'uSpin', 'uRun', 'uBoot', 'uPulse', 'uLook']) U[n] = gl.getUniformLocation(prog, n);
    gl.uniform2fv(gl.getUniformLocation(prog, 'uPoly'), new Float32Array(FRAME.slice(0, N).flat()));
  }
  try { build(); } catch (err) { console.error('[nova] scene:', err.message); return; }

  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const state = { time: 20, spin: 6, run: 0, runTarget: 0, boot: reduce ? 1 : 0, pulse: 9, look: [0, 0], lookTarget: [0, 0] };
  let quality = 1;

  function draw() {
    const scale = Math.min(2, window.devicePixelRatio || 1) * quality;
    const w = Math.round(canvas.clientWidth * scale);
    const h = Math.round(canvas.clientHeight * scale);
    if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; }
    gl.viewport(0, 0, w, h);
    gl.uniform2f(U.uRes, w, h);
    gl.uniform1f(U.uScale, w / canvas.clientWidth);
    gl.uniform1f(U.uTime, state.time);
    gl.uniform1f(U.uSpin, state.spin);
    gl.uniform1f(U.uRun, state.run);
    gl.uniform1f(U.uBoot, state.boot);
    gl.uniform1f(U.uPulse, state.pulse);
    gl.uniform2f(U.uLook, state.look[0], state.look[1]);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
  }

  function advance(dt) {
    state.time += dt;
    state.run += (state.runTarget - state.run) * Math.min(1, dt * 3);
    state.spin += dt * (1 + state.run * 4.5);
    state.boot = Math.min(1, state.boot + dt / 1.1);
    state.pulse += dt;
    for (let i = 0; i < 2; i++) state.look[i] += (state.lookTarget[i] - state.look[i]) * Math.min(1, dt * 4);
  }

  // ~30 fps is plenty for slow motion. If the machine cannot keep up (no GPU),
  // drop resolution, then stop animating altogether.
  const FRAME_MS = 1000 / 30;
  let last = 0, slow = 0, frozen = reduce, raf = 0;
  function settled() { return state.boot >= 1 && state.pulse > 2 && Math.abs(state.run - state.runTarget) < 0.02; }
  function loop(t) {
    raf = 0;
    const active = document.hasFocus() && !document.hidden && !frozen;
    if (!active && settled()) return; // resumed by wake()
    raf = requestAnimationFrame(loop);
    if (t - last < FRAME_MS - 4) return;
    const dt = Math.min(0.1, (t - last) / 1000);
    const lag = t - last;
    last = t;
    advance(dt);
    draw();
    if (lag > 70 && lag < 1000) slow++; else slow = Math.max(0, slow - 0.5);
    if (slow > 12) {
      slow = 0;
      if (quality > 0.6) quality = 0.6; else frozen = true;
    }
  }
  function wake() { if (!raf) { last = performance.now(); raf = requestAnimationFrame(loop); } }

  window.addEventListener('focus', wake);
  document.addEventListener('visibilitychange', wake);
  window.addEventListener('mousemove', (e) => {
    state.lookTarget = [(e.clientX / window.innerWidth - 0.5) * -2, (e.clientY / window.innerHeight - 0.5) * -2];
  });
  canvas.addEventListener('webglcontextlost', (e) => { e.preventDefault(); cancelAnimationFrame(raf); raf = 1; });
  canvas.addEventListener('webglcontextrestored', () => { try { build(); raf = 0; wake(); } catch (_) { /* keep backdrop */ } });

  api.ok = true;
  api.setRunning = (on) => {
    if (state.runTarget === (on ? 1 : 0)) return;
    state.runTarget = on ? 1 : 0;
    state.pulse = 0;
    wake();
  };
  /** Render one exact moment (used by the screenshot and backdrop tooling). */
  api.step = (o) => { cancelAnimationFrame(raf); raf = 1; Object.assign(state, o); draw(); };
  document.body.classList.add('scene-on');
  draw();
  wake();
})();
