"""Writes the two sample scores of music-touch. The music is original."""
import sys
out = sys.argv[1]

HEAD = '''<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN" "http://www.musicxml.org/dtds/partwise.dtd">
<score-partwise version="4.0">
  <work><work-title>{title}</work-title></work>
  <identification><creator type="composer">music-touch samples</creator></identification>
'''

def pitch(p):
    step = p[0]; rest = p[1:]
    alter = 0
    while rest and rest[0] in '#b':
        alter += 1 if rest[0] == '#' else -1; rest = rest[1:]
    a = f'<alter>{alter}</alter>' if alter else ''
    return f'<pitch><step>{step}</step>{a}<octave>{rest}</octave></pitch>'

def note(p, dur, typ, staff=None, voice='1', chord=False, dots=0, extra='', notations='', grace=False, tm=None, tie=None, rest_measure=False):
    s = '<note>'
    if grace: s += '<grace slash="yes"/>'
    if chord: s += '<chord/>'
    s += ('<rest measure="yes"/>' if rest_measure else '<rest/>') if p == 'r' else pitch(p)
    if not grace: s += f'<duration>{dur}</duration>'
    if tie: s += ''.join(f'<tie type="{t}"/>' for t in tie)
    s += f'<voice>{voice}</voice><type>{typ}</type>' + '<dot/>' * dots
    if tm: s += f'<time-modification><actual-notes>{tm[0]}</actual-notes><normal-notes>{tm[1]}</normal-notes></time-modification>'
    if staff: s += f'<staff>{staff}</staff>'
    nt = notations
    if tie: nt += ''.join(f'<tied type="{t}"/>' for t in tie)
    if nt: s += f'<notations>{nt}</notations>'
    return s + extra + '</note>\n'

def chord(ps, dur, typ, **kw):
    return ''.join(note(p, dur, typ, chord=i > 0, **kw) for i, p in enumerate(ps))

def backup(d): return f'<backup><duration>{d}</duration></backup>\n'
def dyn(d, staff=1): return f'<direction placement="below"><direction-type><dynamics><{d}/></dynamics></direction-type><staff>{staff}</staff></direction>\n'

# ---------- 1. Little waltz: piano, 3/4, G major ----------
D = 12  # divisions per quarter
m = []
m.append(('0', ' implicit="yes"', f'''<print new-page="yes"/>
<attributes><divisions>{D}</divisions><key><fifths>1</fifths><mode>major</mode></key><time><beats>3</beats><beat-type>4</beat-type></time><staves>2</staves>
<clef number="1"><sign>G</sign><line>2</line></clef><clef number="2"><sign>F</sign><line>4</line></clef></attributes>
<direction placement="above"><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>120</per-minute></metronome></direction-type><staff>1</staff><sound tempo="120"/></direction>
''' + dyn('p') + note('D5', 12, 'quarter', 1) + backup(12) + note('r', 12, 'quarter', 2, '5')))
m.append(('1', '', note('B4', 12, 'quarter', 1, notations='<slur type="start" number="1"/>') + note('D5', 12, 'quarter', 1)
          + note('G5', 12, 'quarter', 1, notations='<slur type="stop" number="1"/>') + backup(36)
          + note('G2', 36, 'half', 2, '5', dots=1)))
m.append(('2', '', note('A5', 6, 'eighth', 1, notations='<articulations><staccato/></articulations>')
          + note('G5', 6, 'eighth', 1, notations='<articulations><staccato/></articulations>')
          + note('F#5', 12, 'quarter', 1) + note('E5', 12, 'quarter', 1) + backup(36)
          + chord(['D3', 'F#3', 'A3', 'C4'], 24, 'half', staff=2, voice='5') + note('r', 12, 'quarter', 2, '5')))
m.append(('3', '', ''.join(note(p, 4, 'eighth', 1, tm=(3, 2)) for p in ['D5', 'E5', 'F#5'])
          + note('G5', 12, 'quarter', 1, tie=['start']) + note('G5', 12, 'quarter', 1, tie=['stop']) + backup(36)
          + chord(['G3', 'B3', 'D4'], 36, 'half', staff=2, voice='5', dots=1)
          + '<barline location="right"><bar-style>light-heavy</bar-style><repeat direction="backward"/></barline>\n'))
m.append(('4', '', '<print new-system="yes"/>\n<direction placement="above"><direction-type><rehearsal>A</rehearsal></direction-type><staff>1</staff></direction>\n'
          + dyn('f') + note('E5', 24, 'half', 1, '1') + note('D5', 12, 'quarter', 1, '1') + backup(36)
          + note('C5', 36, 'half', 1, '2', dots=1) + backup(36) + note('C3', 36, 'half', 2, '5', dots=1)))
