#!/usr/bin/env python3
"""Builds the NEXA voice pack from scripts/voicepack/lines.json.

One canonical line list feeds both the clips and manifest.json, so the app can read the
pack instead of hard-coding every line. Piper synthesises each line per language and
gender, ffmpeg encodes a small mono mp3, and the manifest records the text, language and
size of every clip. Run:  python3 scripts/voicepack/build.py --voices /tmp/voices
"""
import argparse, hashlib, json, os, shutil, subprocess, sys, tempfile, wave

VOICES = {
    ("en", "female"): "en_US-amy-medium",
    ("en", "male"): "en_US-ryan-medium",
    ("hi", "female"): "hi_IN-priyamvada-medium",
    ("hi", "male"): "hi_IN-pratham-medium",
}
PREFIX = {"en": "", "hi": "hi_"}
LANG_FIELD = {"en": "en", "hi": "hi"}
BITRATE = "32k"


def load_voice(voices_dir, name):
    from piper import PiperVoice
    onnx = os.path.join(voices_dir, name + ".onnx")
    cfg = os.path.join(voices_dir, name + ".onnx.json")
    if not os.path.isfile(onnx):
        raise SystemExit("missing voice model: " + onnx)
    return PiperVoice.load(onnx, config_path=cfg)


def synth(voice, text, out_mp3, tmp_dir):
    wav_path = os.path.join(tmp_dir, "clip.wav")
    with wave.open(wav_path, "wb") as wav:
        voice.synthesize_wav(text, wav)
    if os.path.getsize(wav_path) < 2000:
        raise RuntimeError("empty synthesis for: " + text)
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", wav_path,
         "-ac", "1", "-ar", "22050", "-b:a", BITRATE, out_mp3],
        check=True,
    )
    return os.path.getsize(out_mp3)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--voices", default="/tmp/voices")
    ap.add_argument("--out", default="build/voicepack")
    ap.add_argument("--lines", default="scripts/voicepack/lines.json")
    ap.add_argument("--version", type=int, default=2)
    args = ap.parse_args()

    lines = json.load(open(args.lines, encoding="utf-8"))
    clips_dir = os.path.join(args.out, "clips")
    if os.path.isdir(args.out):
        shutil.rmtree(args.out)
    os.makedirs(clips_dir)

    models = {key: load_voice(args.voices, name) for key, name in VOICES.items()}
    clips, tmp_dir = [], tempfile.mkdtemp()
    try:
        for line in lines:
            for lang in ("en", "hi"):
                text = line.get(LANG_FIELD[lang])
                if not text:
                    continue
                for gender in ("female", "male"):
                    clip_id = "%s%s_%s" % (PREFIX[lang], "f" if gender == "female" else "m", line["key"])
                    out_mp3 = os.path.join(clips_dir, clip_id + ".mp3")
                    size = synth(models[(lang, gender)], text, out_mp3, tmp_dir)
                    clips.append({
                        "id": clip_id, "key": line["key"], "lang": lang,
                        "gender": gender, "text": text, "bytes": size,
                    })
            print("  %-16s ok" % line["key"], flush=True)
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)

    manifest = {
        "version": args.version,
        "languages": ["en", "hi"],
        "generator": "piper-tts (amy/ryan en, priyamvada/pratham hi) + ffmpeg %s mono mp3" % BITRATE,
        "lines": len(lines),
        "clips": clips,
    }
    with open(os.path.join(args.out, "manifest.json"), "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, ensure_ascii=False, indent=1)

    zip_base = os.path.join(os.path.dirname(os.path.abspath(args.out)), "nexa-voicepack-v%d" % args.version)
    archive = shutil.make_archive(zip_base, "zip", args.out)
    digest = hashlib.sha256(open(archive, "rb").read()).hexdigest()
    total = sum(c["bytes"] for c in clips)
    print(json.dumps({
        "archive": archive, "bytes": os.path.getsize(archive), "sha256": digest,
        "clips": len(clips), "lines": len(lines), "clips_bytes": total,
    }, indent=1))


if __name__ == "__main__":
    main()
