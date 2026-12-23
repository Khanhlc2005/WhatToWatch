import { useCallback, useEffect, useState } from 'react';
import { useRouter } from 'next/router';

export type QuickRating = {
  values: Record<string, number | undefined>;
  // Resolves to false when the rating was not saved.
  rate: (movieId: string, value: number) => Promise<boolean>;
};

// Marks ratings made on a card, so the page does not reload and pull that card from under the pointer.
export const CARD_RATING = 'card';

export default function useQuickRating(saved?: Record<string, number>): QuickRating {
  const router = useRouter();
  const [local, setLocal] = useState<Record<string, number | undefined>>({});

  // A new feed carries the server's values, and may belong to another account.
  useEffect(() => { setLocal({}); }, [saved]);

  const values = { ...saved, ...local };
  const rate = useCallback(async (movieId: string, value: number) => {
    let previous: number | undefined;
    setLocal(current => {
      previous = current[movieId] ?? saved?.[movieId];
      return { ...current, [movieId]: value };
    });
    try {
      const response = await fetch('/api/ratings/' + encodeURIComponent(movieId), {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ rating: value })
      });
      if (response.status === 401) void router.push('/login?next=' + encodeURIComponent(router.asPath));
      if (!response.ok) throw new Error();
      window.dispatchEvent(new CustomEvent('wtw-rating-change', { detail: { source: CARD_RATING } }));
      return true;
    } catch {
      setLocal(current => ({ ...current, [movieId]: previous }));
      return false;
    }
  }, [router, saved]);

  return { values, rate };
}
