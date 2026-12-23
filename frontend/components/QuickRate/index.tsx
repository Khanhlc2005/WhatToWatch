import { useState } from 'react';
import styles from '../../styles/Cards.module.scss';
import Icon from '../ui/Icon';

export interface QuickRateProps {
  title: string;
  value?: number;
  onRate: (value: number) => Promise<boolean>;
}

export default function QuickRate({ title, value, onRate }: QuickRateProps) {
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  async function save(stars: number) {
    setBusy(true);
    setFailed(false);
    const saved = await onRate(stars);
    setFailed(!saved);
    setBusy(false);
  }

  return <div className={styles.quickRate} role='group' aria-label={'Rate ' + title}>
    {[1, 2, 3, 4, 5].map(stars => <button key={stars} type='button' disabled={busy}
      className={stars <= (value || 0) ? styles.starOn : undefined}
      aria-label={`${stars} stars`} aria-pressed={value === stars} onClick={() => void save(stars)}>
      <Icon name='star' size={18} filled={stars <= (value || 0)} />
    </button>)}
    {failed && <span role='alert' className={styles.rateError}>Not saved. Try again.</span>}
  </div>;
}
