"""Check both music files in the actual APK, not just the generator output."""
import array
import math
from pathlib import Path
import subprocess
import sys
import tempfile
import wave
import zipfile

apk=Path(sys.argv[1])
with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory() as tmp:
    for name in ('music.ogg','music_fallback.wav'):
        entry=z.getinfo('res/raw/'+name)
        assert entry.compress_type==zipfile.ZIP_STORED, f'{name} is compressed in APK'
        source=Path(tmp)/name
        source.write_bytes(z.read(entry))
        decoded=Path(tmp)/'decoded.wav'
        subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-y','-i',str(source),
                        '-ac','1','-ar','22050','-c:a','pcm_s16le',str(decoded)],check=True)
        with wave.open(str(decoded),'rb') as f:
            seconds=f.getnframes()/f.getframerate()
            samples=array.array('h',f.readframes(f.getnframes()))
        if sys.byteorder!='little':
            samples.byteswap()
        rms=math.sqrt(sum((s/32768)**2 for s in samples)/len(samples))
        peak=max(abs(s/32768) for s in samples)
        assert abs(seconds-51.2)<.10, f'{name}: incorrect duration {seconds}'
        assert .05<rms<.6 and .2<peak<=1.0, f'{name}: invalid signal level'
        print(f'{name}: {seconds:.2f}s, RMS {rms:.3f}, peak {peak:.3f}, APK storage verified')
