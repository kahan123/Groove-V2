// Packs the built preview into one page: node preview/single.mjs (after vite build -c vite.preview.config.ts)
import fs from 'node:fs';
import path from 'node:path';
const dir = 'preview-dist/assets';
const pick = (re) => path.join(dir, fs.readdirSync(dir).find((f) => re.test(f)));
const b64 = (f) => fs.readFileSync(f).toString('base64');
let css = fs.readFileSync(pick(/^index-.*\.css$/), 'utf8');
// Only the letters the samples use; the Hindi letters are big and stay in the real app.
css = css.replace(/@font-face\s*\{[^}]*\}/g, (face) => {
  const m = face.match(/url\(\.?\/?([^)]*anek_latin-[^)]*)\)/);
  return m ? face.replace(/url\([^)]*\)/, `url(data:font/woff2;base64,${b64(pick(/^anek_latin-/))})`) : '';
});
css = css.replace(/url\((?!data:)[^)]*bar_dark[^)]*\)/g, 'none');
const js = fs.readFileSync(pick(/^index-.*\.js$/), 'utf8').replace(/<\/script/gi, '<\\/script').replace(/<!--/g, '<\\!--');
const about = 'A touchable preview of Groove, a music player that stands over living water. On Home and in the open player, album covers stand on a surface with real reflections. Every other page is a familiar layout of cards that hold water, which sloshes when touched and takes the colour of the cover. Lyrics can be scrolled and tapped to jump. Works on sample songs and friends. A music app prototype.';
fs.writeFileSync(
  'preview-dist/groove-water.html',
  `<!DOCTYPE html><html lang="en" data-theme="dark"><head><meta charset="utf-8"><title>Groove in Water</title><meta name="claude:search" content="${about}"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover"><style>${css}\nheader.drag-region{display:none!important}</style></head><body><div id="root"></div><script type="module">${js}</script></body></html>`
);
console.log('groove-water.html', Math.round(fs.statSync('preview-dist/groove-water.html').size / 1024), 'KB');
