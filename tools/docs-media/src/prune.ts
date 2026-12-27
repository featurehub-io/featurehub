import * as fs from 'fs';
import * as path from 'path';

/** Deletes all but the newest [kept] recordings called [name]. Only files named the way the recorder names them are touched. */
export function prune(folder: string, name: string, kept: number) {
  const recording = /_(\d{8}-\d{6})\.(mp4|srt)$/;
  const own = fs.readdirSync(folder).filter((f) => recording.test(f) && f.replace(recording, '') === name);
  const stamps = [...new Set(own.map((f) => recording.exec(f)![1]))].sort().reverse();
  for (const file of own) {
    if (stamps.indexOf(recording.exec(file)![1]) >= kept) fs.rmSync(path.join(folder, file));
  }
}
