# /// script
# requires-python = ">=3.12,<3.14"
# dependencies = ["kokoro-onnx==0.7.0"]
# ///
"""Speaks sentences with Kokoro. Run it with `uv run --script speak.py`, which gets the Python and packages it needs.

Reads {"voice": "af_heart", "speed": 1, "sentences": ["..."]} from stdin and writes, for each sentence,
{"file": "...", "seconds": 1.23} to stdout as a JSON list. The files are raw 24 kHz mono 16 bit samples, kept in
~/.cache/featurehub-docs-media, so only new or changed sentences are spoken again.
"""
import hashlib
import json
import os
import pathlib
import re
import sys
import urllib.request

RATE = 24000
CACHE = pathlib.Path(os.environ.get("DOCS_MEDIA_CACHE", pathlib.Path.home() / ".cache" / "featurehub-docs-media"))
RELEASE = "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.1/"
MODEL = ("kokoro-v1.0.onnx", "beb0d1848dee9a49da392cc3df26958d46cfa35d321edf434f52949153f0df3a")
VOICES = ("voices-v1.0.bin", "bca610b8308e8d99f32e6fe4197e7ec01679264efed0cac9140fe9c29f1fbf7d")
PRONUNCIATIONS = json.loads((pathlib.Path(__file__).parent / "pronunciations.json").read_text("utf-8"))


def download(name: str, sha256: str) -> pathlib.Path:
    target = CACHE / "models" / name
    if target.exists():
        return target
    target.parent.mkdir(parents=True, exist_ok=True)
    print(f"Downloading {name} (once)", file=sys.stderr)
    part = target.with_suffix(".part")
    digest = hashlib.sha256()
    with urllib.request.urlopen(RELEASE + name) as response, part.open("wb") as out:
        while chunk := response.read(1 << 20):
            digest.update(chunk)
            out.write(chunk)
    if digest.hexdigest() != sha256:
        part.unlink()
        sys.exit(f"{name} is not the file expected: its sha256 is {digest.hexdigest()}, not {sha256}")
    part.rename(target)
    return target


def spoken(text: str) -> str:
    """The sentence as it should be said: the subtitles keep how it is written.

    API, SDK, MCP and URL are read letter by letter as they are. Don't spell them out in pronunciations.json: the A of
    "A P I" is read as the word "a", and "S D Ks" as S, D, K, S.
    """
    for written, said in PRONUNCIATIONS.items():
        text = re.sub(rf"(?<!\w){re.escape(written)}(?!\w)", said, text)
    return text


def main() -> None:
    request = json.load(sys.stdin)
    folder = CACHE / "speech"
    folder.mkdir(parents=True, exist_ok=True)
    kokoro = None
    result = []
    for sentence in request["sentences"]:
        text = spoken(sentence)
        name = hashlib.sha256(json.dumps([MODEL[1], request["voice"], request["speed"], text]).encode()).hexdigest()
        file = folder / f"{name}.pcm"
        if not file.exists():
            if kokoro is None:
                from kokoro_onnx import Kokoro
                kokoro = Kokoro(str(download(*MODEL)), str(download(*VOICES)))
            lang = "en-gb" if request["voice"].startswith("b") else "en-us"
            samples, rate = kokoro.create(text, voice=request["voice"], speed=request["speed"], lang=lang)
            if rate != RATE:
                sys.exit(f"Kokoro gave {rate} Hz samples, not {RATE}")
            part = file.with_suffix(".part")
            part.write_bytes((samples.clip(-1, 1) * 32767).astype("<i2").tobytes())
            part.rename(file)
        result.append({"file": str(file), "seconds": file.stat().st_size / 2 / RATE})
    json.dump(result, sys.stdout)


main()
