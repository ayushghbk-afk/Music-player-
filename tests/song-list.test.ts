import test from "node:test";
import assert from "node:assert/strict";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { SongList } from "../src/components/SongList";
import { INITIAL_SAMPLE_TRACKS } from "../src/services/sampleLibrary";

test("large song lists mount a bounded window and offer more rows", () => {
  const tracks = Array.from({ length: 150 }, (_, index) => ({
    ...INITIAL_SAMPLE_TRACKS[index % INITIAL_SAMPLE_TRACKS.length],
    id: `track-${index}`,
    title: `Track ${index}`,
    addedAt: index,
  }));
  const html = renderToStaticMarkup(
    createElement(SongList, {
      tracks,
      isPlaying: false,
      favorites: [],
      onPlayTrack: () => {},
      onToggleFavorite: () => {},
      onEditTrackTags: () => {},
      onDeleteTrack: () => {},
      onAddToPlaylist: () => {},
    }),
  );
  assert.equal((html.match(/class="track-row/g) || []).length, 100);
  assert.match(html, /Showing 100 of 150 tracks/);
  assert.match(html, /Show more tracks/);
});
