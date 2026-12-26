export type Team = { id: number; name: string; code: string | null; logo: string | null };
export type Innings = { teamId: number; number: number | null; runs: number | null; wickets: number | null; overs: string | null };
export type State = "LIVE" | "UPCOMING" | "COMPLETED" | "UNKNOWN";
export type Summary = {
  id: string;
  mode: "REAL_MATCH";
  provider: string;
  home: Team;
  away: Team;
  startsAt: string;
  format: string | null;
  status: string;
  state: State;
  note: string | null;
  innings: Innings[];
};
export type Snapshot<T> = { data: T; syncedAt: string; stale: boolean };
export type Insight = { text: string; source: string; scoreSyncedAt: string };
export type Details = {
  match: Summary;
  venue: string | null;
  batting: { name: string | null; runs: number | null; balls: number | null; fours: number | null; sixes: number | null }[];
  bowling: { name: string | null; overs: string | null; runs: number | null; wickets: number | null }[];
  deliveries: { ball: string | null; bowler: string | null; batter: string | null; outcome: string | null; runs: number | null; wicket: boolean | null }[];
};

export const teamName = (match: Summary, id: number) =>
  [match.home, match.away].find(team => team.id === id)?.name ?? `Team ${id}`;

export function scoreLine(match: Summary, teamId: number) {
  return match.innings.filter(inning => inning.teamId === teamId).map(inning => {
    const runs = inning.runs == null ? "Not provided" : inning.runs;
    const wickets = inning.wickets == null ? "" : `/${inning.wickets}`;
    return `${runs}${wickets}${inning.overs != null ? ` (${inning.overs} ov)` : ""}`;
  });
}
