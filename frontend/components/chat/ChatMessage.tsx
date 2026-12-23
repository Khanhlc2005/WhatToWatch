import { useEffect, useState } from 'react';
import Link from 'next/link';
import { ChatStatus, RecommendedMovie } from '../../lib/chat';
import { loadMoviePreview, MoviePreview } from '../../lib/moviePreview';
import Icon from '../ui/Icon';
import Perforation from '../ui/Perforation';
import Poster from '../ui/Poster';
import StatusNote, { StatusNoteProps } from '../ui/StatusNote';
import TicketMeta from '../ui/TicketMeta';
import styles from '../../styles/ChatMessage.module.scss';

export interface ChatMessageProps {
  role: 'user' | 'assistant';
  content: string;
  time?: string;
  movies?: RecommendedMovie[];
  status?: ChatStatus;
  // True for the reply just received, which is revealed progressively.
  typing?: boolean;
  onTyped?: () => void;
}

// Each reply status that is not a normal answer gets its own note; `error` also gets a danger border.
const statusNotes: Record<Exclude<ChatStatus, 'answered'>, { tone: StatusNoteProps['tone']; text: string }> = {
  no_match: { tone: 'empty', text: 'No movie in the collection matched that. Try a different genre, decade or mood.' },
  insufficient_context: { tone: 'info', text: 'I need a little more to go on. Which movie do you mean, or what are you in the mood for?' },
  error: { tone: 'error', text: 'Something went wrong while writing this reply. Send your message again.' }
};

// Poster, then title and details. Poster/year/rating come from the catalog; the reason comes from the reply.
function Pick({ movie, index }: { movie: RecommendedMovie; index: number }): React.ReactElement {
  const [preview, setPreview] = useState<MoviePreview | null>(null);
  useEffect(() => {
    let active = true;
    void loadMoviePreview(movie.movie_id).then(value => { if (active) setPreview(value); });
    return () => { active = false; };
  }, [movie.movie_id]);
  return <li>
    <span className={styles.num}>{index < 9 ? '0' : ''}{index + 1}</span>
    <Link href={`/movies/${encodeURIComponent(movie.movie_id)}`}>
      <a className={styles.posterLink} aria-label={`View details for ${movie.title}`} tabIndex={-1}>
        <Poster src={preview?.poster} alt={`${movie.title} poster`} className={styles.poster} />
      </a>
    </Link>
    <div className={styles.details}>
      <Link href={`/movies/${encodeURIComponent(movie.movie_id)}`}>
        <a className={styles.link}>{movie.title}<Icon name='arrow-up-right' size={14} /></a>
      </Link>
      {preview && (preview.rating != null || preview.year || preview.runtime) &&
        <TicketMeta rating={preview.rating ?? undefined} year={preview.year || undefined} runtime={preview.runtime} />}
      <span className={styles.reason}>{movie.reason}</span>
    </div>
  </li>;
}

// Reveals a new reply a few characters at a time; anyone who prefers less motion gets it at once.
function useTyped(text: string, animate: boolean): string {
  const [length, setLength] = useState(animate ? 0 : text.length);
  useEffect(() => {
    if (!animate) return;
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) { setLength(text.length); return; }
    const step = Math.max(2, Math.ceil(text.length / 80));
    let shown = 0;
    const timer = window.setInterval(() => {
      shown = Math.min(text.length, shown + step);
      setLength(shown);
      if (shown === text.length) window.clearInterval(timer);
    }, 20);
    return () => window.clearInterval(timer);
  }, [text, animate]);
  return animate ? text.slice(0, length) : text;
}

export default function ChatMessage({ role, content, time, movies = [], status, typing = false, onTyped }: ChatMessageProps): React.ReactElement {
  const user = role === 'user';
  const prose = movies.reduce((rest, movie) => rest.replace(`\n- ${movie.title}: ${movie.reason}`, ''), content);
  const text = useTyped(prose, typing);
  const complete = text.length === prose.length;
  useEffect(() => { if (typing && complete) onTyped?.(); }, [typing, complete, onTyped]);
  const note = !user && status && status !== 'answered' ? statusNotes[status] : null;
  const classes = [styles.message, user ? styles.user : styles.bot, !user && status === 'error' && styles.failed]
    .filter(Boolean).join(' ');
  return <article className={classes} aria-busy={!complete}>
    <span className={styles.who}>
      {user ? 'You' : 'WhatToWatch'}
      {time && <span className={styles.time}>{time}</span>}
    </span>
    {prose && <p>{text}</p>}
    {complete && note && <StatusNote tone={note.tone}>{note.text}</StatusNote>}
    {complete && movies.length > 0 && <>
      <Perforation inset />
      <ol className={styles.picks}>
        {movies.map((movie, index) => <Pick key={movie.movie_id} movie={movie} index={index} />)}
      </ol>
    </>}
  </article>;
}
