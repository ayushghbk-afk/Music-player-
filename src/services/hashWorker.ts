import { hashBlobIncrementally } from "./hashUtils";

interface HashRequest {
  type: "hash";
  blob: Blob;
}

type HashResponse =
  | { type: "progress"; progress: number }
  | { type: "done"; digest: string }
  | { type: "error"; message: string };

// Use a structural type so this file does not need both DOM and WebWorker
// libraries in the application's TypeScript configuration.
const scope = self as unknown as {
  onmessage: ((event: MessageEvent<HashRequest>) => void) | null;
  postMessage: (message: HashResponse) => void;
};

scope.onmessage = (event) => {
  if (event.data?.type !== "hash" || !(event.data.blob instanceof Blob)) {
    scope.postMessage({ type: "error", message: "Invalid hash request" });
    return;
  }

  void hashBlobIncrementally(event.data.blob, (progress) => {
    scope.postMessage({ type: "progress", progress });
  }).then(
    (digest) => scope.postMessage({ type: "done", digest }),
    (error) =>
      scope.postMessage({
        type: "error",
        message: error instanceof Error ? error.message : "Hash worker failed",
      }),
  );
};
