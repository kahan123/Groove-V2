import type { Metadata } from 'next';
import { OpenInApp } from '@/components/Link';

export const metadata: Metadata = { title: 'Open in Groove', description: 'Join a Jam or add a friend.', robots: { index: false } };

export default function Page() {
  return <OpenInApp />;
}
