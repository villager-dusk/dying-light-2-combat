"""Synthesize a standalone five-second foley stem for the client. No video audio is embedded."""
from rig import ASSET, LENGTH
import numpy as np
import subprocess
import imageio_ffmpeg as ff

rate=48000
mix=np.zeros(rate*LENGTH)
rng=np.random.default_rng(133)
def event(start,length,amp,freq,tail,noise=0,attack=.005,decay=4):
    t=np.arange(round(rate*length))/rate
    x=t/length
    hz=tail+(freq-tail)*np.exp(-x*5)
    phase=2*np.pi*np.cumsum(hz)/rate
    if noise:
        stride=max(1,round(rate/noise))
        knots=np.arange(0,len(t)+stride,stride)
        carrier=np.interp(np.arange(len(t)),knots,rng.normal(size=len(knots)))
        y=carrier*(.53+.47*np.sin(phase))
    else:
        y=np.sin(phase)+.14*np.sin(2.04*phase)
    wave=y*amp*np.minimum(1,t/attack)*np.exp(-x*decay)*np.minimum(1,(1-x)*14)
    i=round(start*rate)
    mix[i:i+len(t)]+=wave[:len(mix)-i]

for t in [.085,.68,.96,1.17,3.46,3.79]:
    event(t,.218,.18,129,45,820)
    event(t,.203,.15,95,42)
    event(t,.23,.038,120,41,9300)
for t in [.12,1.02,1.26,2.287,2.941,3.62]:
    event(t,.24,.21,53,10,1370,.108,1.85)
    event(t,.31,.064,52,16,9600,.129,2.82)
for t in [.13,1.36,2.42,3.06,3.78]:
    for i,f in enumerate([2510,4312,5871]):
        event(t+i*.006,.16,.028,f+24,f)
for t in [1.389,2.45,3.073]:
    event(t,.285,.57,161,42)
    event(t,.143,.25,640,94,7000,.001)
    event(t,.19,.20,620,60,2440,.001)
    event(t+.014,.093,.24,444,105)
    for _ in range(85):
        a=t+rng.exponential(.107)
        event(a,rng.uniform(.009,.074),rng.uniform(.008,.114),rng.uniform(270,1100),
              rng.uniform(920,2780),rng.choice([0,4300,6700]),.0018,3)
    event(t+.04,.43,.135,82,41,360,.062,2.7)
for t in [3.85,4.295,4.393]:
    event(t,.33,.37,109,37)
    event(t,.26,.27,94,42,620)
    event(t,.26,.094,130,51,7500)
for delay,gain in [(.029,.12),(.048,.091),(.081,.044),(.136,.041)]:
    i=round(delay*rate)
    mix[i:]+=mix[:-i]*gain
mix=np.tanh(mix*1.26)*.91
(ASSET/'sounds').mkdir(exist_ok=True)
subprocess.run([ff.get_ffmpeg_exe(),'-y','-loglevel','error','-f','f32le','-ar',str(rate),'-ac','1','-i','-',
                '-c:a','libvorbis','-q:a','6',str(ASSET/'sounds/knife.ogg')],input=mix.astype('<f4').tobytes(),check=True)
