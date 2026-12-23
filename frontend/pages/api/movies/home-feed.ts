import { NextApiRequest, NextApiResponse } from 'next';
import { allowMethod, sendError } from '../../../lib/api';
import { BackendApiError, backendRequest } from '../../../lib/backend';
import { HomeFeed } from '../../../lib/homeFeed';

export default async function handler(req: NextApiRequest, res: NextApiResponse) {
  if (!allowMethod(req, res, 'GET')) return;
  const params = new URLSearchParams();
  for (const key of ['previousHero', 'keepHero']) {
    const value = req.query[key];
    if (typeof value === 'string' && /^[1-9][0-9]{0,14}$/.test(value)) params.set(key, value);
  }
  const path = '/movies/home-feed?' + params;
  // Longer than the default: the backend waits for the AI service (5 s per call) before answering.
  const load = (token?: string) => backendRequest<HomeFeed>(path,
    token ? { headers: { Authorization: 'Bearer ' + token } } : {}, 35000);
  const token = req.cookies.wtw_session;
  try {
    let feed: HomeFeed;
    try {
      feed = await load(token);
    } catch (error) {
      // An expired session still gets the page, as a guest.
      if (!token || !(error instanceof BackendApiError) || error.status !== 401) throw error;
      feed = await load();
    }
    res.status(200).json(feed);
  } catch (error) {
    sendError(res, error);
  }
}
