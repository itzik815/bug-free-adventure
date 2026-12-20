import { fillLocations, syncLibrary, ScanResult } from './library';
import { rebuildEvents } from './events';
import { startAnalysis, stopAnalysis } from './analysis';

type Listener = () => void;
const listeners = new Set<Listener>();

/** Subscribe to "library or events changed" notifications. */
export function onLibraryChanged(l: Listener): () => void {
  listeners.add(l);
  return () => listeners.delete(l);
}

function notify() {
  listeners.forEach((l) => l());
}

let running: Promise<ScanResult> | null = null;

/**
 * Full refresh: scan → group into events → read locations → regroup → analyze in the background.
 * Safe to call often; overlapping calls share one run.
 */
export function refreshAll(opts: { forceFull?: boolean } = {}): Promise<ScanResult> {
  if (running) return running;
  running = (async () => {
    const res = await syncLibrary(opts);
    await rebuildEvents();
    notify();
    const found = await fillLocations().catch(() => 0);
    if (found > 0) {
      await rebuildEvents();
      notify();
    }
    startAnalysis().then(notify).catch(() => {});
    return res;
  })().finally(() => {
    running = null;
  });
  return running;
}

/** Pause heavy work when the app goes to the background. */
export function pauseWork() {
  stopAnalysis();
}

export { notify as notifyLibraryChanged };
