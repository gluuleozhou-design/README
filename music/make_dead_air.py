"""Phonk/funk track built from real, royalty-free MusicRadar SampleRadar recordings.
usage: make_track2.py PACKS_DIR OUT.wav [STEM_DIR]     E minor, 130 BPM"""
import sys,glob,os,numpy as np,soundfile as sf,pyloudnorm as pyln
from scipy import signal
from scipy.ndimage import minimum_filter1d,uniform_filter1d
from pedalboard import (time_stretch,Pedalboard,Reverb,Compressor,HighpassFilter as HP,LowpassFilter as LP,
                        PeakFilter as PK,HighShelfFilter as HS,LowShelfFilter as LS,Delay)
PACKS,OUT=sys.argv[1:3]; STEMS=sys.argv[3] if len(sys.argv)>3 else None
SR=44100; BPM=130; S=60/BPM/4; BAR=16*S; NB=74; N=int((NB*BAR+3)*SR); rng=np.random.default_rng(3)
T=lambda b,s=0:b*BAR+s*S
_idx={}
for r,d,f in os.walk(PACKS):
    for x in f:
        if x.lower().endswith('.wav') and not x.startswith('._'): _idx.setdefault(x,os.path.join(r,x))
used=set()
def load(n):
    used.add(n); y,sr=sf.read(_idx[n],always_2d=True); y=y.T.astype(float)
    if y.shape[0]==1: y=np.vstack([y,y])
    if sr!=SR: y=signal.resample_poly(y,SR,sr,axis=1)
    return y[:2]
