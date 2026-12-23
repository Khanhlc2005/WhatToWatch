import dynamic from 'next/dynamic';
import Link from 'next/link';
import React, { useCallback, useContext, useEffect, useRef, useState } from 'react';

import { ModalContext } from '../context/ModalContext';
import useQuickRating, { CARD_RATING } from '../hooks/useQuickRating';
import { HomeFeed, rowAnchor, rowTitle } from '../lib/homeFeed';
import { readApiJson } from '../lib/readApiJson';
import styles from '../styles/Page.module.scss';
import cards from '../styles/Cards.module.scss';
import Button from '../components/ui/Button';
import Chip from '../components/ui/Chip';
import SkeletonRow from '../components/ui/SkeletonRow';
import StatusNote from '../components/ui/StatusNote';

const Modal = dynamic(import('../components/Modal'));
const Layout = dynamic(import('../components/Layout'));
const Banner = dynamic(import('../components/Banner'));
const HomeRow = dynamic(import('../components/HomeRow'));

const HERO_KEY = 'wtw_featured_movie_id';

export default function Browse(): React.ReactElement {
  const { isModal } = useContext(ModalContext);
  const [feed, setFeed] = useState<HomeFeed | null>(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const latest = useRef(0);
  const heroId = useRef<number>();
  const scrolled = useRef(false);
  const rating = useQuickRating(feed?.myRatings);

  // Reloads keep what is on screen until the new feed arrives.
  const load = useCallback(async (authChanged = false) => {
    const request = ++latest.current;
    setLoading(true);
    const params = new URLSearchParams();
    if (heroId.current) {
      params.set('keepHero', String(heroId.current));
    } else {
      try {
        const previous = sessionStorage.getItem(HERO_KEY);
        if (previous) params.set('previousHero', previous);
      } catch { /* Storage is optional. */ }
    }
    try {
      const response = await fetch('/api/movies/home-feed?' + params);
      const body = await readApiJson<HomeFeed>(response, 'Could not load movies.');
      if (!response.ok) throw new Error('Could not load movies.');
      if (request !== latest.current) return;
      heroId.current = body.hero?.id;
      try { if (body.hero) sessionStorage.setItem(HERO_KEY, String(body.hero.id)); } catch { /* Storage is optional. */ }
      setFeed(body);
      setFailed(false);
    } catch {
      if (request !== latest.current) return;
      // Never leave one account's picks on screen for another.
      if (authChanged) setFeed(null);
      setFailed(true);
    }
    setLoading(false);
  }, []);

  useEffect(() => {
    const onRating = (event: Event) => {
      if ((event as CustomEvent).detail?.source !== CARD_RATING) void load();
    };
    const onAuth = () => { void load(true); };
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

  // Links such as /browse#for-you point at sections that only exist once the feed is in.
  useEffect(() => {
    if (!feed || scrolled.current) return;
    scrolled.current = true;
    const target = window.location.hash && document.getElementById(window.location.hash.slice(1));
    if (target) target.scrollIntoView();
  }, [feed]);

  const hasForYou = Boolean(feed?.rows.some(row => row.type === 'for_you'));

  return (
    <>
      {isModal && <Modal />}
      <Layout>
        <main className={styles.page} aria-busy={loading}>
          <Banner hero={feed?.hero} personalized={feed?.status === 'ready' && hasForYou} />
          <div className={styles.headRow}>
            <div className={styles.head}>
              <span className={styles.eyebrow}>DISCOVER MOVIES</span>
              <h2>Find a great movie for tonight.</h2>
              <p>Explore picks for you, top rated movies, latest releases, and curated genres.</p>
            </div>
            {feed && <nav className={styles.quick} aria-label='Movie sections'>
              {feed.rows.map(row => <Chip key={row.id} href={'#' + rowAnchor(row)}>{rowTitle(row).chip}</Chip>)}
            </nav>}
          </div>

          {failed && <StatusNote tone='error' action={<Button onClick={() => { void load(); }}>Try again</Button>}>
            Could not load movies.
          </StatusNote>}
          {!feed && loading && <>
            <StatusNote tone='loading'>Finding movies for you…</StatusNote>
            <SkeletonRow />
          </>}

          {feed && feed.status !== 'ready' && <div id={hasForYou ? undefined : 'for-you'} className={cards.section}>
            {feed.status === 'guest' && <StatusNote tone='invite'>
              <Link href='/login?next=%2Fbrowse%23for-you'><a className={cards.noteLink}>Sign in</a></Link> and rate 3 movies to get picks made for you.
            </StatusNote>}
            {feed.status === 'cold_start' && <StatusNote tone='invite'>
              Rate at least 3 movies you liked or disliked to get personalized picks. 3-star ratings are neutral and do not count.
            </StatusNote>}
            {feed.status === 'preparing' && <StatusNote tone='info'>
              We are preparing your recommendations. Check back in a moment.
            </StatusNote>}
            {feed.status === 'unavailable' && <StatusNote tone='error'>
              Recommendations are temporarily unavailable. Please try again later.
            </StatusNote>}
          </div>}
          {feed?.status === 'ready' && !hasForYou && <div id='for-you' className={cards.section}>
            <StatusNote tone='empty'>No new picks for you right now. Rate more movies to refresh them.</StatusNote>
          </div>}

          {feed?.rows.map(row => <HomeRow key={row.id} row={row}
            rating={feed.status === 'guest' ? undefined : rating} />)}
        </main>
      </Layout>
    </>
  );
}
