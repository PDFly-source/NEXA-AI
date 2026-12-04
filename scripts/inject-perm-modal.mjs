// Injects the permission/setup modal (CSS + JS) into the NEXA shell copies.
// Idempotent: strips any previously injected block, then inserts the current source.
import { readFileSync, writeFileSync } from "node:fs";

const CSS_START = "/* ---- permission & setup modal styles ---- */";
const JS_START = "/* ---- feature toggles: permission & setup flow ---- */";
const JS_END = "/* wake word (works while this page is open) */";

const css = readFileSync(new URL("./perm-modal/perm-modal.css", import.meta.url), "utf8").trim();
const js = readFileSync(new URL("./perm-modal/perm-modal.js", import.meta.url), "utf8").trim();

for (const file of ["public/nexa-app.html", "public/NEXA-reference.html"]) {
  const path = new URL("../" + file, import.meta.url);
  let html = readFileSync(path, "utf8");

  // strip old CSS block
  const cssFrom = html.indexOf(CSS_START);
  if (cssFrom !== -1) {
    const cssTo = html.indexOf("</style>", cssFrom);
    html = html.slice(0, cssFrom) + html.slice(cssTo);
  }
  // strip old JS block
  const jsFrom = html.indexOf(JS_START);
  if (jsFrom !== -1) {
    const jsTo = html.indexOf(JS_END, jsFrom);
    html = html.slice(0, jsFrom) + html.slice(jsTo);
  }

  html = html.replace("</style>", css + "\n</style>");
  html = html.replace(JS_END, js + "\n\n" + JS_END);
  writeFileSync(path, html);
  console.log("injected modal into", file);
}
