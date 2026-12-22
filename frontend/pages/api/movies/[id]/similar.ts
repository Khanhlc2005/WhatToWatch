import { NextApiRequest, NextApiResponse } from 'next';
import { allowMethod, sendError } from '../../../../lib/api';
import { backendRequest } from '../../../../lib/backend';
import { SimilarMovies } from '../../../../lib/movies';

export default async function handler(req: NextApiRequest, res: NextApiResponse) {
  if (!allowMethod(req, res, 'GET')) return;
  const id = req.query.id;
  if (typeof id !== 'string' || !/^[1-9][0-9]*$/.test(id) || !Number.isSafeInteger(Number(id))) {
    res.status(400).json({ message: 'Invalid movie ID' });
    return;
  }
  try {
    res.status(200).json(await backendRequest<SimilarMovies>('/movies/' + id + '/similar', {}, 45000));
  } catch (error) {
    sendError(res, error);
  }
}
