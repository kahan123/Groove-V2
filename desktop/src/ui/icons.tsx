/* Generated from the Groove design canvas sprite (24-unit grid, 1.8 stroke, round caps). */
import React from 'react';

const ICONS = {
  play: ['0 0 24 24', `<path d="M7 4.5v15l12.5-7.5z" fill="currentColor"></path>`],
  pause: ['0 0 24 24', `<rect x="6" y="4.5" width="4" height="15" rx="1.2" fill="currentColor"></rect><rect x="14" y="4.5" width="4" height="15" rx="1.2" fill="currentColor"></rect>`],
  next: ['0 0 24 24', `<path d="M5 5v14l10-7z" fill="currentColor"></path><path d="M19 5v14"></path>`],
  previous: ['0 0 24 24', `<path d="M19 5v14L9 12z" fill="currentColor"></path><path d="M5 5v14"></path>`],
  shuffle: ['0 0 24 24', `<path d="M16 3h5v5M4 20 21 3M21 16v5h-5M15 15l6 6M4 4l5 5"></path>`],
  repeat: ['0 0 24 24', `<path d="m17 2 4 4-4 4M3 11v-1a4 4 0 0 1 4-4h14M7 22l-4-4 4-4M21 13v1a4 4 0 0 1-4 4H3"></path>`],
  star: ['0 0 24 24', `<path d="m12 3 2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z"></path>`],
  bolt: ['0 0 24 24', `<path d="M13 2 4.5 13.5H11L10 22l8.5-11.5H12z"></path>`],
  heart: ['0 0 24 24', `<path d="M12 20.5 4.6 13.2A5 5 0 0 1 12 6.6a5 5 0 0 1 7.4 6.6z"></path>`],
  thumbDown: ['0 0 24 24', `<path d="M17 14V2M9 18.1 10 14H4.2a2 2 0 0 1-1.9-2.6l2.3-8A2 2 0 0 1 6.5 2H20a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-2.8a2 2 0 0 0-1.8 1.1L12 22a3.1 3.1 0 0 1-3-3.9Z"></path>`],
  search: ['0 0 24 24', `<circle cx="11" cy="11" r="7"></circle><path d="m21 21-4.3-4.3"></path>`],
  equalizer: ['0 0 24 24', `<path d="M4 21v-7M4 10V3M12 21v-9M12 8V3M20 21v-5M20 12V3M1 14h6M9 8h6M17 16h6"></path>`],
  more: ['0 0 24 24', `<circle cx="5" cy="12" r="1.4" fill="currentColor"></circle><circle cx="12" cy="12" r="1.4" fill="currentColor"></circle><circle cx="19" cy="12" r="1.4" fill="currentColor"></circle>`],
  chevronDown: ['0 0 24 24', `<path d="m6 9 6 6 6-6"></path>`],
  chevronUp: ['0 0 24 24', `<path d="m6 15 6-6 6 6"></path>`],
  chevronRight: ['0 0 24 24', `<path d="m9 6 6 6-6 6"></path>`],
  chevronLeft: ['0 0 24 24', `<path d="m15 6-6 6 6 6"></path>`],
  home: ['0 0 24 24', `<path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"></path>`],
  explore: ['0 0 24 24', `<circle cx="12" cy="12" r="9"></circle><path d="m15.5 8.5-2 5-5 2 2-5z"></path>`],
  library: ['0 0 24 24', `<path d="M4 4v16M9 4v16M14 4l5 16"></path>`],
  download: ['0 0 24 24', `<path d="M12 3v12M7 10l5 5 5-5M5 21h14"></path>`],
  upload: ['0 0 24 24', `<path d="M12 21V9M7 14l5-5 5 5M5 3h14"></path>`],
  link: ['0 0 24 24', `<path d="M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7"></path><path d="M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7"></path>`],
  add: ['0 0 24 24', `<path d="M12 5v14M5 12h14"></path>`],
  moon: ['0 0 24 24', `<path d="M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5Z"></path>`],
  mic: ['0 0 24 24', `<rect x="9" y="2" width="6" height="12" rx="3"></rect><path d="M5 11a7 7 0 0 0 14 0M12 18v4"></path>`],
  close: ['0 0 24 24', `<path d="M18 6 6 18M6 6l12 12"></path>`],
  check: ['0 0 24 24', `<path d="m5 12 5 5 9-10"></path>`],
  share: ['0 0 24 24', `<circle cx="18" cy="5" r="3"></circle><circle cx="6" cy="12" r="3"></circle><circle cx="18" cy="19" r="3"></circle><path d="m8.6 13.5 6.8 4M15.4 6.5l-6.8 4"></path>`],
  refresh: ['0 0 24 24', `<path d="M21 12a9 9 0 0 1-15.5 6.3L3 16M3 12a9 9 0 0 1 15.5-6.3L21 8M21 3v5h-5M3 21v-5h5"></path>`],
  queue: ['0 0 24 24', `<path d="M3 6h13M3 12h13M3 18h9M19 14v7M15.5 17.5h7"></path>`],
  users: ['0 0 24 24', `<circle cx="9" cy="8" r="4"></circle><path d="M2 21a7 7 0 0 1 14 0M16 3.5a4 4 0 0 1 0 8M22 21a7 7 0 0 0-4-6.3"></path>`],
  user: ['0 0 24 24', `<circle cx="12" cy="8" r="4"></circle><path d="M4 21a8 8 0 0 1 16 0"></path>`],
  radio: ['0 0 24 24', `<circle cx="12" cy="12" r="2"></circle><path d="M16.2 7.8a6 6 0 0 1 0 8.4M7.8 16.2a6 6 0 0 1 0-8.4M19.1 4.9a10 10 0 0 1 0 14.2M4.9 19.1a10 10 0 0 1 0-14.2"></path>`],
  eye: ['0 0 24 24', `<path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12Z"></path><circle cx="12" cy="12" r="3"></circle>`],
  lock: ['0 0 24 24', `<rect x="4" y="11" width="16" height="10" rx="2"></rect><path d="M8 11V7a4 4 0 0 1 8 0v4"></path>`],
  mail: ['0 0 24 24', `<rect x="3" y="5" width="18" height="14" rx="2"></rect><path d="m3 7 9 6 9-6"></path>`],
  folder: ['0 0 24 24', `<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"></path>`],
  grid: ['0 0 24 24', `<rect x="3" y="3" width="7" height="7" rx="2"></rect><rect x="14" y="3" width="7" height="7" rx="2"></rect><rect x="3" y="14" width="7" height="7" rx="2"></rect><rect x="14" y="14" width="7" height="7" rx="2"></rect>`],
  listView: ['0 0 24 24', `<path d="M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01"></path>`],
  settings: ['0 0 24 24', `<circle cx="12" cy="12" r="3"></circle><path d="M12 2v3M12 19v3M4.9 4.9 7 7M17 17l2.1 2.1M2 12h3M19 12h3M4.9 19.1 7 17M17 7l2.1-2.1"></path>`],
  shield: ['0 0 24 24', `<path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10Z"></path>`],
  megaphone: ['0 0 24 24', `<path d="m3 11 15-6v14L3 13z"></path><path d="M7 13.5V18a2 2 0 0 0 4 0v-3"></path>`],
  timer: ['0 0 24 24', `<circle cx="12" cy="13" r="8"></circle><path d="M12 9v4l2 2M9 2h6"></path>`],
  alarm: ['0 0 24 24', `<circle cx="12" cy="13" r="8"></circle><path d="M12 9v4l2 2M5 3 2 6M22 6l-3-3"></path>`],
  trash: ['0 0 24 24', `<path d="M3 6h18M8 6V4h8v2M6 6l1 15h10l1-15"></path>`],
  edit: ['0 0 24 24', `<path d="M17 3l4 4L8 20H4v-4z"></path>`],
  vinyl: ['0 0 24 24', `<circle cx="12" cy="12" r="9"></circle><circle cx="12" cy="12" r="2.5"></circle>`],
  image: ['0 0 24 24', `<rect x="3" y="3" width="18" height="18" rx="4"></rect><circle cx="9" cy="9" r="2"></circle><path d="m21 15-5-5L5 21"></path>`],
  lyrics: ['0 0 24 24', `<path d="M4 6h16M4 11h16M4 16h10"></path>`],
  translate: ['0 0 24 24', `<path d="M4 5h8M8 3v2M6 5c0 4 3 7 6 8M10 5c0 3-2 6-6 8M13 21l4-10 4 10M14.5 17h5"></path>`],
  wifiOff: ['0 0 24 24', `<path d="M2 2l20 20M8.5 16.5a5 5 0 0 1 7 0M5 13a10 10 0 0 1 5-2.8M19 13a10 10 0 0 0-2-1.6M2 8.8a15 15 0 0 1 4.2-2.6M22 8.8A15 15 0 0 0 11 5M12 20h.01"></path>`],
  winMinimize: ['0 0 24 24', `<path d="M5 12h14"></path>`],
  winMaximize: ['0 0 24 24', `<rect x="5" y="5" width="14" height="14" rx="2.5"></rect>`],
  expand: ['0 0 24 24', `<path d="M14 4h6v6M20 4l-7 7M10 20H4v-6M4 20l7-7"></path>`],
  shrink: ['0 0 24 24', `<path d="M20 10h-6V4M14 10l7-7M4 14h6v6M10 14l-7 7"></path>`],
  phone: ['0 0 24 24', `<rect x="6" y="2" width="12" height="20" rx="3"></rect><path d="M11 18h2"></path>`],
  desktop: ['0 0 24 24', `<rect x="2" y="4" width="20" height="13" rx="2"></rect><path d="M8 21h8M12 17v4"></path>`],
  activity: ['0 0 24 24', `<path d="M3 12h4l3-8 4 16 3-8h4"></path>`],
  history: ['0 0 24 24', `<path d="M3 12a9 9 0 1 0 3-6.7L3 8"></path><path d="M3 3v5h5M12 7v5l3 2"></path>`],
  chat: ['0 0 24 24', `<path d="M4 5.5A2.5 2.5 0 0 1 6.5 3h11A2.5 2.5 0 0 1 20 5.5v8a2.5 2.5 0 0 1-2.5 2.5H10l-5 4v-4.2A2.5 2.5 0 0 1 4 13.5z"></path><path d="M8.5 9.5h7M8.5 12.5h4"></path>`],
  sparkle: ['0 0 24 24', `<path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z"></path><path d="M19 16v4M17 18h4"></path>`],
  signOut: ['0 0 24 24', `<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9"></path>`],
  cloud: ['0 0 24 24', `<path d="M7 18a5 5 0 1 1 .9-9.9A6 6 0 0 1 19 10a4 4 0 0 1-1 8z"></path>`],
  volume: ['0 0 24 24', `<path d="M11 5 6 9H3v6h3l5 4z"></path><path d="M15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14"></path>`],
  pin: ['0 0 24 24', `<path d="M12 17v5M8 3h8l-1 6 3 4H6l3-4z"></path>`],
  copy: ['0 0 24 24', `<rect x="8" y="8" width="13" height="13" rx="3"></rect><path d="M16 8V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h3"></path>`],
  sort: ['0 0 24 24', `<path d="M3 6h12M3 12h8M3 18h4M17 4v16M14 17l3 3 3-3"></path>`],
  music: ['0 0 24 24', `<path d="M9 18V5l11-2v13"></path><circle cx="6" cy="18" r="3"></circle><circle cx="17" cy="16" r="3"></circle>`],
  wave: ['0 0 24 24', `<path d="M2 12h2M6 8v8M10 4v16M14 7v10M18 10v4M22 12h0"></path>`],
  drag: ['0 0 24 24', `<path d="M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01" stroke-width="3.2"></path>`],
  skip: ['0 0 24 24', `<path d="M5 5v14l8-7zM13 5v14l8-7z"></path>`],
  globe: ['0 0 24 24', `<circle cx="12" cy="12" r="9"></circle><path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"></path>`],
  google: ['0 0 48 48', `<g stroke="none"><path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"></path><path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"></path><path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"></path><path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"></path></g>`],
} as const;

export type IconName = keyof typeof ICONS;

export function Icon({ name, size = 20, className = '', style, title }: { name: IconName; size?: number; className?: string; style?: React.CSSProperties; title?: string }) {
  const [viewBox, body] = ICONS[name];
  return (
    <svg
      className={`i ic-${name} ${className}`}
      width={size}
      height={size}
      viewBox={viewBox}
      style={style}
      aria-hidden={title ? undefined : true}
      role={title ? 'img' : undefined}
      aria-label={title}
      dangerouslySetInnerHTML={{ __html: body }}
    />
  );
}
