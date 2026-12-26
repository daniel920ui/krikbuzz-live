import Link from "next/link";
import RealMatches from "@/components/RealMatches";

export default function RealMatchesPage() {
  return <main className="dashboard">
    <Link className="eyebrow real-back" href="/dashboard">← Back to matches</Link>

    <RealMatches />
  </main>;
}
