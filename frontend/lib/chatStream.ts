// Browser side of /api/chat/stream: reports each stage, resolves with the reply or the error body.
export type ChatStage = 'understanding' | 'searching' | 'reading' | 'writing';

export async function streamChat(
  payload: { conversationId: number | null; message: string }, onStage: (stage: ChatStage) => void
): Promise<{ status: number; ok: boolean; body: any }> {
  const response = await fetch('/api/chat/stream', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload)
  });
  const type = response.headers.get('content-type') || '';
  if (!type.startsWith('text/event-stream') || !response.body) {
    return { status: response.status, ok: response.ok, body: await response.json() };
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const blocks = buffer.split('\n\n');
    buffer = blocks.pop() || '';
    for (const block of blocks) {
      const event = /^event: (.*)$/m.exec(block)?.[1];
      const data = /^data: (.*)$/m.exec(block)?.[1];
      if (!event || !data) continue;
      if (event === 'stage') onStage(JSON.parse(data).stage);
      else return { status: response.status, ok: event === 'result', body: JSON.parse(data) };
    }
  }
  throw new Error('The reply was cut off. Send your message again.');
}
