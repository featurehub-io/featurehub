import { execFileSync } from 'child_process';
import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import { Page } from '@playwright/test';
import { prune } from './prune';
import { recordingsKept, videosFolder } from './settings';
import { bytesPerSample, Clip, sampleRate } from './speech';
import { Said, srt } from './subtitles';

const size = { width: 1920, height: 1080 };

/** Records a page as it is used, and puts speech where it was said. */
export class Recorder {
  private readonly folder = fs.mkdtempSync(path.join(os.tmpdir(), 'docs-media-'));
  private readonly frames: { file: string; at: number }[] = [];
  private readonly said: (Said & { file: string })[] = [];
  private started = 0;

  constructor(private readonly page: Page) {}

  async start() {
    // Playwright's own video files are compressed too hard for text to be easy to read, so the frames are kept as they
    // come and made into a video at the end. A frame only comes when the page has changed.
    await this.page.screencast.start({
      size, quality: 95,
      onFrame: ({ data }) => {
        const file = path.join(this.folder, `${String(this.frames.length).padStart(6, '0')}.jpg`);
        fs.writeFileSync(file, data);
        this.frames.push({ file, at: this.now() });
      },
    });
    this.started = performance.now();
  }

  /** Seconds since the recording started. */
  now(): number {
    return this.started === 0 ? 0 : (performance.now() - this.started) / 1000;
  }

  /** Has [clips] said one after the other from now on. Gives back when the last one ends. */
  say(clips: Clip[], pause = 0.25): number {
    let at = this.now();
    for (const { text, file, seconds } of clips) {
      this.said.push({ text, file, from: at, to: at + seconds });
      at += seconds + pause;
    }
    return at - pause;
  }

  /** Stops, and writes the video and its subtitles to the folder of [id], such as "features/01-create-a-flag". */
  async save(id: string): Promise<string> {
    const length = this.now();
    await this.page.screencast.stop();
    if (this.frames.length === 0) throw new Error('nothing was recorded: the browser gave no frames');

    const list = this.frames.map(({ file, at }, i) => {
      const from = i === 0 ? 0 : at;
      const to = i + 1 < this.frames.length ? this.frames[i + 1].at : length;
      return `file '${file}'\nduration ${Math.max(0.001, to - from).toFixed(4)}`;
    });
    // ffmpeg ignores the length of the last picture unless it is there again
    list.push(`file '${this.frames[this.frames.length - 1].file}'`);
    const frames = path.join(this.folder, 'frames.txt');
    fs.writeFileSync(frames, list.join('\n'));

    const audio = Buffer.alloc(Math.ceil(length * sampleRate) * bytesPerSample);
    for (const { file, from } of this.said) {
      fs.readFileSync(file).copy(audio, Math.round(from * sampleRate) * bytesPerSample);
    }
    const speech = path.join(this.folder, 'speech.pcm');
    fs.writeFileSync(speech, audio);

    const folder = path.join(videosFolder, id);
    fs.mkdirSync(folder, { recursive: true });
    const name = id.replace(/\//g, '-');
    const stamp = new Date().toLocaleString('sv-SE').replace(/[-:]/g, '').replace(' ', '-'); // local, 20270131-235959
    const video = path.join(folder, `${name}_${stamp}.mp4`);
    execFileSync('ffmpeg', ['-y', '-loglevel', 'error',
      '-f', 'concat', '-safe', '0', '-i', frames,
      '-f', 's16le', '-ar', String(sampleRate), '-ac', '1', '-i', speech,
      '-vf', `fps=30,scale=${size.width}:${size.height}:flags=lanczos:out_color_matrix=bt709:out_range=tv,format=yuv420p`,
      '-c:v', 'libx264', '-preset', 'medium', '-crf', '18', '-colorspace', 'bt709', '-color_primaries', 'bt709', '-color_trc', 'bt709',
      '-af', 'loudnorm=I=-16:TP=-1.5', '-ar', '48000', '-c:a', 'aac', '-b:a', '160k',
      '-t', length.toFixed(3), '-movflags', '+faststart', video], { stdio: 'inherit' });
    fs.writeFileSync(video.replace(/mp4$/, 'srt'), srt(this.said));
    prune(folder, name, recordingsKept);
    this.reportSilences(length);
    return video;
  }

  private reportSilences(length: number) {
    const starts = [...this.said.slice(1).map(({ from }) => from), length];
    this.said.forEach(({ to }, i) => {
      const silence = starts[i] - to;
      if (silence > 4) console.warn(`    nothing is said for ${silence.toFixed(1)}s from ${to.toFixed(0)}s: was this Mac busy?`);
    });
  }

  dispose() {
    fs.rmSync(this.folder, { recursive: true, force: true });
  }
}
