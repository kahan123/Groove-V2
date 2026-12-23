import Link from 'next/link';
import type { Metadata } from 'next';
import release from '@/release.json';
import { Footer, Logo } from '@/components/Site';

export const metadata: Metadata = {
  title: 'Terms of Service — Groove Music Studio',
  description: 'Terms of use, third-party services, and licensing information for Groove Music Studio.',
};

export default function TermsPage() {
  return (
    <>
      <header className="mx-auto flex max-w-[860px] items-center gap-3 px-5 pt-6">
        <Link href="/" className="cream press flex h-10 items-center gap-2 rounded-full pl-2 pr-4 text-[14px] font-bold">
          <Logo size={24} /> Groove
        </Link>
      </header>
      <main className="relative z-[1] mx-auto max-w-[860px] px-5 pb-10 pt-10">
        <div className="mono bronze-ink">Effective December 6, 2026</div>
        <h1 className="hk m-0 mt-3 text-[clamp(40px,6vw,64px)] leading-none">Terms of Service</h1>
        <section className="satin legal mt-8 rounded-[28px] px-6 pb-6 pt-1 sm:px-9">
        <h2>1. License &amp; Acceptable Use</h2>
        <p>
          Groove Music Studio is provided for personal audio playback, library management, DSP customization, and
          cross-device synchronization of music and playlists you own or have lawful access to.
        </p>

        <h2>2. Third-Party Services &amp; Trademarks</h2>
        <p>
          Spotify, YouTube, YouTube Music, Google, Android, and Windows are trademarks of their respective owners.
          Groove Music Studio is an independent client and is not endorsed by or affiliated with Spotify AB or Google LLC.
          When connecting external accounts, you are responsible for complying with those services&apos; applicable terms.
        </p>

        <h2>3. Availability &amp; Warranty Disclaimer</h2>
        <p>
          The software and cloud sync services are provided &quot;as is&quot; without warranties of uninterrupted availability,
          specific stream availability, or fitness for a particular purpose. Always keep local backups (JSON export is
          built into both Android and Desktop settings) of critical playlists and metadata.
        </p>

        <h2>4. Security &amp; Integrity</h2>
        <p>
          Only install Groove binaries obtained directly from official Groove release channels and verify published SHA-256
          checksums and Android signing fingerprints prior to installation.
        </p>
      </section>
      </main>
      <Footer version={release.version} />
    </>
  );
}
