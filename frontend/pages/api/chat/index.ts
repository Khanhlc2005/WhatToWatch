import { NextApiRequest, NextApiResponse } from 'next';
import { allowMethod } from '../../../lib/api';
import { chatMessageBody, chatRequest, ChatReply } from '../../../lib/chat';

export default async function handler(req: NextApiRequest, res: NextApiResponse) {
  if (!allowMethod(req, res, 'POST')) return;
  const message = chatMessageBody(req, res);
  if (!message) return;
  const result = await chatRequest<ChatReply>(req, res, '/chat', 'POST', message);
  if (result) res.status(200).json(result);
}
