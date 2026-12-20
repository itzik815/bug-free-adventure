export interface LatLng {
  lat: number;
  lng: number;
}

const R = 6371; // km

/** Great-circle distance in km. */
export function haversineKm(a: LatLng, b: LatLng): number {
  const toRad = (d: number) => (d * Math.PI) / 180;
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(h)));
}

/** Mean position (fine for clusters spanning < a few hundred km). */
export function centroid(points: LatLng[]): LatLng | null {
  if (points.length === 0) return null;
  let lat = 0;
  let lng = 0;
  for (const p of points) {
    lat += p.lat;
    lng += p.lng;
  }
  return { lat: lat / points.length, lng: lng / points.length };
}

/**
 * Estimates "home": the ~2km grid cell where the most distinct days were filmed.
 * Counting days (not videos) stops one big event from looking like home.
 */
export function estimateHome(items: { takenAt: number; lat: number | null; lng: number | null }[]): LatLng | null {
  const cells = new Map<string, { days: Set<string>; pts: LatLng[] }>();
  for (const it of items) {
    if (it.lat == null || it.lng == null) continue;
    const key = `${Math.round(it.lat * 50)}:${Math.round(it.lng * 50)}`; // ~2km cells
    const day = new Date(it.takenAt).toDateString();
    let c = cells.get(key);
    if (!c) cells.set(key, (c = { days: new Set(), pts: [] }));
    c.days.add(day);
    c.pts.push({ lat: it.lat, lng: it.lng });
  }
  let best: { days: Set<string>; pts: LatLng[] } | null = null;
  for (const c of cells.values()) if (!best || c.days.size > best.days.size) best = c;
  if (!best || best.days.size < 3) return null; // not enough evidence
  return centroid(best.pts);
}
