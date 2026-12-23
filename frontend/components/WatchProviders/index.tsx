import React, { useEffect, useState } from 'react';
import styles from '../../styles/WatchProviders.module.scss';
import { readApiJson } from '../../lib/readApiJson';
import { WatchProviders as Providers } from '../../lib/watchProviders';
import StatusNote from '../ui/StatusNote';

const GROUPS = [['stream', 'Stream'], ['rent', 'Rent'], ['buy', 'Buy']] as const;
const FAILED = 'Could not load watch providers.';

export default function WatchProviders({ movieId }: { movieId: string }) {
  // The movie id is kept with the result, so another movie's providers are never shown.
  const [result, setResult] = useState<{ movieId: string; data: Providers | null }>();

  useEffect(() => {
    const controller = new AbortController();
    setResult(undefined);
    fetch('/api/movies/' + encodeURIComponent(movieId) + '/providers', { signal: controller.signal })
      .then(async response => {
        if (!response.ok) throw new Error(FAILED);
        const data = await readApiJson<Providers>(response, FAILED);
        if (!controller.signal.aborted) setResult({ movieId, data });
      })
      .catch(() => { if (!controller.signal.aborted) setResult({ movieId, data: null }); });
    return () => controller.abort();
  }, [movieId]);

  const current = result?.movieId === movieId ? result : undefined;
  const data = current?.data;
  const groups = data ? GROUPS.filter(([key]) => data.groups[key].length > 0) : [];

  return (
    <section className={styles.providers}>
      <h3 className={styles.eyebrow}>WHERE TO WATCH · GLOBAL</h3>
      {!current && <StatusNote tone='loading'>Loading watch providers…</StatusNote>}
      {current && !data && <StatusNote tone='error'>{FAILED}</StatusNote>}
      {data && groups.length === 0 && <StatusNote tone='empty'>No streaming information available.</StatusNote>}
      {data && groups.length > 0 && <>
        {groups.map(([key, label]) => <div key={key} className={styles.group}>
          <span className={styles.label}>{label}</span>
          <ul className={styles.logos}>
            {data.groups[key].map(provider => {
              const logo = (
                // eslint-disable-next-line @next/next/no-img-element
                <img src={'https://image.tmdb.org/t/p/w92' + provider.logoPath} alt={provider.name}
                  title={provider.name} width={40} height={40} />
              );
              return <li key={provider.id}>
                {data.link ? <a href={data.link} target='_blank' rel='noopener noreferrer'>{logo}</a> : logo}
              </li>;
            })}
          </ul>
        </div>)}
        <p className={styles.credit}>Availability varies by country and may not include Vietnam.</p>
        <p className={styles.credit}>Data provided by JustWatch</p>
      </>}
    </section>
  );
}
