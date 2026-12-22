import { Capacitor } from "@capacitor/core";
import type { AudioFormat, Track } from "../types";
import {
  AetherPlayer,
  type AndroidAudio,
  type AndroidScanResult,
} from "./aetherPlayer";
import { getDB } from "./db";

export const ANDROID_SCAN_PAGE_SIZE = 100;

export const isAndroidLibrary = () =>
  Capacitor.isNativePlatform() && Capacitor.getPlatform() === "android";

function formatForAudio(name: string, mime: string): AudioFormat {
  const ext = name.split(".").pop()?.toLowerCase();
  if (ext === "flac" || mime.includes("flac")) return "FLAC";
  if (ext === "wav" || mime.includes("wav")) return "WAV";
  if (ext === "alac" || mime.includes("alac")) return "ALAC";
  if (ext === "mp3" || mime === "audio/mpeg") return "MP3";
  if (["m4a", "aac", "mp4"].includes(ext || "") || /aac|mp4/.test(mime)) return "AAC";
  if (["ogg", "oga", "opus"].includes(ext || "") || /ogg|opus/.test(mime)) return "OGG";
  if (["dsf", "dff"].includes(ext || "")) return "DSD";
  return "OTHER";
}

const clean = (value: string | null, fallback: string) =>
  value && value !== "<unknown>" ? value.slice(0, 500) : fallback;

export function mediaTrack(audio: AndroidAudio, previous?: Track): Track {
  const name = audio.name || "Unknown audio";
  const discovered: Track = {
    id: audio.id,
    sourceUri: audio.uri,
    title: clean(audio.title, name.replace(/\.[^.]+$/, "")),
    artist: clean(audio.artist, "Unknown artist"),
    album: clean(audio.album, "Unknown album"),
    duration: Math.max(0, (audio.duration || 0) / 1000),
    format: formatForAudio(name, audio.mimeType || ""),
    bitrate: "Unknown resolution",
    isHiRes: false,
    addedAt: audio.addedAt > 0 ? audio.addedAt * 1000 : Date.now(),
    playCount: 0,
    originalFileName: name.slice(0, 500),
    fileSizeMB: Math.max(0, audio.size || 0) / 1048576,
  };
  // Keep user-edited tags and play history, while refreshing file properties.
  return previous ? { ...discovered, ...previous, sourceUri: audio.uri,
    duration: discovered.duration, fileSizeMB: discovered.fileSizeMB,
    originalFileName: discovered.originalFileName, format: discovered.format } : discovered;
}

async function hiddenTrackIds(tx: any): Promise<Set<string>> {
  const hidden = (await tx.objectStore("kv").get("hiddenMediaTracks") as string[] | undefined) || [];
  return new Set(hidden);
}

/** Write one bounded page without loading the whole library into JS memory. */
async function mergeAndroidLibraryPage(tracks: AndroidAudio[]): Promise<void> {
  const db = await getDB();
  const tx = db.transaction(["tracks", "kv"], "readwrite");
  const store = tx.objectStore("tracks");
  const hidden = await hiddenTrackIds(tx);
  for (const audio of tracks) {
    if (hidden.has(audio.id)) {
      // A hidden MediaStore item must stay hidden after subsequent scans.
      await store.delete(audio.id);
      continue;
    }
    const previous = await store.get(audio.id) as Track | undefined;
    await store.put(mediaTrack(audio, previous));
  }
  await tx.done;
}

/** Remove missing files only after every mounted volume has been scanned. */
async function finishAndroidLibraryScan(
  seen: Set<string>,
  volumes: string[],
): Promise<void> {
  const db = await getDB();
  const tx = db.transaction("tracks", "readwrite");
  const store = tx.objectStore("tracks");
  let cursor = await store.openCursor();
  while (cursor) {
    const track = cursor.value as Track;
    if (
      track.sourceUri &&
      volumes.some((volume) => track.id.startsWith(`media-${volume}-`)) &&
      !seen.has(track.id)
    ) {
      await cursor.delete();
    }
    cursor = await cursor.continue();
  }
  await tx.done;
}

/**
 * Reconcile a complete legacy scan. Native Android uses the paged path below;
 * this function remains useful for tests and older plugin doubles.
 */
export async function reconcileAndroidLibrary(tracks: AndroidAudio[], volumes: string[]): Promise<void> {
  const db = await getDB();
  const tx = db.transaction(["tracks", "kv"], "readwrite");
  const store = tx.objectStore("tracks");
  const existing = await store.getAll() as Track[];
  const hidden = await hiddenTrackIds(tx);
  const byId = new Map(existing.map(track => [track.id, track]));
  const seen = new Set(tracks.map(track => track.id));
  for (const audio of tracks) {
    if (hidden.has(audio.id)) await store.delete(audio.id);
    else await store.put(mediaTrack(audio, byId.get(audio.id)));
  }
  // Do not remove entries on disconnected SD cards; their volume was not scanned.
  for (const track of existing) {
    if (track.sourceUri && volumes.some(volume => track.id.startsWith(`media-${volume}-`)) && !seen.has(track.id)) {
      await store.delete(track.id);
    }
  }
  await tx.done;
}

function validScanResult(result: AndroidScanResult): asserts result is AndroidScanResult & {
  tracks: AndroidAudio[];
  volumes: string[];
} {
  if (!result.tracks || !result.volumes) throw new Error("Incomplete Android media scan");
}

/** Reconcile only complete successful scans; never touch original device files. */
export async function scanAndroidLibrary(
  requestPermission: boolean,
  scan = AetherPlayer.scanAudio,
): Promise<"granted" | "denied"> {
  let result = await scan({ requestPermission, limit: ANDROID_SCAN_PAGE_SIZE });
  if (result.permission !== "granted") return "denied";
  validScanResult(result);

  // Compatibility with the original single-payload plugin/test implementation.
  if (!result.paged) {
    await reconcileAndroidLibrary(result.tracks, result.volumes);
    return "granted";
  }

  const seen = new Set<string>();
  const requestedCursors = new Set<string>();
  let volumes = result.volumes;

  while (true) {
    validScanResult(result);
    volumes = result.volumes;
    for (const audio of result.tracks) seen.add(audio.id);
    await mergeAndroidLibraryPage(result.tracks);

    const next = result.next;
    if (!next) break;
    const cursorKey = `${next.volume}:${next.afterId}`;
    if (requestedCursors.has(cursorKey)) {
      throw new Error("Android media scan returned a repeated cursor");
    }
    requestedCursors.add(cursorKey);
    result = await scan({
      requestPermission: false,
      volume: next.volume,
      afterId: next.afterId,
      limit: ANDROID_SCAN_PAGE_SIZE,
    });
    if (result.permission !== "granted") return "denied";
    validScanResult(result);
  }

  // A failure before this point never deletes entries from mounted volumes.
  await finishAndroidLibraryScan(seen, volumes);
  return "granted";
}