m.append(('5', '', note('C#5', 0, 'eighth', 1, grace=True)
          + note('D5', 12, 'quarter', 1, notations='<articulations><accent/></articulations><technical><fingering>3</fingering></technical>')
          + note('r', 12, 'quarter', 1) + note('B4', 12, 'quarter', 1) + backup(36)
          + note('G2', 12, 'quarter', 2, '5') + note('r', 24, 'half', 2, '5')))
m.append(('6', '', note('G4', 36, 'half', 1, dots=1, notations='<fermata/>') + backup(36)
          + chord(['G2', 'D3'], 36, 'half', staff=2, voice='5', dots=1)
          + '<barline location="right"><bar-style>light-heavy</bar-style></barline>\n'))
xml = HEAD.format(title='Little Waltz') + '''  <part-list><score-part id="P1"><part-name>Piano</part-name>
    <midi-instrument id="P1-I1"><midi-channel>1</midi-channel><midi-program>1</midi-program></midi-instrument></score-part></part-list>
  <part id="P1">
''' + ''.join(f'<measure number="{n}"{a}>\n{body}</measure>\n' for n, a, body in m) + '</part>\n</score-partwise>\n'
open(f'{out}/little-waltz.musicxml', 'w').write(xml)

# ---------- 2. Duet in 6/8: flute and clarinet in B flat ----------
D = 2  # divisions per quarter: an eighth is 1
attrs = lambda transpose='': f'<attributes><divisions>{D}</divisions><key><fifths>0</fifths></key><time><beats>6</beats><beat-type>8</beat-type></time>{transpose}<clef><sign>G</sign><line>2</line></clef></attributes>\n'
tempo = '<direction placement="above"><direction-type><metronome><beat-unit>quarter</beat-unit><beat-unit-dot/><per-minute>60</per-minute></metronome></direction-type></direction>\n'
e1 = '<barline location="left"><ending number="1" type="start"/></barline>\n'
e1end = '<barline location="right"><bar-style>light-heavy</bar-style><ending number="1" type="stop"/><repeat direction="backward"/></barline>\n'
e2 = '<barline location="left"><ending number="2" type="start"/></barline>\n'
e2end = '<barline location="right"><bar-style>light-light</bar-style><ending number="2" type="discontinue"/></barline>\n'
key_f = '<attributes><key><fifths>-1</fifths></key></attributes>\n'
final = '<barline location="right"><bar-style>light-heavy</bar-style></barline>\n'
q = lambda p, n=1: note(p, 3, 'quarter', dots=1)  # dotted quarter
flute = [
    attrs() + tempo + note('C5', 1, 'eighth') + note('D5', 1, 'eighth') + note('E5', 1, 'eighth') + q('F5'),
    q('G5') + q('E5'),
    e1 + note('C5', 6, 'half', dots=1) + e1end,
    e2 + q('C5') + note('r', 3, 'quarter', dots=1) + e2end,
    key_f + note('F5', 6, 'half', dots=1) + final,
]
clar = [
    attrs('<transpose><diatonic>-1</diatonic><chromatic>-2</chromatic></transpose>') + q('D5') + q('C5'),
    note('B4', 2, 'quarter') + note('A4', 1, 'eighth') + q('G4'),
    e1 + note('E4', 6, 'half', dots=1) + e1end,
    e2 + q('E4') + note('r', 3, 'quarter', dots=1) + e2end,
    '<attributes><key><fifths>1</fifths></key></attributes>\n' + note('G4', 6, 'half', dots=1) + final,
]
def part(pid, ms): return f'<part id="{pid}">\n' + ''.join(f'<measure number="{i+1}">\n{b}</measure>\n' for i, b in enumerate(ms)) + '</part>\n'
xml = HEAD.format(title='Duet in Six Eight') + '''  <part-list>
    <score-part id="P1"><part-name>Flute</part-name><midi-instrument id="P1-I1"><midi-channel>1</midi-channel><midi-program>74</midi-program></midi-instrument></score-part>
    <score-part id="P2"><part-name>Clarinet in B flat</part-name><midi-instrument id="P2-I1"><midi-channel>2</midi-channel><midi-program>72</midi-program></midi-instrument></score-part>
  </part-list>
''' + part('P1', flute) + part('P2', clar) + '</score-partwise>\n'
open(f'{out}/duet-six-eight.musicxml', 'w').write(xml)
