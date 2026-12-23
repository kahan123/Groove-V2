const CSP_POLICY = [
  "default-src 'self'",
  "script-src 'self' 'unsafe-inline'",
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' data: blob: https:",
  "media-src 'self' blob: data:",
  "frame-src 'self'",
  "font-src 'self' data:",
  "connect-src 'self' blob: https://*.vercel.app https://*.onrender.com",
  "frame-ancestors 'self'",
  "base-uri 'self'",
  "form-action 'self'",
].join('; ');

/** @type {import('next').NextConfig} */
const staticExport = process.env.STATIC_EXPORT === '1';

const nextConfig = {
  // A plain static site for Render (STATIC_EXPORT=1); redirects and headers then live in render.yaml.
  ...(staticExport ? { output: 'export', trailingSlash: true } : {}),
  images: {
    unoptimized: true,
  },
  ...(staticExport ? {} : { redirects, headers }),
};

async function redirects() {
  return [
    { source: '/downloads/Groove-Setup-v5.0.1.exe', destination: '/downloads/Groove-Setup-v5.0.2.exe', permanent: false },
    { source: '/downloads/Groove-v5.0.1-release.apk', destination: '/downloads/Groove-v5.0.2-release.apk', permanent: false },
    { source: '/downloads/Groove-Setup-v4.5.0.exe', destination: '/downloads/Groove-Setup-v5.0.2.exe', permanent: false },
    { source: '/downloads/Groove-v4.5.0-release.apk', destination: '/downloads/Groove-v5.0.2-release.apk', permanent: false },
    { source: '/downloads/Groove-Setup-v4.4.0.exe', destination: '/downloads/Groove-Setup-v5.0.2.exe', permanent: false },
    { source: '/downloads/Groove-v4.4.0-release.apk', destination: '/downloads/Groove-v5.0.2-release.apk', permanent: false },
    { source: '/downloads/Groove-v4.0.5-release.apk', destination: '/downloads/Groove-v5.0.2-release.apk', permanent: false },
    { source: '/downloads/Groove-v4.1.0-release.apk', destination: '/downloads/Groove-v5.0.2-release.apk', permanent: false },
    { source: '/downloads/Groove-v4.2.0-release.apk', destination: '/downloads/Groove-v5.0.2-release.apk', permanent: false },
    { source: '/downloads/Groove-v4.3.0-release.apk', destination: '/downloads/Groove-v5.0.2-release.apk', permanent: false },
    { source: '/downloads/latest.apk', destination: '/downloads/Groove-v5.0.2-release.apk', permanent: false },
    { source: '/downloads/latest.exe', destination: '/downloads/Groove-Setup-v5.0.2.exe', permanent: false },
    // The old web player page is gone; anyone with a bookmark lands on the home page.
    { source: '/player', destination: '/', permanent: false },
    { source: '/player/:path*', destination: '/', permanent: false },
  ];
}

async function headers() {
  return [
    {
      source: '/:path*',
      headers: [
        { key: 'Content-Security-Policy', value: CSP_POLICY },
        { key: 'Strict-Transport-Security', value: 'max-age=31536000; includeSubDomains' },
        { key: 'X-Frame-Options', value: 'SAMEORIGIN' },
        { key: 'X-Content-Type-Options', value: 'nosniff' },
        { key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin' },
        { key: 'Permissions-Policy', value: 'camera=(), microphone=(), geolocation=()' },
      ],
    },
    {
      source: '/.well-known/assetlinks.json',
      headers: [
        { key: 'Content-Type', value: 'application/json' },
        { key: 'Cache-Control', value: 'public, max-age=3600' },
      ],
    },
    {
      source: '/downloads/:path*.apk',
      headers: [
        { key: 'Content-Type', value: 'application/vnd.android.package-archive' },
        { key: 'Content-Disposition', value: 'attachment' },
        { key: 'X-Content-Type-Options', value: 'nosniff' },
        { key: 'Cache-Control', value: 'no-store, no-cache, must-revalidate, max-age=0' },
      ],
    },
    {
      source: '/downloads/:path*.exe',
      headers: [
        { key: 'Content-Type', value: 'application/vnd.microsoft.portable-executable' },
        { key: 'Content-Disposition', value: 'attachment' },
        { key: 'X-Content-Type-Options', value: 'nosniff' },
      ],
    },
    {
      source: '/api/version',
      headers: [
        { key: 'Cache-Control', value: 'no-store, no-cache, must-revalidate, max-age=0' },
        { key: 'CDN-Cache-Control', value: 'no-store' },
        { key: 'Vercel-CDN-Cache-Control', value: 'no-store' },
      ],
    },
  ];
}

export default nextConfig;
