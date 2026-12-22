import { hashBlobIncrementally } from "./hashUtils";

const WORKER_THRESHOLD_BYTES = 4 * 1024 * 1024;

type HashWorkerMessage =
  | { type: "progress"; progress: number }
  | { type: "done"; digest: string }
  | { type: "error"; message: string };

function hashInWorker(
  blob: Blob,
  onProgress?: (fraction: number) => void,
): Promise<string> {
  return new Promise((resolve, reject) => {
    let worker: Worker;
    try {
      worker = new Worker(new URL("./hashWorker.ts", import.meta.url), {
        type: "module",
        name: "aether-sha256",
      });
    } catch (error) {
      reject(error);
      return;
    }

    let settled = false;
    const finish = (callback: () => void) => {
      if (settled) return;
      settled = true;
      worker.onmessage = null;
      worker.onerror = null;
      worker.terminate();
      callback();
    };

    worker.onmessage = (event: MessageEvent<HashWorkerMessage>) => {
      const message = event.data;
      if (message.type === "progress") {
        onProgress?.(message.progress);
      } else if (message.type === "done") {
        finish(() => resolve(message.digest));
      } else if (message.type === "error") {
        finish(() => reject(new Error(message.message)));
      }
    };
    worker.onerror = (event) => {
      finish(() =>
        reject(new Error(event.message || "Hash worker could not start")),
      );
    };
    try {
      worker.postMessage({ type: "hash", blob });
    } catch (error) {
      finish(() => reject(error));
    }
  });
}

/**
 * SHA-256 with bounded memory. Large files use a module worker so hashing does
 * not block playback controls or the import dialog. If a WebView cannot run
 * module workers, the same incremental algorithm runs in small main-thread
 * slices instead of reverting to file.arrayBuffer() for the whole song.
 */
export async function hashBlobSha256(
  blob: Blob,
  onProgress?: (fraction: number) => void,
): Promise<string> {
  if (
    blob.size >= WORKER_THRESHOLD_BYTES &&
    typeof Worker !== "undefined" &&
    typeof Blob !== "undefined"
  ) {
    try {
      return await hashInWorker(blob, onProgress);
    } catch (error) {
      // Older Android WebViews and restrictive CSP can reject module workers.
      // Fall back to bounded slices; never allocate the entire file as a last
      // resort.
      console.warn("Hash worker unavailable; using bounded main-thread hashing", error);
    }
  }
  return hashBlobIncrementally(blob, onProgress);
}
