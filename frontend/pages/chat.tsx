import Head from 'next/head';
import { FormEvent, useCallback, useEffect, useRef, useState } from 'react';
import { useRouter } from 'next/router';
import Layout from '../components/Layout';
import { ChatMessage, ChatReply, Conversation, ConversationDetail } from '../lib/chat';
import { ChatStage, streamChat } from '../lib/chatStream';
import { formatClock } from '../lib/apiTime';
import ChatComposer from '../components/chat/ChatComposer';
import ChatMessageView from '../components/chat/ChatMessage';
import ConversationList from '../components/chat/ConversationList';
import StatusNote from '../components/ui/StatusNote';
import page from '../styles/Page.module.scss';
import styles from '../styles/ChatPage.module.scss';

const suggestions = [
  'Recommend science fiction movies',
  'Something short and funny for tonight',
  'Korean thrillers like Parasite'
];

async function readJson<T>(response: Response): Promise<T> {
  const body = await response.json();
  if (!response.ok) throw new Error(body.message || 'Could not complete the request.');
  return body as T;
}

export default function ChatPage() {
  const router = useRouter();
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [draft, setDraft] = useState('');
  const [loading, setLoading] = useState(true);
  const [sending, setSending] = useState(false);
  const [stage, setStage] = useState<ChatStage | null>(null);
  // The reply just received, which appears word by word.
  const [typing, setTyping] = useState<ChatMessage | null>(null);
  const [error, setError] = useState('');
  const feed = useRef<HTMLDivElement>(null);
  // A conversation already on screen, so selecting it must not reload it and clear the error.
  const shown = useRef<number | null>(null);

  const handleUnauthorized = useCallback((response: { status: number }): boolean => {
    if (response.status !== 401) return false;
    void router.replace('/login?next=%2Fchat');
    return true;
  }, [router]);

  useEffect(() => {
    let active = true;
    fetch('/api/chat/conversations').then(async response => {
      if (handleUnauthorized(response)) return null;
      return readJson<Conversation[]>(response);
    }).then(items => {
      if (!active || !items) return;
      setConversations(items);
      if (items.length) setSelectedId(items[0].id);
    }).catch(reason => {
      if (active) setError(reason instanceof Error ? reason.message : 'Could not load conversations.');
    }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [handleUnauthorized]);

  useEffect(() => {
    if (selectedId === null) { setMessages([]); return; }
    if (shown.current === selectedId) { shown.current = null; return; }
    let active = true;
    setLoading(true);
    setError('');
    fetch(`/api/chat/conversations/${selectedId}`).then(async response => {
      if (handleUnauthorized(response)) return null;
      return readJson<ConversationDetail>(response);
    }).then(detail => { if (active && detail) setMessages(detail.messages); })
      .catch(reason => { if (active) setError(reason instanceof Error ? reason.message : 'Could not load messages.'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [selectedId, handleUnauthorized]);

  const scrollDown = useCallback(() => {
    feed.current?.scrollTo({ top: feed.current.scrollHeight, behavior: 'smooth' });
  }, []);
  useEffect(() => { scrollDown(); }, [messages, sending, scrollDown]);

  async function refreshConversations() {
    const response = await fetch('/api/chat/conversations');
    if (response.ok) setConversations(await readJson<Conversation[]>(response));
  }

  async function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const message = draft.trim();
    if (!message || sending || loading) return;
    const previous = messages;
    const last = previous[previous.length - 1];
    // Sending a failed message again: it is already in the list.
    const pending = last?.role === 'user' && last.content === message ? previous
      : [...previous, { role: 'user' as const, content: message, recommendedMovies: [], createdAt: new Date().toISOString() }];
    setMessages(pending);
    setDraft('');
    setSending(true);
    setStage(null);
    setError('');
    try {
      const response = await streamChat({ conversationId: selectedId, message }, setStage);
      if (handleUnauthorized(response)) return;
      const body = response.body;
      if (!response.ok) {
        // The backend kept the message: stay in that conversation so sending again does not duplicate it.
        if (typeof body.conversationId === 'number') {
          if (selectedId === null) { shown.current = body.conversationId; setSelectedId(body.conversationId); }
          setDraft(message);
          setError(body.message || 'Could not send your message.');
          await refreshConversations();
          return;
        }
        throw new Error(body.message || 'Could not send your message.');
      }
      const reply = body as ChatReply;
      const answer: ChatMessage = {
        role: 'assistant', content: reply.reply, recommendedMovies: reply.recommendedMovies || [],
        createdAt: reply.createdAt, status: reply.toolName === 'conversation' ? undefined : reply.status
      };
      setTyping(answer);
      setMessages(current => [...current, answer]);
      // The reply is already on screen, so selecting its new conversation must not reload it.
      if (selectedId === null) { shown.current = reply.conversationId; setSelectedId(reply.conversationId); }
      await refreshConversations();
    } catch (reason) {
      setMessages(previous);
      setDraft(message);
      setError(reason instanceof Error ? reason.message : 'Could not send your message.');
    } finally {
      setSending(false);
    }
  }

  async function removeConversation(id: number) {
    setError('');
    try {
      const response = await fetch(`/api/chat/conversations/${id}`, { method: 'DELETE' });
      if (handleUnauthorized(response)) return;
      await readJson<string>(response);
      const remaining = conversations.filter(item => item.id !== id);
      setConversations(remaining);
      if (selectedId === id) { setSelectedId(null); setMessages([]); }
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not delete the conversation.');
    }
  }

  return <>
    <Head><title>Chatbot W2W | WhatToWatch</title></Head>
    <Layout><main className={`${page.page} ${page.tight}`}>
      <header className={page.head}>
        <span className={page.eyebrow}>WHAT TO WATCH</span>
        <h1>Your movie assistant</h1>
        <p>Ask about movies and continue the conversation in one place.</p>
      </header>
      <div className={styles.shell}>
        <ConversationList items={conversations} selected={selectedId} busy={sending}
          onNew={() => { setSelectedId(null); setMessages([]); setError(''); }}
          onSelect={setSelectedId} onDelete={id => void removeConversation(id)} />
        <section className={styles.chat} aria-label='Conversation'>
          <div ref={feed} className={styles.feed} aria-live='polite'>
            {loading && <StatusNote tone='loading'>Loading conversation…</StatusNote>}
            {!loading && messages.length === 0 && <div className={styles.empty}>
              <h2>What should you watch today?</h2>
              <p>Try asking: “Recommend science fiction movies,” then “Tell me about the first one.”</p>
            </div>}
            {messages.map((item, index) => <ChatMessageView key={item.id || `${item.role}-${index}`}
              role={item.role} content={item.content} time={formatClock(item.createdAt)}
              movies={item.recommendedMovies} status={item.status}
              typing={item === typing} onTyped={scrollDown} />)}
          </div>
          <ChatComposer value={draft} onChange={setDraft} onSend={send} sending={sending} stage={stage} loading={loading} error={error}
            suggestions={!loading && messages.length === 0 ? suggestions : undefined} />
        </section>
      </div>
    </main></Layout>
  </>;
}
