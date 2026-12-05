"""Generate original game sounds; ffmpeg encodes the background track."""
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
# Music is authored separately from the short gameplay cues.
from tracker_music import render_music
# PCM fallback remains available even if a device cannot decode Vorbis.
write('music_fallback',render_music(RATE))
import subprocess
subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-y',
                '-i',str(OUT/'music_fallback.wav'),'-c:a','libvorbis','-q:a','5',
                str(OUT/'music.ogg')],check=True)
(OUT/'music.wav').unlink(missing_ok=True)


# Short, distinct original cues for the Arcade abilities.
effect('bomb',[(48,.06),(36,.12),(29,.12)])
effect('drill',[(48,.045),(45,.045),(42,.045),(39,.045),(36,.09)])
effect('lightning',[(96,.04),(60,.04),(90,.045),(48,.09)])
effect('gravity',[(84,.06),(77,.06),(72,.06),(60,.16)])
effect('single',[(84,.06),(88,.08)])
effect('multiplier',[(72,.06),(79,.06),(84,.06),(91,.12)])
