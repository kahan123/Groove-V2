import { Site, type Release } from '@/components/Site';
import release from '@/release.json';

/*
 * The download details (version, links, sizes, checksums) come from src/release.json, which the
 * release step writes. The site is a plain static export, so it can be hosted anywhere.
 */
export default function HomePage() {
  const r: Release = { version: release.version, android: release.android, windows: release.windows, certDigest: release.certDigest };
  return <Site release={r} />;
}
