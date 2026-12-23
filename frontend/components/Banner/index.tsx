import { useContext, useMemo } from 'react';
import { ModalContext } from '../../context/ModalContext';
import { useRouter } from 'next/router';

import { MovieDetail, toMedia } from '../../lib/movies';
import LibraryActions from '../LibraryActions';
import Button from '../ui/Button';
import Icon from '../ui/Icon';
import Poster from '../ui/Poster';
import TicketMeta from '../ui/TicketMeta';
import styles from '../../styles/Banner.module.scss';

export default function Banner({ hero, personalized = false }: { hero?: MovieDetail | null; personalized?: boolean }) {
  const router = useRouter();
  const { setModalData, setIsModal } = useContext(ModalContext);
  const media = useMemo(() => (hero ? toMedia(hero) : undefined), [hero]);
  const hasBackdrop = Boolean(media && media.banner !== media.poster);
  const label = personalized ? 'FOR YOU' : 'TOP 10';

  const openDetail = () => {
    if (!media) return;
    setModalData(media);
    setIsModal(true);
    const url = '/movies/' + media.id;
    void router.push(url, undefined, { scroll: false });
  };

  if (!media) {
    return <section className={styles.hero} aria-label='Featured movie'>
      <div className={styles.panel}>
        <span className={styles.eyebrow}>FEATURED MOVIE</span>
        <h1 className={styles.title}>Discover your next story</h1>
        <p className={styles.synopsis}>Find a movie that fits your mood in the WhatToWatch collection.</p>
      </div>
      <div className={`${styles.art} ${styles.empty}`}><Icon name='film' size={40} /></div>
    </section>;
  }

  return <section className={styles.hero} aria-label='Featured movie'>
    <div className={styles.panel}>
      <span className={styles.eyebrow}><span className={styles.stamp}>{label}</span>{personalized ? 'PICKED FOR YOU' : 'FEATURED MOVIE'}</span>
      <h1 className={styles.title}>{media.title}</h1>
      <TicketMeta rating={media.rating} year={media.releaseDate?.slice(0, 4)} runtime={media.runtime} highlight />
      <p className={styles.synopsis}>{media.overview || 'No overview is available for this movie.'}</p>
      <div className={styles.actions}>
        <Button variant='primary' icon='info' onClick={openDetail}>View details</Button>
        <LibraryActions movieId={media.id} />
      </div>
    </div>
    <div className={`${styles.art} ${hasBackdrop ? '' : styles.posterArt}`}>
      {hasBackdrop
        // eslint-disable-next-line @next/next/no-img-element
        ? <img src={media.banner} alt='' onError={event => { event.currentTarget.src = '/assets/poster-placeholder.svg'; }} />
        : <div className={styles.posterWrap}><Poster src={media.poster} alt={media.title} /></div>}
      <span className={styles.index} aria-hidden='true'>{label} / WHAT TO WATCH</span>
    </div>
  </section>;
}
