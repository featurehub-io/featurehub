import { execFileSync } from 'child_process';
import * as path from 'path';
import { root, speed, voice } from './settings';

/** One sentence of the narration, spoken: raw 24 kHz mono 16 bit samples in [file]. */
export interface Clip {
  text: string;
  file: string;
  seconds: number;
}

export const sampleRate = 24_000;
export const bytesPerSample = 2;

export function sentencesOf(text: string): string[] {
  return [...new Intl.Segmenter('en', { granularity: 'sentence' }).segment(text)]
    .map((s) => s.segment.trim()).filter((s) => s !== '');
}

/**
 * Speaks every line of a narration before anything is recorded, so the recording knows how long each one takes and
 * never waits for speech to be made.
 */
export function speak(narration: Record<string, string>): Map<string, Clip[]> {
  const lines = Object.entries(narration).map(([id, text]) => ({ id, sentences: sentencesOf(text) }));
  const sentences = lines.flatMap((line) => line.sentences);
  const answer = execFileSync('uv', ['run', '--quiet', '--script', path.join(root, 'speech/speak.py')], {
    input: JSON.stringify({ voice, speed, sentences }), stdio: ['pipe', 'pipe', 'inherit'], maxBuffer: 1 << 26,
  });
  const clips = (JSON.parse(answer.toString()) as Omit<Clip, 'text'>[]).map((clip, i) => ({ ...clip, text: sentences[i] }));
  return new Map(lines.map(({ id, sentences: own }) => [id, clips.splice(0, own.length)]));
}
