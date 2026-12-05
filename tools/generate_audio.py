"""Generate original game sounds using only Python's standard library."""
from pathlib import Path
import math, wave, struct
RATE=22050
OUT=Path(__file__).resolve().parents[1]/'app/src/main/res/raw'
OUT.mkdir(parents=True,exist_ok=True)
def write(name,samples):
    with wave.open(str(OUT/(name+'.wav')),'wb') as f:
        f.setnchannels(1); f.setsampwidth(2); f.setframerate(RATE)
        f.writeframes(b''.join(struct.pack('<h', int(max(-1,min(1,s))*32767)) for s in samples))
def note(midi,seconds,volume=.25,duty=.5):
    n=round(seconds*RATE); freq=440*2**((midi-69)/12)
    return [volume*(1 if ((i*freq/RATE)%1)<duty else -1)*min(1,i/100,(n-1-i)/220) for i in range(n)]
def effect(name,sequence):
    write(name,[x for pitch,duration in sequence for x in note(pitch,duration,.45,.5)])
effect('move',[(72,.035)])
effect('rotate',[(72,.045),(79,.06)])
effect('lock',[(45,.075)])
effect('clear',[(72,.07),(76,.07),(79,.07),(84,.12)])
effect('gameover',[(76,.13),(72,.13),(67,.13),(60,.25)])
melody=[76,79,81,79,76,74,72,74, 76,79,84,83,81,79,76,None,
        74,77,81,77,74,72,71,72, 74,77,79,77,74,71,67,None,
        76,79,84,79,81,79,76,74, 72,76,81,76,79,76,72,None,
        74,77,81,84,83,81,79,77, 76,74,72,74,76,79,72,None]
roots=[48,48,50,43,48,45,50,43]
thirds=[52,52,53,47,52,48,53,47]
step=.25; n=round(RATE*step); mix=[]
for i,p in enumerate(melody):
    root=roots[i//8]; third=thirds[i//8]
    bass=[root,root+7,root+12,root+7][(i%8)//2]
    a=note(p,step,.24,.25) if p is not None else [0]*n
    b=note(bass,step,.16,.5)
    c=note([root+12,third+12,root+19,third+12][i%4],step,.08,.125)
    mix.extend(x+y+z for x,y,z in zip(a,b,c))
write('music',mix)

# Short, distinct original cues for the Arcade abilities.
effect('bomb',[(48,.06),(36,.12),(29,.12)])
effect('drill',[(48,.045),(45,.045),(42,.045),(39,.045),(36,.09)])
effect('lightning',[(96,.04),(60,.04),(90,.045),(48,.09)])
effect('gravity',[(84,.06),(77,.06),(72,.06),(60,.16)])
effect('single',[(84,.06),(88,.08)])
effect('multiplier',[(72,.06),(79,.06),(84,.06),(91,.12)])
