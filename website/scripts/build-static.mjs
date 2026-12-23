// Static export for Render, without needing cross-env: runs `next build` with STATIC_EXPORT=1.
import { spawnSync } from 'node:child_process';
const r = spawnSync('npx', ['next', 'build'], { stdio: 'inherit', shell: true, env: { ...process.env, STATIC_EXPORT: '1' } });
process.exit(r.status ?? 1);
