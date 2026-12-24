// After packing: leaves out the Windows part that only WebGPU uses. Groove draws its water with WebGL.
const fs = require('node:fs');
const path = require('node:path');
exports.default = async ({ appOutDir }) => {
  for (const f of ['dxcompiler.dll', 'dxil.dll']) fs.rmSync(path.join(appOutDir, f), { force: true });
};
