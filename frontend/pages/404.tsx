import Head from 'next/head';
import Layout from '../components/Layout';
import Button from '../components/ui/Button';
import StatusNote from '../components/ui/StatusNote';
import page from '../styles/Page.module.scss';

export default function NotFound() {
  return <>
    <Head><title>Page not found | WhatToWatch</title></Head>
    <Layout><main className={page.page}>
      <div className={page.head}><h1>Page not found</h1></div>
      <StatusNote tone='empty' block title='There is nothing at this address'
        action={<Button size='sm' href='/browse'>Explore movies</Button>}>
        The link may be old or mistyped.
      </StatusNote>
    </main></Layout>
  </>;
}
