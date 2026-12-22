import { NextApiRequest, NextApiResponse } from 'next';
import { allowMethod, sendError } from '../../../lib/api';
import { backendRequest } from '../../../lib/backend';
import { MovieSummary, PageResult } from '../../../lib/movies';

export default async function handler(req: NextApiRequest, res: NextApiResponse) {
  if (!allowMethod(req, res, 'GET')) return;
  const query = req.query.q;
  // Pages are 1-based, like the other lists.
  const page = Number(req.query.page || 1);
  if (typeof query !== 'string' || !query.trim() || query.length > 100 ||
      !Number.isSafeInteger(page) || page < 1 || page > 500) {
    res.status(400).json({ message: 'Invalid search query' });
    return;
  }
  try {
    const params = new URLSearchParams({ query: query.trim(), page: String(page), size: '20' });
    res.status(200).json(await backendRequest<PageResult<MovieSummary>>('/movies/search?' + params, {}, 45000));
  } catch (error) {
    sendError(res, error);
  }
}
