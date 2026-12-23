import { BackendApiError } from './backend';

export type WatchProvider = { id: number; name: string; logoPath: string };
export type WatchProviders = {
  link: string | null;
  groups: { stream: WatchProvider[]; rent: WatchProvider[]; buy: WatchProvider[] };
};

type TmdbProvider = { provider_id: number; provider_name: string; logo_path?: string | null };
type TmdbRegion = { link?: string; flatrate?: TmdbProvider[]; rent?: TmdbProvider[]; buy?: TmdbProvider[] };

const FAILED = 'Could not load watch providers.';

const toProviders = (list: TmdbProvider[] = []): WatchProvider[] =>
  list.filter(item => item.logo_path)
    .map(item => ({ id: item.provider_id, name: item.provider_name, logoPath: item.logo_path! }));

// Availability in Vietnam. A TMDB failure throws, so it is never mistaken for "not available".
export async function watchProviders(tmdbId: number | null | undefined): Promise<WatchProviders> {
  const empty: WatchProviders = { link: null, groups: { stream: [], rent: [], buy: [] } };
  const apiKey = process.env.TMDB_KEY || process.env.TMDB_API;
  if (!apiKey || !tmdbId || !Number.isSafeInteger(tmdbId)) return empty;

  const url = new URL(`https://api.themoviedb.org/3/movie/${tmdbId}/watch/providers`);
  url.searchParams.set('api_key', apiKey);
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 5000);
  try {
    const response = await fetch(url.toString(), { signal: controller.signal });
    if (!response.ok) throw new BackendApiError(502, FAILED);
    const body = await response.json() as { results?: { VN?: TmdbRegion } };
    if (!body.results) throw new BackendApiError(502, FAILED);
    const region = body.results.VN;
    if (!region) return empty;
    return {
      link: region.link?.startsWith('https://') ? region.link : null,
      groups: { stream: toProviders(region.flatrate), rent: toProviders(region.rent), buy: toProviders(region.buy) }
    };
  } catch (error) {
    // The original error is dropped: it can carry the request URL, which holds the API key.
    if (error instanceof BackendApiError) throw error;
    throw new BackendApiError(controller.signal.aborted ? 504 : 502, FAILED);
  } finally {
    clearTimeout(timeout);
  }
}
