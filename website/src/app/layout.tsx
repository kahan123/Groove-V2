import type { Metadata, Viewport } from 'next';
import './globals.css';

export const viewport: Viewport = {
  width: 'device-width',
  initialScale: 1,
  viewportFit: 'cover',
  themeColor: '#05060a',
};

export const metadata: Metadata = {
  title: 'Groove, music for Android and Windows',
  description:
    'Stream anything, bring your playlists from Spotify and YouTube Music, and pick up on your PC exactly where your phone left off. Free for Android and Windows.',
  icons: { icon: '/favicon.svg' },
  openGraph: {
    title: 'Groove, music for Android and Windows',
    description: 'Stream, import your playlists, and keep your phone and PC in sync.',
    type: 'website',
  },
};

// Applies the saved Dark/Light choice before first paint so the page never flashes.
const THEME_BOOT = `try{var t=localStorage.getItem('groove-theme');document.documentElement.setAttribute('data-theme',t==='light'?'light':'dark')}catch(e){document.documentElement.setAttribute('data-theme','dark')}`;

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return (
    <html lang="en" data-theme="dark" suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: THEME_BOOT }} />
        <link rel="preload" href="/fonts/anek_latin.woff2" as="font" type="font/woff2" crossOrigin="anonymous" />
      </head>
      <body>{children}</body>
    </html>
  );
}
