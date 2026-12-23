import type { SongAnalysis } from '../src/audio/analysis';
import type { LyricLine, Track } from '../electron/types';
/* Reading a whole song just to draw its shape is too much work for a phone, so there it's a plain waterline. */
export const mapSong = async (_t: Track): Promise<SongAnalysis | null> => null;
export const songMapNow = (_id?: string | null): SongAnalysis | null => null;
export const useSongMap = (_t: Track | null | undefined, _want = true): SongAnalysis | null => null;
/** Word times come from someone's PC through the server; a phone only shows them. */
export const listenForWords = async (_t: Track, _l: LyricLine[]): Promise<number[][] | null> => null;
