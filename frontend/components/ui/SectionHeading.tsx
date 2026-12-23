import Link from 'next/link';
import styles from '../../styles/ui/SectionHeading.module.scss';

export interface SectionHeadingProps {
  title: string;
  stamp?: string;
  count?: string;
  seeAll?: string;
}

// One line: optional stamp, italic title, hairline, mono count, optional "See all".
export default function SectionHeading({ title, stamp, count, seeAll }: SectionHeadingProps): React.ReactElement {
  return <div className={styles.heading}>
    {stamp && <span className={styles.stamp}>{stamp}</span>}
    <h2>{title}</h2>
    <span className={styles.rule} />
    {count != null && <span className={styles.count}>{count}</span>}
    {seeAll && <Link href={seeAll}><a className={styles.seeAll} aria-label={'See all: ' + title}>See all</a></Link>}
  </div>;
}
