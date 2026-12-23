import { MovieDetail, MovieSummary } from './movies';
import { RecommendationHit } from './recommendations';

export type HomeStatus = 'guest' | 'cold_start' | 'preparing' | 'ready' | 'unavailable';

export type HomeRowType = 'for_you' | 'because_you_liked' | 'new_for_you' | 'top_rated' | 'newest' | 'genre';

export type HomeRow = {
  id: string;
  type: HomeRowType;
  seed?: { id: number; title: string } | null;
  items: { movie: MovieSummary; reasons: RecommendationHit['reasons'] }[];
};

export type HomeFeed = { status: HomeStatus; hero?: MovieDetail | null; rows: HomeRow[] };

const titles: Record<string, { heading: string; chip: string }> = {
  for_you: { heading: 'For you', chip: 'For you' },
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
  return titles[row.id] || { heading: 'More movies', chip: 'More' };
}

export function rowAnchor(row: HomeRow): string {
  return row.id.replace(/_/g, '-');
}
