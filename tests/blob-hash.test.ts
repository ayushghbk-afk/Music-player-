import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import {
  hashBlobIncrementally,
  HASH_CHUNK_BYTES,
} from "../src/services/hashUtils";
import { hashBlobSha256 } from "../src/services/blobHash";

const expected = (bytes: Uint8Array) =>
  createHash("sha256").update(bytes).digest("hex");

test("incremental Blob hashing matches SHA-256 across chunk boundaries", async () => {
  const bytes = new Uint8Array(HASH_CHUNK_BYTES * 2 + 137);
  for (let i = 0; i < bytes.length; i++) bytes[i] = i % 251;
  const blob = new Blob([bytes]);
  const progress: number[] = [];
  const digest = await hashBlobIncrementally(blob, (value) => progress.push(value));
  assert.equal(digest, expected(bytes));
  assert.equal(progress.at(-1), 1);
  assert.ok(progress.length >= 2);
});

test("public bounded hash helper handles empty and small blobs", async () => {
  assert.equal(
    await hashBlobSha256(new Blob(["abc"])),
    "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
  );
  assert.equal(
    await hashBlobSha256(new Blob()),
    expected(new Uint8Array()),
  );
});
