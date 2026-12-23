import base from './vite.phone.config';
/** The phone screens with a pretend phone underneath, for checking on a PC. */
export default { ...(base as object), build: { outDir: '../preview-dist', emptyOutDir: true, target: 'chrome90', rollupOptions: { input: 'phone/sim.html' } } };
