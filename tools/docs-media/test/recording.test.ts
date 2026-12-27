import assert from 'node:assert/strict';
import * as fs from 'node:fs';
import * as os from 'node:os';
import * as path from 'node:path';
import { test } from 'node:test';
import { prune } from '../src/prune.ts';
import { cuesOf, linesOf, srt } from '../src/subtitles.ts';

test('subtitles have the times of the speech, and long sentences share theirs', () => {
  assert.equal(srt([{ text: 'Open Features.', from: 1.5, to: 2.25 }]), '1\n00:00:01,500 --> 00:00:02,250\nOpen Features.\n');
  const long = 'The key is what your code asks for, so it must be unique in the application, and it can\'t contain any spaces.';
  const cues = srt([{ text: long, from: 3599, to: 3605 }]).split('\n\n');
  assert.ok(cues.length > 1);
  assert.match(cues[0], /^1\n00:59:59,000 --> 01:00:0/);
  assert.match(cues.at(-1)!, /--> 01:00:05,000\n/);
});

test('no words are lost, and every line fits', () => {
  const text = `${'Something to say about a feature, '.repeat(9)}and that is all of it`;
  const cues = cuesOf(text);
  assert.equal(cues.join(' '), text);
  for (const cue of cues) {
    assert.ok(cue.length <= 84, cue);
    assert.ok(linesOf(cue).split('\n').length <= 2);
  }
});

test('only the newest three recordings of a scenario are kept, and nothing else is touched', () => {
  const folder = fs.mkdtempSync(path.join(os.tmpdir(), 'prune-'));
  try {
    const stamps = ['20270101-090000', '20270102-090000', '20261231-235959', '20270103-090000', '20270102-100000'];
    const others = ['features-01-a_edited.mp4', 'notes.txt', 'features-01-a_b_20200101-000000.mp4'];
    for (const f of [...stamps.flatMap((s) => [`features-01-a_${s}.mp4`, `features-01-a_${s}.srt`]), ...others]) {
      fs.writeFileSync(path.join(folder, f), '');
    }
    prune(folder, 'features-01-a', 3);
    const kept = ['20270102-090000', '20270102-100000', '20270103-090000'].flatMap((s) => [`features-01-a_${s}.mp4`, `features-01-a_${s}.srt`]);
    assert.deepEqual(fs.readdirSync(folder).sort(), [...kept, ...others].sort());
  } finally {
    fs.rmSync(folder, { recursive: true });
  }
});
