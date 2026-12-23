import Head from 'next/head';
import Link from 'next/link';
import { useCallback, useContext, useEffect, useRef, useState } from 'react';
import Layout from '../components/Layout';
import Modal from '../components/Modal';
import MovieCard from '../components/List/MovieCard';
import Button from '../components/ui/Button';
import StatusNote from '../components/ui/StatusNote';
import TicketMeta from '../components/ui/TicketMeta';
import { ModalContext } from '../context/ModalContext';
import useQuickRating, { CARD_RATING } from '../hooks/useQuickRating';
import { toMovie } from '../lib/movies';
import { readApiJson } from '../lib/readApiJson';
import { RecommendationResult, recommendationReason } from '../lib/recommendations';
import page from '../styles/Page.module.scss';
import cards from '../styles/Cards.module.scss';

export default function ForYou() {
  const { isModal } = useContext(ModalContext);
  const [result, setResult] = useState<RecommendationResult | null>(null);
  const [signedOut, setSignedOut] = useState(false);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const latest = useRef(0);
  // Recommendations never contain rated movies, so every card starts without stars.
  const rating = useQuickRating();

  const load = useCallback(async () => {
    const request = ++latest.current;
    setLoading(true);
    setFailed(false);
    try {
      const response = await fetch('/api/movies/recommendations');
      if (response.status === 401) {
        if (request === latest.current) {
          setSignedOut(true);
          setResult(null);
          setLoading(false);
        }
        return;
      }
      const body = await readApiJson<RecommendationResult>(response, 'Could not load your recommendations.');
      if (!response.ok) throw new Error();
      if (request !== latest.current) return;
      setSignedOut(false);
      setResult(body);
    } catch {
      if (request !== latest.current) return;
      setResult(null);
      setFailed(true);
    }
    setLoading(false);
  }, []);

  useEffect(() => {
    const onRating = (event: Event) => {
      if ((event as CustomEvent).detail?.source !== CARD_RATING) void load();
    };
    const onAuth = () => { setResult(null); void load(); };
    void load();
    window.addEventListener('wtw-rating-change', onRating);
    window.addEventListener('wtw-auth-change', onAuth);
    return () => {
      // A request counter, not a DOM ref: the latest value is the one to invalidate.
      // eslint-disable-next-line react-hooks/exhaustive-deps
      latest.current++;
      window.removeEventListener('wtw-rating-change', onRating);
      window.removeEventListener('wtw-auth-change', onAuth);
    };
  }, [load]);

  const hits = result?.status === 'ready' ? result.hits : [];

  return <>
    <Head><title>For you | WhatToWatch</title></Head>
    {isModal && <Modal />}
    <Layout><main className={`${page.page} ${page.tight}`} aria-busy={loading}>
      <div className={page.head}>
        <span className={page.eyebrow}>PERSONALIZED</span>
        <h1>For you</h1>
        <p>Ranked by your preferences and IMDb rating.</p>
      </div>
      {loading && !result && <StatusNote tone='loading'>Finding movies for you…</StatusNote>}
      {signedOut && <StatusNote tone='invite'>
        <Link href='/login?next=%2Ffor-you'><a className={cards.noteLink}>Sign in</a></Link> to see your picks.
      </StatusNote>}
      {failed && <StatusNote tone='error' action={<Button onClick={() => { void load(); }}>Try again</Button>}>
        Could not load your recommendations.
      </StatusNote>}
      {result?.status === 'cold_start' && <StatusNote tone='invite'>
        No picks yet. Rate at least 3 movies you liked or disliked (3 stars does not count); if you just did, check back in a moment.
      </StatusNote>}
      {result?.status === 'unavailable' && <StatusNote tone='error'
        action={<Button onClick={() => { void load(); }}>Try again</Button>}>
        Recommendations are temporarily unavailable.
      </StatusNote>}
      {result?.status === 'ready' && hits.length === 0 && <StatusNote tone='empty'>No new picks for you right now.</StatusNote>}
      {hits.length > 0 && <>
        <TicketMeta extra={[`${hits.length} MOVIES`]} />
        <div className={page.grid}>
          {hits.map(hit => {
            const movie = toMovie(hit.movie);
            return <MovieCard key={movie.id} item={movie} reason={recommendationReason(hit)} fluid
              userRating={rating.values[movie.id]} onRate={rating.rate} />;
          })}
        </div>
      </>}
    </main></Layout>
  </>;
}
