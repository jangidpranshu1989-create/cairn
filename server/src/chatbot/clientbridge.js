// Cairn browser bridge: when the user chats from Cairn Chat with the Cairn browser installed, web search and live
// browsing run on their own phone through the Cairn browser (real pages, their network and region, JavaScript sites).
// The server sends a {t:'client'} event and waits briefly for the app to post the result; otherwise it does the work itself.
import { randomBytes } from 'node:crypto';

const pending = new Map();

/** The app said it can run browser work, and it hasn't timed out twice in this answer. */
export const clientCan = (ctx) => !!(ctx?.clientBrowser && ctx.send) && (ctx.clientFails || 0) < 2;

/** Asks the user's Cairn browser to run [tool]. Resolves with its result, or null (not available, failed or too slow). */
export function askClient(ctx, tool, args, timeoutMs = 12_000) {
  if (!clientCan(ctx)) return Promise.resolve(null);
  const id = 'c_' + randomBytes(9).toString('base64url');
  return new Promise((resolve) => {
    const timer = setTimeout(() => { pending.delete(id); ctx.clientFails = (ctx.clientFails || 0) + 1; resolve(null); }, timeoutMs);
    pending.set(id, {
      userId: ctx.userId,
      done: (r) => { clearTimeout(timer); pending.delete(id); if (r == null) ctx.clientFails = (ctx.clientFails || 0) + 1; resolve(r); },
    });
    ctx.send({ t: 'client', id, tool, args, until: Date.now() + timeoutMs });
  });
}

/** The app's answer to one request. Only the user who owns the request can answer it. */
export function clientResult(userId, id, body) {
  const p = pending.get(String(id || ''));
  if (!p || p.userId !== userId) return false;
  const r = body && typeof body === 'object' && !body.error && body.result && typeof body.result === 'object' ? body.result : null;
  p.done(r);
  return true;
}
