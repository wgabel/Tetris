"""Original looping tracker-style soundtrack for Blockfall. Standard library only."""
import math
import random

BPM = 150
TAU = math.tau

# Sixteenth-note lengths. MIDI notes, None = rest.
# A: memorable minor-key hook. B: brighter, higher-register response.
A = [
    [(76,3),(76,1),(81,2),(79,2),(76,2),(72,2),(74,1),(76,1),(79,2)],
    [(81,3),(79,1),(77,2),(76,2),(72,2),(69,2),(72,2),(76,2)],
    [(79,2),(76,2),(72,2),(76,2),(79,3),(81,1),(79,2),(76,2)],
    [(74,2),(79,2),(83,2),(81,2),(79,3),(76,1),(74,2),(None,2)],
    [(76,2),(81,2),(84,3),(83,1),(81,2),(79,2),(76,2),(72,2)],
    [(77,2),(81,2),(84,2),(81,2),(79,2),(77,2),(76,2),(72,2)],
    [(74,2),(77,2),(81,2),(84,2),(81,3),(79,1),(77,2),(74,2)],
    [(76,2),(80,2),(83,2),(86,2),(84,1),(83,1),(80,2),(76,3),(None,1)],
]
A2 = [
    A[0], A[1],
    [(79,1),(81,1),(84,2),(79,2),(76,2),(79,2),(84,2),(86,2),(84,2)],
    [(83,2),(79,2),(74,2),(79,2),(83,2),(86,2),(83,2),(None,2)],
    A[4],
    [(84,3),(81,1),(77,2),(81,2),(84,2),(88,2),(86,2),(84,2)],
    A[6],
    [(83,2),(80,2),(76,2),(80,2),(83,2),(86,2),(88,3),(None,1)],
]
B = [
    [(84,3),(84,1),(88,2),(86,2),(84,2),(79,2),(81,2),(83,2)],
    [(83,3),(81,1),(79,2),(74,2),(79,2),(81,2),(83,2),(86,2)],
    [(84,2),(81,2),(76,2),(81,2),(84,2),(88,2),(86,2),(84,2)],
    [(81,3),(79,1),(77,2),(72,2),(77,2),(81,2),(84,2),(None,2)],
    [(88,2),(86,2),(84,2),(79,2),(84,3),(86,1),(88,2),(91,2)],
    [(86,2),(83,2),(79,2),(83,2),(86,2),(84,2),(83,2),(79,2)],
    [(81,2),(77,2),(74,2),(77,2),(81,2),(84,2),(86,2),(81,2)],
    [(80,2),(83,2),(88,3),(86,1),(84,1),(83,1),(80,2),(76,2),(None,2)],
]
FINAL = [
    A[0], A[1], A2[2], A[3], A[4], A2[5],
    [(86,2),(84,2),(81,2),(77,2),(74,2),(77,2),(81,2),(84,2)],
    [(83,2),(80,2),(76,2),(80,2),(83,1),(80,1),(76,2),(71,2),(None,2)],
]
# root (bass register), chord intervals; E7 supplies a strong turnaround.
AM=(45,(0,3,7,12)); F=(41,(0,4,7,12)); C=(48,(0,4,7,12))
G=(43,(0,4,7,12)); DM=(50,(0,3,7,12)); E=(40,(0,4,7,10))
CHORDS_A=[AM,F,C,G,AM,F,DM,E]
CHORDS_B=[C,G,AM,F,C,G,DM,E]


