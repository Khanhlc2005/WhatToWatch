import { MovieDetail, MovieSummary } from './movies';
import { RecommendationHit } from './recommendations';

export type HomeStatus = 'guest' | 'cold_start' | 'preparing' | 'ready' | 'unavailable';

export type HomeRowType = 'for_you' | 'watch_later' | 'because_you_liked' | 'favorite_genre' | 'new_for_you'
  | 'hidden_gems' | 'outside_usual' | 'top_rated' | 'newest' | 'genre';

export type HomeRow = {
  id: string;
  type: HomeRowType;
  seed?: { id: number; title: string } | null;
  genre?: { ids: number[]; name?: string | null } | null;
  items: { movie: MovieSummary; reasons: RecommendationHit['reasons'] }[];
};

export type HomeFeed = {
  status: HomeStatus;
  hero?: MovieDetail | null;
  rows: HomeRow[];
  // The user's own stars for movies on the page, by movie ID.
  myRatings: Record<string, number>;
};

const titles: Record<string, { heading: string; chip: string }> = {
  for_you: { heading: 'For you', chip: 'For you' },
  watch_later: { heading: 'From your Watch later', chip: 'Watch later' },
  hidden_gems: { heading: 'Hidden gems for you', chip: 'Hidden gems' },
  new_for_you: { heading: 'New for your taste', chip: 'New for you' },
  top_rated: { heading: 'Top rated', chip: 'Top rated' },
  newest: { heading: 'New releases', chip: 'New releases' },
  genre_action: { heading: 'Action & Adventure', chip: 'Action' },
  genre_comedy: { heading: 'Comedy & Feel-Good', chip: 'Comedy' },
  genre_scifi: { heading: 'Sci-Fi & Fantasy', chip: 'Sci-Fi' }
};

export function rowTitle(row: HomeRow): { heading: string; chip: string } {
  if (row.type === 'because_you_liked' && row.seed) {
    const title = row.seed.title;
    return { heading: `Because you liked ${title}`, chip: 'Like ' + (title.length > 22 ? title.slice(0, 21) + '…' : title) };
  }
  const genre = row.genre?.name;
  if (row.type === 'favorite_genre' && genre) return { heading: `Your favourite genre: ${genre}`, chip: 'Top genre: ' + genre };
  if (row.type === 'outside_usual' && genre) return { heading: `Outside your usual: ${genre}`, chip: 'Try: ' + genre };
  return titles[row.id] || { heading: 'More movies', chip: 'More' };
}

export function seeAllHref(row: HomeRow): string | undefined {
  if (row.type === 'for_you') return '/for-you';
  return row.genre ? '/discover?genreIds=' + row.genre.ids.join(',') : undefined;
}

export function rowAnchor(row: HomeRow): string {
  return row.id.replace(/_/g, '-');
}
