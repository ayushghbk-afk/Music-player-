import { useEffect, useState } from "react";
import type { CSSProperties } from "react";
import type { Track } from "../types";
import { artworkFor } from "../components/Artwork";

/** Quantized, saturation-weighted dominant color, ignoring near-black/white pixels. */
export function artworkAccent(pixels: Uint8ClampedArray): string {
  const buckets = new Map<
    string,
    { r: number; g: number; b: number; weight: number; count: number }
  >();
  for (let i = 0; i < pixels.length; i += 4) {
    const [r, g, b, alpha] = pixels.subarray(i, i + 4),
      max = Math.max(r, g, b),
      min = Math.min(r, g, b);
    if (alpha < 128 || max < 25 || min > 235) continue;
    const key = `${r >> 5},${g >> 5},${b >> 5}`;
    const bucket = buckets.get(key) || {
      r: 0,
      g: 0,
      b: 0,
      weight: 0,
      count: 0,
    };
    bucket.r += r;
    bucket.g += g;
    bucket.b += b;
    bucket.count++;
    bucket.weight += 0.25 + (max - min) / 255;
    buckets.set(key, bucket);
  }
  const best = [...buckets.values()].sort((a, b) => b.weight - a.weight)[0];
  if (!best) return "#e5a68c";
  const rgb = [best.r, best.g, best.b].map((n) => n / best.count);
  // Lift artwork colors into a readable pastel accent against dark surfaces.
  const max = Math.max(...rgb),
    lift = Math.max(0, 195 - max);
  let readable = rgb.map((n) => Math.min(235, n + lift + (255 - n) * 0.16));
  const luminance = (values: number[]) =>
    values
      .map((n) => {
        const s = n / 255;
        return s <= 0.04045 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
      })
      .reduce((sum, n, i) => sum + n * [0.2126, 0.7152, 0.0722][i], 0);
  // Saturated blue is bright in RGB but dark to the eye: enforce luminance too.
  for (let i = 0; i < 32 && luminance(readable) < 0.42; i++)
    readable = readable.map((n) => n + (255 - n) * 0.06);
  return (
    "#" +
    readable.map((n) => Math.round(n).toString(16).padStart(2, "0")).join("")
  );
}
const cache = new Map<string, string>();
export function useArtworkTheme(
  track: Track | null,
  enabled: boolean,
): CSSProperties | undefined {
  const source = artworkFor(track);
  const [accent, setAccent] = useState("#e5a68c");
  useEffect(() => {
    if (!enabled) return;
    let cancelled = false;
    let bitmap: ImageBitmap | null = null;
    let fallbackImage: HTMLImageElement | null = null;
    let cancelFallback: (() => void) | null = null;
    // Do not use a multi-megabyte data URL as a Map key. Asset URLs are
    // cacheable; embedded covers are decoded only for the active track.
    const cacheKey = source.startsWith("data:image/") ? null : source;
    const existing = cacheKey ? cache.get(cacheKey) : undefined;
    if (existing) {
      setAccent(existing);
      return;
    }

    const extract = async () => {
      try {
        if (typeof createImageBitmap === "function") {
          try {
            const response = await fetch(source);
            if (!response.ok) throw new Error("Artwork unavailable");
            const blob = await response.blob();
            if (cancelled) return;
            bitmap = await createImageBitmap(blob, {
              resizeWidth: 32,
              resizeHeight: 32,
              resizeQuality: "low",
            } as ImageBitmapOptions);
          } catch {
            // SVG and older WebViews may not support bitmap resizing. The
            // Image fallback below keeps the existing theme behavior.
            bitmap = null;
          }
        }
        if (cancelled) {
          bitmap?.close();
          return;
        }
        if (!bitmap) {
          fallbackImage = new Image();
          await new Promise<void>((resolve, reject) => {
            cancelFallback = () => {
              cancelFallback = null;
              resolve();
            };
            fallbackImage!.onload = () => {
              cancelFallback = null;
              resolve();
            };
            fallbackImage!.onerror = () => {
              cancelFallback = null;
              reject(new Error("Artwork decode failed"));
            };
            fallbackImage!.src = source;
          });
        }
        if (cancelled) {
          bitmap?.close();
          return;
        }
        const canvas = document.createElement("canvas");
        canvas.width = canvas.height = 32;
        const context = canvas.getContext("2d", { willReadFrequently: true });
        if (!context) return;
        context.drawImage(bitmap || fallbackImage!, 0, 0, 32, 32);
        const color = artworkAccent(context.getImageData(0, 0, 32, 32).data);
        if (cacheKey) {
          if (cache.size >= 16) cache.delete(cache.keys().next().value!);
          cache.set(cacheKey, color);
        }
        if (!cancelled) setAccent(color);
      } catch {
        if (!cancelled) setAccent("#e5a68c");
      } finally {
        cancelFallback = null;
        bitmap?.close();
        bitmap = null;
        if (fallbackImage) fallbackImage.onload = fallbackImage.onerror = null;
      }
    };
    void extract();
    return () => {
      cancelled = true;
      cancelFallback?.();
      cancelFallback = null;
      bitmap?.close();
      bitmap = null;
      if (fallbackImage) fallbackImage.onload = fallbackImage.onerror = null;
    };
  }, [source, enabled]);
  if (!enabled) return undefined;
  const rgb = [1, 3, 5]
    .map((index) => parseInt(accent.slice(index, index + 2), 16))
    .join(", ");
  return {
    "--accent": accent,
    "--accent-rgb": rgb,
    "--music-tint": `rgba(${rgb}, 0.12)`,
  } as CSSProperties;
}
