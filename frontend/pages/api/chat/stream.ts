import { NextApiRequest, NextApiResponse } from 'next';
import { allowMethod, sendError } from '../../../lib/api';
import { BackendApiError } from '../../../lib/backend';
import { chatMessageBody } from '../../../lib/chat';

const baseUrl = (process.env.BACKEND_URL || 'http://localhost:8080/movie-recommendation').replace(/\/$/, '');

// Passes the backend's server-sent events to the browser as they arrive.
export default async function handler(req: NextApiRequest, res: NextApiResponse) {
  if (!allowMethod(req, res, 'POST')) return;
  const message = chatMessageBody(req, res);
  if (!message) return;
  const token = req.cookies.wtw_session;
  if (!token) {
    res.status(401).json({ message: 'Please sign in to chat' });
    return;
  }
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 400000);
  try {
    const upstream = await fetch(baseUrl + '/chat/stream', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
      body: JSON.stringify(message),
      signal: controller.signal
    });
    if (!(upstream.headers.get('content-type') || '').startsWith('text/event-stream')) {
      // Refused before the stream started: an ordinary JSON error envelope.
      const body = await upstream.json().catch(() => ({}));
      // A 403 with a message is a refused resource, not an expired session.
      const expired = upstream.status === 401 || (upstream.status === 403 && !body.message);
      throw new BackendApiError(expired ? 401 : upstream.ok ? 502 : upstream.status,
        body.message || (expired ? 'Your session has expired' : 'Could not send your message.'), body.result);
    }
    res.writeHead(200, {
      'Content-Type': 'text/event-stream; charset=utf-8',
      'Cache-Control': 'no-cache, no-transform',
      'X-Accel-Buffering': 'no'
    });
    // Node streams and web streams are both async iterable.
    for await (const chunk of upstream.body as unknown as AsyncIterable<Uint8Array>) res.write(chunk);
    res.end();
  } catch (error) {
    if (res.headersSent) res.end();
    else sendError(res, error instanceof BackendApiError ? error
      : new BackendApiError(502, 'Could not connect to the backend'));
  } finally {
    clearTimeout(timeout);
  }
}
