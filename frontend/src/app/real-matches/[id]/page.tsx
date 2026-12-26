import { Suspense } from "react";
import { notFound } from "next/navigation";
import RealMatchClient from "./RealMatchClient";

export default function RealMatchPage({ params }: PageProps<"/real-matches/[id]">) {
  return <Suspense fallback={<main className="dashboard"><span className="sr-only" role="status">Loading real match…</span><div className="score-card real-skeleton" aria-hidden="true"/></main>}>
    <RealMatchGuard params={params} />
  </Suspense>;
}

async function RealMatchGuard({ params }: { params: PageProps<"/real-matches/[id]">["params"] }) {
  const { id } = await params;
  if (!/^[1-9]\d{0,18}$/.test(id) || !Number.isSafeInteger(Number(id))) notFound();
  return <RealMatchClient idPromise={Promise.resolve(id)} />;
}
