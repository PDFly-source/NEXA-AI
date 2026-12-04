// Reports how much of NEXA's own canned speech the downloaded pack can actually voice.
//
// Two checks, both against real files:
//   1. pack integrity - every line in lines.json has a clip for both languages and genders,
//      and the clip files listed in manifest.json exist with a sane size.
//   2. reply coverage - the fixed strings the shell really speaks (speak('...')) are matched
//      against the manifest the same way the app matches at runtime, after normalisation.
import { readFileSync, existsSync, statSync } from "node:fs";
import { join } from "node:path";

const packDir = process.argv[2] || "build/voicepack";
const shell = readFileSync("public/nexa-app.html", "utf8");
const lines = JSON.parse(readFileSync("scripts/voicepack/lines.json", "utf8"));
const manifest = JSON.parse(readFileSync(join(packDir, "manifest.json"), "utf8"));

const norm = (t) => String(t ?? "").toLowerCase()
  .replace(/[\u2018\u2019]/g, "'").replace(/[\u201c\u201d]/g, '"')
  .replace(/[.,!?;:\u0964]+$/, "").replace(/\s+/g, " ").trim();

const index = { en: {}, hi: {} };
for (const clip of manifest.clips) {
  (index[clip.lang] ||= {})[norm(clip.text)] ||= {};
  index[clip.lang][norm(clip.text)][clip.gender] = clip.id;
}

const problems = [];
for (const line of lines) {
  for (const lang of ["en", "hi"]) {
    const text = line[lang];
    if (!text) { problems.push(`no ${lang} text for ${line.key}`); continue; }
    for (const gender of ["female", "male"]) {
      const id = index[lang]?.[norm(text)]?.[gender];
      if (!id) { problems.push(`missing ${lang}/${gender} clip for ${line.key}`); continue; }
      const file = join(packDir, "clips", id + ".mp3");
      if (!existsSync(file)) problems.push(`clip file missing: ${id}.mp3`);
      else if (statSync(file).size < 700) problems.push(`clip too small: ${id}.mp3`);
    }
  }
}

// Every fixed sentence the shell can speak or show: literals that start like a sentence and
// end with sentence punctuation. These are the strings a clip can replace.
const literals = [...shell.matchAll(/["']([A-Z][^"'\\\n]{9,130}[.!?])["']/g)].map((m) => m[1]);
const spoken = [...shell.matchAll(/speak\(\s*'([^'\\]{4,140})'/g)].map((m) => m[1]);
const unique = [...new Set([...literals, ...spoken])].filter((t) => !/^[A-Z][a-z]+ [A-Z]/.test(t));
const hits = unique.filter((t) => index.en[norm(t)] || index.hi[norm(t)]);

console.log(JSON.stringify({
  clips: manifest.clips.length,
  lines: lines.length,
  languages: Object.keys(index),
  integrity_problems: problems.length,
  spoken_strings: unique.length,
  spoken_matched: hits.length,
  coverage_percent: unique.length ? Math.round((hits.length / unique.length) * 100) : 0,
  sample_hits: hits.slice(0, 6),
  sample_misses: unique.filter((t) => !hits.includes(t)).slice(0, 6),
  problems: problems.slice(0, 10),
}, null, 1));
process.exit(problems.length ? 1 : 0);
