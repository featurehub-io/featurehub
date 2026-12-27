/** A sentence, and when it is said, in seconds from the start of the recording. */
export interface Said {
  text: string;
  from: number;
  to: number;
}

const lineLength = 42;
const cueLength = lineLength * 2;

/** [text] in pieces that fit the two lines of a subtitle, broken after punctuation where there is some, else at a space. */
export function cuesOf(text: string): string[] {
  const cues: string[] = [];
  let rest = text.trim();
  while (rest.length > cueLength) {
    // even pieces read better than a full one and a single word left over
    const target = Math.min(cueLength, Math.ceil(rest.length / Math.ceil(rest.length / cueLength)) + 8);
    const head = rest.slice(0, target + 1);
    const clause = Math.max(...[', ', '; ', ': '].map((mark) => head.lastIndexOf(mark))) + 1;
    const at = clause > target / 3 ? clause : head.lastIndexOf(' ');
    if (at <= 0) break; // one enormous word
    cues.push(rest.slice(0, at).trim());
    rest = rest.slice(at).trim();
  }
  return [...cues, rest];
}

/** [cue] on at most two lines, of about the same length. */
export function linesOf(cue: string): string {
  if (cue.length <= lineLength) return cue;
  const spaces = [...cue.matchAll(/ /g)].map((m) => m.index!);
  if (spaces.length === 0) return cue;
  const middle = spaces.reduce((best, at) => (Math.abs(at - cue.length / 2) < Math.abs(best - cue.length / 2) ? at : best));
  return `${cue.slice(0, middle)}\n${cue.slice(middle + 1)}`;
}

function time(seconds: number): string {
  const ms = Math.round(seconds * 1000);
  const two = (n: number) => String(Math.floor(n)).padStart(2, '0');
  return `${two(ms / 3_600_000)}:${two((ms / 60_000) % 60)}:${two((ms / 1000) % 60)},${String(ms % 1000).padStart(3, '0')}`;
}

/** What is said, as an .srt file. A sentence in several pieces shares its time between them by their length. */
export function srt(said: Said[]): string {
  const cues = said.flatMap(({ text, from, to }) => {
    const pieces = cuesOf(text);
    const letters = pieces.reduce((sum, piece) => sum + piece.length, 0);
    let at = from;
    return pieces.map((piece) => {
      const start = at;
      at += (to - from) * (piece.length / letters);
      return { piece, start, end: at };
    });
  });
  return cues.map(({ piece, start, end }, i) => `${i + 1}\n${time(start)} --> ${time(end)}\n${linesOf(piece)}\n`).join('\n');
}
