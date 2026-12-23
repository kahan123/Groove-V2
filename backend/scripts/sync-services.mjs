// Copies the main API's shared code (backend/lib) into each service before it is tested or deployed.
// Edit the files in backend/lib, never the copies.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const lib = path.join(here, '..', 'lib');
const services = path.join(here, '..', '..', 'services');
for (const name of fs.readdirSync(services)) {
  const target = path.join(services, name, 'lib');
  if (!fs.existsSync(path.join(services, name, 'package.json'))) continue;
  fs.mkdirSync(target, { recursive: true });
  for (const file of fs.readdirSync(lib)) {
    if (!file.endsWith('.js')) continue;
    const src = fs.readFileSync(path.join(lib, file), 'utf8');
    fs.writeFileSync(path.join(target, file), `// COPIED from backend/lib/${file} by backend/scripts/sync-services.mjs. Edit the original.\n${src}`);
  }
  console.log(`shared code copied into services/${name}/lib`);
}