def render_music(rate):
    """Render a 32-bar, 51.2-second mono track with exact loop length."""
    bars=A+A2+B+FINAL
    chords=CHORDS_A*2+CHORDS_B+CHORDS_A
    assert len(bars)==len(chords)==32
    assert all(sum(duration for _,duration in bar)==16 for bar in bars)
    tick_seconds=60.0/BPM/4
    total=round(len(bars)*16*tick_seconds*rate)
    mix=[0.0]*total
    lead_send=[0.0]*total
    rng=random.Random(51942)

    def sample_tick(tick):
        return round(tick*tick_seconds*rate)

    def add(target,start,signal):
        # Wrap tails across the loop boundary, rather than truncating them.
        for i,value in enumerate(signal):
            target[(start+i)%total]+=value

    def blep(phase,dt):
        if phase<dt:
            t=phase/dt
            return t+t-t*t-1.0
        if phase>1.0-dt:
            t=(phase-1.0)/dt
            return t*t+t+t+1.0
        return 0.0

    def synth(pitch,seconds,volume,voice):
        n=max(1,round(seconds*rate))
        base=440.0*2.0**((pitch-69)/12.0)
        phase=0.0
        result=[]
        for i in range(n):
            t=i/rate
            # Fast attack and click-free release; the sustained lead has delayed vibrato.
            attack=min(1.0,i/max(1,.003*rate))
            release=min(1.0,(n-1-i)/max(1,.014*rate))
            env=attack*release
            frequency=base
            if voice=='lead':
                frequency*=2.0**((.14*min(1.0,max(0.0,(t-.055)*18))*math.sin(TAU*6.2*t)
                                  -.55*math.exp(-t*95))/12)
                duty=.25-.10*math.sin(TAU*1.7*t)**2
            elif voice=='arp':
                duty=.125
                env*=math.exp(-t*9)
            elif voice=='harmony':
                duty=.25
            else:
                duty=.5
                env*=.84+.16*math.exp(-t*15)
            dt=min(.45,frequency/rate)
            pulse=(1.0 if phase<duty else -1.0)+blep(phase,dt)-blep((phase-duty)%1.0,dt)
            # DC-balanced pulse, plus a rounded triangle component for a punchier bass.
            pulse-=2*duty-1
            if voice=='bass':
                triangle=1.0-4.0*abs(phase-.5)
                pulse=.54*pulse+.46*triangle
            result.append(volume*env*pulse)
            phase=(phase+dt)%1.0
        return result

    def drum(kind,seconds,volume):
        n=round(seconds*rate)
        phase=0.0
        previous=0.0
        result=[]
        for i in range(n):
            t=i/rate
            noise=rng.uniform(-1,1)
            high=noise-previous*.8
            previous=noise
            if kind=='kick':
                hz=49+135*math.exp(-t*43)
                phase=(phase+hz/rate)%1
                value=math.sin(TAU*phase)*math.exp(-t*20)+.13*high*math.exp(-t*110)
            elif kind=='snare':
                phase=(phase+(165+45*math.exp(-t*35))/rate)%1
                value=.72*high*math.exp(-t*24)+.34*math.sin(TAU*phase)*math.exp(-t*30)
            else:
                value=high*math.exp(-t*(23 if kind=='openhat' else 76))
            fade=min(1.0,i/max(1,.001*rate),(n-1-i)/max(1,.005*rate))
            result.append(volume*value*fade)
        return result

    def tone(target,tick,pitch,ticks,volume,voice,gate=.90):
        add(target,sample_tick(tick),synth(pitch,ticks*tick_seconds*gate,volume,voice))

    bass_pattern=[(0,0,2),(2,12,1),(3,7,1),(4,0,2),(6,12,1),(7,7,1),
                  (8,0,2),(10,12,1),(11,7,1),(12,0,2),(14,7,1),(15,12,1)]
    arp_pattern=[0,1,2,3,2,1,2,3,0,2,1,3,2,1,3,2]
    for bar,phrase in enumerate(bars):
        start=bar*16
        root,intervals=chords[bar]
        chorus=16<=bar<24 or bar>=28
        cursor=0
        for pitch,length in phrase:
            if pitch is not None:
                tone(lead_send,start+cursor,pitch,length,.235,'lead',.95)
                # Occasional octave doubling, leaving room for the main tune.
                if chorus and length>=2 and cursor%4==0:
                    tone(mix,start+cursor,pitch-12,length,.048,'harmony',.83)
            cursor+=length
        for position,interval,length in bass_pattern:
            tone(mix,start+position,root+interval,length,.19,'bass',.92)
        for step,index in enumerate(arp_pattern):
            # Lower than the lead so the busy arpeggio never obscures the hook.
            pitch=root+24+intervals[index]
            tone(mix,start+step,pitch,1,.047 if chorus else .064,'arp',.63)
        for position in (2,6,10,14):
            # Short offbeat chord stabs evoke the bouncy sound of tracker modules.
            for interval in intervals[:3]:
                tone(mix,start+position,root+12+interval,1,.027,'harmony',.68)
        kicks=(0,3,8,11,14) if bar%4==3 else (0,6,8,14) if chorus else (0,8,11)
        for step in kicks:
            add(mix,sample_tick(start+step),drum('kick',.16,.33))
        for step in (4,12):
            add(mix,sample_tick(start+step),drum('snare',.125,.19))
        for step in range(0,16,2):
            add(mix,sample_tick(start+step),drum('openhat' if step in (6,14) else 'hat',
                .115 if step in (6,14) else .043,.061 if step%4==2 else .038))
        if bar%8==7:
            for step in (13,14,15):
                add(mix,sample_tick(start+step),drum('snare',.055,.065+.025*(step-13)))

    # Dotted-eighth delay, wrapped for a seamless loop. Soft limiting leaves headroom.
    delay=sample_tick(3)
    for i,lead in enumerate(lead_send):
        mix[i]+=lead+.20*lead_send[(i-delay)%total]+.075*lead_send[(i-2*delay)%total]
    mix=[math.tanh(s*1.16) for s in mix]
    peak=max(abs(s) for s in mix)
    assert peak>0.1 and math.isfinite(peak)
    gain=.87/peak
    result=[s*gain for s in mix]
    assert len(result)==round(51.2*rate)
    assert .08<math.sqrt(sum(s*s for s in result)/len(result))<.5
    return result
