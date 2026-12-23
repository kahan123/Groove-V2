import React, { useMemo } from 'react';
import qrcode from 'qrcode-generator';

/** A code another phone's camera can read. Always dark on light: scanners need the contrast. */
export function Qr({ text, size = 200, label }: { text: string; size?: number; label: string }) {
  const { path, n } = useMemo(() => {
    const q = qrcode(0, 'M');
    q.addData(text);
    q.make();
    const n = q.getModuleCount();
    let path = '';
    for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) if (q.isDark(r, c)) path += `M${c} ${r}h1v1h-1z`;
    return { path, n };
  }, [text]);
  return (
    <svg role="img" aria-label={label} width={size} height={size} viewBox={`-3 -3 ${n + 6} ${n + 6}`} shapeRendering="crispEdges" className="block flex-none rounded-[16px]" style={{ background: '#fff', maxWidth: '100%' }}>
      <path d={path} fill="#0b0b0b" />
    </svg>
  );
}
export const SITE = 'https://groove-studio-app.vercel.app';
export const friendLink = (id: string) => `${SITE}/open/?friend=${encodeURIComponent(id)}`;
