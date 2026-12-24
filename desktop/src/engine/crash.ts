/** Tells the Groove team what broke, so it can be fixed: what happened, on which page, in which version. Nothing about your music. */
let told = 0;
const seen = new Set<string>();
export function reportCrash(where: string, error: unknown, parts = '') {
  const message = error instanceof Error ? `${error.name}: ${error.message}` : String(error || 'Unknown');
  const stack = `${(error instanceof Error && error.stack) || ''}\n${parts}`.trim().slice(0, 4000);
  try {
    void window.grooveDesktop?.window?.reportError?.(where, `${message}\n${stack}`);
  } catch {
    /* The log is a bonus. */
  }
  // The same crash once, and never more than a few.
  if (seen.has(message + where) || told >= 5) return;
  seen.add(message + where);
  told++;
  try {
    void window.grooveDesktop?.cloud?.social('POST', '/api/activity', { crash: { where, message: message.slice(0, 300), stack } }).catch(() => {});
  } catch {
    /* Signed out or offline: it stays in the log. */
  }
}
