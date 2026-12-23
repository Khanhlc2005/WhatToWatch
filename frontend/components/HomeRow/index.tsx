import { useMemo } from 'react';
import { HomeRow as Row, rowAnchor, rowTitle, seeAllHref } from '../../lib/homeFeed';
import { QuickRating } from '../../hooks/useQuickRating';
import { toMovie } from '../../lib/movies';
import { recommendationReason } from '../../lib/recommendations';
import MovieRow from '../List/MovieRow';
import SectionHeading from '../ui/SectionHeading';
import StatusNote from '../ui/StatusNote';
import styles from '../../styles/Cards.module.scss';

export default function HomeRow({ row, rating }: { row: Row; rating?: QuickRating }) {
  const movies = useMemo(() => row.items.map(item => toMovie(item.movie)), [row]);
  // Other personalized rows already state their reason in the heading.
  const reasons = row.type === 'for_you' || row.type === 'new_for_you' || row.type === 'hidden_gems'
    ? row.items.map(recommendationReason) : undefined;

  return <section id={rowAnchor(row)} className={styles.section}>
    <SectionHeading title={rowTitle(row).heading} stamp={row.type === 'for_you' ? 'PERSONALIZED' : undefined}
      count={`${movies.length} ${movies.length === 1 ? 'MOVIE' : 'MOVIES'}`} seeAll={seeAllHref(row)} />
    {row.type === 'for_you' && <StatusNote tone='info'>Ranked by your preferences and IMDb rating.</StatusNote>}
    <MovieRow movies={movies} reasons={reasons} ranked={row.type === 'top_rated'} rating={rating} />
  </section>;
}
