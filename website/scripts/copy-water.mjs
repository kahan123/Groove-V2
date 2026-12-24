// The site is made of the same water as the apps: copies its source, its letters and the touchable app.
// The site keeps its own liquid.ts and shaders.ts: they still hold the dish and the globe, which the apps no longer draw.
// Run after `npx vite build -c vite.preview.config.ts && node preview/single.mjs` in desktop/.
import fs from 'node:fs';
const from = '../desktop/src/water/';
for (const f of ['mirror.ts']) fs.writeFileSync(`src/water/${f}`, `// Copied from desktop/src/water by scripts/copy-water.mjs. Change it there.\n${fs.readFileSync(from + f, 'utf8')}`);
fs.copyFileSync('../desktop/src/assets/fonts/anek_latin.woff2', 'public/fonts/anek_latin.woff2');
fs.copyFileSync('../desktop/preview-dist/groove-water.html', 'public/app/index.html');
console.log('water copied');