def trim(y,d=None,fo=.01):
    e=np.abs(y).max(0); i=int(np.argmax(e>e.max()*.02)); y=y[:,max(0,i-20):].copy()
    if d: y=y[:,:int(d*SR)]
    k=min(int(fo*SR),y.shape[1]//2); y[:,-k:]*=np.linspace(1,0,k); return y/np.abs(y).max()
def pitch(y,st):                       # classic sampler repitch
    r=2**(st/12); p=np.arange(0,y.shape[1]-2,r); return np.vstack([np.interp(p,np.arange(y.shape[1]),c) for c in y])
def loop(n,bpm,bars,st=0):             # stretch a live loop to 130, exact bar length
    y=load(n); L=int(round(bars*16*60/bpm/4*SR)); y=np.pad(y,((0,0),(0,max(0,L-y.shape[1]))))[:,:L]
    z=time_stretch(y.astype(np.float32),SR,BPM/bpm,st).astype(float); M=int(round(bars*BAR*SR)); z=np.pad(z,((0,0),(0,max(0,M-z.shape[1]))))[:,:M]
    k=200; z[:,-k:]*=np.linspace(1,0,k); return z/np.abs(z).max()
def sat(x,drive):                      # 4x oversampled so distortion stays warm, not aliased
    u=signal.resample_poly(x,4,1,axis=1); u=np.tanh(drive*u)/np.tanh(drive); return signal.resample_poly(u,1,4,axis=1)[:,:x.shape[1]]
def pb(x,*fx): return Pedalboard(list(fx))(x.astype(np.float32),SR).astype(float)
B={k:np.zeros((2,N)) for k in 'kick snare hat perc sub grit live cow cowhi gtrA gtrB organ horn beat fx'.split()}
def put(bus,y,t,g=1.,pan=0.):
    i=int(round(t*SR)); 
    if i<0: y=y[:,-i:]; i=0
    n=min(y.shape[1],N-i)
    if n>0: B[bus][:,i:i+n]+=g*y[:,:n]*np.array([[min(1,1-pan)],[min(1,1+pan)]])
def cut(y,s0,s1):                      # slice of a loop by 16th steps
    z=y[:,int(s0*S*SR):int(s1*S*SR)].copy(); k=130; z[:,:k]*=np.linspace(0,1,k); z[:,-k:]*=np.linspace(1,0,k); return z

# ---- the kit
KICK=trim(load('TReImag_FuzzPedals_Kick_05.wav'),.30,.08); KTOP=trim(load('Kick_02.wav'),.12,.05)
SN=trim(load('TReImag_FuzzPedals_Snare_01.wav')); CLP=trim(load('TReImag_KDFX_Clap_01.wav')); SCL=trim(load('Snare_Clap_Layer_03.wav'))
CH=trim(load('ClosedHat_01.wav')); OH=trim(load('OpenHat_03.wav'),.25,.12); RIM=trim(load('Rimshot_01.wav')); SHK=trim(load('Shaker_02.wav'))
COW=trim(load('E808_CB-03.wav')); BOOM=trim(load('808W_OneShot_D-06.wav')); CR=trim(load('Cymbal_06.wav')); CR2=trim(load('Crash 01.wav')) if 'Crash 01.wav' in _idx else CR
HORN=pitch(trim(load('Horn Stab 05.wav')),4); BLAST=trim(load('Blast 01.wav'),3.2,1.5); BLAST2=trim(load('Blast 08.wav'),2.2,1.); TOMS=[trim(load(f'TReImag_FuzzPedals_Tom_0{i}.wav')) for i in (1,2,3)]
CONGA=[loop(f'Conga_Loop{i}(130BPM).wav',130,1) for i in (35,37)]
BASS={k:loop(f'SF_TBass120P1{k}.wav',120,2,-.08) for k in('E-01','E-04','A-01')}
GA={k:loop(f'SF_GuitarA120P1{k}.wav',120,2,-.13) for k in('E-01','E-04','A-01')}; GB={k:loop(f'SF_GuitarB120P1{k}.wav',120,2,-.15) for k in('E-01','E-04','A-01')}
ORG={k:loop(f'SF_Organ120P1{k}.wav',120,2) for k in('E-01','A-01')}
BEAT=[loop(n,120,2) for n in('05(120BPM).wav','15(120BPM).wav')]

# ---- cowbell: lower partial of the real 808 bell is G#4+27c, tune that to the note
_c={}
def cow(b,s,m,v=1.,hi=False,d=1.):    # d: 1=ring, <1 choked so the pause is silent
    k=(m,d)
    if k not in _c: _c[k]=trim(pitch(COW,m-68-.27),.42*d,.035 if d<1 else .12)
    put('cow',_c[k],T(b,s),v); 
    if hi:
        if ('h',m,d) not in _c: _c['h',m,d]=trim(pitch(COW,m-68-.27+12),.3*d,.03)
        put('cowhi',_c['h',m,d],T(b,s),v)
E,F,G,A,Bn,D,Eh,Gh=64,65,67,69,71,62,76,79
# call ... PAUSE (steps 2-5: the 808 explodes) ... answer
M1=[(0,E),(1,E),(6,G),(7,E),(10,D),(12,E),(14,Bn-12)]
M2=[(0,E),(1,E),(6,G),(7,A),(10,G),(12,E),(13,D),(14,E)]
M3=[(0,Bn),(1,Bn),(6,A),(7,G),(10,A),(12,G),(14,E)]
M4=[(0,G),(1,G),(6,F),(7,E)]                       # then the whole band stops
M4b=[(0,Bn),(1,A),(6,G),(7,F),(8,E),(12,E),(13,F),(14,G),(15,Bn)]
VERSE=[M1,M2,M1,M4b,M1,M2,M3,M4]
fill8=lambda M,ped:M+[(s,ped) for s in(9,11,15) if s not in[x[0] for x in M]]
def melody(b0,bars,v=1.,hi=False,busy=False):
    for k in bars:
        M=VERSE[k%8]
        if busy and k%8!=7: M=fill8(M,E)
        on=sorted({x[0] for x in M})+[16]
        for s,m in M:
            gap=on[on.index(s)+1]-s; d=.27 if gap>=3 or s in(0,1) else min(1.,gap*S/.42)
            cow(b0+k-bars[0],s,m,v*(1. if s in(0,1,6,7,12) else .85)*(.6 if busy and s in(9,11,15) else 1),hi,d)

# ---- 808 from the real boom, pitch drawn as a curve (glides + impact dive)
def b808(b,s,ln,m,v=1.,frm=None,end=None,big=False):
    n=int(ln*S*SR); t=np.arange(n)/SR; st=np.full(n,m-28-.01)
    if frm is not None: st+=(frm-m)*np.exp(-t/.045)
    st+= (14 if big else 7)*np.exp(-t/(.022 if big else .012))
    if end is not None: x=np.clip((t/t[-1]-.55)/.45,0,1); st+=(end-m)*x**1.5
    p=np.cumsum(2**(st/12)); p=np.minimum(p,BOOM.shape[1]-2); y=np.vstack([np.interp(p,np.arange(BOOM.shape[1]),c) for c in BOOM])
    y*=np.exp(-t/(1.1 if big else .7)); a=40; k=min(int(.012*SR),n//3); y[:,:a]*=np.linspace(0,1,a); y[:,-k:]*=np.linspace(1,0,k)
    y=np.vstack([y.mean(0)]*2); put('sub',y,T(b,s),v); put('grit',y,T(b,s),v*(1.25 if big else .9))
KT=[]
def kick(b,s,v=1.): put('kick',KICK,T(b,s),v); put('kick',KTOP,T(b,s),.45*v); KT.append((T(b,s),v))
def snare(b,s,v=1.,clap=True):
    put('snare',SN,T(b,s),.8*v); put('snare',SCL,T(b,s),.6*v)
    if clap: put('snare',CLP,T(b,s),.55*v)
STOPS=[]
def drop(b0,n,var=0):
    for k in range(n):
        b=b0+k; q=k%8; last=q==7
        # low end follows the live bass player: E . . BOOM . . . A D B
        b808(b,0,1.7,28,.7)
        if not last:
            b808(b,4,4.9,28,1.5,end=(16 if q%2 else None),big=True)
            if q==3: b808(b,10,1.8,29,.75); b808(b,12,3.7,29,.9,end=40)
            else: b808(b,10,1.8,33,.68); b808(b,12,1.8,38,.62); b808(b,14,1.9,35,.68)
            if var and q in(1,5): 
                for s in(8,8.667,9.333): b808(b,s,.6,28,.8)
        else:
            b808(b,4,3.8,28,1.5,big=True,end=16); b808(b,12,3.8,40,.95,end=28)
        ks=(0,4,8,12) if var<2 else (0,3,4,6,10,13)
        for s in ks:
            if last and s==8: continue
            kick(b,s)
        for s,v in((3,.85),(6,1),(11,.85),(14,1)):
            if last and s==11: continue
            snare(b,s,v)
        for s in range(0,16,1 if var else 2):
            if s in(2,3,9) or (last and 8<=s<12): continue
            put('hat',CH,T(b,s),.8 if s%4==2 else (.55 if s%2==0 else .3),.2)
        for s in(2+4*np.arange(4)): 
            if s!=2 and not(last and s==10): put('hat',OH,T(b,s),.4,-.25)
        put('perc',CONGA[k%2] if not last else cut(CONGA[1],0,8),T(b),.9)
        if var:
            for s in((0,7,12) if q%2 else(0,10)): put('horn',HORN,T(b,s),.9)
        if last:
            STOPS.append((T(b,8),T(b,12)))
            for i,s in enumerate((12,13,14,15)): put('perc',TOMS[i%3],T(b,s),.8)
            put('horn',HORN,T(b,12),1.)
    for j in range(0,n,2):
        k='E-04' if j%8==6 else 'E-01'; y=BASS[k]; 
        put('live',y if j%8!=6 else cut(y,0,24),T(b0+j)); put('gtrB',GB['E-01'] if j%8!=6 else cut(GB['E-01'],0,24),T(b0+j),1.,.45)
        if var: put('gtrA',GA['E-01'] if j%8!=6 else cut(GA['E-01'],0,24),T(b0+j),1.,-.5)
def crash(b,v=1.): put('fx',CR2,T(b),.55*v); put('fx',CR,T(b),.4*v)
def suck(b,steps=8,v=.6):              # reversed crash into the hit
    y=CR2[:,:int(steps*S*SR)][:,::-1]*np.linspace(0,1,int(steps*S*SR))[:min(CR2.shape[1],int(steps*S*SR))]**1.5; put('fx',y,T(b)-y.shape[1]/SR,v)
def riser(b0,bars,v=.5):
    n=int(bars*BAR*SR); x=np.tile(CRN:=np.hstack([CR2[:,2000:22000],CR2[:,2000:22000][:,::-1]]),n//CRN.shape[1]+1)[:,:n]; put('fx',x*np.linspace(0,1,n)**2.5,T(b0),v)

# ---- arrangement ------------------------------------------------------------
# 0-7 intro: the live band's riff alone, bell teases the hook, then dead air
for j in range(0,8,2):
    put('live',BASS['E-01'] if j<6 else cut(BASS['E-04'],0,24),T(j),.9); 
    if j>=2: put('gtrB',GB['E-01'] if j<6 else cut(GB['E-01'],0,24),T(j),1.,.45)
    if j>=4: put('gtrA',GA['E-01'] if j<6 else cut(GA['E-01'],0,24),T(j),1.,-.5)
for b in range(2,8):
    for s in(4,12):
        if not(b==7 and s==12): snare(b,s,.5,True)
    if b<7:
        for s in range(0,16,2): put('hat',CH,T(b,s),.45,.2)
    put('perc',CONGA[b%2] if b<7 else cut(CONGA[1],0,8),T(b),.6)
melody(4,range(0,3),.7); [cow(7,s,m,.8) for s,m in M4]
b808(3,12,4,28,.8,end=16); riser(6,1.5,.35); STOPS.append((T(7,8),T(7,12))); 
for i,s in enumerate((12,13,14,15)): put('perc',TOMS[i%3],T(7,s),.8)
suck(8,6)
# 8-23 drop 1
crash(8); put('fx',BLAST,T(8),.9); drop(8,16); melody(8,range(16)); put('fx',BLAST2,T(16),.6); crash(16,.7); suck(24,4)
# 24-39 funk section: the real band out front, 808 only explodes inside their pauses
crash(24,.7)
for j,k in zip(range(24,40,2),['E-01','E-01','A-01','E-01','E-01','E-01','A-01','E-04']):
    end=j==38; c=(lambda y:cut(y,0,24)) if end else (lambda y:y); k2='E-01' if k=='E-04' else k; r=33 if k=='A-01' else 28
    put('live',c(BASS[k]),T(j),1.15); put('gtrA',c(GA[k2]),T(j),1.25,-.5); put('gtrB',c(GB[k2]),T(j),1.2,.45); put('beat',c(BEAT[(j//4)%2]),T(j))
    if j>=32: put('organ',c(ORG[k2]),T(j))
    for b in(j,j+1):
        if end and b==39: b808(b,2,4,28,1.2,big=True,end=16); continue
        b808(b,2,3.7,r,1.15,big=True); KT.append((T(b,2),.6)); put('kick',KICK,T(b,2),.8)
        put('perc',CONGA[b%2],T(b),.7)
        if j>=28 and b%2: put('horn',HORN if r==28 else pitch(HORN,5),T(b,8),.9); put('horn',HORN if r==28 else pitch(HORN,5),T(b,9),.7)
STOPS.append((T(39,8),T(40))); melody(32,[0,1],.75)
# 40-43 build
melody(40,range(4),.8)
for b in range(40,44):
    for s in range(0,16,{40:4,41:4,42:2,43:1}[b]):
        if b==43 and s>=8: continue
        kick(b,s,.75); snare(b,s,.25+.12*(b-40),False)
b808(40,0,30,28,.6); b808(42,0,24,29,.7,end=41); riser(40,3.5,.6); STOPS.append((T(43,8),T(43,14))); 
for s in(14,15): cow(43,s,Bn,1.,True)
suck(44,2,.5)
# 44-59 drop 2: horns, second guitar, octave bell, 16th hats, denser bell line
crash(44,1.1); put('fx',BLAST,T(44),1.); drop(44,16,1); melody(44,range(8),1.,True); melody(52,range(8),1.,True,True); put('fx',BLAST2,T(52),.7); crash(52,.8)
# 60-61 blackout bar pair: riff + one boom
put('live',BASS['E-01'],T(60),1.); [cow(60,s,m,.9) for s,m in M1]; [cow(61,s,m,.9) for s,m in M4]; b808(60,4,5.6,28,1.2,big=True); b808(61,4,4,28,1.2,big=True,end=16); STOPS.append((T(61,9),T(61,14))); [snare(61,s,1.) for s in(14,15)]
# 62-69 final drop: tamborzao-style kick 3-3-4-3-3
crash(62,1.1); put('fx',BLAST,T(62),1.); drop(62,8,2); melody(62,range(8),1.,True,True)
# 70-73 ending: band + bell, last boom rings
put('live',BASS['E-01'],T(70)); put('gtrB',GB['E-01'],T(70),1.,.45); put('gtrA',GA['E-01'],T(70),1.,-.5); melody(70,range(2),.9)
for b in(70,71):
    b808(b,4,5.6,28,1.1,big=True); [snare(b,s,.8) for s in(4,12)]; put('perc',CONGA[b%2],T(b),.8)
crash(72); [cow(72,s,m,1.,True) for s,m in((0,E),(1,E))]; put('horn',HORN,T(72),1.); kick(72,0); b808(72,0,1.7,28,1.); b808(72,4,20,28,1.2,big=True,end=20); put('fx',BLAST,T(72,4),.7)

# ---- bus processing ---------------------------------------------------------
B['kick']=sat(pb(B['kick'],HP(35),PK(65,2,.9),PK(3000,3,.8)),1.6)
B['snare']=sat(pb(B['snare'],HP(140),PK(200,2,1),HS(6000,2)),1.5)
B['hat']=pb(B['hat'],HP(5000)); B['perc']=pb(B['perc'],HP(160),PK(1200,2,.8),Compressor(-20,3,3,80))
B['sub']=pb(sat(B['sub'],1.3),HP(26),LP(130))
g=B['grit']; B['grit']=pb(sat(g,7.),HP(110),LP(3800),PK(260,-3,.9),PK(800,3.5,.7))         # blown-out layer, sub kept clean
B['live']=pb(sat(B['live'],2.2),HP(85),PK(900,3,.8),PK(2600,3,.9),Compressor(-18,3,4,80))
B['cow']=pb(sat(B['cow'],3.2),HP(220),PK(1100,2,.8),LP(9000),Compressor(-22,5,.5,70)); B['cowhi']=pb(sat(B['cowhi'],2.),HP(500),LP(10000))
for k in('gtrA','gtrB'): B[k]=pb(B[k],HP(240),PK(2500,2.5,.8),Compressor(-20,3,3,90))
B['organ']=pb(B['organ'],HP(220),LP(6000)); B['horn']=pb(sat(B['horn'],1.8),HP(200),PK(1600,2,.8)); B['fx']=pb(B['fx'],HP(30)); B['beat']=pb(sat(B['beat'],1.8),HP(90),PK(280,-4,.8),Compressor(-16,3,8,90))
# loudness balance: each stem set in the section where it matters (K-weighted)
M=pyln.Meter(SR); D1,FK,D2=(8,24),(24,40),(44,60)
TG=dict(kick=(-15.8,D1),snare=(-14.5,D1),hat=(-23.,D1),perc=(-23,D1),sub=(-15.6,D1),grit=(-14.6,D1),live=(-17.,D1),cow=(-15.,D1),cowhi=(-23.5,D2),gtrA=(-20,FK),gtrB=(-21,D1),organ=(-24,(32,40)),horn=(-19,D2),beat=(-14.5,FK))
G={'fx':.42}
for k,(t,(a,b)) in TG.items(): G[k]=10**((t-M.integrated_loudness(B[k][:,int(T(a)*SR):int(T(b)*SR)].T))/20)
for k in B: B[k]*=G[k]
# sidechain
dk=np.ones(N)
for t,v in KT:
    i=int(t*SR); L=int(.3*SR); x=np.arange(L)/SR; e=min(N,i+L); dk[i:e]=np.minimum(dk[i:e],(1-v*.95*np.exp(-x/.055))[:e-i])
dk=uniform_filter1d(dk,130); duck=lambda k,a:B.__setitem__(k,B[k]*(1-(1-dk)*a))
for k,a in dict(sub=.75,grit=.6,live=.5,gtrA=.35,gtrB=.35,organ=.5,cow=.2,perc=.3).items(): duck(k,a)
# space: short dark room, bell gets a longer tail
wet=lambda ks,size,damp:pb(sum(B[k]*a for k,a in ks.items()),Reverb(room_size=size,damping=damp,wet_level=1,dry_level=0,width=1),HP(300),LP(7000))
rv=wet(dict(snare=.22,cow=.3,cowhi=.35,horn=.35,gtrA=.12,gtrB=.12,organ=.2,perc=.12),.5,.5)*(1-(1-dk)*.5)
mix=sum(B.values())+rv*.6
# hard band-stops: everything shuts up on purpose
g=np.ones(N)
for a,b in STOPS: g[int(a*SR):int(b*SR)]=0.
g=uniform_filter1d(g,260); mix*=g
# ---- master
mix=pb(mix,HP(26),Compressor(-8,1.8,20,140)); mono=pb(mix,LP(110)); m=mono.mean(0); mix=mix-mono+m    # mono lows
def clip(x,c):
    u=signal.resample_poly(x,4,1,axis=1)/c; a=np.abs(u); k=.6; u=np.where(a>k,np.sign(u)*(k+(1-k)*np.tanh((a-k)/(1-k))),u); return signal.resample_poly(u*c,1,4,axis=1)[:,:x.shape[1]]
def lim(x,c):
    a=np.abs(signal.resample_poly(x,4,1,axis=1)).max(0)[:x.shape[1]*4].reshape(-1,4).max(1); q=np.minimum(1,c/np.maximum(a,1e-9)); R=int(.012*SR); s=np.minimum(uniform_filter1d(minimum_filter1d(q,2*R+1),R),q); return x*s,s
i0,i1=int(T(8)*SR),int(T(24)*SR); TARGET=float(os.environ.get('LUFS','-7.2'))
gain=10**((-9-M.integrated_loudness(mix[:,i0:i1].T))/20)
for _ in range(5):
    y,gr=lim(clip(mix*gain,1.),.89); l=M.integrated_loudness(y[:,i0:i1].T); gain*=10**((TARGET-l)/20*.9)
y=y[:,:int((T(74)+1.2)*SR)]; k=int(1.2*SR); y[:,-k:]*=np.linspace(1,0,k)**1.5
sf.write(OUT,y.T,SR,subtype='PCM_24')
print('drop LUFS',round(l,2),'whole',round(M.integrated_loudness(y.T),2),'peak',np.abs(y).max().round(3),'max GR',round(20*np.log10(gr.min()),1),'GR>3dB %',round(100*(gr<.708).mean(),2),'% samples clipped >1dB',round(100*(np.abs(mix*gain).max(0)>1.0).mean(),2),'clip drive dB',round(20*np.log10(np.abs(mix*gain).max()),1),'len',round(y.shape[1]/SR,1))
print('gains',{k:round(20*np.log10(v),1) for k,v in G.items()}); print('samples used:',len(used))
if STEMS:
    for k,v in B.items(): sf.write(f'{STEMS}/{k}.wav',(v*g).T.astype(np.float32),SR,subtype='FLOAT')
    open(f'{STEMS}/used.txt','w').write('\n'.join(sorted(used)))
