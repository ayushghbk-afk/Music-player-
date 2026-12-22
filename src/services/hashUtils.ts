import { sha256 } from "@noble/hashes/sha2";
import { bytesToHex } from "@noble/hashes/utils";

/** Keep each temporary allocation small enough for a low-RAM Android WebView. */
export const HASH_CHUNK_BYTES = 256 * 1024;
const CHUNKS_BEFORE_YIELD = 8;

/**
 * Hash a Blob without ever materializing the complete file in an ArrayBuffer.
 * Blob slices retain the operating system's file mapping; only one chunk is
 * copied into JavaScript memory at a time.
 */
export async function hashBlobIncrementally(
  blob: Blob,
  onProgress?: (fraction: number) => void,
): Promise<string> {
  const hash = sha256.create();
  let offset = 0;
  let chunks = 0;

  while (offset < blob.size) {
    const end = Math.min(offset + HASH_CHUNK_BYTES, blob.size);
    const bytes = new Uint8Array(await blob.slice(offset, end).arrayBuffer());
    hash.update(bytes);
    offset = end;
    chunks++;

    if (chunks % CHUNKS_BEFORE_YIELD === 0 || offset === blob.size) {
      onProgress?.(blob.size === 0 ? 1 : offset / blob.size);
    }
    if (chunks % CHUNKS_BEFORE_YIELD === 0 && offset < blob.size) {
      // Let React, IndexedDB and Android's WebView process events between
      // chunks. This also gives the garbage collector a chance to run.
      await new Promise<void>((resolve) => setTimeout(resolve, 0));
    }
  }

  onProgress?.(1);
  return bytesToHex(hash.digest());
}
