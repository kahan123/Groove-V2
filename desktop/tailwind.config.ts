import type { Config } from 'tailwindcss';

const config: Config = {
  content: ['./index.html', './src/**/*.{js,ts,jsx,tsx}'],
  theme: {
    extend: {
      colors: {
        clay: {
          canvas: 'var(--clay-canvas)',
          surface: 'var(--clay-surface)',
          elevated: 'var(--clay-surface-elevated)',
          well: 'var(--clay-well)',
          'well-deep': 'var(--clay-well-deep)',
          ink: 'var(--clay-ink-primary)',
          'ink-secondary': 'var(--clay-ink-secondary)',
          'ink-muted': 'var(--clay-ink-muted)',
          'ink-dark': 'var(--clay-ink-on-bright)',
          porcelain: '#E9E3D8',
          persimmon: '#F0674A',
          cobalt: '#5C7CF2',
          amethyst: '#9E7CF4',
          jade: '#34C98F',
          saffron: '#F2AE3D',
          rose: '#EE6890',
          lagoon: '#2FC2B4',
        },
      },
      borderRadius: {
        'clay-console': '30px',
        'clay-tray': '26px',
        'clay-card': '20px',
        'clay-tile': '16px',
        'clay-small': '12px',
        'clay-art': '10px',
      },
      fontFamily: {
        display: ['"Hanken Grotesk"', 'sans-serif'],
        sans: ['"Hanken Grotesk"', 'sans-serif'],
        mono: ['"IBM Plex Mono"', 'monospace'],
      },
      transitionTimingFunction: {
        emphasized: 'cubic-bezier(0.2, 0, 0, 1)',
        'emphasized-decel': 'cubic-bezier(0.05, 0.7, 0.1, 1)',
      },
    },
  },
  plugins: [],
};

export default config;
