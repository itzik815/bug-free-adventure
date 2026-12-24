import { FilesetResolver, PoseLandmarker, FaceDetector, ObjectDetector } from './vendor/vision_bundle.js';
import { load, forget } from './files.js';
import { body, partAt, shirtBox, boxed, confirmed, colours } from './aim.js';

const V = './vendor/';
const SIZE = 320;
let video, pose, face, people, running = false, zoom = 1, turn = 0, cycle = 80;
let best = null; // what is under the crosshair right now
let nearest = null; // the person closest to the centre, for scanning shirts
let boxedAt = -1e9;

const canvas = (n) => { const c = document.createElement('canvas'); c.width = c.height = n; return c; };
const work = canvas(SIZE), ctx = work.getContext('2d', { alpha: false });
const patch = canvas(24), pctx = patch.getContext('2d', { willReadFrequently: true });

export async function openCamera(el) {
  video = el;
  if (video.srcObject?.getVideoTracks()[0]?.readyState === 'live') return;
  video.srcObject = await navigator.mediaDevices.getUserMedia({
    audio: false,
    video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 }, frameRate: { ideal: 30 } },
  });
  await video.play();
}

/** Starts the downloads early, while the player is still typing a name. */
export function prefetch() { for (const p of ['vendor/wasm/vision_wasm_internal.wasm', 'vendor/pose_landmarker_lite.task', 'vendor/blaze_face_short_range.tflite']) load(p).catch(() => {}); }
export async function loadModels(progress) {
  if (pose) return;
  const wasm = 'vendor/wasm/vision_wasm_internal.wasm';
  // One download shared by all three detectors. On its own, the library fetches this file for each of them.
  const [binary] = await Promise.all([load(wasm), load('vendor/pose_landmarker_lite.task'), load('vendor/blaze_face_short_range.tflite')]);
  const files = { ...await FilesetResolver.forVisionTasks(V + 'wasm'), wasmBinaryPath: URL.createObjectURL(new Blob([binary], { type: 'application/wasm' })) };
  const make = async (Kind, name, options) => {
    const model = new Uint8Array(await load('vendor/' + name));
    for (const delegate of ['GPU', 'CPU']) {
      try {
        const t = await Kind.createFromOptions(files, { baseOptions: { modelAssetBuffer: model, delegate }, runningMode: 'IMAGE', ...options });
        t.detect(work); // the first run compiles shaders; do it now, not in the middle of a fight
        forget('vendor/' + name);
        return t;
      } catch (e) { if (delegate === 'CPU') throw e; }
    }
  };
  ctx.fillRect(0, 0, SIZE, SIZE);
  progress(0.1);
  const p = await make(PoseLandmarker, 'pose_landmarker_lite.task', { numPoses: 3, minPoseDetectionConfidence: 0.5, minPosePresenceConfidence: 0.5 });
  progress(0.5);
  face = await make(FaceDetector, 'blaze_face_short_range.tflite', { minDetectionConfidence: 0.3 });
  progress(0.65);
  pose = p;
  progress(1);
  // Helps with people the others miss, but is large. The game can start without it.
  make(ObjectDetector, 'efficientdet_lite0.tflite', { scoreThreshold: 0.4, categoryAllowlist: ['person'], maxResults: 4 })
    .then(t => { people = t; }).catch(e => console.warn('extra detector', e)).finally(() => { forget(wasm); URL.revokeObjectURL(files.wasmBinaryPath); });
}

/**
 * Looks at one square of the frame. Returns the people in it, in frame pixels.
 * `deep` spends more time on people the pose model cannot make out.
 */
export function look(source, x, y, side, deep = true) {
  ctx.drawImage(source, x, y, side, side, 0, 0, SIZE, SIZE);
  const k = side / SIZE;
  const box = d => ({ x: x + d.boundingBox.originX * k, y: y + d.boundingBox.originY * k, w: d.boundingBox.width * k, h: d.boundingBox.height * k, score: d.categories[0]?.score ?? 0 });
  const poses = pose.detect(work).landmarks.map(l => body(l.map(q => ({ x: x + q.x * side, y: y + q.y * side, v: q.visibility ?? 0 }))));
  if (!poses.length) return deep && people ? people.detect(work).detections.map(box).filter(d => d.score >= 0.58).map(boxed) : [];
  const faces = face.detect(work).detections.map(box);
  const sure = poses.filter(b => confirmed(b, faces, []));
  if (sure.length === poses.length) return sure;
  // Backs of heads and half-hidden faces need the heavier detector. It only runs for those.
  const found = people ? people.detect(work).detections.map(box) : [];
  return poses.filter(b => sure.includes(b) || confirmed(b, [], found));
}

function shirt(b) {
  const s = b && shirtBox(b);
  if (!s) return null;
  pctx.drawImage(video, s.x, s.y, s.w, s.h, 0, 0, 24, 24);
  return colours(pctx.getImageData(0, 0, 24, 24).data);
}

function step() {
  const W = video.videoWidth, H = video.videoHeight;
  if (!W || !pose) return;
  // Far away and small, then close up and large, in turns.
  const side = Math.min(W, H) * [0.45, 1][turn++ % 2] / Math.sqrt(zoom);
  // Going deep is slow, so do it now and then, and keep at it while it is finding someone.
  const all = look(video, (W - side) / 2, (H - side) / 2, side, turn % 5 === 0 || performance.now() - boxedAt < 700);
  const centre = { x: W / 2, y: H / 2 }, slack = H * 0.014 / zoom, now = performance.now();
  if (all.some(b => b.box)) boxedAt = now;
  if (all.length) {
    const near = all.reduce((a, b) => Math.hypot(a.c.x - centre.x, a.c.y - centre.y) < Math.hypot(b.c.x - centre.x, b.c.y - centre.y) ? a : b);
    nearest = { sig: shirt(near), size: near.unit / H, at: now };
  }
  // When people overlap, the larger one is in front.
  const hit = all.map(b => ({ b, part: partAt(b, centre, slack) })).filter(h => h.part).sort((a, b) => b.b.unit - a.b.unit)[0];
  if (hit) best = { part: hit.part, sig: shirt(hit.b), at: now, turn };
  else if (best && turn - best.turn >= 2) best = null; // both views agree nobody is there
}

export function start() {
  if (running) return;
  running = true;
  const loop = () => {
    if (!running) return;
    const t = performance.now();
    try { step(); } catch (e) { console.error(e); }
    const took = performance.now() - t;
    cycle += (took - cycle) * 0.1;
    setTimeout(loop, Math.max(25, took * 0.6)); // leave the phone room to draw and stay cool
  };
  loop();
}
export function stop() { running = false; best = nearest = null; }
export function setZoom(z) { zoom = z; }

const fresh = o => o && performance.now() - o.at < Math.max(280, cycle * 4) ? o : null;
export const target = () => fresh(best);
export const person = () => fresh(nearest);
export const stats = () => ({ cycle: Math.round(cycle) });
