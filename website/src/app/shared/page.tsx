import type { Metadata } from 'next';
import { SharedPlaylist } from '@/components/Link';

export const metadata: Metadata = { title: 'A playlist on Groove', description: 'Someone shared a playlist with you.', robots: { index: false } };

export default function Page() {
  return <SharedPlaylist />;
}
