import Link from 'next/link';
import type { Metadata } from 'next';
import release from '@/release.json';
import { Footer, Logo } from '@/components/Site';

export const metadata: Metadata = {
  title: 'Privacy, Groove',
  description: 'What Groove keeps about you, who can see it, where it goes, and how to delete it.',
};

export default function PrivacyPage() {
  return (
    <>
      <header className="mx-auto flex max-w-[860px] items-center gap-3 px-5 pt-6">
        <Link href="/" className="cream press flex h-10 items-center gap-2 rounded-full pl-2 pr-4 text-[14px] font-bold">
          <Logo size={24} /> Groove
        </Link>
      </header>
      <main className="relative z-[1] mx-auto max-w-[860px] px-5 pb-10 pt-10">
        <h1 className="hk m-0 text-[clamp(40px,6vw,64px)] leading-none">Privacy</h1>
        <p className="m-0 mt-3 text-[17px] ink2">For Groove 6.3 and later. Last changed 24 December 2026.</p>
        <section className="satin legal mt-8">
          <h2>In short</h2>
          <ul>
            <li>Groove needs an account, and it keeps your library, what you play and what you search for with that account.</li>
            <li>The people who run Groove can see that, and they can read messages. Don’t send anything in Groove that they shouldn’t see.</li>
            <li>There are no ads, and nothing is sold.</li>
            <li>You can delete everything yourself, in the app, at any time.</li>
          </ul>

          <h2>What Groove keeps</h2>
          <ul>
            <li><b>Your account.</b> Email, username, picture colour, and your password in a form that can’t be turned back into the password. If you sign in with Google, the ID Google gives us instead.</li>
            <li><b>Your library.</b> Playlists, liked and hidden songs, saved albums, folders, artists you follow, lyric timing fixes and settings.</li>
            <li><b>What you listen to.</b> Each song, when, and for how long. This makes your year, your history and your suggestions. Friends can see it only if you let them.</li>
            <li><b>What you search for</b>, until you clear it.</li>
            <li><b>Social things.</b> Friends, requests, messages, song boxes, Blends, Jam rooms, and what you post in Community.</li>
            <li><b>Groove AI.</b> Your chat with it and what it answered.</li>
            <li><b>Your devices.</b> A random ID for each one, and an address for notifications if you allow them.</li>
            <li><b>Crashes.</b> If something in the app breaks: what broke, on which page, in which version and on which phone model, for 30 days. Nothing about your music.</li>
          </ul>
          <p>In a private session, nothing you play or search for is saved or shown to anyone.</p>

          <h2>Who can see it</h2>
          <ul>
            <li><b>Friends</b> see what you’re playing and how much you listen, unless you turn that off in Settings, under Privacy.</li>
            <li><b>Everyone on Groove</b> can see your username, playlists you make public, and what you post in Community.</li>
            <li><b>The people who run Groove</b> can see accounts, libraries, plays, searches, AI chats and messages. They use that to keep Groove working and to deal with reports.</li>
          </ul>

          <h2>What goes to others</h2>
          <ul>
            <li><b>YouTube.</b> Music comes straight from YouTube to your device, so YouTube sees your internet address and what is played, as when you open its website.</li>
            <li><b>Google Gemini.</b> When you use Groove AI, your question goes to Google with the songs it is about and a summary of your taste. Your name and email don’t. You can turn Groove AI off in Settings.</li>
            <li><b>Lyrics, covers and skipping.</b> The song’s name goes to LRCLIB, Apple’s cover search and SponsorBlock. Nothing about you does.</li>
            <li><b>Notifications</b> on Android travel through Google Firebase.</li>
            <li><b>Playlists you import</b> are read from Spotify, YouTube, Apple Music or JioSaavn. If you connect a Google account, Groove can only read your YouTube playlists, and that sign-in stays on your device, encrypted.</li>
            <li><b>Discord</b> shows what you’re playing only if you switch that on (Windows).</li>
            <li>Groove’s server runs on Vercel, and its database is MongoDB Atlas. They store the data for us.</li>
          </ul>

          <h2>What stays on your device</h2>
          <ul>
            <li>Your own music files and saved songs. Groove never uploads them, or where they are.</li>
            <li>Copies of pages you have opened, so they come up at once and without internet. Yours are forgotten when you sign out.</li>
            <li>The microphone, which is used only while you sing along. It gives you a score; nothing is recorded or sent.</li>
          </ul>

          <h2>How long it’s kept</h2>
          <ul>
            <li>Your account, library, plays and messages: until you delete them or your account.</li>
            <li>A log of what you did in the app: 60 days. Requests to Groove AI: 90 days. Notifications: 120 days. What you did in Hooks: 180 days.</li>
            <li>Jam rooms: a few hours after everyone has gone.</li>
          </ul>

          <h2>Deleting it</h2>
          <p>
            In Settings, open your account and choose Delete account. Your library, plays, searches, messages, friendships, AI chats, public playlists and posts are erased from the server at once and can’t be brought back. Copies of a
            public playlist that other people saved stay in their libraries. Word timings your PC worked out for a song stay too, without your name on them.
          </p>
          <p>You can also save a copy of your library first, in Settings, under Backup.</p>
        </section>
      </main>
      <Footer version={release.version} />
    </>
  );
}
