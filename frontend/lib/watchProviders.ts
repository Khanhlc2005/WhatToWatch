import { BackendApiError } from './backend';

export type WatchProvider = { id: number; name: string; logoPath: string };
export type WatchProviders = {
  link: string | null;
  groups: { stream: WatchProvider[]; rent: WatchProvider[]; buy: WatchProvider[] };
};

type TmdbProvider = { provider_id: number; provider_name: string; logo_path?: string | null };
type TmdbRegion = { flatrate?: TmdbProvider[]; rent?: TmdbProvider[]; buy?: TmdbProvider[] };

const FAILED = 'Could not load watch providers.';

const GROUP_LIMIT = 8;

// TMDB has no global region, so every country is merged: each platform once, the most widespread first.
function toProviders(lists: (TmdbProvider[] | undefined)[]): WatchProvider[] {
  // Keyed by name: TMDB lists some platforms under two ids.
  const found = new Map<string, { provider: WatchProvider; countries: number }>();
  for (const list of lists) {
    for (const item of list || []) {
      if (!item.logo_path) continue;
      const entry = found.get(item.provider_name);
      if (entry) entry.countries += 1;
      else found.set(item.provider_name, {
        provider: { id: item.provider_id, name: item.provider_name, logoPath: item.logo_path }, countries: 1
      });
    }
  }
  return Array.from(found.values())
    .sort((a, b) => b.countries - a.countries || a.provider.name.localeCompare(b.provider.name))
    .slice(0, GROUP_LIMIT)
    .map(entry => entry.provider);
}

// Availability across all countries. A TMDB failure throws, so it is never mistaken for "not available".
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
    const body = await response.json() as { results?: Record<string, TmdbRegion> };
    if (!body.results) throw new BackendApiError(502, FAILED);
    const regions = Object.values(body.results);
    const groups = {
      stream: toProviders(regions.map(region => region.flatrate)),
      rent: toProviders(regions.map(region => region.rent)),
      buy: toProviders(regions.map(region => region.buy))
    };
    if (!groups.stream.length && !groups.rent.length && !groups.buy.length) return empty;
    // TMDB's page lets the viewer choose a country.
    return { link: `https://www.themoviedb.org/movie/${tmdbId}/watch`, groups };
  } catch (error) {
    // The original error is dropped: it can carry the request URL, which holds the API key.
    if (error instanceof BackendApiError) throw error;
    throw new BackendApiError(controller.signal.aborted ? 504 : 502, FAILED);
  } finally {
    clearTimeout(timeout);
  }
}
